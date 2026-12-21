package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_SCHEDULE_UNKNOWN;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Resolves selected trading dates to exact UTC calendar edges, never UTC midnight guesses. */
public final class TradingDateBounds {
  public record Result(
      Instant startInclusive,
      Instant endExclusive,
      List<PlannedRange> segments,
      Instant naiveUtcStart,
      Instant naiveUtcEnd,
      boolean naiveMidnightPartial) {
    public Result {
      Objects.requireNonNull(startInclusive, "startInclusive");
      Objects.requireNonNull(endExclusive, "endExclusive");
      Objects.requireNonNull(segments, "segments");
      Objects.requireNonNull(naiveUtcStart, "naiveUtcStart");
      Objects.requireNonNull(naiveUtcEnd, "naiveUtcEnd");
      if (!startInclusive.isBefore(endExclusive)) {
        throw new IllegalArgumentException("calendar bounds must have positive duration");
      }
      segments = List.copyOf(segments);
    }
  }

  private TradingDateBounds() {}

  public static Result resolve(YamlExchangeCalendar calendar, Collection<LocalDate> tradingDates) {
    Objects.requireNonNull(calendar, "calendar");
    Objects.requireNonNull(tradingDates, "tradingDates");
    if (tradingDates.isEmpty()) {
      throw unknown("At least one trading date is required");
    }
    Set<LocalDate> selected = new LinkedHashSet<>(tradingDates);
    for (LocalDate date : selected) {
      if (date == null) throw unknown("Trading date must not be null");
      if (calendar.closedDates().contains(date)) {
        throw unknown("Selected date is a declared closure: " + date);
      }
    }
    List<CalendarSession> sessions = new ArrayList<>();
    for (CalendarSession session : calendar.sessions()) {
      if (selected.contains(session.tradingDay())) sessions.add(session);
    }
    if (sessions.size() != selected.size()) {
      throw unknown("Selected trading date has no dated calendar session");
    }
    sessions.sort(Comparator.comparing(CalendarSession::tradingDay));
    List<PlannedRange> segments = new ArrayList<>();
    for (CalendarSession session : sessions) {
      for (TradingInterval interval : session.intervals()) {
        segments.add(new PlannedRange(interval.open(), interval.close()));
      }
    }
    segments.sort(Comparator.comparing(PlannedRange::startInclusive));
    for (int i = 1; i < segments.size(); i++) {
      if (segments.get(i).startInclusive().isBefore(segments.get(i - 1).endExclusive())) {
        throw unknown("Selected calendar intervals overlap");
      }
    }
    Instant start = segments.getFirst().startInclusive();
    Instant end = segments.getLast().endExclusive();
    LocalDate firstDate = sessions.getFirst().tradingDay();
    LocalDate lastDate = sessions.getLast().tradingDay();
    Instant naiveStart = firstDate.atStartOfDay(ZoneOffset.UTC).toInstant();
    Instant naiveEnd = lastDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    boolean partial =
        segments.stream()
            .anyMatch(segment ->
                segment.startInclusive().isBefore(naiveStart)
                    || segment.endExclusive().isAfter(naiveEnd));
    return new Result(start, end, segments, naiveStart, naiveEnd, partial);
  }

  private static AcquisitionException unknown(String reason) {
    return new AcquisitionException(MD_SCHEDULE_UNKNOWN, reason);
  }
}
