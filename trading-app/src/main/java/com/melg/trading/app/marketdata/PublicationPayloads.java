package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.StagedDataset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Canonical serialization and content digest helpers for snapshot publication evidence. */
final class PublicationPayloads {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String EVIDENCE_PREFIX = "d4-snapshot-evidence/v1\n";

  private PublicationPayloads() {}

  static String calendarIdentity(List<ControlledRollSql.CalendarRow> rows) {
    return rows.stream()
        .sorted(java.util.Comparator.comparing(ControlledRollSql.CalendarRow::root))
        .map(row -> row.root() + "|" + row.version() + "|" + row.digest() + "|" + row.zone())
        .collect(java.util.stream.Collectors.joining("\n"));
  }

  static String calendarDigest(String identity) {
    return PublicationContentDigest.sha256(identity);
  }

  static String contentDigest(
      String profileId,
      StagedDataset staged,
      PublicationEvidence evidence,
      PublicationEvidence.Rights rights,
      String calendarIdentity) {
    return PublicationContentDigest.contentDigest(
        profileId, staged, evidence, rights, calendarIdentity);
  }

  static String evidenceJson(
      String profileId,
      StagedDataset staged,
      PublicationEvidence evidence,
      PublicationEvidence.Rights rights,
      String calendarIdentity,
      String contentDigest) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("profile_id", profileId);
    payload.put("rights_reference", evidence.rightsReference());
    payload.put("rights_source", rights.source());
    payload.put("rights_account", rights.account());
    payload.put("rights_valid_from", rights.validFrom().toString());
    payload.put("rights_valid_until", rights.validUntil().toString());
    PublicationEvidence.Lineage lineage = evidence.lineage();
    payload.put("lineage_kind", lineage.kind().name());
    payload.put("plan_id", lineage.planId());
    payload.put("plan_fingerprint", lineage.planFingerprint());
    payload.put("archive_manifest_digest", lineage.archiveManifestDigest());
    payload.put("receipt_id", lineage.receiptId());
    payload.put("receipt_digest", lineage.receiptDigest());
    payload.put("lineage_dataset_id", lineage.datasetId());
    payload.put("lineage_logical_digest", lineage.logicalDigest());
    payload.put("previous_plan_id", lineage.previousPlanId());
    payload.put("previous_dataset_id", lineage.previousDatasetId());
    payload.put("previous_logical_digest", lineage.previousLogicalDigest());
    payload.put("revision_id", lineage.revisionId());
    payload.put("revision_digest", lineage.revisionDigest());
    payload.put("approval_status", lineage.approvalStatus());
    payload.put("schedule_version", evidence.scheduleVersion());
    payload.put("schedule_hash", evidence.scheduleHash());
    payload.put("calendar_identity", calendarIdentity);
    payload.put("calendar_digest", evidence.calendarDigest());
    payload.put("mapping_digest", evidence.mappingDigest());
    payload.put("parity_digest", evidence.parityDigest());
    payload.put("policy_digest", evidence.policyDigest());
    payload.put("roll_attestation_digest", evidence.rollAttestationDigest());
    payload.put("eligibility_digest", evidence.eligibilityDigest());
    payload.put("m1_logical_digest", staged.digest());
    Map<String, Object> coverage = new LinkedHashMap<>();
    CoverageAssessment c = staged.coverage();
    coverage.put("expected", c.expectedTradingMinutes());
    coverage.put("observed", c.observedMinutes());
    coverage.put("verifiedNoTrade", c.verifiedNoTradeMinutes());
    coverage.put("scheduledClosure", c.scheduledClosureMinutes());
    coverage.put("unknown", c.unknownMinutes());
    coverage.put("documentedHalt", c.documentedHaltMinutes());
    payload.put("m1_coverage", coverage);
    payload.put("content_digest", contentDigest);
    return JSON.writeValueAsString(payload);
  }
}
