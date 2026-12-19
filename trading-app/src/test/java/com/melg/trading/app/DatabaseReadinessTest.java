package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

class DatabaseReadinessTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String READER = "market_data_reader";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final PostgreSQLContainer DATABASE_SERVICE =
      new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
          .withDatabaseName(DATABASE)
          .withPassword(PASSWORD)
          .withCommand("postgres", "-c", "timezone=UTC");

  @TempDir Path logs;

  @BeforeAll
  static void provision() throws SQLException {
    DATABASE_SERVICE.start();
    execute(
        """
        CREATE EXTENSION IF NOT EXISTS timescaledb;
        CREATE ROLE market_data_migrator LOGIN PASSWORD 'synthetic-database-test';
        CREATE ROLE market_data_writer LOGIN PASSWORD 'synthetic-database-test';
        CREATE ROLE market_data_reader LOGIN PASSWORD 'synthetic-database-test';
        CREATE SCHEMA market_data AUTHORIZATION market_data_migrator;
        GRANT USAGE ON SCHEMA market_data TO market_data_writer, market_data_reader;
        """);
    migration().load().migrate();
  }

  private static FluentConfiguration migration() {
    return Flyway.configure()
        .dataSource(DATABASE_SERVICE.getJdbcUrl(), "market_data_migrator", PASSWORD)
        .defaultSchema("market_data")
        .locations("classpath:db/marketdata");
  }

  @AfterAll
  static void stop() {
    DATABASE_SERVICE.stop();
  }

  @Test
  void v002ReadyServicePasses() throws Exception {
    for (String role : new String[] {READER, WRITER}) {
      CliProcess cli = start(role, DATABASE);
      assertEquals(0, cli.exitCode(), cli.output());
      assertTrue(cli.output().contains("DatabaseReady profile=timescaledb"), cli.output());
      assertFalse(cli.output().contains("ReplayCompleted"), cli.output());
      assertFalse(cli.output().contains("Snapshot watermark"), cli.output());
    }
    try (var connection = connectAs(DATABASE_SERVICE.getUsername());
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT success FROM market_data.flyway_schema_history WHERE version = '002'")) {
      assertTrue(rows.next(), "expected a recorded migration 002");
      assertTrue(rows.getBoolean(1), "expected migration 002 to be successful");
    }
    try (var connection = connectAs(DATABASE_SERVICE.getUsername());
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                """
                SELECT count(*) FROM information_schema.tables
                WHERE table_schema = 'market_data'
                  AND table_name IN ('candle_1m', 'dataset_metadata', 'dataset_attestation')
                """)) {
      assertTrue(rows.next());
      assertEquals(3, rows.getInt(1));
    }
  }

  @Test
  void v001OnlyDatabaseIsRejected() throws Exception {
    execute("CREATE DATABASE v001_only TEMPLATE template0");
    try {
      executeInDatabase("v001_only", "CREATE EXTENSION IF NOT EXISTS timescaledb");
      executeInDatabase(
          "v001_only",
          """
          CREATE SCHEMA market_data AUTHORIZATION market_data_migrator;
          GRANT USAGE ON SCHEMA market_data TO market_data_writer, market_data_reader;
          """);
      Flyway.configure()
          .dataSource(jdbcUrlFor("v001_only"), "market_data_migrator", PASSWORD)
          .defaultSchema("market_data")
          .locations("classpath:db/marketdata")
          .target("001")
          .load()
          .migrate();
      assertRejected(start(READER, "v001_only"), "DB_SCHEMA");
    } finally {
      execute("DROP DATABASE IF EXISTS v001_only WITH (FORCE)");
    }
  }

  @Test
  void phantomOrFailedV002IsRejected() throws Exception {
    int originalChecksum = (int) readChecksum("002");
    try {
      execute("UPDATE market_data.flyway_schema_history SET checksum = 0 WHERE version = '002'");
      assertRejected(start(READER, DATABASE), "DB_SCHEMA");
    } finally {
      execute(
          "UPDATE market_data.flyway_schema_history SET checksum = "
              + originalChecksum
              + " WHERE version = '002'");
    }
    try {
      execute("ALTER TABLE market_data.dataset_metadata RENAME TO dataset_metadata_backup");
      assertRejected(start(READER, DATABASE), "DB_SCHEMA");
    } finally {
      execute("ALTER TABLE market_data.dataset_metadata_backup RENAME TO dataset_metadata");
    }
  }

  @Test
  void readerCannotReadStagingRelations() throws Exception {
    try (var connection = connectAs(READER);
        var statement = connection.createStatement()) {
      for (String relation :
          new String[] {
            "market_data.candle_1m",
            "market_data.dataset_metadata",
            "market_data.dataset_attestation"
          }) {
        expectAccessDenied(statement, "SELECT * FROM " + relation + " LIMIT 1");
      }
    }
  }

  @Test
  void writerMayWriteStagingButNotDatasetCurrent() throws Exception {
    String datasetId = "11111111-1111-1111-1111-111111111111";
    try (var connection = connectAs(WRITER);
        var statement = connection.createStatement()) {
      statement.execute(
          "INSERT INTO market_data.dataset_generation (dataset_id, state) VALUES ('"
              + datasetId
              + "', 'STAGED')");
      statement.execute(metadataInsert(datasetId));
      statement.execute(attestationInsert(datasetId));
      statement.execute(candleInsert(datasetId));
      statement.execute(
          "UPDATE market_data.dataset_metadata SET logical_digest = 'digest-recaptured' WHERE dataset_id = '"
              + datasetId
              + "'");
      statement.execute(
          "UPDATE market_data.dataset_attestation SET row_count = 1 WHERE dataset_id = '"
              + datasetId
              + "'");
      statement.execute(
          "UPDATE market_data.candle_1m SET source = 'synthetic-recaptured' WHERE dataset_id = '"
              + datasetId
              + "'");
      expectAccessDenied(
          statement,
          "INSERT INTO market_data.dataset_current (profile_id, dataset_id) VALUES ('writer_denied', '"
              + datasetId
              + "')");
      try (var readerConnection = connectAs(READER);
          var readerStatement = readerConnection.createStatement()) {
        expectAccessDenied(readerStatement, metadataInsert(datasetId));
        expectAccessDenied(
            readerStatement,
            "UPDATE market_data.dataset_metadata SET logical_digest = 'x' WHERE dataset_id = '"
                + datasetId
                + "'");
        expectAccessDenied(
            readerStatement,
            "UPDATE market_data.candle_1m SET source = 'x' WHERE dataset_id = '" + datasetId + "'");
        expectAccessDenied(readerStatement, candleInsert(datasetId));
        expectAccessDenied(readerStatement, attestationInsert(datasetId));
        expectAccessDenied(
            readerStatement,
            "UPDATE market_data.dataset_attestation SET row_count = 1 WHERE dataset_id = '"
                + datasetId
                + "'");
      }
    } finally {
      execute("DELETE FROM market_data.candle_1m WHERE dataset_id = '" + datasetId + "'");
      execute("DELETE FROM market_data.dataset_metadata WHERE dataset_id = '" + datasetId + "'");
      execute("DELETE FROM market_data.dataset_attestation WHERE dataset_id = '" + datasetId + "'");
      execute("DELETE FROM market_data.dataset_generation WHERE dataset_id = '" + datasetId + "'");
    }
  }

  @Test
  void noAutomaticMaintenanceIsCreated() throws Exception {
    assertEquals(
        3,
        queryLong(
            """
            SELECT count(*) FROM information_schema.tables
            WHERE table_schema = 'market_data'
              AND table_name IN ('candle_1m', 'dataset_metadata', 'dataset_attestation')
            """),
        "staging relations must exist for the maintenance checks to be meaningful");
    assertEquals(
        0L,
        queryLong(
            """
            SELECT count(*) FROM timescaledb_information.compression_settings
            WHERE hypertable_schema = 'market_data' AND hypertable_name = 'candle_1m'
            """));
    assertEquals(
        0L,
        queryLong(
            """
            SELECT count(*) FROM timescaledb_information.jobs
            WHERE hypertable_schema = 'market_data' AND hypertable_name = 'candle_1m'
            """));
    assertEquals(
        0L,
        queryLong(
            """
            SELECT count(*) FROM timescaledb_information.continuous_aggregates
            WHERE hypertable_schema = 'market_data' AND hypertable_name = 'candle_1m'
            """));
  }

  @Test
  void compatibleMigratedDbIsReady() throws Exception {
    for (String role : new String[] {READER, WRITER}) {
      CliProcess cli = start(role, DATABASE);
      assertEquals(0, cli.exitCode(), cli.output());
      assertTrue(cli.output().contains("DatabaseReady profile=timescaledb"), cli.output());
      assertFalse(cli.output().contains("ReplayCompleted"), cli.output());
      assertFalse(cli.output().contains("Snapshot watermark"), cli.output());
    }
    try (var connection =
            DriverManager.getConnection(
                DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
        var statement = connection.createStatement();
        var rows = statement.executeQuery("SELECT count(*) FROM market_data.dataset_generation")) {
      assertTrue(rows.next());
      assertEquals(0, rows.getInt(1));
    }
  }

  @Test
  void incompatibleOrUnreachableDbBlocksIngestion() throws Exception {
    execute("CREATE DATABASE no_timescale TEMPLATE template0");
    assertRejected(start(READER, "no_timescale"), "DB_INCOMPATIBLE");
    execute("ALTER DATABASE market_data SET timescaledb.disable_load = on");
    try {
      execute("UPDATE pg_extension SET extversion = '0.0.0' WHERE extname = 'timescaledb'");
      assertRejected(start(READER, DATABASE), "DB_INCOMPATIBLE");
    } finally {
      execute("UPDATE pg_extension SET extversion = '2.23.1' WHERE extname = 'timescaledb'");
      execute("ALTER DATABASE market_data RESET timescaledb.disable_load");
    }
    assertRejected(start(READER, "missing_database"), "DB_UNREACHABLE");
  }

  @Test
  void unsupportedServerMajorFailsReadiness() throws Exception {
    DockerImageName incompatibleImage =
        DockerImageName.parse(
                "docker.io/library/postgres:16-alpine@sha256:e7642ac3e515e24afb33f63eb6a21f3326e4c0ae6110129f5ef206ee48502c93")
            .asCompatibleSubstituteFor("postgres");
    try (var incompatibleServer =
        new PostgreSQLContainer(incompatibleImage)
            .withDatabaseName(DATABASE)
            .withUsername(READER)
            .withPassword(PASSWORD)) {
      incompatibleServer.start();
      assertRejected(
          start(READER, DATABASE, incompatibleServer.getMappedPort(5432)), "DB_INCOMPATIBLE");
    }
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          UPDATE market_data.flyway_schema_history SET success = false | UPDATE market_data.flyway_schema_history SET success = true | DB_SCHEMA
          ALTER TABLE market_data.flyway_schema_history RENAME TO unapplied_history | ALTER TABLE market_data.unapplied_history RENAME TO flyway_schema_history | DB_SCHEMA
          REVOKE USAGE ON SCHEMA market_data FROM market_data_reader | GRANT USAGE ON SCHEMA market_data TO market_data_reader | DB_ROLE
          GRANT market_data_migrator TO market_data_reader | REVOKE market_data_migrator FROM market_data_reader | DB_ROLE
          """)
  void failedOrUnappliedMigrationAndBadGrantsFail(String arrange, String cleanup, String category)
      throws Exception {
    execute(arrange);
    try {
      assertRejected(start(READER, DATABASE), category);
    } finally {
      execute(cleanup);
    }
  }

  @Test
  void nonUtcEffectiveSessionFails() throws Exception {
    assertRejected(
        start(READER, DATABASE, DATABASE_SERVICE.getMappedPort(5432), "America/New_York"),
        "DB_TIMEZONE");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void protectedRelationOwnershipFailsEvenWithOrdinaryGrantsRevoked(boolean inherited)
      throws Exception {
    String owner = inherited ? "protected_relation_owner" : READER;
    if (inherited) {
      execute(
          "CREATE ROLE protected_relation_owner NOLOGIN; GRANT protected_relation_owner TO market_data_reader");
    }
    execute("ALTER TABLE market_data.dataset_current OWNER TO " + owner);
    execute("REVOKE ALL ON market_data.dataset_current FROM " + owner);
    try {
      assertRejected(start(READER, DATABASE), "DB_ROLE");
    } finally {
      execute("ALTER TABLE market_data.dataset_current OWNER TO market_data_migrator");
      execute("GRANT ALL ON market_data.dataset_current TO market_data_migrator");
      if (inherited) {
        execute(
            "REVOKE protected_relation_owner FROM market_data_reader; DROP ROLE protected_relation_owner");
      }
    }
  }

  @Test
  void baselineMarkerCannotSubstituteForExecutedSqlMigration() throws Exception {
    execute(
        """
        CREATE SCHEMA test_history_backup;
        ALTER TABLE market_data.flyway_schema_history SET SCHEMA test_history_backup;
        """);
    try {
      var migrated = migration().baselineVersion("001").load();
      migrated.baseline();
      execute("GRANT SELECT ON market_data.flyway_schema_history TO market_data_reader");
      assertRejected(start(READER, DATABASE), "DB_SCHEMA");
    } finally {
      execute(
          """
          DROP TABLE IF EXISTS market_data.flyway_schema_history;
          ALTER TABLE test_history_backup.flyway_schema_history SET SCHEMA market_data;
          DROP SCHEMA test_history_backup;
          """);
    }
  }

  private static Connection connectAs(String role) throws SQLException {
    return DriverManager.getConnection(DATABASE_SERVICE.getJdbcUrl(), role, PASSWORD);
  }

  private static Connection connectTo(String database, String role) throws SQLException {
    return DriverManager.getConnection(jdbcUrlFor(database), role, PASSWORD);
  }

  private static String jdbcUrlFor(String database) {
    var url = DATABASE_SERVICE.getJdbcUrl();
    return url.substring(0, url.lastIndexOf('/')) + "/" + database;
  }

  private static void executeInDatabase(String database, String sql) throws SQLException {
    try (var connection = connectTo(database, DATABASE_SERVICE.getUsername());
        var statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  private static long queryLong(String sql) throws SQLException {
    try (var connection = connectAs(DATABASE_SERVICE.getUsername());
        var statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      if (!rows.next()) {
        throw new IllegalStateException("expected a row for: " + sql);
      }
      return rows.getLong(1);
    }
  }

  private static long readChecksum(String version) throws SQLException {
    return queryLong(
        "SELECT checksum FROM market_data.flyway_schema_history WHERE version = '" + version + "'");
  }

  private static String metadataInsert(String datasetId) {
    return """
    INSERT INTO market_data.dataset_metadata (
      dataset_id, source_identity, schema_version, logical_digest, frozen_metadata, coverage
    ) VALUES (
      '%s', 'synthetic-source', '0.1', 'digest-synthetic', '{}'::jsonb, '{}'::jsonb
    )
    """
        .formatted(datasetId);
  }

  private static String attestationInsert(String datasetId) {
    return """
    INSERT INTO market_data.dataset_attestation (
      dataset_id, schema_version, logical_digest, row_count, coverage
    ) VALUES (
      '%s', '0.1', 'digest-synthetic', 1, '{}'::jsonb
    )
    """
        .formatted(datasetId);
  }

  private static String candleInsert(String datasetId) {
    return """
    INSERT INTO market_data.candle_1m (
      dataset_id, contract_id, timeframe, bar_start, bar_end, session_date, root, venue, ticker,
      open, high, low, close, volume, dollar_volume, trade_count,
      source_bar_count, expected_trading_minutes, observed_minutes, verified_no_trade_minutes,
      quality, source
    ) VALUES (
      '%s', 'MNQ', '1m', '2026-12-18T14:30:00Z', '2026-12-18T14:31:00Z', '2026-12-18',
      'root', 'venue', 'TICKER',
      300.00, 300.25, 299.75, 300.10, 100, NULL, NULL,
      1, 1, 1, 0,
      'COMPLETE', 'synthetic'
    )
    """
        .formatted(datasetId);
  }

  private static void expectAccessDenied(Statement statement, String sql) throws SQLException {
    try {
      statement.execute(sql);
      fail("expected insufficient privilege for: " + sql);
    } catch (SQLException error) {
      assertEquals(
          "42501",
          error.getSQLState(),
          () -> "unexpected error for: " + sql + " -> " + error.getMessage());
    }
  }

  private CliProcess start(String role, String database) throws Exception {
    return start(role, database, DATABASE_SERVICE.getMappedPort(5432));
  }

  private CliProcess start(String role, String database, int port) throws Exception {
    return start(role, database, port, "UTC");
  }

  private CliProcess start(String role, String database, int port, String timezone)
      throws Exception {
    return CliProcess.runWithTimezone(
        logs,
        Map.of("MARKET_DATA_DB_PASSWORD", PASSWORD),
        timezone,
        "--trading.profile=timescaledb",
        "--trading.database.host=127.0.0.1",
        "--trading.database.port=" + port,
        "--trading.database.name=" + database,
        "--trading.database.role=" + role);
  }

  private static void assertRejected(CliProcess cli, String category) {
    assertNotEquals(0, cli.exitCode(), cli.output());
    assertTrue(cli.output().contains(category), cli.output());
    assertFalse(cli.output().contains("DatabaseReady"), cli.output());
    assertFalse(cli.output().contains("ReplayCompleted"), cli.output());
    assertFalse(cli.output().contains(PASSWORD), cli.output());
    assertFalse(cli.output().contains("jdbc:postgresql:"), cli.output());
  }

  private static void execute(String sql) throws SQLException {
    try (var connection =
            DriverManager.getConnection(
                DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
        var statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }
}
