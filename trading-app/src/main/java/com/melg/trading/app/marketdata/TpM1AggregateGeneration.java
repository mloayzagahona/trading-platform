package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Derives the seven higher frames from canonical TP-M1 M1 generations by converting the pinned
 * exchange calendar into D4 {@link CalendarDefinition} calendars and delegating to {@link
 * TimescaleAggregatePreparation#prepare}. The {@code SnapshotException} family surfaces unchanged:
 * access denial, readiness failure, and parity mismatch roll back inside preparation.
 */
public final class TpM1AggregateGeneration {
  private final TimescaleAggregatePreparation preparation;

  public TpM1AggregateGeneration(TimescaleAggregatePreparation preparation) {
    this.preparation = Objects.requireNonNull(preparation, "preparation");
  }

  /**
   * Converts a pinned YAML calendar into D4 definitions, mirroring the {@code CsvFixtureSnapshot}
   * fixture semantics: one {@link Day} per scheduled session whose trading segments are the
   * session's declared intervals, plus one closed-day definition per declared closure spanning the
   * full exchange-zone day, with the record digest from {@link
   * CalendarDefinition#computeDigest(String, String, ZoneId, List)}. Closed dates carry no interval
   * data in the calendar document, so the closure segment is the whole day rather than invented
   * sub-day bounds. As in the fixture path, {@code root} is the product identity the caller
   * supplies ({@code CsvFixtureSnapshot} passes the instrument root); the calendar document's
   * {@code id} is exchange-level (e.g., CME in licensed documents) and must not be reused as the
   * definition root. Retained as the pure fixture-mirror building block; aggregate generation
   * projects through {@link #hullDefinitions} instead so every evidence minute of a multi-day hull
   * resolves against a dated calendar.
   */
  static List<CalendarDefinition> definitions(YamlExchangeCalendar calendar, String root) {
    Objects.requireNonNull(calendar, "calendar");
    Objects.requireNonNull(root, "root");
    List<Day> days =
        Stream.concat(tradingDays(calendar), closedDays(calendar))
            .sorted(Comparator.comparing(Day::tradingDate))
            .toList();
    String digest =
        CalendarDefinition.computeDigest(
            root, calendar.version(), calendar.exchangeTimeZone(), days);
    return List.of(
        new CalendarDefinition(
            root, calendar.version(), digest, calendar.exchangeTimeZone(), days));
  }

  /**
   * Prepares aggregates through {@code closedThroughExclusive} over the hull starting at {@code
   * hullStartInclusive} and returns the parity digest. {@code root} is the single contract's
   * product identity (e.g., MNQ), derived by the caller from the frozen acquisition plan — never
   * the calendar document's exchange-level id. The listing scope is empty because the single
   * contract carries no additional listing scope: the frozen metadata windows already define the
   * planned range.
   */
  public String generate(
      StagedDataset staged,
      YamlExchangeCalendar calendar,
      String root,
      Instant hullStartInclusive,
      Instant closedThroughExclusive) {
    return preparation.prepare(
        staged,
        hullDefinitions(calendar, root, hullStartInclusive, closedThroughExclusive),
        Map.of(),
        closedThroughExclusive);
  }

  /**
   * Task 2.5 ruling F3: enriches the TP-M1 projection so every minute of the acquisition hull
   * resolves against a dated calendar. Closed segments are the complement of the pinned calendar's
   * session intervals within {@code [hullStartInclusive, closedThroughExclusive)}: every date the
   * hull touches yields exactly one {@link Day} whose trading segments are the frozen schedule's
   * session intervals clipped to the hull and whose closed segments tile the remainder of that
   * day's hull window — dates without a declared session become closed-only days, and a declared
   * closure needs no special case because its full-day closure falls out of the complement.
   * Authority is the frozen schedule the evidence came from; nothing is fabricated. Day boundaries
   * use exchange-zone midnights ({@code LocalDate.atStartOfDay(zone)}), so the 2026-11-01
   * repeated-hour day tiles on exact instants. {@code root} is the explicit product identity the
   * definition is keyed and digested under, so the calendar resolves beneath the contract root
   * regardless of the document's exchange-level id.
   */
  static List<CalendarDefinition> hullDefinitions(
      YamlExchangeCalendar calendar,
      String root,
      Instant hullStartInclusive,
      Instant closedThroughExclusive) {
    Objects.requireNonNull(calendar, "calendar");
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(hullStartInclusive, "hullStartInclusive");
    Objects.requireNonNull(closedThroughExclusive, "closedThroughExclusive");
    ZoneId zone = calendar.exchangeTimeZone();
    List<PlannedRange> scheduled =
        calendar.sessions().stream()
            .flatMap(session -> session.intervals().stream())
            .map(interval -> new PlannedRange(interval.open(), interval.close()))
            .filter(range ->
                range.startInclusive().isBefore(closedThroughExclusive)
                    && hullStartInclusive.isBefore(range.endExclusive()))
            .map(range ->
                new PlannedRange(
                    range.startInclusive().isBefore(hullStartInclusive)
                        ? hullStartInclusive
                        : range.startInclusive(),
                    range.endExclusive().isAfter(closedThroughExclusive)
                        ? closedThroughExclusive
                        : range.endExclusive()))
            .sorted(Comparator.comparing(PlannedRange::startInclusive))
            .toList();
    List<Day> days = new ArrayList<>();
    for (LocalDate date = hullStartInclusive.atZone(zone).toLocalDate();
        ;
        date = date.plusDays(1)) {
      Instant dayStart = date.atStartOfDay(zone).toInstant();
      if (!dayStart.isBefore(closedThroughExclusive)) break;
      Instant dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant();
      Instant windowStart = dayStart.isBefore(hullStartInclusive) ? hullStartInclusive : dayStart;
      Instant windowEnd = dayEnd.isAfter(closedThroughExclusive) ? closedThroughExclusive : dayEnd;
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
      days.add(new Day(date, List.copyOf(trading), List.copyOf(closed)));
    }
    String digest = CalendarDefinition.computeDigest(root, calendar.version(), zone, days);
    return List.of(new CalendarDefinition(root, calendar.version(), digest, zone, days));
  }

  private static Stream<Day> tradingDays(YamlExchangeCalendar calendar) {
    return calendar.sessions().stream()
        .map(session ->
            new Day(
                session.tradingDay(),
                session.intervals().stream()
                    .map(interval -> new PlannedRange(interval.open(), interval.close()))
                    .toList(),
                List.of()));
  }

  private static Stream<Day> closedDays(YamlExchangeCalendar calendar) {
    ZoneId zone = calendar.exchangeTimeZone();
    return calendar.closedDates().stream()
        .sorted()
        .map(date -> {
          Instant midnight = date.atStartOfDay(zone).toInstant();
          Instant nextMidnight = date.plusDays(1).atStartOfDay(zone).toInstant();
          return new Day(date, List.of(), List.of(new PlannedRange(midnight, nextMidnight)));
        });
  }
}
