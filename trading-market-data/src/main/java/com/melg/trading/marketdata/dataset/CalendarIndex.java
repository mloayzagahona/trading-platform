package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validated dated-calendar segments and minute classifications indexed by root. */
record CalendarIndex(
    CalendarDefinition definition, List<Segment> segments, Map<Instant, CalendarMinute> minutes) {
  static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

  record Segment(Day day, Instant start, Instant end, boolean trading) {}

  record CalendarMinute(Day day, boolean trading) {}

  static Map<String, CalendarIndex> indexCalendars(List<CalendarDefinition> calendars) {
    Map<String, CalendarIndex> byRoot = new LinkedHashMap<>();
    for (CalendarDefinition calendar : calendars) {
      if (calendar == null) {
        throw invalid("calendar definition is missing");
      }
      String root = calendar.root();
      if (root == null
          || root.isBlank()
          || calendar.version() == null
          || calendar.version().isBlank()
          || calendar.digest() == null
          || calendar.digest().isBlank()) {
        throw invalid("calendar identity is incomplete");
      }
      if (!NEW_YORK.equals(calendar.zone())) {
        throw invalid("calendar timezone is not America/New_York");
      }
      if (!calendar.computedDigest().equals(calendar.digest())) {
        throw invalid("calendar digest mismatch");
      }
      if (byRoot.containsKey(root)) {
        throw invalid("duplicate calendar root");
      }
      byRoot.put(root, indexCalendar(calendar));
    }
    return byRoot;
  }

  private static CalendarIndex indexCalendar(CalendarDefinition calendar) {
    Set<LocalDate> dates = new HashSet<>();
    List<Segment> segments = new ArrayList<>();
    List<Day> orderedDays =
        calendar.days().stream().sorted(Comparator.comparing(Day::tradingDate)).toList();
    LocalDate previousDate = null;
    for (Day day : orderedDays) {
      if (day == null || !dates.add(day.tradingDate())) {
        throw invalid("duplicate or missing calendar date");
      }
      if (previousDate != null
          && day.tradingDate().isAfter(previousDate.plusDays(1))
          && !(previousDate.getDayOfWeek() == DayOfWeek.FRIDAY
              && day.tradingDate().equals(previousDate.plusDays(3)))) {
        throw invalid("calendar has an unresolved neighboring date gap");
      }
      previousDate = day.tradingDate();
      addSegments(segments, day, day.tradingSegments(), true);
      addSegments(segments, day, day.closedSegments(), false);
    }
    segments.sort(
        Comparator.comparing(Segment::start)
            .thenComparing(Segment::end)
            .thenComparing(segment -> !segment.trading()));
    for (int index = 1; index < segments.size(); index++) {
      if (segments.get(index).start().isBefore(segments.get(index - 1).end())) {
        throw invalid("overlapping calendar segments");
      }
    }
    Map<Instant, CalendarMinute> minutes = new HashMap<>();
    for (Segment segment : segments) {
      for (Instant minute = segment.start();
          minute.isBefore(segment.end());
          minute = minute.plusSeconds(60)) {
        CalendarMinute previous =
            minutes.put(minute, new CalendarMinute(segment.day(), segment.trading()));
        if (previous != null) {
          throw invalid("overlapping calendar segments");
        }
      }
    }
    return new CalendarIndex(calendar, List.copyOf(segments), Map.copyOf(minutes));
  }

  private static void addSegments(
      List<Segment> target, Day day, List<PlannedRange> ranges, boolean trading) {
    if (ranges == null) {
      throw invalid("calendar segments are missing");
    }
    for (PlannedRange range : ranges) {
      if (range == null
          || !minuteAligned(range.startInclusive())
          || !minuteAligned(range.endExclusive())) {
        throw invalid("calendar segment is not minute aligned");
      }
      target.add(new Segment(day, range.startInclusive(), range.endExclusive(), trading));
    }
  }

  static boolean minuteAligned(Instant instant) {
    return instant != null && instant.getNano() == 0 && instant.getEpochSecond() % 60 == 0;
  }

  static com.melg.trading.core.marketdata.SnapshotException invalid(String reason) {
    return new com.melg.trading.core.marketdata.SnapshotException("MD_AGGREGATE_INVALID", reason);
  }
}
