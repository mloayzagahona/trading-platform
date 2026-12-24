package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementLookup;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeEvidence.LocationResult;
import com.melg.trading.marketdata.governance.PurgeEvidence.Outcome;
import com.melg.trading.marketdata.governance.PurgeInventory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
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
 * Composes the real {@link TpM1AcquisitionHost} with the real {@link TimescaleM1Stager} over the
 * Timescale/testcontainers fixture, so REQ-M1ACQ-017/018 are exercised together through the full
 * collection-to-staging path rather than in isolation.
 */
class TpM1AcquisitionHostTimescaleM1StagerIntegrationTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final String SECRET = "secret-key-sentinel";
  private static final String DB_PASSWORD = "db-password-sentinel";
  private static final Instant START = Instant.parse("2026-11-20T14:00:00Z");
  private static final Instant END = START.plusSeconds(180);
  private static final String DATASET_ID = "aaaa0000-0000-0000-0000-000000000071";
  private static final DatasetId DATASET = new DatasetId(DATASET_ID);
  private static final String ACCOUNT = "acct-1";
  private static final String SOURCE = "massive";
  private static final String RIGHTS_REFERENCE = "rights-ref-1";
  private static final LocalDate TRADING_DAY = LocalDate.parse("2026-11-20");
  private static final String CALENDAR_YAML =
      """
      id: CME
      version: fixture
      exchangeTimeZone: America/New_York
      sessions:
        - tradingDay: 2026-11-20
          intervals:
            - open: 2026-11-20T09:00:00-05:00
              close: 2026-11-20T09:03:00-05:00
      """;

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

  @Test
  void hostCollectStagesIntoRealTimescaleStagerWithRightsFlow() throws Exception {
    var clock = new VirtualClock();
    var monotonic = new AtomicLong();
    var expiresAt = clock.instant().plusSeconds(3_000_000);
    Path base = dir.resolve("case");
    Path root = base.resolve("acquisition");
    Path pacing = base.resolve("pacing");
    Path calendarFile = base.resolve("calendar.yaml");
    Files.createDirectories(base);
    // Bucket mapping resolves calendars by tick root, so the aggregate path needs the fixture
    // calendar's id to be the contract root; the digest recomputes from the written bytes.
    Files.writeString(
        calendarFile,
        CALENDAR_YAML.replaceFirst("^id: [^\n]*", "id: " + TpM1SyntheticFixtures.ROOT));
    String calendarDigest = digest(calendarFile);

    // Record every scope the host and the real stager ask to authorize, and deny any scope
    // whose source/account does not match the approved rights so a rights-flow regression fails
    // staging instead of passing silently.
    List<AccessScope> scopesSeen = new ArrayList<>();
    EntitlementLookup lookup =
        (scope, now) -> {
          scopesSeen.add(scope);
          if (!ACCOUNT.equals(scope.account()) || !SOURCE.equals(scope.source())) {
            return Optional.empty();
          }
          return Optional.of(
              new EntitlementEvidence(
                  "synthetic-host-writer-test",
                  ACCOUNT,
                  SOURCE,
                  Set.of(Operation.ACQUIRE, Operation.STORE),
                  Set.of(DATASET_ID),
                  new PlannedRange(START, END),
                  START,
                  expiresAt,
                  true));
        };

    try (var stub = new StubMarketDataServer()) {
      respondWithSuccess(stub);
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
              DATASET,
              ACCOUNT,
              calendarFile,
              calendarDigest,
              List.of(TRADING_DAY),
              START,
              clock.instant().plusSeconds(600),
              8,
              RIGHTS_REFERENCE);
      var purge =
          new PurgeEvidence(
              DATASET,
              clock.instant(),
              Arrays.stream(PurgeInventory.Kind.values())
                  .map(kind -> new LocationResult(kind.name(), kind, Outcome.REMOVED, null))
                  .toList());

      var outcome =
          new TpM1AcquisitionHost(
                  composition,
                  new TpM1AggregateGeneration(
                      new TimescaleAggregatePreparation(
                          writerSource(),
                          new DatabaseReadiness(writerSource(), WRITER),
                          datasetAccess())))
              .collect(request, purge);

      // OD-1: the two-arg host fail-closes publication, so a staged+parity outcome is
      // FAILED/PUBLICATION_INVALID with the staging and parity evidence retained.
      assertEquals(
          AcquisitionLifecycle.FAILED,
          outcome.state(),
          () -> outcome.category() + " " + outcome.reason());
      assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
      StagingResult staged = outcome.staging();
      assertNotNull(staged);
      assertEquals(StagingResult.Status.STAGED, staged.status());
      assertEquals(outcome.canonicalDigest(), staged.staged().digest());
      assertEquals(3, staged.staged().coverage().observedMinutes());
      assertEquals(0, staged.staged().coverage().unknownMinutes());

      // The real stager authorized a STORE scope carrying the manifest rights source/account.
      assertTrue(
          scopesSeen.stream()
              .anyMatch(scope ->
                  scope.operation() == Operation.STORE
                      && DATASET_ID.equals(scope.inputReference())
                      && DATASET_ID.equals(scope.datasetId())
                      && ACCOUNT.equals(scope.account())
                      && SOURCE.equals(scope.source())),
          "expected a STORE scope with manifest rights source/account: " + scopesSeen);

      // Manifest rights fields flow end-to-end into the collected artifact.
      Path manifest = null;
      try (var walk = Files.walk(root)) {
        for (Path path : walk.filter(Files::isRegularFile).toList()) {
          if ("manifest.json".equals(path.getFileName().toString())) manifest = path;
        }
      }
      assertNotNull(manifest, "expected manifest.json under " + root);
      JsonNode json = JsonMapper.builder().build().readTree(Files.readString(manifest));
      assertEquals(RIGHTS_REFERENCE, json.path("rights_reference").asText());
      assertEquals(SOURCE, json.path("rights_source").asText());
      assertEquals(ACCOUNT, json.path("rights_account").asText());
      // Calendar identity propagates end-to-end: request -> plan -> metadata -> manifest
      // (AC-M1CAL-005). CALENDAR_YAML pins `version: fixture`; calendarDigest is the SHA-256
      // of the calendar file computed above.
      assertEquals("fixture", json.path("calendarVersion").asText());
      assertEquals(calendarDigest, json.path("calendarDigest").asText());

      // Data landed in the real hypertable; nothing is published to dataset_current.
      try (Connection connection =
              DriverManager.getConnection(
                  DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
          var statement = connection.createStatement();
          var rows = statement.executeQuery("SELECT count(*) FROM market_data.candle_1m")) {
        rows.next();
        assertEquals(3, rows.getInt(1));
      }
      try (Connection connection =
              DriverManager.getConnection(
                  DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
          var statement = connection.createStatement();
          var rows = statement.executeQuery("SELECT count(*) FROM market_data.dataset_current")) {
        rows.next();
        assertEquals(0, rows.getInt(1));
      }
      assertFalse(Files.exists(root.resolve("dataset_current")));
    }
  }

  private static FluentConfiguration migration() {
    return Flyway.configure()
        .dataSource(DATABASE_SERVICE.getJdbcUrl(), "market_data_migrator", PASSWORD)
        .defaultSchema("market_data")
        .locations("classpath:db/marketdata");
  }

  private static SnapshotAccess datasetAccess() {
    return new SnapshotAccess(
        id -> new AccessScope(Operation.STORE, id.value(), SOURCE, ACCOUNT, DATASET.value(), null),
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

  private static void respondWithSuccess(StubMarketDataServer stub) {
    long firstPage = nanos(START);
    long secondPage = nanos(START.plusSeconds(120));
    stub.responder =
        request ->
            switch (stub.requests.size()) {
              case 1 ->
                  response(
                      """
                      {"status":"OK","results":[{"ticker":"MNQZ6","product_code":"MNQ",
                      "trading_venue":"XCME","trade_tick_size":0.25,"first_trade_date":"2025-09-19",
                      "last_trade_date":"2026-12-18","settlement_date":"2026-12-18","active":true}]}
                      """);
              case 2 ->
                  response(
                      """
                      {"status":"OK","results":[{"product_code":"MNQ","type":"single",
                      "trading_venue":"XCME","trade_currency_code":"USD",
                      "unit_of_measure":"IPNT","unit_of_measure_qty":2.0}]}
                      """);
              case 3 ->
                  response(
                      """
                      {"request_id":"r1","status":"OK","results":[%s,%s],
                       "next_url":"%s%s?cursor=2&apiKey=%s"}
                      """
                          .formatted(
                              bar(firstPage, "20000.00", 10),
                              bar(nanos(START.plusSeconds(60)), "20001.00", 11),
                              stub.origin(),
                              "/futures/v1/aggs/MNQZ6",
                              SECRET));
              default ->
                  response(
                      """
                      {"request_id":"r2","status":"OK","results":[%s]}
                      """
                          .formatted(bar(secondPage, "20002.00", 12)));
            };
  }

  private static StubMarketDataServer.Response response(String body) {
    return new StubMarketDataServer.Response(200, body);
  }

  private static String bar(long windowStart, String close, long volume) {
    return """
    {"ticker":"MNQZ6","window_start":%d,"session_end_date":"2026-11-20",
     "open":"20000.00","high":"20003.00","low":"19999.00","close":"%s",
     "volume":%d,"transactions":null,"dollar_volume":123456789012.12345678}
    """
        .formatted(windowStart, close, volume);
  }

  private static long nanos(Instant instant) {
    return Math.addExact(
        Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano());
  }

  private static String digest(Path file) {
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  /** Deterministic UTC clock; advancing simulates pacing/sleep elapsed time. */
  private static final class VirtualClock extends Clock {
    private final AtomicLong time;
    private final ZoneId zone;

    VirtualClock() {
      this(new AtomicLong(Instant.parse("2026-12-18T21:00:00Z").toEpochMilli()), ZoneOffset.UTC);
    }

    private VirtualClock(AtomicLong time, ZoneId zone) {
      this.time = time;
      this.zone = zone;
    }

    void advance(long millis) {
      time.addAndGet(millis);
    }

    @Override
    public Instant instant() {
      return Instant.ofEpochMilli(time.get());
    }

    @Override
    public ZoneId getZone() {
      return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return new VirtualClock(time, zone);
    }
  }
}
