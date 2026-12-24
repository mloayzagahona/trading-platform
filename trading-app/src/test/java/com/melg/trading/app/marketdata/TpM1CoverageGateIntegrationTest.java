package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.BucketMapping.MinuteKind;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.CoverageWindow;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.dataset.CalendarBucketMapper;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementLookup;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeInventory;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pins the Task 2.6 Step 9 gate behaviour on the TP-M1 acquisition path: the T09 five-way
 * classification matrix (closure / documented halt / verified no-trade / observed / unknown counted
 * separately, unknown blocking canonicalization), the T13 gate half (a blocked run leaves no
 * artifact, stages nothing, and touches no pointer; a re-run with valid operator evidence converges
 * to exactly one staged generation with the digest chain intact), synthetic replicas of the 2.2
 * November shortfall shapes under corroboration, and the downstream fabrication ban (the reducer
 * builds bars only from observed {@code SCHEDULED_TRADING} memberships — a halt/no-trade-only
 * bucket never carries a candle).
 *
 * <p>Every fixture is synthetic and price-free ({@link TpM1SyntheticFixtures}); the licensed Nov
 * 11/12 shortfalls of the 2.2 evidence doc are referenced only as SHAPE sources and are never
 * touched. Publication-side pointer flipping ({@code dataset_current}) is task 2.7 territory — the
 * boundary note of the execution plan; this class only pins that gate-blocked and recovered runs
 * leave pointers untouched.
 */
class TpM1CoverageGateIntegrationTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final String SECRET = "secret-key-sentinel";
  private static final String DB_PASSWORD = "db-password-sentinel";

  /**
   * Production contract identity for the stub facts ({@code productCode|venue|ticker|settlement}).
   */
  private static final String CONTRACT_ID = "MNQ|XCME|MNQZ6|2026-12-18";

  /** Fixture hole instants inside the weekend-gap sessions (each session spans 14:00–14:05Z). */
  private static final Instant FRIDAY_MINUTE = Instant.parse("2026-11-20T14:02:00Z");

  private static final Instant TUESDAY_MINUTE = Instant.parse("2026-11-24T14:02:00Z");

  /** Stable sanitized failure vocabulary raised by the coverage gate (AcquisitionRunner). */
  private static final String BLOCKED_CATEGORY = "MD_COVERAGE_UNRESOLVED";

  private static final String BLOCKED_REASON = "Eligible minutes remain unresolved";

  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

  /** Replica-shape rendering helpers: post-DST-switch fixture dates are EST. */
  private static final DateTimeFormatter REPLICA_CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");

  private static final String EASTERN_OFFSET = "-05:00";

  private static final PostgreSQLContainer DATABASE_SERVICE =
      new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
          .withDatabaseName(DATABASE)
          .withPassword(PASSWORD)
          .withCommand("postgres", "-c", "timezone=UTC");

  @TempDir Path dir;
  private static TimeZone previousTimeZone;

  @BeforeAll
  static void provision() throws SQLException {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE_SERVICE.start();
    execute(
        """
        CREATE EXTENSION IF NOT EXISTS timescaledb;
        CREATE ROLE market_data_migrator LOGIN CREATEROLE PASSWORD 'synthetic-database-test';
        CREATE ROLE market_data_writer LOGIN PASSWORD 'synthetic-database-test';
        CREATE ROLE market_data_reader LOGIN PASSWORD 'synthetic-database-test';
        GRANT market_data_reader TO market_data_migrator WITH ADMIN TRUE, INHERIT FALSE, SET FALSE;
        GRANT pg_signal_backend TO market_data_migrator;
        CREATE SCHEMA market_data AUTHORIZATION market_data_migrator;
        GRANT USAGE ON SCHEMA market_data TO market_data_writer, market_data_reader;
        """);
    migration().load().migrate();
  }

  @AfterAll
  static void stop() {
    DATABASE_SERVICE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  /**
   * T09 five-way matrix on the TP-M1 path: closure (calendar-derived), documented halt (operator
   * evidence), verified no-trade (operator evidence), observed bars, and unknown (uncorroborated
   * gap) each land in their OWN counter of the six-component {@link CoverageAssessment}, with
   * unknown as the residue.
   *
   * <p>Split rationale: the gate is fail-closed BEFORE {@code CanonicalM1.write} and the coverage
   * map write, so no single run can simultaneously exhibit {@code unknown > 0} and a written map.
   * The matrix is therefore proven across two legs of the SAME window: the staged leg corroborates
   * every gap and pins the four non-unknown kinds as separate counters (with the unknown residue
   * explicitly zero and the six-counter partition identity), while the blocked leg withholds one
   * minute's evidence and pins that the unknown residue alone flips the run to {@code
   * QUALITY_BLOCKED}/{@code MD_COVERAGE_UNRESOLVED} leaving no artifact. Exact per-minute unknown
   * classification is unit-pinned in {@code MinuteCoverageTest} (Steps 3–4); this test proves the
   * TP-M1 path honors it end to end.
   */
  @Test
  void fiveWayClassificationSeparatesClosureHaltNoTradeObservedUnknown() throws Exception {
    var shape = TpM1SyntheticFixtures.weekendGapWindow();
    var gapped = withoutMinute(withoutMinute(shape, FRIDAY_MINUTE), TUESDAY_MINUTE);

    // Leg A (STAGED): both gaps corroborated — four non-unknown kinds counted separately.
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000271");
    var evidence =
        coverageEvidence(
            dataset,
            evidenceRange(FRIDAY_MINUTE, FRIDAY_MINUTE.plusSeconds(60), "VERIFIED_NO_TRADE")
                + ","
                + evidenceRange(TUESDAY_MINUTE, TUESDAY_MINUTE.plusSeconds(60), "DOCUMENTED_HALT"));
    var run = stage(gapped, dataset, "rights-ref-gate-five-staged", evidence);
    var outcome = run.outcome();
    var staged = staged(outcome);
    var coverage = staged.coverage();
    long hullMinutes = Duration.between(gapped.windowStart(), gapped.windowEnd()).toMinutes();

    assertEquals(hullMinutes, coverage.expectedTradingMinutes(), "expected == declared hull");
    assertEquals(gapped.bars().size(), coverage.observedMinutes(), "observed bars");
    assertEquals(1, coverage.verifiedNoTradeMinutes(), "corroborated no-trade minute");
    assertEquals(1, coverage.documentedHaltMinutes(), "corroborated halt minute");
    assertEquals(
        hullMinutes - gapped.bars().size() - 2,
        coverage.scheduledClosureMinutes(),
        "calendar-derived closure absorbs the non-session hull minutes");
    assertEquals(0, coverage.unknownMinutes(), "fully corroborated window leaves no unknown");
    assertEquals(
        coverage.expectedTradingMinutes(),
        coverage.observedMinutes()
            + coverage.verifiedNoTradeMinutes()
            + coverage.scheduledClosureMinutes()
            + coverage.unknownMinutes()
            + coverage.documentedHaltMinutes(),
        "the six counters must partition the expected minutes exactly");
    assertTrue(
        coverage.observedMinutes() > 0
            && coverage.verifiedNoTradeMinutes() > 0
            && coverage.documentedHaltMinutes() > 0
            && coverage.scheduledClosureMinutes() > 0,
        "all four non-unknown kinds must be present and counted separately");

    var maps = filesNamedUnder(run.root(), "coverage-map.json");
    assertEquals(1, maps.size(), "the staged leg writes exactly one coverage map");
    var map = readJson(maps.getFirst());
    var totals = map.path("totals");
    assertCoverageEquals(coverage, totals);
    var sessions = map.path("sessions");
    assertEquals(2, sessions.size());
    var friday = sessionFor(sessions, "2026-11-20");
    assertEquals(4, friday.path("observedMinutes").asLong(-1));
    assertEquals(1, friday.path("verifiedNoTradeMinutes").asLong(-1));
    assertEquals(0, friday.path("documentedHaltMinutes").asLong(-1));
    assertEquals(0, friday.path("unknownGapMinutes").asLong(-1));
    assertTrue(friday.path("unknownRanges").isEmpty());
    var tuesday = sessionFor(sessions, "2026-11-24");
    assertEquals(4, tuesday.path("observedMinutes").asLong(-1));
    assertEquals(1, tuesday.path("documentedHaltMinutes").asLong(-1));
    assertEquals(0, tuesday.path("verifiedNoTradeMinutes").asLong(-1));
    assertEquals(0, tuesday.path("unknownGapMinutes").asLong(-1));
    assertTrue(tuesday.path("unknownRanges").isEmpty());
    assertSessionsSumToTotals(sessions, totals);

    try (var admin = adminConnection()) {
      assertCoverageEquals(databaseCoverage(admin, dataset), totals);
      assertEquals("STAGED", TpM1SyntheticFixtures.generationState(admin, dataset));
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset));
    }

    // Leg B (BLOCKED): same window, but Tuesday's minute left uncorroborated — the lone unknown
    // residue must block canonicalization despite the other three kinds being fully corroborated.
    var blockedDataset = new DatasetId("aaaa0000-0000-0000-0000-000000000272");
    var partialEvidence =
        coverageEvidence(
            blockedDataset,
            evidenceRange(FRIDAY_MINUTE, FRIDAY_MINUTE.plusSeconds(60), "VERIFIED_NO_TRADE"));
    var blockedRun = stage(gapped, blockedDataset, "rights-ref-gate-five-blocked", partialEvidence);
    assertBlocked(blockedRun.outcome());
    assertTrue(
        filesNamedUnder(blockedRun.root(), "manifest.json").isEmpty(),
        "the unknown residue must block before any canonical artifact");
    assertTrue(
        filesNamedUnder(blockedRun.root(), "coverage-map.json").isEmpty(),
        "and before any coverage map");
    try (var admin = adminConnection()) {
      assertNull(TpM1SyntheticFixtures.generationState(admin, blockedDataset));
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, blockedDataset));
    }
  }

  /**
   * T13 gate half, hygiene emphasis: unresolved relevant coverage raises the stable lifecycle
   * {@code QUALITY_BLOCKED} / category {@code MD_COVERAGE_UNRESOLVED} with the sanitized reason,
   * and walking the WHOLE acquisition root shows zero canonical artifacts/manifests, zero coverage
   * maps, and zero canonical CSV partitions; the database shows nothing staged and {@code
   * dataset_current} untouched (pointer publication itself is task 2.7 — boundary note).
   */
  @Test
  void blockedRunLeavesNoArtifactNoStageAndTouchesNoPointer() throws Exception {
    var shape = TpM1SyntheticFixtures.weekendGapWindow();
    var gapped = withoutMinute(shape, TUESDAY_MINUTE);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000273");
    var run = stage(gapped, dataset, "rights-ref-gate-blocked", null);
    assertBlocked(run.outcome());

    try (var walk = Files.walk(run.root())) {
      var files = walk.filter(Files::isRegularFile).toList();
      assertTrue(
          files.stream().noneMatch(path -> "manifest.json".equals(fileName(path))),
          "no canonical manifest anywhere under the acquisition root");
      assertTrue(
          files.stream().noneMatch(path -> "coverage-map.json".equals(fileName(path))),
          "no coverage map anywhere under the acquisition root");
      assertTrue(
          files.stream().noneMatch(path -> fileName(path).endsWith(".csv")),
          "no canonical CSV partition anywhere under the acquisition root "
              + "(the raw page archive stores .json objects only)");
    }

    try (var admin = adminConnection()) {
      assertNull(
          TpM1SyntheticFixtures.generationState(admin, dataset),
          "a blocked run must leave no dataset_generation row");
      assertEquals(
          0,
          TpM1SyntheticFixtures.currentPointers(admin, dataset),
          "dataset_current must stay untouched by a blocked run");
    }
  }

  /**
   * Recovery convergence: a gate-blocked attempt, then a valid {@code coverage-evidence.json}
   * corroborating the outstanding minute, re-runs to EXACTLY ONE staged generation for the
   * converged dataset lineage with the full digest parity chain intact (artifact logical digest ==
   * outcome canonical digest == staged digest == map {@code canonicalDigest}, and the staged {@code
   * metadata_coverage} agreeing with the map totals), the map PRESENT post-recovery, and prior
   * state (generation count, pointers) still untouched. Step 8's test proved the map-absent/
   * present mechanics; this test adds the generation-count and digest-chain emphases.
   */
  @Test
  void rerunWithValidEvidenceConvergesToOneStagedGeneration() throws Exception {
    var shape = TpM1SyntheticFixtures.weekendGapWindow();
    var gapped = withoutMinute(shape, TUESDAY_MINUTE);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000274");
    var rightsReference = "rights-ref-gate-recovery";

    // Blocked attempt: nothing written, nothing staged, no pointer.
    var blocked = stage(gapped, dataset, rightsReference, null);
    assertBlocked(blocked.outcome());
    assertTrue(filesNamedUnder(blocked.root(), "manifest.json").isEmpty());
    assertTrue(filesNamedUnder(blocked.root(), "coverage-map.json").isEmpty());
    try (var admin = adminConnection()) {
      assertNull(TpM1SyntheticFixtures.generationState(admin, dataset));
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset));
    }

    // Recovery: operator places valid evidence for the outstanding minute and re-runs.
    var evidence =
        coverageEvidence(
            dataset,
            evidenceRange(TUESDAY_MINUTE, TUESDAY_MINUTE.plusSeconds(60), "DOCUMENTED_HALT"));
    var recovered = stage(gapped, dataset, rightsReference, evidence);
    var outcome = recovered.outcome();
    var staged = staged(outcome);

    var manifests = filesNamedUnder(recovered.root(), "manifest.json");
    assertEquals(1, manifests.size(), "recovery writes exactly one canonical manifest");
    TpM1SyntheticFixtures.assertArtifactDigestParity(outcome, manifests.getFirst().getParent());
    assertEquals(outcome.canonicalDigest(), staged.digest(), "staged digest == canonical digest");

    var maps = filesNamedUnder(recovered.root(), "coverage-map.json");
    assertEquals(1, maps.size(), "the map is present post-recovery");
    var map = readJson(maps.getFirst());
    assertEquals(outcome.canonicalDigest(), map.path("canonicalDigest").asText());
    var totals = map.path("totals");
    assertEquals(0, totals.path("unknown").asLong(-1));
    assertEquals(1, totals.path("documentedHalt").asLong(-1));
    assertEquals(gapped.bars().size(), totals.path("observed").asLong(-1));
    assertCoverageEquals(staged.coverage(), totals);
    assertSessionsSumToTotals(map.path("sessions"), totals);

    try (var admin = adminConnection()) {
      assertEquals(
          1,
          generationCount(admin, dataset),
          "the blocked attempt plus the evidenced re-run must converge to exactly one generation");
      assertEquals("STAGED", TpM1SyntheticFixtures.generationState(admin, dataset));
      assertEquals(
          0,
          TpM1SyntheticFixtures.currentPointers(admin, dataset),
          "recovery stages but never publishes — pointers stay untouched (task 2.7 boundary)");
      assertCoverageEquals(databaseCoverage(admin, dataset), totals);
    }
  }

  /**
   * Synthetic SHAPE-REPLICAS of the licensed 2.2 shortfall windows (evidence doc §3–§4): Nov 11
   * lost 120 of 1,380 scheduled minutes and Nov 12 lost 60 of 1,380, both disposed {@code
   * DEFERRED_TO_COVERAGE_CLASSIFICATION}. Each replica below is a scaled-down synthetic session
   * exhibiting the same SHAPE — a contiguous tail shortfall inside scheduled-open minutes — while
   * holding the licensed missing-minute counts LITERALLY (120 and 60) so the counter assertions are
   * exact; the session lengths themselves (135/75 minutes versus the licensed 1,380) are synthetic,
   * so ratios differ from the licensed run. All prices are invented tick-grid values.
   *
   * <p>Without corroboration each shortfall's minutes stay {@code unknown} and the run blocks; with
   * a valid {@code coverage-evidence.json} covering exactly the shortfall range the replica
   * classifies into its own counter — replica A as {@code DOCUMENTED_HALT} (120), replica B as
   * {@code VERIFIED_NO_TRADE} (60), exercising both entry kinds through the real pipeline — the run
   * reaches STAGED and the map's per-session entry shows the corroborated count with empty {@code
   * unknownRanges}. These replicas prove the classification MECHANISM only: the LICENSED Nov 11/12
   * disposition remains a gated operator decision recorded separately (Step 10 evidence doc);
   * nothing here claims resolution of licensed data.
   */
  @Test
  void novemberShortfallShapesClassifyWithCorroboration() throws Exception {
    classifyNovemberReplica(
        "aaaa0000-0000-0000-0000-000000000275",
        LocalDate.parse("2026-11-23"),
        LocalTime.of(11, 15),
        120,
        "DOCUMENTED_HALT",
        "rights-ref-gate-nov-eleven-shape");
    classifyNovemberReplica(
        "aaaa0000-0000-0000-0000-000000000276",
        LocalDate.parse("2026-11-24"),
        LocalTime.of(10, 15),
        60,
        "VERIFIED_NO_TRADE",
        "rights-ref-gate-nov-twelve-shape");
  }

  /**
   * Downstream fabrication ban (T09 "no fabricated candles/fills", plan wording: "reducer builds
   * bars only from observed memberships"): fed the corroborated-fixture evidence shape of Steps 3–4
   * — a {@code DOCUMENTED_HALT} minute and a {@code NO_TRADE} minute, exactly the records {@code
   * CoverageEvidenceFile} produces from its {@code DOCUMENTED_HALT}/{@code VERIFIED_NO_TRADE} kinds
   * — the real {@code CalendarBucketMapper.map} + {@code ReferenceCandleReducer.reduce} pair (the
   * {@code noCrossContractMixing} reduction-layer idiom) must (1) map both minutes to {@code
   * VERIFIED_NO_TRADE} membership, (2) emit no candle for any bucket whose minutes are exclusively
   * halt/no-trade, (3) attach a candle only where a {@code SCHEDULED_TRADING} membership exists,
   * conserve the daily volume exactly, and (4) REJECT an injected observed bar sitting on a halt
   * minute outright.
   */
  @Test
  void noFabricatedCandlesForHaltOrNoTradeMinutes() {
    String contract = TpM1SyntheticFixtures.TICKER;
    Instant dayStart = Instant.parse("2026-12-18T14:30:00Z");
    Instant dayEnd = Instant.parse("2026-12-18T14:37:00Z"); // five observed + halt + no-trade
    Instant haltMinute = dayStart.plusSeconds(300); // 14:35Z
    Instant noTradeMinute = dayStart.plusSeconds(360); // 14:36Z
    Day day =
        new Day(
            LocalDate.parse("2026-12-18"), List.of(new PlannedRange(dayStart, dayEnd)), List.of());
    String digest =
        CalendarDefinition.computeDigest(
            TpM1SyntheticFixtures.ROOT,
            TpM1SyntheticFixtures.CALENDAR_VERSION,
            NEW_YORK,
            List.of(day));
    var calendar =
        new CalendarDefinition(
            TpM1SyntheticFixtures.ROOT,
            TpM1SyntheticFixtures.CALENDAR_VERSION,
            digest,
            NEW_YORK,
            List.of(day));
    var metadata =
        new MarketDataMetadata(
            TpM1SyntheticFixtures.SOURCE,
            List.of(
                new ContractTick(
                    TpM1SyntheticFixtures.ROOT,
                    TpM1SyntheticFixtures.VENUE,
                    contract,
                    contract,
                    new BigDecimal("0.25"))),
            List.of(new CoverageWindow(contract, dayStart, dayEnd)),
            new MarketDataMetadata.ScheduleVersion(
                TpM1SyntheticFixtures.CALENDAR_VERSION, dayStart, dayEnd),
            List.of(
                new NoTradeEvidence(
                    contract, haltMinute, NoTradeEvidence.Kind.DOCUMENTED_HALT, "synthetic halt"),
                new NoTradeEvidence(
                    contract, noTradeMinute, NoTradeEvidence.Kind.NO_TRADE, "synthetic no-trade")),
            Map.of(),
            new MarketDataMetadata.Rights(
                "rights-ref-fabrication-ban",
                TpM1SyntheticFixtures.SOURCE,
                TpM1SyntheticFixtures.ACCOUNT));

    BucketMapping mapping = CalendarBucketMapper.map(metadata, List.of(calendar), Map.of(), dayEnd);

    // Steps 3–4 membership rules through the real mapper: observed minutes stay scheduled
    // trading; DOCUMENTED_HALT and NO_TRADE minutes both downgrade to VERIFIED_NO_TRADE.
    for (Membership membership : mapping.memberships()) {
      MinuteKind expected =
          membership.minuteStart().isBefore(haltMinute)
              ? MinuteKind.SCHEDULED_TRADING
              : MinuteKind.VERIFIED_NO_TRADE;
      assertEquals(expected, membership.kind(), () -> "wrong membership kind at " + membership);
    }
    assertFalse(
        mapping.memberships().stream()
            .noneMatch(membership -> membership.minuteStart().equals(haltMinute)),
        "the halt minute must carry memberships");
    assertFalse(
        mapping.memberships().stream()
            .noneMatch(membership -> membership.minuteStart().equals(noTradeMinute)),
        "the no-trade minute must carry memberships");

    // Observed bars exist ONLY for the five scheduled-trading minutes.
    List<MinuteBar> bars = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      bars.add(gateBar(dayStart.plusSeconds(60L * index), 5030 + index * 0.50, 100 + index));
    }
    List<ReducedBucket> reduced = ReferenceCandleReducer.reduce(mapping, bars.stream());
    assertFalse(reduced.isEmpty(), "the mapper/reduction pair must produce buckets");

    long suppliedVolume = bars.stream().mapToLong(MinuteBar::volume).sum();
    long dailyVolume =
        reduced.stream()
            .filter(bucket -> bucket.definition().key().frame() == MarketFrame.D1)
            .mapToLong(bucket -> bucket.bar().map(BucketBar::volume).orElse(0L))
            .sum();
    assertEquals(
        suppliedVolume,
        dailyVolume,
        "daily conservation: only observed minutes may contribute volume");

    List<ReducedBucket> pureUnobserved = new ArrayList<>();
    for (ReducedBucket bucket : reduced) {
      Key key = bucket.definition().key();
      List<MinuteKind> kinds =
          mapping.memberships().stream()
              .filter(membership -> membership.bucket().equals(key))
              .map(Membership::kind)
              .toList();
      assertFalse(kinds.isEmpty(), () -> "every emitted bucket must carry memberships: " + key);
      if (bucket.bar().isPresent()) {
        assertTrue(
            kinds.contains(MinuteKind.SCHEDULED_TRADING),
            () -> "fabricated candle in a bucket without any observed membership: " + key);
        BigDecimal close = bucket.bar().get().close();
        assertTrue(
            close.compareTo(new BigDecimal("5000")) >= 0
                && close.compareTo(new BigDecimal("6000")) < 0,
            () -> "aggregate carries a non-observed-band close: " + key);
      } else if (!kinds.contains(MinuteKind.SCHEDULED_TRADING)) {
        pureUnobserved.add(bucket);
      }
    }
    assertFalse(
        pureUnobserved.isEmpty(),
        "the window contains a halt/no-trade-only stretch that must surface as an unobserved bucket");
    assertTrue(
        pureUnobserved.stream()
            .anyMatch(bucket -> bucket.definition().key().frame() == MarketFrame.M5),
        "the five-minute frame must expose the exclusive halt/no-trade bucket");

    // Negative injection: an observed bar ON the documented-halt minute is rejected outright —
    // a candle can never be coerced into corroborated-missing minutes.
    MinuteBar injected = gateBar(haltMinute, 5100.50, 999);
    SnapshotException thrown =
        assertThrows(
            SnapshotException.class,
            () ->
                ReferenceCandleReducer.reduce(
                    mapping, Stream.concat(bars.stream(), Stream.of(injected))));
    assertTrue(
        thrown.getMessage().contains("observed minute contradicts membership evidence"),
        () -> "unexpected rejection reason: " + thrown.getMessage());
  }

  // --- November-replica driver -------------------------------------------------------------

  /**
   * One shape-replica lifecycle: session {@code open}–{@code close} with the first 15 minutes
   * observed and a contiguous {@code shortfallMinutes}-wide tail left unserved inside scheduled
   * open minutes. Phase 1 (no evidence) must block; phase 2 (evidence covering exactly the tail, of
   * the given kind) must converge to STAGED with the exact counter and an empty unknownRanges.
   */
  private void classifyNovemberReplica(
      String datasetUuid,
      LocalDate tradingDay,
      LocalTime close,
      long shortfallMinutes,
      String kind,
      String rightsReference)
      throws Exception {
    var open = LocalTime.of(9, 0);
    var tailStart = instant(tradingDay, close.minusMinutes(shortfallMinutes));
    var shape = shortfallShape(tradingDay, open, close, 15);
    var dataset = new DatasetId(datasetUuid);
    long sessionMinutes =
        Duration.between(instant(tradingDay, open), instant(tradingDay, close)).toMinutes();
    assertEquals(
        shortfallMinutes,
        Duration.between(tailStart, instant(tradingDay, close)).toMinutes(),
        "the replica must hold the licensed missing-minute count literally");

    // Phase 1: no corroboration — the contiguous tail stays unknown and the gate blocks.
    var blocked = stage(shape, dataset, rightsReference, null);
    assertBlocked(blocked.outcome());
    assertTrue(filesNamedUnder(blocked.root(), "manifest.json").isEmpty());
    assertTrue(filesNamedUnder(blocked.root(), "coverage-map.json").isEmpty());

    // Phase 2: corroborate exactly the shortfall range — its own counter fills, run stages.
    var evidence =
        coverageEvidence(dataset, evidenceRange(tailStart, instant(tradingDay, close), kind));
    var recovered = stage(shape, dataset, rightsReference, evidence);
    var outcome = recovered.outcome();
    var staged = staged(outcome);
    var coverage = staged.coverage();
    assertEquals(sessionMinutes, coverage.expectedTradingMinutes());
    assertEquals(shape.bars().size(), coverage.observedMinutes());
    assertEquals(0, coverage.scheduledClosureMinutes(), "the session tiles the whole window");
    assertEquals(0, coverage.unknownMinutes(), "the corroborated tail leaves no unknown");
    if ("DOCUMENTED_HALT".equals(kind)) {
      assertEquals(shortfallMinutes, coverage.documentedHaltMinutes());
      assertEquals(0, coverage.verifiedNoTradeMinutes());
    } else {
      assertEquals(shortfallMinutes, coverage.verifiedNoTradeMinutes());
      assertEquals(0, coverage.documentedHaltMinutes());
    }

    var maps = filesNamedUnder(recovered.root(), "coverage-map.json");
    assertEquals(1, maps.size());
    var map = readJson(maps.getFirst());
    var sessions = map.path("sessions");
    assertEquals(1, sessions.size(), "the replica window declares exactly one session");
    var session = sessions.get(0);
    assertEquals(tradingDay.toString(), session.path("tradingDay").asText());
    assertEquals(sessionMinutes, session.path("expectedMinutes").asLong(-1));
    assertEquals(shape.bars().size(), session.path("observedMinutes").asLong(-1));
    assertEquals(0, session.path("scheduledClosureMinutes").asLong(-1));
    assertEquals(0, session.path("unknownGapMinutes").asLong(-1));
    assertTrue(session.path("unknownRanges").isEmpty(), "corroborated session reports no unknowns");
    if ("DOCUMENTED_HALT".equals(kind)) {
      assertEquals(shortfallMinutes, session.path("documentedHaltMinutes").asLong(-1));
      assertEquals(0, session.path("verifiedNoTradeMinutes").asLong(-1));
    } else {
      assertEquals(shortfallMinutes, session.path("verifiedNoTradeMinutes").asLong(-1));
      assertEquals(0, session.path("documentedHaltMinutes").asLong(-1));
    }
    assertSessionsSumToTotals(sessions, map.path("totals"));
    assertCoverageEquals(coverage, map.path("totals"));

    try (var admin = adminConnection()) {
      assertEquals(1, generationCount(admin, dataset));
      assertEquals("STAGED", TpM1SyntheticFixtures.generationState(admin, dataset));
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset));
      assertCoverageEquals(databaseCoverage(admin, dataset), map.path("totals"));
    }
  }

  /**
   * Replica shape: one synthetic session, first {@code observedBars} minutes served, the contiguous
   * tail unserved. The window deliberately spans the FULL session (unlike the bar-hull convention
   * of {@code TpM1SyntheticFixtures.build}), so the unserved tail lies inside the declared hull as
   * scheduled-open minutes — mirroring the licensed shortfall where the vendor page came up short
   * inside scheduled trading time.
   */
  private static TpM1SyntheticFixtures.Shape shortfallShape(
      LocalDate tradingDay, LocalTime open, LocalTime close, int observedBars) {
    Instant openInstant = instant(tradingDay, open);
    Instant closeInstant = instant(tradingDay, close);
    List<TpM1SyntheticFixtures.SyntheticBar> bars = new ArrayList<>();
    for (int index = 0; index < observedBars; index++) {
      bars.add(replicaBar(index, openInstant.plusSeconds(60L * index), tradingDay));
    }
    String yaml =
        "id: CME\n"
            + "version: "
            + TpM1SyntheticFixtures.CALENDAR_VERSION
            + "\nexchangeTimeZone: America/New_York\nsessions:\n"
            + "  - tradingDay: "
            + tradingDay
            + "\n    intervals:\n"
            + "      - open: "
            + tradingDay
            + "T"
            + open.format(REPLICA_CLOCK)
            + EASTERN_OFFSET
            + "\n"
            + "        close: "
            + tradingDay
            + "T"
            + close.format(REPLICA_CLOCK)
            + EASTERN_OFFSET
            + "\n";
    return new TpM1SyntheticFixtures.Shape(
        yaml, List.of(tradingDay), openInstant, closeInstant, bars);
  }

  /** Tick-grid synthetic bar mirroring {@code TpM1SyntheticFixtures}' gridBar arithmetic. */
  private static TpM1SyntheticFixtures.SyntheticBar replicaBar(
      int index, Instant start, LocalDate label) {
    BigDecimal close =
        new BigDecimal("5030.00").add(BigDecimal.valueOf(index).multiply(new BigDecimal("0.50")));
    String plain = close.toPlainString();
    return new TpM1SyntheticFixtures.SyntheticBar(
        start,
        label,
        plain,
        close.add(new BigDecimal("0.25")).toPlainString(),
        close.subtract(new BigDecimal("0.25")).toPlainString(),
        plain,
        100L + index,
        String.format(Locale.ROOT, "%d.75", 5_000_000 + index * 3L),
        (long) index + 1);
  }

  private static Instant instant(LocalDate day, LocalTime time) {
    return OffsetDateTime.parse(day + "T" + time.format(REPLICA_CLOCK) + EASTERN_OFFSET)
        .toInstant();
  }

  /** One synthetic minute bar for the fabrication-ban exercise: flat OHLCV at {@code price}. */
  private static MinuteBar gateBar(Instant start, double price, long volume) {
    BigDecimal value = BigDecimal.valueOf(price);
    return new MinuteBar(
        TpM1SyntheticFixtures.TICKER,
        Timeframe.MINUTE_1,
        start,
        start.plusSeconds(60),
        value,
        value,
        value,
        value,
        volume,
        null,
        null,
        1,
        1,
        1,
        0,
        Quality.COMPLETE,
        TpM1SyntheticFixtures.SOURCE);
  }

  // --- shared TP-M1 host wiring and assertions (Step 8 idioms, replicated) ------------------

  private record CaseRun(CollectionOutcome outcome, Path root) {}

  /** Drops one served minute from the shape; the pinned calendar and window bounds stay put. */
  private static TpM1SyntheticFixtures.Shape withoutMinute(
      TpM1SyntheticFixtures.Shape shape, Instant minute) {
    return new TpM1SyntheticFixtures.Shape(
        shape.calendarYaml(),
        shape.tradingDates(),
        shape.windowStart(),
        shape.windowEnd(),
        shape.bars().stream().filter(bar -> !bar.barStart().equals(minute)).toList());
  }

  private static String coverageEvidence(DatasetId dataset, String entries) {
    return "{\"schemaVersion\":1,\"datasetId\":\""
        + dataset.value()
        + "\",\"entries\":["
        + entries
        + "]}";
  }

  /**
   * One half-open corroborating interval {@code [start, end)}, expanded per minute by the loader.
   */
  private static String evidenceRange(Instant start, Instant end, String kind) {
    return "{\"contractId\":\""
        + CONTRACT_ID
        + "\",\"minuteStart\":\""
        + start
        + "\",\"minuteEnd\":\""
        + end
        + "\",\"kind\":\""
        + kind
        + "\",\"reason\":\"synthetic corroboration for the coverage-gate test\","
        + "\"sourceRef\":\"tp-m1-coverage-gate-test\","
        + "\"recordedBy\":\"operator-test\",\"recordedAt\":\"2026-12-23T00:00:00Z\"}";
  }

  /** Asserts the stable gate vocabulary: lifecycle, category, sanitized reason, nothing staged. */
  private static void assertBlocked(CollectionOutcome outcome) {
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, outcome.state());
    assertEquals(BLOCKED_CATEGORY, outcome.category());
    assertEquals(BLOCKED_REASON, outcome.reason());
    assertNull(outcome.staging(), "a blocked run must not stage");
  }

  /** Composes host, stub provider, and the real stager over the shared container, then collects. */
  private CaseRun stage(
      TpM1SyntheticFixtures.Shape shape,
      DatasetId dataset,
      String rightsReference,
      String coverageEvidence)
      throws Exception {
    Path base = dir.resolve(dataset.value());
    Path root = base.resolve("acquisition");
    Path pacing = base.resolve("pacing");
    Files.createDirectories(base);
    Files.createDirectories(root);
    if (coverageEvidence != null) {
      Files.writeString(root.resolve("coverage-evidence.json"), coverageEvidence);
    }
    Path calendarFile = base.resolve("calendar.yaml");
    // Bucket mapping resolves calendars by tick root, so the aggregate path needs the fixture
    // calendar's id to be the contract root; staging digests recompute from the written bytes.
    Files.writeString(
        calendarFile,
        TpM1SyntheticFixtures.withRootId(shape, TpM1SyntheticFixtures.ROOT).calendarYaml());
    var clock = new PacedRequestsTest.VirtualClock();
    var monotonic = new AtomicLong();
    EntitlementLookup lookup =
        (scope, now) ->
            Optional.of(
                new EntitlementEvidence(
                    "synthetic-coverage-gate-test",
                    TpM1SyntheticFixtures.ACCOUNT,
                    TpM1SyntheticFixtures.SOURCE,
                    Set.of(Operation.ACQUIRE, Operation.STORE),
                    Set.of(dataset.value()),
                    new PlannedRange(shape.windowStart(), shape.windowEnd()),
                    shape.windowStart(),
                    clock.instant().plusSeconds(3_000_000),
                    true));
    try (var stub = new StubMarketDataServer()) {
      shape.serve(stub);
      var composition =
          new TpM1AcquisitionComposition(
              root,
              pacing,
              scope -> Origin.LICENSED,
              lookup,
              id -> {},
              (metadata, gate, stagerClock) ->
                  new TimescaleM1Stager(
                      metadata,
                      writerSource(),
                      gate,
                      new DatabaseReadiness(writerSource(), WRITER),
                      stagerClock),
              clock,
              (apiKey, pacingDirectory) ->
                  new MassiveHistoricalProvider(
                      stub.origin(),
                      apiKey,
                      new PacedRequests(
                          pacingDirectory,
                          clock,
                          millis -> {
                            clock.advance(millis);
                            monotonic.addAndGet(millis * 1_000_000L);
                          },
                          monotonic::get)),
              name ->
                  switch (name) {
                    case "MASSIVE_API_KEY" -> SECRET;
                    case "MARKET_DATA_DB_PASSWORD" -> DB_PASSWORD;
                    default -> null;
                  });
      var request =
          new TpM1Acquisition.Request(
              dataset,
              TpM1SyntheticFixtures.ACCOUNT,
              calendarFile,
              TpM1SyntheticFixtures.sha256Hex(calendarFile),
              shape.tradingDates(),
              shape.windowEnd().plusSeconds(600),
              clock.instant().plusSeconds(600),
              8,
              rightsReference);
      var purge =
          new PurgeEvidence(
              dataset,
              clock.instant(),
              Arrays.stream(PurgeInventory.Kind.values())
                  .map(kind ->
                      new PurgeEvidence.LocationResult(
                          kind.name(), kind, PurgeEvidence.Outcome.REMOVED, null))
                  .toList());
      var outcome =
          new TpM1AcquisitionHost(
                  composition,
                  new TpM1AggregateGeneration(
                      new TimescaleAggregatePreparation(
                          writerSource(),
                          new DatabaseReadiness(writerSource(), WRITER),
                          datasetAccess(dataset))))
              .collect(request, purge);
      return new CaseRun(outcome, root);
    }
  }

  private static StagedDataset staged(CollectionOutcome outcome) {
    // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
    // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    assertNotNull(outcome.staging(), "expected a staging result");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    assertNotNull(outcome.staging().staged(), "expected a staged dataset");
    return outcome.staging().staged();
  }

  private static List<Path> filesNamedUnder(Path root, String name) throws Exception {
    try (var walk = Files.walk(root)) {
      return walk.filter(path -> name.equals(path.getFileName().toString())).sorted().toList();
    }
  }

  private static String fileName(Path path) {
    return path.getFileName().toString();
  }

  private static JsonNode sessionFor(JsonNode sessions, String tradingDay) {
    for (JsonNode session : sessions) {
      if (tradingDay.equals(session.path("tradingDay").asText())) return session;
    }
    throw new AssertionError("missing session for " + tradingDay);
  }

  /** Σ sessions == totals for all six counters (the Step-4 tiling guarantee, end to end). */
  private static void assertSessionsSumToTotals(JsonNode sessions, JsonNode totals) {
    long[] sums = new long[6];
    for (JsonNode session : sessions) {
      sums[0] += session.path("expectedMinutes").asLong(-1);
      sums[1] += session.path("observedMinutes").asLong(-1);
      sums[2] += session.path("scheduledClosureMinutes").asLong(-1);
      sums[3] += session.path("documentedHaltMinutes").asLong(-1);
      sums[4] += session.path("verifiedNoTradeMinutes").asLong(-1);
      sums[5] += session.path("unknownGapMinutes").asLong(-1);
    }
    assertEquals(totals.path("expected").asLong(-1), sums[0], "expectedMinutes");
    assertEquals(totals.path("observed").asLong(-1), sums[1], "observedMinutes");
    assertEquals(totals.path("scheduledClosure").asLong(-1), sums[2], "scheduledClosureMinutes");
    assertEquals(totals.path("documentedHalt").asLong(-1), sums[3], "documentedHaltMinutes");
    assertEquals(totals.path("verifiedNoTrade").asLong(-1), sums[4], "verifiedNoTradeMinutes");
    assertEquals(totals.path("unknown").asLong(-1), sums[5], "unknownGapMinutes");
  }

  /** Reads the staged {@code metadata_coverage} jsonb through the m1_evidence view. */
  private static JsonNode databaseCoverage(Connection admin, DatasetId dataset)
      throws SQLException {
    try (var statement = admin.prepareStatement("SELECT * FROM market_data.m1_evidence(?::uuid)")) {
      statement.setString(1, dataset.value());
      try (var rows = statement.executeQuery()) {
        assertTrue(rows.next(), "expected one evidence row for " + dataset.value());
        String json = rows.getString("metadata_coverage");
        assertNotNull(json, "metadata_coverage must be populated");
        return readJsonText(json);
      }
    }
  }

  /** Generation-row count for the converged-lineage emphasis of the recovery test. */
  private static long generationCount(Connection admin, DatasetId dataset) throws SQLException {
    try (var statement =
        admin.prepareStatement(
            "SELECT count(*) FROM market_data.dataset_generation WHERE dataset_id = ?::uuid")) {
      statement.setString(1, dataset.value());
      try (var rows = statement.executeQuery()) {
        assertTrue(rows.next(), "expected a dataset_generation count");
        return rows.getLong(1);
      }
    }
  }

  /** The stager's coverage vocabulary: one set of six counter names across map, DB, and record. */
  private static void assertCoverageEquals(CoverageAssessment assessment, JsonNode coverage) {
    assertEquals(assessment.expectedTradingMinutes(), coverage.path("expected").asLong(-1));
    assertEquals(assessment.observedMinutes(), coverage.path("observed").asLong(-1));
    assertEquals(assessment.verifiedNoTradeMinutes(), coverage.path("verifiedNoTrade").asLong(-1));
    assertEquals(
        assessment.scheduledClosureMinutes(), coverage.path("scheduledClosure").asLong(-1));
    assertEquals(assessment.unknownMinutes(), coverage.path("unknown").asLong(-1));
    assertEquals(assessment.documentedHaltMinutes(), coverage.path("documentedHalt").asLong(-1));
  }

  private static void assertCoverageEquals(JsonNode left, JsonNode right) {
    assertEquals(left.path("expected").asLong(-1), right.path("expected").asLong(-1));
    assertEquals(left.path("observed").asLong(-1), right.path("observed").asLong(-1));
    assertEquals(left.path("verifiedNoTrade").asLong(-1), right.path("verifiedNoTrade").asLong(-1));
    assertEquals(
        left.path("scheduledClosure").asLong(-1), right.path("scheduledClosure").asLong(-1));
    assertEquals(left.path("unknown").asLong(-1), right.path("unknown").asLong(-1));
    assertEquals(left.path("documentedHalt").asLong(-1), right.path("documentedHalt").asLong(-1));
  }

  private static JsonNode readJson(Path path) throws Exception {
    return readJsonText(Files.readString(path));
  }

  private static JsonNode readJsonText(String json) {
    return JsonMapper.builder().build().readTree(json);
  }

  private static Connection adminConnection() throws SQLException {
    return DriverManager.getConnection(
        DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
  }

  private static FluentConfiguration migration() {
    return Flyway.configure()
        .dataSource(DATABASE_SERVICE.getJdbcUrl(), "market_data_migrator", PASSWORD)
        .defaultSchema("market_data")
        .locations("classpath:db/marketdata");
  }

  private static SnapshotAccess datasetAccess(DatasetId dataset) {
    return new SnapshotAccess(
        id ->
            new AccessScope(
                Operation.STORE,
                id.value(),
                TpM1SyntheticFixtures.SOURCE,
                TpM1SyntheticFixtures.ACCOUNT,
                dataset.value(),
                null),
        (scope, decision) -> {},
        Clock.systemUTC());
  }

  private static DataSource writerSource() {
    var source = new PGSimpleDataSource();
    source.setUrl(DATABASE_SERVICE.getJdbcUrl());
    source.setUser(WRITER);
    source.setPassword(PASSWORD);
    return source;
  }

  private static void execute(String sql) throws SQLException {
    try (Connection connection =
            DriverManager.getConnection(
                DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
        var statement = connection.createStatement()) {
      for (String item : sql.split(";")) {
        if (!item.isBlank()) statement.execute(item);
      }
    }
  }
}
