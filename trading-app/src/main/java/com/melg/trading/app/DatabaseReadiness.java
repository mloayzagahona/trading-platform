package com.melg.trading.app;

import static com.melg.trading.app.DatabaseProfileProperties.failure;
import static com.melg.trading.app.DatabaseReadinessConstraintChecks.CONTROLLED_FUNCTION_SECURITY_CHECK;
import static com.melg.trading.app.DatabaseReadinessConstraintChecks.NO_D4_MAINTENANCE_CHECK;
import static com.melg.trading.app.DatabaseReadinessConstraintChecks.RELATION_OWNER_CHECK;
import static com.melg.trading.app.DatabaseReadinessConstraintChecks.V006_CONSTRAINT_CHECK;
import static com.melg.trading.app.DatabaseReadinessConstraintChecks.V007_CONSTRAINT_CHECK;
import static com.melg.trading.app.DatabaseReadinessPrivilegeChecks.BASE_RELATION_ACCESS_CHECK;
import static com.melg.trading.app.DatabaseReadinessPrivilegeChecks.HISTORY_ACCESS_CHECK;
import static com.melg.trading.app.DatabaseReadinessPrivilegeChecks.OPERATIONAL_ROLE_CHECK;
import static com.melg.trading.app.DatabaseReadinessPrivilegeChecks.READER_INTERFACE_DENIED_CHECK;
import static com.melg.trading.app.DatabaseReadinessPrivilegeChecks.READER_READ_ACCESS_CHECK;
import static com.melg.trading.app.DatabaseReadinessPrivilegeChecks.REVOCATION_AUTHORITY_CHECK;
import static com.melg.trading.app.DatabaseReadinessPrivilegeChecks.WRITER_INTERFACE_ACCESS_CHECK;
import static com.melg.trading.app.DatabaseReadinessPrivilegeChecks.WRITER_READ_DENIED_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.STAGING_RELATIONS_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.V003_FUNCTIONS_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.V004_FUNCTIONS_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.V004_RELATIONS_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.V005_FUNCTIONS_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.V005_RELATIONS_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.V006_FUNCTIONS_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.V006_RELATIONS_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.V007_SCHEMA_CHECK;
import static com.melg.trading.app.DatabaseReadinessSchemaChecks.VERSION_CHECK;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;

/** Verifies database metadata and effective grants without changing the schema or reading data. */
public final class DatabaseReadiness {
  private final DataSource source;
  private final String role;

  public DatabaseReadiness(DataSource source, String role) {
    this.source = source;
    this.role = role;
  }

  boolean writerRole() {
    return DatabaseProfileProperties.WRITER.equals(role);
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
      DatabaseReadinessMigrationVerifier.verify(source);
      require(
          connection, STAGING_RELATIONS_CHECK, "DB_SCHEMA", "V002 staging relations are missing");
      require(
          connection,
          V003_FUNCTIONS_CHECK,
          "DB_SCHEMA",
          "V003 controlled staging functions are missing");
      require(
          connection, V004_RELATIONS_CHECK, "DB_SCHEMA", "V004 aggregate relations are missing");
      require(
          connection, V004_FUNCTIONS_CHECK, "DB_SCHEMA", "V004 aggregate functions are missing");
      require(connection, V005_RELATIONS_CHECK, "DB_SCHEMA", "V005 roll relations are missing");
      require(connection, V005_FUNCTIONS_CHECK, "DB_SCHEMA", "V005 roll functions are missing");
      require(
          connection, V006_RELATIONS_CHECK, "DB_SCHEMA", "V006 publication relations are missing");
      require(
          connection, V006_FUNCTIONS_CHECK, "DB_SCHEMA", "V006 publication functions are missing");
      require(connection, V007_SCHEMA_CHECK, "DB_SCHEMA", "V007 revocation schema is missing");
      require(connection, V007_CONSTRAINT_CHECK, "DB_SCHEMA", "V007 constraints are missing");
      require(
          connection,
          REVOCATION_AUTHORITY_CHECK,
          "DB_ROLE",
          "revocation authority is not provisioned");
      require(
          connection,
          CONTROLLED_FUNCTION_SECURITY_CHECK,
          "DB_ROLE",
          "controlled database function security does not match");
      require(
          connection, NO_D4_MAINTENANCE_CHECK, "DB_SCHEMA", "automatic maintenance policy present");
      require(connection, V006_CONSTRAINT_CHECK, "DB_SCHEMA", "V006 constraints are missing");
      require(
          connection,
          RELATION_OWNER_CHECK,
          "DB_ROLE",
          "database relation ownership does not match migration authority");
      require(
          connection,
          BASE_RELATION_ACCESS_CHECK,
          "DB_ROLE",
          "unexpected direct base relation permissions");
      require(
          connection,
          writerRole() ? WRITER_INTERFACE_ACCESS_CHECK : READER_INTERFACE_DENIED_CHECK,
          "DB_ROLE",
          "controlled staging grants do not match the selected role");
      if (!DatabaseProfileProperties.WRITER.equals(role)) {
        require(
            connection,
            READER_READ_ACCESS_CHECK,
            "DB_ROLE",
            "published read grants do not match the selected role");
      } else {
        require(
            connection,
            WRITER_READ_DENIED_CHECK,
            "DB_ROLE",
            "writer must not hold published read grants");
      }
    } catch (SQLException exception) {
      throw failure("DB_UNREACHABLE", "could not use the configured local database");
    }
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
}
