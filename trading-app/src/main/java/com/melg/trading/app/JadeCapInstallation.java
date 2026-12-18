package com.melg.trading.app;

import com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider;
import com.melg.trading.core.ExchangeCalendar;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.strategies.jadecap.JadeCapProfileConfig;
import com.melg.trading.strategies.jadecap.JadeCapStrategyProvider;
import java.util.List;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Installs the opt-in JadeCap factories with startup-bound settings shared by replay provenance.
 */
final class JadeCapInstallation {
  static final String PREFIX = "trading.strategies.jadecap";
  static final String LOOKBACK_PROPERTY = PREFIX + ".location-lookback";

  static final List<String> KNOWN_KEYS = List.of("location-lookback");

  private JadeCapInstallation() {}

  static boolean enabled(StrategyProperties strategies) {
    return strategies.enabledProfileIds().contains(JadeCapProfileConfig.PROFILE_ID);
  }

  static void install(
      ConfigurableApplicationContext context,
      Binder binder,
      MarketDataProperties marketData,
      BacktestingProperties backtesting) {
    if (marketData == null || backtesting == null) {
      throw MarketDataInputException.forProperty(
          "trading.strategies.enabled-profile-ids", "JadeCap requires market data and backtesting");
    }
    if (!marketData.timeframes().containsAll(List.of("1h", "5m"))) {
      throw MarketDataInputException.forProperty(
          "trading.market-data.timeframes", "JadeCap requires both 1h and 5m aggregation");
    }
    var beans = context.getBeanFactory();
    var instrument = beans.getBean(InstrumentFacts.class);
    var sessions = beans.getBean(TradingSessionCalendar.class);
    var calendar = beans.getBean(ExchangeCalendar.class);
    int lookback =
        binder.bind(LOOKBACK_PROPERTY, Integer.class).orElse(JadeCapProfileConfig.DEFAULT_LOOKBACK);
    JadeCapAnalysisProvider detector;
    try {
      detector = new JadeCapAnalysisProvider(lookback, calendar);
    } catch (IllegalArgumentException e) {
      throw MarketDataInputException.forProperty(LOOKBACK_PROPERTY, e.getMessage());
    }
    var profile =
        new JadeCapProfileConfig(
            instrument.contractId(),
            instrument.tickSize(),
            backtesting.toConfiguration().quantity(),
            lookback);
    beans.registerSingleton("jadeCapProfileConfig", profile);
    beans.registerSingleton("jadeCapDetector", detector);
    beans.registerSingleton(
        "jadeCapProvider",
        new JadeCapStrategyProvider(
            profile,
            sessions,
            calendar,
            JadeCapAnalysisProvider.OUTSIDE,
            JadeCapAnalysisProvider.LOCATION_EQ));
  }
}
