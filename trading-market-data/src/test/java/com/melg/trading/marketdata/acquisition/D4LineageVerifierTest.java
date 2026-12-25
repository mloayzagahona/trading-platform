package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.DatasetStager;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.dataset.MinuteCoverage;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class D4LineageVerifierTest {
  private static final Instant START = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant END = START.plusSeconds(120);
  private static final Instant AS_OF = START.plusSeconds(3600);
  private static final String SOURCE = "synthetic-source";
  private static final String ACCOUNT = "synthetic-account";

  @TempDir Path root;

  private static AcquisitionPlan plan(String id, String fingerprint, String contract) {
    return new AcquisitionPlan(
        id,
        AS_OF,
        START,
        END,
        Duration.ZERO,
        new PlannedRange(START, END),
        new PlannedRange(START, END),
        List.of(
            new ContractCandidate(
                "ES",
                "CME",
                contract,
                "ESZ6",
                LocalDate.parse("2026-12-31"),
                new BigDecimal("0.25"),
                List.of(LocalDate.parse("2026-12-18")))),
        "2026.12",
        "a".repeat(64),
        10,
        fingerprint,
        SOURCE,
        ACCOUNT,
        List.of(new OpenSession(LocalDate.parse("2026-12-18"), new PlannedRange(START, END))),
        5,
        "rights-ref-1");
  }

  private static final class StubProvider
      implements com.melg.trading.core.marketdata.MarketDataPageProvider {
    boolean changed;
    boolean omitLastMinute;

    @Override
    public RawPage fetch(
        com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery query) {
      long minutes = Duration.between(query.start(), query.end()).toMinutes();
      long emitted = omitLastMinute ? minutes - 1 : minutes;
      String price = changed ? "101.00" : "100.00";
      String rows =
          IntStream.range(0, Math.toIntExact(emitted))
              .mapToObj(index -> {
                Instant minute = query.start().plusSeconds(index * 60L);
                return """
                {"t":%d,"o":"%s","h":"%s","l":"%s","c":"%s","v":10,"dv":"1000","n":2,"bc":1}
                """
                    .formatted(
                        minute.getEpochSecond() * 1_000_000_000L, price, price, price, price);
              })
              .collect(Collectors.joining(","));
      String body =
          """
          {"ticker":"%s","start":"%s","end":"%s","cursor":null,"rows":[%s]}
          """
              .formatted(query.ticker(), query.start(), query.end(), rows);
      return new RawPage(
          RawPage.Status.OK,
          body.getBytes(StandardCharsets.UTF_8),
          query.requestIdentity(),
          query.ticker(),
          query.start(),
          query.end(),
          null);
    }
  }

  private static final class StubStager implements DatasetStager {
    private final MarketDataMetadata metadata;

    StubStager(MarketDataMetadata metadata) {
      this.metadata = metadata;
    }

    @Override
    public StagingResult stage(DatasetId id, Path artifact) {
      try (var stream = CanonicalM1.open(artifact, metadata)) {
        List<MinuteBar> bars = stream.toList();
        CoverageAssessment coverage = MinuteCoverage.assess(metadata, bars.stream());
        String digest =
            CanonicalM1.logicalDigest(bars, coverage, CanonicalM1.metadataDigest(metadata));
        return StagingResult.staged(new StagedDataset(id, digest, coverage));
      } catch (RuntimeException exception) {
        throw exception;
      }
    }

    @Override
    public StagingResult reconcile(DatasetId id, Path artifact) {
      return stage(id, artifact);
    }
  }

  private AcquisitionRunner runner(StubProvider provider) {
    return new AcquisitionRunner(
        (scope, at) -> {},
        provider,
        new RawPageArchive(root),
        new AcquisitionCheckpoint(root),
        metadata -> new StubStager(metadata),
        root,
        END.plusSeconds(3600),
        Clock.fixed(AS_OF, ZoneOffset.UTC));
  }

  private AcquisitionRunner runner(StubProvider provider, Path gapFillSnapshotDirectory) {
    return new AcquisitionRunner(
        (scope, at) -> {},
        provider,
        new RawPageArchive(root),
        new AcquisitionCheckpoint(root),
        metadata -> new StubStager(metadata),
        root,
        END.plusSeconds(3600),
        Clock.fixed(AS_OF, ZoneOffset.UTC),
        gapFillSnapshotDirectory);
  }

  @Test
  void directLineageVerifiesGapFilledDataset() throws Exception {
    StubProvider provider = new StubProvider();
    provider.omitLastMinute = true;
    Path snapshot = writeGapSnapshot(START.plusSeconds(60));
    AcquisitionRunner runner = runner(provider, snapshot);
    AcquisitionPlan gapPlan = plan("plan-gap", "fp-gap", "ESM1");
    DatasetId gapId = new DatasetId("dataset-gap");
    CollectionOutcome outcome = runner.collect(gapPlan, gapId);
    assertEquals(AcquisitionLifecycle.STAGED, outcome.state(), () -> String.valueOf(outcome));
    StagedDataset staged = outcome.staging().staged();
    D4LineageVerifier verifier = new D4LineageVerifier(root);
    PublicationEvidence.Lineage lineage = verifier.verify(gapPlan, staged);
    assertEquals(PublicationEvidence.LineageKind.DIRECT, lineage.kind());
    assertEquals(gapId.value(), lineage.datasetId());
    assertEquals(staged.digest(), lineage.logicalDigest());
  }

  private Path writeGapSnapshot(Instant minute) throws IOException {
    Path directory = root.resolve("gap-snapshot");
    Files.createDirectories(directory.resolve("raw"));
    byte[] raw = "raw-databento-fixture".getBytes(StandardCharsets.UTF_8);
    Files.write(directory.resolve("raw/window-1.dbn"), raw);
    long nanos = Math.multiplyExact(minute.getEpochSecond(), 1_000_000_000L);
    long openRaw = 100_000_000_000L;
    String csv =
        "window,instrument_id,ts_event_ns,ts_event_utc,open_raw,high_raw,low_raw,close_raw,volume,publisher_id,rtype,ts_out,ts_index\n"
            + String.join(
                ",",
                "window-1",
                "42005283",
                Long.toString(nanos),
                minute.toString(),
                Long.toString(openRaw),
                Long.toString(openRaw + 1_000_000_000L),
                Long.toString(openRaw - 1_000_000_000L),
                Long.toString(openRaw),
                "10",
                "1",
                "OHLCV_1M",
                "18446744073709551615",
                Long.toString(nanos))
            + "\n";
    byte[] barsBytes = csv.getBytes(StandardCharsets.UTF_8);
    Files.write(directory.resolve("bars.csv"), barsBytes);
    String metadata =
        """
        {"provider":"databento","role":"independent_comparison_snapshot_not_fill_or_repair",
         "dataset":"GLBX.MDP3","schema":"ohlcv-1m","raw_symbol":"ESZ6",
         "confirmed_instrument_id":42005283,
         "bars_csv":{"file":"bars.csv","row_count":1,"sha256":"%s"},
         "files":{"raw/window-1.dbn":"%s"}}
        """
            .formatted(AcquisitionFiles.digest(barsBytes), AcquisitionFiles.digest(raw));
    Files.writeString(directory.resolve("metadata.json"), metadata, StandardCharsets.UTF_8);
    return directory;
  }

  @Test
  void requiresVerifiedDatasetBoundArchiveAndRefreshLineage() throws Exception {
    StubProvider provider = new StubProvider();
    AcquisitionRunner runner = runner(provider);
    AcquisitionPlan directPlan = plan("plan-direct", "fp-direct", "ESM1");
    DatasetId directId = new DatasetId("dataset-direct");
    CollectionOutcome direct = runner.collect(directPlan, directId);
    assertEquals(AcquisitionLifecycle.STAGED, direct.state(), () -> String.valueOf(direct));
    StagedDataset staged = direct.staging().staged();
    D4LineageVerifier verifier = new D4LineageVerifier(root);

    PublicationEvidence.Lineage directLineage = verifier.verify(directPlan, staged);
    assertEquals(PublicationEvidence.LineageKind.DIRECT, directLineage.kind());
    assertEquals("plan-direct", directLineage.planId());
    assertEquals("fp-direct", directLineage.planFingerprint());
    assertTrue(directLineage.archiveManifestDigest().matches("[0-9a-f]{64}"));
    assertNotNull(directLineage.receiptId());
    assertTrue(directLineage.receiptDigest().matches("[0-9a-f]{64}"));
    assertEquals(directId.value(), directLineage.datasetId());
    assertEquals(staged.digest(), directLineage.logicalDigest());
    assertEquals("DIRECT", directLineage.approvalStatus());
    assertNull(directLineage.previousPlanId());

    AcquisitionPlan nextPlan = plan("plan-refresh", "fp-refresh", "ESM1");
    DatasetId refreshedId = new DatasetId("dataset-refreshed");
    CollectionOutcome unchanged =
        runner.refresh(directPlan, nextPlan, refreshedId, Duration.ofSeconds(60));
    assertEquals(AcquisitionLifecycle.STAGED, unchanged.state(), () -> String.valueOf(unchanged));
    StagedDataset refreshed = unchanged.staging().staged();
    PublicationEvidence.Lineage unchangedLineage = verifier.verify(nextPlan, refreshed);
    assertEquals(PublicationEvidence.LineageKind.REFRESH, unchangedLineage.kind());
    assertEquals("UNCHANGED", unchangedLineage.approvalStatus());
    assertEquals("plan-direct", unchangedLineage.previousPlanId());
    assertEquals(directId.value(), unchangedLineage.previousDatasetId());
    assertEquals(staged.digest(), unchangedLineage.previousLogicalDigest());
    assertNull(unchangedLineage.revisionDigest());

    StubProvider changedProvider = new StubProvider();
    changedProvider.changed = true;
    AcquisitionRunner changedRunner = runner(changedProvider);
    AcquisitionPlan changedNext = plan("plan-changed", "fp-changed", "ESM1");
    DatasetId changedId = new DatasetId("dataset-changed");
    CollectionOutcome pending =
        changedRunner.refresh(directPlan, changedNext, changedId, Duration.ofSeconds(60));
    assertEquals(
        AcquisitionLifecycle.PENDING_REVIEW, pending.state(), () -> String.valueOf(pending));
    String refreshId = RevisionEvidence.refreshId(changedNext, changedId);
    assertTrue(changedRunner.approveRefresh(refreshId, "reviewer", true));
    CollectionOutcome approved =
        changedRunner.refresh(directPlan, changedNext, changedId, Duration.ofSeconds(60));
    assertEquals(AcquisitionLifecycle.STAGED, approved.state(), () -> String.valueOf(approved));
    StagedDataset approvedStage = approved.staging().staged();
    PublicationEvidence.Lineage approvedLineage = verifier.verify(changedNext, approvedStage);
    assertEquals(PublicationEvidence.LineageKind.REFRESH, approvedLineage.kind());
    assertEquals("APPROVED", approvedLineage.approvalStatus());
    assertNotNull(approvedLineage.revisionDigest());
    assertEquals("plan-direct", approvedLineage.previousPlanId());
    assertEquals(directId.value(), approvedLineage.previousDatasetId());
    assertEquals(staged.digest(), approvedLineage.previousLogicalDigest());

    RevisionEvidence revision = RevisionEvidence.read(root, refreshId).orElseThrow();
    RevisionEvidence pendingRevision =
        new RevisionEvidence(
            revision.refreshPlanId(),
            revision.previousPlanId(),
            revision.previousDatasetId(),
            revision.newPlanId(),
            revision.newDatasetId(),
            revision.previousLogicalDigest(),
            revision.newLogicalDigest(),
            revision.overlap(),
            revision.changedKeyCount(),
            revision.changedKeyDigest(),
            RevisionEvidence.ApprovalStatus.PENDING_REVIEW,
            null,
            null);
    RevisionEvidence.write(root, pendingRevision);
    SnapshotException unapproved =
        assertThrows(SnapshotException.class, () -> verifier.verify(changedNext, approvedStage));
    assertEquals("MD_SNAPSHOT_INVALID", unapproved.category());
  }

  @FunctionalInterface
  private interface Tamper {
    void apply(Path root) throws Exception;
  }

  private record RefreshSetup(AcquisitionPlan plan, StagedDataset staged, String refreshId) {}

  private RefreshSetup setupRefresh(boolean changed) throws Exception {
    AcquisitionRunner directRunner = runner(new StubProvider());
    AcquisitionPlan directPlan = plan("plan-direct", "fp-direct", "ESM1");
    DatasetId directId = new DatasetId("dataset-direct");
    CollectionOutcome direct = directRunner.collect(directPlan, directId);
    assertEquals(AcquisitionLifecycle.STAGED, direct.state(), () -> String.valueOf(direct));
    AcquisitionPlan nextPlan = plan("plan-refresh", "fp-refresh", "ESM1");
    DatasetId refreshedId = new DatasetId("dataset-refreshed");
    StubProvider refreshProvider = new StubProvider();
    refreshProvider.changed = changed;
    AcquisitionRunner refreshRunner = runner(refreshProvider);
    String refreshId = RevisionEvidence.refreshId(nextPlan, refreshedId);
    if (!changed) {
      CollectionOutcome unchanged =
          refreshRunner.refresh(directPlan, nextPlan, refreshedId, Duration.ofSeconds(60));
      assertEquals(AcquisitionLifecycle.STAGED, unchanged.state(), () -> String.valueOf(unchanged));
      return new RefreshSetup(nextPlan, unchanged.staging().staged(), refreshId);
    }
    CollectionOutcome pending =
        refreshRunner.refresh(directPlan, nextPlan, refreshedId, Duration.ofSeconds(60));
    assertEquals(
        AcquisitionLifecycle.PENDING_REVIEW, pending.state(), () -> String.valueOf(pending));
    assertTrue(refreshRunner.approveRefresh(refreshId, "reviewer", true));
    CollectionOutcome approved =
        refreshRunner.refresh(directPlan, nextPlan, refreshedId, Duration.ofSeconds(60));
    assertEquals(AcquisitionLifecycle.STAGED, approved.state(), () -> String.valueOf(approved));
    return new RefreshSetup(nextPlan, approved.staging().staged(), refreshId);
  }

  static Stream<Arguments> refreshTamperCases() {
    return Stream.of("unchanged", "approved")
        .flatMap(mode ->
            Stream.of("raw-object", "provenance", "checkpoint")
                .map(tamper ->
                    Arguments.of(mode + " refresh " + tamper, mode.equals("approved"), tamper)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("refreshTamperCases")
  void rejectsTamperedRefreshLineage(String name, boolean changed, String tamper) throws Exception {
    RefreshSetup setup = setupRefresh(changed);
    D4LineageVerifier verifier = new D4LineageVerifier(root);
    assertNotNull(verifier.verify(setup.plan(), setup.staged()));
    String refreshFingerprint =
        new AcquisitionCheckpoint(root).load(setup.refreshId()).orElseThrow().requestFingerprint();
    switch (tamper) {
      case "raw-object" -> {
        Path provenanceFile = firstFile(root.resolve("raw-meta").resolve(refreshFingerprint));
        String digest =
            AcquisitionFiles.JSON
                .readTree(Files.readAllBytes(provenanceFile))
                .path("responseDigest")
                .asText();
        Files.writeString(root.resolve("raw").resolve(digest + ".json"), "tampered-sentinel");
      }
      case "provenance" -> {
        Path provenanceFile = firstFile(root.resolve("raw-meta").resolve(refreshFingerprint));
        Files.writeString(provenanceFile, "{\"planId\":\"tampered\"}");
      }
      case "checkpoint" -> {
        Path checkpoint = root.resolve("checkpoints").resolve(setup.refreshId() + ".json");
        Files.writeString(checkpoint, "{\"payload\":{\"planId\":\"tampered\"}}");
      }
      default -> throw new AssertionError(tamper);
    }
    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> verifier.verify(setup.plan(), setup.staged()));
    assertEquals("MD_SNAPSHOT_INVALID", failure.category());
    assertFalse(failure.getMessage().contains("sentinel"));
  }

  private static Path firstFile(Path directory) throws IOException {
    try (var files = Files.list(directory)) {
      return files.filter(Files::isRegularFile).findFirst().orElseThrow();
    }
  }

  @Test
  void directLineageReplayChecksRevocationBeforeEachArchivePage() throws Exception {
    AcquisitionRunner runner = runner(new StubProvider());
    AcquisitionPlan directPlan = plan("plan-revoked", "fp-revoked", "ESM1");
    DatasetId directId = new DatasetId("dataset-revoked");
    CollectionOutcome outcome = runner.collect(directPlan, directId);
    assertEquals(AcquisitionLifecycle.STAGED, outcome.state(), () -> String.valueOf(outcome));
    StagedDataset staged = outcome.staging().staged();
    AtomicInteger checks = new AtomicInteger();
    RevocationGate revocations =
        id -> {
          if (checks.incrementAndGet() > 4) {
            throw new DataAccessDeniedException(DataAccessDeniedException.Reason.REVOKED);
          }
        };
    D4LineageVerifier verifier = new D4LineageVerifier(root, revocations);

    SnapshotException denied =
        assertThrows(SnapshotException.class, () -> verifier.verify(directPlan, staged));

    assertEquals("DATA_ACCESS_DENIED", denied.category());
    assertEquals(5, checks.get());
  }

  @Test
  void rejectsTamperedArchiveReceiptReferenceAndLogicalDigest() throws Exception {
    verifyDirectTamper();
    assertTamperFails(
        directRoot -> writeAllRawObject(directRoot, "tampered raw bytes " + "sentinel"));
    assertTamperFails(directRoot ->
        Files.writeString(
            directRoot.resolve("collections").resolve("plan-1.json"),
            "{\"payload\":{\"datasetId\":\"other\"},\"digest\":\"bad\"}"));
    assertTamperFails(directRoot -> {
      Path checkpoint = directRoot.resolve("checkpoints").resolve("plan-1.json");
      String content = Files.readString(checkpoint);
      String altered = content.replace("\"planId\":\"plan-1\"", "\"planId\":\"plan-x\"");
      if (altered.equals(content)) {
        throw new AssertionError("checkpoint did not contain expected plan reference");
      }
      Files.writeString(checkpoint, altered);
    });
    assertTamperFails(directRoot -> {
      Path partition =
          Files.walk(directRoot.resolve("artifacts"))
              .filter(Files::isRegularFile)
              .filter(path -> path.toString().endsWith(".csv"))
              .findFirst()
              .orElseThrow();
      String content = Files.readString(partition);
      Files.writeString(partition, content + "tampered-sentinel\n");
    });
  }

  private void verifyDirectTamper() throws Exception {
    StubProvider provider = new StubProvider();
    AcquisitionRunner runner = runner(provider);
    AcquisitionPlan plan = plan("plan-direct", "fp-direct", "ESM1");
    DatasetId id = new DatasetId("dataset-direct");
    CollectionOutcome outcome = runner.collect(plan, id);
    assertEquals(AcquisitionLifecycle.STAGED, outcome.state(), () -> String.valueOf(outcome));
    StagedDataset staged = outcome.staging().staged();
    D4LineageVerifier verifier = new D4LineageVerifier(root);
    PublicationEvidence.Lineage lineage = verifier.verify(plan, staged);
    assertNotNull(lineage);
    SnapshotException wrongDigest =
        assertThrows(
            SnapshotException.class,
            () -> verifier.verify(plan, new StagedDataset(id, "b".repeat(64), staged.coverage())));
    assertEquals("MD_SNAPSHOT_INVALID", wrongDigest.category());
  }

  private void assertTamperFails(Tamper tamper) throws Exception {
    Path tamperRoot = Files.createTempDirectory(root, "tamper-");
    StubProvider provider = new StubProvider();
    AcquisitionRunner runner =
        new AcquisitionRunner(
            (scope, at) -> {},
            provider,
            new RawPageArchive(tamperRoot),
            new AcquisitionCheckpoint(tamperRoot),
            metadata -> new StubStager(metadata),
            tamperRoot,
            END.plusSeconds(3600),
            Clock.fixed(AS_OF, ZoneOffset.UTC));
    AcquisitionPlan plan = plan("plan-1", "fp-1", "ESM1");
    DatasetId id = new DatasetId("dataset-1");
    CollectionOutcome outcome = runner.collect(plan, id);
    assertEquals(AcquisitionLifecycle.STAGED, outcome.state(), () -> String.valueOf(outcome));
    StagedDataset staged = outcome.staging().staged();
    tamper.apply(tamperRoot);
    D4LineageVerifier verifier = new D4LineageVerifier(tamperRoot);
    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> verifier.verify(plan, staged));
    assertEquals("MD_SNAPSHOT_INVALID", failure.category());
    assertFalse(failure.getMessage().contains("sentinel"));
  }

  private static void writeAllRawObject(Path tamperRoot, String content) throws IOException {
    try (var files = Files.list(tamperRoot.resolve("raw"))) {
      for (Path path : files.toList()) {
        Files.writeString(path, content);
      }
    }
  }
}
