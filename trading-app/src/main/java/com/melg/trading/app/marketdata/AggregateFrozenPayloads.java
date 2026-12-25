package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.CoverageWindow;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.core.marketdata.MarketDataMetadata.ScheduleVersion;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Decodes frozen M1 metadata and coverage evidence. */
final class AggregateFrozenPayloads {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private AggregateFrozenPayloads() {}

  static MarketDataMetadata metadataFromFrozen(String frozen) {
    JsonNode root = JSON.readTree(frozen);
    List<ContractTick> contracts = new ArrayList<>();
    for (JsonNode node : root.path("contracts")) {
      contracts.add(
          new ContractTick(
              node.path("root").asText(),
              node.path("venue").asText(),
              node.path("ticker").asText(),
              node.path("contractId").asText(),
              new BigDecimal(node.path("tickSize").asText())));
    }
    List<CoverageWindow> windows = new ArrayList<>();
    for (JsonNode node : root.path("windows")) {
      windows.add(
          new CoverageWindow(
              node.path("contractId").asText(),
              Instant.parse(node.path("start").asText()),
              Instant.parse(node.path("end").asText())));
    }
    JsonNode scheduleNode = root.path("schedule");
    ScheduleVersion schedule =
        new ScheduleVersion(
            scheduleNode.path("version").asText(),
            Instant.parse(scheduleNode.path("start").asText()),
            Instant.parse(scheduleNode.path("end").asText()));
    List<NoTradeEvidence> evidence = new ArrayList<>();
    for (JsonNode node : root.path("noTradeEvidence")) {
      evidence.add(
          new NoTradeEvidence(
              node.path("contractId").asText(),
              Instant.parse(node.path("minuteStart").asText()),
              NoTradeEvidence.Kind.valueOf(node.path("kind").asText()),
              node.path("reason").asText()));
    }
    Map<String, String> hashes = new LinkedHashMap<>();
    JsonNode hashNode = root.path("manifestHashes");
    if (hashNode.isObject()) {
      @SuppressWarnings("unchecked")
      Map<String, Object> raw = JSON.readValue(hashNode.toString(), Map.class);
      for (Map.Entry<String, Object> entry : raw.entrySet()) {
        hashes.put(entry.getKey(), String.valueOf(entry.getValue()));
      }
    }
    MarketDataMetadata.Rights rights =
        new MarketDataMetadata.Rights(
            textOrBlank(root, "rightsReference"),
            textOrBlank(root, "rightsSource"),
            textOrBlank(root, "rightsAccount"));
    return new MarketDataMetadata(
        root.path("sourceIdentity").asText(),
        contracts,
        windows,
        schedule,
        evidence,
        hashes,
        rights,
        gapFillFromFrozen(root.path("gapFill")));
  }

  /**
   * Rebuilds the gap-fill lineage block written by the stager's {@code frozenMetadataJson} (the
   * {@code CanonicalM1.gapFillLineage} shape). The canonical metadata digest includes this block
   * whenever {@code gapFill} is non-null, so dropping it here would make the aggregate-parity
   * seam's recomputed digest differ from the staging-time digest for every gap-filled dataset.
   * Absent or non-object keys decode to null, preserving pre-gap-fill frozen payloads.
   */
  private static MarketDataMetadata.GapFill gapFillFromFrozen(JsonNode node) {
    if (!node.isObject()) {
      return null;
    }
    List<MarketDataMetadata.GapFill.CoveredRange> coveredRanges = new ArrayList<>();
    for (JsonNode range : node.path("covered_ranges")) {
      coveredRanges.add(
          new MarketDataMetadata.GapFill.CoveredRange(
              Instant.parse(range.path("start").asText()),
              Instant.parse(range.path("end").asText())));
    }
    Map<String, String> rawFileSha256 = new LinkedHashMap<>();
    JsonNode raw = node.path("raw_file_sha256");
    if (raw.isObject()) {
      @SuppressWarnings("unchecked")
      Map<String, Object> map = JSON.readValue(raw.toString(), Map.class);
      for (Map.Entry<String, Object> entry : map.entrySet()) {
        rawFileSha256.put(entry.getKey(), String.valueOf(entry.getValue()));
      }
    }
    return new MarketDataMetadata.GapFill(
        node.path("usage").asText(),
        node.path("provider").asText(),
        node.path("dataset").asText(),
        node.path("schema").asText(),
        node.path("symbol").asText(),
        node.path("instrument_id").asText(),
        node.path("snapshot_metadata_sha256").asText(),
        node.path("bars_csv_sha256").asText(),
        node.path("bars_csv_row_count").asInt(),
        rawFileSha256,
        coveredRanges,
        node.path("filled_bar_count").asInt(),
        node.path("original_role").asText(),
        node.path("rights_label").asText());
  }

  private static String textOrBlank(JsonNode root, String field) {
    JsonNode node = root.path(field);
    return node.isTextual() ? node.asText() : "";
  }

  static CoverageAssessment coverageFromJson(String json) {
    @SuppressWarnings("unchecked")
    Map<String, Object> map = JSON.readValue(json, Map.class);
    // Pre-halt frozen generations predate the documentedHalt key; absence means zero.
    Object documentedHalt = map.get("documentedHalt");
    return new CoverageAssessment(
        ((Number) map.get("expected")).longValue(),
        ((Number) map.get("observed")).longValue(),
        ((Number) map.get("verifiedNoTrade")).longValue(),
        ((Number) map.get("scheduledClosure")).longValue(),
        ((Number) map.get("unknown")).longValue(),
        documentedHalt == null ? 0L : ((Number) documentedHalt).longValue());
  }
}
