package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.marketdata.dataset.CalendarIndex.Segment;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeSet;

/** Local-clock frame grids anchored in America/New_York. */
final class BucketGrids {
  private BucketGrids() {}

  static Map<MarketFrame, NavigableSet<Instant>> aggregateGrids(CalendarIndex calendar) {
    Map<MarketFrame, NavigableSet<Instant>> grids = new HashMap<>();
    for (MarketFrame frame : CalendarBucketMapper.AGGREGATE_FRAMES) {
      grids.put(
          frame,
          frame == MarketFrame.D1 || frame == MarketFrame.W1
              ? new TreeSet<>()
              : gridBoundaries(calendar, frame));
    }
    return grids;
  }

  private static NavigableSet<Instant> gridBoundaries(CalendarIndex calendar, MarketFrame frame) {
    if (calendar.segments().isEmpty()) {
      return new TreeSet<>();
    }
    Instant first = calendar.segments().getFirst().start();
    Instant last =
        calendar.segments().stream().map(Segment::end).max(Comparator.naturalOrder()).orElseThrow();
    LocalDate startDate = first.atZone(CalendarIndex.NEW_YORK).toLocalDate().minusDays(1);
    LocalDate endDate = last.atZone(CalendarIndex.NEW_YORK).toLocalDate().plusDays(1);
    NavigableSet<Instant> boundaries = new TreeSet<>();
    List<LocalTime> times = localTimes(frame);
    for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
      for (LocalTime time : times) {
        LocalDateTime local = LocalDateTime.of(date, time);
        for (ZoneOffset offset : CalendarIndex.NEW_YORK.getRules().getValidOffsets(local)) {
          boundaries.add(local.toInstant(offset));
        }
      }
    }
    return boundaries;
  }

  private static List<LocalTime> localTimes(MarketFrame frame) {
    List<LocalTime> times = new ArrayList<>();
    switch (frame) {
      case M5 -> addMinuteGrid(times, 5);
      case M15 -> addMinuteGrid(times, 15);
      case M30 -> addMinuteGrid(times, 30);
      case H1 -> {
        for (int hour = 0; hour < 24; hour++) {
          times.add(LocalTime.of(hour, 0));
        }
      }
      case H4 -> {
        for (int hour : new int[] {2, 6, 10, 14, 18, 22}) {
          times.add(LocalTime.of(hour, 0));
        }
      }
      default -> throw CalendarIndex.invalid("unsupported intraday frame");
    }
    return times;
  }

  static List<Instant> minuteStarts(Instant start, Instant end) {
    List<Instant> minutes = new ArrayList<>();
    for (Instant minute = start; minute.isBefore(end); minute = minute.plusSeconds(60)) {
      minutes.add(minute);
    }
    return minutes;
  }

  static LocalDate monday(LocalDate tradingDate) {
    return tradingDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
  }

  private static void addMinuteGrid(List<LocalTime> times, int widthMinutes) {
    for (int minute = 0; minute < 24 * 60; minute += widthMinutes) {
      times.add(LocalTime.of(minute / 60, minute % 60));
    }
  }
}
