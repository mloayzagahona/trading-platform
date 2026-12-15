package com.melg.trading.marketdata.calendar;

import com.melg.trading.core.ExchangeCalendar;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * YAML-backed exchange calendar: declared exchange timezone, dated sessions with explicit
 * offset-bearing trading intervals, and explicit closed dates. DST transitions and closures are
 * data, not rules.
 */
public final class YamlExchangeCalendar implements ExchangeCalendar {
  private final String id;
  private final String version;
  private final ZoneId exchangeTimeZone;
  private final Set<LocalDate> closedDates;
  private final List<CalendarSession> sessions;

  public YamlExchangeCalendar(
      String id,
      String version,
      ZoneId exchangeTimeZone,
      Set<LocalDate> closedDates,
      List<CalendarSession> sessions) {
    this.id = Objects.requireNonNull(id, "id");
    this.version = Objects.requireNonNull(version, "version");
    this.exchangeTimeZone = Objects.requireNonNull(exchangeTimeZone, "exchangeTimeZone");
    this.closedDates = Set.copyOf(closedDates);
    this.sessions = List.copyOf(sessions);
    if (id.isBlank()) {
      throw new IllegalArgumentException("Calendar requires id");
    }
    if (version.isBlank()) {
      throw new IllegalArgumentException("Calendar requires version");
    }
    if (sessions.isEmpty()) {
      throw new IllegalArgumentException("Calendar requires at least one dated session");
    }
    Set<LocalDate> seenTradingDays = new HashSet<>();
    for (CalendarSession session : sessions) {
      if (!seenTradingDays.add(session.tradingDay())) {
        throw new IllegalArgumentException(
            "Calendar has duplicate trading day: " + session.tradingDay());
      }
      if (closedDates.contains(session.tradingDay())) {
        throw new IllegalArgumentException(
            "Calendar contradicts itself: trading day "
                + session.tradingDay()
                + " is both scheduled and closed");
      }
    }
  }

  @Override
  public String id() {
    return id;
  }

  @Override
  public String version() {
    return version;
  }

  /** Returns the calendar's authoritative exchange timezone. */
  public ZoneId exchangeTimeZone() {
    return exchangeTimeZone;
  }

  /** Returns the explicitly closed dates. */
  public Set<LocalDate> closedDates() {
    return closedDates;
  }

  /** Returns the dated sessions in declaration order. */
  public List<CalendarSession> sessions() {
    return sessions;
  }

  @Override
  public boolean isTradingMinute(Instant minute) {
    return sessionFor(minute).isPresent();
  }

  /** Returns the dated session whose scheduled intervals contain the given minute. */
  public Optional<CalendarSession> sessionFor(Instant minute) {
    return sessions.stream()
        .filter(session ->
            session.intervals().stream()
                .anyMatch(interval ->
                    !minute.isBefore(interval.open()) && minute.isBefore(interval.close())))
        .findFirst();
  }
}
