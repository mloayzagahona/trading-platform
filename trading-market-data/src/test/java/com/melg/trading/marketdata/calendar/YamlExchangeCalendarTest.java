package com.melg.trading.marketdata.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class YamlExchangeCalendarTest {
  private static final LocalDate DAY = LocalDate.of(2026, 1, 15);

  @Test
  void resolvesTheSessionThatContainsAMinute() {
    YamlExchangeCalendar calendar =
        new YamlExchangeCalendar(
            "XNYS", "2026-01", ZoneId.of("America/New_York"), Set.of(), List.of(session()));

    assertEquals(DAY, calendar.sessionFor(instant("14:30")).orElseThrow().tradingDay());
    assertEquals(DAY, calendar.sessionFor(instant("20:59")).orElseThrow().tradingDay());
    assertTrue(calendar.sessionFor(instant("21:00")).isEmpty());
    assertTrue(calendar.sessionFor(instant("14:29")).isEmpty());
  }

  @Test
  void rejectsBlankId() {
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new YamlExchangeCalendar(
                    " ", "2026-01", ZoneId.of("America/New_York"), Set.of(), List.of(session())));

    assertTrue(failure.getMessage().contains("requires id"));
  }

  @Test
  void rejectsBlankVersion() {
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new YamlExchangeCalendar(
                    "XNYS", "", ZoneId.of("America/New_York"), Set.of(), List.of(session())));

    assertTrue(failure.getMessage().contains("requires version"));
  }

  @Test
  void rejectsEmptySessions() {
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new YamlExchangeCalendar(
                    "XNYS", "2026-01", ZoneId.of("America/New_York"), Set.of(), List.of()));

    assertTrue(failure.getMessage().contains("at least one dated session"));
  }

  @Test
  void rejectsSessionAlsoDeclaredClosed() {
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new YamlExchangeCalendar(
                    "XNYS",
                    "2026-01",
                    ZoneId.of("America/New_York"),
                    Set.of(DAY),
                    List.of(session())));

    assertTrue(failure.getMessage().contains("contradicts itself"));
  }

  @Test
  void rejectsDuplicateTradingDays() {
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new YamlExchangeCalendar(
                    "XNYS",
                    "2026-01",
                    ZoneId.of("America/New_York"),
                    Set.of(),
                    List.of(session(), session())));

    assertTrue(failure.getMessage().contains("duplicate trading day"));
  }

  @Test
  void enumeratesEveryScheduledMinuteIncludingBreakGaps() {
    // A session with a scheduled break: trading minutes run to the break and resume after it;
    // break minutes are not scheduled trading.
    YamlExchangeCalendar calendar =
        new YamlExchangeCalendar(
            "XNYS",
            "2026-01",
            ZoneId.of("America/New_York"),
            Set.of(),
            List.of(
                new CalendarSession(
                    DAY, List.of(interval("14:30", "18:00"), interval("19:00", "21:00")))));

    List<Instant> minutes = calendar.sessions().get(0).tradingMinutes();

    assertEquals(instant("14:30"), minutes.get(0));
    assertEquals(instant("20:59"), minutes.get(minutes.size() - 1));
    assertEquals(330, minutes.size());
    // The break (18:00-19:00) is not scheduled trading.
    assertTrue(!calendar.isTradingMinute(instant("18:30")));
    assertTrue(calendar.isTradingMinute(instant("17:59")));
    assertTrue(calendar.isTradingMinute(instant("19:00")));
  }

  @Test
  void fallBackRepeatedLocalTimesStayDistinct() {
    // On the 2026-11-01 fall-back the local hour 01:00-02:00 repeats. The calendar carries
    // explicit offsets, so the two occurrences map to distinct UTC instants and both remain
    // scheduled trading.
    Instant firstOccurrence = Instant.parse("2026-11-01T05:00:00Z"); // 01:00 EDT (-04:00)
    Instant secondOccurrence = Instant.parse("2026-11-01T06:00:00Z"); // 01:00 EST (-05:00)
    YamlExchangeCalendar calendar =
        new YamlExchangeCalendar(
            "XNYS",
            "2026-11",
            ZoneId.of("America/New_York"),
            Set.of(),
            List.of(
                new CalendarSession(
                    LocalDate.of(2026, 11, 1),
                    List.of(
                        new TradingInterval(firstOccurrence, firstOccurrence.plusSeconds(3600)),
                        new TradingInterval(
                            secondOccurrence, secondOccurrence.plusSeconds(3600))))));

    assertTrue(firstOccurrence.isBefore(secondOccurrence));
    assertTrue(calendar.isTradingMinute(firstOccurrence));
    assertTrue(calendar.isTradingMinute(secondOccurrence));
    // The repeated local hour maps to two distinct UTC instants, each covered exactly once.
    assertTrue(!calendar.isTradingMinute(firstOccurrence.minusSeconds(60)));
    assertTrue(!calendar.isTradingMinute(secondOccurrence.plusSeconds(3600)));
  }

  @Test
  void earlyCloseSessionSchedulesOnlyItsDeclaredMinutes() {
    // An early close is data: the session simply declares a shorter interval, and every minute
    // it declares is scheduled trading (no gap error for the missing afternoon minutes).
    YamlExchangeCalendar calendar =
        new YamlExchangeCalendar(
            "XNYS",
            "2026-01",
            ZoneId.of("America/New_York"),
            Set.of(),
            List.of(
                new CalendarSession(
                    DAY, List.of(new TradingInterval(instant("14:30"), instant("17:00"))))));

    assertTrue(calendar.isTradingMinute(instant("16:59")));
    assertTrue(!calendar.isTradingMinute(instant("17:00")));
    assertEquals(150, calendar.sessions().get(0).tradingMinutes().size());
  }

  @Test
  void closedDatesAreImmutable() {
    YamlExchangeCalendar calendar =
        new YamlExchangeCalendar(
            "XNYS", "2026-01", ZoneId.of("America/New_York"), Set.of(DAY), List.of(otherSession()));

    Set<LocalDate> closed = calendar.closedDates();

    assertThrows(UnsupportedOperationException.class, () -> closed.add(LocalDate.of(2026, 2, 16)));
    assertEquals(Set.of(DAY), calendar.closedDates());
  }

  private static CalendarSession session() {
    return new CalendarSession(DAY, List.of(interval("14:30", "21:00")));
  }

  private static CalendarSession otherSession() {
    return new CalendarSession(LocalDate.of(2026, 1, 16), List.of(interval("14:30", "21:00")));
  }

  private static TradingInterval interval(String open, String close) {
    return new TradingInterval(instant(open), instant(close));
  }

  private static Instant instant(String hhmm) {
    String[] parts = hhmm.split(":");
    return DAY.atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .plusSeconds(Long.parseLong(parts[0]) * 3600 + Long.parseLong(parts[1]) * 60);
  }
}
