package com.melg.trading.marketdata.calendar;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import tools.jackson.dataformat.yaml.YAMLMapper;

/** Loads and validates a versioned exchange calendar from YAML. */
public final class CalendarLoader {
  // Jackson 3 defaults to ignoring unknown properties; the documents demand strictness.
  private static final YAMLMapper MAPPER =
      YAMLMapper.builder()
          .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .build();

  private CalendarLoader() {}

  /**
   * Reads the calendar file, rejecting unreadable files, missing id or version, invalid timezones
   * or dates, duplicate closed dates, and sessions with missing or invalid interval rules.
   */
  public static YamlExchangeCalendar load(Path file) {
    Objects.requireNonNull(file, "file");
    if (!Files.isReadable(file)) {
      throw new MarketDataInputException(file.toString(), null, "file is missing or unreadable");
    }
    try {
      return parse(file, Files.readAllBytes(file));
    } catch (IOException e) {
      throw new MarketDataInputException(file.toString(), null, "file is missing or unreadable");
    }
  }

  /** Loads exactly the calendar bytes pinned by the approved acquisition scope. */
  public static YamlExchangeCalendar loadPinned(Path file, String expectedDigest)
      throws IOException {
    byte[] bytes = Files.readAllBytes(file);
    try {
      String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
      if (!actual.equals(expectedDigest)) {
        throw new MarketDataInputException(file.toString(), null, "calendar digest mismatch");
      }
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
    return parse(file, bytes);
  }

  private static YamlExchangeCalendar parse(Path file, byte[] bytes) {
    CalendarDocument document;
    try {
      document = MAPPER.readValue(bytes, CalendarDocument.class);
    } catch (RuntimeException e) {
      throw new MarketDataInputException(file.toString(), null, describe(e));
    }
    if (document == null) {
      throw new MarketDataInputException(file.toString(), null, "calendar document is empty");
    }
    requireNonBlank(document.id(), "calendar requires id", file);
    requireNonBlank(document.version(), "calendar requires version", file);
    ZoneId zone = parseZone(document.exchangeTimeZone(), file);
    Set<LocalDate> closedDates = parseClosedDates(document.closedDates(), file);
    List<CalendarSession> sessions = parseSessions(document.sessions(), file);
    try {
      return new YamlExchangeCalendar(
          document.id(), document.version(), zone, closedDates, sessions);
    } catch (IllegalArgumentException e) {
      throw new MarketDataInputException(file.toString(), null, e.getMessage());
    }
  }

  private static ZoneId parseZone(String value, Path file) {
    requireNonBlank(value, "calendar requires exchangeTimeZone", file);
    try {
      return ZoneId.of(value);
    } catch (RuntimeException e) {
      throw new MarketDataInputException(
          file.toString(), null, "invalid exchangeTimeZone: " + value);
    }
  }

  private static Set<LocalDate> parseClosedDates(List<String> closedDates, Path file) {
    if (closedDates == null) {
      return Set.of();
    }
    Set<LocalDate> parsed = new HashSet<>();
    for (String value : closedDates) {
      LocalDate date = parseDate(value, file);
      if (!parsed.add(date)) {
        throw new MarketDataInputException(
            file.toString(), null, "duplicate closed date: " + value);
      }
    }
    return Set.copyOf(parsed);
  }

  private static List<CalendarSession> parseSessions(List<SessionDocument> sessions, Path file) {
    if (sessions == null || sessions.isEmpty()) {
      throw new MarketDataInputException(
          file.toString(), null, "calendar requires at least one dated session");
    }
    List<CalendarSession> parsed = new ArrayList<>();
    for (SessionDocument session : sessions) {
      parsed.add(parseSession(session, file));
    }
    return List.copyOf(parsed);
  }

  private static CalendarSession parseSession(SessionDocument session, Path file) {
    if (session == null || session.tradingDay() == null || session.tradingDay().isBlank()) {
      throw new MarketDataInputException(file.toString(), null, "session requires tradingDay");
    }
    if (session.intervals() == null || session.intervals().isEmpty()) {
      throw new MarketDataInputException(
          file.toString(),
          null,
          "session " + session.tradingDay() + " is missing trading interval rules");
    }
    List<TradingInterval> intervals = new ArrayList<>();
    for (IntervalDocument interval : session.intervals()) {
      intervals.add(parseInterval(interval, file));
    }
    LocalDate tradingDay;
    try {
      tradingDay = LocalDate.parse(session.tradingDay());
    } catch (RuntimeException e) {
      throw new MarketDataInputException(
          file.toString(), null, "invalid tradingDay: " + session.tradingDay());
    }
    try {
      return new CalendarSession(tradingDay, intervals);
    } catch (IllegalArgumentException e) {
      throw new MarketDataInputException(file.toString(), null, e.getMessage());
    }
  }

  private static TradingInterval parseInterval(IntervalDocument interval, Path file) {
    if (interval == null) {
      throw new MarketDataInputException(file.toString(), null, "trading interval is empty");
    }
    return new TradingInterval(
        parseOffsetDateTime(interval.open(), "open", file),
        parseOffsetDateTime(interval.close(), "close", file));
  }

  private static Instant parseOffsetDateTime(String value, String field, Path file) {
    requireNonBlank(value, "trading interval requires " + field, file);
    try {
      // OffsetDateTime.parse rejects values without an explicit UTC offset.
      return OffsetDateTime.parse(value).toInstant();
    } catch (RuntimeException e) {
      throw new MarketDataInputException(
          file.toString(), null, "trading interval " + field + " must be offset-bearing: " + value);
    }
  }

  private static LocalDate parseDate(String value, Path file) {
    requireNonBlank(value, "closedDates entries require a date", file);
    try {
      return LocalDate.parse(value);
    } catch (RuntimeException e) {
      throw new MarketDataInputException(file.toString(), null, "invalid closed date: " + value);
    }
  }

  private static void requireNonBlank(String value, String reason, Path file) {
    if (value == null || value.isBlank()) {
      throw new MarketDataInputException(file.toString(), null, reason);
    }
  }

  private static String describe(RuntimeException e) {
    String message = e.getMessage();
    return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
  }

  /** One dated session of the calendar document. */
  @JsonIgnoreProperties(ignoreUnknown = false)
  record SessionDocument(String tradingDay, List<IntervalDocument> intervals) {}

  /** One explicit offset-bearing trading interval of a session. */
  @JsonIgnoreProperties(ignoreUnknown = false)
  record IntervalDocument(String open, String close) {}

  /** The calendar YAML document. */
  @JsonIgnoreProperties(ignoreUnknown = false)
  record CalendarDocument(
      String id,
      String version,
      String exchangeTimeZone,
      List<String> closedDates,
      List<SessionDocument> sessions) {}
}
