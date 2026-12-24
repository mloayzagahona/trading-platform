package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.StagedDataset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Canonical content-digest construction for snapshot publication evidence.
 *
 * <p>The `CanonicalM1` manifest's coverage block intentionally stays five-key (`expected`,
 * `observed`, `verifiedNoTrade`, `scheduledClosure`, `unknown`); the publication-evidence content
 * digest hashes all six coverage components including `documentedHalt`. The asymmetry is by design
 * (SPEC-M1-PUB-001 §11 F3, ruling 2026-12-23).
 */
final class PublicationContentDigest {
  static final String EVIDENCE_PREFIX = "d4-snapshot-evidence/v2\n";

  private PublicationContentDigest() {}

  static String contentDigest(
      String profileId,
      StagedDataset staged,
      PublicationEvidence evidence,
      PublicationEvidence.Rights rights,
      String calendarIdentity) {
    StringBuilder sb = new StringBuilder(EVIDENCE_PREFIX);
    field(sb, "profileId", profileId);
    field(sb, "datasetId", staged.id().value());
    field(sb, "m1LogicalDigest", staged.digest());
    CoverageAssessment coverage = staged.coverage();
    field(sb, "m1Expected", Long.toString(coverage.expectedTradingMinutes()));
    field(sb, "m1Observed", Long.toString(coverage.observedMinutes()));
    field(sb, "m1NoTrade", Long.toString(coverage.verifiedNoTradeMinutes()));
    field(sb, "m1Closure", Long.toString(coverage.scheduledClosureMinutes()));
    field(sb, "m1Unknown", Long.toString(coverage.unknownMinutes()));
    field(sb, "m1DocumentedHalt", Long.toString(coverage.documentedHaltMinutes()));
    field(sb, "rightsReference", evidence.rightsReference());
    field(sb, "rightsSource", rights.source());
    field(sb, "rightsAccount", rights.account());
    field(sb, "rightsValidFrom", rights.validFrom().toString());
    field(sb, "rightsValidUntil", rights.validUntil().toString());
    field(sb, "lineageKind", evidence.lineage().kind().name());
    field(sb, "planId", evidence.lineage().planId());
    field(sb, "planFingerprint", evidence.lineage().planFingerprint());
    field(sb, "archiveManifestDigest", evidence.lineage().archiveManifestDigest());
    field(sb, "receiptId", evidence.lineage().receiptId());
    field(sb, "receiptDigest", evidence.lineage().receiptDigest());
    field(sb, "lineageDatasetId", evidence.lineage().datasetId());
    field(sb, "lineageLogicalDigest", evidence.lineage().logicalDigest());
    field(
        sb,
        "previousPlanId",
        evidence.lineage().previousPlanId() == null ? "N" : evidence.lineage().previousPlanId());
    field(
        sb,
        "previousDatasetId",
        evidence.lineage().previousDatasetId() == null
            ? "N"
            : evidence.lineage().previousDatasetId());
    field(
        sb,
        "previousLogicalDigest",
        evidence.lineage().previousLogicalDigest() == null
            ? "N"
            : evidence.lineage().previousLogicalDigest());
    field(
        sb,
        "revisionId",
        evidence.lineage().revisionId() == null ? "N" : evidence.lineage().revisionId());
    field(
        sb,
        "revisionDigest",
        evidence.lineage().revisionDigest() == null ? "N" : evidence.lineage().revisionDigest());
    field(
        sb,
        "approvalStatus",
        evidence.lineage().approvalStatus() == null ? "N" : evidence.lineage().approvalStatus());
    field(sb, "scheduleVersion", evidence.scheduleVersion());
    field(sb, "scheduleHash", evidence.scheduleHash());
    field(sb, "calendarIdentity", calendarIdentity);
    field(sb, "calendarDigest", evidence.calendarDigest());
    field(sb, "mappingDigest", evidence.mappingDigest());
    field(sb, "parityDigest", evidence.parityDigest());
    field(sb, "policyDigest", evidence.policyDigest());
    field(sb, "rollAttestationDigest", evidence.rollAttestationDigest());
    field(sb, "eligibilityDigest", evidence.eligibilityDigest());
    return sha256(sb.toString());
  }

  private static void field(StringBuilder sb, String name, String value) {
    sb.append(name).append('=').append(value.length()).append(':').append(value).append('\n');
  }

  static String sha256(String payload) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(payload.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 unavailable", exception);
    }
  }
}
