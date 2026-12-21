package com.melg.trading.backtesting;

import com.melg.trading.backtesting.reporting.RejectedSignalRow;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisBatch;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestRequest;
import com.melg.trading.core.backtesting.RiskDecision;
import com.melg.trading.core.strategy.ArbitrationDecision;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.ExecutionReportType;
import com.melg.trading.core.strategy.ProfileEvaluation;
import com.melg.trading.core.strategy.ProtectiveAction;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.StrategyDecision;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.TargetModification;
import com.melg.trading.core.strategy.TradeIntent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/** Per-run phase loop invoked synchronously for each P1 market snapshot. */
final class BacktestRun implements MarketSnapshotListener {
  private final BacktestRequest request;
  private final BacktestEvaluationPort evaluationPort;
  private final TradingLedger ledger;
  private final RiskManager riskManager;
  private final EventJournal journal = new EventJournal();
  private final ExecutionSimulator simulator;
  private final Consumer<String> phaseMarker;
  private final List<SignalState> signals = new ArrayList<>();
  private final List<RejectedSignalRow> rejectedSignals = new ArrayList<>();
  private final List<ExecutionReport> pendingFeedback = new ArrayList<>();
  private Instant lastWatermark;

  BacktestRun(BacktestRequest request, BacktestEvaluationPort evaluationPort) {
    this(request, evaluationPort, ignored -> {});
  }

  BacktestRun(
      BacktestRequest request,
      BacktestEvaluationPort evaluationPort,
      Consumer<String> phaseMarker) {
    this.request = Objects.requireNonNull(request, "request");
    this.evaluationPort = Objects.requireNonNull(evaluationPort, "evaluationPort");
    this.phaseMarker = Objects.requireNonNull(phaseMarker, "phaseMarker");
    this.ledger = new TradingLedger(request.configuration(), request.instrument());
    this.riskManager = new RiskManager(request.configuration(), request.instrument());
    this.simulator =
        new ExecutionSimulator(request.configuration(), request.instrument(), ledger, journal);
  }

  @Override
  public void onSnapshot(MarketSnapshot snapshot) {
    Objects.requireNonNull(snapshot, "snapshot");
    Instant watermark = snapshot.watermark();
    Instant eventTime = snapshot.publishedAt();
    lastWatermark = watermark;
    try {
      CandleBar interval = singleMinuteBar(snapshot);
      evaluationPort.onSnapshot(snapshot);
      if (warmupActive(watermark)) {
        AnalysisBatch analysis = evaluationPort.analyze(snapshot);
        evaluationPort.evaluateStrategies(analysis, List.of(), Set.of(), true);
        return;
      }
      List<ExecutionReport> currentReports = new ArrayList<>(pendingFeedback);
      pendingFeedback.clear();
      currentReports.addAll(simulator.processInterval(interval, watermark));
      phaseMarker.accept("execution");
      for (ExecutionReport report : currentReports) {
        journal.record(
            watermark,
            3,
            "EXECUTION_FEEDBACK",
            null,
            report.contractId(),
            report.intentId(),
            null,
            report.type() + ":" + report.reason());
      }
      AnalysisBatch analysis = evaluationPort.analyze(snapshot);
      StrategyEvaluationBatch evaluation =
          evaluationPort.evaluateStrategies(
              analysis, List.copyOf(currentReports), ledger.exposedContracts());
      recordStrategyDecisions(watermark, evaluation);
      List<AcceptedOrder> accepted = processArbitration(watermark, eventTime, interval, evaluation);
      submitAccepted(eventTime, accepted);
      applyManagementAndRequests(watermark, eventTime, evaluation);
      var point = ledger.mark(watermark, interval.close());
      journal.record(
          watermark,
          8,
          "EQUITY_MARK",
          null,
          request.instrument().contractId(),
          null,
          null,
          "cash="
              + point.cash().toPlainString()
              + " equity="
              + point.equity().toPlainString()
              + " openPositions="
              + point.openPositions());
    } catch (RuntimeException failure) {
      if (failure instanceof BacktestingException) {
        throw failure;
      }
      throw new BacktestingException(
          "P4 replay failed at watermark=" + watermark + ": " + failure.getMessage(), failure);
    }
  }

  void finish() {
    if (lastWatermark != null) {
      simulator.finish(lastWatermark);
    }
  }

  private boolean warmupActive(Instant watermark) {
    Instant evaluationStart = request.configuration().evaluationStart();
    return evaluationStart != null && watermark.isBefore(evaluationStart);
  }

  TradingLedger ledger() {
    return ledger;
  }

  EventJournal journal() {
    return journal;
  }

  ExecutionSimulator simulator() {
    return simulator;
  }

  List<SignalState> signals() {
    return List.copyOf(signals);
  }

  List<RejectedSignalRow> rejectedSignals() {
    return List.copyOf(rejectedSignals);
  }

  private CandleBar singleMinuteBar(MarketSnapshot snapshot) {
    List<CandleBar> bars =
        snapshot.entries().stream()
            .map(BarClosed::bar)
            .filter(bar -> bar.timeframe() == Timeframe.MINUTE_1 && !bar.truncated())
            .toList();
    if (bars.size() != 1) {
      throw new IllegalStateException(
          "P4 snapshot requires exactly one non-truncated 1m interval but found " + bars.size());
    }
    return bars.getFirst();
  }

  private void recordStrategyDecisions(Instant watermark, StrategyEvaluationBatch evaluation) {
    for (ProfileEvaluation profileEvaluation : evaluation.evaluations()) {
      for (StrategyDecision decision : profileEvaluation.outcome().decisions()) {
        journal.record(
            watermark,
            5,
            "STRATEGY_DECISION",
            profileEvaluation.profileId(),
            request.instrument().contractId(),
            null,
            null,
            decision.previousState()
                + "->"
                + decision.nextState()
                + " "
                + decision.outcome()
                + " "
                + decision.reason());
      }
    }
  }

  private List<AcceptedOrder> processArbitration(
      Instant watermark,
      Instant eventTime,
      CandleBar interval,
      StrategyEvaluationBatch evaluation) {
    Map<String, Map<String, TradeIntent>> intents = new LinkedHashMap<>();
    for (ProfileEvaluation profileEvaluation : evaluation.evaluations()) {
      Map<String, TradeIntent> byIntent = new LinkedHashMap<>();
      for (TradeIntent intent : profileEvaluation.outcome().intents()) {
        byIntent.put(intent.intentId(), intent);
      }
      intents.put(profileEvaluation.profileId(), byIntent);
    }
    List<AcceptedOrder> accepted = new ArrayList<>();
    for (ArbitrationDecision decision : evaluation.arbitration().decisions()) {
      TradeIntent intent = findIntent(intents, decision.profileId(), decision.intentId());
      if (intent == null) {
        throw new IllegalStateException(
            "arbitration referenced unknown intent "
                + decision.profileId()
                + "/"
                + decision.intentId());
      }
      SignalState signal = new SignalState(watermark, decision.profileId(), intent);
      signal.arbitrationStatus = decision.status().name();
      signals.add(signal);
      journal.record(
          watermark,
          6,
          "ARBITRATION_" + decision.status().name(),
          decision.profileId(),
          intent.contractId(),
          intent.intentId(),
          null,
          decision.reason());
      if (decision.status() != com.melg.trading.core.strategy.ArbitrationStatus.SELECTED) {
        reject(signal, intent, watermark, eventTime, "ARBITRATION", decision.reason(), null);
        riskManager.recordProcessedIntent(intent.intentId());
        continue;
      }
      RiskDecision risk =
          riskManager.validate(intent, decision.profileId(), eventTime, ledger, interval.close());
      signal.riskDecisionId = risk.decisionId();
      signal.riskStatus = risk.status().name();
      journal.record(
          watermark,
          6,
          "RISK_DECISION",
          decision.profileId(),
          intent.contractId(),
          intent.intentId(),
          null,
          risk.status()
              + ":"
              + risk.reason()
              + " plannedRisk="
              + risk.plannedRisk().toPlainString());
      if (risk.status() == RiskDecision.RiskStatus.REJECTED) {
        reject(signal, intent, watermark, eventTime, "RISK", risk.reason(), risk.decisionId());
      } else {
        accepted.add(new AcceptedOrder(decision.profileId(), intent, risk));
      }
    }
    return accepted;
  }

  private void submitAccepted(Instant eventTime, List<AcceptedOrder> accepted) {
    for (AcceptedOrder item : accepted) {
      WorkingOrder order = simulator.submitEntry(item.intent(), item.risk(), eventTime);
      signalFor(item.profileId(), item.intent().intentId()).orderId = order.orderId;
    }
  }

  private void applyManagementAndRequests(
      Instant watermark, Instant eventTime, StrategyEvaluationBatch evaluation) {
    for (ProfileEvaluation profileEvaluation : evaluation.evaluations()) {
      for (TargetModification modification : profileEvaluation.outcome().targetModifications()) {
        simulator.applyTargetModification(modification, eventTime);
      }
    }
    for (ProtectiveRequest request : evaluation.protectiveRequests()) {
      if (request.availableAt().isAfter(eventTime)) {
        journal.record(
            watermark,
            7,
            "PROTECTIVE_REQUEST_REJECTED",
            request.profileId(),
            request.contractId(),
            request.targetIntentId(),
            null,
            "FUTURE_AVAILABILITY");
        continue;
      }
      journal.record(
          watermark,
          7,
          "PROTECTIVE_REQUEST",
          request.profileId(),
          request.contractId(),
          request.targetIntentId(),
          null,
          request.action() + ":" + request.reason());
      if (request.action() == ProtectiveAction.CANCEL_ENTRY) {
        pendingFeedback.addAll(simulator.cancelEntry(request, eventTime));
      } else if (request.action() == ProtectiveAction.EXIT_POSITION) {
        simulator.requestExit(request, eventTime);
      }
    }
  }

  private void reject(
      SignalState signal,
      TradeIntent intent,
      Instant watermark,
      Instant eventTime,
      String stage,
      String reason,
      String riskDecisionId) {
    signal.rejectionReason = reason;
    rejectedSignals.add(
        new RejectedSignalRow(
            watermark,
            signal.profileId,
            intent.contractId(),
            intent.intentId(),
            intent.direction(),
            stage,
            reason,
            riskDecisionId));
    String reportId =
        "report:rejected:"
            + stage.toLowerCase(java.util.Locale.ROOT)
            + ":"
            + watermark
            + ":"
            + signal.profileId
            + ":"
            + intent.intentId();
    boolean alreadyQueued =
        pendingFeedback.stream().anyMatch(report -> report.reportId().equals(reportId));
    if (!alreadyQueued) {
      pendingFeedback.add(
          new ExecutionReport(
              reportId,
              intent.intentId(),
              intent.contractId(),
              ExecutionReportType.REJECTED,
              null,
              0,
              reason,
              eventTime));
    }
  }

  private SignalState signalFor(String profileId, String intentId) {
    return signals.stream()
        .filter(s -> s.profileId.equals(profileId) && s.intentId.equals(intentId))
        .findFirst()
        .orElseThrow();
  }

  private TradeIntent findIntent(
      Map<String, Map<String, TradeIntent>> intents, String profileId, String intentId) {
    Map<String, TradeIntent> byIntent = intents.get(profileId);
    return byIntent == null ? null : byIntent.get(intentId);
  }

  private record AcceptedOrder(String profileId, TradeIntent intent, RiskDecision risk) {}
}
