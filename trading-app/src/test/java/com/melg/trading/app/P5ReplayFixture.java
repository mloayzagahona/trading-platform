package com.melg.trading.app;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Deterministic P5-only M1 fixture; no derived detector or strategy state is injected. */
record P5ReplayFixture(Path csv, Path calendar, int closeMinute) {
  static final String REVISION = "MNQ-P5-SYNTHETIC-v1";
  static final int SETUP = 13 * 60;
  private static final Instant OPEN = Instant.parse("2026-03-09T04:00:00Z");

  static P5ReplayFixture write(
      Path directory, int closeMinute, boolean mirror, Map<Integer, String> overrides)
      throws IOException {
    Files.createDirectories(directory);
    Path calendar = directory.resolve("calendar.yaml");
    Files.writeString(
        calendar,
        """
        id: MNQ-P5-SYNTHETIC-v1
        version: MNQ-P5-SYNTHETIC-v1
        exchangeTimeZone: America/New_York
        sessions:
          - tradingDay: 2026-03-09
            intervals:
              - open: %s
                close: %s
        """
            .formatted(OPEN, at(closeMinute)));
    return writeBars(directory, calendar, closeMinute, mirror, overrides, minute -> true);
  }

  static P5ReplayFixture writeWithFinalSegment(
      Path directory, int breakStart, int reopen, int sessionEnd, Map<Integer, String> overrides)
      throws IOException {
    Files.createDirectories(directory);
    int nextOpen = 24 * 60;
    int replayEnd = nextOpen + 2;
    Path calendar = directory.resolve("calendar.yaml");
    Files.writeString(
        calendar,
        """
        id: MNQ-P5-SYNTHETIC-v1
        version: MNQ-P5-SYNTHETIC-v1
        exchangeTimeZone: America/New_York
        sessions:
          - tradingDay: 2026-03-09
            intervals:
              - open: %s
                close: %s
              - open: %s
                close: %s
          - tradingDay: 2026-03-10
            intervals:
              - open: %s
                close: %s
        """
            .formatted(
                OPEN, at(breakStart), at(reopen), at(sessionEnd), at(nextOpen), at(replayEnd)));
    return writeBars(
        directory,
        calendar,
        replayEnd,
        false,
        overrides,
        minute ->
            minute <= breakStart || (minute > reopen && minute <= sessionEnd) || minute > nextOpen);
  }

  private static P5ReplayFixture writeBars(
      Path directory,
      Path calendar,
      int closeMinute,
      boolean mirror,
      Map<Integer, String> overrides,
      IntPredicate activeClose)
      throws IOException {
    var rows = new StringBuilder("timestamp,open,high,low,close,volume\n");
    for (int minute = 1; minute <= closeMinute; minute++) {
      String ohlc = overrides.getOrDefault(minute, "100,100,100,100");
      if (ohlc != null && activeClose.test(minute)) {
        rows.append(at(minute)).append(',').append(mirror ? reflect(ohlc) : ohlc).append(",1\n");
      }
    }
    Path csv = directory.resolve("bars.csv");
    Files.writeString(csv, rows);
    return new P5ReplayFixture(csv, calendar, closeMinute);
  }

  static Map<Integer, String> qualified() {
    var overrides = new LinkedHashMap<Integer, String>();
    overrides.put(65, "100,100,97,100"); // Equal to B2 low, within the exact preceding 12 hours.
    overrides.put(SETUP - 59, "100,100,97,100");
    overrides.put(SETUP, "100,103.25,100,103.25");
    return overrides;
  }

  String[] arguments(Path results, String profiles, int startMinute, String... extra) {
    return arguments(
        results,
        profiles,
        at(startMinute).toString(),
        at(closeMinute).toString(),
        csv,
        calendar,
        REVISION,
        extra);
  }

  static String[] arguments(
      Path results,
      String profiles,
      String start,
      String end,
      Path bars,
      Path calendar,
      String revision,
      String... extra) {
    return Stream.concat(
            Arrays.stream(P4FixtureReplayTest.p4Args(results, end))
                .map(arg -> {
                  if (arg.startsWith("--trading.market-data.start=")) {
                    return "--trading.market-data.start=" + start;
                  }
                  if (arg.startsWith("--trading.market-data.csv-path=")) {
                    return "--trading.market-data.csv-path=" + bars;
                  }
                  if (arg.startsWith("--trading.market-data.calendar-path=")) {
                    return "--trading.market-data.calendar-path=" + calendar;
                  }
                  if (arg.startsWith("--trading.market-data.calendar-revision=")) {
                    return "--trading.market-data.calendar-revision=" + revision;
                  }
                  if (arg.startsWith("--trading.market-data.timeframes=")) {
                    // M1 is delivered as the base bar without an explicit aggregation setting.
                    return "--trading.market-data.timeframes=5m,15m,1h,4h,1d";
                  }
                  if (arg.startsWith("--trading.strategies.enabled-profile-ids=")) {
                    return "--trading.strategies.enabled-profile-ids=" + profiles;
                  }
                  return arg;
                }),
            Arrays.stream(extra))
        .toArray(String[]::new);
  }

  static Instant at(int minute) {
    return OPEN.plusSeconds(minute * 60L);
  }

  private static String reflect(String ohlc) {
    String[] price = ohlc.split(",");
    return Stream.of(price[0], price[2], price[1], price[3])
        .map(value -> BigDecimal.valueOf(200).subtract(new BigDecimal(value)).toPlainString())
        .collect(Collectors.joining(","));
  }
}
