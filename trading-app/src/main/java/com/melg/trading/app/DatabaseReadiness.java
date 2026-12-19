package com.melg.trading.app;

import static com.melg.trading.app.DatabaseProfileProperties.failure;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.CoreMigrationType;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.logging.Log;
import org.flywaydb.core.api.logging.LogCreator;

/** Verifies database metadata and effective grants without changing the schema or reading data. */
public final class DatabaseReadiness {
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
  private static final String STAGING_RELATIONS_CHECK =
      """
      SELECT to_regclass('market_data.candle_1m') IS NOT NULL
             AND to_regclass('market_data.dataset_metadata') IS NOT NULL
             AND to_regclass('market_data.dataset_attestation') IS NOT NULL
      """;
  private static final String READER_STAGING_ACCESS_CHECK =
      """
      SELECT NOT has_table_privilege('market_data.candle_1m', 'SELECT')
             AND NOT has_table_privilege('market_data.dataset_metadata', 'SELECT')
             AND NOT has_table_privilege('market_data.dataset_attestation', 'SELECT')
             AND NOT has_table_privilege('market_data.candle_1m', 'INSERT')
             AND NOT has_table_privilege('market_data.dataset_metadata', 'INSERT')
             AND NOT has_table_privilege('market_data.dataset_attestation', 'INSERT')
             AND NOT has_table_privilege('market_data.candle_1m', 'UPDATE')
             AND NOT has_table_privilege('market_data.dataset_metadata', 'UPDATE')
             AND NOT has_table_privilege('market_data.dataset_attestation', 'UPDATE')
             AND NOT has_table_privilege('market_data.candle_1m', 'DELETE, TRUNCATE, TRIGGER, MAINTAIN')
             AND NOT has_table_privilege('market_data.dataset_metadata', 'DELETE, TRUNCATE, TRIGGER, MAINTAIN')
             AND NOT has_table_privilege('market_data.dataset_attestation', 'DELETE, TRUNCATE, TRIGGER, MAINTAIN')
             AND NOT has_any_column_privilege('market_data.candle_1m', 'INSERT, UPDATE')
             AND NOT has_any_column_privilege('market_data.dataset_metadata', 'INSERT, UPDATE')
             AND NOT has_any_column_privilege('market_data.dataset_attestation', 'INSERT, UPDATE')
      """;
  private static final String WRITER_STAGING_ACCESS_CHECK =
      """
      SELECT has_table_privilege('market_data.candle_1m', 'SELECT')
             AND has_table_privilege('market_data.candle_1m', 'INSERT')
             AND has_table_privilege('market_data.candle_1m', 'UPDATE')
             AND has_table_privilege('market_data.dataset_metadata', 'SELECT')
             AND has_table_privilege('market_data.dataset_metadata', 'INSERT')
             AND has_table_privilege('market_data.dataset_metadata', 'UPDATE')
             AND has_table_privilege('market_data.dataset_attestation', 'SELECT')
             AND has_table_privilege('market_data.dataset_attestation', 'INSERT')
             AND has_table_privilege('market_data.dataset_attestation', 'UPDATE')
      """;

  private final DataSource source;
  private final String role;

  public DatabaseReadiness(DataSource source, String role) {
    this.source = source;
    this.role = role;
  }

  public void verify() {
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
      require(
          connection, STAGING_RELATIONS_CHECK, "DB_SCHEMA", "V002 staging relations are missing");
      require(connection, REGISTRY_ACCESS_CHECK, "DB_ROLE", "unexpected registry permissions");
      require(
          connection,
          DatabaseProfileProperties.WRITER.equals(role) ? WRITER_ACCESS_CHECK : READER_ACCESS_CHECK,
          "DB_ROLE",
          "generation metadata grants do not match the selected role");
      require(
          connection,
          DatabaseProfileProperties.WRITER.equals(role)
              ? WRITER_STAGING_ACCESS_CHECK
              : READER_STAGING_ACCESS_CHECK,
          "DB_ROLE",
          "V002 staging grants do not match the selected role");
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
      var applied = flyway.info().applied();
      if (hasCompletedMigration(applied, "001")
          && hasCompletedMigration(applied, "002")
          && flyway.validateWithResult().validationSuccessful) {
        return;
      }
    } catch (FlywayException exception) {
      throw failure("DB_SCHEMA", "could not verify packaged migrations 001 and 002");
    }
    throw failure("DB_SCHEMA", "expected completed packaged migrations 001 and 002");
  }

  private static boolean hasCompletedMigration(MigrationInfo[] applied, String expectedVersion) {
    for (var migration : applied) {
      if (MigrationVersion.fromVersion(expectedVersion).equals(migration.getVersion())
          && migration.getType() == CoreMigrationType.SQL
          && migration.getState() == MigrationState.SUCCESS
          && migration.getChecksum() != null) {
        return true;
      }
    }
    return false;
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
