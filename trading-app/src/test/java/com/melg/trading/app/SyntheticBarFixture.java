package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshotListener;
import com.melg.trading.core.Timeframe;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class SyntheticBarFixture {
  private static final Instant CLOSE = Instant.parse("2026-01-15T14:31:00Z");
  private static final CandleBar BAR = barClosingAt(CLOSE);

  static CandleBar barClosingAt(Instant close) {
    return new CandleBar(
        "MNQ-SYNTHETIC",
        Timeframe.MINUTE_1,
        close.minusSeconds(60),
        close,
        close,
        0L,
        new BigDecimal("20000.00"),
        new BigDecimal("20000.50"),
        new BigDecimal("19999.75"),
        new BigDecimal("20000.25"),
        4,
        false);
  }

  @Bean
  BarSource syntheticBarSource() {
    return () -> Stream.of(BAR);
  }

  @Bean
  MarketSnapshotListener verifyPublishedSnapshot() {
    return snapshot -> {
      assertEquals(CLOSE, snapshot.watermark());
      assertEquals(List.of(new BarClosed(BAR)), snapshot.entries());
    };
  }
}
