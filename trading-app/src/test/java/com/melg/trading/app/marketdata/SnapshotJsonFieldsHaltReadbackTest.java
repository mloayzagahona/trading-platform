package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Halt-faithful readback pins for the F2 fold-in (SPEC-M1-PUB-001 REQ-M1PUB-014, BR-M1PUB-05): both
 * strict decode sites read documented-halt minutes where present and default to zero where absent
 * (pre-halt payloads) — never fabricated, never silently dropped.
 */
class SnapshotJsonFieldsHaltReadbackTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Test
  void coverageDecodesDocumentedHaltWhenPresent() {
    CoverageAssessment c =
        SnapshotJsonFields.coverage(
            parse(
                "{\"expected\":600,\"observed\":540,\"verifiedNoTrade\":30,"
                    + "\"scheduledClosure\":20,\"unknown\":10,\"documentedHalt\":42}"));
    assertEquals(42L, c.documentedHaltMinutes());
  }

  @Test
  void coverageDefaultsDocumentedHaltToZeroWhenAbsent() {
    CoverageAssessment c =
        SnapshotJsonFields.coverage(
            parse(
                "{\"expected\":600,\"observed\":540,\"verifiedNoTrade\":30,"
                    + "\"scheduledClosure\":20,\"unknown\":10}"));
    assertEquals(0L, c.documentedHaltMinutes());
  }

  @Test
  void summariesDecodeDocumentedHaltWhenPresent() {
    List<BucketSummary> summaries = SnapshotJsonFields.summaries(parse("[" + bucket(7) + "]"));
    assertEquals(1, summaries.size());
    assertEquals(7L, summaries.get(0).coverage().documentedHaltMinutes());
  }

  @Test
  void summariesDefaultHaltToZeroWhenAbsent() {
    List<BucketSummary> summaries = SnapshotJsonFields.summaries(parse("[" + bucket(null) + "]"));
    assertEquals(1, summaries.size());
    assertEquals(0L, summaries.get(0).coverage().documentedHaltMinutes());
  }

  private static JsonNode parse(String json) {
    return JSON.readTree(json);
  }

  /**
   * Producer-shaped bucket summary; a null halt omits the key entirely (W3: no producer emits it).
   */
  private static String bucket(Integer documentedHaltMinutes) {
    String halt =
        documentedHaltMinutes == null
            ? ""
            : ",\"documented_halt_minutes\":" + documentedHaltMinutes;
    return "{\"contract_id\":\"MNQZ6\",\"frame\":\"M1\","
        + "\"bucket_start\":\"2026-11-03T09:30:00-05:00\",\"root\":\"MNQ\","
        + "\"scheduled_start\":\"2026-11-03T09:30:00-05:00\","
        + "\"scheduled_end\":\"2026-11-03T16:00:00-05:00\","
        + "\"actual_end\":\"2026-11-03T16:00:00-05:00\","
        + "\"trading_date\":\"2026-11-03\",\"week_monday\":\"2026-11-02\","
        + "\"partial_range\":false,\"truncated\":false,\"has_candle\":true,"
        + "\"expected_trading_minutes\":600,\"observed_minutes\":540,"
        + "\"verified_no_trade_minutes\":30,\"scheduled_closure_minutes\":20,"
        + "\"unknown_minutes\":10"
        + halt
        + ",\"quality\":\"COMPLETE\"}";
  }
}
