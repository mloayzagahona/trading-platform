package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.BarSource;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

class NewYorkReplayTimeTest {
  @TempDir Path logs;

  @Test
  void displaysSeasonalOffsetsAndPreservesUtcOrderAcrossTheRepeatedHour() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            "--trading.mode=BACKTEST",
            "--spring.main.sources=" + SeasonalFixture.class.getName());
    assertEquals(0, cli.exitCode(), cli.output());

    assertEquals(
        List.of(
            "BarClosed contract=MNQ-SYNTHETIC close=2026-01-15T09:31:00-05:00",
            "BarClosed contract=MNQ-SYNTHETIC close=2026-07-15T09:31:00-04:00",
            "BarClosed contract=MNQ-SYNTHETIC close=2026-11-01T01:30:00-04:00",
            "BarClosed contract=MNQ-SYNTHETIC close=2026-11-01T01:30:00-05:00"),
        cli.output().lines().filter(line -> line.startsWith("BarClosed ")).toList());
    assertEquals(
        List.of(
            "fixtureUtc=2026-01-15T14:31:00Z",
            "fixtureUtc=2026-07-15T13:31:00Z",
            "fixtureUtc=2026-11-01T05:30:00Z",
            "fixtureUtc=2026-11-01T06:30:00Z"),
        cli.output().lines().filter(line -> line.startsWith("fixtureUtc=")).toList());
  }

  @Configuration(proxyBeanMethods = false)
  static class SeasonalFixture {
    @Bean
    BarSource seasonalBars() {
      return () ->
          Stream.of(
                  "2026-01-15T14:31:00Z",
                  "2026-07-15T13:31:00Z",
                  "2026-11-01T05:30:00Z",
                  "2026-11-01T06:30:00Z")
              .map(Instant::parse)
              .map(SyntheticBarFixture::barClosingAt);
    }

    @EventListener
    void observeEventTime(BarClosed event) {
      System.out.println("fixtureUtc=" + event.closedAt());
    }
  }
}
