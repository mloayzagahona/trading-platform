package com.melg.trading.app.baseline;

import com.melg.trading.backtesting.reporting.CanonicalHasher;
import java.time.Instant;

/**
 * Immutable frozen evaluation configuration for the TP-M1.5 November baseline run. Frozen before
 * any evaluation trade is inspected (REQ-TP15-001, D09). {@link #freezeHash()} covers only the nine
 * identity fields in canonical field order, excluding wall-clock, runtime IDs, and output paths
 * (INV-TP15-004); the rights reference is carried on the record (INV-TP15-005).
 */
public record FrozenEvaluationConfig(
    Instant evaluationStart,
    Instant evaluationEndExclusive,
    String datasetPlanId,
    String datasetId,
    String profileId,
    String profileVersion,
    String calendarDigest,
    String rightsReference,
    String costModelIdentity,
    Instant frozenAt) {

  /** Freezes the nine identity fields, stamping the operational {@code frozenAt} timestamp. */
  public static FrozenEvaluationConfig freeze(
      Instant evaluationStart,
      Instant evaluationEndExclusive,
      String datasetPlanId,
      String datasetId,
      String profileId,
      String profileVersion,
      String calendarDigest,
      String rightsReference,
      String costModelIdentity) {
    return new FrozenEvaluationConfig(
        evaluationStart,
        evaluationEndExclusive,
        datasetPlanId,
        datasetId,
        profileId,
        profileVersion,
        calendarDigest,
        rightsReference,
        costModelIdentity,
        Instant.now());
  }

  /** Deterministic lowercase-hex SHA-256 over the canonical field-ordered identity text. */
  public String freezeHash() {
    return CanonicalHasher.sha256(canonicalIdentityText());
  }

  private String canonicalIdentityText() {
    return "evaluationStart="
        + evaluationStart
        + "\nevaluationEndExclusive="
        + evaluationEndExclusive
        + "\ndatasetPlanId="
        + datasetPlanId
        + "\ndatasetId="
        + datasetId
        + "\nprofileId="
        + profileId
        + "\nprofileVersion="
        + profileVersion
        + "\ncalendarDigest="
        + calendarDigest
        + "\nrightsReference="
        + rightsReference
        + "\ncostModelIdentity="
        + costModelIdentity;
  }
}
