package com.melg.trading.app;

import com.melg.trading.app.marketdata.SnapshotComposition;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

/** Context fixtures for snapshot profile wiring tests. */
final class SnapshotProfileTestSupport {
  private static final Instant NOW = Instant.parse("2026-12-19T16:00:00Z");

  private SnapshotProfileTestSupport() {}

  static SnapshotComposition composition(DatasetId id) {
    PlannedRange range =
        new PlannedRange(
            Instant.parse("2026-12-19T14:30:00Z"), Instant.parse("2026-12-19T14:32:00Z"));
    return new SnapshotComposition(
        dataset ->
            new AccessScope(Operation.REPLAY, "profile", "source", "account", id.value(), null),
        profile -> new AccessScope(Operation.REPLAY, profile, "source", "account", null, range),
        new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, now) -> Optional.empty()),
        dataset -> null,
        Path.of(""),
        reference -> Optional.empty(),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  static AnnotationConfigApplicationContext context(String role, SnapshotComposition composition) {
    var context = new AnnotationConfigApplicationContext();
    context
        .getEnvironment()
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "test",
                Map.of(
                    "trading.profile",
                    TradingProperties.TIMESCALEDB,
                    "trading.database.role",
                    role)));
    context
        .getBeanFactory()
        .registerSingleton(
            "databaseProfileProperties",
            new DatabaseProfileProperties("127.0.0.1", 5432, "market_data", role));
    context.registerBean(
        "testDatabaseDataSourceFactory",
        DatabaseDataSourceFactory.class,
        () -> (DatabaseDataSourceFactory) properties -> dataSource(),
        definition -> definition.setPrimary(true));
    if (composition != null) {
      context.getBeanFactory().registerSingleton("snapshotComposition", composition);
    }
    context.register(DatabaseProfileConfiguration.class);
    context.refresh();
    return context;
  }

  private static DataSource dataSource() {
    return new PGSimpleDataSource() {
      @Override
      public Connection getConnection() {
        throw new UnsupportedOperationException("test data source must not connect");
      }

      @Override
      public Connection getConnection(String user, String password) {
        throw new UnsupportedOperationException("test data source must not connect");
      }
    };
  }
}
