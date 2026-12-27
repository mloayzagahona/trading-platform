package com.melg.trading.app.baseline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.backtesting.BacktestingEngine;
import com.melg.trading.backtesting.PassthroughBarAggregation;
import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.backtesting.warmup.WarmupReadiness;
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
import com.melg.trading.core.backtesting.OpenPosition;
import com.melg.trading.core.backtesting.OrderRole;
import com.melg.trading.core.backtesting.RunProvenance;
import com.melg.trading.core.backtesting.WarmupRequirement;
import com.melg.trading.core.backtesting.WarmupSession;
import com.melg.trading.core.strategy.ArbitrationDecision;
import com.melg.trading.core.strategy.ArbitrationResult;
import com.melg.trading.core.strategy.ArbitrationStatus;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.ProfileEvaluation;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.TradeIntent;
import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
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
 * Pins the four-phase baseline lifecycle over synthetic fixtures only (no licensed data): strict
 * VALIDATING→WARMING→REPLAYING→FINALIZING progression, warmup-not-ready blocking with zero orders
 * (OPEN-01 / EX-TP15-02), end-of-data open marking without fabricated exits (R22 / AC-TP15-006),
 * and fatal reader failure with no successful publication (R30 / AC-TP15-008).
 */
class BaselineRunLifecycleTest {
  private static final String CONTRACT = "MNQ-SYNTHETIC";
  private static final String PROFILE = "TTFM_2027_POC_FIXED_H4_M15";
  private static final Instant T1 = Instant.parse("2026-11-02T14:31:00Z");
  private static final Instant T2 = T1.plusSeconds(60);

  @TempDir Path results;

  @Test
  void lifecycleTransitionsThroughAllFourPhases() throws Exception {
    Path parent = Files.createDirectories(results.resolve("happy"));
    BaselineRequest request =
        baselineRequest(
            parent, warmupRequest(), () -> Stream.of(bar(T1, "21500.00")), new EmptyPort());

    BaselineOutcome outcome = lifecycleWithReadyWarmup().run(request);

    assertEquals(BaselineOutcome.Disposition.COMPLETED, outcome.disposition());
    assertEquals(BaselinePhase.FINALIZING, outcome.terminalPhase());
    assertNull(outcome.diagnostics());
    // VALIDATING emitted the frozen-config record before any replay or trade inspection.
    assertNotNull(outcome.frozenConfig());
    assertTrue(outcome.frozenConfig().freezeHash().matches("[0-9a-f]{64}"));
    assertEquals(Instant.parse("2026-11-01T00:00:00Z"), outcome.frozenConfig().evaluationStart());
    BacktestResult result = outcome.result();
    assertNotNull(result);
    assertEquals(0, result.orderCount());
    // REPLAYING drove the run and FINALIZING published the §9 artifact set.
    assertTrue(Files.isDirectory(result.runDirectory()));
    assertEquals("COMPLETED", manifestStatus(result.runDirectory()));
    assertTrue(Files.exists(result.runDirectory().resolve("backtest-results.json")));
    assertTrue(Files.exists(result.runDirectory().resolve("trades.csv")));
  }

  @Test
  void warmupNotReadyBlocksRunWithZeroOrders() throws Exception {
    Path parent = Files.createDirectories(results.resolve("blocked"));
    List<String> replayInvocations = new ArrayList<>();
    BaselineRunLifecycle lifecycle =
        new BaselineRunLifecycle(
            BaselineRunLifecycle::validateInputs,
            new WarmupReadiness()::evaluate,
            (request, source, aggregation, port) -> {
              replayInvocations.add("replay");
              return new BacktestingEngine(new ReplayCoordinator())
                  .execute(request, source, aggregation, port);
            });
    // OPEN-01 shape: the 2026-11-02 boundary needs lookback to ≈2026-09-28, but the certified
    // dataset starts 2026-10-30 and supplies no history before the boundary.
    BaselineRequest request =
        baselineRequest(parent, open01WarmupRequest(), () -> Stream.of(), new EmptyPort());

    BaselineOutcome outcome = lifecycle.run(request);

    assertEquals(BaselineOutcome.Disposition.BLOCKED, outcome.disposition());
    assertEquals(BaselinePhase.WARMING, outcome.terminalPhase());
    assertNull(outcome.result());
    assertTrue(replayInvocations.isEmpty());
    assertTrue(outcome.diagnostics().contains("WARMUP_NOT_READY"));
    assertTrue(outcome.diagnostics().contains("INSUFFICIENT_DAILY_BIAS_POI"));
    assertNotNull(outcome.frozenConfig());
    // No run directory was reserved or published: zero orders, zero evaluation trades inspected.
    assertTrue(runDirectories(parent).isEmpty());
  }

  @Test
  void endOfDataMarksOpenWithoutFabricatedExit() throws Exception {
    Path parent = Files.createDirectories(results.resolve("open"));
    List<CandleBar> bars =
        List.of(
            bar(T1, "21499.00", "21500.00", "21499.00", "21500.00"),
            bar(T2, "21500.00", "21500.50", "21499.00", "21500.00"));
    BaselineRequest request =
        baselineRequest(parent, warmupRequest(), () -> bars.stream(), new EntryPort(T1));

    BaselineOutcome outcome = lifecycleWithReadyWarmup().run(request);

    assertEquals(BaselineOutcome.Disposition.COMPLETED, outcome.disposition());
    BacktestResult result = outcome.result();
    OpenPosition open = result.openPosition();
    assertNotNull(open);
    assertEquals(Direction.LONG, open.direction());
    assertEquals(new BigDecimal("21500.25"), open.entryPrice());
    assertNotNull(result.metrics().openPosition());
    // R22: the open exposure is marked and flagged; no fabricated exit fill or trade appears.
    assertTrue(result.trades().isEmpty());
    assertEquals(1, result.fills().size());
    assertEquals(OrderRole.ENTRY, result.fills().getFirst().role());
    assertTrue(result.events().stream().noneMatch(event -> event.type().equals("FLAT_CONFIRMED")));
    assertEquals(T2, open.markWatermark());
    assertEquals(new BigDecimal("21500.00"), open.markPrice());
    assertEquals(new BigDecimal("-0.50"), open.unrealizedGrossPnl());
  }

  @Test
  void fatalReaderFailureYieldsFailedNoPublication() throws Exception {
    Path parent = Files.createDirectories(results.resolve("fatal"));
    BarSource failingSource =
        () -> {
          throw new IllegalStateException("synthetic bar reader failure");
        };
    BaselineRequest request =
        baselineRequest(parent, warmupRequest(), failingSource, new EmptyPort());

    BaselineOutcome outcome = lifecycleWithReadyWarmup().run(request);

    assertEquals(BaselineOutcome.Disposition.FAILED, outcome.disposition());
    assertEquals(BaselinePhase.REPLAYING, outcome.terminalPhase());
    assertTrue(outcome.diagnostics().contains("synthetic bar reader failure"));
    assertNull(outcome.result());
    assertNotNull(outcome.frozenConfig());
    // R30: only the failed manifest exists; no successful publication artifacts.
    List<Path> runDirs = runDirectories(parent);
    assertEquals(1, runDirs.size());
    Path runDir = runDirs.getFirst();
    assertEquals("FAILED", manifestStatus(runDir));
    assertFalse(Files.exists(runDir.resolve("backtest-results.json")));
    assertFalse(Files.exists(runDir.resolve("trades.csv")));
    assertFalse(Files.exists(runDir.resolve("fills.csv")));
  }

  private BaselineRunLifecycle lifecycleWithReadyWarmup() {
    return new BaselineRunLifecycle(
        BaselineRunLifecycle::validateInputs,
        ignored -> readyWarmupReport(),
        new BacktestingEngine(new ReplayCoordinator())::execute);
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

  private static WarmupRequest open01WarmupRequest() {
    List<WarmupSession> sessions =
        List.of(
            session(LocalDate.of(2026, 10, 30)),
            session(LocalDate.of(2026, 11, 1)),
            session(LocalDate.of(2026, 11, 2)));
    return new WarmupRequest(
        CONTRACT,
        "SYNTH-CALENDAR-v1",
        "d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860",
        LocalDate.of(2026, 9, 28),
        LocalDate.of(2026, 11, 2),
        new WarmupRequirement(PROFILE, "v0.7", 25, 1, 1, 1, 1),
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
    return bar(end, price, price, price, price);
  }

  private static CandleBar bar(Instant end, String open, String high, String low, String close) {
    return new CandleBar(
        CONTRACT,
        Timeframe.MINUTE_1,
        end.minusSeconds(60),
        end,
        end,
        end.getEpochSecond(),
        new BigDecimal(open),
        new BigDecimal(high),
        new BigDecimal(low),
        new BigDecimal(close),
        1,
        false);
  }

  private static String manifestStatus(Path runDir) throws Exception {
    JsonNode manifest =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(runDir.resolve("run-manifest.json")));
    return manifest.get("status").asString();
  }

  private static List<Path> runDirectories(Path parent) throws Exception {
    try (var entries = Files.list(parent)) {
      return entries
          .filter(entry -> entry.getFileName().toString().matches("run-\\d{4,}"))
          .sorted()
          .toList();
    }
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

  private static final class EntryPort implements BacktestEvaluationPort {
    private final Instant entryAt;

    EntryPort(Instant entryAt) {
      this.entryAt = entryAt;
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
      Instant watermark = analysis.snapshot().watermark();
      if (!watermark.equals(entryAt)) {
        return new StrategyEvaluationBatch(
            watermark, List.of(), new ArbitrationResult(List.of()), List.of());
      }
      TradeIntent intent =
          new TradeIntent(
              "open-position",
              PROFILE,
              CONTRACT,
              Direction.LONG,
              "RESTING_STOP",
              new BigDecimal("21500.00"),
              new BigDecimal("21498.00"),
              new BigDecimal("21510.00"),
              1,
              entryAt,
              entryAt.plusSeconds(3600),
              "setup:open-position",
              List.of("ev1", "ev2"));
      return new StrategyEvaluationBatch(
          watermark,
          List.of(
              new ProfileEvaluation(
                  PROFILE, new StrategyOutcome(List.of(), List.of(intent), List.of(), List.of()))),
          new ArbitrationResult(
              List.of(
                  new ArbitrationDecision(
                      intent.intentId(), PROFILE, ArbitrationStatus.SELECTED, "selected"))),
          List.of());
    }
  }
}
