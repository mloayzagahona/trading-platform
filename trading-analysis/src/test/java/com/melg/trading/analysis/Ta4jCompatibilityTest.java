package com.melg.trading.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;

class Ta4jCompatibilityTest {

  @Test
  void computesTheTwoBarMovingAverageWithDecimalPrices() {
    BarSeries series = new BaseBarSeriesBuilder().withName("compatibility").build();
    Instant firstClose = Instant.parse("2026-01-15T14:31:00Z");
    addFlatBar(series, firstClose, "20000.00");
    addFlatBar(series, firstClose.plusSeconds(60), "20000.25");

    var average = new SMAIndicator(new ClosePriceIndicator(series), 2);

    assertEquals(0, new BigDecimal("20000.125").compareTo(average.getValue(1).bigDecimalValue()));
  }

  private static void addFlatBar(BarSeries series, Instant end, String price) {
    series
        .barBuilder()
        .timePeriod(Duration.ofMinutes(1))
        .endTime(end)
        .openPrice(price)
        .highPrice(price)
        .lowPrice(price)
        .closePrice(price)
        .volume(1)
        .add();
  }
}
