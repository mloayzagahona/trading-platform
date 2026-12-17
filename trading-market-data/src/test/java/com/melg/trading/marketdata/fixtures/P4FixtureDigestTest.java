package com.melg.trading.marketdata.fixtures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.CandleBar;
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
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Verifies the committed MNQ-P4-SYNTHETIC-v1 fixture digests and target-session overrides. */
class P4FixtureDigestTest {
  private static final Path FIXTURE =
      Path.of("../data/synthetic/p4-replay").toAbsolutePath().normalize();
  private static final Path P3_FIXTURE =
      Path.of("../data/synthetic/p3-ttfm").toAbsolutePath().normalize();

  @Test
  void frozenDigestsMatchCommittedFilesAndP3FixtureIsUnchanged() throws Exception {
    Map<String, String> expected = new LinkedHashMap<>();
    for (String line : Files.readAllLines(FIXTURE.resolve("digests.sha256"))) {
      if (!line.isBlank()) {
        String[] parts = line.split("\\s+");
        expected.put(parts[1], parts[0]);
      }
    }
    for (var entry : expected.entrySet()) {
      String actual =
          HexFormat.of()
              .formatHex(
                  MessageDigest.getInstance("SHA-256")
                      .digest(Files.readAllBytes(FIXTURE.resolve(entry.getKey()))));
      assertEquals(entry.getValue(), actual, entry.getKey());
    }
    assertTrue(
        expected
            .keySet()
            .containsAll(
                java.util.Set.of(
                    "calendar.yaml", "instruments.yaml", "bars.csv", "bars-mirror.csv")));
    // P3 digest file itself is committed and unchanged relative to its recorded identities.
    for (String line : Files.readAllLines(P3_FIXTURE.resolve("digests.sha256"))) {
      if (line.isBlank()) {
        continue;
      }
      String[] parts = line.split("\\s+");
      String actual =
          HexFormat.of()
              .formatHex(
                  MessageDigest.getInstance("SHA-256")
                      .digest(Files.readAllBytes(P3_FIXTURE.resolve(parts[1]))));
      assertEquals(parts[0], actual, "P3 " + parts[1]);
    }
  }

  @Test
  void calendarRevisionMetadataAndTargetOverridesMatchDocumentation() {
    YamlExchangeCalendar calendar = CalendarLoader.load(FIXTURE.resolve("calendar.yaml"));
    assertEquals("MNQ-P4-SYNTHETIC-v1", calendar.id());
    assertEquals("MNQ-P4-SYNTHETIC-v1", calendar.version());
    var metadata = InstrumentMetadataLoader.load(FIXTURE.resolve("instruments.yaml"));
    assertEquals(new BigDecimal("0.25"), metadata.requireContract("MNQ-SYNTHETIC").tickSize());
    assertEquals(new BigDecimal("2.00"), metadata.requireContract("MNQ-SYNTHETIC").pointValue());

    Map<Instant, CandleBar> bars = new LinkedHashMap<>();
    var source =
        new CsvBarSource(FIXTURE.resolve("bars.csv"), "MNQ-SYNTHETIC", new BigDecimal("0.25"));
    try (var stream = source.open()) {
      stream.forEach(bar -> bars.put(bar.end(), bar));
    }
    CandleBar override = bars.get(Instant.parse("2026-03-09T14:01:00Z"));
    assertDecimal("21499.00", override.open());
    assertDecimal("21500.50", override.high());
    assertDecimal("21499.00", override.low());
    assertDecimal("21499.25", override.close());
    CandleBar exitBar = bars.get(Instant.parse("2026-03-09T14:02:00Z"));
    assertDecimal("21499.00", exitBar.open());
    assertDecimal("21499.00", exitBar.close());
    CandleBar signalBar = bars.get(Instant.parse("2026-03-09T14:00:00Z"));
    assertDecimal("21499.50", signalBar.high());

    Map<Instant, CandleBar> mirror = new LinkedHashMap<>();
    var mirrorSource =
        new CsvBarSource(
            FIXTURE.resolve("bars-mirror.csv"), "MNQ-SYNTHETIC", new BigDecimal("0.25"));
    try (var stream = mirrorSource.open()) {
      stream.forEach(bar -> mirror.put(bar.end(), bar));
    }
    CandleBar mirrored = mirror.get(Instant.parse("2026-03-09T14:01:00Z"));
    assertDecimal("21499.50", mirrored.low());
    assertDecimal("21501.00", mirrored.high());
  }

  private static void assertDecimal(String expected, BigDecimal actual) {
    assertEquals(0, new BigDecimal(expected).compareTo(actual), expected + " vs " + actual);
  }
}
