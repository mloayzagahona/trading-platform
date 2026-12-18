package com.melg.trading.marketdata.fixtures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.aggregation.SessionBarAggregator;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.csv.CsvBarReader;
import com.melg.trading.marketdata.csv.CsvBarSource;
import com.melg.trading.marketdata.instruments.InstrumentMetadataLoader;
import com.melg.trading.marketdata.instruments.InstrumentMetadataSet;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Verifies the committed synthetic fixtures under {@code data/synthetic}: every fixture loads
 * through the production loaders and readers, and each scenario demonstrates its calendar behavior.
 * The packaged-CLI offline replay of the valid-session fixture is the CI acceptance check; this
 * test keeps the fixtures honest at unit level.
 */
class CommittedFixtureTest {
  private static final BigDecimal TICK_SIZE = new BigDecimal("0.25");

  @ParameterizedTest
  @CsvSource({
    "valid-session, 390",
    "holiday-closures, 780",
    "dst-transition, 780",
    "truncated-session, 210",
    "overnight-trading, 510"
  })
  void loadsEveryCommittedFixture(String scenario, int expectedRows) {
    Path fixture = fixturesRoot().resolve(scenario);

    YamlExchangeCalendar calendar = CalendarLoader.load(fixture.resolve("calendar.yaml"));
    assertEquals("2026-01", calendar.version());
    assertEquals(ZoneId.of("America/New_York"), calendar.exchangeTimeZone());

    InstrumentMetadataSet metadata =
        InstrumentMetadataLoader.load(fixture.resolve("instruments.yaml"));
    assertEquals(TICK_SIZE, metadata.requireContract("MNQ-SYNTHETIC").tickSize());

    assertEquals(expectedRows, CsvBarReader.readAll(fixture.resolve("bars.csv"), TICK_SIZE).size());
  }

  @Test
  void holidayFixtureRaisesNoGapErrorsOnTheClosedDate() {
    YamlExchangeCalendar calendar = loadCalendar("holiday-closures");

    assertFalse(calendar.isTradingMinute(Instant.parse("2026-01-19T14:30:00Z")));
    assertTrue(calendar.isTradingMinute(Instant.parse("2026-01-16T14:30:00Z")));
    assertTrue(calendar.isTradingMinute(Instant.parse("2026-01-20T14:30:00Z")));
  }

  @Test
  void holidaySpanningFixtureReplaysWithoutMissingMinuteOrGapErrors() {
    // Committed synthetic fixture (data/synthetic/holiday-closures, introduced with P1):
    // two 390-minute sessions separated by the 2026-01-19 closed date.
    Path fixture = fixturesRoot().resolve("holiday-closures");
    YamlExchangeCalendar calendar = CalendarLoader.load(fixture.resolve("calendar.yaml"));
    Instant rangeStart = Instant.parse("2026-01-16T14:30:00Z");
    Instant rangeEnd = Instant.parse("2026-01-20T21:00:00Z");
    SessionBarAggregator aggregation =
        new SessionBarAggregator(
            calendar, List.of(Timeframe.MINUTE_1), new ReplayRange(rangeStart, rangeEnd));
    var published = new ArrayList<CandleBar>();
    try (var bars =
        new CsvBarSource(fixture.resolve("bars.csv"), "MNQ-SYNTHETIC", TICK_SIZE).open()) {
      for (var bar : bars.toList()) {
        published.addAll(aggregation.accept(bar));
      }
    }
    aggregation.finish();

    assertEquals(780, published.size());
    assertTrue(published.stream().noneMatch(CandleBar::truncated), "unexpected truncated bar");
    Instant firstSessionCutoff = Instant.parse("2026-01-17T00:00:00Z");
    var firstSession =
        published.stream().filter(bar -> bar.start().isBefore(firstSessionCutoff)).toList();
    var secondSession =
        published.stream().filter(bar -> !bar.start().isBefore(firstSessionCutoff)).toList();
    assertEquals(390, firstSession.size());
    assertEquals(390, secondSession.size());
    assertEquals(Instant.parse("2026-01-16T14:30:00Z"), firstSession.getFirst().start());
    assertEquals(Instant.parse("2026-01-16T21:00:00Z"), firstSession.getLast().end());
    assertEquals(Instant.parse("2026-01-20T14:30:00Z"), secondSession.getFirst().start());
    assertEquals(Instant.parse("2026-01-20T21:00:00Z"), secondSession.getLast().end());
    for (var session : List.of(firstSession, secondSession)) {
      for (int index = 0; index < session.size(); index++) {
        CandleBar bar = session.get(index);
        assertEquals(60, bar.end().getEpochSecond() - bar.start().getEpochSecond());
        if (index > 0) {
          assertEquals(session.get(index - 1).end(), bar.start(), "unexpected gap marker");
        }
      }
    }
  }

  @Test
  void dstFixtureShiftsSessionUtcOffsetsAcrossTheTransition() {
    YamlExchangeCalendar calendar = loadCalendar("dst-transition");

    // The pre-transition session opens at 14:30Z (09:30 EST); the post-transition session
    // opens an hour earlier in UTC at 13:30Z (09:30 EDT).
    assertFalse(calendar.isTradingMinute(Instant.parse("2026-03-06T14:29:00Z")));
    assertTrue(calendar.isTradingMinute(Instant.parse("2026-03-06T14:30:00Z")));
    assertFalse(calendar.isTradingMinute(Instant.parse("2026-03-06T21:00:00Z")));
    assertFalse(calendar.isTradingMinute(Instant.parse("2026-03-09T13:29:00Z")));
    assertTrue(calendar.isTradingMinute(Instant.parse("2026-03-09T13:30:00Z")));
    assertFalse(calendar.isTradingMinute(Instant.parse("2026-03-09T20:00:00Z")));
  }

  @Test
  void truncatedSessionFixtureEndsTheDayEarly() {
    YamlExchangeCalendar calendar = loadCalendar("truncated-session");

    assertTrue(calendar.isTradingMinute(Instant.parse("2026-11-27T17:59:00Z")));
    assertFalse(calendar.isTradingMinute(Instant.parse("2026-11-27T18:00:00Z")));
    assertFalse(calendar.isTradingMinute(Instant.parse("2026-11-26T14:30:00Z")));
  }

  @Test
  void overnightFixtureIncludesTheOvernightPortionOfTheSession() {
    YamlExchangeCalendar calendar = loadCalendar("overnight-trading");

    assertTrue(calendar.isTradingMinute(Instant.parse("2026-01-15T23:30:00Z")));
    assertFalse(calendar.isTradingMinute(Instant.parse("2026-01-16T02:00:00Z")));
    assertTrue(calendar.isTradingMinute(Instant.parse("2026-01-16T14:30:00Z")));
  }

  @Test
  void validSessionFixtureReplaysEndToEndWithoutGaps() {
    Path fixture = fixturesRoot().resolve("valid-session");
    YamlExchangeCalendar calendar = CalendarLoader.load(fixture.resolve("calendar.yaml"));
    SessionBarAggregator aggregation =
        new SessionBarAggregator(
            calendar,
            List.of(Timeframe.MINUTE_1),
            new ReplayRange(
                Instant.parse("2026-01-15T14:30:00Z"), Instant.parse("2026-01-15T21:00:00Z")));
    int closedBars = 0;
    try (var bars =
        new CsvBarSource(fixture.resolve("bars.csv"), "MNQ-SYNTHETIC", TICK_SIZE).open()) {
      for (var bar : bars.toList()) {
        closedBars += aggregation.accept(bar).size();
      }
    }
    aggregation.finish();

    assertEquals(390, closedBars);
  }

  private static YamlExchangeCalendar loadCalendar(String scenario) {
    return CalendarLoader.load(fixturesRoot().resolve(scenario).resolve("calendar.yaml"));
  }

  private static Path fixturesRoot() {
    Path directory = Path.of("").toAbsolutePath();
    for (int depth = 0; directory != null && depth < 5; depth++) {
      Path candidate = directory.resolve("data/synthetic");
      if (Files.isDirectory(candidate)) {
        return candidate;
      }
      directory = directory.getParent();
    }
    throw new IllegalStateException(
        "data/synthetic fixtures not found from " + Path.of("").toAbsolutePath());
  }
}
