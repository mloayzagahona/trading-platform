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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@Tag("db")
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
  void v003ReadyServicePasses() throws Exception {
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
                "SELECT version, success FROM market_data.flyway_schema_history"
                    + " WHERE version IN ('002', '003') ORDER BY version")) {
      assertTrue(rows.next(), "expected recorded migrations 002 and 003");
      assertEquals("002", rows.getString(1));
      assertTrue(rows.getBoolean(2));
      assertTrue(rows.next(), "expected recorded migration 003");
      assertEquals("003", rows.getString(1));
      assertTrue(rows.getBoolean(2));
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
    try (var connection = connectAs(DATABASE_SERVICE.getUsername());
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                """
                SELECT count(*) FROM pg_proc p
                JOIN pg_namespace n ON n.oid = p.pronamespace
                WHERE n.nspname = 'market_data'
                  AND p.proname IN ('m1_state', 'm1_evidence', 'm1_rows', 'm1_begin',
                                    'm1_apply', 'm1_quarantine')
                """)) {
      assertTrue(rows.next());
      assertEquals(6, rows.getInt(1));
    }
  }

  @Test
  void v002OnlyDatabaseIsRejected() throws Exception {
    execute("CREATE DATABASE v002_only TEMPLATE template0");
    try {
      executeInDatabase("v002_only", "CREATE EXTENSION IF NOT EXISTS timescaledb");
      executeInDatabase(
          "v002_only",
          """
          CREATE SCHEMA market_data AUTHORIZATION market_data_migrator;
          GRANT USAGE ON SCHEMA market_data TO market_data_writer, market_data_reader;
          """);
      Flyway.configure()
          .dataSource(jdbcUrlFor("v002_only"), "market_data_migrator", PASSWORD)
          .defaultSchema("market_data")
          .locations("classpath:db/marketdata")
          .target("002")
          .load()
          .migrate();
      assertRejected(start(READER, "v002_only"), "DB_SCHEMA");
    } finally {
      execute("DROP DATABASE IF EXISTS v002_only WITH (FORCE)");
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
  void v005OnlyDatabaseIsRejected() throws Exception {
    execute("CREATE DATABASE v005_only TEMPLATE template0");
    try {
      executeInDatabase("v005_only", "CREATE EXTENSION IF NOT EXISTS timescaledb");
      executeInDatabase(
          "v005_only",
          """
          CREATE SCHEMA market_data AUTHORIZATION market_data_migrator;
          GRANT USAGE ON SCHEMA market_data TO market_data_writer, market_data_reader;
          """);
      Flyway.configure()
          .dataSource(jdbcUrlFor("v005_only"), "market_data_migrator", PASSWORD)
          .defaultSchema("market_data")
          .locations("classpath:db/marketdata")
          .target("005")
          .load()
          .migrate();
      assertRejected(start(READER, "v005_only"), "DB_SCHEMA");
    } finally {
      execute("DROP DATABASE IF EXISTS v005_only WITH (FORCE)");
    }
  }

  @Test
  void v006ContractSecurityAndGrantLeaksFailClosed() throws Exception {
    int originalChecksum = (int) readChecksum("006");
    try {
      execute("UPDATE market_data.flyway_schema_history SET checksum = 0 WHERE version = '006'");
      assertRejected(start(READER, DATABASE), "DB_SCHEMA");
    } finally {
      execute(
          "UPDATE market_data.flyway_schema_history SET checksum = "
              + originalChecksum
              + " WHERE version = '006'");
    }
    execute(
        "ALTER FUNCTION market_data.snapshot_metadata(uuid) RENAME TO snapshot_metadata_backup");
    try {
      assertRejected(start(READER, DATABASE), "DB_SCHEMA");
    } finally {
      execute(
          "ALTER FUNCTION market_data.snapshot_metadata_backup(uuid) RENAME TO snapshot_metadata");
    }
    execute(
        "ALTER TABLE market_data.dataset_current DROP CONSTRAINT dataset_current_profile_nonblank");
    try {
      assertRejected(start(READER, DATABASE), "DB_SCHEMA");
    } finally {
      execute(
          "ALTER TABLE market_data.dataset_current ADD CONSTRAINT dataset_current_profile_nonblank CHECK (btrim(profile_id) <> '')");
    }
    execute(
        "GRANT EXECUTE ON FUNCTION market_data.publish_snapshot(text,uuid,uuid,jsonb) TO PUBLIC");
    try {
      assertRejected(start(READER, DATABASE), "DB_ROLE");
    } finally {
      execute(
          "REVOKE EXECUTE ON FUNCTION market_data.publish_snapshot(text,uuid,uuid,jsonb) FROM PUBLIC");
    }
    execute(
        "REVOKE EXECUTE ON FUNCTION market_data.current_snapshot_id(text) FROM market_data_reader");
    try {
      assertRejected(start(READER, DATABASE), "DB_ROLE");
    } finally {
      execute(
          "GRANT EXECUTE ON FUNCTION market_data.current_snapshot_id(text) TO market_data_reader");
    }
    execute("GRANT SELECT (profile_id) ON market_data.dataset_current TO market_data_reader");
    try {
      assertRejected(start(READER, DATABASE), "DB_ROLE");
    } finally {
      execute("REVOKE SELECT (profile_id) ON market_data.dataset_current FROM market_data_reader");
    }
    execute(
        "ALTER FUNCTION market_data.snapshot_assert_published(uuid) OWNER TO market_data_reader");
    try {
      assertRejected(start(READER, DATABASE), "DB_ROLE");
    } finally {
      execute(
          "ALTER FUNCTION market_data.snapshot_assert_published(uuid) OWNER TO market_data_migrator");
    }
  }

  @Test
  void v007ContractAndGrantLeaksFailClosed() throws Exception {
    int checksum = (int) readChecksum("007");
    String history = "UPDATE market_data.flyway_schema_history SET checksum = ";
    assertTamperRejected(
        history + "0 WHERE version = '007'",
        history + checksum + " WHERE version = '007'",
        "DB_SCHEMA");
    assertTamperRejected(
        "ALTER FUNCTION market_data.revoke_access(uuid,timestamptz) RENAME TO revoke_backup",
        "ALTER FUNCTION market_data.revoke_backup(uuid,timestamptz) RENAME TO revoke_access",
        "DB_SCHEMA");
    assertTamperRejected(
        "ALTER TABLE market_data.access_revocation RENAME TO revocation_backup",
        "ALTER TABLE market_data.revocation_backup RENAME TO access_revocation",
        "DB_SCHEMA");
    for (String column :
        new String[] {"effective_at", "recorded_at", "drain_job", "reader_blocked"}) {
      assertTamperRejected(
          "ALTER TABLE market_data.access_revocation RENAME COLUMN "
              + column
              + " TO "
              + column
              + "_backup",
          "ALTER TABLE market_data.access_revocation RENAME COLUMN "
              + column
              + "_backup TO "
              + column,
          "DB_SCHEMA");
    }
    assertTamperRejected(
        "REVOKE pg_signal_backend FROM market_data_migrator",
        "GRANT pg_signal_backend TO market_data_migrator",
        "DB_ROLE");
    String executeGrant = " EXECUTE ON FUNCTION market_data.revoke_access(uuid,timestamptz)";
    for (String grantee : new String[] {"PUBLIC", READER}) {
      assertTamperRejected(
          "GRANT" + executeGrant + " TO " + grantee,
          "REVOKE" + executeGrant + " FROM " + grantee,
          "DB_ROLE");
    }
    String drainGrant = " EXECUTE ON FUNCTION market_data.drain_revoked_readers(uuid)";
    execute("GRANT" + drainGrant + " TO " + WRITER);
    try {
      assertRejected(start(WRITER, DATABASE), "DB_ROLE");
    } finally {
      execute("REVOKE" + drainGrant + " FROM " + WRITER);
    }
    assertTamperRejected(
        "GRANT SELECT (dataset_id) ON market_data.access_revocation TO market_data_reader",
        "REVOKE SELECT (dataset_id) ON market_data.access_revocation FROM market_data_reader",
        "DB_ROLE");
  }

  private void assertTamperRejected(String tamper, String restore, String category)
      throws Exception {
    execute(tamper);
    try {
      assertRejected(start(READER, DATABASE), category);
    } finally {
      execute(restore);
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
  void operationalRolesCannotDirectlyAccessD4RelationsOrWriterReadInterfaces() throws Exception {
    String[] relations = {
      "calendar_definition",
      "bucket_definition",
      "bucket_membership",
      "candle_aggregate",
      "aggregate_attestation",
      "roll_policy",
      "roll_decision",
      "strict_eligibility",
      "roll_attestation",
      "dataset_snapshot_evidence"
    };
    try (var connection = connectAs(WRITER);
        var statement = connection.createStatement()) {
      for (String relation : relations) {
        String table = "market_data." + relation;
        expectAccessDenied(statement, "SELECT * FROM " + table + " LIMIT 1");
        expectAccessDenied(statement, "DELETE FROM " + table);
        expectAccessDenied(
            statement, "INSERT INTO " + table + " SELECT * FROM " + table + " WHERE false");
      }
      expectAccessDenied(
          statement, "UPDATE market_data.strict_eligibility SET eligible = false WHERE false");
      expectAccessDenied(
          statement,
          "UPDATE market_data.dataset_snapshot_evidence SET profile_id = 'x' WHERE false");
      expectAccessDenied(
          statement,
          "UPDATE market_data.aggregate_attestation SET mapping_digest = 'x' WHERE false");
      expectAccessDenied(
          statement, "UPDATE market_data.roll_attestation SET policy_digest = 'x' WHERE false");
      expectAccessDenied(statement, "SELECT market_data.current_snapshot_id('profile')");
      expectAccessDenied(
          statement,
          "SELECT market_data.snapshot_metadata('11111111-1111-1111-1111-111111111111'::uuid)");
      expectAccessDenied(
          statement,
          "SELECT * FROM market_data.snapshot_bars("
              + "'11111111-1111-1111-1111-111111111111'::uuid, 'ESM1', 'M1', "
              + "'2026-12-18T14:30:00Z'::timestamptz, '2026-12-18T14:31:00Z'::timestamptz)");
      expectAccessDenied(
          statement,
          "SELECT market_data.snapshot_assert_published('11111111-1111-1111-1111-111111111111'::uuid)");
    }
    try (var connection = connectAs(READER);
        var statement = connection.createStatement()) {
      for (String relation : relations) {
        expectAccessDenied(statement, "SELECT * FROM market_data." + relation + " LIMIT 1");
      }
      expectAccessDenied(
          statement,
          "SELECT * FROM market_data.snapshot_assert_published('11111111-1111-1111-1111-111111111111'::uuid)");
      for (String relation :
          new String[] {
            "dataset_metadata",
            "dataset_attestation",
            "dataset_generation",
            "dataset_current",
            "candle_1m"
          }) {
        expectAccessDenied(statement, "SELECT * FROM market_data." + relation + " LIMIT 1");
      }
    }
  }

  @Test
  void writerStagesThroughInterfaceButCannotChangeBaseRelations() throws Exception {
    String datasetId = "11111111-1111-1111-1111-111111111111";
    String metadata =
        """
        {"source_identity":"synthetic-source","schema_version":"0.1",
         "logical_digest":"digest-synthetic","frozen_metadata":{},"coverage":{}}
        """;
    String attestation =
        """
        {"schema_version":"0.1","logical_digest":"digest-synthetic","row_count":1,"coverage":{}}
        """;
    try {
      try (var connection = connectAs(WRITER)) {
        connection.setAutoCommit(false);
        try (var begin = connection.prepareStatement("SELECT market_data.m1_begin(?::uuid)")) {
          begin.setString(1, datasetId);
          begin.execute();
        }
        try (var statement = connection.createStatement()) {
          statement.executeUpdate(
              """
              INSERT INTO pg_temp.m1_ingress (
                contract_id, timeframe, bar_start, bar_end, session_date, root, venue, ticker,
                open, high, low, close, volume, dollar_volume, trade_count,
                source_bar_count, expected_trading_minutes, observed_minutes,
                verified_no_trade_minutes, quality, source
              ) VALUES (
                'MNQ', '1m', '2026-12-18T14:30:00Z', '2026-12-18T14:31:00Z', '2026-12-18',
                'root', 'venue', 'TICKER',
                300.00, 300.25, 299.75, 300.10, 100, NULL, NULL,
                1, 1, 1, 0,
                'COMPLETE', 'synthetic'
              )
              """);
        }
        try (var apply =
            connection.prepareStatement(
                "SELECT market_data.m1_apply(?::uuid, ?::jsonb, ?::jsonb)")) {
          apply.setString(1, datasetId);
          apply.setString(2, metadata);
          apply.setString(3, attestation);
          apply.execute();
        }
        connection.commit();
      } catch (SQLException error) {
        throw new AssertionError("writer should stage through the controlled interface", error);
      }
      try (var connection = connectAs(WRITER);
          var statement = connection.createStatement()) {
        try (var rows =
            statement.executeQuery("SELECT market_data.m1_state('" + datasetId + "'::uuid)")) {
          assertTrue(rows.next());
          assertEquals("STAGED", rows.getString(1));
        }
        expectAccessDenied(
            statement,
            "UPDATE market_data.dataset_generation SET state = 'QUARANTINED' WHERE dataset_id = '"
                + datasetId
                + "'");
        expectAccessDenied(
            statement,
            "INSERT INTO market_data.dataset_current (profile_id, dataset_id) VALUES ('denied', '"
                + datasetId
                + "')");
        expectAccessDenied(
            statement,
            "UPDATE market_data.dataset_current SET profile_id = 'denied' WHERE profile_id = 'x'");
        expectAccessDenied(statement, candleInsert(datasetId));
        expectAccessDenied(statement, metadataInsert(datasetId));
        expectAccessDenied(statement, attestationInsert(datasetId));
        expectAccessDenied(
            statement,
            "UPDATE market_data.dataset_metadata SET logical_digest = 'x' WHERE dataset_id = '"
                + datasetId
                + "'");
        expectAccessDenied(
            statement,
            "UPDATE market_data.dataset_attestation SET row_count = 1 WHERE dataset_id = '"
                + datasetId
                + "'");
        expectAccessDenied(statement, "SELECT * FROM market_data.candle_1m LIMIT 1");
        expectAccessDenied(statement, "SELECT * FROM market_data.dataset_generation LIMIT 1");
      }
      try (var connection = connectAs(READER);
          var statement = connection.createStatement()) {
        for (String relation :
            new String[] {
              "market_data.dataset_generation",
              "market_data.dataset_current",
              "market_data.candle_1m",
              "market_data.dataset_metadata",
              "market_data.dataset_attestation"
            }) {
          expectAccessDenied(statement, "SELECT * FROM " + relation + " LIMIT 1");
        }
        expectAccessDenied(statement, "SELECT market_data.m1_state('" + datasetId + "'::uuid)");
        expectAccessDenied(statement, "SELECT market_data.m1_evidence('" + datasetId + "'::uuid)");
        expectAccessDenied(statement, "SELECT market_data.m1_rows('" + datasetId + "'::uuid)");
        expectAccessDenied(statement, "SELECT market_data.m1_begin('" + datasetId + "'::uuid)");
        expectAccessDenied(
            statement,
            "SELECT market_data.m1_apply('" + datasetId + "'::uuid, '{}'::jsonb, '{}'::jsonb)");
        expectAccessDenied(
            statement, "SELECT market_data.m1_quarantine('" + datasetId + "'::uuid)");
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
        4,
        queryLong(
            """
            SELECT count(*) FROM information_schema.tables
            WHERE table_schema = 'market_data'
              AND table_name IN ('candle_1m', 'candle_aggregate', 'dataset_metadata',
                                 'dataset_attestation')
            """),
        "hypertables and staging relations must exist for the maintenance checks to be meaningful");
    assertEquals(
        0L,
        queryLong(
            """
            SELECT count(*) FROM timescaledb_information.compression_settings
            WHERE hypertable_schema = 'market_data'
              AND hypertable_name IN ('candle_1m', 'candle_aggregate')
            """));
    assertEquals(
        0L,
        queryLong(
            """
            SELECT count(*) FROM timescaledb_information.jobs
            WHERE hypertable_schema = 'market_data'
              AND hypertable_name IN ('candle_1m', 'candle_aggregate')
            """));
    assertEquals(
        0L,
        queryLong(
            """
            SELECT count(*) FROM timescaledb_information.continuous_aggregates
            WHERE hypertable_schema = 'market_data'
              AND hypertable_name IN ('candle_1m', 'candle_aggregate')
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
          REVOKE market_data_reader FROM market_data_migrator; GRANT market_data_migrator TO market_data_reader | REVOKE market_data_migrator FROM market_data_reader; GRANT market_data_reader TO market_data_migrator WITH ADMIN TRUE, INHERIT FALSE, SET FALSE | DB_ROLE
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
