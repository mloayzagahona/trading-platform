package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationGate;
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
 * Pins the task 2.7 publication host seam end to end: a STAGED outcome carrying the task 2.5 parity
 * digest flows through the host publication branch to a PUBLISHED generation — exactly one atomic
 * publish, evidence row, and {@code dataset_current} pointer; a forced denial inside the
 * publication path fails closed under {@code PUBLICATION_INVALID} while the committed staging and
 * parity evidence survives; and a host composed without publication collaborators can never let an
 * un-published STAGED outcome escape silently. Mirrors the harness idioms of {@link
 * TpM1AcquisitionHostAggregateWiringTest}; every value is synthetic.
 */
class TpM1PublicationWiringTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final String SECRET = "secret-key-sentinel";
  private static final String DB_PASSWORD = "db-password-sentinel";

  private static final RevocationGate ALLOW_REVOCATIONS = datasetId -> {};
  private static final RevocationGate DENY_REVOCATIONS =
      datasetId -> {
        throw new DataAccessDeniedException(Reason.REVOKED);
      };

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

  /** Step 2(a): a STAGED outcome with parity digest publishes through the host seam. */
  @Test
  void stagedOutcomeWithParityDigestIsPublished() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000a61");
    var outcome =
        collect(
            shape,
            dataset,
            "rights-ref-wiring-publication",
            generationFor(dataset),
            ALLOW_REVOCATIONS,
            true);
    assertEquals(
        AcquisitionLifecycle.PUBLISHED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(dataset, outcome.publishedDatasetId(), "the published dataset id must be carried");
    assertNotNull(outcome.staging(), "the staging result must survive publication");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    String digest = outcome.aggregateParityDigest();
    assertNotNull(digest, "the parity digest must survive publication");
    assertFalse(digest.isBlank(), "the parity digest must be non-blank");
    assertEquals(
        scalar(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + dataset.value()
                + "'"),
        digest,
        "the parity digest must equal the persisted attestation");
    try (Connection connection = adminConnection()) {
      assertEquals(
          "PUBLISHED",
          TpM1SyntheticFixtures.generationState(connection, dataset),
          "the generation row must be PUBLISHED");
      assertEquals(
          1L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "exactly one dataset_current pointer must target the dataset");
      assertEquals(
          1L,
          count(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "the publisher must be invoked exactly once");
      assertEquals(
          "rights-ref-wiring-publication",
          scalar(
              "SELECT rights_reference FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "the evidence must carry the request's rights reference");
      assertEquals(
          "massive",
          scalar(
              "SELECT rights_source FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"));
      assertEquals(
          TpM1SyntheticFixtures.ACCOUNT,
          scalar(
              "SELECT rights_account FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"));
    }
  }

  /**
   * Step 2(b): a forced denial inside the publication path (STORE gate rejects during roll
   * preparation) fails closed under {@code PUBLICATION_INVALID} with a sanitized fixed reason while
   * the committed staging, the parity digest, and the staging dataset identity survive.
   */
  @Test
  void publicationFailureReportsPublicationInvalidWithoutLosingStagingInfo() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 12),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000a62");
    var outcome =
        collect(
            shape,
            dataset,
            "rights-ref-wiring-denied",
            generationFor(dataset),
            DENY_REVOCATIONS,
            true);
    assertEquals(AcquisitionLifecycle.FAILED, outcome.state());
    assertEquals("PUBLICATION_INVALID", outcome.category());
    assertEquals("Publication failed", outcome.reason());
    assertNull(outcome.publishedDatasetId(), "a failed publication must not fabricate an id");
    assertEquals(dataset, outcome.datasetId(), "the dataset identity must survive the failure");
    assertNotNull(outcome.canonicalDigest(), "the canonical digest must survive the failure");
    assertNotNull(outcome.staging(), "the staging reference must be retained");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    assertNotNull(outcome.staging().staged(), "the staged dataset reference must be retained");
    String digest = outcome.aggregateParityDigest();
    assertNotNull(digest, "the parity digest must be retained through the failure");
    assertEquals(
        scalar(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + dataset.value()
                + "'"),
        digest,
        "the retained parity digest must equal the persisted attestation");
    assertTrue(
        m1RowCount(dataset) > 0, "staging itself stays committed after a publication failure");
    try (Connection connection = adminConnection()) {
      assertEquals(
          0L,
          count(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "a failed publication must not write evidence");
      assertEquals(
          0L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "a failed publication must not move the pointer");
    }
  }

  /**
   * Step 2(c): fail-closed guard — a host composed without publication collaborators on a STAGED
   * outcome produces a safe rejection retaining the staging and parity evidence, never a silent
   * skip that would let an un-published STAGED outcome escape.
   */
  @Test
  void nonWriterCompositionCannotReachPublicationBranch() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000a63");
    var outcome =
        collect(
            shape,
            dataset,
            "rights-ref-wiring-null-publication",
            generationFor(dataset),
            ALLOW_REVOCATIONS,
            false);
    assertEquals(
        AcquisitionLifecycle.FAILED, outcome.state(), "an absent publisher must fail closed");
    assertEquals("PUBLICATION_INVALID", outcome.category());
    assertEquals("Publication failed", outcome.reason());
    assertNotNull(outcome.aggregateParityDigest(), "the parity seam ran before the guard");
    assertFalse(outcome.aggregateParityDigest().isBlank());
    assertNotNull(outcome.staging(), "the staging reference must be retained");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    assertEquals(dataset, outcome.datasetId());
    assertNotNull(outcome.canonicalDigest());
    assertNull(outcome.publishedDatasetId());
    try (Connection connection = adminConnection()) {
      assertEquals(
          0L,
          count(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "nothing may be published without a publisher");
      assertEquals(
          0L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "the pointer must not move without a publisher");
    }
  }

  /**
   * Step 2(d) (OD-4 Option A): a blank rights reference is rejected by the request invariant before
   * any host or publication work happens — a stable rejection with nothing published.
   */
  @Test
  void missingRightsReferenceDeclinesPublication() {
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000a64");
    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new TpM1Acquisition.Request(
                    dataset,
                    TpM1SyntheticFixtures.ACCOUNT,
                    dir.resolve("calendar.yaml"),
                    "calendar-digest",
                    List.of(LocalDate.parse("2026-10-26")),
                    Instant.parse("2026-10-01T00:00:00Z"),
                    Instant.parse("2027-01-01T00:00:00Z"),
                    8,
                    "   "));
    assertTrue(
        error.getMessage().contains("rightsReference"),
        () -> "unexpected rejection message: " + error.getMessage());
  }

  /** Composes host, stub provider, real stager, generation, and publication over the container. */
  private CollectionOutcome collect(
      TpM1SyntheticFixtures.Shape shape,
      DatasetId dataset,
      String rightsReference,
      TpM1AggregateGeneration generation,
      RevocationGate revocations,
      boolean withPublication)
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
                    "synthetic-publication-wiring-test",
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
              (metadata, stagerGate, stagerClock) ->
                  new TimescaleM1Stager(
                      metadata,
                      writerSource(),
                      stagerGate,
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
      TpM1AcquisitionHost host =
          withPublication
              ? new TpM1AcquisitionHost(
                  composition,
                  generation,
                  new TpM1PublicationEvidence(
                      writerSource(),
                      new DatabaseReadiness(writerSource(), WRITER),
                      revocations,
                      root,
                      clock,
                      TpM1SyntheticFixtures.syntheticRightsResolver(request)))
              : new TpM1AcquisitionHost(composition, generation);
      return host.collect(request, purge);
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

  private static long count(String sql) throws SQLException {
    try (Connection connection = adminConnection();
        Statement statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      assertTrue(rows.next(), "expected one count row for " + sql);
      return rows.getLong(1);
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
