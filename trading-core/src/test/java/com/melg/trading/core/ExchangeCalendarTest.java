package com.melg.trading.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Pins the {@link ExchangeCalendar} contract: it must be implementable with JDK-only types and it
 * must distinguish scheduled active trading from closures and gaps so replay can tell expected bars
 * apart (P1-R03). A minimal JDK-only implementation stands in for any concrete calendar.
 */
class ExchangeCalendarTest {
  private static final Instant OPEN = Instant.parse("2026-01-15T14:30:00Z");
  private static final Instant CLOSE = Instant.parse("2026-01-15T21:00:00Z");

  @Test
  void contractIsImplementableWithJdkOnlyTypes() {
    ExchangeCalendar calendar = new FixedSessionCalendar("XNYS", "2026-01", OPEN, CLOSE);

    assertEquals("XNYS", calendar.id());
    assertEquals("2026-01", calendar.version());
  }

  @Test
  void distinguishesScheduledTradingFromClosuresAndGaps() {
    ExchangeCalendar calendar = new FixedSessionCalendar("XNYS", "2026-01", OPEN, CLOSE);

    // Inside the scheduled interval, including its first and last trading minute.
    assertTrue(calendar.isTradingMinute(OPEN));
    assertTrue(calendar.isTradingMinute(OPEN.plusSeconds(60)));
    assertTrue(calendar.isTradingMinute(CLOSE.minusSeconds(60)));
    // The close instant itself is not a trading minute; the interval is [open, close).
    assertFalse(calendar.isTradingMinute(CLOSE));
    // Before open and after close are closures/gaps, not scheduled trading.
    assertFalse(calendar.isTradingMinute(OPEN.minusSeconds(60)));
    assertFalse(calendar.isTradingMinute(CLOSE.plusSeconds(60)));
  }

  /** Minimal JDK-only implementation used to exercise the contract. */
  private record FixedSessionCalendar(String id, String version, Instant open, Instant close)
      implements ExchangeCalendar {
    @Override
    public boolean isTradingMinute(Instant minute) {
      return !minute.isBefore(open) && minute.isBefore(close);
    }
  }
}
