package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.aggregation.SessionBarAggregator;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.CalendarSession;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class TpM1WarmupPreflightTest {
  private static final String CONTRACT = "MNQ-WARMUP-SYNTHETIC";
  private static final String DIGEST =
      "ac9e882845d17349a83c0f03c97a51104f0aa40c0766197b8c6f42ecc8cdda19";
  private static final LocalDate REQUESTED = LocalDate.parse("2026-10-01");
  private static final LocalDate EARLIEST = LocalDate.parse("2026-09-28");
  private static final LocalDate CLOSED_EVALUATION_REQUEST = LocalDate.parse("2026-11-01");
  private static final Instant OPEN = Instant.parse("2026-09-24T22:00:00Z");
  private static final Instant CLOSE = Instant.parse("2026-10-30T21:00:00Z");
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TempDir Path temp;
  private Path calendarFile;

  @BeforeEach
  void copySyntheticCalendar() throws Exception {
    calendarFile = temp.resolve("synthetic-calendar.yaml");
    try (var source = getClass().getResourceAsStream("/warmup/synthetic-calendar.yaml")) {
      Files.copy(source, calendarFile);
    }
  }

  @Test
  void extendsToSeptember28UsingThePinnedSplitGridAndDstReopen() throws Exception {
    List<CandleBar> history = exactP3Bars();
    Path output = write(DIGEST, EARLIEST, history, "ready");
    assertEquals(temp.resolve("ready/warmup-readiness.json"), output);
    byte[] bytes = Files.readAllBytes(output);
    JsonNode log = JSON.readTree(bytes);

    assertEquals(1, log.get("schemaVersion").asInt());
    assertEquals(CONTRACT, log.get("contractId").asString());
    assertEquals("TTFM_2027_POC_FIXED_H4_M15", log.get("profileId").asString());
    assertEquals("0.7", log.get("profileVersion").asString());
    assertEquals("synthetic-warmup-v1", log.get("calendarVersion").asString());
    assertEquals(DIGEST, log.get("calendarDigest").asString());
    assertEquals("2026-10-01", log.get("requestedWarmupStart").asString());
    assertEquals("2026-09-28", log.get("selectedWarmupStart").asString());
    assertEquals("2026-09-27T22:00:00Z", log.get("selectedWarmupOpen").asString());
    assertEquals("2026-09-27T18:00:00-04:00", log.get("selectedWarmupOpenNewYork").asString());
    assertEquals("2026-11-02", log.get("evaluationStartDate").asString());
    assertEquals("2026-11-01T23:00:00Z", log.get("evaluationBoundary").asString());
    assertEquals("2026-11-01T18:00:00-05:00", log.get("evaluationBoundaryNewYork").asString());
    assertEquals("READY", log.get("status").asString());
    assertEquals(3, log.get("extendedSessions").asInt());
    assertCounts(log, "DAILY_BIAS_POI", 25, 25, 25);
    assertCounts(log, "M1_SESSION_COVERAGE", 34450, 34450, 34450);
    assertCounts(log, "M15_CONTEXT", 22, 87, 87);
    assertCounts(log, "H4_WICK_ALIGNMENT", 5, 5, 5);
    assertCounts(log, "H1_EQ_INVALIDATION", 1, 573, 573);
    assertCounts(log, "H4_OBJECTIVE", 20, 125, 20);
    assertArrayEquals(
        bytes, Files.readAllBytes(write(DIGEST, EARLIEST, history.reversed(), "ready-again")));
  }

  @Test
  void doesNotOfferAnyEarlierSessionsEvenWithTheirBars() throws Exception {
    JsonNode log = read(write(DIGEST, REQUESTED, exactP3Bars(), "authorized-october-only"));

    assertEquals("NOT_READY", log.get("status").asString());
    assertEquals("2026-10-01", log.get("selectedWarmupStart").asString());
    assertEquals(0, log.get("extendedSessions").asInt());
    assertCounts(log, "DAILY_BIAS_POI", 25, 22, 22);
    assertCounts(log, "M1_SESSION_COVERAGE", 30310, 30310, 30310);
    assertCounts(log, "H1_EQ_INVALIDATION", 1, 504, 504);
  }

  @Test
  void emptyHistoryStillWritesTheCalendarPlan() throws Exception {
    JsonNode log = read(write(DIGEST, EARLIEST, List.of(), "calendar-only"));

    assertEquals("NOT_READY", log.get("status").asString());
    assertEquals("2026-09-28", log.get("selectedWarmupStart").asString());
    assertCounts(log, "DAILY_BIAS_POI", 25, 25, 0);
    assertCounts(log, "M1_SESSION_COVERAGE", 34450, 34450, 0);
    assertCounts(log, "H4_OBJECTIVE", 20, 125, 0);
  }

  @Test
  void rejectsTheWrongPinBeforeWritingAReport() {
    assertThrows(
        MarketDataInputException.class,
        () -> write("0".repeat(64), EARLIEST, List.of(), "bad-pin"));
    assertFalse(Files.exists(temp.resolve("bad-pin")));
  }

  private Path write(String digest, LocalDate earliest, List<CandleBar> bars, String directory)
      throws Exception {
    return TpM1WarmupPreflight.write(
        new TpM1WarmupPreflight.Request(
            calendarFile,
            digest,
            CONTRACT,
            earliest,
            REQUESTED,
            CLOSED_EVALUATION_REQUEST,
            bars,
            temp.resolve(directory)));
  }

  private List<CandleBar> exactP3Bars() throws Exception {
    var calendar = CalendarLoader.loadPinned(calendarFile, DIGEST);
    var aggregator =
        new SessionBarAggregator(
            calendar,
            List.of(Timeframe.MINUTE_15, Timeframe.HOUR_1, Timeframe.HOUR_4, Timeframe.DAY_1),
            new ReplayRange(OPEN, CLOSE));
    var result = new ArrayList<CandleBar>();
    long sequence = 0;
    for (var session :
        calendar.sessions().stream()
            .sorted(Comparator.comparing(CalendarSession::tradingDay))
            .toList()) {
      for (Instant start : session.tradingMinutes()) {
        if (start.isBefore(CLOSE)) {
          Instant end = start.plusSeconds(60);
          result.addAll(
              aggregator.accept(
                  new CandleBar(
                      CONTRACT,
                      Timeframe.MINUTE_1,
                      start,
                      end,
                      end,
                      sequence++,
                      BigDecimal.ONE,
                      BigDecimal.ONE,
                      BigDecimal.ONE,
                      BigDecimal.ONE,
                      1,
                      false)));
        }
      }
    }
    aggregator.finish();
    assertEquals(39001, result.size());
    return List.copyOf(result);
  }

  private static JsonNode read(Path path) throws Exception {
    return JSON.readTree(Files.readAllBytes(path));
  }

  private static void assertCounts(
      JsonNode log, String name, int required, int scheduled, int verified) {
    for (JsonNode dependency : log.get("dependencies")) {
      if (name.equals(dependency.get("name").asString())) {
        assertEquals(required, dependency.get("requiredBars").asInt(), name);
        assertEquals(scheduled, dependency.get("scheduledBars").asInt(), name);
        assertEquals(verified, dependency.get("verifiedBars").asInt(), name);
        assertEquals(verified >= required, dependency.get("ready").asBoolean(), name);
        return;
      }
    }
    throw new AssertionError("Missing dependency: " + name);
  }
}
