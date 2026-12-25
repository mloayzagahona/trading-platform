package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class SnapshotMetadataCodecTest {
  private static final String VALID =
      """
      {
        "profile_id": "profile-1",
        "dataset_id": "dataset-1",
        "source_identity": "source-1",
        "schedule_version": "2026.12",
        "schedule_hash": "hash-1",
        "rights_reference": "rights-1",
        "rights_source": "source-1",
        "rights_account": "account-1",
        "rights_valid_from": "2026-12-01T00:00:00Z",
        "rights_valid_until": "2027-12-31T00:00:00Z",
        "content_digest": "content-1",
        "lineage_kind": "DIRECT",
        "plan_id": "plan-1",
        "plan_fingerprint": "fingerprint-1",
        "archive_manifest_digest": "manifest-1",
        "receipt_id": "receipt-1",
        "receipt_digest": "receipt-digest-1",
        "previous_plan_id": null,
        "previous_dataset_id": null,
        "previous_logical_digest": null,
        "revision_id": null,
        "revision_digest": null,
        "approval_status": null,
        "calendar_identity": "ES|2026.12|digest|America/New_York",
        "calendar_digest": "calendar-digest",
        "mapping_digest": "mapping-digest",
        "parity_digest": "parity-digest",
        "policy_digest": "policy-digest",
        "roll_attestation_digest": "roll-digest",
        "eligibility_digest": "eligibility-digest",
        "m1_logical_digest": "m1-digest",
        "m1_coverage": {
          "expected": 2,
          "observed": 2,
          "verifiedNoTrade": 0,
          "scheduledClosure": 0,
          "unknown": 0
        },
        "contracts": [],
        "calendars": [],
        "definitions": [],
        "m1_definitions": [],
        "roll_decisions": [],
        "eligibility_projection": []
      }
      """;

  @Test
  void decodesExactScalarValues() {
    SnapshotMetadata metadata = SnapshotMetadataCodec.decode(VALID);
    assertEquals("profile-1", metadata.profileId());
    assertEquals("dataset-1", metadata.datasetId().value());
    assertEquals("DIRECT", metadata.lineageKind());
    assertEquals("calendar-digest", metadata.calendarDigest());
    assertEquals(new CoverageAssessment(2, 2, 0, 0, 0, 0L), metadata.m1Coverage());
    // Forward-compat pin: window keys present in the payload decode to their instants.
    assertEquals(Instant.parse("2026-12-01T00:00:00Z"), metadata.rightsValidFrom());
    assertEquals(Instant.parse("2027-12-31T00:00:00Z"), metadata.rightsValidUntil());
  }

  @Test
  void absentRightsWindowsDecodeToNull() {
    String withoutWindows =
        VALID
            .replace("\"rights_valid_from\": \"2026-12-01T00:00:00Z\",", "")
            .replace("\"rights_valid_until\": \"2027-12-31T00:00:00Z\",", "");
    SnapshotMetadata metadata = SnapshotMetadataCodec.decode(withoutWindows);
    assertNull(metadata.rightsValidFrom());
    assertNull(metadata.rightsValidUntil());
    assertEquals("profile-1", metadata.profileId());
  }

  @Test
  void rejectsMissingOrInvalidRequiredFields() {
    assertRejected(VALID.replace("\"rights_source\": \"source-1\",", ""));
    assertRejected(VALID.replace("\"rights_source\": \"source-1\"", "\"rights_source\": \"\""));
    assertRejected(VALID.replace("\"rights_reference\": \"rights-1\"", "\"rights_reference\": 1"));
    assertRejected(VALID.replace("\"schedule_version\": \"2026.12\",", ""));
    assertRejected(VALID.replace("\"approval_status\": null,", ""));
    assertRejected(VALID.replace("\"contracts\": [],", ""));
    assertRejected(VALID.replace("\"unknown\": 0", "\"unexpected\": 0"));
    assertRejected(
        VALID.replace(
            "\"rights_valid_from\": \"2026-12-01T00:00:00Z\"",
            "\"rights_valid_from\": \"not-an-instant\""));
  }

  @Test
  void rejectsMalformedArrayEntriesAndNegativeVolumes() {
    assertRejected(
        VALID.replace(
            "\"contracts\": [],",
            "\"contracts\": [{\"root\": \"ES\", \"venue\": \"CME\", \"ticker\": \"ES\"}],"));
    assertRejected(
        VALID.replace("\"definitions\": [],", "\"definitions\": [{\"contract_id\": \"ESM1\"}],"));
    assertRejected(
        VALID.replace(
            "\"eligibility_projection\": []",
            "\"eligibility_projection\": [{\"contract_id\": \"ESM1\"}],"));
    assertRejected(
        VALID.replace(
            "\"roll_decisions\": [],",
            """
            "roll_decisions": [{
              "root": "ES",
              "prior_contract_id": null,
              "selected_contract_id": "ESM1",
              "decision_time": "2026-12-18T14:30:00Z",
              "effective_time": "2026-12-18T14:30:00Z",
              "prior_volume": -1,
              "selected_volume": 1,
              "reason": "WARMUP_SELECTED",
              "evidence_references": [],
              "policy_digest": "policy-digest"
            }],\
            """));
  }

  private static void assertRejected(String json) {
    assertThrows(RuntimeException.class, () -> SnapshotMetadataCodec.decode(json));
  }
}
