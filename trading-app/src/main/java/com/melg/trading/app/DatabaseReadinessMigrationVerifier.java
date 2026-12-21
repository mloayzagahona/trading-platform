package com.melg.trading.app;

import static com.melg.trading.app.DatabaseProfileProperties.failure;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.CoreMigrationType;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;

/** Verifies packaged migrations 001 through 007 using sanitized Flyway logging. */
final class DatabaseReadinessMigrationVerifier {
  private DatabaseReadinessMigrationVerifier() {}

  static void verify(DataSource source) {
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
          && hasCompletedMigration(applied, "003")
          && hasCompletedMigration(applied, "004")
          && hasCompletedMigration(applied, "005")
          && hasCompletedMigration(applied, "006")
          && hasCompletedMigration(applied, "007")
          && flyway.validateWithResult().validationSuccessful) {
        return;
      }
    } catch (FlywayException exception) {
      throw failure("DB_SCHEMA", "could not verify packaged migrations 001 through 007");
    }
    throw failure("DB_SCHEMA", "expected completed packaged migrations 001 through 007");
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
}
