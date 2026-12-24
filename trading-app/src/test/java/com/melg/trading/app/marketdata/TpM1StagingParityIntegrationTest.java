package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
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
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
 * Pins TP-M1 staging parity (SPEC-M1-STP-001 task 2.4) end to end: each synthetic session shape
 * drives {@link TpM1AcquisitionHost#collect} through runner, canonicalization, and the real {@link
 * TimescaleM1Stager} over Testcontainers/TimescaleDB, then asserts STAGED lifecycle, fixed v0.1
 * artifact layout, BR-M1STP-01 digest parity, independently assessed coverage, and reader isolation
 * (staged never published). Fixtures come from {@link TpM1SyntheticFixtures}; no production code is
 * modified and every value is synthetic.
 */
class TpM1StagingParityIntegrationTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final String SECRET = "secret-key-sentinel";
  private static final String DB_PASSWORD = "db-password-sentinel";
  private static final DateTimeFormatter CSV_TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx");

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

  /** Step 3: one regular full session reaches STAGED with artifact/staged digest parity. */
  @Test
  void regularSessionStagesWithCanonicalParity() throws Exception {
    assertFullParity(
        TpM1SyntheticFixtures.regularSession(LocalDate.parse("2026-11-18")),
        new DatasetId("aaaa0000-0000-0000-0000-000000000241"),
        "rights-ref-regular");
  }

  /** Step 3: the 2026-11-01 fallback window (repeated local hour, mixed offsets) stages cleanly. */
  @Test
  void dstSwitchWindowStagesWithCanonicalParity() throws Exception {
    assertFullParity(
        TpM1SyntheticFixtures.dstSwitchWindow(),
        new DatasetId("aaaa0000-0000-0000-0000-000000000242"),
        "rights-ref-dst-switch");
  }

  /** Step 3: a Friday-to-Tuesday window keeps the unobserved weekend gap as closure minutes. */
  @Test
  void weekendGapWindowStagesWithCanonicalParity() throws Exception {
    assertFullParity(
        TpM1SyntheticFixtures.weekendGapWindow(),
        new DatasetId("aaaa0000-0000-0000-0000-000000000243"),
        "rights-ref-weekend-gap");
  }

  /** Step 3: the fully-observed Thanksgiving-shortened shape stages with exact coverage. */
  @Test
  void shortenedSessionWindowStagesWithCanonicalParity() throws Exception {
    assertFullParity(
        TpM1SyntheticFixtures.shortenedSessionWindow(),
        new DatasetId("aaaa0000-0000-0000-0000-000000000244"),
        "rights-ref-shortened");
  }

  /**
   * Step 4 (AC-M1STP-008, BR-M1STP-04): bars served with null {@code dollar_volume}/ {@code
   * transactions} stage, and database readback plus canonical CSV keep NULL — never 0.
   */
  @Test
  void nullDollarVolumeAndTradeCountStayNullAndRoundTripExactly() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withoutTotals(
            TpM1SyntheticFixtures.regularSession(LocalDate.parse("2026-11-17")));
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000245");
    var run = stage(shape, dataset, "rights-ref-null-totals");
    var staged = staged(run.outcome());
    var artifact = locateArtifact(run.root());
    TpM1SyntheticFixtures.assertArtifactDigestParity(run.outcome(), artifact);
    TpM1SyntheticFixtures.assertCoverageParity(staged.coverage(), shape);

    try (Connection admin = adminConnection()) {
      List<TpM1SyntheticFixtures.StagedRow> rows =
          TpM1SyntheticFixtures.readStagedRows(admin, dataset);
      assertEquals(shape.bars().size(), rows.size());
      for (var row : rows) {
        assertNull(row.dollarVolume(), "dollar_volume must stay NULL, never 0");
        assertNull(row.tradeCount(), "trade_count must stay NULL, never 0");
      }
      assertEquals(
          0, countNonNullTotals(admin, dataset), "database must not coalesce NULL totals to 0");
    }
    for (Path partition : partitions(artifact)) {
      for (String line : Files.readAllLines(partition)) {
        if (line.startsWith("root,")) continue;
        String[] cells = line.split(",", -1);
        assertEquals("", cells[13], "canonical dollar_volume cell must be empty");
        assertEquals("", cells[14], "canonical trade_count cell must be empty");
      }
    }
  }

  /**
   * Step 4 (AC-M1STP-014, BR-M1STP-01): sources spelled {@code 20000.50} versus {@code 20000.5}
   * normalize to one logical value — two identically-valued shapes yield equal logical digests.
   */
  @Test
  void numericallyEqualDecimalSpellingsAreOneLogicalValue() throws Exception {
    var standard = TpM1SyntheticFixtures.regularSession(LocalDate.parse("2026-11-17"));
    var respelled =
        TpM1SyntheticFixtures.remap(
            standard,
            bar ->
                new TpM1SyntheticFixtures.SyntheticBar(
                    bar.barStart(),
                    bar.sessionLabel(),
                    plain(bar.open()),
                    plain(bar.high()),
                    plain(bar.low()),
                    plain(bar.close()),
                    bar.volume(),
                    bar.dollarVolume(),
                    bar.tradeCount()));
    var first = new DatasetId("aaaa0000-0000-0000-0000-000000000246");
    var second = new DatasetId("aaaa0000-0000-0000-0000-000000000247");
    var standardRun = stage(standard, first, "rights-ref-spelling");
    var respelledRun = stage(respelled, second, "rights-ref-spelling");
    staged(standardRun.outcome());
    staged(respelledRun.outcome());
    TpM1SyntheticFixtures.assertArtifactDigestParity(
        standardRun.outcome(), locateArtifact(standardRun.root()));
    TpM1SyntheticFixtures.assertArtifactDigestParity(
        respelledRun.outcome(), locateArtifact(respelledRun.root()));
    assertEquals(
        standardRun.outcome().canonicalDigest(),
        respelledRun.outcome().canonicalDigest(),
        "numerically equal decimal spellings must collapse to one logical value (BR-M1STP-01)");

    try (Connection admin = adminConnection()) {
      List<TpM1SyntheticFixtures.StagedRow> standardRows =
          TpM1SyntheticFixtures.readStagedRows(admin, first);
      List<TpM1SyntheticFixtures.StagedRow> respelledRows =
          TpM1SyntheticFixtures.readStagedRows(admin, second);
      assertEquals(standardRows.size(), respelledRows.size());
      for (int i = 0; i < standardRows.size(); i++) {
        var left = standardRows.get(i);
        var right = respelledRows.get(i);
        assertEquals(left.barStart(), right.barStart());
        assertEquals(0, left.open().compareTo(right.open()));
        assertEquals(0, left.high().compareTo(right.high()));
        assertEquals(0, left.low().compareTo(right.low()));
        assertEquals(0, left.close().compareTo(right.close()));
        assertEquals(0, left.dollarVolume().compareTo(right.dollarVolume()));
        assertEquals(left.volume(), right.volume());
        assertEquals(left.tradeCount(), right.tradeCount());
        assertEquals(left.sourceBarCount(), right.sourceBarCount());
      }
    }
  }

  /**
   * Step 4 (AC-M1STP-014): canonical CSV versus database rows match field by field on a sanitized
   * multi-session fixture — plain-decimal OHLC, BIGINT volume, nullable totals, {@code
   * source_bar_count}, and every remaining column.
   */
  @Test
  void stagedRowsMatchArtifactFieldByFieldOnSanitizedFixture() throws Exception {
    var shape = TpM1SyntheticFixtures.weekendGapWindow();
    var dataset = new DatasetId("aaaa0000-0000-0000-0000-000000000248");
    var run = stage(shape, dataset, "rights-ref-field-by-field");
    var staged = staged(run.outcome());
    var artifact = locateArtifact(run.root());
    TpM1SyntheticFixtures.assertArtifactDigestParity(run.outcome(), artifact);
    TpM1SyntheticFixtures.assertCanonicalV01Layout(artifact);
    TpM1SyntheticFixtures.assertCoverageParity(staged.coverage(), shape);

    Map<Instant, String[]> csvRows = new HashMap<>();
    for (Path partition : partitions(artifact)) {
      List<String> lines = Files.readAllLines(partition);
      for (String line : lines.subList(1, lines.size())) {
        String[] cells = line.split(",", -1);
        assertEquals(21, cells.length, "v0.1 rows carry exactly 21 columns");
        csvRows.put(OffsetDateTime.parse(cells[5], CSV_TIMESTAMP).toInstant(), cells);
      }
    }
    assertEquals(shape.bars().size(), csvRows.size());

    try (Connection admin = adminConnection()) {
      List<TpM1SyntheticFixtures.StagedRow> rows =
          TpM1SyntheticFixtures.readStagedRows(admin, dataset);
      assertEquals(csvRows.size(), rows.size());
      for (var row : rows) {
        String[] cells = csvRows.get(row.barStart());
        assertNotNull(cells, "canonical CSV is missing row " + row.barStart());
        assertEquals(row.root(), cells[0]);
        assertEquals(row.venue(), cells[1]);
        assertEquals(row.contractId(), cells[2]);
        assertEquals(row.ticker(), cells[3]);
        assertEquals(row.timeframe(), cells[4]);
        assertEquals(row.barEnd(), OffsetDateTime.parse(cells[6], CSV_TIMESTAMP).toInstant());
        assertEquals(row.sessionDate().toString(), cells[7]);
        assertPlainDecimal(cells[8], row.open());
        assertPlainDecimal(cells[9], row.high());
        assertPlainDecimal(cells[10], row.low());
        assertPlainDecimal(cells[11], row.close());
        assertEquals(row.volume(), Long.parseLong(cells[12]), "BIGINT volume parity");
        assertNullableDecimal(cells[13], row.dollarVolume());
        assertNullableLong(cells[14], row.tradeCount());
        assertEquals(
            row.sourceBarCount(),
            Long.parseLong(cells[15]),
            "source_bar_count parity (AC-M1STP-014)");
        assertEquals(row.expectedTradingMinutes(), Long.parseLong(cells[16]));
        assertEquals(row.observedMinutes(), Long.parseLong(cells[17]));
        assertEquals(row.verifiedNoTradeMinutes(), Long.parseLong(cells[18]));
        assertEquals(row.quality(), cells[19]);
        assertEquals(row.source(), cells[20]);
      }
    }
  }

  private record CaseRun(CollectionOutcome outcome, Path root) {}

  /** Drives the full host path for one shape and asserts every parity obligation. */
  private void assertFullParity(
      TpM1SyntheticFixtures.Shape shape, DatasetId dataset, String rightsReference)
      throws Exception {
    var run = stage(shape, dataset, rightsReference);
    var staged = staged(run.outcome());
    var artifact = locateArtifact(run.root());
    TpM1SyntheticFixtures.assertArtifactDigestParity(run.outcome(), artifact);
    TpM1SyntheticFixtures.assertCanonicalV01Layout(artifact);
    TpM1SyntheticFixtures.assertCoverageParity(staged.coverage(), shape);
    try (Connection admin = adminConnection()) {
      TpM1SyntheticFixtures.assertDatabaseCoverageParity(
          admin, dataset, shape, run.outcome().canonicalDigest());
      assertEquals("STAGED", TpM1SyntheticFixtures.generationState(admin, dataset));
      assertEquals(
          0, TpM1SyntheticFixtures.currentPointers(admin, dataset), "readers must see nothing new");
    }
  }

  /** Composes host, stub provider, and the real stager over the shared container, then collects. */
  private CaseRun stage(
      TpM1SyntheticFixtures.Shape shape, DatasetId dataset, String rightsReference)
      throws Exception {
    Path base = dir.resolve(dataset.value());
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
                    "synthetic-parity-test",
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

  private static Path locateArtifact(Path root) throws Exception {
    try (var walk = Files.walk(root)) {
      List<Path> manifests =
          walk.filter(path -> "manifest.json".equals(path.getFileName().toString())).toList();
      assertEquals(1, manifests.size(), "expected exactly one canonical artifact under " + root);
      return manifests.getFirst().getParent();
    }
  }

  private static List<Path> partitions(Path artifact) throws Exception {
    try (var walk = Files.walk(artifact)) {
      return walk.filter(path -> path.toString().endsWith(".csv")).sorted().toList();
    }
  }

  private static String plain(String decimal) {
    return new BigDecimal(decimal).stripTrailingZeros().toPlainString();
  }

  private static void assertPlainDecimal(String cell, BigDecimal expected) {
    assertTrue(cell.matches("\\d+(\\.\\d+)?"), "plain decimal required, got " + cell);
    assertEquals(0, new BigDecimal(cell).compareTo(expected));
  }

  private static void assertNullableDecimal(String cell, BigDecimal expected) {
    if (expected == null) {
      assertEquals("", cell, "NULL totals must render as empty CSV cells");
      return;
    }
    assertPlainDecimal(cell, expected);
  }

  private static void assertNullableLong(String cell, Long expected) {
    if (expected == null) {
      assertEquals("", cell, "NULL totals must render as empty CSV cells");
      return;
    }
    assertEquals(expected.longValue(), Long.parseLong(cell));
  }

  private static long countNonNullTotals(Connection admin, DatasetId dataset) throws SQLException {
    try (var statement =
        admin.prepareStatement(
            "SELECT count(*) FROM market_data.candle_1m WHERE dataset_id = ?::uuid"
                + " AND (dollar_volume IS NOT NULL OR trade_count IS NOT NULL)")) {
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
