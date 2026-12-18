package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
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
