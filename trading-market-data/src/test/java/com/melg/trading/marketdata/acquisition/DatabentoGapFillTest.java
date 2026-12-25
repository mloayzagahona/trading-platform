package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.dataset.MinuteCoverage;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatabentoGapFillTest {
  private static final Instant START = Instant.parse("2026-11-11T20:00:00Z");
  private static final Instant END = START.plusSeconds(180);
  private static final String CONTRACT = "MNQ|XCME|MNQZ6|2026-12-18";
  private static final String SCHEDULE_HASH = "a".repeat(64);

  @TempDir Path base;

  @Test
  void readsVerifiedSnapshotAndFillsOnlyMissingScheduledOpenMinutes() throws IOException {
    Path snapshotDir = writeSnapshot(List.of(row(1, 100, 100), row(2, 100, 0)));
    var snapshot = DatabentoGapFill.read(snapshotDir);
    assertEquals("MNQZ6", snapshot.symbol());
    assertEquals("independent_comparison_snapshot_not_fill_or_repair", snapshot.originalRole());
    Map<String, MinuteBar> existing = new LinkedHashMap<>();
    MinuteBar original = existingBar(START, "massive");
    existing.put(RangeFetchLoop.key(original), original);
    var result = DatabentoGapFill.merge(plan(), metadata(List.of()), existing, snapshot);
    assertEquals(3, result.bars().size());
    assertEquals("massive", result.bars().get(CONTRACT + "@" + START).source());
    assertEquals("databento", result.bars().get(CONTRACT + "@" + START.plusSeconds(60)).source());
    assertEquals(0, result.bars().get(CONTRACT + "@" + START.plusSeconds(120)).volume());
    assertEquals(
        0,
        MinuteCoverage.assess(result.metadata(), result.bars().values().stream()).unknownMinutes());
    var lineage = result.metadata().gapFill();
    assertNotNull(lineage);
    assertEquals(DatabentoGapFill.USAGE, lineage.usage());
    assertEquals("databento", lineage.provider());
    assertEquals("GLBX.MDP3", lineage.dataset());
    assertEquals("ohlcv-1m", lineage.schema());
    assertEquals("MNQZ6", lineage.symbol());
    assertEquals("42005282", lineage.instrumentId());
    assertEquals("independent_comparison_snapshot_not_fill_or_repair", lineage.originalRole());
    assertEquals(DatabentoGapFill.RIGHTS_LABEL, lineage.rightsLabel());
    assertEquals(2, lineage.filledBarCount());
    assertEquals(2, lineage.barsCsvRowCount());
    assertEquals(1, lineage.coveredRanges().size());
    assertEquals(START.plusSeconds(60), lineage.coveredRanges().getFirst().start());
    assertEquals(END, lineage.coveredRanges().getFirst().end());
    assertTrue(lineage.rawFileSha256().containsKey("raw/window-1.dbn"));
    assertNull(result.bars().get(CONTRACT + "@" + START.plusSeconds(60)).dollarVolume());
    assertNull(result.bars().get(CONTRACT + "@" + START.plusSeconds(60)).tradeCount());
    assertEquals(1, result.bars().get(CONTRACT + "@" + START.plusSeconds(60)).sourceBarCount());

    Path root = base.resolve("new-root");
    snapshot.copyTo(root);
    assertTrue(Files.isRegularFile(root.resolve("gap-fill/snapshot/metadata.json")));
    assertTrue(Files.isRegularFile(root.resolve("gap-fill/snapshot/bars.csv")));
    assertTrue(Files.isRegularFile(root.resolve("gap-fill/snapshot/raw/window-1.dbn")));
  }

  @Test
  void withPersistedLineageReattachesRecordedLineage() throws IOException {
    var snapshot = DatabentoGapFill.read(writeSnapshot(List.of(row(1, 100, 100), row(2, 100, 0))));
    Map<String, MinuteBar> existing = new LinkedHashMap<>();
    MinuteBar original = existingBar(START, "massive");
    existing.put(RangeFetchLoop.key(original), original);
    var merged = DatabentoGapFill.merge(plan(), metadata(List.of()), existing, snapshot);
    Path root = base.resolve("lineage-root");
    snapshot.copyTo(root);

    var reconstructed = DatabentoGapFill.withPersistedLineage(metadata(List.of()), root);
    assertEquals(merged.metadata().gapFill(), reconstructed.gapFill());
    assertEquals(
        CanonicalM1.metadataDigest(merged.metadata()), CanonicalM1.metadataDigest(reconstructed));

    // A root without persisted evidence reconstructs unchanged.
    var fresh = metadata(List.of());
    assertEquals(fresh, DatabentoGapFill.withPersistedLineage(fresh, base.resolve("missing-root")));
  }

  @Test
  void withPersistedLineageFailsClosedOnTamperedEvidence() throws IOException {
    var snapshot = DatabentoGapFill.read(writeSnapshot(List.of(row(1, 100, 100))));
    Path root = base.resolve("tampered-lineage-root");
    snapshot.copyTo(root);
    Files.writeString(
        root.resolve("gap-fill/snapshot/bars.csv"), "tampered", StandardCharsets.UTF_8);
    var error =
        assertThrows(
            AcquisitionException.class,
            () -> DatabentoGapFill.withPersistedLineage(metadata(List.of()), root));
    assertEquals(AcquisitionException.Category.MD_RESPONSE_INVALID, error.category());
  }

  @Test
  void applyPersistedReappliesEvidenceToReplayedRows() throws IOException {
    var snapshot = DatabentoGapFill.read(writeSnapshot(List.of(row(1, 100, 100))));
    Path root = base.resolve("replay-root");
    snapshot.copyTo(root);
    Map<String, MinuteBar> replayed = new LinkedHashMap<>();
    MinuteBar original = existingBar(START, "massive");
    replayed.put(RangeFetchLoop.key(original), original);

    var applied = DatabentoGapFill.applyPersisted(plan(), metadata(List.of()), replayed, root);
    assertEquals(2, applied.size());
    assertEquals("massive", applied.get(CONTRACT + "@" + START).source());
    assertEquals("databento", applied.get(CONTRACT + "@" + START.plusSeconds(60)).source());

    // A root without persisted evidence leaves the replayed rows untouched.
    assertEquals(
        replayed,
        DatabentoGapFill.applyPersisted(
            plan(), metadata(List.of()), replayed, base.resolve("missing-replay-root")));
  }

  @Test
  void runnerMergesGapFillBeforeCanonicalizationAndStaging() throws IOException {
    Path root = base.resolve("runner-root");
    var fixture = new AcquisitionRunnerTest.Fixture(root);
    fixture.reply =
        q ->
            AcquisitionRunnerTest.page(
                q,
                List.of(
                    AcquisitionRunnerTest.row(START, "100"),
                    AcquisitionRunnerTest.row(START.plusSeconds(120), "100")),
                null);
    Path snapshot = writeSnapshot(List.of(row(1, 100, 100)));
    var outcome =
        fixture
            .runner(AcquisitionRunnerTest.DEADLINE, snapshot)
            .collect(plan(), new DatasetId("dataset-1"));
    assertEquals(
        AcquisitionLifecycle.STAGED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(1, fixture.stages);
    assertEquals(3, fixture.rowCount());
    String manifest =
        Files.readString(
            Files.walk(root.resolve("artifacts"))
                .filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().equals("manifest.json"))
                .findFirst()
                .orElseThrow());
    assertTrue(manifest.contains("gap_fill"));
    assertTrue(manifest.contains("POC_UNLICENSED_GAP_FILL"));
    assertTrue(Files.isRegularFile(root.resolve("gap-fill/snapshot/bars.csv")));
  }

  @Test
  void rejectsCollisionsClosuresNegativeVolumeAndHashMismatch() throws IOException {
    var valid = writeSnapshot(List.of(row(1, 100, 100)));
    var collision = DatabentoGapFill.read(valid);
    Map<String, MinuteBar> existing = new LinkedHashMap<>();
    existing.put(
        CONTRACT + "@" + START.plusSeconds(60), existingBar(START.plusSeconds(60), "massive"));
    var collisionError =
        assertThrows(
            AcquisitionException.class,
            () -> DatabentoGapFill.merge(plan(), metadata(List.of()), existing, collision));
    assertEquals(AcquisitionException.Category.MD_RESPONSE_INVALID, collisionError.category());

    var closure =
        metadata(
            List.of(
                new MarketDataMetadata.NoTradeEvidence(
                    CONTRACT,
                    START.plusSeconds(60),
                    MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
                    "closed")));
    var closureError =
        assertThrows(
            AcquisitionException.class,
            () -> DatabentoGapFill.merge(plan(), closure, Map.of(), collision));
    assertEquals(AcquisitionException.Category.MD_RESPONSE_INVALID, closureError.category());

    Path negative = writeSnapshot(List.of(row(1, 100, -1)));
    var volumeError =
        assertThrows(AcquisitionException.class, () -> DatabentoGapFill.read(negative));
    assertEquals(AcquisitionException.Category.MD_RESPONSE_INVALID, volumeError.category());

    Path tampered = writeSnapshot(List.of(row(1, 100, 100)));
    Files.writeString(tampered.resolve("bars.csv"), "tampered", StandardCharsets.UTF_8);
    var hashError = assertThrows(AcquisitionException.class, () -> DatabentoGapFill.read(tampered));
    assertEquals(AcquisitionException.Category.MD_RESPONSE_INVALID, hashError.category());
  }

  @Test
  void copyToIsWriteOnceAndRejectsDifferingEvidence() throws IOException {
    var snapshot = DatabentoGapFill.read(writeSnapshot(List.of(row(1, 100, 100))));
    Path root = base.resolve("write-once-root");
    snapshot.copyTo(root);
    // A repeat run holding byte-identical evidence succeeds and leaves the copy intact.
    snapshot.copyTo(root);
    assertTrue(Files.isRegularFile(root.resolve("gap-fill/snapshot/bars.csv")));
    assertTrue(Files.isRegularFile(root.resolve("gap-fill/snapshot/metadata.json")));
    assertTrue(Files.isRegularFile(root.resolve("gap-fill/snapshot/raw/window-1.dbn")));
    // Differing bytes at the same target are rejected as archive divergence.
    var differing = DatabentoGapFill.read(writeSnapshot(List.of(row(1, 100, 5))));
    var error = assertThrows(AcquisitionException.class, () -> differing.copyTo(root));
    assertEquals(AcquisitionException.Category.MD_ARCHIVE_INVALID, error.category());
  }

  @Test
  void partialSnapshotCoverageBlocksCanonicalizationAndStaging() throws IOException {
    Path root = base.resolve("partial-coverage-root");
    var fixture = new AcquisitionRunnerTest.Fixture(root);
    // Provider supplies only START; START+60 and START+120 stay open and unfetched.
    fixture.reply =
        q -> AcquisitionRunnerTest.page(q, List.of(AcquisitionRunnerTest.row(START, "100")), null);
    // The snapshot fills only START+60, leaving START+120 unresolved.
    Path snapshot = writeSnapshot(List.of(row(1, 100, 100)));
    var outcome =
        fixture
            .runner(AcquisitionRunnerTest.DEADLINE, snapshot)
            .collect(plan(), new DatasetId("dataset-1"));
    assertEquals(
        AcquisitionLifecycle.QUALITY_BLOCKED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals("MD_COVERAGE_UNRESOLVED", outcome.category());
    assertEquals(0, fixture.stages);
    // Canonicalization was blocked: no canonical manifest was produced.
    Path artifacts = root.resolve("artifacts");
    if (Files.exists(artifacts)) {
      try (var walk = Files.walk(artifacts)) {
        assertTrue(
            walk.filter(Files::isRegularFile)
                .noneMatch(path -> path.getFileName().toString().equals("manifest.json")),
            "canonical manifest written despite unresolved coverage");
      }
    }
  }

  private static MinuteBar existingBar(Instant start, String source) {
    return new MinuteBar(
        CONTRACT,
        Timeframe.MINUTE_1,
        start,
        start.plusSeconds(60),
        new BigDecimal("100"),
        new BigDecimal("100"),
        new BigDecimal("100"),
        new BigDecimal("100"),
        1,
        null,
        null,
        1,
        1,
        1,
        0,
        Quality.COMPLETE,
        source);
  }

  private static AcquisitionPlan plan() {
    contract();
    var range = new PlannedRange(START, END);
    return new AcquisitionPlan(
        "plan-gap-test",
        START,
        START,
        END,
        Duration.ZERO,
        range,
        range,
        List.of(contract()),
        "cal-v1",
        SCHEDULE_HASH,
        10,
        "fp-gap-test",
        "massive",
        "acct",
        List.of(new OpenSession(LocalDate.parse("2026-11-11"), range)),
        0,
        "rights-ref");
  }

  private static ContractCandidate contract() {
    return new ContractCandidate(
        "MNQ",
        "XCME",
        CONTRACT,
        "MNQZ6",
        LocalDate.parse("2026-12-18"),
        new BigDecimal("0.25"),
        List.of(LocalDate.parse("2026-11-11")));
  }

  private static MarketDataMetadata metadata(List<MarketDataMetadata.NoTradeEvidence> evidence) {
    return new MarketDataMetadata(
        "massive",
        List.of(
            new MarketDataMetadata.ContractTick(
                "MNQ", "XCME", "MNQZ6", CONTRACT, new BigDecimal("0.25"))),
        List.of(new MarketDataMetadata.CoverageWindow(CONTRACT, START, END)),
        new MarketDataMetadata.ScheduleVersion("cal-v1", START, END),
        evidence,
        Map.of("schedule", SCHEDULE_HASH),
        new MarketDataMetadata.Rights("rights-ref", "massive", "acct"));
  }

  private static SnapRow row(int minuteOffset, long closeRaw, long volume) {
    long raw = 100_000_000_000L;
    long high = raw + 1_000_000_000L;
    long low = raw - 1_000_000_000L;
    return new SnapRow(
        "window-1",
        START.plusSeconds(minuteOffset * 60L),
        raw,
        high,
        low,
        closeRaw * 1_000_000_000L,
        volume);
  }

  private record SnapRow(
      String window, Instant time, long open, long high, long low, long close, long volume) {}

  private Path writeSnapshot(List<SnapRow> rows) throws IOException {
    Path directory = base.resolve("snapshot-" + System.nanoTime());
    Files.createDirectories(directory.resolve("raw"));
    byte[] raw = "raw-databento-fixture".getBytes(StandardCharsets.UTF_8);
    Files.write(directory.resolve("raw/window-1.dbn"), raw);
    StringBuilder csv = new StringBuilder();
    csv.append(
        "window,instrument_id,ts_event_ns,ts_event_utc,open_raw,high_raw,low_raw,close_raw,volume,publisher_id,rtype,ts_out,ts_index\n");
    for (SnapRow row : rows) {
      long nanos =
          Math.addExact(
              Math.multiplyExact(row.time().getEpochSecond(), 1_000_000_000L),
              row.time().getNano());
      csv.append(
          String.join(
              ",",
              row.window(),
              "42005282",
              Long.toString(nanos),
              row.time().toString(),
              Long.toString(row.open()),
              Long.toString(row.high()),
              Long.toString(row.low()),
              Long.toString(row.close()),
              Long.toString(row.volume()),
              "1",
              "OHLCV_1M",
              "18446744073709551615",
              Long.toString(nanos)));
      csv.append('\n');
    }
    byte[] barsBytes = csv.toString().getBytes(StandardCharsets.UTF_8);
    Files.write(directory.resolve("bars.csv"), barsBytes);
    String rawDigest = AcquisitionFiles.digest(raw);
    String barsDigest = AcquisitionFiles.digest(barsBytes);
    String metadata =
        """
        {"provider":"databento","role":"independent_comparison_snapshot_not_fill_or_repair",
         "dataset":"GLBX.MDP3","schema":"ohlcv-1m","raw_symbol":"MNQZ6",
         "confirmed_instrument_id":42005282,
         "bars_csv":{"file":"bars.csv","row_count":%d,"sha256":"%s"},
         "files":{"raw/window-1.dbn":"%s"}}
        """
            .formatted(rows.size(), barsDigest, rawDigest);
    Files.writeString(directory.resolve("metadata.json"), metadata, StandardCharsets.UTF_8);
    return directory;
  }
}
