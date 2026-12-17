package com.melg.trading.core.strategy;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

/** Read-only view of scheduled trading sessions for strategy and detector evaluation. */
public interface TradingSessionCalendar {
  ZoneId zone();

  /** Returns the session containing the instant (start inclusive, end exclusive). */
  Optional<SessionWindow> sessionFor(Instant instant);

  /** Returns the first session starting strictly after the given instant. */
  Optional<SessionWindow> nextSessionAfter(Instant instant);

  record SessionWindow(Instant start, Instant end) {
    public SessionWindow {
      if (start == null || end == null || !start.isBefore(end)) {
        throw new IllegalArgumentException("session window requires start < end");
      }
    }
  }
}
