package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.marketdata.dataset.CalendarIndex.CalendarMinute;
import com.melg.trading.marketdata.dataset.CalendarIndex.Segment;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;

/** Builds natural calendar buckets for all aggregate frames. */
final class NaturalBucketBuilder {
  private NaturalBucketBuilder() {}

  record NaturalBucket(
      MarketFrame frame,
      Instant naturalStart,
      Instant naturalEnd,
      LocalDate tradingDate,
      LocalDate weekMonday,
      boolean truncated,
      List<Instant> minutes) {}

  static List<NaturalBucket> naturalBuckets(
      CalendarIndex calendar, MarketFrame frame, NavigableSet<Instant> grid) {
    return switch (frame) {
      case M5, M15, M30, H1, H4 -> intradayBuckets(calendar, frame, grid);
      case D1 -> dailyBuckets(calendar);
      case W1 -> weeklyBuckets(calendar);
      case M1 -> List.of();
    };
  }

  private static List<NaturalBucket> intradayBuckets(
      CalendarIndex calendar, MarketFrame frame, NavigableSet<Instant> grid) {
    List<NaturalBucket> result = new ArrayList<>();
    for (Segment segment : calendar.segments()) {
      if (!segment.trading()) {
        continue;
      }
      Instant cellStart = grid.floor(segment.start());
      if (cellStart == null) {
        cellStart = grid.ceiling(segment.start());
      }
      while (cellStart != null && cellStart.isBefore(segment.end())) {
        Instant cellEnd = grid.higher(cellStart);
        if (cellEnd == null) {
          throw CalendarIndex.invalid("dated calendar grid is incomplete");
        }
        Instant naturalStart = cellStart.isAfter(segment.start()) ? cellStart : segment.start();
        Instant naturalEnd = cellEnd.isBefore(segment.end()) ? cellEnd : segment.end();
        if (naturalStart.isBefore(naturalEnd)) {
          boolean truncated = naturalStart.isAfter(cellStart) || naturalEnd.isBefore(cellEnd);
          List<Instant> minutes = BucketGrids.minuteStarts(naturalStart, naturalEnd);
          LocalDate weekMonday = BucketGrids.monday(segment.day().tradingDate());
          result.add(
              new NaturalBucket(
                  frame,
                  naturalStart,
                  naturalEnd,
                  segment.day().tradingDate(),
                  weekMonday,
                  truncated,
                  minutes));
        }
        cellStart = cellEnd;
      }
    }
    return result;
  }

  private static List<NaturalBucket> dailyBuckets(CalendarIndex calendar) {
    List<NaturalBucket> result = new ArrayList<>();
    for (Day day : calendar.definition().days()) {
      List<Segment> trading = tradingSegments(calendar, day);
      if (trading.isEmpty()) {
        continue;
      }
      List<Instant> minutes = dayNaturalMinutes(calendar, day, trading);
      LocalDate weekMonday = BucketGrids.monday(day.tradingDate());
      result.add(
          new NaturalBucket(
              MarketFrame.D1,
              minutes.getFirst(),
              minutes.getLast().plusSeconds(60),
              day.tradingDate(),
              weekMonday,
              false,
              minutes));
    }
    return result;
  }

  private static List<NaturalBucket> weeklyBuckets(CalendarIndex calendar) {
    Map<LocalDate, List<Instant>> byWeek = new LinkedHashMap<>();
    for (Day day : calendar.definition().days()) {
      List<Segment> trading = tradingSegments(calendar, day);
      if (trading.isEmpty()) {
        continue;
      }
      List<Instant> minutes = dayNaturalMinutes(calendar, day, trading);
      LocalDate weekMonday = BucketGrids.monday(day.tradingDate());
      byWeek.computeIfAbsent(weekMonday, unused -> new ArrayList<>()).addAll(minutes);
    }
    List<NaturalBucket> result = new ArrayList<>();
    for (Map.Entry<LocalDate, List<Instant>> entry : byWeek.entrySet()) {
      List<Instant> minutes = entry.getValue().stream().distinct().sorted().toList();
      if (minutes.isEmpty()) {
        continue;
      }
      result.add(
          new NaturalBucket(
              MarketFrame.W1,
              minutes.getFirst(),
              minutes.getLast().plusSeconds(60),
              entry.getKey(),
              entry.getKey(),
              false,
              minutes));
    }
    return result;
  }

  private static List<Segment> tradingSegments(CalendarIndex calendar, Day day) {
    return calendar.segments().stream()
        .filter(segment -> segment.day().tradingDate().equals(day.tradingDate()))
        .filter(Segment::trading)
        .sorted(Comparator.comparing(Segment::start))
        .toList();
  }

  private static List<Instant> dayNaturalMinutes(
      CalendarIndex calendar, Day day, List<Segment> trading) {
    Instant start = trading.getFirst().start();
    Instant end = trading.getLast().end();
    List<Instant> minutes = new ArrayList<>();
    for (Instant minute = start; minute.isBefore(end); minute = minute.plusSeconds(60)) {
      CalendarMinute info = calendar.minutes().get(minute);
      if (info == null || !info.day().tradingDate().equals(day.tradingDate())) {
        throw CalendarIndex.invalid("calendar day has an unresolved gap");
      }
      minutes.add(minute);
    }
    return minutes;
  }
}
