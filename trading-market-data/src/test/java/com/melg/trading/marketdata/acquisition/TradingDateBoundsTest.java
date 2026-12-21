package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TradingDateBoundsTest {
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

  @Test
  void resolvesDstAndEarlyCloseSessionsToExactUtcEdges() {
    var calendar =
        new YamlExchangeCalendar(
            "CME",
            "2026-v1",
            NEW_YORK,
            Set.of(LocalDate.parse("2026-11-26")),
            List.of(
                session("2026-03-06", "2026-03-05T18:00:00-05:00", "2026-03-06T17:00:00-05:00"),
                session("2026-03-09", "2026-03-08T18:00:00-04:00", "2026-03-09T17:00:00-04:00"),
                session("2026-11-27", "2026-11-26T18:00:00-05:00", "2026-11-27T13:00:00-05:00")));

    var spanning =
        TradingDateBounds.resolve(
            calendar, List.of(LocalDate.parse("2026-03-06"), LocalDate.parse("2026-03-09")));
    assertEquals(Instant.parse("2026-03-05T23:00:00Z"), spanning.startInclusive());
    assertEquals(Instant.parse("2026-03-09T21:00:00Z"), spanning.endExclusive());
    assertTrue(spanning.naiveMidnightPartial());
    assertEquals(Instant.parse("2026-03-06T00:00:00Z"), spanning.naiveUtcStart());
    assertEquals(Instant.parse("2026-03-10T00:00:00Z"), spanning.naiveUtcEnd());

    var earlyClose = TradingDateBounds.resolve(calendar, List.of(LocalDate.parse("2026-11-27")));
    assertEquals(Instant.parse("2026-11-26T23:00:00Z"), earlyClose.startInclusive());
    assertEquals(Instant.parse("2026-11-27T18:00:00Z"), earlyClose.endExclusive());
    assertTrue(earlyClose.naiveMidnightPartial());
  }

  @Test
  void preservesIntradayBreakSegments() {
    var calendar =
        new YamlExchangeCalendar(
            "CME",
            "2026-v1",
            NEW_YORK,
            Set.of(),
            List.of(
                new CalendarSession(
                    LocalDate.parse("2026-11-27"),
                    List.of(
                        new TradingInterval(
                            Instant.parse("2026-11-27T14:30:00Z"),
                            Instant.parse("2026-11-27T18:00:00Z")),
                        new TradingInterval(
                            Instant.parse("2026-11-27T19:00:00Z"),
                            Instant.parse("2026-11-27T21:00:00Z"))))));
    var bounds = TradingDateBounds.resolve(calendar, List.of(LocalDate.parse("2026-11-27")));
    assertEquals(2, bounds.segments().size());
    assertEquals(Instant.parse("2026-11-27T14:30:00Z"), bounds.startInclusive());
    assertEquals(Instant.parse("2026-11-27T21:00:00Z"), bounds.endExclusive());
  }

  @Test
  void rejectsClosedOrMissingSelectedDates() {
    var calendar =
        new YamlExchangeCalendar(
            "CME",
            "2026-v1",
            NEW_YORK,
            Set.of(LocalDate.parse("2026-11-26")),
            List.of(
                session("2026-11-27", "2026-11-27T18:00:00-05:00", "2026-11-28T13:00:00-05:00")));
    assertEquals(
        AcquisitionException.Category.MD_SCHEDULE_UNKNOWN,
        assertThrows(
                AcquisitionException.class,
                () -> TradingDateBounds.resolve(calendar, List.of(LocalDate.parse("2026-11-26"))))
            .category());
    assertEquals(
        AcquisitionException.Category.MD_SCHEDULE_UNKNOWN,
        assertThrows(
                AcquisitionException.class,
                () -> TradingDateBounds.resolve(calendar, List.of(LocalDate.parse("2026-11-25"))))
            .category());
  }

  private static CalendarSession session(String tradingDay, String open, String close) {
    return new CalendarSession(
        LocalDate.parse(tradingDay),
        List.of(
            new TradingInterval(
                OffsetDateTime.parse(open).toInstant(), OffsetDateTime.parse(close).toInstant())));
  }
}
