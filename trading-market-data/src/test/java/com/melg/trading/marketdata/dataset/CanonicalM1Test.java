package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CanonicalM1Test {
  private static final String ROOT = "ES";
  private static final String VENUE = "CME";
  private static final String TICKER = "ES";
  private static final String CONTRACT = "ESM1";
  private static final String GENERATION = "gen-001";

  @TempDir Path base;

  /* ---------- fixtures ---------- */

  private static MarketDataMetadata metadata(
      Instant start, Instant end, List<Instant> closures, List<Instant> noTrades) {
    List<MarketDataMetadata.NoTradeEvidence> evidence = new ArrayList<>();
    for (Instant m : closures) {
      evidence.add(
          new MarketDataMetadata.NoTradeEvidence(
              CONTRACT,
              m,
              MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
              "session close"));
    }
    for (Instant m : noTrades) {
      evidence.add(
          new MarketDataMetadata.NoTradeEvidence(
              CONTRACT, m, MarketDataMetadata.NoTradeEvidence.Kind.NO_TRADE, "proven no trade"));
    }
    return new MarketDataMetadata(
        "synthetic-fixture-1",
        List.of(
            new MarketDataMetadata.ContractTick(
                ROOT, VENUE, TICKER, CONTRACT, new BigDecimal("0.25"))),
        List.of(new MarketDataMetadata.CoverageWindow(CONTRACT, start, end)),
        new MarketDataMetadata.ScheduleVersion("2026.12", start, end),
        evidence,
        Map.of("rawEvidence", "sha256-of-raw-fixture"),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  private static final String SCHEDULE_HASH = "0123456789abcdef".repeat(4); // 64-hex
  private static final String SCHEDULE_HASH_TAMPERED =
      "ffffffffffffffff".repeat(4); // 64-hex, differs

  private static MarketDataMetadata metadataWithSchedule(
      Instant start, Instant end, String scheduleHash) {
    return new MarketDataMetadata(
        "synthetic-fixture-1",
        List.of(
            new MarketDataMetadata.ContractTick(
                ROOT, VENUE, TICKER, CONTRACT, new BigDecimal("0.25"))),
        List.of(new MarketDataMetadata.CoverageWindow(CONTRACT, start, end)),
        new MarketDataMetadata.ScheduleVersion("2026.12", start, end),
        List.of(),
        Map.of("rawEvidence", "sha256-of-raw-fixture", "schedule", scheduleHash),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  private static MinuteBar bar(
      Instant start,
      BigDecimal open,
      BigDecimal high,
      BigDecimal low,
      BigDecimal close,
      long volume,
      BigDecimal dollarVolume,
      Long tradeCount,
      String source) {
    return new MinuteBar(
        CONTRACT,
        Timeframe.MINUTE_1,
        start,
        start.plusSeconds(60),
        open,
        high,
        low,
        close,
        volume,
        dollarVolume,
        tradeCount,
        1,
        1,
        1,
        0,
        Quality.COMPLETE,
        source);
  }

  private Path artifact() {
    return base.resolve("snapshots").resolve(GENERATION);
  }

  private void assertWritesNothing(Path artifact, MarketDataMetadata meta, List<MinuteBar> bars) {
    M1Exception ex =
        assertThrows(M1Exception.class, () -> CanonicalM1.write(artifact, bars.stream(), meta));
    assertEquals(M1Exception.Code.M1_INPUT_INVALID, ex.code());
    assertFalse(Files.exists(artifact));
  }

  /* ---------- tests ---------- */

  @Test
  void gapFillLineageRoundTripsAndTamperingIsRejected() throws Exception {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    var gapFill =
        new MarketDataMetadata.GapFill(
            "POC_UNLICENSED_GAP_FILL",
            "databento",
            "GLBX.MDP3",
            "ohlcv-1m",
            "MNQZ6",
            "42005282",
            "a".repeat(64),
            "b".repeat(64),
            1,
            Map.of("raw/window-1.dbn", "c".repeat(64)),
            List.of(new MarketDataMetadata.GapFill.CoveredRange(start, end)),
            1,
            "independent_comparison_snapshot_not_fill_or_repair",
            "POC_UNLICENSED_NOT_MASSIVE_LICENSED_CERTIFIED_OR_G2");
    MarketDataMetadata meta = metadataWithSchedule(start, end, SCHEDULE_HASH).withGapFill(gapFill);
    MinuteBar bar =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            null,
            "databento");
    String digest = CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta);
    assertNotNull(digest);
    Path manifestPath = artifact().resolve(CanonicalM1.MANIFEST_NAME);
    Map<String, Object> manifest =
        CanonicalM1.JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    assertTrue(manifest.containsKey("gap_fill"));
    assertEquals("rights-ref-1", manifest.get("rights_reference"));
    assertEquals("synthetic-source", manifest.get("rights_source"));
    List<MinuteBar> reopened = CanonicalM1.open(artifact(), meta).toList();
    assertEquals("databento", reopened.getFirst().source());

    @SuppressWarnings("unchecked")
    Map<String, Object> gap = (Map<String, Object>) manifest.get("gap_fill");
    gap.put("rights_label", "tampered");
    Files.write(manifestPath, CanonicalM1.JSON.writeValueAsBytes(manifest));
    M1Exception error =
        assertThrows(M1Exception.class, () -> CanonicalM1.open(artifact(), meta).toList());
    assertEquals(M1Exception.Code.M1_ARTIFACT_INVALID, error.code());
  }

  @Test
  void absentLineageKeepsCanonicalArtifactsUnchanged() throws Exception {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    // The compatibility constructor (no lineage) yields metadata with null gap-fill.
    MarketDataMetadata meta = metadataWithSchedule(start, end, SCHEDULE_HASH);
    assertNull(meta.gapFill());
    MinuteBar bar =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            null,
            "massive");
    String digest = CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta);
    assertNotNull(digest);
    Path manifestPath = artifact().resolve(CanonicalM1.MANIFEST_NAME);
    Map<String, Object> manifest =
        CanonicalM1.JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    // Absent-lineage branch: the manifest carries no gap_fill section.
    assertFalse(manifest.containsKey("gap_fill"));
    // A repeated write reuses the same logical digest (deterministic legacy path).
    assertEquals(digest, CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta));
    // Round-trip preserves the absent-lineage state and the bar source.
    List<MinuteBar> reopened = CanonicalM1.open(artifact(), meta).toList();
    assertEquals("massive", reopened.getFirst().source());
  }

  @Test
  void manifestRecordsCalendarIdentity() throws Exception {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadataWithSchedule(start, end, SCHEDULE_HASH);
    MinuteBar bar =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            null,
            "source-x");
    CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta);
    Path manifestPath = artifact().resolve(CanonicalM1.MANIFEST_NAME);
    Map<String, Object> written =
        CanonicalM1.JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    assertEquals("2026.12", written.get("calendarVersion"));
    assertEquals(SCHEDULE_HASH, written.get("calendarDigest"));
  }

  @Test
  void openRejectsTamperedCalendarDigest() throws Exception {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadataWithSchedule(start, end, SCHEDULE_HASH);
    MinuteBar bar =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            null,
            "source-x");
    CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta);
    Path manifestPath = artifact().resolve(CanonicalM1.MANIFEST_NAME);
    Map<String, Object> manifest =
        CanonicalM1.JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    // Change ONLY the calendar digest; leave the stored metadataDigest intact.
    manifest.put("calendarDigest", SCHEDULE_HASH_TAMPERED);
    Files.write(manifestPath, CanonicalM1.JSON.writeValueAsBytes(manifest));
    M1Exception ex =
        assertThrows(M1Exception.class, () -> CanonicalM1.open(artifact(), meta).close());
    assertEquals(M1Exception.Code.M1_ARTIFACT_INVALID, ex.code());
  }

  @Test
  void openRejectsTamperedCalendarVersion() throws Exception {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadataWithSchedule(start, end, SCHEDULE_HASH);
    MinuteBar bar =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            null,
            "source-x");
    CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta);
    Path manifestPath = artifact().resolve(CanonicalM1.MANIFEST_NAME);
    Map<String, Object> manifest =
        CanonicalM1.JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    // Change ONLY the calendar version; leave the stored metadataDigest intact.
    manifest.put("calendarVersion", "2099.01");
    Files.write(manifestPath, CanonicalM1.JSON.writeValueAsBytes(manifest));
    M1Exception ex =
        assertThrows(M1Exception.class, () -> CanonicalM1.open(artifact(), meta).close());
    assertEquals(M1Exception.Code.M1_ARTIFACT_INVALID, ex.code());
  }

  @Test
  void calendarDigestNullSafety() throws Exception {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    // Base helper carries no "schedule" manifest-hash key.
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());
    MinuteBar bar =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            null,
            "source-x");
    // (a) No schedule key -> digest recorded null, version still recorded, no exception.
    CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta);
    Path manifestPath = artifact().resolve(CanonicalM1.MANIFEST_NAME);
    Map<String, Object> written =
        CanonicalM1.JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    assertNull(written.get("calendarDigest"));
    assertEquals("2026.12", written.get("calendarVersion"));
    // (b) Open with the same metadata passes by null-safe equality.
    List<MinuteBar> rows = CanonicalM1.open(artifact(), meta).toList();
    assertFalse(rows.isEmpty());
    // (c) Manifest carries a non-null digest while supplied metadata has no schedule key -> reject.
    Map<String, Object> manifest =
        CanonicalM1.JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    manifest.put("calendarDigest", SCHEDULE_HASH);
    Files.write(manifestPath, CanonicalM1.JSON.writeValueAsBytes(manifest));
    M1Exception ex =
        assertThrows(M1Exception.class, () -> CanonicalM1.open(artifact(), meta).close());
    assertEquals(M1Exception.Code.M1_ARTIFACT_INVALID, ex.code());
  }

  @Test
  void writeRetryRejectsArtifactWithoutCalendarFields() throws Exception {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadataWithSchedule(start, end, SCHEDULE_HASH);
    MinuteBar bar =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            null,
            "source-x");
    CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta);
    // Simulate a pre-change artifact: strip the calendar fields from the manifest.
    Path manifestPath = artifact().resolve(CanonicalM1.MANIFEST_NAME);
    Map<String, Object> manifest =
        CanonicalM1.JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    manifest.remove("calendarVersion");
    manifest.remove("calendarDigest");
    Files.write(manifestPath, CanonicalM1.JSON.writeValueAsBytes(manifest));
    // Retry write against the existing directory -> verifiedSnapshot fails -> rejected fail-closed.
    M1Exception ex =
        assertThrows(
            M1Exception.class,
            () -> CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta));
    assertEquals(M1Exception.Code.M1_ARTIFACT_INVALID, ex.code());
  }

  @Test
  void preciseDecimalAndNullRoundTrip() throws java.io.IOException {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(120);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());
    MinuteBar a =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            Long.MAX_VALUE,
            null,
            null,
            "massive-url");
    MinuteBar b =
        bar(
            start.plusSeconds(60),
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            200,
            BigDecimal.ZERO,
            0L,
            "synthetic-fixture");

    String digest = CanonicalM1.write(artifact(), java.util.stream.Stream.of(a, b), meta);

    Path partition =
        artifact()
            .resolve("canonical")
            .resolve(ROOT)
            .resolve(CONTRACT)
            .resolve("1m")
            .resolve("2026-12.csv");
    assertTrue(
        Files.isRegularFile(partition),
        "partition path must be snapshots/<generation>/canonical/<root>/<contract-id>/1m/<YYYY-MM>.csv");
    assertTrue(Files.isRegularFile(artifact().resolve("manifest.json")));
    List<String> lines = Files.readAllLines(partition, StandardCharsets.UTF_8);
    assertEquals(
        "root,venue,contract_id,ticker,timeframe,bar_start,bar_end,session_date,open,high,low,close,volume,dollar_volume,trade_count,source_bar_count,expected_trading_minutes,observed_minutes,verified_no_trade_minutes,quality,source",
        lines.get(0));
    assertEquals(3, lines.size(), "header + 2 rows");

    List<MinuteBar> readBack;
    try (var stream = CanonicalM1.open(artifact(), meta)) {
      readBack = stream.toList();
    }
    assertEquals(2, readBack.size());
    MinuteBar ra = readBack.get(0);
    MinuteBar rb = readBack.get(1);
    // decimal identity: 1.00 and 1.0 are one value (canonical "1.0")
    assertEquals(0, ra.open().compareTo(new BigDecimal("1.00")));
    assertEquals(0, ra.high().compareTo(new BigDecimal("1.50")));
    assertNull(ra.dollarVolume());
    assertNull(ra.tradeCount());
    assertEquals(Long.MAX_VALUE, ra.volume());
    // null distinct from zero
    assertTrue(rb.dollarVolume() != null);
    assertEquals(0, rb.dollarVolume().compareTo(BigDecimal.ZERO));
    assertEquals(Long.valueOf(0L), rb.tradeCount());
    assertEquals(200L, rb.volume());

    // repeated write yields the same logical digest (reuse path)
    String digestAgain = CanonicalM1.write(artifact(), java.util.stream.Stream.of(a, b), meta);
    assertEquals(digest, digestAgain);

    // digest is independent of the artifact path
    Path otherArtifact = base.resolve("other").resolve("snapshots").resolve(GENERATION);
    String digestOther = CanonicalM1.write(otherArtifact, java.util.stream.Stream.of(a, b), meta);
    assertEquals(digest, digestOther);
  }

  @Test
  void equalDuplicateCollapsesButNullVersusZeroConflicts() throws java.io.IOException {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());
    MinuteBar first =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            new BigDecimal("1.50"),
            10L,
            "source-x");
    MinuteBar clone =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            new BigDecimal("1.50"),
            10L,
            "source-x");

    String digest = CanonicalM1.write(artifact(), java.util.stream.Stream.of(first, clone), meta);
    Path partition =
        artifact()
            .resolve("canonical")
            .resolve(ROOT)
            .resolve(CONTRACT)
            .resolve("1m")
            .resolve("2026-12.csv");
    List<String> lines = Files.readAllLines(partition, StandardCharsets.UTF_8);
    assertEquals(2, lines.size(), "identical rows collapse to one");
    assertEquals(digest, CanonicalM1.write(artifact(), java.util.stream.Stream.of(first), meta));

    Path conflictNullZero =
        base.resolve("conflict-null-zero").resolve("snapshots").resolve(GENERATION);
    MinuteBar withNull =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            10L,
            "source-x");
    MinuteBar withZero =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            BigDecimal.ZERO,
            10L,
            "source-x");
    M1Exception ex =
        assertThrows(
            M1Exception.class,
            () ->
                CanonicalM1.write(
                    conflictNullZero, java.util.stream.Stream.of(withNull, withZero), meta));
    assertEquals(M1Exception.Code.M1_KEY_CONFLICT, ex.code());
    assertFalse(Files.exists(conflictNullZero));

    Path conflictTradeCount =
        base.resolve("conflict-trade-count").resolve("snapshots").resolve(GENERATION);
    MinuteBar nullTrade =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            new BigDecimal("1.00"),
            null,
            "source-x");
    MinuteBar zeroTrade =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            new BigDecimal("1.00"),
            0L,
            "source-x");
    M1Exception zeroEx =
        assertThrows(
            M1Exception.class,
            () ->
                CanonicalM1.write(
                    conflictTradeCount, java.util.stream.Stream.of(nullTrade, zeroTrade), meta));
    assertEquals(M1Exception.Code.M1_KEY_CONFLICT, zeroEx.code());

    Path conflictSource = base.resolve("conflict-source").resolve("snapshots").resolve(GENERATION);
    MinuteBar sourceA =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            new BigDecimal("1.00"),
            10L,
            "source-a");
    MinuteBar sourceB =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            new BigDecimal("1.00"),
            10L,
            "source-b");
    M1Exception sourceEx =
        assertThrows(
            M1Exception.class,
            () ->
                CanonicalM1.write(
                    conflictSource, java.util.stream.Stream.of(sourceA, sourceB), meta));
    assertEquals(M1Exception.Code.M1_KEY_CONFLICT, sourceEx.code());
  }

  @Test
  void invalidTickOrOverflowIsRejected() {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());

    // non-minute barStart
    Instant badStart = Instant.parse("2026-12-18T14:30:30Z");
    assertInvalid(
        base.resolve("bad-minute").resolve("snapshots").resolve(GENERATION),
        meta,
        List.of(
            new MinuteBar(
                CONTRACT,
                Timeframe.MINUTE_1,
                badStart,
                badStart.plusSeconds(60),
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                100,
                null,
                null,
                1,
                1,
                1,
                0,
                Quality.COMPLETE,
                "src")));

    // wrong OHLC order: high below open
    assertInvalid(
        base.resolve("bad-ohlc").resolve("snapshots").resolve(GENERATION),
        meta,
        List.of(
            new MinuteBar(
                CONTRACT,
                Timeframe.MINUTE_1,
                start,
                start.plusSeconds(60),
                new BigDecimal("10.00"),
                new BigDecimal("8.00"),
                new BigDecimal("4.00"),
                new BigDecimal("9.00"),
                100,
                null,
                null,
                1,
                1,
                1,
                0,
                Quality.COMPLETE,
                "src")));

    // wrong OHLC order: low above close
    assertInvalid(
        base.resolve("bad-low").resolve("snapshots").resolve(GENERATION),
        meta,
        List.of(
            new MinuteBar(
                CONTRACT,
                Timeframe.MINUTE_1,
                start,
                start.plusSeconds(60),
                new BigDecimal("4.00"),
                new BigDecimal("8.00"),
                new BigDecimal("9.00"),
                new BigDecimal("5.00"),
                100,
                null,
                null,
                1,
                1,
                1,
                0,
                Quality.COMPLETE,
                "src")));

    // price off the tick grid (0.25 ticks)
    assertInvalid(
        base.resolve("bad-grid").resolve("snapshots").resolve(GENERATION),
        meta,
        List.of(
            new MinuteBar(
                CONTRACT,
                Timeframe.MINUTE_1,
                start,
                start.plusSeconds(60),
                new BigDecimal("1.005"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                100,
                null,
                null,
                1,
                1,
                1,
                0,
                Quality.COMPLETE,
                "src")));

    // negative volume (the checked-long lower bound; > Long.MAX_VALUE is not constructible in a
    // long-typed field)
    assertInvalid(
        base.resolve("bad-volume").resolve("snapshots").resolve(GENERATION),
        meta,
        List.of(
            new MinuteBar(
                CONTRACT,
                Timeframe.MINUTE_1,
                start,
                start.plusSeconds(60),
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                -1L,
                null,
                null,
                1,
                1,
                1,
                0,
                Quality.COMPLETE,
                "src")));
  }

  private void assertInvalid(Path artifact, MarketDataMetadata meta, List<MinuteBar> bars) {
    M1Exception ex =
        assertThrows(M1Exception.class, () -> CanonicalM1.write(artifact, bars.stream(), meta));
    assertEquals(M1Exception.Code.M1_INPUT_INVALID, ex.code());
    assertFalse(Files.exists(artifact), "nothing must be written before validation fails");
  }

  @Test
  void closedAndProvenNoTradeAreNotUnknown() {
    Instant start = Instant.parse("2026-12-18T14:00:00Z");
    Instant end = start.plusSeconds(240);
    Instant closure = start;
    Instant observed = start.plusSeconds(60);
    Instant noTrade = start.plusSeconds(120);
    MarketDataMetadata meta = metadata(start, end, List.of(closure), List.of(noTrade));
    MinuteBar bar =
        bar(
            observed,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            null,
            "source-x");

    CoverageAssessment assessment = MinuteCoverage.assess(meta, java.util.stream.Stream.of(bar));
    assertEquals(4, assessment.expectedTradingMinutes());
    assertEquals(1, assessment.scheduledClosureMinutes());
    assertEquals(1, assessment.observedMinutes());
    assertEquals(1, assessment.verifiedNoTradeMinutes());
    assertEquals(1, assessment.unknownMinutes());

    // strict staging blocked: unknown minute rejects before any file is written
    Path blocked = base.resolve("blocked").resolve("snapshots").resolve(GENERATION);
    M1Exception ex =
        assertThrows(
            M1Exception.class,
            () -> CanonicalM1.write(blocked, java.util.stream.Stream.of(bar), meta));
    assertEquals(M1Exception.Code.M1_COVERAGE_UNRESOLVED, ex.code());
    assertFalse(Files.exists(blocked));

    // closure and no-trade contribute coverage without fabricated rows:
    // drop the unresolved minute and the artifact writes with exactly one real row.
    Instant safeEnd = start.plusSeconds(180);
    MarketDataMetadata safeMeta = metadata(start, safeEnd, List.of(closure), List.of(noTrade));
    Path safeArtifact = base.resolve("safe").resolve("snapshots").resolve(GENERATION);
    String digest = CanonicalM1.write(safeArtifact, java.util.stream.Stream.of(bar), safeMeta);
    List<MinuteBar> rows;
    try (var stream = CanonicalM1.open(safeArtifact, safeMeta)) {
      rows = stream.toList();
    }
    assertEquals(1, rows.size(), "closure/no-trade minutes are coverage, not fabricated rows");
    assertEquals(observed, rows.get(0).barStart());
    assertNotNull(digest);
  }

  @Test
  void tamperedArtifactIsRejected() throws Exception {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());
    MinuteBar bar =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            new BigDecimal("1.50"),
            10L,
            "source-x");

    // corrupt one partition byte
    CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta);
    Path partition =
        artifact()
            .resolve("canonical")
            .resolve(ROOT)
            .resolve(CONTRACT)
            .resolve("1m")
            .resolve("2026-12.csv");
    byte[] bytes = Files.readAllBytes(partition);
    bytes[bytes.length / 2] ^= 0x1;
    Files.write(partition, bytes);
    M1Exception ex =
        assertThrows(M1Exception.class, () -> CanonicalM1.open(artifact(), meta).close());
    assertEquals(M1Exception.Code.M1_ARTIFACT_INVALID, ex.code());

    // corrupt the manifest
    Path otherArtifact = base.resolve("other-tamper").resolve("snapshots").resolve(GENERATION);
    CanonicalM1.write(otherArtifact, java.util.stream.Stream.of(bar), meta);
    Files.writeString(
        otherArtifact.resolve("manifest.json"),
        "{\"schemaVersion\":\"0.1\",\"logicalDigest\":\"bogus\"}");
    M1Exception manifestEx =
        assertThrows(M1Exception.class, () -> CanonicalM1.open(otherArtifact, meta).close());
    assertEquals(M1Exception.Code.M1_ARTIFACT_INVALID, manifestEx.code());
  }

  @Test
  void manifestRecordsRightsAndRejectsRightsTampering() throws Exception {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());
    MinuteBar bar =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            null,
            null,
            "source-x");
    CanonicalM1.write(artifact(), java.util.stream.Stream.of(bar), meta);
    Path manifestPath = artifact().resolve(CanonicalM1.MANIFEST_NAME);
    Map<String, Object> written =
        CanonicalM1.JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    assertEquals("rights-ref-1", written.get("rights_reference"));
    assertEquals("synthetic-source", written.get("rights_source"));
    assertEquals("acct-1", written.get("rights_account"));

    List<String> fields = List.of("rights_reference", "rights_source", "rights_account");
    for (int i = 0; i < fields.size(); i++) {
      String field = fields.get(i);
      for (boolean remove : List.of(true, false)) {
        Path tampered =
            base.resolve("rights-tamper-" + i + "-" + remove)
                .resolve("snapshots")
                .resolve(GENERATION);
        CanonicalM1.write(tampered, java.util.stream.Stream.of(bar), meta);
        Path tamperedManifest = tampered.resolve(CanonicalM1.MANIFEST_NAME);
        Map<String, Object> manifest =
            CanonicalM1.JSON.readValue(Files.readAllBytes(tamperedManifest), Map.class);
        if (remove) {
          manifest.remove(field);
        } else {
          manifest.put(field, manifest.get(field) + "-changed");
        }
        Files.write(tamperedManifest, CanonicalM1.JSON.writeValueAsBytes(manifest));
        M1Exception ex =
            assertThrows(M1Exception.class, () -> CanonicalM1.open(tampered, meta).close());
        assertEquals(M1Exception.Code.M1_ARTIFACT_INVALID, ex.code());
      }
    }
  }

  @Test
  void metadataDigestChangesWhenRightsChange() {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata baseline = metadata(start, end, List.of(), List.of());
    MarketDataMetadata changed =
        new MarketDataMetadata(
            baseline.sourceIdentity(),
            baseline.contracts(),
            baseline.windows(),
            baseline.schedule(),
            baseline.noTradeEvidence(),
            baseline.manifestHashes(),
            new MarketDataMetadata.Rights("rights-ref-2", "synthetic-source", "acct-1"));
    assertNotEquals(CanonicalM1.metadataDigest(baseline), CanonicalM1.metadataDigest(changed));
  }

  @Test
  void disjointWindowsForOneContractAreAccepted() throws java.io.IOException {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant scheduleEnd = Instant.parse("2026-12-18T15:00:00Z");
    MarketDataMetadata meta =
        new MarketDataMetadata(
            "synthetic-fixture-1",
            List.of(
                new MarketDataMetadata.ContractTick(
                    ROOT, VENUE, TICKER, CONTRACT, new BigDecimal("0.25"))),
            List.of(
                new MarketDataMetadata.CoverageWindow(CONTRACT, start, start.plusSeconds(60)),
                new MarketDataMetadata.CoverageWindow(
                    CONTRACT, start.plusSeconds(180), start.plusSeconds(300))),
            new MarketDataMetadata.ScheduleVersion("2026.12", start, scheduleEnd),
            List.of(),
            Map.of("rawEvidence", "sha256-of-raw-fixture"),
            new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
    List<MinuteBar> bars =
        List.of(
            bar(
                start,
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                100,
                null,
                null,
                "synthetic-fixture"),
            bar(
                start.plusSeconds(180),
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                200,
                null,
                null,
                "synthetic-fixture"),
            bar(
                start.plusSeconds(240),
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                300,
                null,
                null,
                "synthetic-fixture"));

    Path artifact = artifact();
    String digest = CanonicalM1.write(artifact, bars.stream(), meta);
    assertNotNull(digest);
    assertTrue(Files.exists(artifact));
    try (var stream = CanonicalM1.open(artifact, meta)) {
      assertEquals(3, stream.count());
    }

    // A bar in the gap between the two windows must be rejected.
    assertInvalid(
        base.resolve("gap-between-windows").resolve("snapshots").resolve(GENERATION),
        meta,
        List.of(
            bar(
                start.plusSeconds(120),
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                100,
                null,
                null,
                "synthetic-fixture")));
  }

  @Test
  void overlappingWindowsForOneContractAreRejected() {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    MarketDataMetadata meta =
        new MarketDataMetadata(
            "synthetic-fixture-1",
            List.of(
                new MarketDataMetadata.ContractTick(
                    ROOT, VENUE, TICKER, CONTRACT, new BigDecimal("0.25"))),
            List.of(
                new MarketDataMetadata.CoverageWindow(CONTRACT, start, start.plusSeconds(120)),
                new MarketDataMetadata.CoverageWindow(
                    CONTRACT, start.plusSeconds(60), start.plusSeconds(180))),
            new MarketDataMetadata.ScheduleVersion("2026.12", start, start.plusSeconds(300)),
            List.of(),
            Map.of("rawEvidence", "sha256-of-raw-fixture"),
            new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
    assertInvalid(
        artifact(),
        meta,
        List.of(
            bar(
                start,
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                100,
                null,
                null,
                "synthetic-fixture")));
  }

  private static MarketDataMetadata metadataWithTick(
      String root, String venue, String ticker, String contractId, Instant start, Instant end) {
    return new MarketDataMetadata(
        "synthetic-fixture-1",
        List.of(
            new MarketDataMetadata.ContractTick(
                root, venue, ticker, contractId, new BigDecimal("0.25"))),
        List.of(new MarketDataMetadata.CoverageWindow(contractId, start, end)),
        new MarketDataMetadata.ScheduleVersion("2026.12", start, end),
        List.of(),
        Map.of("rawEvidence", "sha256-of-raw-fixture"),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  @Test
  void scheduleOutOfRangeIsRejected() {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());
    // declared schedule does not cover the bar's window
    MarketDataMetadata wrongSchedule =
        new MarketDataMetadata(
            meta.sourceIdentity(),
            meta.contracts(),
            meta.windows(),
            new MarketDataMetadata.ScheduleVersion(
                "2026.12",
                Instant.parse("2026-12-18T15:00:00Z"),
                Instant.parse("2026-12-18T16:00:00Z")),
            meta.noTradeEvidence(),
            meta.manifestHashes(),
            new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
    assertInvalid(
        base.resolve("outside-schedule").resolve("snapshots").resolve(GENERATION),
        wrongSchedule,
        List.of(
            bar(
                start,
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                100,
                null,
                null,
                "src")));
  }

  @Test
  void metadataPathUnsafeFieldsAreRejected() {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    List<String[]> fields =
        List.of(
            new String[] {"ES/bad", "CME", "ES", "ESM1"},
            new String[] {"..", "CME", "ES", "ESM1"},
            new String[] {"ES", "bad\nvenue", "ES", "ESM1"},
            new String[] {"ES", "CME", "bad\nticker", "ESM1"},
            new String[] {"ES", "CME", "ES", "bad/contract"},
            new String[] {"ES", "CME", "ES", "bad\u0007contract"});
    for (int i = 0; i < fields.size(); i++) {
      String root = fields.get(i)[0];
      String venue = fields.get(i)[1];
      String ticker = fields.get(i)[2];
      String contractId = fields.get(i)[3];
      MarketDataMetadata meta = metadataWithTick(root, venue, ticker, contractId, start, end);
      Path artifact = base.resolve("unsafe-" + i).resolve("snapshots").resolve(GENERATION);
      assertInvalid(
          artifact,
          meta,
          List.of(
              bar(
                  start,
                  new BigDecimal("1.00"),
                  new BigDecimal("1.50"),
                  new BigDecimal("0.75"),
                  new BigDecimal("1.25"),
                  100,
                  null,
                  null,
                  "src")));
    }
  }
}
