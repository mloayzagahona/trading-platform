package com.melg.trading.app.marketdata;

import static com.melg.trading.app.marketdata.SnapshotJsonFields.array;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.bool;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.corrupt;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.coverage;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.instant;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.nullableInstant;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.nullableLong;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.nullableText;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.objectField;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.requireObject;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.summaries;
import static com.melg.trading.app.marketdata.SnapshotJsonFields.text;

import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import com.melg.trading.core.marketdata.SnapshotMetadata.CalendarInfo;
import com.melg.trading.core.marketdata.StrictEligibility;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Decodes the controlled snapshot_metadata JSON document into core metadata. */
final class SnapshotMetadataCodec {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private SnapshotMetadataCodec() {}

  static SnapshotMetadata decode(String json) {
    JsonNode root = JSON.readTree(json);
    if (root == null || !root.isObject()) {
      throw corrupt("snapshot_metadata");
    }
    List<ContractTick> contracts = new ArrayList<>();
    for (JsonNode node : array(root, "contracts")) {
      requireObject(node, "contract");
      contracts.add(
          new ContractTick(
              text(node, "root"),
              text(node, "venue"),
              text(node, "ticker"),
              text(node, "contractId"),
              new BigDecimal(text(node, "tickSize"))));
    }
    List<CalendarInfo> calendars = new ArrayList<>();
    for (JsonNode node : array(root, "calendars")) {
      requireObject(node, "calendar");
      calendars.add(
          new CalendarInfo(
              text(node, "root"), text(node, "version"), text(node, "digest"), text(node, "zone")));
    }
    List<BucketSummary> definitions = summaries(array(root, "definitions"));
    List<BucketSummary> m1Definitions = summaries(array(root, "m1_definitions"));
    List<RollDecision> rollDecisions = new ArrayList<>();
    for (JsonNode node : array(root, "roll_decisions")) {
      requireObject(node, "roll decision");
      List<String> references = new ArrayList<>();
      for (JsonNode reference : array(node, "evidence_references")) {
        if (!reference.isString() || reference.asText().isBlank()) {
          throw corrupt("evidence_references");
        }
        references.add(reference.asText());
      }
      rollDecisions.add(
          new RollDecision(
              text(node, "root"),
              nullableText(node, "prior_contract_id"),
              nullableText(node, "selected_contract_id"),
              instant(node, "decision_time"),
              instant(node, "effective_time"),
              nullableLong(node, "prior_volume"),
              nullableLong(node, "selected_volume"),
              text(node, "reason"),
              references,
              text(node, "policy_digest")));
    }
    List<StrictEligibility> projection = new ArrayList<>();
    for (JsonNode node : array(root, "eligibility_projection")) {
      requireObject(node, "eligibility projection");
      Key key =
          new Key(
              text(node, "contract_id"),
              MarketFrame.valueOf(text(node, "frame")),
              instant(node, "bucket_start"));
      projection.add(
          new StrictEligibility(
              key,
              text(node, "root"),
              bool(node, "eligible"),
              text(node, "reason"),
              nullableText(node, "decision_reference")));
    }
    return new SnapshotMetadata(
        text(root, "profile_id"),
        new DatasetId(text(root, "dataset_id")),
        text(root, "source_identity"),
        text(root, "schedule_version"),
        text(root, "schedule_hash"),
        text(root, "rights_reference"),
        text(root, "rights_source"),
        text(root, "rights_account"),
        nullableInstant(root, "rights_valid_from"),
        nullableInstant(root, "rights_valid_until"),
        text(root, "content_digest"),
        text(root, "lineage_kind"),
        text(root, "plan_id"),
        text(root, "plan_fingerprint"),
        text(root, "archive_manifest_digest"),
        text(root, "receipt_id"),
        text(root, "receipt_digest"),
        nullableText(root, "previous_plan_id"),
        nullableText(root, "previous_dataset_id"),
        nullableText(root, "previous_logical_digest"),
        nullableText(root, "revision_id"),
        nullableText(root, "revision_digest"),
        nullableText(root, "approval_status"),
        text(root, "calendar_identity"),
        text(root, "calendar_digest"),
        text(root, "mapping_digest"),
        text(root, "parity_digest"),
        text(root, "policy_digest"),
        text(root, "roll_attestation_digest"),
        text(root, "eligibility_digest"),
        text(root, "m1_logical_digest"),
        coverage(objectField(root, "m1_coverage")),
        contracts,
        calendars,
        definitions,
        m1Definitions,
        rollDecisions,
        projection);
  }
}
