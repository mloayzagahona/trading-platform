package com.melg.trading.marketdata.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CalendarLoaderTest {
  private static final String VALID_CALENDAR =
      """
      id: XNYS
      version: 2026-01
      exchangeTimeZone: America/New_York
      closedDates:
        - 2026-01-19
      sessions:
        - tradingDay: 2026-01-15
          intervals:
            - open: 2026-01-15T09:30:00-05:00
              close: 2026-01-15T16:00:00-05:00
      """;

  @TempDir Path dir;

  @Test
  void loadsValidCalendar() throws IOException {
    YamlExchangeCalendar calendar = CalendarLoader.load(write(VALID_CALENDAR));

    assertEquals("XNYS", calendar.id());
    assertEquals("2026-01", calendar.version());
    assertEquals(ZoneId.of("America/New_York"), calendar.exchangeTimeZone());
    assertEquals(Set.of(LocalDate.of(2026, 1, 19)), calendar.closedDates());
    assertEquals(1, calendar.sessions().size());
    assertEquals(LocalDate.of(2026, 1, 15), calendar.sessions().get(0).tradingDay());
  }

  @Test
  void rejectsMissingFile() {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class, () -> CalendarLoader.load(dir.resolve("absent.yaml")));

    assertTrue(failure.diagnostic().contains("file is missing or unreadable"));
    assertEquals(dir.resolve("absent.yaml").toString(), failure.file());
  }

  @Test
  void loadPinnedAcceptsMatchingDigest() throws IOException {
    Path file = write(VALID_CALENDAR);

    YamlExchangeCalendar calendar = CalendarLoader.loadPinned(file, sha256Hex(file));

    assertEquals("XNYS", calendar.id());
    assertEquals("2026-01", calendar.version());
    assertEquals(ZoneId.of("America/New_York"), calendar.exchangeTimeZone());
    assertEquals(Set.of(LocalDate.of(2026, 1, 19)), calendar.closedDates());
    assertEquals(1, calendar.sessions().size());
    assertEquals(LocalDate.of(2026, 1, 15), calendar.sessions().get(0).tradingDay());
  }

  @Test
  void loadPinnedRejectsDigestMismatch() throws IOException {
    Path file = write(VALID_CALENDAR);

    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class, () -> CalendarLoader.loadPinned(file, "0".repeat(64)));

    assertTrue(failure.diagnostic().contains("calendar digest mismatch"));
    assertEquals(file.toString(), failure.file());
  }

  @Test
  void loadPinnedRejectsMissingFile() {
    assertThrows(
        IOException.class,
        () -> CalendarLoader.loadPinned(dir.resolve("absent.yaml"), "0".repeat(64)));
  }

  @Test
  void rejectsEmptyDocument() throws IOException {
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CalendarLoader.load(write("")));

    assertTrue(failure.diagnostic().contains("No content to map"));
  }

  @Test
  void rejectsMissingId() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> CalendarLoader.load(write(VALID_CALENDAR.replace("id: XNYS", ""))));

    assertTrue(failure.diagnostic().contains("calendar requires id"));
  }

  @Test
  void rejectsMissingVersion() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> CalendarLoader.load(write(VALID_CALENDAR.replace("version: 2026-01", ""))));

    assertTrue(failure.diagnostic().contains("calendar requires version"));
  }

  @Test
  void rejectsInvalidTimeZone() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                CalendarLoader.load(
                    write(VALID_CALENDAR.replace("America/New_York", "Mars/Olympus"))));

    assertTrue(failure.diagnostic().contains("invalid exchangeTimeZone"));
  }

  @Test
  void rejectsDuplicateClosedDates() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                CalendarLoader.load(
                    write(
                        """
                        id: XNYS
                        version: 2026-01
                        exchangeTimeZone: America/New_York
                        closedDates:
                          - 2026-01-19
                          - 2026-01-19
                        sessions:
                          - tradingDay: 2026-01-15
                            intervals:
                              - open: 2026-01-15T09:30:00-05:00
                                close: 2026-01-15T16:00:00-05:00
                        """)));

    assertTrue(failure.diagnostic().contains("duplicate closed date"));
  }

  @Test
  void rejectsSessionWithoutIntervals() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                CalendarLoader.load(
                    write(
                        """
                        id: XNYS
                        version: 2026-01
                        exchangeTimeZone: America/New_York
                        sessions:
                          - tradingDay: 2026-01-15
                        """)));

    assertTrue(failure.diagnostic().contains("missing trading interval rules"));
  }

  @Test
  void rejectsIntervalWithoutOffset() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                CalendarLoader.load(
                    write(
                        VALID_CALENDAR.replace(
                            "open: 2026-01-15T09:30:00-05:00", "open: 2026-01-15T09:30:00"))));

    assertTrue(failure.diagnostic().contains("must be offset-bearing"));
  }

  @Test
  void rejectsOverlappingIntervalsWithinASession() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                CalendarLoader.load(
                    write(
                        """
                        id: XNYS
                        version: 2026-01
                        exchangeTimeZone: America/New_York
                        sessions:
                          - tradingDay: 2026-01-15
                            intervals:
                              - open: 2026-01-15T09:30:00-05:00
                                close: 2026-01-15T12:00:00-05:00
                              - open: 2026-01-15T11:00:00-05:00
                                close: 2026-01-15T16:00:00-05:00
                        """)));

    assertTrue(failure.diagnostic().contains("overlapping trading intervals"));
  }

  @Test
  void rejectsDuplicateTradingDays() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                CalendarLoader.load(
                    write(
                        """
                        id: XNYS
                        version: 2026-01
                        exchangeTimeZone: America/New_York
                        sessions:
                          - tradingDay: 2026-01-15
                            intervals:
                              - open: 2026-01-15T09:30:00-05:00
                                close: 2026-01-15T16:00:00-05:00
                          - tradingDay: 2026-01-15
                            intervals:
                              - open: 2026-01-15T18:00:00-05:00
                                close: 2026-01-16T09:00:00-05:00
                        """)));

    assertTrue(failure.diagnostic().contains("duplicate trading day"));
  }

  @Test
  void rejectsUnknownProperties() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> CalendarLoader.load(write(VALID_CALENDAR + "unexpected: value\n")));

    assertTrue(failure.diagnostic().contains("Unrecognized property"));
  }

  @Test
  void rejectsSessionThatIsAlsoClosed() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                CalendarLoader.load(
                    write(
                        """
                        id: XNYS
                        version: 2026-01
                        exchangeTimeZone: America/New_York
                        closedDates:
                          - 2026-01-15
                        sessions:
                          - tradingDay: 2026-01-15
                            intervals:
                              - open: 2026-01-15T09:30:00-05:00
                                close: 2026-01-15T16:00:00-05:00
                        """)));

    assertTrue(failure.diagnostic().contains("contradicts itself"));
  }

  @Test
  void exposesScheduledTradingMinutesForLoadedSessions() throws IOException {
    YamlExchangeCalendar calendar = CalendarLoader.load(write(VALID_CALENDAR));

    // 09:30 New York on 2026-01-15 is 14:30 UTC (EST, -05:00).
    assertTrue(calendar.isTradingMinute(Instant.parse("2026-01-15T14:30:00Z")));
    assertTrue(calendar.isTradingMinute(Instant.parse("2026-01-15T20:59:00Z")));
    assertTrue(!calendar.isTradingMinute(Instant.parse("2026-01-15T21:00:00Z")));
    assertTrue(!calendar.isTradingMinute(Instant.parse("2026-01-15T14:29:00Z")));
  }

  private Path write(String content) throws IOException {
    Path file = dir.resolve("calendar.yaml");
    Files.writeString(file, content);
    return file;
  }

  private static String sha256Hex(Path file) throws IOException {
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }
}
