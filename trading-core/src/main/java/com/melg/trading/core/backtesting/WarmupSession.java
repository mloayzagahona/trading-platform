package com.melg.trading.core.backtesting;

import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** A calendar trading date with minute-aligned, nonoverlapping intervals in opening order. */
public record WarmupSession(LocalDate tradingDate, List<SessionWindow> intervals) {
  public WarmupSession {
    Objects.requireNonNull(tradingDate, "tradingDate");
    intervals =
        Objects.requireNonNull(intervals, "intervals").stream()
            .map(Objects::requireNonNull)
            .sorted(Comparator.comparing(SessionWindow::start))
            .toList();
    if (intervals.isEmpty()) {
      throw new IllegalArgumentException("a warmup session requires at least one interval");
    }
    for (int i = 0; i < intervals.size(); i++) {
      SessionWindow window = intervals.get(i);
      if (!isMinuteAligned(window.start()) || !isMinuteAligned(window.end())) {
        throw new IllegalArgumentException("warmup interval endpoints must be minute-aligned");
      }
      if (i > 0 && window.start().isBefore(intervals.get(i - 1).end())) {
        throw new IllegalArgumentException("warmup intervals must not overlap");
      }
    }
  }

  public long scheduledMinutes() {
    return intervals.stream()
        .mapToLong(window -> Duration.between(window.start(), window.end()).toMinutes())
        .sum();
  }

  public Instant firstOpen() {
    return intervals.getFirst().start();
  }

  private static boolean isMinuteAligned(Instant instant) {
    return instant.equals(instant.truncatedTo(ChronoUnit.MINUTES));
  }
}
