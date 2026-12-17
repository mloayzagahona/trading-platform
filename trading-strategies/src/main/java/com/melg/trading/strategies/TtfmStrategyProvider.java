package com.melg.trading.strategies;

import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.core.strategy.TtfmCapabilities;
import java.util.Objects;

/** Factory for the restricted TTFM_2027_POC_FIXED_H4_M15 strategy profile. */
public final class TtfmStrategyProvider implements StrategyProviderFactory {
  public static final String PROFILE_ID = TtfmProfileConfig.PROFILE_ID;
  private static final StrategyProfileDescriptor DESCRIPTOR =
      new StrategyProfileDescriptor(
          PROFILE_ID,
          TtfmProfileConfig.SPEC_VERSION,
          StrategyApi.CURRENT,
          50,
          java.util.Set.copyOf(TtfmCapabilities.ALL));
  private final TtfmProfileConfig config;
  private final TradingSessionCalendar calendar;

  public TtfmStrategyProvider(TtfmProfileConfig config, TradingSessionCalendar calendar) {
    this.config = Objects.requireNonNull(config, "config");
    this.calendar = Objects.requireNonNull(calendar, "calendar");
  }

  @Override
  public StrategyProfileDescriptor descriptor() {
    return DESCRIPTOR;
  }

  @Override
  public StrategyInstance createInstance() {
    return new TtfmStrategyInstance(config, calendar);
  }
}
