package com.melg.trading.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ReplayRangeTest {
  @Test
  void rejectsStartNotMinuteAligned() {
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new ReplayRange(
                    Instant.parse("2026-01-15T14:30:30Z"), Instant.parse("2026-01-15T15:00:00Z")));

    assertTrue(failure.getMessage().contains("minute-aligned"));
  }

  @Test
  void rejectsEndNotMinuteAligned() {
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new ReplayRange(
                    Instant.parse("2026-01-15T14:30:00Z"), Instant.parse("2026-01-15T15:00:01Z")));

    assertTrue(failure.getMessage().contains("minute-aligned"));
  }

  @Test
  void rejectsStartNotBeforeEnd() {
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new ReplayRange(
                    Instant.parse("2026-01-15T15:00:00Z"), Instant.parse("2026-01-15T15:00:00Z")));

    assertTrue(failure.getMessage().contains("start must precede end"));
  }

  @Test
  void acceptsMinuteAlignedOrderedBounds() {
    Instant start = Instant.parse("2026-01-15T14:30:00Z");
    Instant end = Instant.parse("2026-01-15T15:00:00Z");

    ReplayRange range = new ReplayRange(start, end);

    assertEquals(start, range.start());
    assertEquals(end, range.end());
  }
}
