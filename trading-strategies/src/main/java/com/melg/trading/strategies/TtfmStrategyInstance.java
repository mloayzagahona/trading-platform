package com.melg.trading.strategies;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.EvidenceClassification;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.ProtectiveAction;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.StrategyDecision;
import com.melg.trading.core.strategy.StrategyEvidenceObservation;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.StrategyState;
import com.melg.trading.core.strategy.TargetModification;
import com.melg.trading.core.strategy.TradeIntent;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.core.strategy.TtfmCapabilities;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Per-run restricted TTFM strategy evaluator implementing the P3-R01–P3-R14 state machine. */
final class TtfmStrategyInstance implements StrategyInstance {
  private final TtfmProfileConfig config;
  private final TradingSessionCalendar calendar;
  private final String profileId;

  private StrategyState state = StrategyState.IDLE;
  private int decisionCounter;
  private long m1Seen;
  private long m15Seen;
  private long h4Seen;
  private long dailySeen;
  private Instant currentWatermark;
  private Instant currentSessionStart;
  private final List<CandleBar> sessionM1Bars = new ArrayList<>();

  private Bias bias;
  private Wick wick;
  private Cisd cisd;
  private Alignment alignment;
  private List<Objective> objectives = new ArrayList<>();

  private final Set<String> consumedSetups = new HashSet<>();
  private final Set<String> processedReports = new HashSet<>();
  private final List<StrategyDecision> decisions = new ArrayList<>();
  private final List<TradeIntent> intents = new ArrayList<>();
  private final List<ProtectiveRequest> protectiveRequests = new ArrayList<>();
  private final List<TargetModification> targetModifications = new ArrayList<>();

  private TradeIntent armedIntent;
  private String armedSetupKey;
  private BigDecimal armedObjectivePrice;
  private String armedObjectiveId;
  private boolean cancelRequested;
  private String cancelReason;
  private int attempts;
  private BigDecimal fillPrice;
  private BigDecimal exitRequestedPrice;
  private boolean protectionRetained;
  private String lastFlatReason;

  TtfmStrategyInstance(TtfmProfileConfig config, TradingSessionCalendar calendar) {
    this.config = config;
    this.calendar = calendar;
    this.profileId = config.profileId();
  }

  @Override
  public StrategyOutcome onSnapshot(StrategyInput input) {
    Objects.requireNonNull(input, "input");
    MarketSnapshot snapshot = input.snapshot();
    currentWatermark = snapshot.watermark();
    decisions.clear();
    intents.clear();
    protectiveRequests.clear();
    targetModifications.clear();

    countBars(snapshot);
    trackSessionM1(snapshot);
    if (!input.warmup()) {
      processReports(input.executionReports());
      checkExpiry();
    }
    Optional<TradingSessionCalendar.SessionWindow> sessionWindow =
        calendar.sessionFor(snapshot.watermark());
    boolean flattenDeadline = isFlattenDeadline(snapshot.watermark(), sessionWindow);
    if (!input.warmup() && flattenDeadline) {
      handleFlattenDeadline(sessionWindow);
    }

    applyEvidence(input.evidence());
    promoteSessionStart(snapshot.watermark(), sessionWindow);

    if (!input.warmup() && !flattenDeadline && state == StrategyState.PROFILE_MONITORING) {
      evaluateEntry(snapshot.watermark(), sessionWindow);
    }

    List<StrategyEvidenceObservation> observations = observations(input.evidence());
    return new StrategyOutcome(
        List.copyOf(decisions),
        List.copyOf(intents),
        List.copyOf(protectiveRequests),
        observations,
        List.copyOf(targetModifications));
  }

  private void countBars(MarketSnapshot snapshot) {
    for (var entry : snapshot.entries()) {
      CandleBar bar = entry.bar();
      if (bar.truncated()) {
        continue;
      }
      switch (bar.timeframe()) {
        case MINUTE_1 -> m1Seen++;
        case MINUTE_15 -> m15Seen++;
        case HOUR_4 -> h4Seen++;
        case DAY_1 -> dailySeen++;
        default -> {}
      }
    }
  }

  private void trackSessionM1(MarketSnapshot snapshot) {
    for (var entry : snapshot.entries()) {
      if (entry.bar().timeframe() != Timeframe.MINUTE_1) {
        continue;
      }
      CandleBar bar = entry.bar();
      Optional<TradingSessionCalendar.SessionWindow> window = calendar.sessionFor(bar.start());
      if (window.isEmpty()) {
        continue;
      }
      Instant start = window.get().start();
      if (currentSessionStart == null || !currentSessionStart.equals(start)) {
        currentSessionStart = start;
        sessionM1Bars.clear();
      }
      sessionM1Bars.add(bar);
    }
  }

  // ---------------------------------------------------------------- reports

  private void processReports(List<ExecutionReport> reports) {
    if (reports.isEmpty()) {
      return;
    }
    for (ExecutionReport report : reports) {
      if (!processedReports.add(report.reportId())) {
        continue;
      }
      if (armedIntent == null || !armedIntent.intentId().equals(report.intentId())) {
        continue;
      }
      switch (report.type()) {
        case FULL_FILL -> handleFullFill(report);
        case REJECTED -> handleRejected(report);
        case CANCEL_ACKNOWLEDGED -> handleCancelAcknowledged(report);
        case FLAT_CONFIRMED -> handleFlatConfirmed(report);
      }
    }
  }

  private void handleFullFill(ExecutionReport report) {
    if (state != StrategyState.ENTRY_ARMED && state != StrategyState.CANCEL_PENDING) {
      return;
    }
    boolean wasCancelling = state == StrategyState.CANCEL_PENDING;
    attempts++;
    fillPrice = report.price();
    transition(
        StrategyState.IN_TRADE,
        "FILL_RECORDED",
        "full fill at " + report.price().toPlainString(),
        List.of(armedIntent.setupId()),
        wick == null ? null : wick.generationId);
    if (wasCancelling) {
      requestExit("fill after cancel request");
      transition(
          StrategyState.EXIT_PENDING,
          "EXIT_REQUESTED",
          cancelReason == null ? "fill after cancel request" : cancelReason,
          List.of(armedIntent.setupId()),
          wick == null ? null : wick.generationId);
      return;
    }
    BigDecimal risk =
        armedIntent.direction() == Direction.LONG
            ? report.price().subtract(armedIntent.stopPrice())
            : armedIntent.stopPrice().subtract(report.price());
    BigDecimal reward =
        armedIntent.direction() == Direction.LONG
            ? armedObjectivePrice.subtract(report.price())
            : report.price().subtract(armedObjectivePrice);
    BigDecimal required = config.minRoomR().max(config.targetR()).multiply(risk);
    if (reward.signum() <= 0 || reward.compareTo(required) < 0) {
      requestExit("actual-fill room failed");
      transition(
          StrategyState.EXIT_PENDING,
          "EXIT_REQUESTED",
          "actual-fill room failed",
          List.of(armedIntent.setupId()),
          wick == null ? null : wick.generationId);
    } else {
      BigDecimal target =
          normalizePrice(
              armedIntent.direction() == Direction.LONG
                  ? report.price().add(config.targetR().multiply(risk))
                  : report.price().subtract(config.targetR().multiply(risk)));
      targetModifications.add(
          new TargetModification(
              "target:" + armedIntent.intentId(),
              profileId,
              armedIntent.intentId(),
              armedIntent.contractId(),
              target,
              currentWatermark,
              "actual-fill 2R target"));
      transition(
          StrategyState.IN_TRADE,
          "TARGET_REARMED",
          "actual-fill 2R target " + target.toPlainString(),
          List.of(armedIntent.setupId()),
          wick == null ? null : wick.generationId);
    }
  }

  private void handleRejected(ExecutionReport report) {
    if (state != StrategyState.ENTRY_ARMED && state != StrategyState.CANCEL_PENDING) {
      return;
    }
    consumedSetups.add(armedSetupKey);
    StrategyState next = monitoringOrStoodDown();
    transition(
        next,
        "REJECTED",
        report.reason() == null || report.reason().isBlank()
            ? "definitive rejection"
            : report.reason(),
        List.of(armedIntent.setupId()),
        wick == null ? null : wick.generationId);
    clearArmedIntent();
  }

  private void handleCancelAcknowledged(ExecutionReport report) {
    if (state != StrategyState.CANCEL_PENDING) {
      return;
    }
    consumedSetups.add(armedSetupKey);
    StrategyState next = monitoringOrStoodDown();
    String reason = cancelReason == null ? "pending entry cancelled" : cancelReason;
    transition(
        next,
        "CANCEL_ACKNOWLEDGED",
        reason,
        List.of(armedIntent == null ? profileId : armedIntent.setupId()),
        wick == null ? null : wick.generationId);
    clearArmedIntent();
  }

  private void handleFlatConfirmed(ExecutionReport report) {
    if (state != StrategyState.IN_TRADE && state != StrategyState.EXIT_PENDING) {
      return;
    }
    lastFlatReason = report.reason();
    boolean stop =
        report.reason() != null
            && report.reason().toUpperCase(java.util.Locale.ROOT).contains("STOP");
    boolean retryPermitted = stop && attempts < config.maxAttemptsPerBias();
    StrategyState next = StrategyState.DONE;
    transition(
        next,
        "FLAT_CONFIRMED",
        report.reason() == null || report.reason().isBlank() ? "flat confirmed" : report.reason(),
        List.of(armedIntent == null ? profileId : armedIntent.setupId()),
        wick == null ? null : wick.generationId);
    protectionRetained = false;
    exitRequestedPrice = null;
    clearArmedIntent();
  }

  private StrategyState monitoringOrStoodDown() {
    if (bias == null) {
      return StrategyState.STOOD_DOWN;
    }
    if (currentWatermark != null && !currentWatermark.isBefore(bias.targetSessionEnd)) {
      return StrategyState.STOOD_DOWN;
    }
    Optional<TradingSessionCalendar.SessionWindow> window =
        currentWatermark == null ? Optional.empty() : calendar.sessionFor(currentWatermark);
    if (isFlattenDeadline(currentWatermark, window)) {
      return StrategyState.STOOD_DOWN;
    }
    if (wick != null) {
      return StrategyState.PROFILE_MONITORING;
    }
    return StrategyState.WICK_MONITORING;
  }

  private void clearArmedIntent() {
    armedIntent = null;
    armedSetupKey = null;
    armedObjectivePrice = null;
    armedObjectiveId = null;
    cancelRequested = false;
    cancelReason = null;
  }

  private void checkExpiry() {
    if (state == StrategyState.ENTRY_ARMED
        && armedIntent != null
        && !currentWatermark.isBefore(armedIntent.expiresAt())) {
      requestCancel("entry expired");
      transition(
          StrategyState.CANCEL_PENDING,
          "EXPIRED",
          "entry expired",
          List.of(armedIntent.setupId()),
          wick == null ? null : wick.generationId);
    }
  }

  private boolean isFlattenDeadline(
      Instant watermark, Optional<TradingSessionCalendar.SessionWindow> window) {
    if (watermark == null || window.isEmpty()) {
      return false;
    }
    Instant deadline = window.get().end().minusSeconds(config.flattenLeadMinutes() * 60L);
    return !watermark.isBefore(deadline) && watermark.isBefore(window.get().end());
  }

  private void handleFlattenDeadline(Optional<TradingSessionCalendar.SessionWindow> window) {
    switch (state) {
      case ENTRY_ARMED -> {
        if (!cancelRequested) {
          requestCancel("flatten deadline");
          transition(
              StrategyState.CANCEL_PENDING,
              "CANCELLED",
              "flatten deadline",
              List.of(armedIntent.setupId()),
              wick == null ? null : wick.generationId);
        }
      }
      case IN_TRADE -> {
        if (!protectionRetained) {
          requestExit("flatten deadline");
          transition(
              StrategyState.EXIT_PENDING,
              "EXIT_REQUESTED",
              "flatten deadline",
              List.of(armedIntent == null ? profileId : armedIntent.setupId()),
              wick == null ? null : wick.generationId);
        }
      }
      case WICK_MONITORING, WICK_CONFIRMED, PROFILE_MONITORING, CONTINUATION_CONFIRMED ->
          transition(
              StrategyState.STOOD_DOWN,
              "STOOD_DOWN",
              "entry banned before session close",
              bias == null ? List.of() : List.of(bias.id),
              wick == null ? null : wick.generationId);
      default -> {}
    }
  }

  // ---------------------------------------------------------------- evidence application

  private void applyEvidence(List<EvidenceResult> evidence) {
    EvidenceResult biasEv = first(evidence, TtfmCapabilities.BIAS);
    if (biasEv != null) {
      Bias parsed = parseBias(biasEv);
      boolean isNew = bias == null || !bias.id.equals(parsed.id);
      if (isNew) {
        if (unresolved()) {
          decision(
              state,
              "RESET_BLOCKED",
              "unresolved state blocks daily reset",
              List.of(bias == null ? parsed.id : bias.id),
              wick == null ? null : wick.generationId);
        } else {
          bias = parsed;
          wick = null;
          cisd = null;
          alignment = null;
          objectives = new ArrayList<>();
          if (state == StrategyState.IDLE
              || state == StrategyState.STOOD_DOWN
              || state == StrategyState.DONE) {
            transition(
                StrategyState.BIAS_CONFIRMED,
                "TRANSITION",
                "daily bias confirmed " + parsed.id,
                List.of(parsed.id),
                null);
          }
        }
      } else {
        bias = parsed;
      }
    } else if (bias != null) {
      handleBiasLoss();
    }

    EvidenceResult wickEv = first(evidence, TtfmCapabilities.WICK);
    if (wickEv != null) {
      Wick parsed = parseWick(wickEv);
      boolean isNew = wick == null || !wick.generationId.equals(parsed.generationId);
      wick = parsed;
      if (isNew && state == StrategyState.WICK_MONITORING) {
        transition(
            StrategyState.WICK_CONFIRMED,
            "WICK_CONFIRMED",
            "wick confirmed generation " + parsed.generationId,
            List.of(parsed.evidenceId),
            parsed.generationId);
        transition(
            StrategyState.PROFILE_MONITORING,
            "PROFILE_MONITORING",
            "monitoring fixed H4/M15 profile",
            List.of(parsed.evidenceId),
            parsed.generationId);
      }
    } else if (wick != null) {
      handleWickLoss();
    }

    EvidenceResult contextEv = first(evidence, TtfmCapabilities.CONTEXT);
    EvidenceResult cisdEv = first(evidence, TtfmCapabilities.CISD);
    if (contextEv != null && cisdEv != null) {
      cisd = parseCisd(cisdEv, contextEv);
    } else if (cisd != null) {
      handleCisdLoss();
    }

    EvidenceResult alignmentEv = first(evidence, TtfmCapabilities.ALIGNMENT);
    if (alignmentEv != null) {
      alignment = parseAlignment(alignmentEv);
    } else if (alignment != null) {
      handleAlignmentLoss();
    }

    List<Objective> parsedObjectives = new ArrayList<>();
    for (EvidenceResult item : evidence) {
      if (item.capabilityId().equals(TtfmCapabilities.OBJECTIVE)) {
        parsedObjectives.add(parseObjective(item));
      }
    }
    objectives = parsedObjectives;
    if (state == StrategyState.ENTRY_ARMED
        && armedObjectiveId != null
        && parsedObjectives.stream()
            .noneMatch(objective -> objective.id.equals(armedObjectiveId))) {
      requestCancel("objective consumed");
      transition(
          StrategyState.CANCEL_PENDING,
          "CANCELLED",
          "objective consumed",
          List.of(armedIntent.setupId()),
          wick == null ? null : wick.generationId);
    }
  }

  private boolean unresolved() {
    return switch (state) {
      case ENTRY_ARMED, CANCEL_PENDING, IN_TRADE, EXIT_PENDING -> true;
      default -> false;
    };
  }

  private void handleBiasLoss() {
    bias = null;
    wick = null;
    cisd = null;
    alignment = null;
    objectives = new ArrayList<>();
    switch (state) {
      case ENTRY_ARMED -> {
        requestCancel("bias invalidated");
        transition(
            StrategyState.CANCEL_PENDING,
            "CANCELLED",
            "bias invalidated",
            List.of(profileId),
            null);
      }
      case IN_TRADE -> {
        requestExit("bias invalidated");
        transition(
            StrategyState.EXIT_PENDING,
            "EXIT_REQUESTED",
            "bias invalidated",
            List.of(profileId),
            null);
      }
      case WICK_MONITORING,
          WICK_CONFIRMED,
          PROFILE_MONITORING,
          CONTINUATION_CONFIRMED,
          BIAS_CONFIRMED ->
          transition(
              StrategyState.STOOD_DOWN, "STOOD_DOWN", "bias invalidated", List.of(profileId), null);
      default -> {}
    }
  }

  private void handleWickLoss() {
    wick = null;
    alignment = null;
    if (state == StrategyState.ENTRY_ARMED) {
      requestCancel("wick breached");
      transition(
          StrategyState.CANCEL_PENDING, "CANCELLED", "wick breached", List.of(profileId), null);
    } else if (state == StrategyState.WICK_CONFIRMED
        || state == StrategyState.PROFILE_MONITORING
        || state == StrategyState.CONTINUATION_CONFIRMED) {
      transition(
          StrategyState.WICK_MONITORING,
          "WICK_BREACHED",
          "wick breached; retry evaluation",
          List.of(profileId),
          null);
    }
  }

  private void handleCisdLoss() {
    cisd = null;
    alignment = null;
    if (state == StrategyState.ENTRY_ARMED) {
      requestCancel("CISD close-back");
      transition(
          StrategyState.CANCEL_PENDING,
          "CANCELLED",
          "CISD close-back",
          List.of(profileId),
          wick == null ? null : wick.generationId);
    } else if (state == StrategyState.CONTINUATION_CONFIRMED) {
      transition(
          StrategyState.PROFILE_MONITORING,
          "INVALIDATED",
          "CISD invalidated",
          List.of(profileId),
          wick == null ? null : wick.generationId);
    }
  }

  private void handleAlignmentLoss() {
    alignment = null;
    if (state == StrategyState.ENTRY_ARMED) {
      requestCancel("invalid alignment");
      transition(
          StrategyState.CANCEL_PENDING,
          "CANCELLED",
          "invalid alignment",
          List.of(profileId),
          wick == null ? null : wick.generationId);
    } else if (state == StrategyState.CONTINUATION_CONFIRMED) {
      transition(
          StrategyState.PROFILE_MONITORING,
          "INVALIDATED",
          "invalid alignment",
          List.of(profileId),
          wick == null ? null : wick.generationId);
    }
  }

  private void promoteSessionStart(
      Instant watermark, Optional<TradingSessionCalendar.SessionWindow> window) {
    if (state == StrategyState.BIAS_CONFIRMED
        && bias != null
        && window.isPresent()
        && bias.targetSessionStart.equals(window.get().start())) {
      transition(
          StrategyState.WICK_MONITORING,
          "TRANSITION",
          "target session open",
          List.of(bias.id),
          null);
    }
  }

  // ---------------------------------------------------------------- entry evaluation

  private void evaluateEntry(
      Instant watermark, Optional<TradingSessionCalendar.SessionWindow> sessionWindow) {
    if (bias == null || wick == null || cisd == null || alignment == null) {
      return;
    }
    if (attempts >= config.maxAttemptsPerBias()) {
      return;
    }
    if (!wick.direction.equals(bias.direction)
        || !cisd.direction.equals(bias.direction)
        || !alignment.direction.equals(bias.direction)) {
      return;
    }
    if (!alignment.cisdId.equals(cisd.evidenceId)) {
      return;
    }
    String setupKey =
        profileId
            + "|"
            + bias.id
            + "|"
            + wick.generationId
            + "|"
            + cisd.evidenceId
            + "|"
            + alignment.evidenceId;
    if (consumedSetups.contains(setupKey)) {
      return;
    }
    transition(
        StrategyState.CONTINUATION_CONFIRMED,
        "CONTINUATION_CONFIRMED",
        "continuation confirmed",
        List.of(cisd.evidenceId, alignment.evidenceId),
        wick.generationId);
    GateResult gate = evaluateGates(watermark, sessionWindow, setupKey);
    if (!gate.passed()) {
      consumedSetups.add(setupKey);
      transition(
          StrategyState.PROFILE_MONITORING,
          "REJECTED",
          gate.reason(),
          List.of(cisd.evidenceId, alignment.evidenceId),
          wick.generationId);
      return;
    }
    TradeIntent intent = gate.intent();
    intents.add(intent);
    armedIntent = intent;
    armedSetupKey = setupKey;
    armedObjectivePrice = gate.objectivePrice();
    armedObjectiveId = gate.objectiveId();
    cancelRequested = false;
    cancelReason = null;
    transition(
        StrategyState.ENTRY_ARMED,
        "INTENT_ARMED",
        "all entry gates passed",
        intent.evidenceIds(),
        wick.generationId);
  }

  private GateResult evaluateGates(
      Instant watermark,
      Optional<TradingSessionCalendar.SessionWindow> sessionWindow,
      String setupKey) {
    Direction direction = bias.direction;
    BigDecimal tick = config.tickSize();
    BigDecimal offset = tick.multiply(BigDecimal.valueOf(config.entryOffsetTicks()));
    BigDecimal trigger =
        direction == Direction.LONG
            ? cisd.confirmationHigh.add(offset)
            : cisd.confirmationLow.subtract(offset);
    BigDecimal buffer = tick.multiply(BigDecimal.valueOf(config.stopBufferTicks()));
    BigDecimal stop =
        direction == Direction.LONG
            ? cisd.protectedExtreme.subtract(buffer)
            : cisd.protectedExtreme.add(buffer);
    BigDecimal risk = direction == Direction.LONG ? trigger.subtract(stop) : stop.subtract(trigger);
    BigDecimal minStop = tick.multiply(BigDecimal.valueOf(config.minStopTicks()));
    if (risk.signum() <= 0 || risk.compareTo(minStop) < 0) {
      return GateResult.reject("minimum stop not met");
    }
    Optional<Objective> objective = selectObjective(direction, trigger);
    if (objective.isEmpty()) {
      return GateResult.reject("no eligible objective");
    }
    BigDecimal objectivePrice = objective.get().price;
    String objectiveId = objective.get().id;
    BigDecimal reward =
        direction == Direction.LONG
            ? objectivePrice.subtract(trigger)
            : trigger.subtract(objectivePrice);
    BigDecimal requiredRoom = config.minRoomR().max(config.targetR()).multiply(risk);
    if (reward.signum() <= 0 || reward.compareTo(requiredRoom) < 0) {
      return GateResult.reject("insufficient objective room");
    }
    Instant decisionTime = watermark;
    Instant entryCutoffInstant = entryCutoff(watermark);
    Instant expiry = min(alignment.windowEnd, entryCutoffInstant);
    if (sessionWindow.isPresent()) {
      expiry = min(expiry, sessionWindow.get().end());
    }
    if (!decisionTime.isBefore(expiry)) {
      return GateResult.reject("no remaining time");
    }
    if (sessionWindow.isPresent()) {
      Instant flattenDeadline =
          sessionWindow.get().end().minusSeconds(config.flattenLeadMinutes() * 60L);
      if (!decisionTime.isBefore(flattenDeadline)) {
        return GateResult.reject("entry banned before close");
      }
    }
    if (staleTrigger(direction, trigger, decisionTime)) {
      return GateResult.reject("stale trigger reuse");
    }
    BigDecimal target =
        normalizePrice(
            direction == Direction.LONG
                ? trigger.add(config.targetR().multiply(risk))
                : trigger.subtract(config.targetR().multiply(risk)));
    String intentId = "intent:" + setupKey;
    List<String> evidenceIds =
        List.of(
            bias.id, wick.evidenceId, cisd.evidenceId, alignment.evidenceId, objective.get().id);
    TradeIntent intent =
        new TradeIntent(
            intentId,
            profileId,
            contractId(),
            direction,
            "RESTING_STOP",
            trigger,
            stop,
            target,
            config.quantity(),
            decisionTime,
            expiry,
            setupKey,
            evidenceIds);
    return GateResult.pass(intent, objectivePrice, objectiveId);
  }

  private String contractId() {
    return config.contractId();
  }

  private BigDecimal normalizePrice(BigDecimal value) {
    int scale = Math.max(0, config.tickSize().scale());
    return value.setScale(scale, RoundingMode.HALF_UP);
  }

  private Instant entryCutoff(Instant watermark) {
    ZonedDateTime local = ZonedDateTime.ofInstant(watermark, calendar.zone());
    LocalDate date = local.toLocalDate();
    return date.atTime(config.entryCutoff()).atZone(calendar.zone()).toInstant();
  }

  private static Instant min(Instant a, Instant b) {
    return a.isBefore(b) ? a : b;
  }

  private boolean staleTrigger(Direction direction, BigDecimal trigger, Instant decisionTime) {
    for (CandleBar bar : sessionM1Bars) {
      if (!bar.end().isAfter(cisd.availableAt) || bar.end().isAfter(decisionTime)) {
        continue;
      }
      if (direction == Direction.LONG && bar.high().compareTo(trigger) >= 0) {
        return true;
      }
      if (direction == Direction.SHORT && bar.low().compareTo(trigger) <= 0) {
        return true;
      }
    }
    return false;
  }

  private Optional<Objective> selectObjective(Direction direction, BigDecimal trigger) {
    return objectives.stream()
        .filter(objective -> objective.direction == direction)
        .filter(objective ->
            direction == Direction.LONG
                ? objective.price.compareTo(trigger) > 0
                : objective.price.compareTo(trigger) < 0)
        .min((a, b) ->
            direction == Direction.LONG ? a.price.compareTo(b.price) : b.price.compareTo(a.price));
  }

  // ---------------------------------------------------------------- parsing

  private static EvidenceResult first(
      List<EvidenceResult> evidence, com.melg.trading.core.analysis.CapabilityId id) {
    return evidence.stream()
        .filter(item -> item.capabilityId().equals(id))
        .findFirst()
        .orElse(null);
  }

  private static BigDecimal decimal(EvidenceResult item, String key) {
    return new BigDecimal(item.attributes().get(key));
  }

  private Bias parseBias(EvidenceResult item) {
    return new Bias(
        item.evidenceId(),
        Direction.valueOf(item.direction()),
        decimal(item, "eq"),
        decimal(item, "range"),
        item.availableAt(),
        Instant.parse(item.attributes().get("targetSessionStart")),
        Instant.parse(item.attributes().get("targetSessionEnd")));
  }

  private Wick parseWick(EvidenceResult item) {
    return new Wick(
        item.evidenceId(),
        Direction.valueOf(item.direction()),
        decimal(item, "extreme"),
        item.availableAt(),
        item.parentId(),
        item.generationId());
  }

  private Cisd parseCisd(EvidenceResult cisdItem, EvidenceResult contextItem) {
    return new Cisd(
        cisdItem.evidenceId(),
        Direction.valueOf(cisdItem.direction()),
        decimal(cisdItem, "level"),
        decimal(cisdItem, "confirmationHigh"),
        decimal(cisdItem, "confirmationLow"),
        decimal(cisdItem, "protectedExtreme"),
        cisdItem.availableAt(),
        contextItem.evidenceId());
  }

  private Alignment parseAlignment(EvidenceResult item) {
    return new Alignment(
        item.evidenceId(),
        Direction.valueOf(item.direction()),
        Instant.parse(item.attributes().get("windowEnd")),
        Instant.parse(item.attributes().get("h4End")),
        item.attributes().get("cisdId"));
  }

  private Objective parseObjective(EvidenceResult item) {
    return new Objective(
        item.evidenceId(),
        Direction.valueOf(item.direction()),
        decimal(item, "price"),
        item.availableAt());
  }

  // ---------------------------------------------------------------- evidence observations

  private List<StrategyEvidenceObservation> observations(List<EvidenceResult> evidence) {
    List<StrategyEvidenceObservation> observations = new ArrayList<>();
    for (var capability : TtfmCapabilities.ALL) {
      List<EvidenceResult> matches =
          evidence.stream().filter(item -> item.capabilityId().equals(capability)).toList();
      if (!matches.isEmpty()) {
        for (EvidenceResult match : matches) {
          observations.add(
              new StrategyEvidenceObservation(
                  capability,
                  EvidenceClassification.MATCH,
                  match.evidenceId(),
                  match.availableAt(),
                  match.sourceBars(),
                  match.parentId(),
                  match.generationId(),
                  match.validUntil()));
        }
      } else {
        observations.add(
            new StrategyEvidenceObservation(
                capability,
                classificationWhenAbsent(capability),
                null,
                null,
                List.of(),
                null,
                null,
                null));
      }
    }
    return observations;
  }

  private EvidenceClassification classificationWhenAbsent(
      com.melg.trading.core.analysis.CapabilityId capability) {
    boolean insufficient =
        switch (capability.value()) {
          case "ttfm.bias.v1" -> dailySeen < 20;
          case "ttfm.wick.v1" -> m1Seen < 1 || h4Seen < 2;
          case "ttfm.context.v1", "ttfm.cisd.v1" -> m15Seen < 20;
          case "ttfm.alignment.v1" -> h4Seen < 2;
          case "ttfm.objective.v1" -> dailySeen < 1;
          default -> true;
        };
    return insufficient
        ? EvidenceClassification.INSUFFICIENT_HISTORY
        : EvidenceClassification.NO_MATCH;
  }

  // ---------------------------------------------------------------- helpers

  private void requestCancel(String reason) {
    if (cancelRequested || armedIntent == null) {
      return;
    }
    cancelRequested = true;
    cancelReason = reason;
    protectiveRequests.add(
        new ProtectiveRequest(
            "cancel:" + armedIntent.intentId(),
            profileId,
            armedIntent.contractId(),
            ProtectiveAction.CANCEL_ENTRY,
            armedIntent.intentId(),
            currentWatermark,
            reason));
  }

  private void requestExit(String reason) {
    if (protectionRetained && exitRequestedPrice != null) {
      return;
    }
    protectionRetained = true;
    exitRequestedPrice = fillPrice;
    protectiveRequests.add(
        new ProtectiveRequest(
            "exit:" + (armedIntent == null ? profileId : armedIntent.intentId()),
            profileId,
            armedIntent == null ? contractId() : armedIntent.contractId(),
            ProtectiveAction.EXIT_POSITION,
            armedIntent == null ? "position" : armedIntent.intentId(),
            currentWatermark,
            reason));
  }

  private void transition(
      StrategyState next,
      String outcome,
      String reason,
      List<String> evidenceIds,
      String generationId) {
    StrategyState previous = state;
    state = next;
    decisions.add(
        new StrategyDecision(
            profileId + ":" + currentWatermark + ":" + decisionCounter++,
            currentWatermark,
            profileId,
            previous,
            next,
            outcome,
            reason,
            evidenceIds,
            generationId));
  }

  private void decision(
      StrategyState next,
      String outcome,
      String reason,
      List<String> evidenceIds,
      String generationId) {
    StrategyState previous = state;
    state = next;
    decisions.add(
        new StrategyDecision(
            profileId + ":" + currentWatermark + ":" + decisionCounter++,
            currentWatermark,
            profileId,
            previous,
            next,
            outcome,
            reason,
            evidenceIds,
            generationId));
  }

  private record Bias(
      String id,
      Direction direction,
      BigDecimal eq,
      BigDecimal range,
      Instant availableAt,
      Instant targetSessionStart,
      Instant targetSessionEnd) {}

  private record Wick(
      String evidenceId,
      Direction direction,
      BigDecimal extreme,
      Instant availableAt,
      String biasId,
      String generationId) {}

  private record Cisd(
      String evidenceId,
      Direction direction,
      BigDecimal level,
      BigDecimal confirmationHigh,
      BigDecimal confirmationLow,
      BigDecimal protectedExtreme,
      Instant availableAt,
      String contextId) {}

  private record Alignment(
      String evidenceId, Direction direction, Instant windowEnd, Instant h4End, String cisdId) {}

  private record Objective(String id, Direction direction, BigDecimal price, Instant availableAt) {}

  private record GateResult(
      boolean passed,
      String reason,
      TradeIntent intent,
      BigDecimal objectivePrice,
      String objectiveId) {
    static GateResult pass(TradeIntent intent, BigDecimal objective, String objectiveId) {
      return new GateResult(true, null, intent, objective, objectiveId);
    }

    static GateResult reject(String reason) {
      return new GateResult(false, reason, null, null, null);
    }
  }
}
