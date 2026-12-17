package com.melg.trading.app;

import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;

/** Production adapter exposing YAML sessions through the core strategy calendar contract. */
final class YamlTradingSessionCalendar implements TradingSessionCalendar {
  private final YamlExchangeCalendar yaml;

  YamlTradingSessionCalendar(YamlExchangeCalendar yaml) {
    this.yaml = Objects.requireNonNull(yaml, "yaml");
  }

  @Override
  public ZoneId zone() {
    return yaml.exchangeTimeZone();
  }

  @Override
  public Optional<SessionWindow> sessionFor(Instant instant) {
    return yaml.sessionFor(instant).map(YamlTradingSessionCalendar::window);
  }

  @Override
  public Optional<SessionWindow> nextSessionAfter(Instant instant) {
    return yaml.sessions().stream()
        .map(YamlTradingSessionCalendar::window)
        .filter(window -> window.start().isAfter(instant))
        .min(Comparator.comparing(SessionWindow::start));
  }

  private static SessionWindow window(CalendarSession session) {
    Instant start =
        session.intervals().stream()
            .map(TradingInterval::open)
            .min(Comparator.naturalOrder())
            .orElseThrow(() -> new IllegalArgumentException("session requires an interval"));
    Instant end =
        session.intervals().stream()
            .map(TradingInterval::close)
            .max(Comparator.naturalOrder())
            .orElseThrow(() -> new IllegalArgumentException("session requires an interval"));
    return new SessionWindow(start, end);
  }
}
