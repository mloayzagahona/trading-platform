package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.stream.Stream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

@Configuration(proxyBeanMethods = false)
class SyntheticBarFixture {
  private static final Instant CLOSE = Instant.parse("2026-01-15T14:31:00Z");
  private static final CandleBar BAR = barClosingAt(CLOSE);

  static CandleBar barClosingAt(Instant close) {
    return new CandleBar(
        "MNQ-SYNTHETIC",
        close.minusSeconds(60),
        close,
        close,
        new BigDecimal("20000.00"),
        new BigDecimal("20000.50"),
        new BigDecimal("19999.75"),
        new BigDecimal("20000.25"),
        4);
  }

  @Bean
  BarSource syntheticBarSource() {
    return () -> Stream.of(BAR);
  }

  @EventListener
  void verifyPublishedBar(BarClosed event) {
    assertEquals(BAR, event.bar());
    assertEquals(CLOSE, event.closedAt());
  }
}
