package com.melg.trading.app;

import com.melg.trading.analysis.ttfm.TtfmDetectorProvider;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.strategy.StrategyProviderFactory;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.strategies.TtfmProfileConfig;
import com.melg.trading.strategies.TtfmStrategyProvider;
import java.util.ArrayList;
import java.util.List;

/** Supplies installed TTFM providers when enabled without overriding test/registered providers. */
final class InstalledProviders {
  private InstalledProviders() {}

  static List<AnalysisProviderFactory> analysisProviders(
      List<AnalysisProviderFactory> registered,
      TradingSessionCalendar calendar,
      List<String> enabledProfileIds) {
    if (calendar == null || !enabledProfileIds.contains(TtfmProfileConfig.PROFILE_ID)) {
      return List.copyOf(registered);
    }
    boolean present =
        registered.stream()
            .anyMatch(provider ->
                provider.descriptor().providerId().equals(TtfmDetectorProvider.PROVIDER_ID));
    if (present) {
      return List.copyOf(registered);
    }
    var effective = new ArrayList<>(registered);
    effective.add(new TtfmDetectorProvider(calendar));
    return List.copyOf(effective);
  }

  static List<StrategyProviderFactory> strategyFactories(
      List<StrategyProviderFactory> registered,
      TradingSessionCalendar calendar,
      List<String> enabledProfileIds) {
    return strategyFactories(registered, calendar, enabledProfileIds, null, null);
  }

  static List<StrategyProviderFactory> strategyFactories(
      List<StrategyProviderFactory> registered,
      TradingSessionCalendar calendar,
      List<String> enabledProfileIds,
      InstrumentFacts instrumentFacts,
      BacktestConfiguration backtestConfiguration) {
    if (calendar == null || !enabledProfileIds.contains(TtfmProfileConfig.PROFILE_ID)) {
      return List.copyOf(registered);
    }
    boolean present =
        registered.stream()
            .anyMatch(
                provider -> provider.descriptor().profileId().equals(TtfmProfileConfig.PROFILE_ID));
    if (present) {
      return List.copyOf(registered);
    }
    var effective = new ArrayList<>(registered);
    effective.add(
        new TtfmStrategyProvider(
            ttfmProfileConfig(instrumentFacts, backtestConfiguration), calendar));
    return List.copyOf(effective);
  }

  static TtfmProfileConfig ttfmProfileConfig(
      InstrumentFacts instrumentFacts, BacktestConfiguration backtestConfiguration) {
    return instrumentFacts != null && backtestConfiguration != null
        ? TtfmProfileConfig.forInstrument(
            TtfmProfileConfig.PROFILE_ID,
            instrumentFacts.contractId(),
            instrumentFacts.tickSize(),
            backtestConfiguration.quantity())
        : TtfmProfileConfig.defaults(TtfmProfileConfig.PROFILE_ID);
  }
}
