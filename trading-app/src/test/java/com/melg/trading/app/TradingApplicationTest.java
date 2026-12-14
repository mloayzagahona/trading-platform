package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.BarSource;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class TradingApplicationTest {
  private static final String SOURCE_PROBE = "test-source-initialized";
  private static final String PROBE_CONFIGURATION =
      "--spring.main.sources=" + SourceProbe.class.getName();

  @TempDir Path logs;

  @Test
  void startsAnActiveNonWebContext() {
    try (var context = TradingApplication.application().run(PROBE_CONFIGURATION)) {
      assertInstanceOf(AnnotationConfigApplicationContext.class, context);
      assertTrue(context.isActive());
    }
  }

  @Test
  void backtestModeAllowsSourceInitialization() throws Exception {
    CliProcess cli = CliProcess.run(logs, "--trading.mode=BACKTEST", PROBE_CONFIGURATION);

    assertEquals(0, cli.exitCode(), cli.output());
    assertTrue(cli.output().contains(SOURCE_PROBE), cli.output());
  }

  @ParameterizedTest
  @ValueSource(strings = {"LIVE", "PAPER", "UNRECOGNIZED", ""})
  void rejectsUnsupportedModesBeforeSourceInitialization(String mode) throws Exception {
    CliProcess cli = CliProcess.run(logs, "--trading.mode=" + mode, PROBE_CONFIGURATION);

    assertNotEquals(0, cli.exitCode(), cli.output());
    assertTrue(cli.output().contains("Unsupported trading mode: " + mode), cli.output());
    assertFalse(cli.output().contains(SOURCE_PROBE), cli.output());
    assertFalse(cli.output().contains("ReplayCompleted"), cli.output());
  }

  @Configuration(proxyBeanMethods = false)
  static class SourceProbe {
    @Bean
    BarSource sourceProbe() {
      return () -> {
        System.out.println(SOURCE_PROBE);
        return Stream.empty();
      };
    }
  }
}
