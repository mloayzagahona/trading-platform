package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.StrictEligibility;
import java.time.Instant;
import java.util.List;

/** Canonical decision, projection, and roll-attestation digests. */
final class RollDigests {
  private RollDigests() {}

  static String decisionsDigest(List<RollDecision> decisions) {
    StringBuilder sb = new StringBuilder(RollPayloadSupport.DECISIONS_PREFIX);
    for (RollDecision decision : decisions) {
      RollPayloadSupport.field(sb, "root", decision.root());
      RollPayloadSupport.nullable(sb, "prior", decision.priorContractId());
      RollPayloadSupport.nullable(sb, "selected", decision.selectedContractId());
      RollPayloadSupport.field(sb, "decisionTime", decision.decisionTime().toString());
      RollPayloadSupport.field(sb, "effectiveTime", decision.effectiveTime().toString());
      RollPayloadSupport.nullableLong(sb, "priorVolume", decision.priorVolume());
      RollPayloadSupport.nullableLong(sb, "selectedVolume", decision.selectedVolume());
      RollPayloadSupport.field(sb, "reason", decision.reason());
      RollPayloadSupport.field(
          sb, "references", Integer.toString(decision.evidenceReferences().size()));
      for (String reference : decision.evidenceReferences()) {
        RollPayloadSupport.field(sb, "reference", reference);
      }
      RollPayloadSupport.field(sb, "policyDigest", decision.policyDigest());
      RollPayloadSupport.field(sb, "unavailable", Boolean.toString(decision.unavailable()));
    }
    return RollPayloadSupport.sha256(sb.toString());
  }

  static String projectionDigest(List<StrictEligibility> projection) {
    StringBuilder sb = new StringBuilder(RollPayloadSupport.ELIGIBILITY_PREFIX);
    for (StrictEligibility item : projection) {
      RollPayloadSupport.field(sb, "contract", item.bucket().contractId());
      RollPayloadSupport.field(sb, "frame", item.bucket().frame().name());
      RollPayloadSupport.field(sb, "bucketStart", item.bucket().start().toString());
      RollPayloadSupport.field(sb, "root", item.root());
      RollPayloadSupport.field(sb, "eligible", Boolean.toString(item.eligible()));
      RollPayloadSupport.field(sb, "reason", item.reason());
      RollPayloadSupport.nullable(sb, "decisionReference", item.decisionReference());
    }
    return RollPayloadSupport.sha256(sb.toString());
  }

  static String rollAttestationDigest(
      String schemaVersion,
      String policyVersion,
      String policyDigest,
      String mappingDigest,
      Instant closedThrough,
      String decisionsDigest,
      String projectionDigest) {
    StringBuilder sb = new StringBuilder(RollPayloadSupport.ATTESTATION_PREFIX);
    RollPayloadSupport.field(sb, "schemaVersion", schemaVersion);
    RollPayloadSupport.field(sb, "policyVersion", policyVersion);
    RollPayloadSupport.field(sb, "policyDigest", policyDigest);
    RollPayloadSupport.field(sb, "mappingDigest", mappingDigest);
    RollPayloadSupport.field(sb, "closedThrough", closedThrough.toString());
    RollPayloadSupport.field(sb, "decisionsDigest", decisionsDigest);
    RollPayloadSupport.field(sb, "projectionDigest", projectionDigest);
    return RollPayloadSupport.sha256(sb.toString());
  }
}
