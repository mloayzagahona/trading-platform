import java.util.Arrays;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.CoreMigrationType;
import org.flywaydb.core.api.MigrationState;

/** Applies the packaged market-data migrations with Flyway from the built application jar. */
public final class FlywayMigrate {
  public static void main(String[] args) {
    if (args.length != 1) {
      fail("expected the market-data migrations directory as the only argument");
    }
    String url = requiredEnv("FLYWAY_URL");
    String user = requiredEnv("FLYWAY_USER");
    String password = requiredEnv("FLYWAY_PASSWORD");
    Flyway flyway =
        Flyway.configure()
            .dataSource(url, user, password)
            .defaultSchema("market_data")
            .createSchemas(false)
            .locations("filesystem:" + args[0])
            .load();
    var result = flyway.migrate();
    if (!flyway.validateWithResult().validationSuccessful) {
      fail("Flyway validation failed after migrate");
    }
    String applied =
        Arrays.stream(flyway.info().applied())
            .filter(
                migration ->
                    migration.getType() == CoreMigrationType.SQL
                        && migration.getState() == MigrationState.SUCCESS
                        && migration.getVersion() != null)
            .map(migration -> migration.getVersion().getVersion())
            .collect(Collectors.joining(","));
    System.out.println(
        "FlywayMigration executed="
            + result.migrationsExecuted
            + " applied="
            + applied
            + " validated=true");
  }

  private static String requiredEnv(String name) {
    String value = System.getenv(name);
    if (value == null || value.isBlank()) {
      fail("missing required environment variable " + name);
    }
    return value;
  }

  private static void fail(String message) {
    System.err.println("FlywayMigration error: " + message);
    System.exit(1);
  }
}
