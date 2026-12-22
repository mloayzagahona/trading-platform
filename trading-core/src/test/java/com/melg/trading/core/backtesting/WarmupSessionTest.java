package com.melg.trading.core.backtesting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WarmupSessionTest {
  private static final LocalDate TRADING_DATE = LocalDate.parse("2026-11-02");
  private static final SessionWindow EARLY = window("2026-11-01T23:00:00Z", "2026-11-02T01:00:00Z");
  private static final SessionWindow LATE = window("2026-11-02T02:00:00Z", "2026-11-02T04:30:00Z");

  @Test
  void countsOnlyScheduledMinutesAcrossTheSplitAndExposesIntervalsInOrder() {
    var intervals = new ArrayList<>(List.of(LATE, EARLY));
    var session = new WarmupSession(TRADING_DATE, intervals);
    intervals.clear();

    assertEquals(Instant.parse("2026-11-01T23:00:00Z"), session.firstOpen());
    assertEquals(270, session.scheduledMinutes());
    assertEquals(List.of(EARLY, LATE), session.intervals());
    assertThrows(UnsupportedOperationException.class, () -> session.intervals().clear());
  }

  @Test
  void acceptsAdjacentIntervals() {
    var next = window("2026-11-02T01:00:00Z", "2026-11-02T01:01:00Z");
    var session = new WarmupSession(TRADING_DATE, List.of(EARLY, next));

    assertEquals(121, session.scheduledMinutes());
  }

  @Test
  void rejectsOverlappingIntervalsEvenWhenSuppliedOutOfOrder() {
    var overlap = window("2026-11-02T00:59:00Z", "2026-11-02T02:00:00Z");

    assertThrows(
        IllegalArgumentException.class,
        () -> new WarmupSession(TRADING_DATE, List.of(overlap, EARLY)));
  }

  @ParameterizedTest
  @CsvSource({
    "2026-11-01T23:00:01Z, 2026-11-02T01:00:00Z",
    "2026-11-01T23:00:00Z, 2026-11-02T01:00:00.000000001Z"
  })
  void rejectsEndpointsOffTheMinuteBoundary(String start, String end) {
    var offMinute = window(start, end);

    assertThrows(
        IllegalArgumentException.class, () -> new WarmupSession(TRADING_DATE, List.of(offMinute)));
  }

  @Test
  void rejectsMissingDateOrIntervals() {
    assertThrows(NullPointerException.class, () -> new WarmupSession(null, List.of(EARLY)));
    assertThrows(NullPointerException.class, () -> new WarmupSession(TRADING_DATE, null));
    assertThrows(
        NullPointerException.class,
        () -> new WarmupSession(TRADING_DATE, Collections.singletonList(null)));
    assertThrows(IllegalArgumentException.class, () -> new WarmupSession(TRADING_DATE, List.of()));
  }

  private static SessionWindow window(String start, String end) {
    return new SessionWindow(Instant.parse(start), Instant.parse(end));
  }
}
