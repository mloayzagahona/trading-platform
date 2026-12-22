package com.melg.trading.marketdata.aggregation;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Derives bucket boundaries solely from the calendar session grid: each session's scheduled trading
 * minutes are split into maximal consecutive runs and every run is chunked into buckets of the
 * timeframe's width. Boundaries restart at scheduled reopens and, being calendar-derived, are
 * identical across process restarts.
 */
final class BucketGrid {
  private final List<BucketSpec> buckets;

  private BucketGrid(List<BucketSpec> buckets) {
    this.buckets = List.copyOf(buckets);
  }

  /** Builds the bucket grid for one configured timeframe from the YAML-backed calendar. */
  static BucketGrid forTimeframe(YamlExchangeCalendar calendar, Timeframe timeframe) {
    return forSessions(Objects.requireNonNull(calendar, "calendar").sessions(), timeframe);
  }

  static BucketGrid forSessions(List<CalendarSession> sessions, Timeframe timeframe) {
    Objects.requireNonNull(timeframe, "timeframe");
    List<BucketSpec> buckets = new ArrayList<>();
    for (CalendarSession session : sessions) {
      List<Instant> minutes = session.tradingMinutes();
      if (timeframe == Timeframe.DAY_1) {
        buckets.add(wholeSessionBucket(session.tradingDay(), minutes));
      } else {
        buckets.addAll(chunksOfRuns(session.tradingDay(), minutes, timeframe));
      }
    }
    return new BucketGrid(buckets);
  }

  List<SessionWindow> completeWindows() {
    return buckets.stream()
        .filter(bucket -> !bucket.truncated())
        .map(bucket -> new SessionWindow(bucket.firstMinute(), bucket.closeAt()))
        .toList();
  }

  /** Returns the bucket for a minute already known to belong to this trading day. */
  BucketSpec bucketFor(LocalDate tradingDay, Instant minute) {
    for (BucketSpec bucket : buckets) {
      if (bucket.tradingDay().equals(tradingDay) && bucket.contains(minute)) {
        return bucket;
      }
    }
    throw new IllegalArgumentException("Minute " + minute + " is not a scheduled trading minute");
  }

  /** Returns the bucket boundaries as close instants, for restart-invariance assertions. */
  List<Instant> closeTimes() {
    return buckets.stream().map(BucketSpec::closeAt).toList();
  }

  private static BucketSpec wholeSessionBucket(LocalDate tradingDay, List<Instant> minutes) {
    return new BucketSpec(
        tradingDay, Timeframe.DAY_1, minutes.getFirst(), minutes.getLast(), minutes.size(), false);
  }

  private static List<BucketSpec> chunksOfRuns(
      LocalDate tradingDay, List<Instant> minutes, Timeframe timeframe) {
    int width = widthInMinutes(timeframe);
    List<BucketSpec> chunks = new ArrayList<>();
    int start = 0;
    while (start < minutes.size()) {
      int runEnd = endOfRun(minutes, start);
      int index = start;
      while (index < runEnd) {
        int chunkEnd = Math.min(index + width, runEnd);
        // Only the trailing partial chunk of a run is cut short by the break that follows it.
        boolean truncated = chunkEnd - index < width;
        chunks.add(
            new BucketSpec(
                tradingDay,
                timeframe,
                minutes.get(index),
                minutes.get(chunkEnd - 1),
                chunkEnd - index,
                truncated));
        index = chunkEnd;
      }
      start = runEnd;
    }
    return chunks;
  }

  private static int endOfRun(List<Instant> minutes, int start) {
    int end = start + 1;
    while (end < minutes.size()
        && minutes.get(end).equals(minutes.get(end - 1).plus(1, ChronoUnit.MINUTES))) {
      end++;
    }
    return end;
  }

  private static int widthInMinutes(Timeframe timeframe) {
    return switch (timeframe) {
      case MINUTE_5 -> 5;
      case MINUTE_15 -> 15;
      case HOUR_1 -> 60;
      case HOUR_4 -> 240;
      default -> throw new IllegalArgumentException("Not an intraday timeframe: " + timeframe);
    };
  }
}
