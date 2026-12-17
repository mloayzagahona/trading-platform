package com.melg.trading.strategies.jadecap;

import com.melg.trading.core.ExchangeCalendar;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Calendar-derived entry window and management deadlines for one JadeCap setup. */
final class JadeCapSchedule {
  private final TradingSessionCalendar sessions;
  private final ExchangeCalendar calendar;

  JadeCapSchedule(TradingSessionCalendar sessions, ExchangeCalendar calendar) {
    this.sessions = Objects.requireNonNull(sessions, "sessions");
    this.calendar = Objects.requireNonNull(calendar, "calendar");
  }

  Optional<Window> after(Instant setupClose) {
    return sessions
        .sessionFor(setupClose.minusSeconds(60))
        .flatMap(session -> window(setupClose, session.start(), session.end()));
  }

  private Optional<Window> window(Instant setupClose, Instant sessionStart, Instant sessionEnd) {
    Instant entryStart = nextActive(setupClose, sessionEnd);
    if (!entryStart.isBefore(sessionEnd)) {
      return Optional.empty();
    }
    Instant firstHourEnd = bucketEnd(entryStart, sessionEnd);
    Instant secondStart = nextActive(firstHourEnd, sessionEnd);
    Instant holdingEnd = bucketEnd(secondStart, sessionEnd);
    Instant flattenAt = flattenDeadline(sessionStart, sessionEnd);
    Instant expiry = earlier(firstHourEnd, flattenAt);
    return entryStart.isBefore(expiry)
        ? Optional.of(new Window(expiry, holdingEnd, flattenAt))
        : Optional.empty();
  }

  private Instant nextActive(Instant minute, Instant end) {
    while (minute.isBefore(end) && !calendar.isTradingMinute(minute)) {
      minute = minute.plusSeconds(60);
    }
    return minute;
  }

  private Instant bucketEnd(Instant start, Instant sessionEnd) {
    Instant limit = earlier(start.plusSeconds(3600), sessionEnd);
    Instant cursor = start;
    while (cursor.isBefore(limit) && calendar.isTradingMinute(cursor)) {
      cursor = cursor.plusSeconds(60);
    }
    return cursor;
  }

  private Instant flattenDeadline(Instant start, Instant end) {
    // Aggregation restarts at each reopen.
    Instant lastMinute = end.minusSeconds(60);
    Instant gridStart = lastMinute;
    while (gridStart.isAfter(start) && calendar.isTradingMinute(gridStart.minusSeconds(60))) {
      gridStart = gridStart.minusSeconds(60);
    }
    long minutes = Duration.between(gridStart, lastMinute).toMinutes();
    Instant finalBucket = gridStart.plusSeconds((minutes / 5) * 300);
    if (!finalBucket.equals(gridStart)) {
      return finalBucket;
    }
    // A reopen has no snapshot of its own. Queue the exit at the prior segment's
    // last M1 close so P4 can execute it at the reopen.
    Instant decision = gridStart;
    while (decision.isAfter(start) && !calendar.isTradingMinute(decision.minusSeconds(60))) {
      decision = decision.minusSeconds(60);
    }
    return decision;
  }

  static Instant earlier(Instant first, Instant second) {
    return first.isBefore(second) ? first : second;
  }

  record Window(Instant expiresAt, Instant holdingEnd, Instant flattenAt) {}
}
