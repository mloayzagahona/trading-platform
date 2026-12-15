package com.melg.trading.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class CandleBarTest {
  private static final Instant START = Instant.parse("2026-01-15T14:30:00Z");
  private static final Instant END = Instant.parse("2026-01-15T14:31:00Z");

  @Test
  void carriesIdentityOrderingAndOhlcv() {
    CandleBar bar = bar(START, END, END, 7L);

    assertEquals("MNQ-SYNTHETIC", bar.contractId());
    assertEquals(Timeframe.MINUTE_1, bar.timeframe());
    assertEquals(START, bar.start());
    assertEquals(END, bar.end());
    assertEquals(END, bar.availableAt());
    assertEquals(7L, bar.sourceSequence());
    assertEquals(new BigDecimal("20000.00"), bar.open());
    assertEquals(new BigDecimal("20000.50"), bar.high());
    assertEquals(new BigDecimal("19999.75"), bar.low());
    assertEquals(new BigDecimal("20000.25"), bar.close());
    assertEquals(4L, bar.volume());
    assertFalse(bar.truncated());
  }

  @Test
  void rejectsNegativeSourceSequence() {
    IllegalArgumentException failure =
        assertThrows(IllegalArgumentException.class, () -> bar(START, END, END, -1L));

    assertTrue(failure.getMessage().contains("sourceSequence"));
  }

  @Test
  void rejectsBarEndingBeforeItStarts() {
    IllegalArgumentException failure =
        assertThrows(IllegalArgumentException.class, () -> bar(END, START, END, 0L));

    assertTrue(failure.getMessage().contains("end after it starts"));
  }

  @Test
  void rejectsAvailabilityBeforeEnd() {
    Instant unavailable = Instant.parse("2026-01-15T14:30:30Z");

    IllegalArgumentException failure =
        assertThrows(IllegalArgumentException.class, () -> bar(START, END, unavailable, 0L));

    assertTrue(failure.getMessage().contains("available at or after its end"));
  }

  @Test
  void acceptsAvailabilityAfterEnd() {
    Instant later = Instant.parse("2026-01-15T14:31:30Z");

    CandleBar bar = bar(START, END, later, 0L);

    assertSame(later, bar.availableAt());
  }

  private static CandleBar bar(Instant start, Instant end, Instant availableAt, long sequence) {
    return new CandleBar(
        "MNQ-SYNTHETIC",
        Timeframe.MINUTE_1,
        start,
        end,
        availableAt,
        sequence,
        new BigDecimal("20000.00"),
        new BigDecimal("20000.50"),
        new BigDecimal("19999.75"),
        new BigDecimal("20000.25"),
        4L,
        false);
  }
}
