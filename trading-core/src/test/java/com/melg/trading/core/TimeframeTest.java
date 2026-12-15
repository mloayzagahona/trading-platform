package com.melg.trading.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TimeframeTest {
  @ParameterizedTest
  @CsvSource({
    "1m, MINUTE_1",
    "5m, MINUTE_5",
    "15m, MINUTE_15",
    "1h, HOUR_1",
    "4h, HOUR_4",
    "1d, DAY_1"
  })
  void resolvesSupportedLabels(String label, Timeframe expected) {
    assertEquals(expected, Timeframe.fromLabel(label));
    assertEquals(label, expected.label());
  }

  @Test
  void rejectsUnsupportedLabels() {
    IllegalArgumentException failure =
        assertThrows(IllegalArgumentException.class, () -> Timeframe.fromLabel("2m"));

    assertTrue(failure.getMessage().contains("Unsupported timeframe: 2m"));
  }
}
