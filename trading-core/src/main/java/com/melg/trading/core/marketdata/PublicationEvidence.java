package com.melg.trading.core.marketdata;

import java.time.Instant;
import java.util.Objects;

/** Verifiable generation evidence package required for atomic snapshot publication. */
public record PublicationEvidence(
    String rightsReference,
    Lineage lineage,
    String scheduleVersion,
    String scheduleHash,
    String calendarDigest,
    String mappingDigest,
    String parityDigest,
    String policyDigest,
    String rollAttestationDigest,
    String eligibilityDigest) {
  public enum LineageKind {
    DIRECT,
    REFRESH
  }

  public record Lineage(
      LineageKind kind,
      String planId,
      String planFingerprint,
      String archiveManifestDigest,
      String receiptId,
      String receiptDigest,
      String datasetId,
      String logicalDigest,
      String previousPlanId,
      String previousDatasetId,
      String previousLogicalDigest,
      String revisionId,
      String revisionDigest,
      String approvalStatus) {
    public Lineage {
      Objects.requireNonNull(kind, "kind");
      Objects.requireNonNull(planId, "planId");
      Objects.requireNonNull(planFingerprint, "planFingerprint");
      Objects.requireNonNull(archiveManifestDigest, "archiveManifestDigest");
      Objects.requireNonNull(receiptId, "receiptId");
      Objects.requireNonNull(receiptDigest, "receiptDigest");
      Objects.requireNonNull(datasetId, "datasetId");
      Objects.requireNonNull(logicalDigest, "logicalDigest");
    }
  }

  public record Rights(
      String reference, String source, String account, Instant validFrom, Instant validUntil) {
    public Rights {
      Objects.requireNonNull(reference, "reference");
      Objects.requireNonNull(source, "source");
      Objects.requireNonNull(account, "account");
      Objects.requireNonNull(validFrom, "validFrom");
      Objects.requireNonNull(validUntil, "validUntil");
    }
  }

  public PublicationEvidence {
    Objects.requireNonNull(rightsReference, "rightsReference");
    Objects.requireNonNull(lineage, "lineage");
    Objects.requireNonNull(scheduleVersion, "scheduleVersion");
    Objects.requireNonNull(scheduleHash, "scheduleHash");
    Objects.requireNonNull(calendarDigest, "calendarDigest");
    Objects.requireNonNull(mappingDigest, "mappingDigest");
    Objects.requireNonNull(parityDigest, "parityDigest");
    Objects.requireNonNull(policyDigest, "policyDigest");
    Objects.requireNonNull(rollAttestationDigest, "rollAttestationDigest");
    Objects.requireNonNull(eligibilityDigest, "eligibilityDigest");
  }
}
