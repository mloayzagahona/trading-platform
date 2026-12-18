package com.melg.trading.app;

import static com.melg.trading.app.DatabaseProfileProperties.failure;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.CoreMigrationType;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.logging.Log;
import org.flywaydb.core.api.logging.LogCreator;

/** Verifies database metadata and effective grants without changing the schema or reading data. */
final class DatabaseReadiness {
  private static final String VERSION_CHECK =
      """
      SELECT current_setting('server_version_num')::integer / 10000 = 17
             AND EXISTS (SELECT 1 FROM pg_extension
                         WHERE extname = 'timescaledb' AND extversion = '2.23.1')
      """;
  private static final String OPERATIONAL_ROLE_CHECK =
      """
      SELECT current_user = session_user
             AND NOT (rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls)
             AND NOT pg_has_role(current_user, 'market_data_migrator', 'MEMBER')
             AND has_database_privilege(current_database(), 'CONNECT')
             AND NOT has_database_privilege(current_database(), 'CREATE')
             AND has_schema_privilege('market_data', 'USAGE')
             AND NOT has_schema_privilege('market_data', 'CREATE')
             AND NOT pg_has_role(nspowner, 'MEMBER')
             AND NOT EXISTS (SELECT 1 FROM pg_class
                             WHERE relnamespace = pg_namespace.oid
                               AND pg_has_role(relowner, 'MEMBER'))
      FROM pg_roles
      CROSS JOIN pg_namespace
      WHERE rolname = current_user AND nspname = 'market_data'
      """;
  private static final String HISTORY_ACCESS_CHECK =
      """
      SELECT has_table_privilege('market_data.flyway_schema_history', 'SELECT')
             AND NOT has_any_column_privilege('market_data.flyway_schema_history', 'INSERT, UPDATE')
             AND NOT has_table_privilege('market_data.flyway_schema_history', 'DELETE, TRUNCATE, TRIGGER, MAINTAIN')
      """;
  private static final String REGISTRY_ACCESS_CHECK =
      """
      SELECT NOT has_any_column_privilege('market_data.dataset_current', 'INSERT, UPDATE')
             AND NOT has_table_privilege('market_data.dataset_current', 'DELETE, TRUNCATE, TRIGGER, MAINTAIN')
             AND NOT has_table_privilege('market_data.dataset_generation', 'DELETE, TRUNCATE, TRIGGER, MAINTAIN')
      """;
  private static final String WRITER_ACCESS_CHECK =
      """
      SELECT has_table_privilege('market_data.dataset_generation', 'INSERT')
             AND has_table_privilege('market_data.dataset_generation', 'UPDATE')
      """;
  private static final String READER_ACCESS_CHECK =
      """
      SELECT NOT has_any_column_privilege('market_data.dataset_generation', 'INSERT, UPDATE')
      """;

  private final DataSource source;
  private final String role;

  DatabaseReadiness(DataSource source, String role) {
    this.source = source;
    this.role = role;
  }

  void verify() {
    try (var connection = source.getConnection()) {
      require(
          connection,
          VERSION_CHECK,
          "DB_INCOMPATIBLE",
          "expected PostgreSQL 17 and TimescaleDB 2.23.1");
      require(
          connection,
          "SELECT current_setting('TimeZone') = 'UTC'",
          "DB_TIMEZONE",
          "expected a UTC database session");
      require(
          connection,
          "SELECT to_regnamespace('market_data') IS NOT NULL",
          "DB_SCHEMA",
          "market_data schema is missing");
      require(connection, OPERATIONAL_ROLE_CHECK, "DB_ROLE", "invalid effective operational role");
      require(
          connection,
          "SELECT to_regclass('market_data.flyway_schema_history') IS NOT NULL",
          "DB_SCHEMA",
          "market_data migration history is missing");
      require(
          connection,
          HISTORY_ACCESS_CHECK,
          "DB_ROLE",
          "expected read-only migration history access");
      verifyMigration();
      require(connection, REGISTRY_ACCESS_CHECK, "DB_ROLE", "unexpected registry permissions");
      require(
          connection,
          DatabaseProfileProperties.WRITER.equals(role) ? WRITER_ACCESS_CHECK : READER_ACCESS_CHECK,
          "DB_ROLE",
          "generation metadata grants do not match the selected role");
    } catch (SQLException exception) {
      throw failure("DB_UNREACHABLE", "could not use the configured local database");
    }
  }

  private void verifyMigration() {
    try {
      var flyway =
          Flyway.configure()
              .dataSource(source)
              .defaultSchema("market_data")
              .locations("classpath:db/marketdata")
              .createSchemas(false)
              .loggers(SanitizedReadinessLog.class.getName())
              .load();
      var current = flyway.info().current();
      if (current != null
          && MigrationVersion.fromVersion("001").equals(current.getVersion())
          && current.getType() == CoreMigrationType.SQL
          && current.getState() == MigrationState.SUCCESS
          && current.getChecksum() != null
          && flyway.validateWithResult().validationSuccessful) {
        return;
      }
    } catch (FlywayException exception) {
      throw failure("DB_SCHEMA", "could not verify packaged migration 001");
    }
    throw failure("DB_SCHEMA", "expected completed packaged migration 001");
  }

  private static void require(Connection connection, String query, String category, String reason) {
    try (var statement = connection.createStatement();
        var rows = statement.executeQuery(query)) {
      if (rows.next() && rows.getBoolean(1)) {
        return;
      }
    } catch (SQLException exception) {
      throw failure(category, reason);
    }
    throw failure(category, reason);
  }

  /** Flyway loads its logging adapter by class name; the caller emits sanitized diagnostics. */
  public static final class SanitizedReadinessLog implements LogCreator, Log {
    @Override
    public Log createLogger(Class<?> owner) {
      return this;
    }

    @Override
    public void debug(String message) {}

    @Override
    public void info(String message) {}

    @Override
    public void warn(String message) {}

    @Override
    public void error(String message) {}

    @Override
    public void error(String message, Exception exception) {}

    @Override
    public void notice(String message) {}
  }
}
