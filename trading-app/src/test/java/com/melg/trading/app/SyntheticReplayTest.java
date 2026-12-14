package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SyntheticReplayTest {
  @TempDir Path logs;

  @Test
  void publishesOneBarCloseAndRepeatsTheSameTraceInAFreshRun() throws Exception {
    List<String> firstRun = replay();

    assertEquals(
        List.of(
            "BarClosed contract=MNQ-SYNTHETIC close=2026-01-15T09:31:00-05:00",
            "ReplayCompleted orders=0"),
        firstRun);
    assertEquals(firstRun, replay());
  }

  private List<String> replay() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            "--trading.mode=BACKTEST",
            "--spring.main.sources=" + SyntheticBarFixture.class.getName());
    assertEquals(0, cli.exitCode(), cli.output());
    return cli.output()
        .lines()
        .filter(line -> line.startsWith("BarClosed ") || line.startsWith("ReplayCompleted "))
        .toList();
  }
}
