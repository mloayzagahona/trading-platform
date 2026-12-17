package com.melg.trading.backtesting;

import com.melg.trading.backtesting.reporting.ManifestRenderer;
import com.melg.trading.backtesting.reporting.ReportData;
import com.melg.trading.backtesting.reporting.ReportPublisher;
import com.melg.trading.backtesting.reporting.ReportRenderer;
import com.melg.trading.backtesting.reporting.RunDirectoryAllocator;
import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestRequest;
import com.melg.trading.core.backtesting.BacktestResult;
import com.melg.trading.core.backtesting.SimulatedOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Entry point owning one P4 backtest run from replay through atomic publication. */
public final class BacktestingEngine {
  private final ReplayCoordinator replayCoordinator;
  private final ReportPublisher publisher;

  public BacktestingEngine(ReplayCoordinator replayCoordinator) {
    this(replayCoordinator, new ReportPublisher());
  }

  BacktestingEngine(ReplayCoordinator replayCoordinator, ReportPublisher publisher) {
    this.replayCoordinator = Objects.requireNonNull(replayCoordinator, "replayCoordinator");
    this.publisher = Objects.requireNonNull(publisher, "publisher");
  }

  public BacktestResult execute(
      BacktestRequest request,
      BarSource source,
      BarAggregation aggregation,
      BacktestEvaluationPort evaluationPort) {
    Objects.requireNonNull(request, "request");
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(aggregation, "aggregation");
    Objects.requireNonNull(evaluationPort, "evaluationPort");
    RunDirectoryAllocator.Reservation reservation;
    try {
      reservation = RunDirectoryAllocator.reserve(request.resultsParent());
    } catch (RuntimeException e) {
      throw new BacktestingException("P4 backtest run failed: " + e.getMessage(), e);
    }
    Path runDirectory = reservation.directory();
    try {
      BacktestRun run = new BacktestRun(request, evaluationPort);
      replayCoordinator.replay(source, aggregation, run);
      run.finish();
      var ledger = run.ledger();
      var openPosition = ledger.openPosition();
      var metrics =
          MetricsCalculator.calculate(
              request.configuration(), ledger.trades(), ledger.equityCurve(), openPosition, ledger);
      var data =
          new ReportData(
              request,
              run.signals().stream().map(SignalState::toRow).toList(),
              run.rejectedSignals(),
              run.simulator().orderRecords(),
              ledger.fills(),
              ledger.trades(),
              openPosition,
              ledger.equityCurve(),
              run.journal().events(),
              metrics);
      String canonicalHash = ReportRenderer.canonicalHash(data);
      var artifacts = ReportRenderer.successArtifacts(data, canonicalHash);
      publisher.publishSuccess(reservation, artifacts);
      List<SimulatedOrder> orders = run.simulator().orderRecords();
      return new BacktestResult(
          runDirectory,
          canonicalHash,
          data.signals().size(),
          data.rejectedSignals().size(),
          orders.size(),
          metrics,
          orders,
          data.fills(),
          data.trades(),
          openPosition,
          data.equityCurve(),
          data.events());
    } catch (RuntimeException failure) {
      String diagnostic =
          failure.getMessage() == null || failure.getMessage().isBlank()
              ? failure.getClass().getSimpleName()
              : failure.getMessage();
      try {
        publisher.publishFailure(
            reservation,
            ManifestRenderer.failedJson(request, diagnostic).getBytes(StandardCharsets.UTF_8));
      } catch (RuntimeException publicationFailure) {
        failure.addSuppressed(publicationFailure);
      }
      throw new BacktestingException(diagnostic, failure);
    } finally {
      reservation.close();
    }
  }
}
