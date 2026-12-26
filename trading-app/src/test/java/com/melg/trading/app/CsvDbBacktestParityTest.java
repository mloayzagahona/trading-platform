package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.marketdata.CsvFixtureSnapshot;
import com.melg.trading.app.marketdata.SnapshotBarSource;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.backtesting.InputIdentities;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.ExecutionReportType;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyDecision;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyEvaluationListener;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.StrategyState;
import com.melg.trading.core.strategy.TradeIntent;
import com.melg.trading.marketdata.aggregation.SessionBarAggregator;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.csv.CsvBarSource;
import com.melg.trading.marketdata.provenance.ProvenanceManifestWriter;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** E01/E02 CSV and TimescaleDB domain trace parity with T17/T30 composition checks. */
@Tag("db")
class CsvDbBacktestParityTest {
  private static final Path FIXTURE =
      Path.of("../data/synthetic/valid-session").toAbsolutePath().normalize();
  private static final String CONTRACT = "MNQ-SYNTHETIC";
  private static final String PROFILE = "TP_M1_SYNTHETIC_AT_CLOSE";
  private static final BigDecimal TICK = new BigDecimal("0.25");
  private static final BigDecimal POINT_VALUE = new BigDecimal("2.00");
  private static final Instant START = Instant.parse("2026-01-15T14:30:00Z");
  private static final Instant END = Instant.parse("2026-01-15T21:00:00Z");
  private static final Instant ARM = Instant.parse("2026-01-15T20:59:00Z");
  private static final CsvFixtureSnapshot DATABASE = new CsvFixtureSnapshot();
  private static TimeZone previousTimeZone;

  @TempDir Path base;

  @BeforeAll
  static void provision() throws Exception {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE.start();
  }

  @AfterAll
  static void stop() {
    DATABASE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  private record Run(
      Path runDirectory,
      List<MarketSnapshot> snapshots,
      List<StrategyEvaluationBatch> batches,
      String events,
      String results) {}

  @Test
  void csvAndTimescalePathsProduceEquivalentBacktestTraceWithCompleteWatermark() throws Exception {
    CsvFixtureSnapshot.Published published =
        DATABASE.publish(FIXTURE, base.resolve("acquisition"), "tp-m1-csv-db-parity", CONTRACT);
    Run csv =
        run(
            base.resolve("csv-results"),
            new CsvBarSource(FIXTURE.resolve("bars.csv"), CONTRACT, TICK),
            true);
    Run db =
        run(
            base.resolve("db-results"),
            new SnapshotBarSource(
                published.repository(), published.datasetId(), CONTRACT, START, END),
            true);

    assertFalse(csv.events().isBlank());
    assertEquals(csv.events(), db.events());
    assertLogicalResultsEqual(csv.results(), db.results());
    assertEquals(
        csv.batches().stream().map(StrategyEvaluationBatch::watermark).toList(),
        db.batches().stream().map(StrategyEvaluationBatch::watermark).toList());
    assertEquals(canonicalSnapshots(csv.snapshots()), canonicalSnapshots(db.snapshots()));
    assertCompleteWatermarkAndEventOrder(csv);
    assertCompleteWatermarkAndEventOrder(db);
  }

  @Test
  void disabledSyntheticStrategyYieldsNoIntentsOnEitherPath() throws Exception {
    CsvFixtureSnapshot.Published published =
        DATABASE.publish(
            FIXTURE, base.resolve("acquisition-disabled"), "tp-m1-disabled-parity", CONTRACT);
    Run csv =
        run(
            base.resolve("csv-disabled"),
            new CsvBarSource(FIXTURE.resolve("bars.csv"), CONTRACT, TICK),
            false);
    Run db =
        run(
            base.resolve("db-disabled"),
            new SnapshotBarSource(
                published.repository(), published.datasetId(), CONTRACT, START, END),
            false);

    assertEquals(csv.events(), db.events());
    assertLogicalResultsEqual(csv.results(), db.results());
    assertTrue(csv.batches().stream().allMatch(batch -> batch.evaluations().isEmpty()));
    assertTrue(db.batches().stream().allMatch(batch -> batch.evaluations().isEmpty()));
    assertFalse(csv.events().contains("STRATEGY_DECISION"));
    assertFalse(db.events().contains("STRATEGY_DECISION"));
    assertTrue(csv.snapshots().stream().allMatch(snapshot -> !snapshot.entries().isEmpty()));
  }

  private static void assertCompleteWatermarkAndEventOrder(Run run) throws Exception {
    MarketSnapshot finalSnapshot =
        run.snapshots().stream()
            .filter(snapshot -> snapshot.watermark().equals(END))
            .findFirst()
            .orElseThrow();
    Set<Timeframe> frames =
        finalSnapshot.entries().stream()
            .map(entry -> entry.bar().timeframe())
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(Timeframe.class)));
    assertEquals(
        EnumSet.of(Timeframe.MINUTE_1, Timeframe.HOUR_1, Timeframe.HOUR_4, Timeframe.DAY_1),
        frames);
    assertTrue(
        finalSnapshot.entries().stream()
            .allMatch(
                entry -> entry.closedAt().equals(END) && entry.bar().availableAt().equals(END)));

    List<JsonNode> finalWatermarkEvents =
        Files.readAllLines(run.runDirectory().resolve("events.jsonl")).stream()
            .map(line -> JsonMapper.builder().build().readTree(line))
            .filter(event -> event.get("watermarkUtc").asString().equals(END.toString()))
            .toList();
    int fill = firstIndexOf(finalWatermarkEvents, "EXECUTION_FEEDBACK", "FULL_FILL");
    int decision = firstIndexOf(finalWatermarkEvents, "STRATEGY_DECISION", "FILL_OBSERVED");
    assertTrue(fill >= 0, finalWatermarkEvents.toString());
    assertTrue(decision >= 0, finalWatermarkEvents.toString());
    assertTrue(fill < decision, finalWatermarkEvents.toString());
    assertEquals(
        "ENTRY_ARMED->IN_TRADE FILL_OBSERVED fill feedback",
        finalWatermarkEvents.get(decision).get("detail").asString());
  }

  private static int firstIndexOf(List<JsonNode> events, String type, String detailPart) {
    for (int index = 0; index < events.size(); index++) {
      JsonNode event = events.get(index);
      if (event.get("type").asString().equals(type)
          && event.get("detail").asString().contains(detailPart)) {
        return index;
      }
    }
    return -1;
  }

  private static void assertLogicalResultsEqual(String csv, String db) {
    JsonMapper mapper = JsonMapper.builder().build();
    JsonNode expected = mapper.readTree(csv);
    JsonNode actual = mapper.readTree(db);
    assertTrue(expected.get("canonicalHash").asString().matches("[0-9a-f]{64}"));
    assertTrue(actual.get("canonicalHash").asString().matches("[0-9a-f]{64}"));
    assertJsonEquivalent(expected, actual);
  }

  private static void assertJsonEquivalent(JsonNode expected, JsonNode actual) {
    assertEquals(expected.isObject(), actual.isObject());
    if (expected.isObject()) {
      for (String field : expected.propertyNames()) {
        if (field.equals("canonicalHash")) {
          continue;
        }
        assertTrue(actual.has(field), field);
        assertJsonEquivalent(expected.get(field), actual.get(field));
      }
      assertEquals(expected.propertyNames().size(), actual.propertyNames().size());
      return;
    }
    assertEquals(expected.isArray(), actual.isArray());
    if (expected.isArray()) {
      assertEquals(expected.size(), actual.size());
      for (int index = 0; index < expected.size(); index++) {
        assertJsonEquivalent(expected.get(index), actual.get(index));
      }
      return;
    }
    if (expected.isNumber() && actual.isNumber()) {
      assertEquals(0, expected.decimalValue().compareTo(actual.decimalValue()));
      return;
    }
    assertEquals(expected, actual);
  }

  private static List<String> canonicalSnapshots(List<MarketSnapshot> snapshots) {
    return snapshots.stream()
        .map(snapshot ->
            snapshot.watermark()
                + "|"
                + snapshot.publishedAt()
                + "|"
                + snapshot.entries().stream().map(CsvDbBacktestParityTest::canonicalEntry).toList())
        .toList();
  }

  private static String canonicalEntry(com.melg.trading.core.BarClosed entry) {
    CandleBar bar = entry.bar();
    return String.join(
        "|",
        bar.contractId(),
        bar.timeframe().name(),
        bar.start().toString(),
        bar.end().toString(),
        bar.availableAt().toString(),
        Long.toString(bar.sourceSequence()),
        decimal(bar.open()),
        decimal(bar.high()),
        decimal(bar.low()),
        decimal(bar.close()),
        Long.toString(bar.volume()),
        Boolean.toString(bar.truncated()));
  }

  private static String decimal(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString();
  }

  private Run run(Path resultsDirectory, BarSource source, boolean enableStrategy)
      throws Exception {
    Files.createDirectories(resultsDirectory);
    YamlExchangeCalendar calendar = CalendarLoader.load(FIXTURE.resolve("calendar.yaml"));
    MarketDataProperties properties =
        new MarketDataProperties(
            START.toString(),
            END.toString(),
            FIXTURE.resolve("bars.csv").toString(),
            FIXTURE.resolve("instruments.yaml").toString(),
            FIXTURE.resolve("calendar.yaml").toString(),
            CONTRACT,
            List.of("1m", "1h", "4h", "1d"),
            calendar.version(),
            resultsDirectory.toString());
    BacktestingProperties backtesting =
        new BacktestingProperties(
            "10000.00",
            1,
            1,
            1,
            "0.40",
            1,
            1,
            "TRADE_PRICE_PROXY",
            "STOP_FIRST",
            "STRICT_TRADE_THROUGH",
            "MARK_OPEN_AND_FLAG",
            "REJECT_OPPOSING",
            null,
            null);
    List<MarketSnapshot> snapshots = new ArrayList<>();
    List<StrategyEvaluationBatch> batches = new ArrayList<>();
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton("marketDataProperties", properties);
      beans.registerSingleton("backtestingProperties", backtesting);
      beans.registerSingleton(
          "instrumentFacts", new InstrumentFacts(CONTRACT, "MNQ", "NQ", TICK, POINT_VALUE, "USD"));
      beans.registerSingleton(
          "inputIdentities",
          new InputIdentities(
              InputDigest.sha256(FIXTURE.resolve("bars.csv")),
              InputDigest.sha256(FIXTURE.resolve("instruments.yaml")),
              InputDigest.sha256(FIXTURE.resolve("calendar.yaml")),
              calendar.version()));
      beans.registerSingleton("tradingSessionCalendar", new YamlTradingSessionCalendar(calendar));
      beans.registerSingleton("provenanceManifestWriter", new ProvenanceManifestWriter());
      beans.registerSingleton("testBarSource", source);
      beans.registerSingleton(
          "testAggregation",
          new SessionBarAggregator(
              calendar,
              List.of(Timeframe.MINUTE_1, Timeframe.HOUR_1, Timeframe.HOUR_4, Timeframe.DAY_1),
              new ReplayRange(START, END),
              FIXTURE.resolve("bars.csv")));
      beans.registerSingleton("testSyntheticStrategy", new ClosingSyntheticStrategyProvider());
      beans.registerSingleton("testSnapshotObserver", (MarketSnapshotListener) snapshots::add);
      beans.registerSingleton("testStrategyObserver", (StrategyEvaluationListener) batches::add);
    });
    String[] args =
        enableStrategy
            ? new String[] {"--trading.strategies.enabled-profile-ids=" + PROFILE}
            : new String[0];
    try (var context = application.run(args)) {
      assertTrue(context.isActive());
    }
    Path runDirectory = resultsDirectory.resolve("run-0001");
    return new Run(
        runDirectory,
        List.copyOf(snapshots),
        List.copyOf(batches),
        Files.readString(runDirectory.resolve("events.jsonl")),
        Files.readString(runDirectory.resolve("backtest-results.json")));
  }

  private static final class ClosingSyntheticStrategyProvider implements StrategyProviderFactory {
    @Override
    public StrategyProfileDescriptor descriptor() {
      return new StrategyProfileDescriptor(PROFILE, "1", StrategyApi.CURRENT, 10, Set.of());
    }

    @Override
    public StrategyInstance createInstance() {
      return new ClosingSyntheticStrategy();
    }
  }

  private static final class ClosingSyntheticStrategy implements StrategyInstance {
    private boolean armed;

    @Override
    public StrategyOutcome onSnapshot(StrategyInput input) {
      Instant watermark = input.snapshot().watermark();
      if (watermark.equals(ARM) && !armed) {
        CandleBar bar = m1Bar(input);
        BigDecimal entry = bar.close();
        BigDecimal stop = entry.subtract(new BigDecimal("0.50"));
        BigDecimal target = entry.add(new BigDecimal("1.00"));
        armed = true;
        TradeIntent intent =
            new TradeIntent(
                "intent:" + PROFILE + ":" + bar.end(),
                PROFILE,
                CONTRACT,
                Direction.LONG,
                "RESTING_STOP",
                entry,
                stop,
                target,
                1,
                watermark,
                watermark.plus(Duration.ofHours(1)),
                "setup:" + PROFILE + ":" + bar.end(),
                List.of());
        StrategyDecision decision =
            new StrategyDecision(
                PROFILE + ":" + watermark + ":1",
                watermark,
                PROFILE,
                StrategyState.IDLE,
                StrategyState.ENTRY_ARMED,
                "INTENT_ARMED",
                "synthetic close",
                List.of(),
                null);
        return new StrategyOutcome(List.of(decision), List.of(intent), List.of(), List.of());
      }
      if (watermark.equals(END)
          && armed
          && input.executionReports().stream()
              .anyMatch(report -> report.type() == ExecutionReportType.FULL_FILL)) {
        StrategyDecision decision =
            new StrategyDecision(
                PROFILE + ":" + watermark + ":fill",
                watermark,
                PROFILE,
                StrategyState.ENTRY_ARMED,
                StrategyState.IN_TRADE,
                "FILL_OBSERVED",
                "fill feedback",
                List.of(),
                null);
        return new StrategyOutcome(List.of(decision), List.of(), List.of(), List.of());
      }
      return StrategyOutcome.empty();
    }

    private static CandleBar m1Bar(StrategyInput input) {
      return input.snapshot().entries().stream()
          .map(entry -> entry.bar())
          .filter(bar -> bar.timeframe() == Timeframe.MINUTE_1 && !bar.truncated())
          .findFirst()
          .orElseThrow();
    }
  }
}
