package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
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
import com.melg.trading.marketdata.governance.PurgeEvidence.LocationResult;
import com.melg.trading.marketdata.governance.PurgeEvidence.Outcome;
import com.melg.trading.marketdata.governance.PurgeInventory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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

/**
 * Pins the task 2.5 aggregate-parity host seam end to end: a collection outcome leaving {@link
 * TpM1AcquisitionHost#collect} carries the seven-frame parity digest computed through the
 * post-staging seam and matches the persisted attestation, and under task 2.7 the publication seam
 * carries it on to a PUBLISHED generation; a forced preparation failure fails closed under {@code
 * AGGREGATE_PARITY_INVALID} while the committed staging evidence survives; and a composition wired
 * without a generator can never silently reach STAGED. Mirrors the harness idioms of {@link
 * TpM1StagingParityIntegrationTest}; every value is synthetic.
 */
class TpM1AcquisitionHostAggregateWiringTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final String SECRET = "secret-key-sentinel";
  private static final String DB_PASSWORD = "db-password-sentinel";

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
   * Step 3(a): the parity seam attaches the attestation's parity digest, and task 2.7's publication
   * seam carries the outcome on to PUBLISHED while retaining the parity pin.
   */
  @Test
  void publishedOutcomeCarriesAggregateParityDigest() throws Exception {
    // Restored intended scope: ten consecutive trading weekdays (Oct 26 - Nov 6) straddle the
    // 2026-11-01 fallback, so the multi-day hull exercises the F3 hull-enriched calendar through
    // the full seam. Root-id resolution stays required for bucket mapping under the contract root.
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10),
            TpM1SyntheticFixtures.ROOT);
    Instant fallbackNoon = OffsetDateTime.parse("2026-11-01T12:00:00-05:00").toInstant();
    assertTrue(shape.windowStart().isBefore(fallbackNoon), "hull must start before the switch");
    assertTrue(fallbackNoon.isBefore(shape.windowEnd()), "hull must contain the 2026-11-01 switch");
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000a51");
    var outcome = collect(shape, dataset, "rights-ref-wiring-parity", generationFor(dataset));
    assertEquals(
        AcquisitionLifecycle.PUBLISHED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(dataset, outcome.publishedDatasetId(), "the publication seam must carry the id");
    assertNotNull(outcome.staging(), "expected a staging result");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    String digest = outcome.aggregateParityDigest();
    assertNotNull(digest, "the parity seam must attach an aggregate parity digest");
    assertFalse(digest.isBlank(), "the attached parity digest must be non-blank");
    assertEquals(
        scalar(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + dataset.value()
                + "'"),
        digest,
        "the attached digest must equal the persisted attestation parity digest");
  }

  /**
   * Step 3(b): a forced preparation failure (STORE access denied inside preparation) yields
   * FAILED/AGGREGATE_PARITY_INVALID with a sanitized fixed reason while the M1 staging commit
   * itself survives and is referenced by the outcome.
   */
  @Test
  void aggregateFailureReportsAggregateParityInvalidCategoryWithoutLosingStagingInfo()
      throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 12),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000a52");
    var denialGeneration =
        new TpM1AggregateGeneration(
            new TimescaleAggregatePreparation(
                writerSource(),
                new DatabaseReadiness(writerSource(), WRITER),
                // Trusted scopes resolve nothing: requireDataset denies deterministically.
                new SnapshotAccess(id -> null, (scope, decision) -> {}, Clock.systemUTC())));
    var outcome = collect(shape, dataset, "rights-ref-wiring-denied", denialGeneration);
    assertEquals(AcquisitionLifecycle.FAILED, outcome.state());
    assertEquals("AGGREGATE_PARITY_INVALID", outcome.category());
    assertEquals("Aggregate preparation failed", outcome.reason());
    assertNull(
        outcome.aggregateParityDigest(), "a rejected preparation must not fabricate a digest");
    assertEquals(dataset, outcome.datasetId(), "the dataset identity must survive the failure");
    assertNotNull(outcome.canonicalDigest(), "the canonical digest must survive the failure");
    assertNotNull(outcome.staging(), "the staging reference must be retained");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    assertNotNull(outcome.staging().staged(), "the staged dataset reference must be retained");
    assertTrue(
        m1RowCount(dataset) > 0, "staging itself stays committed after an aggregate failure");
  }

  /**
   * Step 3(c): fail-closed guard at the seam itself — a host composed without a generator on a
   * STAGED outcome produces a safe rejection retaining the staging evidence, never a silent skip
   * that would let an un-aggregated STAGED outcome escape.
   */
  @Test
  void nonWriterCompositionCannotReachStagedBranch() {
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000a53");
    var coverage = new CoverageAssessment(60, 60, 0, 0, 0, 0L);
    var staged = new StagedDataset(dataset, "f".repeat(64), coverage);
    var stagedOutcome =
        new CollectionOutcome(
            AcquisitionLifecycle.STAGED,
            null,
            null,
            dataset,
            "a".repeat(64),
            StagingResult.staged(staged),
            null,
            null);
    var request =
        new TpM1Acquisition.Request(
            dataset,
            "acct-1",
            dir.resolve("calendar.yaml"),
            "calendar-digest",
            List.of(LocalDate.parse("2026-10-26")),
            Instant.parse("2026-10-01T00:00:00Z"),
            Instant.parse("2027-01-01T00:00:00Z"),
            8,
            "rights-ref-wiring-null-generation");
    CollectionOutcome result =
        new TpM1AggregateParitySeam(null).applyStaged(request, stagedOutcome);
    assertEquals(AcquisitionLifecycle.FAILED, result.state(), "null generation must fail closed");
    assertEquals("AGGREGATE_PARITY_INVALID", result.category());
    assertEquals("Aggregate preparation failed", result.reason());
    assertNull(result.aggregateParityDigest(), "no digest may appear without a generation run");
    assertSame(stagedOutcome.staging(), result.staging(), "staging evidence must be retained");
    assertEquals(dataset, result.datasetId());
    assertEquals("a".repeat(64), result.canonicalDigest());
  }

  /** Composes host, stub provider, real stager, and the given generation over the container. */
  private CollectionOutcome collect(
      TpM1SyntheticFixtures.Shape shape,
      DatasetId dataset,
      String rightsReference,
      TpM1AggregateGeneration generation)
      throws Exception {
    Path base = dir.resolve(dataset.value());
    Path root = base.resolve("acquisition");
    Path pacing = base.resolve("pacing");
    Files.createDirectories(base);
    Path calendarFile = base.resolve("calendar.yaml");
    Files.writeString(calendarFile, shape.calendarYaml());
    var clock = new PacedRequestsTest.VirtualClock();
    var monotonic = new AtomicLong();
    EntitlementLookup lookup =
        (scope, now) ->
            Optional.of(
                new EntitlementEvidence(
                    "synthetic-wiring-test",
                    TpM1SyntheticFixtures.ACCOUNT,
                    TpM1SyntheticFixtures.SOURCE,
                    Set.of(Operation.ACQUIRE, Operation.STORE),
                    Set.of(dataset.value()),
                    new AccessScope.PlannedRange(shape.windowStart(), shape.windowEnd()),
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
                  .map(kind -> new LocationResult(kind.name(), kind, Outcome.REMOVED, null))
                  .toList());
      var publication =
          new TpM1PublicationEvidence(
              writerSource(),
              new DatabaseReadiness(writerSource(), WRITER),
              id -> {},
              root,
              clock,
              TpM1SyntheticFixtures.syntheticRightsResolver(request));
      return new TpM1AcquisitionHost(composition, generation, publication).collect(request, purge);
    }
  }

  private static TpM1AggregateGeneration generationFor(DatasetId dataset) {
    return new TpM1AggregateGeneration(
        new TimescaleAggregatePreparation(
            writerSource(), new DatabaseReadiness(writerSource(), WRITER), datasetAccess(dataset)));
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

  private static String scalar(String sql) throws SQLException {
    try (Connection connection = adminConnection();
        Statement statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      assertTrue(rows.next(), "expected exactly one row for " + sql);
      return rows.getString(1);
    }
  }

  private static long m1RowCount(DatasetId dataset) throws SQLException {
    try (Connection connection = adminConnection();
        Statement statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT count(*) FROM market_data.candle_1m WHERE dataset_id = '"
                    + dataset.value()
                    + "'::uuid")) {
      rows.next();
      return rows.getLong(1);
    }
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
        Statement statement = connection.createStatement()) {
      for (String item : sql.split(";")) {
        if (!item.isBlank()) statement.execute(item);
      }
    }
  }
}
