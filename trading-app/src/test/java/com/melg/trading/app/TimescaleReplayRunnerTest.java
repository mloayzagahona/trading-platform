package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.backtesting.BacktestingEngine;
import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.analysis.AnalysisBatch;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestResult;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.core.marketdata.StrictEligibility;
import com.melg.trading.core.strategy.ArbitrationResult;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.instruments.InstrumentMetadata;
import com.melg.trading.marketdata.instruments.InstrumentMetadataLoader;
import com.melg.trading.strategies.StrategyPlan;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.NestedExceptionUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class TimescaleReplayRunnerTest {
  private static final Path FIXTURE = Path.of("..", "data", "synthetic", "valid-session");
  private static final String DATASET_ID = "11111111-1111-1111-1111-111111111111";
  private static final String PROFILE = "tp-m1";
  private static final String CONTRACT = "MNQ-SYNTHETIC";
  private static final String CALENDAR_REVISION = "2026-01";
  private static final String START = "2026-01-15T14:30:00Z";
  private static final String END = "2026-01-15T14:32:00Z";
  private static final Instant T1430 = Instant.parse("2026-01-15T14:30:00Z");
  private static final Instant T1431 = Instant.parse("2026-01-15T14:31:00Z");
  private static final DatasetId PINNED = new DatasetId(DATASET_ID);

  @TempDir Path base;

  @Test
  void runsPinnedReplayAndWritesStandardArtifactsAndManifestIdentity() throws Exception {
    Path results = Files.createDirectories(base.resolve("results"));
    TimescaleReplayProperties properties = properties(results);
    FakeRepository repository =
        repository(
            metadata(PROFILE, "a".repeat(64), "c".repeat(64)),
            List.of(bar(T1430, Quality.COMPLETE), bar(T1431, Quality.COMPLETE)));
    FakePort port = new FakePort();

    BacktestResult result = runner(properties, port).execute(repository);

    Path runDir = result.runDirectory();
    assertEquals(results.resolve("run-0001"), runDir);
    for (String artifact :
        List.of(
            "run-manifest.json",
            "events.jsonl",
            "signals.csv",
            "rejected-signals.csv",
            "orders.csv",
            "fills.csv",
            "trades.csv",
            "equity-curve.csv",
            "backtest-results.json")) {
      assertTrue(Files.isRegularFile(runDir.resolve(artifact)), artifact);
    }
    JsonNode manifest =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(runDir.resolve("run-manifest.json")));
    assertEquals("COMPLETED", manifest.get("status").asString());
    assertEquals(CONTRACT, manifest.get("contractId").asString());
    assertEquals("c".repeat(64), manifest.get("csvSha256").asString());
    assertEquals(
        InputDigest.sha256(FIXTURE.resolve("instruments.yaml")),
        manifest.get("instrumentMetadataSha256").asString());
    assertEquals(
        InputDigest.sha256(FIXTURE.resolve("calendar.yaml")),
        manifest.get("calendarSha256").asString());
    assertEquals(CALENDAR_REVISION, manifest.get("calendarVersion").asString());
    String semantic = manifest.get("semanticConfiguration").asString();
    assertTrue(semantic.contains("datasetId=" + DATASET_ID), semantic);
    assertTrue(semantic.contains("profileId=" + PROFILE), semantic);
    assertTrue(semantic.contains("snapshot.contentDigest=" + "a".repeat(64)), semantic);
    assertTrue(semantic.contains("snapshot.m1LogicalDigest=" + "c".repeat(64)), semantic);
    assertFalse(repository.openCurrentCalled);
    assertTrue(repository.openCalls >= 2, "open calls=" + repository.openCalls);
    assertTrue(port.snapshots.get() >= 1);
  }

  @Test
  void repeatsDeterministicallyForSamePinnedInput() throws Exception {
    Path first = Files.createDirectories(base.resolve("first"));
    Path second = Files.createDirectories(base.resolve("second"));
    FakeRepository repositoryA =
        repository(metadata(PROFILE, "a".repeat(64), "c".repeat(64)), bars());
    FakeRepository repositoryB =
        repository(metadata(PROFILE, "a".repeat(64), "c".repeat(64)), bars());

    BacktestResult resultA = runner(properties(first), new FakePort()).execute(repositoryA);
    BacktestResult resultB = runner(properties(second), new FakePort()).execute(repositoryB);

    assertEquals(resultA.canonicalHash(), resultB.canonicalHash());
    assertEquals(
        Files.readString(resultA.runDirectory().resolve("events.jsonl")),
        Files.readString(resultB.runDirectory().resolve("events.jsonl")));
    assertEquals(
        Files.readString(resultA.runDirectory().resolve("backtest-results.json")),
        Files.readString(resultB.runDirectory().resolve("backtest-results.json")));
  }

  @Test
  void rejectsProfileMismatchAndInvalidDigestsBeforeReplay() throws Exception {
    Path results = Files.createDirectories(base.resolve("results"));
    TimescaleReplayProperties properties = properties(results);

    FakeRepository mismatch =
        repository(metadata("other-profile", "a".repeat(64), "c".repeat(64)), bars());
    SnapshotException mismatchFailure =
        assertThrows(
            SnapshotException.class, () -> runner(properties, new FakePort()).execute(mismatch));
    assertEquals("MD_SNAPSHOT_INVALID", mismatchFailure.category());
    assertResultsEmpty(results);

    FakeRepository blankDigest = repository(metadata(PROFILE, "a".repeat(64), ""), bars());
    SnapshotException blankFailure =
        assertThrows(
            SnapshotException.class, () -> runner(properties, new FakePort()).execute(blankDigest));
    assertEquals("MD_SNAPSHOT_INVALID", blankFailure.category());
    assertResultsEmpty(results);

    FakeRepository invalidContent =
        repository(metadata(PROFILE, "A".repeat(64), "c".repeat(64)), bars());
    SnapshotException contentFailure =
        assertThrows(
            SnapshotException.class,
            () -> runner(properties, new FakePort()).execute(invalidContent));
    assertEquals("MD_SNAPSHOT_INVALID", contentFailure.category());
    assertResultsEmpty(results);
  }

  @Test
  void rejectsInvalidSnapshotBarWithSanitizedError() throws Exception {
    Path results = Files.createDirectories(base.resolve("results"));
    TimescaleReplayProperties properties = properties(results);
    FakeRepository repository =
        repository(
            metadata(PROFILE, "a".repeat(64), "c".repeat(64)),
            List.of(bar(T1430, Quality.UNKNOWN_GAP)));

    RuntimeException failure =
        assertThrows(
            RuntimeException.class, () -> runner(properties, new FakePort()).execute(repository));

    SnapshotException cause = findSnapshotException(failure);
    assertNotNull(cause, () -> String.valueOf(failure));
    assertEquals("MD_SNAPSHOT_INVALID", cause.category());
    Path runDir = results.resolve("run-0001");
    assertFalse(Files.exists(runDir.resolve("events.jsonl")));
    if (Files.exists(runDir.resolve("run-manifest.json"))) {
      JsonNode manifest =
          JsonMapper.builder()
              .build()
              .readTree(Files.readString(runDir.resolve("run-manifest.json")));
      assertNotEquals("COMPLETED", manifest.get("status").asString());
    }
  }

  private static void assertResultsEmpty(Path results) throws Exception {
    try (Stream<Path> entries = Files.list(results)) {
      assertTrue(entries.toList().isEmpty());
    }
  }

  private static SnapshotException findSnapshotException(Throwable failure) {
    Throwable cause = NestedExceptionUtils.getMostSpecificCause(failure);
    return cause instanceof SnapshotException exception ? exception : null;
  }

  private static FakeRepository repository(SnapshotMetadata metadata, List<SnapshotBar> bars) {
    return new FakeRepository(metadata, bars);
  }

  private static List<SnapshotBar> bars() {
    return List.of(bar(T1430, Quality.COMPLETE), bar(T1431, Quality.COMPLETE));
  }

  private static TimescaleReplayRunner runner(TimescaleReplayProperties properties, FakePort port) {
    YamlExchangeCalendar calendar = CalendarLoader.load(FIXTURE.resolve("calendar.yaml"));
    InstrumentMetadata instrument =
        InstrumentMetadataLoader.load(FIXTURE.resolve("instruments.yaml"))
            .requireContract(CONTRACT);
    BigDecimal pointValue =
        instrument.multiplier() != null ? instrument.multiplier() : instrument.pointValue();
    InstrumentFacts facts =
        new InstrumentFacts(
            instrument.contractId(),
            instrument.root(),
            instrument.exchange(),
            instrument.tickSize(),
            pointValue,
            instrument.currency());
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
    return new TimescaleReplayRunner(
        new BacktestingEngine(new ReplayCoordinator()),
        () -> port,
        StrategyPlan::empty,
        () -> null,
        facts,
        backtesting,
        calendar,
        properties);
  }

  private static TimescaleReplayProperties properties(Path resultsDirectory) {
    return new TimescaleReplayProperties(
        DATASET_ID,
        PROFILE,
        CONTRACT,
        START,
        END,
        List.of("1m", "15m", "1h", "4h", "1d"),
        resultsDirectory.toString(),
        FIXTURE.resolve("instruments.yaml").toString(),
        FIXTURE.resolve("calendar.yaml").toString(),
        CALENDAR_REVISION,
        "synthetic-source",
        "synthetic-account");
  }

  private static SnapshotMetadata metadata(
      String profile, String contentDigest, String m1LogicalDigest) {
    return new SnapshotMetadata(
        profile,
        PINNED,
        "source",
        "2026.01",
        null,
        "rights",
        "synthetic-source",
        "synthetic-account",
        null,
        null,
        contentDigest,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        "b".repeat(64),
        null,
        null,
        null,
        null,
        null,
        m1LogicalDigest,
        new CoverageAssessment(2, 2, 0, 0, 0, 0L),
        List.of(
            new MarketDataMetadata.ContractTick(
                "MNQ", "NQ", CONTRACT, CONTRACT, new BigDecimal("0.25"))),
        List.of(
            new SnapshotMetadata.CalendarInfo(
                "MNQ", "2026-01", "b".repeat(64), "America/New_York")),
        List.of(),
        List.of(),
        List.of(),
        List.of());
  }

  private static SnapshotBar bar(Instant start, Quality quality) {
    Key key = new Key(CONTRACT, MarketFrame.M1, start);
    BucketBar bucket =
        new BucketBar(
            key,
            start.plusSeconds(60),
            new BigDecimal("100.00"),
            new BigDecimal("101.00"),
            new BigDecimal("99.00"),
            new BigDecimal("100.00"),
            100,
            null,
            null);
    return new SnapshotBar(
        bucket,
        LocalDate.parse("2026-01-15"),
        LocalDate.parse("2026-01-12"),
        new CoverageAssessment(1, 1, 0, 0, 0, 0L),
        quality,
        new StrictEligibility(key, "MNQ", true, "ACTIVE_CONTRACT", "ref"));
  }

  private static final class FakePort implements BacktestEvaluationPort {
    private final AtomicInteger snapshots = new AtomicInteger();

    @Override
    public void onSnapshot(MarketSnapshot snapshot) {
      snapshots.incrementAndGet();
    }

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

  private static final class FakeRepository implements SnapshotRepository {
    private final SnapshotMetadata metadata;
    private final List<SnapshotBar> bars;
    private int openCalls;
    private boolean openCurrentCalled;

    private FakeRepository(SnapshotMetadata metadata, List<SnapshotBar> bars) {
      this.metadata = metadata;
      this.bars = List.copyOf(bars);
    }

    @Override
    public SnapshotHandle openCurrent(String profileId) {
      openCurrentCalled = true;
      throw new AssertionError("must not call openCurrent");
    }

    @Override
    public SnapshotHandle open(DatasetId id) {
      openCalls++;
      assertEquals(PINNED, id);
      return new SnapshotHandle() {
        @Override
        public DatasetId id() {
          return PINNED;
        }

        @Override
        public SnapshotMetadata metadata() {
          return metadata;
        }

        @Override
        public Stream<SnapshotBar> find(
            String contractId, MarketFrame frame, Instant startInclusive, Instant endExclusive) {
          return bars.stream()
              .filter(bar ->
                  bar.contractId().equals(contractId)
                      && bar.frame() == frame
                      && !bar.start().isBefore(startInclusive)
                      && bar.start().isBefore(endExclusive));
        }

        @Override
        public void close() {}
      };
    }
  }
}
