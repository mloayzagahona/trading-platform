package com.melg.trading.app;

import static com.melg.trading.app.DatabaseProfileProperties.failure;

import com.melg.trading.marketdata.MarketDataInputException;
import javax.sql.DataSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.annotation.Order;

/** Composes the database readiness-only entry point when explicitly selected. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "trading.profile", havingValue = TradingProperties.TIMESCALEDB)
@Import(SnapshotProfileConfiguration.class)
class DatabaseProfileConfiguration {
  static void install(ConfigurableApplicationContext context, Binder binder) {
    boolean replay =
        binder
            .bind(TimescaleReplayProperties.PREFIX, Bindable.mapOf(String.class, Object.class))
            .isBound();
    if (!replay
        && (configured(binder, MarketDataProperties.PREFIX)
            || configured(binder, BacktestingProperties.PREFIX))) {
      throw mixedProfile();
    }
    if (replay && configured(binder, MarketDataProperties.PREFIX)) {
      throw mixedProfile();
    }
    TradingApplication.rejectUnknownKeys(
        binder, DatabaseProfileProperties.PREFIX, DatabaseProfileProperties.KNOWN_KEYS);
    DatabaseProfileProperties properties;
    try {
      properties =
          binder
              .bind(DatabaseProfileProperties.PREFIX, DatabaseProfileProperties.class)
              .orElseThrow(
                  () -> failure("DB_ENDPOINT_NOT_LOCAL", "configure a local database endpoint"));
    } catch (BindException exception) {
      throw failure("DB_UNREACHABLE", "invalid database settings");
    }
    properties.validate();
    context.getBeanFactory().registerSingleton("databaseProfileProperties", properties);
    if (replay) {
      installReplay(context, binder, properties);
    }
  }

  private static void installReplay(
      ConfigurableApplicationContext context, Binder binder, DatabaseProfileProperties database) {
    TradingApplication.rejectUnknownKeys(
        binder, TimescaleReplayProperties.PREFIX, TimescaleReplayProperties.KNOWN_KEYS);
    TimescaleReplayProperties replay;
    try {
      replay =
          binder
              .bind(TimescaleReplayProperties.PREFIX, TimescaleReplayProperties.class)
              .orElseThrow(() ->
                  MarketDataInputException.forProperty(
                      "trading.replay", "replay configuration is incomplete"));
    } catch (RuntimeException exception) {
      Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
      if (cause instanceof MarketDataInputException inputException) {
        throw inputException;
      }
      throw MarketDataInputException.forProperty("trading.replay", "invalid replay settings");
    }
    if (!DatabaseProfileProperties.READER.equals(database.role())) {
      throw MarketDataInputException.forProperty(
          "trading.database.role", "timescaledb replay requires market_data_reader");
    }
    if (!configured(binder, BacktestingProperties.PREFIX)) {
      throw MarketDataInputException.forProperty(
          "trading.replay", "timescaledb replay requires trading.backtesting settings");
    }
    TradingApplication.rejectUnknownKeys(
        binder, StrategyProperties.PREFIX, StrategyProperties.KNOWN_KEYS);
    TimescaleReplayInstall.install(context, binder);
  }

  private static MarketDataInputException mixedProfile() {
    return MarketDataInputException.forProperty(
        "trading.profile", "timescaledb cannot be combined with CSV or backtesting settings");
  }

  private static boolean configured(Binder binder, String prefix) {
    return binder.bind(prefix, String.class).isBound()
        || binder.bind(prefix, Bindable.mapOf(String.class, Object.class)).isBound();
  }

  @Bean
  DataSource databaseDataSource(
      DatabaseProfileProperties properties, DatabaseDataSourceFactory factory) {
    return factory.create(properties);
  }

  @Bean
  DatabaseReadiness databaseReadiness(DataSource source, DatabaseProfileProperties properties) {
    return new DatabaseReadiness(source, properties.role());
  }

  @Bean
  DatabaseDataSourceFactory databaseDataSourceFactory() {
    return DatabaseProfileConfiguration::createDataSource;
  }

  private static DataSource createDataSource(DatabaseProfileProperties properties) {
    // Treat the external value as a literal credential, without property interpolation.
    String password = System.getenv("MARKET_DATA_DB_PASSWORD");
    if (password == null || password.isBlank()) {
      throw failure("DB_ROLE", "supply the selected role's password externally");
    }
    var source = new PGSimpleDataSource();
    String host = "::1".equals(properties.host()) ? "[::1]" : properties.host();
    source.setServerNames(new String[] {host});
    source.setPortNumbers(new int[] {properties.port()});
    source.setDatabaseName(properties.name());
    source.setUser(properties.role());
    source.setPassword(password);
    source.setConnectTimeout(3);
    source.setSocketTimeout(5);
    return source;
  }

  @Bean
  @Order(0)
  ApplicationRunner databaseProfile(DatabaseReadiness readiness) {
    return args -> {
      readiness.verify();
      System.out.println("DatabaseReady profile=timescaledb");
    };
  }
}
