package com.melg.trading.app.baseline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.backtesting.BacktestingEngine;
import com.melg.trading.backtesting.PassthroughBarAggregation;
import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.backtesting.warmup.WarmupReport;
import com.melg.trading.backtesting.warmup.WarmupRequest;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisBatch;
import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestRequest;
import com.melg.trading.core.backtesting.BacktestResult;
import com.melg.trading.core.backtesting.InputIdentities;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.backtesting.RunProvenance;
import com.melg.trading.core.backtesting.WarmupRequirement;
import com.melg.trading.core.backtesting.WarmupSession;
import com.melg.trading.core.strategy.ArbitrationResult;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import com.melg.trading.strategies.SameWatermarkArbiter;
import com.melg.trading.strategies.StrategyEngine;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.TtfmProfileConfig;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pins the E05/E08 baseline experiment over synthetic fixtures only (no licensed data): the E08
 * all-disabled control yields zero orders (AC-TP15-007), a zero-trade E05 November run completes
 * rather than failing (D-R6 / AC-TP15-009), undefined metrics stay null-with-reason (T25 /
 * AC-TP15-002), a failing run reports an honest FAILED disposition with diagnostics (R27), and the
 * frozen-config artifact is persisted before any evaluation trade is inspected (D09 /
 * INV-TP15-001).
 */
class BaselineExperimentTest {
  private static final String CONTRACT = "MNQ-SYNTHETIC";
  private static final String PROFILE = TtfmProfileConfig.PROFILE_ID;
  private static final Instant T1 = Instant.parse("2026-11-02T14:31:00Z");

  @TempDir Path results;

  @Test
  void experimentSelectionWiresStrategyEnablement() {
    BaselineExperiment experiment = experiment();
    assertEquals(List.of(PROFILE), experiment.enabledProfileIds(BaselineExperimentId.E05));
    assertEquals(List.of(), experiment.enabledProfileIds(BaselineExperimentId.E08));
  }

  @Test
  void e08ZeroOrderControlYieldsZeroOrders() throws Exception {
    BaselineExperiment experiment = experiment();
    assertTrue(experiment.enabledProfileIds(BaselineExperimentId.E08).isEmpty());
    Path parent = Files.createDirectories(results.resolve("e08"));
    BaselineRequest request =
        baselineRequest(
            parent,
            warmupRequest(),
            () -> Stream.of(bar(T1, "21500.00")),
            strategyDelivery(StrategyPlan.empty()));

    BaselineOutcome outcome = experiment.run(BaselineExperimentId.E08, request);

    assertEquals(BaselineOutcome.Disposition.COMPLETED, outcome.disposition());
    BacktestResult result = outcome.result();
    assertNotNull(result);
    assertEquals(0, result.orderCount());
    assertTrue(result.orders().isEmpty());
    assertTrue(result.trades().isEmpty());
  }

  @Test
  void zeroTradeNovemberCompletes() throws Exception {
    BaselineExperiment experiment = experiment();
    Path parent = Files.createDirectories(results.resolve("zero-trade"));
    BaselineRequest request =
        baselineRequest(
            parent, warmupRequest(), () -> Stream.of(bar(T1, "21500.00")), new EmptyPort());

    BaselineOutcome outcome = experiment.run(BaselineExperimentId.E05, request);

    // D-R6: a zero-entry E05 November run is a G4 pass — COMPLETED, not FAILED.
    assertEquals(BaselineOutcome.Disposition.COMPLETED, outcome.disposition());
    assertEquals(BaselinePhase.FINALIZING, outcome.terminalPhase());
    assertNull(outcome.diagnostics());
    BacktestResult result = outcome.result();
    assertNotNull(result);
    assertEquals(0, result.orderCount());
    assertTrue(result.trades().isEmpty());
  }

  @Test
  void undefinedMetricsCarryReason() throws Exception {
    BaselineExperiment experiment = experiment();
    Path parent = Files.createDirectories(results.resolve("undefined-metrics"));
    BaselineRequest request =
        baselineRequest(
            parent, warmupRequest(), () -> Stream.of(bar(T1, "21500.00")), new EmptyPort());

    BaselineOutcome outcome = experiment.run(BaselineExperimentId.E05, request);

    assertEquals(BaselineOutcome.Disposition.COMPLETED, outcome.disposition());
    BacktestResult result = outcome.result();
    assertNotNull(result);
    // T25 / INV-TP15-006: with no closed trades the ratio metrics are null, each carrying a reason.
    var metrics = result.metrics();
    assertNull(metrics.winRate());
    assertTrue(metrics.winRateNullReason() != null && !metrics.winRateNullReason().isBlank());
    assertNull(metrics.profitFactor());
    assertTrue(
        metrics.profitFactorNullReason() != null && !metrics.profitFactorNullReason().isBlank());
    assertNull(metrics.netExpectancyR());
    assertTrue(
        metrics.netExpectancyNullReason() != null && !metrics.netExpectancyNullReason().isBlank());
    // The reason codes travel through the published report path, not just the in-memory metrics.
    JsonNode published =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(result.runDirectory().resolve("backtest-results.json")));
    assertTrue(published.get("winRate").isNull());
    assertNotNull(published.get("winRateNullReason").asString());
  }

  @Test
  void dispositionIsHonest() throws Exception {
    BaselineExperiment experiment = experiment();
    Path parent = Files.createDirectories(results.resolve("failed"));
    BarSource failingSource =
        () -> {
          throw new IllegalStateException("synthetic bar reader failure");
        };
    BaselineRequest request =
        baselineRequest(parent, warmupRequest(), failingSource, new EmptyPort());

    BaselineOutcome outcome = experiment.run(BaselineExperimentId.E05, request);

    // R27: a failing run is reported honestly — FAILED with diagnostics, no silent success.
    assertEquals(BaselineOutcome.Disposition.FAILED, outcome.disposition());
    assertTrue(outcome.diagnostics().contains("synthetic bar reader failure"));
    assertNull(outcome.result());
    // D09: the frozen config remains available for audit even when the run fails.
    assertNotNull(outcome.frozenConfig());
    assertTrue(Files.exists(parent.resolve("frozen-config.json")));
  }

  @Test
  void frozenConfigEmittedBeforeEvaluation() throws Exception {
    BaselineExperiment experiment = experiment();
    Path parent = Files.createDirectories(results.resolve("frozen"));
    Path frozenConfigPath = parent.resolve("frozen-config.json");
    FrozenConfigObservingPort port = new FrozenConfigObservingPort(frozenConfigPath);
    BaselineRequest request =
        baselineRequest(parent, warmupRequest(), () -> Stream.of(bar(T1, "21500.00")), port);
    FrozenEvaluationConfig config = request.frozenConfig();

    BaselineOutcome outcome = experiment.run(BaselineExperimentId.E05, request);

    assertEquals(BaselineOutcome.Disposition.COMPLETED, outcome.disposition());
    // D09 / INV-TP15-001: the frozen-config artifact exists before the first evaluation trade.
    assertTrue(
        port.presentAtFirstEvaluation, "frozen-config.json must be written before evaluation");
    assertTrue(Files.exists(frozenConfigPath));
    JsonNode json = JsonMapper.builder().build().readTree(Files.readString(frozenConfigPath));
    assertEquals(config.freezeHash(), json.get("freezeHash").asString());
    assertEquals(config.rightsReference(), json.get("rightsReference").asString());
    assertEquals(PROFILE, json.get("profileId").asString());
  }

  @Test
  void frozenConfigWriteFailureYieldsFailedNotThrow() throws Exception {
    BaselineExperiment experiment = experiment();
    // A file (not a directory) at the results-parent location makes the frozen-config write fail.
    Path blocker = results.resolve("blocker");
    Files.writeString(blocker, "not a directory");
    Path badParent = blocker.resolve("sub");
    BaselineRequest request =
        baselineRequest(
            badParent, warmupRequest(), () -> Stream.of(bar(T1, "21500.00")), new EmptyPort());

    BaselineOutcome outcome = experiment.run(BaselineExperimentId.E05, request);

    // R27 / D09: a frozen-config write failure is an honest FAILED at VALIDATING, not a thrown
    // IOException, and the frozen config stays available for audit.
    assertEquals(BaselineOutcome.Disposition.FAILED, outcome.disposition());
    assertEquals(BaselinePhase.VALIDATING, outcome.terminalPhase());
    assertNotNull(outcome.diagnostics());
    assertNull(outcome.result());
    assertNotNull(outcome.frozenConfig());
  }

  private BaselineExperiment experiment() {
    BaselineRunLifecycle lifecycle =
        new BaselineRunLifecycle(
            BaselineRunLifecycle::validateInputs,
            ignored -> readyWarmupReport(),
            new BacktestingEngine(new ReplayCoordinator())::execute);
    return new BaselineExperiment(lifecycle);
  }

  private static BaselineRequest baselineRequest(
      Path resultsParent, WarmupRequest warmup, BarSource source, BacktestEvaluationPort port) {
    return new BaselineRequest(
        frozenConfig(),
        backtestRequest(resultsParent),
        warmup,
        source,
        new PassthroughBarAggregation(),
        port);
  }

  private static FrozenEvaluationConfig frozenConfig() {
    return FrozenEvaluationConfig.freeze(
        Instant.parse("2026-11-01T00:00:00Z"),
        Instant.parse("2026-12-01T00:00:00Z"),
        "plan-6da1037099049b72",
        "21662925-dca5-4ce8-b615-ae94bebad7b4",
        PROFILE,
        "v0.7",
        "d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860",
        "MASSIVE-TOS-2026-11-24/2026-11-03",
        "TRADE_PRICE_PROXY_V1");
  }

  private static BacktestRequest backtestRequest(Path resultsParent) {
    return new BacktestRequest(
        new BacktestConfiguration(
            new BigDecimal("10000.00"),
            1,
            1,
            1,
            new BigDecimal("0.40"),
            1,
            1,
            BacktestConfiguration.TRADE_PRICE_PROXY,
            BacktestConfiguration.STOP_FIRST,
            BacktestConfiguration.STRICT_TRADE_THROUGH,
            BacktestConfiguration.MARK_OPEN_AND_FLAG,
            BacktestConfiguration.REJECT_OPPOSING,
            null),
        new InstrumentFacts(
            CONTRACT, "MNQ", "NQ", new BigDecimal("0.25"), new BigDecimal("2.00"), "USD"),
        new InputIdentities("a".repeat(64), "a".repeat(64), "a".repeat(64), "SYNTH-CALENDAR-v1"),
        "semantic=synthetic-baseline\nbacktesting.quantity=1",
        new RunProvenance(
            List.of(PROFILE),
            List.of("1"),
            List.of("1"),
            Map.of("ttfm.bias.v1", "ttfm-detectors"),
            "0.1.0"),
        resultsParent);
  }

  private static WarmupRequest warmupRequest() {
    List<WarmupSession> sessions =
        List.of(session(LocalDate.of(2026, 10, 30)), session(LocalDate.of(2026, 11, 2)));
    return new WarmupRequest(
        CONTRACT,
        "SYNTH-CALENDAR-v1",
        "d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860",
        LocalDate.of(2026, 10, 30),
        LocalDate.of(2026, 11, 2),
        new WarmupRequirement(PROFILE, "v0.7", 1, 1, 1, 1, 1),
        sessions,
        schedules(sessions),
        List.of());
  }

  private static WarmupSession session(LocalDate date) {
    Instant open = Instant.parse(date + "T14:00:00Z");
    return new WarmupSession(date, List.of(new SessionWindow(open, open.plusSeconds(3600))));
  }

  private static Map<Timeframe, List<SessionWindow>> schedules(List<WarmupSession> sessions) {
    List<SessionWindow> windows =
        sessions.stream().flatMap(session -> session.intervals().stream()).toList();
    return Map.of(
        Timeframe.MINUTE_15, windows,
        Timeframe.HOUR_1, windows,
        Timeframe.HOUR_4, windows);
  }

  private static WarmupReport readyWarmupReport() {
    return new WarmupReport(
        CONTRACT,
        PROFILE,
        "v0.7",
        "SYNTH-CALENDAR-v1",
        "d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860",
        LocalDate.of(2026, 10, 30),
        LocalDate.of(2026, 10, 30),
        Optional.of(Instant.parse("2026-10-30T14:00:00Z")),
        LocalDate.of(2026, 11, 2),
        Instant.parse("2026-11-02T14:00:00Z"),
        WarmupReport.Status.READY,
        0,
        List.of(new WarmupReport.Dependency("DAILY_BIAS_POI", "D1", 1, 1, 1, true, "OK")),
        List.of());
  }

  private static CandleBar bar(Instant end, String price) {
    return new CandleBar(
        CONTRACT,
        Timeframe.MINUTE_1,
        end.minusSeconds(60),
        end,
        end,
        end.getEpochSecond(),
        new BigDecimal(price),
        new BigDecimal(price),
        new BigDecimal(price),
        new BigDecimal(price),
        1,
        false);
  }

  /**
   * Evaluation port backed by a real StrategyEngine so strategy disablement is exercised for real.
   */
  private static BacktestEvaluationPort strategyDelivery(StrategyPlan plan) {
    StrategyEngine engine = new StrategyEngine(plan, new SameWatermarkArbiter());
    return new BacktestEvaluationPort() {
      @Override
      public void onSnapshot(MarketSnapshot snapshot) {}

      @Override
      public AnalysisBatch analyze(MarketSnapshot snapshot) {
        return new AnalysisBatch(snapshot, List.of(), List.of());
      }

      @Override
      public StrategyEvaluationBatch evaluateStrategies(
          AnalysisBatch analysis, List<ExecutionReport> reports, Set<String> exposedContracts) {
        StrategyInput input =
            new StrategyInput(
                analysis.snapshot(), analysis.results(), analysis.evidence(), List.of());
        return engine.evaluate(input, exposedContracts);
      }
    };
  }

  private static final class EmptyPort implements BacktestEvaluationPort {
    @Override
    public void onSnapshot(MarketSnapshot snapshot) {}

    @Override
    public AnalysisBatch analyze(MarketSnapshot snapshot) {
      return new AnalysisBatch(snapshot, List.of(), List.of());
    }

    @Override
    public StrategyEvaluationBatch evaluateStrategies(
        AnalysisBatch analysis, List<ExecutionReport> reports, Set<String> exposedContracts) {
      return new StrategyEvaluationBatch(
          analysis.snapshot().watermark(), List.of(), new ArbitrationResult(List.of()), List.of());
    }
  }

  /** Records whether the frozen-config artifact already exists at the first evaluation trade. */
  private static final class FrozenConfigObservingPort implements BacktestEvaluationPort {
    private final Path frozenConfigPath;
    private boolean observed;
    private boolean presentAtFirstEvaluation;

    FrozenConfigObservingPort(Path frozenConfigPath) {
      this.frozenConfigPath = frozenConfigPath;
    }

    @Override
    public void onSnapshot(MarketSnapshot snapshot) {}

    @Override
    public AnalysisBatch analyze(MarketSnapshot snapshot) {
      return new AnalysisBatch(snapshot, List.of(), List.of());
    }

    @Override
    public StrategyEvaluationBatch evaluateStrategies(
        AnalysisBatch analysis, List<ExecutionReport> reports, Set<String> exposedContracts) {
      if (!observed) {
        observed = true;
        presentAtFirstEvaluation = Files.exists(frozenConfigPath);
      }
      return new StrategyEvaluationBatch(
          analysis.snapshot().watermark(), List.of(), new ArbitrationResult(List.of()), List.of());
    }
  }
}
