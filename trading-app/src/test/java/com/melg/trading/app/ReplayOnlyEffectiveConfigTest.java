package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.strategy.StrategyApi;
import com.melg.trading.core.strategy.StrategyProfileDescriptor;
import com.melg.trading.strategies.EnabledStrategy;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.TtfmProfileConfig;
import com.melg.trading.strategies.TtfmStrategyProvider;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Replay-only runs must not publish a synthetic restricted-profile identity. */
class ReplayOnlyEffectiveConfigTest {
  private static final String PROFILE = TtfmProfileConfig.PROFILE_ID;
  @TempDir Path results;

  @Test
  void resolveWithoutBacktestConfigurationReturnsEmptyEvenWhenRestrictedProfileEnabled() {
    InstrumentFacts facts =
        new InstrumentFacts(
            "MNQ-SYNTHETIC", "MNQ", "NQ", new BigDecimal("0.25"), new BigDecimal("2.00"), "USD");
    assertTrue(EffectiveConfig.resolve(ttfmPlan(), facts, null).isEmpty());
  }

  @Test
  void replayOnlyRunWithRealFactsEmitsNoEffectiveConfigClaimingSyntheticIdentity()
      throws Exception {
    String[] args = AnalysisReplayFixture.replayArgs(results);
    String[] withTtfm = java.util.Arrays.copyOf(args, args.length + 1);
    withTtfm[args.length] = "--trading.strategies.enabled-profile-ids=" + PROFILE;
    try (var context = TradingApplication.application().run(withTtfm)) {
      assertTrue(context.isActive());
    }
    // The run completed and published its provenance manifest, but must not claim a synthetic
    // instrument identity that only a backtest configuration can resolve.
    assertTrue(Files.isRegularFile(results.resolve("manifest.json")));
    assertFalse(Files.exists(results.resolve(EffectiveConfig.FILE_NAME)));
  }

  private static StrategyPlan ttfmPlan() {
    var descriptor =
        new StrategyProfileDescriptor(
            PROFILE, TtfmProfileConfig.SPEC_VERSION, StrategyApi.CURRENT, 50, Set.of());
    var enabled =
        new EnabledStrategy(
            descriptor,
            new TtfmStrategyProvider(
                TtfmProfileConfig.defaults(PROFILE), P3ReplayHarness.calendar()));
    return new StrategyPlan(List.of(enabled), Map.of(), List.of(), List.of());
  }
}
