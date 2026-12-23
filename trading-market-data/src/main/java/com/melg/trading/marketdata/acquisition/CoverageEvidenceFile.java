package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_METADATA_UNKNOWN;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** Reads caller-supplied coverage corroboration intervals beneath the acquisition root. */
final class CoverageEvidenceFile {
  static final String FILE_NAME = "coverage-evidence.json";
  private static final Set<String> ENTRY_FIELDS =
      Set.of(
          "contractId",
          "minuteStart",
          "minuteEnd",
          "kind",
          "reason",
          "sourceRef",
          "recordedBy",
          "recordedAt");

  private CoverageEvidenceFile() {}

  static List<NoTradeEvidence> read(Path root, AcquisitionPlan plan, DatasetId datasetId)
      throws IOException {
    Path path = root.resolve(FILE_NAME);
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return List.of();
    JsonNode document;
    try {
      document = AcquisitionFiles.JSON.readTree(AcquisitionFiles.read(path));
    } catch (JacksonException e) {
      throw invalid();
    }
    if (!document.isObject()) throw invalid();
    if (document.path("schemaVersion").asInt(-1) != 1) throw invalid();
    if (!datasetId.value().equals(document.path("datasetId").asText(""))) throw invalid();
    JsonNode entries = document.path("entries");
    if (!entries.isArray()) throw invalid();
    var candidates = new HashSet<String>();
    for (ContractCandidate candidate : plan.candidates()) {
      candidates.add(candidate.contractId());
    }
    var evidence = new ArrayList<NoTradeEvidence>();
    for (JsonNode entry : entries) {
      if (!entry.isObject()) throw invalid();
      for (var field : entry.propertyNames()) {
        if (!ENTRY_FIELDS.contains(field)) throw invalid();
      }
      String contractId = entry.path("contractId").asText("");
      String reason = entry.path("reason").asText("");
      String sourceRef = entry.path("sourceRef").asText("");
      String recordedBy = entry.path("recordedBy").asText("");
      String recordedAt = entry.path("recordedAt").asText("");
      if (!candidates.contains(contractId)
          || reason.isBlank()
          || sourceRef.isBlank()
          || recordedBy.isBlank()
          || recordedAt.isBlank()) throw invalid();
      NoTradeEvidence.Kind kind;
      String declaredKind = entry.path("kind").asText("");
      if ("DOCUMENTED_HALT".equals(declaredKind)) {
        kind = NoTradeEvidence.Kind.DOCUMENTED_HALT;
      } else if ("VERIFIED_NO_TRADE".equals(declaredKind)) {
        kind = NoTradeEvidence.Kind.NO_TRADE;
      } else {
        throw invalid();
      }
      Instant start;
      Instant end;
      try {
        start = Instant.parse(entry.path("minuteStart").asText(""));
        end = Instant.parse(entry.path("minuteEnd").asText(""));
      } catch (DateTimeException e) {
        throw invalid();
      }
      if (!start.isBefore(end)
          || start.getNano() != 0
          || end.getNano() != 0
          || start.getEpochSecond() % 60 != 0
          || end.getEpochSecond() % 60 != 0
          || start.isBefore(plan.windowStart())
          || end.isAfter(plan.windowEnd())) throw invalid();
      for (Instant minute = start; minute.isBefore(end); minute = minute.plusSeconds(60)) {
        evidence.add(new NoTradeEvidence(contractId, minute, kind, reason));
      }
    }
    return List.copyOf(evidence);
  }

  private static AcquisitionException invalid() {
    return new AcquisitionException(MD_METADATA_UNKNOWN, "Invalid coverage evidence file");
  }
}
