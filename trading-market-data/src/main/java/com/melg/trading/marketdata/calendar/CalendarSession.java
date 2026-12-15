package com.melg.trading.marketdata.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A dated trading session with explicit, non-overlapping trading intervals. A session with no
 * intervals is rejected: session rules are never guessed.
 */
public record CalendarSession(LocalDate tradingDay, List<TradingInterval> intervals) {
  public CalendarSession {
    Objects.requireNonNull(tradingDay, "tradingDay");
    Objects.requireNonNull(intervals, "intervals");
    if (intervals.isEmpty()) {
      throw new IllegalArgumentException(
          "Session " + tradingDay + " must declare at least one trading interval");
    }
    List<TradingInterval> sorted =
        intervals.stream().sorted((a, b) -> a.open().compareTo(b.open())).toList();
    for (int i = 1; i < sorted.size(); i++) {
      TradingInterval previous = sorted.get(i - 1);
      TradingInterval current = sorted.get(i);
      // Contiguous intervals are allowed; only strict overlap is rejected.
      if (current.open().isBefore(previous.close())) {
        throw new IllegalArgumentException(
            "Session " + tradingDay + " has overlapping trading intervals at " + current.open());
      }
    }
    intervals = List.copyOf(sorted);
  }

  /** Returns every scheduled trading minute of this session, in chronological order. */
  public List<Instant> tradingMinutes() {
    List<Instant> minutes = new ArrayList<>();
    for (TradingInterval interval : intervals) {
      for (Instant minute = interval.open();
          minute.isBefore(interval.close());
          minute = minute.plus(1, ChronoUnit.MINUTES)) {
        minutes.add(minute);
      }
    }
    return List.copyOf(minutes);
  }
}
