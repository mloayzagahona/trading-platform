package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.jadecap.JadeCapAnalysisProvider;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.StrategyPlanValidator;
import com.melg.trading.strategies.jadecap.JadeCapProfileConfig;
import com.melg.trading.strategies.jadecap.JadeCapStrategyProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.NestedExceptionUtils;

class P5BindingTest {
  private static final String JADECAP = JadeCapProfileConfig.PROFILE_ID;
  @TempDir Path temporary;

  @Test
  void requiresExactlyOneProducerAndImposesNoBindingWhenDisabled() throws Exception {
    var fixture = P5ReplayFixture.write(temporary, 10, false, Map.of());
    try (var context =
        TradingApplication.application()
            .run(
                fixture.arguments(
                    temporary,
                    JADECAP,
                    0,
                    "--" + JadeCapInstallation.LOOKBACK_PROPERTY + "=120"))) {
      var strategy = context.getBean(JadeCapStrategyProvider.class);
      var analysis = context.getBean(JadeCapAnalysisProvider.class);
      assertEquals(120, context.getBean(JadeCapProfileConfig.class).lookback());
      assertEquals(
          Map.of(
              "jadecap.outside-bar.v1",
              "jadecap-detectors",
              "jadecap.location-eq.v1",
              "jadecap-detectors"),
          context.getBean(StrategyPlan.class).capabilityBindings());
      var validator = new StrategyPlanValidator();
      assertTrue(
          validator
              .validate(List.of(strategy), List.of(), List.of())
              .capabilityBindings()
              .isEmpty());
      var missing =
          assertThrows(
              IllegalArgumentException.class,
              () -> validator.validate(List.of(strategy), List.of(JADECAP), List.of()));
      assertTrue(missing.getMessage().contains(JadeCapAnalysisProvider.LOCATION_EQ.value()));
      assertEquals(
          context.getBean(StrategyPlan.class).capabilityBindings(),
          validator
              .validate(List.of(strategy), List.of(JADECAP), List.of(analysis.descriptor()))
              .capabilityBindings());
    }
  }

  @Test
  void ambiguousBindingOrInvalidSettingsFailBeforeReplayOpens() throws Exception {
    var fixture = P5ReplayFixture.write(temporary, 10, false, Map.of());
    var args = fixture.arguments(temporary, JADECAP, 0);
    Files.writeString(fixture.csv(), "purposely invalid CSV");
    var ambiguous = TradingApplication.application();
    ambiguous.addInitializers(context ->
        context.getBeanFactory().registerSingleton("duplicateJadeCapCapability", duplicate()));
    var failure = assertThrows(RuntimeException.class, () -> ambiguous.run(args));
    assertTrue(
        NestedExceptionUtils.getMostSpecificCause(failure)
            .getMessage()
            .contains("ambiguous analysis capability " + JadeCapAnalysisProvider.OUTSIDE.value()));

    var noM5 =
        Arrays.stream(args)
            .map(arg ->
                arg.startsWith("--trading.market-data.timeframes=")
                    ? "--trading.market-data.timeframes=1m,1h"
                    : arg)
            .toArray(String[]::new);
    var frameFailure =
        assertThrows(RuntimeException.class, () -> TradingApplication.application().run(noM5));
    assertTrue(
        NestedExceptionUtils.getMostSpecificCause(frameFailure)
            .getMessage()
            .contains("requires both 1h and 5m"));

    for (int invalid : List.of(0, 121)) {
      var badLookback =
          fixture.arguments(
              temporary, JADECAP, 0, "--" + JadeCapInstallation.LOOKBACK_PROPERTY + "=" + invalid);
      var failureAtStartup =
          assertThrows(
              RuntimeException.class, () -> TradingApplication.application().run(badLookback));
      String message = NestedExceptionUtils.getMostSpecificCause(failureAtStartup).getMessage();
      assertTrue(message.contains(JadeCapInstallation.LOOKBACK_PROPERTY), message);
      assertTrue(message.contains("between 1 and 120"), message);
    }
    assertTrue(Files.notExists(temporary.resolve("run-0001")));
  }

  private static AnalysisProviderFactory duplicate() {
    return new AnalysisProviderFactory() {
      @Override
      public AnalysisProviderDescriptor descriptor() {
        return new AnalysisProviderDescriptor(
            "duplicate",
            "1",
            AnalysisApi.CURRENT,
            Set.of(JadeCapAnalysisProvider.OUTSIDE),
            Set.of());
      }

      @Override
      public AnalysisInstance createInstance() {
        throw new AssertionError("provider must not run before binding validation");
      }
    };
  }
}
