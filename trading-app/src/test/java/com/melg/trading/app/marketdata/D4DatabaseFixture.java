package com.melg.trading.app.marketdata;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** Shared pinned real TimescaleDB fixture for D4 integration tests. */
final class D4DatabaseFixture {
  static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  static final String PASSWORD = "synthetic-database-test";
  static final String MIGRATOR = "market_data_migrator";
  static final String READER = "market_data_reader";
  static final String WRITER = "market_data_writer";
  static final String DATABASE = "market_data";

  private final PostgreSQLContainer container =
      new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
          .withDatabaseName(DATABASE)
          .withPassword(PASSWORD)
          .withCommand("postgres", "-c", "timezone=UTC");

  void start() throws SQLException {
    container.start();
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

  void stop() {
    container.stop();
  }

  FluentConfiguration migration() {
    return Flyway.configure()
        .dataSource(container.getJdbcUrl(), MIGRATOR, PASSWORD)
        .defaultSchema("market_data")
        .locations("classpath:db/marketdata");
  }

  PGSimpleDataSource writerSource() {
    return source(WRITER);
  }

  PGSimpleDataSource readerSource() {
    return source(READER);
  }

  PGSimpleDataSource migratorSource() {
    return source(MIGRATOR);
  }

  PGSimpleDataSource source(String role) {
    var source = new PGSimpleDataSource();
    source.setServerNames(new String[] {"127.0.0.1"});
    source.setPortNumbers(new int[] {container.getMappedPort(5432)});
    source.setDatabaseName(DATABASE);
    source.setUser(role);
    source.setPassword(PASSWORD);
    source.setConnectTimeout(3);
    source.setSocketTimeout(60);
    return source;
  }

  Connection connectAs(String role) throws SQLException {
    return DriverManager.getConnection(container.getJdbcUrl(), role, PASSWORD);
  }

  void execute(String sql) throws SQLException {
    try (var connection =
            DriverManager.getConnection(container.getJdbcUrl(), container.getUsername(), PASSWORD);
        var statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  long queryLong(String sql, String role) throws SQLException {
    try (var connection = connectAs(role);
        var statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      if (!rows.next()) {
        throw new IllegalStateException("expected a row for query");
      }
      return rows.getLong(1);
    }
  }

  long queryLong(String sql) throws SQLException {
    return queryLong(sql, MIGRATOR);
  }

  void deleteGeneration(String datasetId) throws SQLException {
    execute("DELETE FROM market_data.roll_attestation WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.strict_eligibility WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.roll_decision WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.roll_policy WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.candle_aggregate WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.bucket_membership WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.bucket_definition WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.calendar_definition WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.aggregate_attestation WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.candle_1m WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.dataset_metadata WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.dataset_attestation WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.dataset_current WHERE dataset_id = '" + datasetId + "'");
    execute("DELETE FROM market_data.dataset_generation WHERE dataset_id = '" + datasetId + "'");
  }

  void executeWithConnection(String role, String sql) throws SQLException {
    try (Connection connection = connectAs(role);
        Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }
}
