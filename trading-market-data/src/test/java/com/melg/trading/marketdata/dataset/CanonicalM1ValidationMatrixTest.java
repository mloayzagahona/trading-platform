package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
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

/**
 * Pins the T08 validation and duplicate semantics of {@link CanonicalM1#write} required by
 * SPEC-M1-STP-001 (REQ-M1STP-001..003, BR-M1STP-03/04/08, AC-M1STP-002..004, OD-1/OD-2 Option A).
 * These are behavior pins: each test names the production change that would make it fail, and a
 * failing pin here is a divergence finding to classify, never something to weaken.
 */
class CanonicalM1ValidationMatrixTest {
  private static final String ROOT = "ES";
  private static final String VENUE = "CME";
  private static final String TICKER = "ES";
  private static final String CONTRACT = "ESM1";
  private static final String GENERATION = "gen-001";

  @TempDir Path base;

  /* ---------- fixtures (mirrored from CanonicalM1Test) ---------- */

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

  private static String conflictMessage(Instant barStart) {
    return "M1_KEY_CONFLICT: conflicting rows at key "
        + CONTRACT
        + "|1m|"
        + barStart.getEpochSecond();
  }

  private void assertMatrixRowRejected(
      String folder, MarketDataMetadata meta, List<MinuteBar> bars, String reason) {
    Path artifact = base.resolve(folder).resolve("snapshots").resolve(GENERATION);
    M1Exception ex =
        assertThrows(M1Exception.class, () -> CanonicalM1.write(artifact, bars.stream(), meta));
    assertEquals("M1_INPUT_INVALID: " + reason, ex.getMessage());
    assertFalse(Files.exists(artifact), "nothing must be written before validation fails");
  }

  /* ---------- tests ---------- */

  /**
   * Equal complete rows differing only in fetch order collapse to one canonical bar whose counts
   * and provenance survive unchanged (REQ-M1STP-002, BR-M1STP-03/08, AC-M1STP-003, OD-2 Option A).
   * Fails if collapse increments source_bar_count (OD-2-B), drops the surviving row, or makes
   * equality decimal-scale sensitive.
   */
  @Test
  void identicalDuplicatesCollapseKeepingFirstRowCountAndProvenance() throws Exception {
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

    String digest = CanonicalM1.write(artifact(), java.util.stream.Stream.of(clone, first), meta);

    Path partition =
        artifact()
            .resolve("canonical")
            .resolve(ROOT)
            .resolve(CONTRACT)
            .resolve("1m")
            .resolve("2026-12.csv");
    List<String> lines = Files.readAllLines(partition, StandardCharsets.UTF_8);
    assertEquals(String.join(",", CanonicalM1.HEADER), lines.get(0));
    assertEquals(2, lines.size(), "identical rows collapse to one bar");
    String[] cells = lines.get(1).split(",", -1);
    assertEquals(21, cells.length);
    assertEquals(ROOT, cells[0]);
    assertEquals(VENUE, cells[1]);
    assertEquals(CONTRACT, cells[2]);
    assertEquals(TICKER, cells[3]);
    assertEquals("1m", cells[4]);
    assertTrue(cells[5].startsWith("2026-12-18T14:30:00"), cells[5]);
    assertEquals("2026-12-18", cells[7]);
    assertEquals("1", cells[8]);
    assertEquals("1.5", cells[9]);
    assertEquals("0.75", cells[10]);
    assertEquals("1.25", cells[11]);
    assertEquals("100", cells[12]);
    assertEquals("1.5", cells[13]);
    assertEquals("10", cells[14]);
    assertEquals("1", cells[15], "source_bar_count survives collapse unchanged (OD-2-A)");
    assertEquals("1", cells[16]);
    assertEquals("1", cells[17]);
    assertEquals("0", cells[18]);
    assertEquals("COMPLETE", cells[19]);
    assertEquals("source-x", cells[20]);

    Path single = base.resolve("single").resolve("snapshots").resolve(GENERATION);
    assertEquals(
        digest,
        CanonicalM1.write(single, java.util.stream.Stream.of(first), meta),
        "collapsed output is content-identical to the singleton write");
  }

  /**
   * Null is not zero: a null-versus-zero dollarVolume pair at one key is a CONFLICTING duplicate,
   * never an equal one (BR-M1STP-04, AC-M1STP-003). Fails if equality coerces null to zero (or vice
   * versa) before comparing payloads.
   */
  @Test
  void nullVersusZeroIsAConflictingDuplicateNotAnEqualOne() {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());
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

    Path artifactPath = base.resolve("null-vs-zero").resolve("snapshots").resolve(GENERATION);
    M1Exception ex =
        assertThrows(
            M1Exception.class,
            () ->
                CanonicalM1.write(
                    artifactPath, java.util.stream.Stream.of(withNull, withZero), meta));
    assertEquals(M1Exception.Code.M1_KEY_CONFLICT, ex.code());
    assertEquals(conflictMessage(start), ex.getMessage());
    assertFalse(Files.exists(artifactPath));
  }

  /**
   * A conflicting duplicate blocks canonicalization fail-closed with M1_KEY_CONFLICT and the stable
   * "conflicting rows at key ..." reason, leaving no artifact behind (REQ-M1STP-003, EX-M1STP-02,
   * OD-1 Option A, AC-M1STP-004). Fails if conflicts were silently quarantined or resolved, or if
   * validation ever ran after artifact I/O began.
   */
  @Test
  void conflictingDuplicateBlocksCanonicalizationWithM1KeyConflictAndWritesNoArtifact() {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());
    MinuteBar sourceA =
        bar(
            start,
            new BigDecimal("1.00"),
            new BigDecimal("1.50"),
            new BigDecimal("0.75"),
            new BigDecimal("1.25"),
            100,
            new BigDecimal("1.50"),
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
            new BigDecimal("1.50"),
            10L,
            "source-b");

    Path artifactPath = base.resolve("key-conflict").resolve("snapshots").resolve(GENERATION);
    M1Exception ex =
        assertThrows(
            M1Exception.class,
            () ->
                CanonicalM1.write(
                    artifactPath, java.util.stream.Stream.of(sourceA, sourceB), meta));
    assertEquals(M1Exception.Code.M1_KEY_CONFLICT, ex.code());
    assertTrue(
        ex.getMessage().startsWith("M1_KEY_CONFLICT: conflicting rows at key"), ex.getMessage());
    assertEquals(conflictMessage(start), ex.getMessage());
    assertFalse(Files.exists(artifactPath), "no artifact file may exist after a blocked scope");
    assertFalse(Files.exists(base.resolve("snapshots")), "no partial artifact tree may exist");
  }

  /**
   * T08 validation matrix: each invalid row is rejected with its stable M1_INPUT_INVALID reason and
   * nothing is written (REQ-M1STP-001, AC-M1STP-002). The tick grid IS enforced by validatePrices,
   * so off-tick prices belong in this matrix. A missing required field cannot be constructed as a
   * MinuteBar value (the record constructor requireNonNulls every payload field), so the
   * expressible missing-row shape at this boundary is a null element in the stream. Fails if any
   * check is loosened, reordered past an earlier guard, or reworded.
   */
  @Test
  void
      negativeVolumeOffTickPriceMalformedOhlcOutOfRangeAndMissingFieldsAreRejectedWithStableReasons() {
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());

    // negative volume
    assertMatrixRowRejected(
        "matrix-negative-volume",
        meta,
        List.of(
            bar(
                start,
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                -1L,
                null,
                null,
                "src")),
        "volume must be nonnegative");

    // price off the declared 0.25 tick grid
    assertMatrixRowRejected(
        "matrix-off-tick-price",
        meta,
        List.of(
            bar(
                start,
                new BigDecimal("1.005"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                100,
                null,
                null,
                "src")),
        "price off tick grid");

    // malformed OHLC geometry: low above open
    assertMatrixRowRejected(
        "matrix-low-above-open",
        meta,
        List.of(
            bar(
                start,
                new BigDecimal("4.00"),
                new BigDecimal("9.00"),
                new BigDecimal("5.00"),
                new BigDecimal("4.50"),
                100,
                null,
                null,
                "src")),
        "low must not exceed open and close");

    // malformed OHLC geometry: high below low
    assertMatrixRowRejected(
        "matrix-high-below-low",
        meta,
        List.of(
            bar(
                start,
                new BigDecimal("4.00"),
                new BigDecimal("8.00"),
                new BigDecimal("9.00"),
                new BigDecimal("5.00"),
                100,
                null,
                null,
                "src")),
        "high must be >= low");

    // out of range: negative source_bar_count
    assertMatrixRowRejected(
        "matrix-negative-source-bar-count",
        meta,
        List.of(
            new MinuteBar(
                CONTRACT,
                Timeframe.MINUTE_1,
                start,
                end,
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                100,
                null,
                null,
                -1,
                1,
                1,
                0,
                Quality.COMPLETE,
                "src")),
        "counts must be nonnegative");

    // out of range: observed beyond expected trading minutes
    assertMatrixRowRejected(
        "matrix-observed-exceeds-expected",
        meta,
        List.of(
            new MinuteBar(
                CONTRACT,
                Timeframe.MINUTE_1,
                start,
                end,
                new BigDecimal("1.00"),
                new BigDecimal("1.50"),
                new BigDecimal("0.75"),
                new BigDecimal("1.25"),
                100,
                null,
                null,
                1,
                1,
                2,
                0,
                Quality.COMPLETE,
                "src")),
        "observed exceeds expected");

    // missing required field: a null row in the stream (payload nulls are unconstructible)
    assertMatrixRowRejected(
        "matrix-null-row", meta, java.util.Collections.<MinuteBar>singletonList(null), "null bar");
  }
}
