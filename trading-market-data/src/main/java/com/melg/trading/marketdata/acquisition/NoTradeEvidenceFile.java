package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_METADATA_UNKNOWN;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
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
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** Reads caller-supplied affirmative no-trade intervals beneath the acquisition root. */
final class NoTradeEvidenceFile {
  static final String FILE_NAME = "no-trade-evidence.json";

  private NoTradeEvidenceFile() {}

  static List<NoTradeEvidence> read(Path root, AcquisitionPlan plan) throws IOException {
    Path path = root.resolve(FILE_NAME);
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return List.of();
    JsonNode array;
    try {
      array = AcquisitionFiles.JSON.readTree(AcquisitionFiles.read(path));
    } catch (JacksonException e) {
      throw invalid();
    }
    if (!array.isArray()) throw invalid();
    var candidates = new HashSet<String>();
    for (ContractCandidate candidate : plan.candidates()) {
      candidates.add(candidate.contractId());
    }
    var evidence = new ArrayList<NoTradeEvidence>();
    for (JsonNode node : array) {
      String contractId = node.path("contractId").asText("");
      String reason = node.path("reason").asText("");
      if (!candidates.contains(contractId) || reason.isBlank()) throw invalid();
      Instant start;
      Instant end;
      try {
        start = Instant.parse(node.path("start").asText(""));
        end = Instant.parse(node.path("end").asText(""));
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
        evidence.add(
            new NoTradeEvidence(contractId, minute, NoTradeEvidence.Kind.NO_TRADE, reason));
      }
    }
    return List.copyOf(evidence);
  }

  private static AcquisitionException invalid() {
    return new AcquisitionException(MD_METADATA_UNKNOWN, "Invalid no-trade evidence file");
  }
}
