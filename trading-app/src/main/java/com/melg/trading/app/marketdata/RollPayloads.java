package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.StrictEligibility;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Serialization and decoding facade for D4 roll preparation. */
final class RollPayloads {
  private RollPayloads() {}

  static List<ReducedBucket> reducedBucketsFromRows(List<ControlledAggregateSql.Row> rows) {
    return RollEvidenceDecoders.reducedBucketsFromRows(rows);
  }

  static List<CalendarDefinition> calendarsFromRows(List<ControlledRollSql.CalendarRow> rows) {
    return RollEvidenceDecoders.calendarsFromRows(rows);
  }

  static String decisionsDigest(List<RollDecision> decisions) {
    return RollDigests.decisionsDigest(decisions);
  }

  static String projectionDigest(List<StrictEligibility> projection) {
    return RollDigests.projectionDigest(projection);
  }

  static String rollAttestationDigest(
      String schemaVersion,
      String policyVersion,
      String policyDigest,
      String mappingDigest,
      Instant closedThrough,
      String decisionsDigest,
      String projectionDigest) {
    return RollDigests.rollAttestationDigest(
        schemaVersion,
        policyVersion,
        policyDigest,
        mappingDigest,
        closedThrough,
        decisionsDigest,
        projectionDigest);
  }

  static String policyJson(RollPolicy policy) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("version", policy.version());
    payload.put("digest", policy.digest());
    payload.put("warmup_sessions", policy.warmupSessions());
    List<Map<String, Object>> candidates = new ArrayList<>();
    for (Candidate candidate : policy.candidates()) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("root", candidate.root());
      item.put("contract_id", candidate.contractId());
      item.put("expiry", candidate.expiry().toString());
      item.put("listing_start", candidate.listing().startInclusive().toString());
      item.put("listing_end", candidate.listing().endExclusive().toString());
      item.put("approved_cutoff", candidate.approvedCutoff());
      item.put("cutoff_reference", candidate.cutoffReference());
      item.put("cutoff_kind", candidate.cutoffKind());
      candidates.add(item);
    }
    payload.put("candidates", candidates);
    return RollPayloadSupport.JSON.writeValueAsString(payload);
  }

  static String decisionsJson(List<RollDecision> decisions) {
    List<Map<String, Object>> payload = new ArrayList<>();
    int sequence = 0;
    for (RollDecision decision : decisions) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("sequence", sequence++);
      item.put("root", decision.root());
      item.put("prior_contract_id", decision.priorContractId());
      item.put("selected_contract_id", decision.selectedContractId());
      item.put("decision_time", decision.decisionTime().toString());
      item.put("effective_time", decision.effectiveTime().toString());
      item.put("prior_volume", decision.priorVolume());
      item.put("selected_volume", decision.selectedVolume());
      item.put("reason", decision.reason());
      item.put("evidence_references", decision.evidenceReferences());
      item.put("policy_digest", decision.policyDigest());
      item.put("unavailable", decision.unavailable());
      payload.add(item);
    }
    return RollPayloadSupport.JSON.writeValueAsString(payload);
  }

  static String projectionJson(List<StrictEligibility> projection) {
    List<Map<String, Object>> payload = new ArrayList<>();
    for (StrictEligibility item : projection) {
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.put("contract_id", item.bucket().contractId());
      entry.put("frame", item.bucket().frame().name());
      entry.put("bucket_start", item.bucket().start().toString());
      entry.put("root", item.root());
      entry.put("eligible", item.eligible());
      entry.put("reason", item.reason());
      entry.put("decision_reference", item.decisionReference());
      payload.add(entry);
    }
    return RollPayloadSupport.JSON.writeValueAsString(payload);
  }
}
