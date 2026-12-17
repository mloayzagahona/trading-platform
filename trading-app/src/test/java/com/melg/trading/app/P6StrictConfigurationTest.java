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
  void unknownBacktestingFieldRejectsBeforeCountingSourceOpens() {
    OPENED.set(0);
    String[] args = P4FixtureReplayTest.p4Args(results, "2026-03-09T14:02:00Z");
    String[] invalid = new String[args.length + 2];
    System.arraycopy(args, 0, invalid, 0, args.length);
    invalid[args.length] = "--trading.backtesting.unknown-backtesting-property=1";
    invalid[args.length + 1] = "--spring.main.sources=" + ProbeConfiguration.class.getName();

    var failure =
        assertThrows(Exception.class, () -> TradingApplication.application().run(invalid));
    Throwable cause = NestedExceptionUtils.getMostSpecificCause(failure);
    String message = failure.getMessage() + " | " + cause.getMessage();
    assertTrue(
        message.contains("unknown-backtesting-property")
            || message.contains("unknown backtesting property"),
        message);
    assertEquals(0, OPENED.get());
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
