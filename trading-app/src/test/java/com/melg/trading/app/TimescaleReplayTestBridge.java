package com.melg.trading.app;

import com.melg.trading.core.marketdata.SnapshotRepository;
import java.nio.file.Path;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.support.GenericApplicationContext;

/** Test-only bridge exposing package-private application composition to peer-package tests. */
public final class TimescaleReplayTestBridge {
  private TimescaleReplayTestBridge() {}

  public static SpringApplication applicationWithDataSource(Supplier<DataSource> source) {
    return applicationWithDataSourceAndRepository(source, null);
  }

  public static SpringApplication applicationWithDataSourceAndRepository(
      Supplier<DataSource> source, Supplier<SnapshotRepository> repository) {
    SpringApplication application = TradingApplication.application();
    application.addInitializers((GenericApplicationContext context) -> {
      context.registerBean(
          "testDatabaseDataSourceFactory",
          DatabaseDataSourceFactory.class,
          () -> (DatabaseDataSourceFactory) properties -> source.get(),
          definition -> definition.setPrimary(true));
      if (repository != null) {
        context.registerBean(
            "testSnapshotRepository",
            SnapshotRepository.class,
            repository,
            definition -> definition.setPrimary(true));
      }
    });
    return application;
  }

  public static String[] p4Args(Path resultsDirectory, String end) {
    return P4FixtureReplayTest.p4Args(resultsDirectory, end);
  }
}
