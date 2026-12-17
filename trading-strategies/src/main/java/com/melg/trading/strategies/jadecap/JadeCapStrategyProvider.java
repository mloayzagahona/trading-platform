package com.melg.trading.strategies.jadecap;

import com.melg.trading.core.ExchangeCalendar;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import java.util.Objects;
import java.util.Set;

/** Factory composing fresh JadeCap strategy instances from validated configuration. */
public final class JadeCapStrategyProvider implements StrategyProviderFactory {
  public static final int PRIORITY = 60;
  private final JadeCapProfileConfig config;
  private final JadeCapSchedule schedule;
  private final CapabilityId outside;
  private final CapabilityId location;
  private final StrategyProfileDescriptor descriptor;

  public JadeCapStrategyProvider(
      JadeCapProfileConfig config,
      TradingSessionCalendar sessions,
      ExchangeCalendar calendar,
      CapabilityId outside,
      CapabilityId location) {
    this.config = Objects.requireNonNull(config, "config");
    this.schedule = new JadeCapSchedule(sessions, calendar);
    this.outside = outside;
    this.location = location;
    descriptor =
        new StrategyProfileDescriptor(
            JadeCapProfileConfig.PROFILE_ID,
            "0.1",
            StrategyApi.CURRENT,
            PRIORITY,
            Set.of(outside, location));
  }

  @Override
  public StrategyProfileDescriptor descriptor() {
    return descriptor;
  }

  @Override
  public StrategyInstance createInstance() {
    return new JadeCapStrategy(config, schedule, outside, location);
  }
}
