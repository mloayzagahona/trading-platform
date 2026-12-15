package com.melg.trading.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MarketSnapshotTest {
  private static final Instant WATERMARK = Instant.parse("2026-01-15T14:31:00Z");

  @Test
  void exposesWatermarkAndEntriesImmutably() {
    BarClosed entry = new BarClosed(baseBar());
    List<BarClosed> entries = new ArrayList<>();
    entries.add(entry);
    MarketSnapshot snapshot = new MarketSnapshot(WATERMARK, entries);

    entries.clear();

    assertEquals(WATERMARK, snapshot.watermark());
    assertEquals(List.of(entry), snapshot.entries());
  }

  @Test
  void rejectsEmptyEntries() {
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class, () -> new MarketSnapshot(WATERMARK, List.of()));

    assertTrue(failure.getMessage().contains("at least one closed bar"));
  }

  private static CandleBar baseBar() {
    Instant end = Instant.parse("2026-01-15T14:31:00Z");
    return new CandleBar(
        "MNQ-SYNTHETIC",
        Timeframe.MINUTE_1,
        end.minusSeconds(60),
        end,
        end,
        0L,
        BigDecimal.ONE,
        BigDecimal.ONE,
        BigDecimal.ONE,
        BigDecimal.ONE,
        1L,
        false);
  }
}
