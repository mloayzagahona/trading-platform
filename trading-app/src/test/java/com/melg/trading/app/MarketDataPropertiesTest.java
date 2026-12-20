package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class MarketDataPropertiesTest {
  private static final String PREFIX = "trading.market-data.";
  private static final Map<String, Object> VALID =
      Map.of(
          PREFIX + "start", "2026-01-15T14:30:00Z",
          PREFIX + "end", "2026-01-15T21:00:00Z",
          PREFIX + "csv-path", "/data/bars.csv",
          PREFIX + "instrument-metadata-path", "/data/instruments.yaml",
          PREFIX + "calendar-path", "/data/calendar.yaml",
          PREFIX + "contract-id", "MNQ-SYNTHETIC",
          PREFIX + "timeframes", List.of("1m"),
          PREFIX + "calendar-revision", "2026-01",
          PREFIX + "results-directory", "/data/results");

  @Test
  void bindsValidConfiguration() {
    MarketDataProperties properties = bind(VALID);

    assertEquals(Instant.parse("2026-01-15T14:30:00Z"), properties.startInstant());
    assertEquals(Instant.parse("2026-01-15T21:00:00Z"), properties.endInstant());
    assertEquals("/data/bars.csv", properties.csvPath());
    assertEquals("MNQ-SYNTHETIC", properties.contractId());
    assertEquals("/data/results", properties.resultsDirectory());
  }

  @Test
  void effectiveConfigurationNormalizesEquivalentInstants() {
    Map<String, Object> equivalent = new HashMap<>(VALID);
    equivalent.put(PREFIX + "start", "2026-01-15T09:30:00-05:00");

    assertEquals(bind(VALID).effectiveConfiguration(), bind(equivalent).effectiveConfiguration());
  }

  @Test
  void rejectsMissingStart() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.remove(PREFIX + "start");

    assertStructuredPropertyFailure("trading.market-data.start", properties);
  }

  @Test
  void rejectsStartWithoutOffset() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.put(PREFIX + "start", "2026-01-15T14:30:00");

    assertStructuredPropertyFailure("trading.market-data.start", properties);
  }

  @Test
  void rejectsStartNotMinuteAligned() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.put(PREFIX + "start", "2026-01-15T14:30:30Z");

    assertStructuredPropertyFailure("trading.market-data.start", properties);
  }

  @Test
  void rejectsStartNotBeforeEnd() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.put(PREFIX + "start", "2026-01-15T21:00:00Z");

    assertStructuredPropertyFailure("trading.market-data.start", properties);
  }

  @Test
  void rejectsMissingCsvPath() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.remove(PREFIX + "csv-path");

    assertDiagnosticContains("market-data requires csvPath", properties);
  }

  @Test
  void rejectsBlankContractId() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.put(PREFIX + "contract-id", "  ");

    assertDiagnosticContains("market-data requires contractId", properties);
  }

  @Test
  void rejectsMissingCalendarRevision() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.remove(PREFIX + "calendar-revision");

    assertDiagnosticContains("market-data requires calendarRevision", properties);
  }

  @Test
  void rejectsMissingResultsDirectory() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.remove(PREFIX + "results-directory");

    assertDiagnosticContains("market-data requires resultsDirectory", properties);
  }

  @Test
  void rejectsEmptyTimeframes() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.put(PREFIX + "timeframes", List.of());

    assertDiagnosticContains("at least one timeframe", properties);
  }

  @Test
  void rejectsUnknownTimeframeLabel() {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.put(PREFIX + "timeframes", List.of("7m"));

    assertStructuredPropertyFailure("trading.market-data.timeframes", properties);
  }

  @ParameterizedTest
  @ValueSource(strings = {"30m", "1w"})
  void rejectsTimeframesUnsupportedByP1(String timeframe) {
    Map<String, Object> properties = new HashMap<>(VALID);
    properties.put(PREFIX + "timeframes", List.of(timeframe));

    assertStructuredPropertyFailure("trading.market-data.timeframes", properties);
  }

  private static MarketDataProperties bind(Map<String, Object> properties) {
    return Binder.get(environment(properties))
        .bindOrCreate(MarketDataProperties.PREFIX, MarketDataProperties.class);
  }

  private static void assertDiagnosticContains(String expected, Map<String, Object> properties) {
    Exception failure =
        assertThrows(Exception.class, () -> bind(properties), "expected binding to fail");
    assertTrue(
        diagnostic(failure).contains(expected),
        "expected diagnostic to contain '" + expected + "' but was: " + diagnostic(failure));
  }

  private static void assertStructuredPropertyFailure(
      String property, Map<String, Object> properties) {
    Exception failure =
        assertThrows(Exception.class, () -> bind(properties), "expected binding to fail");
    String message = diagnostic(failure);
    assertTrue(message.contains("property=" + property), message);
    assertTrue(message.contains("reason="), message);
  }

  private static String diagnostic(Throwable failure) {
    StringBuilder message = new StringBuilder();
    for (Throwable current = failure; current != null; current = current.getCause()) {
      if (current.getMessage() != null) {
        message.append(current.getMessage()).append(" | ");
      }
    }
    return message.toString();
  }

  private static StandardEnvironment environment(Map<String, Object> properties) {
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources().addLast(new MapPropertySource("test", properties));
    return environment;
  }
}
