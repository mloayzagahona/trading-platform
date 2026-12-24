package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementLookup;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeInventory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicLong;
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
 * Pins the TP-M1 {@code coverage-map.json} artifact (task 2.6 Step 7/8): a STAGED run writes the
 * map beside {@code data-quality.json} under {@code quality/<planId>/<datasetId>/} with a stable
 * schemaVersion-1 envelope whose totals agree with the staged {@code metadata_coverage} read back
 * through the stager and with the fixture ground truth; a gate-blocked run leaves no map anywhere
 * under the acquisition root; and a blocked attempt followed by valid operator corroboration
 * converges with the map present (recovery adjacency). Fixtures come from {@link
 * TpM1SyntheticFixtures}; every value is synthetic and price-free.
 */
class TpM1CoverageMapIntegrationTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final String SECRET = "secret-key-sentinel";
  private static final String DB_PASSWORD = "db-password-sentinel";

  /**
   * Production contract identity for the stub facts ({@code
   * productCode|venue|ticker|settlementDate} per MassiveContractCodec), cross-checked below against
   * the staged {@code contract_id} column so the derivation stays honest.
   */
  private static final String CONTRACT_ID = "MNQ|XCME|MNQZ6|2026-12-18";

  /** Fixture hole instants inside the weekend-gap sessions (each session spans 14:00–14:05Z). */
  private static final Instant FRIDAY_MINUTE = Instant.parse("2026-11-20T14:02:00Z");

  private static final Instant TUESDAY_MINUTE = Instant.parse("2026-11-24T14:02:00Z");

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
   * A mixed-kind STAGED run (observed bars plus operator-corroborated halt and no-trade minutes and
   * scheduled closures) writes the map beside {@code data-quality.json}; envelope fields,
   * per-session buckets, Σ-sessions totals, and the staged {@code metadata_coverage} all agree. Any
   * genuinely unknown minute would block the gate, so the success path pins empty {@code
   * unknownRanges} and leaves the unknown-shape proof to the Step 9 blocked-run tests.
   */
  @Test
  void canonicalSuccessWritesCoverageMapAsSiblingArtifact() throws Exception {
    var shape = TpM1SyntheticFixtures.weekendGapWindow();
    var gapped = withoutMinute(withoutMinute(shape, FRIDAY_MINUTE), TUESDAY_MINUTE);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000261");
    var evidence =
        coverageEvidence(
            dataset,
            evidenceEntry(FRIDAY_MINUTE, "VERIFIED_NO_TRADE")
                + ","
                + evidenceEntry(TUESDAY_MINUTE, "DOCUMENTED_HALT"));
    var run = stage(gapped, dataset, "rights-ref-coverage-map", evidence);
    var outcome = run.outcome();
    var staged = staged(outcome);

    Path qualityDir = qualityDirectory(run.root(), dataset);
    Path map = qualityDir.resolve("coverage-map.json");
    assertTrue(Files.isRegularFile(map), "coverage-map.json must sit beside data-quality.json");
    assertTrue(Files.isRegularFile(qualityDir.resolve("data-quality.json")));
    var mapJson = readJson(map);
    var qualityJson = readJson(qualityDir.resolve("data-quality.json"));

    assertEquals(1, mapJson.path("schemaVersion").asInt(-1));
    assertEquals(dataset.value(), mapJson.path("datasetId").asText());
    assertEquals(
        qualityDir.getParent().getFileName().toString(),
        mapJson.path("planId").asText(),
        "envelope planId must name the quality directory");
    assertEquals(
        qualityJson.path("calendarVersion").asText(),
        mapJson.path("scheduleVersion").asText(),
        "scheduleVersion comes from the frozen plan");
    assertEquals(
        qualityJson.path("calendarDigest").asText(),
        mapJson.path("scheduleHash").asText(),
        "scheduleHash comes from the frozen plan");
    assertEquals(outcome.canonicalDigest(), mapJson.path("canonicalDigest").asText());

    long hullMinutes = Duration.between(shape.windowStart(), shape.windowEnd()).toMinutes();
    var totals = mapJson.path("totals");
    assertEquals(hullMinutes, totals.path("expected").asLong(-1));
    assertEquals(gapped.bars().size(), totals.path("observed").asLong(-1));
    assertEquals(1, totals.path("verifiedNoTrade").asLong(-1));
    assertEquals(1, totals.path("documentedHalt").asLong(-1));
    assertEquals(0, totals.path("unknown").asLong(-1));
    assertEquals(
        hullMinutes - gapped.bars().size() - 2, totals.path("scheduledClosure").asLong(-1));

    var sessions = mapJson.path("sessions");
    assertTrue(sessions.isArray() && !sessions.isEmpty(), "expected per-session entries");
    String previousDay = "";
    for (JsonNode session : sessions) {
      for (String key :
          List.of(
              "tradingDay",
              "contractId",
              "expectedMinutes",
              "observedMinutes",
              "scheduledClosureMinutes",
              "documentedHaltMinutes",
              "verifiedNoTradeMinutes",
              "unknownGapMinutes",
              "unknownRanges")) {
        assertTrue(session.has(key), "session entry missing " + key);
      }
      assertTrue(session.path("unknownRanges").isArray(), "success path carries empty ranges");
      assertEquals(0, session.path("unknownRanges").size());
      assertEquals(CONTRACT_ID, session.path("contractId").asText());
      String day = session.path("tradingDay").asText();
      assertTrue(day.compareTo(previousDay) >= 0, "sessions sorted by tradingDay");
      previousDay = day;
    }
    assertEquals(2, sessions.size(), "two trading days in the weekend-gap window");
    var friday = sessionFor(sessions, "2026-11-20");
    assertEquals(4, friday.path("observedMinutes").asLong(-1));
    assertEquals(1, friday.path("verifiedNoTradeMinutes").asLong(-1));
    var tuesday = sessionFor(sessions, "2026-11-24");
    assertEquals(4, tuesday.path("observedMinutes").asLong(-1));
    assertEquals(1, tuesday.path("documentedHaltMinutes").asLong(-1));
    assertSessionsSumToTotals(sessions, totals);

    try (Connection admin = adminConnection()) {
      var dbCoverage = databaseCoverage(admin, dataset);
      assertCoverageEquals(dbCoverage, totals);
      assertEquals("STAGED", TpM1SyntheticFixtures.generationState(admin, dataset));
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset));
      var rows = TpM1SyntheticFixtures.readStagedRows(admin, dataset);
      assertEquals(CONTRACT_ID, rows.getFirst().contractId(), "contract-id derivation cross-check");
    }
    assertCoverageEquals(staged.coverage(), totals);
  }

  /** An uncorroborated in-session hole fires the gate: lifecycle blocked, no artifact, no map. */
  @Test
  void blockedRunWritesNoCoverageMap() throws Exception {
    var shape = TpM1SyntheticFixtures.weekendGapWindow();
    var gapped = withoutMinute(shape, TUESDAY_MINUTE);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000262");
    var run = stage(gapped, dataset, "rights-ref-blocked-map", null);
    var outcome = run.outcome();
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, outcome.state());
    assertEquals("MD_COVERAGE_UNRESOLVED", outcome.category());
    assertNull(outcome.staging(), "a gate-blocked run must not attempt staging");

    assertEquals(0, filesNamedUnder(run.root(), "manifest.json").size(), "no canonical artifact");
    assertEquals(0, filesNamedUnder(run.root(), "coverage-map.json").size(), "no coverage map");
    try (Connection admin = adminConnection()) {
      assertNull(TpM1SyntheticFixtures.generationState(admin, dataset));
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset));
    }
  }

  /** Recovery adjacency: the blocked attempt leaves no map; corroboration plus re-run converges. */
  @Test
  void mapAbsentWhenGateBlocksAndPresentOnRecovery() throws Exception {
    var shape = TpM1SyntheticFixtures.weekendGapWindow();
    var gapped = withoutMinute(shape, TUESDAY_MINUTE);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000263");

    var blocked = stage(gapped, dataset, "rights-ref-recovery-map", null).outcome();
    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, blocked.state());
    assertEquals("MD_COVERAGE_UNRESOLVED", blocked.category());
    assertEquals(0, filesNamedUnder(dir.resolve(dataset.value()), "coverage-map.json").size());

    var evidence = coverageEvidence(dataset, evidenceEntry(TUESDAY_MINUTE, "DOCUMENTED_HALT"));
    var recovered = stage(gapped, dataset, "rights-ref-recovery-map", evidence);
    var outcome = recovered.outcome();
    // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
    // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    var staged = staged(outcome);

    var maps = filesNamedUnder(recovered.root(), "coverage-map.json");
    assertEquals(1, maps.size(), "exactly one coverage map after recovery");
    var mapJson = readJson(maps.getFirst());
    assertEquals(outcome.canonicalDigest(), mapJson.path("canonicalDigest").asText());
    var totals = mapJson.path("totals");
    assertEquals(0, totals.path("unknown").asLong(-1));
    assertEquals(1, totals.path("documentedHalt").asLong(-1));
    assertEquals(gapped.bars().size(), totals.path("observed").asLong(-1));
    assertSessionsSumToTotals(mapJson.path("sessions"), totals);

    try (Connection admin = adminConnection()) {
      assertEquals("STAGED", TpM1SyntheticFixtures.generationState(admin, dataset));
      var dbCoverage = databaseCoverage(admin, dataset);
      assertCoverageEquals(dbCoverage, totals);
      assertEquals(1, dbCoverage.path("documentedHalt").asLong(-1));
    }
    assertEquals(1, staged.coverage().documentedHaltMinutes());
  }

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

  /** One half-open corroborating interval one minute wide, expanded per minute by the loader. */
  private static String evidenceEntry(Instant minute, String kind) {
    return "{\"contractId\":\""
        + CONTRACT_ID
        + "\",\"minuteStart\":\""
        + minute
        + "\",\"minuteEnd\":\""
        + minute.plusSeconds(60)
        + "\",\"kind\":\""
        + kind
        + "\",\"reason\":\"synthetic corroboration for the coverage-map test\","
        + "\"sourceRef\":\"tp-m1-coverage-map-test\","
        + "\"recordedBy\":\"operator-test\",\"recordedAt\":\"2026-12-23T00:00:00Z\"}";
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
                    "synthetic-coverage-map-test",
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

  /** Locates the {@code quality/<planId>/<datasetId>} directory holding the sibling reports. */
  private static Path qualityDirectory(Path root, DatasetId dataset) throws Exception {
    var matches = new ArrayList<Path>();
    for (Path planDir : childrenOf(root.resolve("quality"))) {
      Path datasetDir = planDir.resolve(dataset.value());
      if (Files.isDirectory(datasetDir)) matches.add(datasetDir);
    }
    assertEquals(1, matches.size(), "expected one quality directory for " + dataset.value());
    return matches.getFirst();
  }

  private static List<Path> childrenOf(Path directory) throws Exception {
    try (var walk = Files.list(directory)) {
      return walk.sorted().toList();
    }
  }

  private static List<Path> filesNamedUnder(Path root, String name) throws Exception {
    try (var walk = Files.walk(root)) {
      return walk.filter(path -> name.equals(path.getFileName().toString())).sorted().toList();
    }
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
