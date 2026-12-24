package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.BarSource;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;

/** In-process startup-order corroboration for strict configuration rejection. */
class P6StrictConfigurationTest {
  private static final AtomicInteger OPENED = new AtomicInteger();
  @TempDir java.nio.file.Path results;

  @Test
  void validProbeConfigurationOpensCountingSource() throws Exception {
    OPENED.set(0);
    try (var context =
        TradingApplication.application()
            .run(
                "--trading.mode=BACKTEST",
                "--spring.main.sources=" + ProbeConfiguration.class.getName())) {
      assertTrue(context.isActive());
    }
    assertEquals(1, OPENED.get());
  }

  @Test
  void acceptsTpM1RightsManifestProperty() throws Exception {
    OPENED.set(0);
    java.nio.file.Path manifest = results.resolve("rights.yaml");
    java.nio.file.Files.writeString(
        manifest,
        """
        rights:
          - reference: "REF-A"
            source: "massive"
            account: "account-a"
            validFrom: "2026-11-03T00:00:00Z"
            validUntil: "2027-11-24T00:00:00Z"
        """);
    try (var context =
        TradingApplication.application()
            .run(
                "--trading.mode=BACKTEST",
                "--trading.tp-m1.rights-manifest=" + manifest,
                "--spring.main.sources=" + ProbeConfiguration.class.getName())) {
      assertTrue(context.isActive());
    }
    assertEquals(1, OPENED.get());
  }

  @Test
  void unknownRootFieldRejectsBeforeCountingSourceOpens() throws Exception {
    assertUnknownFieldRejected("--trading.unknown-root-field=1", "unknown-root-field");
  }

  @Test
  void unknownTpM1FieldRejectsBeforeCountingSourceOpens() throws Exception {
    assertUnknownFieldRejected("--trading.tp-m1.rights-manfest=1", "rights-manfest");
  }

  @Test
  void unknownMarketDataFieldRejectsBeforeCountingSourceOpens() throws Exception {
    assertUnknownFieldRejected("--trading.market-data.timeframess=1m", "timeframess");
  }

  @Test
  void unknownBacktestingFieldRejectsBeforeCountingSourceOpens() throws Exception {
    assertUnknownFieldRejected(
        "--trading.backtesting.unknown-backtesting-property=1", "unknown-backtesting-property");
  }

  @Test
  void unknownStrategiesFieldRejectsBeforeCountingSourceOpens() throws Exception {
    assertUnknownFieldRejected(
        "--trading.strategies.enabled-profile-idss=JADECAP_POC_H1_M5", "enabled-profile-idss");
  }

  @Test
  void unknownJadeCapFieldRejectsBeforeCountingSourceOpens() throws Exception {
    assertUnknownFieldRejected(
        "--trading.strategies.jadecap.unknown-jadecap-property=1", "unknown-jadecap-property");
  }

  @Test
  void unknownTtfmProfileFieldRejectsBeforeCountingSourceOpens() throws Exception {
    assertUnknownFieldRejected("--trading.strategies.ttfm-2027.target-r=2.5", "ttfm-2027");
  }

  /**
   * Runs a packaged-equivalent CLI plus one unknown field and asserts startup fails with a
   * field-identifying diagnostic before the counting source opens and before results are written.
   */
  private void assertUnknownFieldRejected(String unknownArgument, String diagnostic)
      throws Exception {
    OPENED.set(0);
    String[] args = P4FixtureReplayTest.p4Args(results, "2026-03-09T14:02:00Z");
    String[] invalid = new String[args.length + 2];
    System.arraycopy(args, 0, invalid, 0, args.length);
    invalid[args.length] = unknownArgument;
    invalid[args.length + 1] = "--spring.main.sources=" + ProbeConfiguration.class.getName();

    var failure =
        assertThrows(Exception.class, () -> TradingApplication.application().run(invalid));
    Throwable cause = NestedExceptionUtils.getMostSpecificCause(failure);
    String message = failure.getMessage() + " | " + cause.getMessage();
    assertTrue(message.contains(diagnostic), message);
    assertEquals(0, OPENED.get());
    try (var entries = java.nio.file.Files.list(results)) {
      assertEquals(0, entries.count());
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class ProbeConfiguration {
    @Bean
    BarSource p6CountingSource() {
      return () -> {
        OPENED.incrementAndGet();
        return Stream.empty();
      };
    }
  }
}
