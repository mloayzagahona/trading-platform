package com.melg.trading.marketdata.fixtures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.aggregation.SessionBarAggregator;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.csv.CsvBarSource;
import com.melg.trading.marketdata.instruments.InstrumentMetadataLoader;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Verifies the P3 MNQ-P3-SYNTHETIC-v1 fixture digests and documented checkpoints. */
class P3FixtureDigestTest {
  private static final Path FIXTURE =
      Path.of("../data/synthetic/p3-ttfm").toAbsolutePath().normalize();

  @Test
  void frozenDigestsMatchCommittedFiles() throws Exception {
    Map<String, String> expected = new LinkedHashMap<>();
    for (String line : Files.readAllLines(FIXTURE.resolve("digests.sha256"))) {
      if (line.isBlank()) {
        continue;
      }
      String[] parts = line.split("\\s+");
      expected.put(parts[1], parts[0]);
    }
    for (var entry : expected.entrySet()) {
      String actual =
          HexFormat.of()
              .formatHex(
                  MessageDigest.getInstance("SHA-256")
                      .digest(Files.readAllBytes(FIXTURE.resolve(entry.getKey()))));
      assertEquals(entry.getValue(), actual, entry.getKey());
    }
    assertTrue(expected.containsKey("calendar.yaml"));
    assertTrue(expected.containsKey("instruments.yaml"));
    assertTrue(expected.containsKey("bars.csv"));
    assertTrue(expected.containsKey("bars-mirror.csv"));
  }

  @Test
  void generatedBarsReproduceDocumentedCheckpointsAndEarlyClose() {
    YamlExchangeCalendar calendar = CalendarLoader.load(FIXTURE.resolve("calendar.yaml"));
    assertEquals("MNQ-P3-SYNTHETIC-v1", calendar.id());
    assertEquals("MNQ-P3-SYNTHETIC-v1", calendar.version());
    var metadata = InstrumentMetadataLoader.load(FIXTURE.resolve("instruments.yaml"));
    assertEquals(new BigDecimal("0.25"), metadata.requireContract("MNQ-SYNTHETIC").tickSize());

    var aggregator =
        new SessionBarAggregator(
            calendar,
            List.of(
                Timeframe.MINUTE_1,
                Timeframe.MINUTE_15,
                Timeframe.HOUR_1,
                Timeframe.HOUR_4,
                Timeframe.DAY_1),
            new ReplayRange(
                Instant.parse("2026-02-01T23:00:00Z"), Instant.parse("2026-03-10T17:00:00Z")));
    var source =
        new CsvBarSource(FIXTURE.resolve("bars.csv"), "MNQ-SYNTHETIC", new BigDecimal("0.25"));
    Map<String, CandleBar> byKey = new LinkedHashMap<>();
    long m1Count = 0;
    Instant lastM1End = null;
    try (var bars = source.open()) {
      var iterator = bars.iterator();
      while (iterator.hasNext()) {
        CandleBar base = iterator.next();
        m1Count++;
        lastM1End = base.end();
        for (CandleBar closed : aggregator.accept(base)) {
          byKey.put(closed.timeframe().label() + "@" + closed.end(), closed);
        }
      }
    }
    aggregator.finish();
    assertEquals(35_640, m1Count);
    assertEquals(Instant.parse("2026-03-10T17:00:00Z"), lastM1End);

    CandleBar march6Daily = byKey.get("1d@2026-03-06T22:00:00Z");
    assertDecimal("21490", march6Daily.open());
    assertDecimal("21504", march6Daily.high());
    assertDecimal("21474", march6Daily.low());
    assertDecimal("21499.25", march6Daily.close());

    CandleBar sweepM15 = byKey.get("15m@2026-03-09T13:30:00Z");
    assertDecimal("21498", sweepM15.low());
    assertDecimal("21498.25", sweepM15.close());
    CandleBar confirmM15 = byKey.get("15m@2026-03-09T13:45:00Z");
    assertDecimal("21499.50", confirmM15.high());
    assertDecimal("21499.25", confirmM15.close());
    CandleBar pivotM15 = byKey.get("15m@2026-03-09T09:30:00Z");
    assertDecimal("21498.25", pivotM15.low());

    CandleBar h4 = byKey.get("4h@2026-03-09T14:00:00Z");
    assertDecimal("21499", h4.open());
    assertDecimal("21499.50", h4.high());
    assertDecimal("21498", h4.low());
    assertDecimal("21499.50", h4.close());
    CandleBar previousH4 = byKey.get("4h@2026-03-09T10:00:00Z");
    assertDecimal("21500.25", previousH4.high());

    CandleBar earlyCloseDaily = byKey.get("1d@2026-03-10T17:00:00Z");
    assertDecimal("21499", earlyCloseDaily.open());
    assertDecimal("21499", earlyCloseDaily.close());
    assertEquals(Instant.parse("2026-03-10T17:00:00Z"), earlyCloseDaily.end());

    // The mirrored fixture reflects prices about 21500.
    var mirror =
        new CsvBarSource(
            FIXTURE.resolve("bars-mirror.csv"), "MNQ-SYNTHETIC", new BigDecimal("0.25"));
    try (var bars = mirror.open()) {
      Map<Instant, CandleBar> map = new LinkedHashMap<>();
      bars.forEach(bar -> map.put(bar.end(), bar));
      assertDecimal("21496", map.get(Instant.parse("2026-03-06T21:40:00Z")).low());
      assertDecimal("21501", map.get(Instant.parse("2026-03-06T21:40:00Z")).high());
    }
  }

  private static void assertDecimal(String expected, BigDecimal actual) {
    assertEquals(0, new BigDecimal(expected).compareTo(actual), expected + " vs " + actual);
  }
}
