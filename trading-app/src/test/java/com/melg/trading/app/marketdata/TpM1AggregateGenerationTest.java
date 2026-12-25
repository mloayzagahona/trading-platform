package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Pins the pinned-calendar conversion that feeds TP-M1 aggregate generation. */
class TpM1AggregateGenerationTest {

  @TempDir private Path directory;

  /**
   * Synthetic November 2026 shape: an EDT session before the 2026-11-01 fallback, a session
   * straddling the switch (open 01:00 EDT, close 03:00 EST), EST sessions after it, and a
   * Thanksgiving-shaped closure. Invented data only; no licensed payloads. The document id is
   * exchange-level (CME), mirroring licensed calendar documents — the product root is supplied
   * explicitly by the caller and must never be derived from the document id.
   */
  private static final String SYNTHETIC_CALENDAR =
      """
      id: CME
      version: synthetic-november-2026-v1
      exchangeTimeZone: America/New_York
      closedDates: ["2026-11-26"]
      sessions:
        - {tradingDay: "2026-10-30", intervals: [{open: "2026-10-30T09:00:00-04:00", close: "2026-10-30T09:05:00-04:00"}]}
        - {tradingDay: "2026-11-01", intervals: [{open: "2026-11-01T01:00:00-04:00", close: "2026-11-01T03:00:00-05:00"}]}
        - {tradingDay: "2026-11-02", intervals: [{open: "2026-11-02T09:00:00-05:00", close: "2026-11-02T09:05:00-05:00"}]}
        - {tradingDay: "2026-11-25", intervals: [{open: "2026-11-25T09:00:00-05:00", close: "2026-11-25T09:05:00-05:00"}]}
        - {tradingDay: "2026-11-27", intervals: [{open: "2026-11-27T09:00:00-05:00", close: "2026-11-27T09:05:00-05:00"}]}
      """;

  @Test
  void calendarDefinitionsMatchPinnedSessions() throws IOException {
    Path file = directory.resolve("synthetic-november-2026.yaml");
    Files.writeString(file, SYNTHETIC_CALENDAR);
    YamlExchangeCalendar calendar =
        CalendarLoader.loadPinned(file, TpM1SyntheticFixtures.sha256Hex(file));

    List<CalendarDefinition> definitions =
        TpM1AggregateGeneration.definitions(calendar, TpM1SyntheticFixtures.ROOT);

    assertEquals(1, definitions.size());
    CalendarDefinition definition = definitions.getFirst();
    assertEquals(TpM1SyntheticFixtures.ROOT, definition.root());
    assertEquals(calendar.version(), definition.version());
    assertEquals(calendar.exchangeTimeZone(), definition.zone());

    Map<LocalDate, Day> daysByDate =
        definition.days().stream().collect(Collectors.toMap(Day::tradingDate, day -> day));
    assertEquals(calendar.sessions().size() + calendar.closedDates().size(), daysByDate.size());

    for (CalendarSession session : calendar.sessions()) {
      Day day = daysByDate.get(session.tradingDay());
      assertNotNull(day, "missing trading day " + session.tradingDay());
      assertEquals(
          session.intervals().stream()
              .map(interval -> new PlannedRange(interval.open(), interval.close()))
              .toList(),
          day.tradingSegments());
      assertEquals(List.of(), day.closedSegments());
    }
    for (LocalDate closed : calendar.closedDates()) {
      Day day = daysByDate.get(closed);
      assertNotNull(day, "missing closed day " + closed);
      assertEquals(List.of(), day.tradingSegments());
      Instant midnight = closed.atStartOfDay(calendar.exchangeTimeZone()).toInstant();
      Instant nextMidnight =
          closed.plusDays(1).atStartOfDay(calendar.exchangeTimeZone()).toInstant();
      assertEquals(List.of(new PlannedRange(midnight, nextMidnight)), day.closedSegments());
    }

    List<Day> expectedDays = expectedDays(calendar);
    assertEquals(expectedDays, definition.days());
    assertEquals(
        CalendarDefinition.computeDigest(
            TpM1SyntheticFixtures.ROOT,
            calendar.version(),
            calendar.exchangeTimeZone(),
            expectedDays),
        definition.digest());
    assertEquals(definition.digest(), definition.computedDigest());
  }

  /**
   * Geometry-drift catcher for the task 2.5 F3 ruling: over an explicit hull spanning the
   * 2026-11-01 fallback, the enrichment must emit exactly one {@link Day} per hull date, tile every
   * date-and-hull intersection with trading-plus-closed segments (no gap, no overlap, no unmapped
   * minute), derive closures purely as the complement of the frozen schedule's sessions, and keep
   * the computed day-list digest. Expectations are rebuilt from the loaded calendar alone — never
   * from production output.
   */
  @Test
  void hullEnrichmentCompletesCalendarWithoutFabrication() throws IOException {
    Path file = directory.resolve("hull-enrichment.yaml");
    Files.writeString(file, SYNTHETIC_CALENDAR);
    YamlExchangeCalendar calendar =
        CalendarLoader.loadPinned(file, TpM1SyntheticFixtures.sha256Hex(file));
    ZoneId zone = calendar.exchangeTimeZone();
    // The hull clips the leading session mid-interval and ends at the midnight after the
    // declared 2026-11-26 closure, so the trailing 2026-11-27 session falls outside the hull
    // while the closed date itself stays interior.
    Instant hullStart = OffsetDateTime.parse("2026-10-30T09:02:00-04:00").toInstant();
    Instant hullEnd = OffsetDateTime.parse("2026-11-27T00:00:00-05:00").toInstant();

    List<CalendarDefinition> definitions =
        TpM1AggregateGeneration.hullDefinitions(
            calendar, TpM1SyntheticFixtures.ROOT, hullStart, hullEnd);

    assertEquals(1, definitions.size());
    CalendarDefinition definition = definitions.getFirst();
    assertEquals(TpM1SyntheticFixtures.ROOT, definition.root());
    assertEquals(calendar.version(), definition.version());
    assertEquals(zone, definition.zone());

    // Every date touched by the hull yields exactly one Day, ordered by date.
    List<LocalDate> hullDates = new ArrayList<>();
    for (LocalDate date = hullStart.atZone(zone).toLocalDate(); ; date = date.plusDays(1)) {
      if (!date.atStartOfDay(zone).toInstant().isBefore(hullEnd)) break;
      hullDates.add(date);
    }
    assertEquals(hullDates, definition.days().stream().map(Day::tradingDate).toList());

    // Sessions clipped to the hull: the sole authority for trading coverage. Global selection
    // (not trading-day filtering) keeps cross-midnight intervals attributed to the window they
    // actually occupy.
    List<PlannedRange> scheduled =
        calendar.sessions().stream()
            .flatMap(session -> session.intervals().stream())
            .map(interval -> new PlannedRange(interval.open(), interval.close()))
            .filter(range ->
                range.startInclusive().isBefore(hullEnd)
                    && hullStart.isBefore(range.endExclusive()))
            .map(range ->
                new PlannedRange(
                    range.startInclusive().isBefore(hullStart) ? hullStart : range.startInclusive(),
                    range.endExclusive().isAfter(hullEnd) ? hullEnd : range.endExclusive()))
            .sorted(Comparator.comparing(PlannedRange::startInclusive))
            .toList();

    // Rebuild the expected day list independently: per date, the trading segments are the
    // scheduled ranges intersecting the day-and-hull window; the closed segments tile the
    // remainder of that window in order.
    List<Day> expectedDays = new ArrayList<>();
    Map<LocalDate, PlannedRange> windowsByDate = new HashMap<>();
    for (LocalDate date : hullDates) {
      Instant dayStart = date.atStartOfDay(zone).toInstant();
      Instant dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant();
      Instant windowStart = dayStart.isBefore(hullStart) ? hullStart : dayStart;
      Instant windowEnd = dayEnd.isAfter(hullEnd) ? hullEnd : dayEnd;
      windowsByDate.put(date, new PlannedRange(windowStart, windowEnd));
      List<PlannedRange> trading = new ArrayList<>();
      List<PlannedRange> closed = new ArrayList<>();
      Instant open = windowStart;
      for (PlannedRange range : scheduled) {
        if (!range.startInclusive().isBefore(windowEnd)
            || !windowStart.isBefore(range.endExclusive())) {
          continue;
        }
        Instant start =
            range.startInclusive().isBefore(windowStart) ? windowStart : range.startInclusive();
        Instant end = range.endExclusive().isAfter(windowEnd) ? windowEnd : range.endExclusive();
        if (start.isAfter(open)) closed.add(new PlannedRange(open, start));
        trading.add(new PlannedRange(start, end));
        if (end.isAfter(open)) open = end;
      }
      if (open.isBefore(windowEnd)) closed.add(new PlannedRange(open, windowEnd));
      expectedDays.add(new Day(date, List.copyOf(trading), List.copyOf(closed)));
    }
    assertEquals(expectedDays, definition.days());

    // Ruling bullets, asserted explicitly for diagnosability.
    Map<LocalDate, Day> daysByDate =
        definition.days().stream().collect(Collectors.toMap(Day::tradingDate, day -> day));
    boolean sawMixedDay = false;
    for (LocalDate date : hullDates) {
      Day day = daysByDate.get(date);
      assertNotNull(day, "missing hull day " + date);
      PlannedRange window = windowsByDate.get(date);
      // Identity: trading and closed segments tile the day-and-hull window exactly — sorted,
      // contiguous, disjoint, reaching both window edges (no unmapped minute anywhere).
      List<PlannedRange> tiled = new ArrayList<>(day.tradingSegments());
      tiled.addAll(day.closedSegments());
      tiled.sort(Comparator.comparing(PlannedRange::startInclusive));
      Instant cursor = window.startInclusive();
      for (PlannedRange segment : tiled) {
        assertEquals(cursor, segment.startInclusive(), "tiling gap or overlap on " + date);
        cursor = segment.endExclusive();
      }
      assertEquals(window.endExclusive(), cursor, "tiling must reach the window end on " + date);
      if (day.tradingSegments().isEmpty()) {
        // Non-session hull dates (weekends, inter-session gaps, declared closures) stay
        // closed-only over the full window.
        assertEquals(List.of(window), day.closedSegments(), "closed-only day " + date);
      } else {
        assertFalse(day.closedSegments().isEmpty(), "mixed day needs derived closure " + date);
        sawMixedDay = true;
      }
    }
    assertTrue(sawMixedDay, "the hull must contain mixed session days");

    // Spot pins on the interesting geometry: the fallback-spanning session survives intact
    // across the repeated hour, the leading session clips to the hull start, and the declared
    // closure yields no trading coverage without any special-casing.
    Day dstDay = daysByDate.get(LocalDate.parse("2026-11-01"));
    assertEquals(
        List.of(
            new PlannedRange(
                OffsetDateTime.parse("2026-11-01T01:00:00-04:00").toInstant(),
                OffsetDateTime.parse("2026-11-01T03:00:00-05:00").toInstant())),
        dstDay.tradingSegments(),
        "the fallback-spanning session stays intact across the repeated hour");
    Day clipped = daysByDate.get(LocalDate.parse("2026-10-30"));
    assertEquals(
        List.of(
            new PlannedRange(
                hullStart, OffsetDateTime.parse("2026-10-30T09:05:00-04:00").toInstant())),
        clipped.tradingSegments(),
        "the leading session clips to the hull start");
    Day declaredClosure = daysByDate.get(LocalDate.parse("2026-11-26"));
    assertEquals(List.of(), declaredClosure.tradingSegments());

    // Digest parity: recomputed independently from the rebuilt day list, never hardcoded.
    assertEquals(
        CalendarDefinition.computeDigest(
            TpM1SyntheticFixtures.ROOT, calendar.version(), zone, expectedDays),
        definition.digest());
    assertEquals(definition.digest(), definition.computedDigest());
  }

  /** Rebuilds the expected day list from the loaded calendar independently of the converter. */
  private static List<Day> expectedDays(YamlExchangeCalendar calendar) {
    Stream<Day> tradingDays =
        calendar.sessions().stream()
            .map(session ->
                new Day(
                    session.tradingDay(),
                    session.intervals().stream()
                        .map(interval -> new PlannedRange(interval.open(), interval.close()))
                        .toList(),
                    List.of()));
    Stream<Day> closedDays =
        calendar.closedDates().stream()
            .sorted()
            .map(date -> {
              Instant midnight = date.atStartOfDay(calendar.exchangeTimeZone()).toInstant();
              Instant nextMidnight =
                  date.plusDays(1).atStartOfDay(calendar.exchangeTimeZone()).toInstant();
              return new Day(date, List.of(), List.of(new PlannedRange(midnight, nextMidnight)));
            });
    return Stream.concat(tradingDays, closedDays)
        .sorted(Comparator.comparing(Day::tradingDate))
        .toList();
  }
}
