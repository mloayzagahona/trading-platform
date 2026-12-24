package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
 * Demonstrates durable resume at the TP-M1 path (plan Step 5; REQ-M1STP-009, AF-M1STP-02,
 * INV-M1STP-01/02, EX-M1STP-04, AC-M1STP-009). An interrupted COPY retried under the same dataset
 * ID converges to exactly one STAGED generation whose digest equals the canonical artifact digest;
 * concurrent same-ID attempts converge on one stage; the previously pinned generation stays intact
 * and readable through failure windows; and entitlement revocation mid-COPY rolls back every staged
 * row with no partial generation visible.
 *
 * <p>Fault placement: every fault is injected INSIDE the full TP-M1 path. The host composition's
 * {@link TpM1AcquisitionComposition.StagerFactory} supplies the real {@link TimescaleM1Stager}
 * wired to its test-only {@code beforeCopy} seam (the mechanism of D2 {@code
 * TimescaleM1StagerTest.interruptedCopyCanRetrySameId}:490, {@code
 * revocationDuringCopyRollsBackStagedRows}:522, and {@code
 * concurrentSameIdAttemptsConvergeOnOneStage}:757), so canonicalization produces the artifact and
 * staging fails or is revoked within one genuine acquisition run — resume semantics are
 * demonstrated on TP-M1-path data end to end rather than against a separately produced artifact.
 * Revocation flips the composition's {@code RevocationGate}, which the production {@link
 * com.melg.trading.marketdata.governance.EntitlementGate} consults on every scoped access, the same
 * consultation point the D2 {@code RevocationCoordinator.suspend} drove. Fixtures come from {@link
 * TpM1SyntheticFixtures}; no production code is modified and every value is synthetic.
 */
class TpM1StagingResumeIntegrationTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final String SECRET = "secret-key-sentinel";
  private static final String DB_PASSWORD = "db-password-sentinel";

  /**
   * Fixed far-future entitlement expiry: the hooked stager consults its gate under the system UTC
   * clock while the composition uses the virtual clock, so coverage must hold under both.
   */
  private static final Instant NEVER_EXPIRES = Instant.parse("2099-12-31T23:59:59Z");

  private static final PostgreSQLContainer DATABASE_SERVICE =
      new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
          .withDatabaseName(DATABASE)
          .withPassword(PASSWORD)
          .withCommand("postgres", "-c", "timezone=UTC");

  private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();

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
   * AF-M1STP-02: a mid-COPY interruption leaves nothing committed; the same-ID retry converges to
   * exactly one STAGED generation whose digest equals the canonical artifact digest of both the
   * interrupted and the resumed attempt.
   */
  @Test
  void interruptedCopyResumesToIdenticalGeneration() throws Exception {
    var shape = TpM1SyntheticFixtures.regularSession(LocalDate.parse("2026-11-18"));
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000251");
    String rightsReference = "rights-ref-resume";

    CaseRun interrupted =
        collect(
            shape,
            dataset,
            rightsReference,
            () -> {
              throw new IllegalStateException("injected mid-COPY failure");
            },
            null);
    assertEquals(
        AcquisitionLifecycle.FAILED,
        interrupted.outcome().state(),
        () -> interrupted.outcome().category() + " " + interrupted.outcome().reason());
    assertNotNull(interrupted.outcome().staging(), "expected a staging result");
    assertEquals(
        StagingResult.Status.RETRYABLE,
        interrupted.outcome().staging().status(),
        () -> String.valueOf(interrupted.outcome().staging()));
    assertNull(interrupted.outcome().staging().staged());
    try (Connection admin = adminConnection()) {
      assertNull(
          TpM1SyntheticFixtures.generationState(admin, dataset),
          "an interrupted attempt commits no generation");
      assertEquals(0, rowCount(admin, "candle_1m", dataset));
      assertEquals(0, rowCount(admin, "dataset_metadata", dataset));
      assertEquals(0, rowCount(admin, "dataset_attestation", dataset));
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset));
    }

    CaseRun resumed = collect(shape, dataset, rightsReference, null, null);
    StagedDataset staged = staged(resumed.outcome());
    Path artifact = locateArtifact(resumed.root());
    TpM1SyntheticFixtures.assertArtifactDigestParity(resumed.outcome(), artifact);
    TpM1SyntheticFixtures.assertCoverageParity(staged.coverage(), shape);
    String interruptedDigest =
        TpM1SyntheticFixtures.readManifest(locateArtifact(interrupted.root()))
            .path("logicalDigest")
            .asText();
    assertEquals(
        interruptedDigest,
        staged.digest(),
        "the resumed generation must equal the interrupted attempt's canonical digest");
    try (Connection admin = adminConnection()) {
      assertEquals(
          "STAGED",
          TpM1SyntheticFixtures.generationState(admin, dataset),
          "exactly one STAGED generation after resume");
      TpM1SyntheticFixtures.assertDatabaseCoverageParity(admin, dataset, shape, staged.digest());
      assertEquals(shape.bars().size(), rowCount(admin, "candle_1m", dataset));
      assertEquals(1, rowCount(admin, "dataset_metadata", dataset));
      assertEquals(1, rowCount(admin, "dataset_attestation", dataset));
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset));
    }
  }

  /**
   * AF-M1STP-02 / INV-M1STP-01 at the TP-M1 path: two concurrent full acquisitions of the same
   * dataset ID converge on one STAGED generation carrying one logical digest (mirrors the D2
   * concurrent-attempts mechanism, driven through host collection instead of the stager seam).
   */
  @Test
  void concurrentSameIdAttemptsConvergeOnOneStageAtTpM1Path() throws Exception {
    var shape = TpM1SyntheticFixtures.regularSession(LocalDate.parse("2026-11-19"));
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000252");

    CaseRun runA;
    CaseRun runB;
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<CaseRun> first =
          pool.submit(() -> collect(shape, dataset, "rights-ref-concurrent", null, null));
      Future<CaseRun> second =
          pool.submit(() -> collect(shape, dataset, "rights-ref-concurrent", null, null));
      runA = first.get(120, TimeUnit.SECONDS);
      runB = second.get(120, TimeUnit.SECONDS);
    } finally {
      pool.shutdown();
    }
    String digest = staged(runA.outcome()).digest();
    assertEquals(digest, staged(runB.outcome()).digest(), "both attempts carry the one digest");

    try (Connection admin = adminConnection()) {
      assertEquals(
          "STAGED",
          TpM1SyntheticFixtures.generationState(admin, dataset),
          "converged on exactly one STAGED generation");
      assertEquals(shape.bars().size(), rowCount(admin, "candle_1m", dataset));
      assertEquals(1, rowCount(admin, "dataset_metadata", dataset));
      assertEquals(1, rowCount(admin, "dataset_attestation", dataset));
      TpM1SyntheticFixtures.assertDatabaseCoverageParity(admin, dataset, shape, digest);
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset));
    }
  }

  /**
   * INV-M1STP-02: while a second dataset's staging attempt is interrupted and rolled back — and
   * again after that attempt resumes to STAGED — the previously pinned generation of the first
   * dataset stays intact (generation state, evidence parity, row content) and readable by the
   * authorized administrative connection, still unpublished.
   */
  @Test
  void previousPinnedGenerationStaysIntactAndReadableThroughout() throws Exception {
    var pinnedShape = TpM1SyntheticFixtures.regularSession(LocalDate.parse("2026-11-18"));
    var pinned = new DatasetId("aaaa0000-0000-0000-0000-000000000253");
    CaseRun pinnedRun = collect(pinnedShape, pinned, "rights-ref-pinned", null, null);
    String pinnedDigest = staged(pinnedRun.outcome()).digest();

    var secondShape = TpM1SyntheticFixtures.regularSession(LocalDate.parse("2026-11-20"));
    var second = new DatasetId("aaaa0000-0000-0000-0000-000000000254");
    String secondRights = "rights-ref-second";
    CaseRun interrupted =
        collect(
            secondShape,
            second,
            secondRights,
            () -> {
              throw new IllegalStateException("injected mid-COPY failure");
            },
            null);
    assertEquals(
        AcquisitionLifecycle.FAILED,
        interrupted.outcome().state(),
        () -> interrupted.outcome().category() + " " + interrupted.outcome().reason());
    try (Connection admin = adminConnection()) {
      assertNull(TpM1SyntheticFixtures.generationState(admin, second));
      assertEquals(0, rowCount(admin, "candle_1m", second));
    }
    assertIntactAndReadable(
        pinned, pinnedShape, pinnedDigest, "during the second dataset's interruption window");

    CaseRun resumed = collect(secondShape, second, secondRights, null, null);
    staged(resumed.outcome());
    assertIntactAndReadable(pinned, pinnedShape, pinnedDigest, "after the second dataset resumed");
  }

  /**
   * EX-M1STP-04: entitlement revocation landing mid-COPY denies the post-copy access check, the
   * staging transaction rolls back, and no partial generation is visible for the dataset. At the
   * host boundary every {@code DATA_ACCESS_DENIED} category is sanitized to the AUTH_BLOCKED
   * lifecycle without the staging attachment ({@code TpM1AcquisitionHost}:164-167), so the denial
   * is pinned there; the canonical artifact still exists on disk, proving the fault fired during
   * the COPY of a fully canonicalized artifact rather than earlier in the run.
   */
  @Test
  void revocationDuringCopyRollsBackStagedRowsAtTpM1Path() throws Exception {
    var shape = TpM1SyntheticFixtures.regularSession(LocalDate.parse("2026-11-23"));
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000255");
    AtomicBoolean revoked = new AtomicBoolean();

    CaseRun run = collect(shape, dataset, "rights-ref-revoked", () -> revoked.set(true), revoked);

    assertEquals(
        AcquisitionLifecycle.AUTH_BLOCKED,
        run.outcome().state(),
        () -> run.outcome().category() + " " + run.outcome().reason());
    assertEquals("DATA_ACCESS_DENIED", run.outcome().category());
    assertNull(run.outcome().staging(), "the host boundary sanitizes the denial attachment");
    assertNotNull(locateArtifact(run.root()), "canonicalization completed before the COPY fault");
    try (Connection admin = adminConnection()) {
      assertNull(
          TpM1SyntheticFixtures.generationState(admin, dataset),
          "no partial generation is visible after rollback");
      assertEquals(0, rowCount(admin, "candle_1m", dataset));
      assertEquals(0, rowCount(admin, "dataset_metadata", dataset));
      assertEquals(0, rowCount(admin, "dataset_attestation", dataset));
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset));
    }
  }

  /* ---------------- harness -------------------- */

  private record CaseRun(CollectionOutcome outcome, Path root) {}

  /**
   * Drives one full TP-M1 collection over the shared container. A non-null {@code beforeCopyHook}
   * wires the stager's test-only mid-COPY seam into the host-supplied stager; a non-null {@code
   * revocationFlip} turns the composition's {@code RevocationGate} into a denial once the flag is
   * set. Nulls on both produce the plain production-wired stager factory.
   */
  private CaseRun collect(
      TpM1SyntheticFixtures.Shape shape,
      DatasetId dataset,
      String rightsReference,
      Runnable beforeCopyHook,
      AtomicBoolean revocationFlip)
      throws Exception {
    Path base = dir.resolve("run-" + RUN_SEQUENCE.incrementAndGet());
    Path root = base.resolve("acquisition");
    Path pacing = base.resolve("pacing");
    Files.createDirectories(base);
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
                    "synthetic-resume-test",
                    TpM1SyntheticFixtures.ACCOUNT,
                    TpM1SyntheticFixtures.SOURCE,
                    Set.of(Operation.ACQUIRE, Operation.STORE),
                    Set.of(dataset.value()),
                    new PlannedRange(shape.windowStart(), shape.windowEnd()),
                    shape.windowStart(),
                    NEVER_EXPIRES,
                    true));
    try (var stub = new StubMarketDataServer()) {
      shape.serve(stub);
      var composition =
          new TpM1AcquisitionComposition(
              root,
              pacing,
              scope -> Origin.LICENSED,
              lookup,
              revocationFlip == null
                  ? datasetId -> {}
                  : datasetId -> {
                    if (revocationFlip.get()) {
                      throw new DataAccessDeniedException(DataAccessDeniedException.Reason.REVOKED);
                    }
                  },
              beforeCopyHook == null
                  ? (metadata, gate, stagerClock) ->
                      new TimescaleM1Stager(
                          metadata,
                          writerSource(),
                          gate,
                          new DatabaseReadiness(writerSource(), WRITER),
                          stagerClock)
                  : (metadata, gate, stagerClock) ->
                      new TimescaleM1Stager(
                          metadata,
                          writerSource(),
                          gate,
                          new DatabaseReadiness(writerSource(), WRITER),
                          beforeCopyHook,
                          () -> {}),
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

  /** Asserts the pinned generation survived: state, evidence parity, first-row content, unread. */
  private void assertIntactAndReadable(
      DatasetId dataset, TpM1SyntheticFixtures.Shape shape, String digest, String when)
      throws Exception {
    try (Connection admin = adminConnection()) {
      assertEquals("STAGED", TpM1SyntheticFixtures.generationState(admin, dataset), when);
      TpM1SyntheticFixtures.assertDatabaseCoverageParity(admin, dataset, shape, digest);
      var rows = TpM1SyntheticFixtures.readStagedRows(admin, dataset);
      assertEquals(shape.bars().size(), rows.size(), when);
      assertEquals(0, TpM1SyntheticFixtures.currentPointers(admin, dataset), when);
      Instant firstStart =
          shape.bars().stream()
              .map(TpM1SyntheticFixtures.SyntheticBar::barStart)
              .min(Comparator.naturalOrder())
              .orElseThrow();
      var stored =
          rows.stream().filter(row -> row.barStart().equals(firstStart)).findFirst().orElseThrow();
      var expected =
          shape.bars().stream()
              .filter(bar -> bar.barStart().equals(firstStart))
              .findFirst()
              .orElseThrow();
      assertEquals(0, new BigDecimal(expected.open()).compareTo(stored.open()), when);
      assertEquals(0, new BigDecimal(expected.high()).compareTo(stored.high()), when);
      assertEquals(0, new BigDecimal(expected.low()).compareTo(stored.low()), when);
      assertEquals(0, new BigDecimal(expected.close()).compareTo(stored.close()), when);
      assertEquals(expected.volume(), stored.volume(), when);
    }
  }

  private static Path locateArtifact(Path root) throws Exception {
    try (var walk = Files.walk(root)) {
      var manifests =
          walk.filter(path -> "manifest.json".equals(path.getFileName().toString())).toList();
      assertEquals(1, manifests.size(), "expected exactly one canonical artifact under " + root);
      return manifests.getFirst().getParent();
    }
  }

  private static long rowCount(Connection admin, String table, DatasetId dataset)
      throws SQLException {
    try (var statement =
        admin.prepareStatement(
            "SELECT count(*) FROM market_data." + table + " WHERE dataset_id = ?::uuid")) {
      statement.setString(1, dataset.value());
      try (var rows = statement.executeQuery()) {
        rows.next();
        return rows.getLong(1);
      }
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
