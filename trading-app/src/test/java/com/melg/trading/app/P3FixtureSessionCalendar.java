package com.melg.trading.app;

import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Optional;

/** Test adapter exposing the YAML calendar sessions through the core session calendar view. */
final class P3FixtureSessionCalendar implements TradingSessionCalendar {
  private final YamlExchangeCalendar yaml;

  P3FixtureSessionCalendar(Path calendarFile) {
    this.yaml = CalendarLoader.load(calendarFile);
  }

  @Override
  public ZoneId zone() {
    return yaml.exchangeTimeZone();
  }

  @Override
  public Optional<SessionWindow> sessionFor(Instant instant) {
    return yaml.sessionFor(instant).map(P3FixtureSessionCalendar::window);
  }

  @Override
  public Optional<SessionWindow> nextSessionAfter(Instant instant) {
    return yaml.sessions().stream()
        .map(P3FixtureSessionCalendar::window)
        .filter(window -> window.start().isAfter(instant))
        .min(Comparator.comparing(SessionWindow::start));
  }

  private static SessionWindow window(CalendarSession session) {
    var interval = session.intervals().getFirst();
    return new SessionWindow(interval.open(), interval.close());
  }
}
