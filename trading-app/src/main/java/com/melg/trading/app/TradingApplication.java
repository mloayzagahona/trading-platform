package com.melg.trading.app;

import com.melg.trading.backtesting.ReplayCoordinator;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.BarSource;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;

@SpringBootConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import(ReplayCoordinator.class)
public class TradingApplication {
  private static final DateTimeFormatter REPLAY_TIMESTAMP =
      DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.of("America/New_York"));

  public static void main(String[] args) {
    application().run(args).close();
  }

  static SpringApplication application() {
    SpringApplication application = new SpringApplication(TradingApplication.class);
    application.setWebApplicationType(WebApplicationType.NONE);
    application.setBannerMode(Banner.Mode.OFF);
    application.setLogStartupInfo(false);
    // Bind before context refresh so invalid settings cannot initialize a market-data source.
    application.addInitializers(context ->
        Binder.get(context.getEnvironment())
            .bindOrCreate(TradingProperties.PREFIX, TradingProperties.class));
    return application;
  }

  @Bean
  ApplicationRunner replay(
      ObjectProvider<BarSource> sources,
      ReplayCoordinator coordinator,
      ApplicationEventPublisher events) {
    return args -> {
      BarSource source = sources.getIfAvailable();
      if (source == null) {
        throw new IllegalStateException("No market-data source configured for BACKTEST");
      }
      coordinator.replay(source, events::publishEvent);
      System.out.println("ReplayCompleted orders=0");
    };
  }

  @EventListener
  void printBarClose(BarClosed event) {
    System.out.printf(
        "BarClosed contract=%s close=%s%n",
        event.bar().contractId(), REPLAY_TIMESTAMP.format(event.closedAt()));
  }
}
