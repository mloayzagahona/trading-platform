package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.CANDIDATES;
import static com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.END;
import static com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.ID;
import static com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.START;
import static com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.plan;
import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Pins the operator-supplied coverage-evidence loader and its runner merge. */
class CoverageEvidenceFileTest {
  private static final String REASON = "market condition notice";
  private static final String SOURCE_REF = "notice-2026-12-15-001";
  private static final String RECORDED_BY = "ops-desk-1";
  private static final String RECORDED_AT = "2026-12-15T17:30:00Z";
  private static final String NQ_CONTRACT = CANDIDATES.getFirst().contractId();
  private static final String ES_CONTRACT = CANDIDATES.get(1).contractId();

  @TempDir Path root;
  final AcquisitionPlan plan = plan("plan-1", "fp-1", START, END);

  @Test
  void validCoverageFileExpandsHalfOpenRangesPerMinuteAndMergesIntoMetadata() throws IOException {
    write(
        document(
            entry(NQ_CONTRACT, minute(60), minute(180), "DOCUMENTED_HALT"),
            entry(ES_CONTRACT, minute(60), minute(240), "VERIFIED_NO_TRADE")));
    var expected =
        List.of(
            new NoTradeEvidence(
                NQ_CONTRACT, START.plusSeconds(60), NoTradeEvidence.Kind.DOCUMENTED_HALT, REASON),
            new NoTradeEvidence(
                NQ_CONTRACT, START.plusSeconds(120), NoTradeEvidence.Kind.DOCUMENTED_HALT, REASON),
            new NoTradeEvidence(
                ES_CONTRACT, START.plusSeconds(60), NoTradeEvidence.Kind.NO_TRADE, REASON),
            new NoTradeEvidence(
                ES_CONTRACT, START.plusSeconds(120), NoTradeEvidence.Kind.NO_TRADE, REASON),
            new NoTradeEvidence(
                ES_CONTRACT, START.plusSeconds(180), NoTradeEvidence.Kind.NO_TRADE, REASON));
    assertEquals(expected, CoverageEvidenceFile.read(root, plan, ID));
    var merged = AcquisitionRunner.metadata(plan, root, ID).noTradeEvidence();
    assertTrue(merged.containsAll(expected));
    assertEquals(
        2, merged.stream().filter(e -> e.kind() == NoTradeEvidence.Kind.DOCUMENTED_HALT).count());
    assertEquals(3, merged.stream().filter(e -> e.kind() == NoTradeEvidence.Kind.NO_TRADE).count());
    assertEquals(5, merged.size());
  }

  @Test
  void absentCoverageFileYieldsEmptyListAndLeavesMetadataUnchanged() throws IOException {
    assertEquals(List.of(), CoverageEvidenceFile.read(root, plan, ID));
    assertTrue(AcquisitionRunner.metadata(plan, root, ID).noTradeEvidence().isEmpty());
  }

  @Test
  void malformedJsonRejected() throws IOException {
    assertInvalidCoverage("{\"schemaVersion\":1,\"datasetId\":\"dataset-1\",\"entries\":");
  }

  @Test
  void wrongStructureRejected() throws IOException {
    assertInvalidCoverage("[{\"schemaVersion\":1}]");
    assertInvalidCoverage("{\"schemaVersion\":1,\"datasetId\":\"dataset-1\"}");
    assertInvalidCoverage("{\"schemaVersion\":1,\"datasetId\":\"dataset-1\",\"entries\":{}}");
  }

  @Test
  void schemaVersionOtherThanOneRejected() throws IOException {
    assertInvalidCoverage("{\"datasetId\":\"dataset-1\",\"entries\":[]}");
    assertInvalidCoverage("{\"schemaVersion\":2,\"datasetId\":\"dataset-1\",\"entries\":[]}");
  }

  @Test
  void mismatchedDatasetIdRejected() throws IOException {
    assertInvalidCoverage("{\"schemaVersion\":1,\"datasetId\":\"dataset-2\",\"entries\":[]}");
    assertInvalidCoverage("{\"schemaVersion\":1,\"entries\":[]}");
  }

  @Test
  void unknownContractRejected() throws IOException {
    assertInvalidCoverage(document(entry("ZZZZ", minute(60), minute(120), "DOCUMENTED_HALT")));
  }

  @Test
  void offMinuteBoundsRejected() throws IOException {
    assertInvalidCoverage(
        document(entry(NQ_CONTRACT, "2026-12-15T18:01:00.500Z", minute(180), "DOCUMENTED_HALT")));
    assertInvalidCoverage(
        document(entry(NQ_CONTRACT, minute(60), "2026-12-15T18:03:00.500Z", "DOCUMENTED_HALT")));
    assertInvalidCoverage(
        document(entry(NQ_CONTRACT, "2026-12-15T18:01:30Z", minute(180), "DOCUMENTED_HALT")));
    assertInvalidCoverage(
        document(entry(NQ_CONTRACT, minute(60), "2026-12-15T18:03:30Z", "DOCUMENTED_HALT")));
  }

  @Test
  void rangesOutsidePlanWindowRejected() throws IOException {
    assertInvalidCoverage(
        document(entry(NQ_CONTRACT, "2026-12-15T17:59:00Z", minute(120), "DOCUMENTED_HALT")));
    assertInvalidCoverage(
        document(entry(NQ_CONTRACT, minute(60), "2026-12-15T18:05:00Z", "DOCUMENTED_HALT")));
  }

  @Test
  void blankReasonRejected() throws IOException {
    assertInvalidCoverage(
        document(
            baseEntry(NQ_CONTRACT).replace("\"reason\":\"" + REASON + "\"", "\"reason\":\"\"")));
  }

  @Test
  void blankSourceRefRejected() throws IOException {
    assertInvalidCoverage(
        document(
            baseEntry(NQ_CONTRACT)
                .replace("\"sourceRef\":\"" + SOURCE_REF + "\"", "\"sourceRef\":\"\"")));
  }

  @Test
  void blankRecordedByRejected() throws IOException {
    assertInvalidCoverage(
        document(
            baseEntry(NQ_CONTRACT)
                .replace("\"recordedBy\":\"" + RECORDED_BY + "\"", "\"recordedBy\":\"\"")));
  }

  @Test
  void blankRecordedAtRejected() throws IOException {
    assertInvalidCoverage(
        document(
            baseEntry(NQ_CONTRACT)
                .replace("\"recordedAt\":\"" + RECORDED_AT + "\"", "\"recordedAt\":\"\"")));
  }

  @Test
  void fieldsOutsideAllowlistRejected() throws IOException {
    assertInvalidCoverage(document(baseEntry(NQ_CONTRACT).replace("}", ",\"price\":\"100\"}")));
    assertInvalidCoverage(
        document(baseEntry(NQ_CONTRACT).replace("}", ",\"payload\":{\"open\":100}")));
  }

  @Test
  void nonIncreasingRangeRejected() throws IOException {
    assertInvalidCoverage(document(entry(NQ_CONTRACT, minute(60), minute(60), "DOCUMENTED_HALT")));
    assertInvalidCoverage(document(entry(NQ_CONTRACT, minute(120), minute(60), "DOCUMENTED_HALT")));
  }

  @Test
  void scheduledClosureKindForbidden() throws IOException {
    assertInvalidCoverage(
        document(entry(NQ_CONTRACT, minute(60), minute(120), "SCHEDULED_CLOSURE")));
  }

  @Test
  void conflictingKindsAcrossEvidenceFilesRejected() throws IOException {
    Files.writeString(
        root.resolve("no-trade-evidence.json"),
        "[{\"contractId\":\""
            + NQ_CONTRACT
            + "\",\"start\":\""
            + START.plusSeconds(60)
            + "\",\"end\":\""
            + START.plusSeconds(120)
            + "\",\"reason\":\"vendor quiet period\"}]");
    write(document(entry(NQ_CONTRACT, minute(60), minute(120), "DOCUMENTED_HALT")));
    AcquisitionException error =
        assertThrows(AcquisitionException.class, () -> AcquisitionRunner.metadata(plan, root, ID));
    assertEquals(AcquisitionException.Category.MD_METADATA_UNKNOWN, error.category());
    assertEquals("MD_METADATA_UNKNOWN: Conflicting evidence for one minute", error.getMessage());
  }

  private void write(String content) throws IOException {
    Files.writeString(root.resolve(CoverageEvidenceFile.FILE_NAME), content);
  }

  private void assertInvalidCoverage(String content) throws IOException {
    write(content);
    AcquisitionException error =
        assertThrows(AcquisitionException.class, () -> CoverageEvidenceFile.read(root, plan, ID));
    assertEquals(AcquisitionException.Category.MD_METADATA_UNKNOWN, error.category());
    assertEquals("MD_METADATA_UNKNOWN: Invalid coverage evidence file", error.getMessage());
  }

  private static String minute(int offsetSeconds) {
    return START.plusSeconds(offsetSeconds).toString();
  }

  private static String baseEntry(String contractId) {
    return entry(contractId, minute(60), minute(120), "DOCUMENTED_HALT");
  }

  private static String entry(
      String contractId, String minuteStart, String minuteEnd, String kind) {
    return ("{\"contractId\":\"%s\",\"minuteStart\":\"%s\",\"minuteEnd\":\"%s\",\"kind\":\"%s\","
            + "\"reason\":\"%s\",\"sourceRef\":\"%s\",\"recordedBy\":\"%s\",\"recordedAt\":\"%s\"}")
        .formatted(
            contractId, minuteStart, minuteEnd, kind, REASON, SOURCE_REF, RECORDED_BY, RECORDED_AT);
  }

  private static String document(String... entries) {
    return "{\"schemaVersion\":1,\"datasetId\":\""
        + ID.value()
        + "\",\"entries\":["
        + String.join(",", entries)
        + "]}";
  }
}
