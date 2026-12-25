package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_RESPONSE_INVALID;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.CoverageWindow;
import com.melg.trading.core.marketdata.MarketDataMetadata.GapFill;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.core.marketdata.MinuteBar;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Merges validated Databento snapshot rows only into unresolved scheduled-open minutes. */
final class DatabentoGapFill {
  static final String SOURCE = "databento";
  static final String USAGE = "POC_UNLICENSED_GAP_FILL";
  static final String RIGHTS_LABEL = "POC_UNLICENSED_NOT_MASSIVE_LICENSED_CERTIFIED_OR_G2";

  record Result(Map<String, MinuteBar> bars, MarketDataMetadata metadata) {
    Result {
      bars = Map.copyOf(bars);
      Objects.requireNonNull(metadata, "metadata");
    }
  }

  private DatabentoGapFill() {}

  static DatabentoSnapshot.Snapshot read(Path snapshotDirectory) throws IOException {
    return DatabentoSnapshot.read(snapshotDirectory);
  }

  /**
   * Re-attaches the persisted gap-fill lineage to reconstructed metadata so verification paths
   * rebuild the canonical metadata the artifact was written with. Collection persists the verified
   * snapshot via {@link DatabentoSnapshot.Snapshot#copyTo}; merge accepts every snapshot row or
   * fails, so lineage re-derived from the persisted snapshot equals the lineage recorded at merge.
   */
  static MarketDataMetadata withPersistedLineage(MarketDataMetadata metadata, Path acquisitionRoot)
      throws IOException {
    Path evidence = DatabentoSnapshot.evidenceDirectory(acquisitionRoot);
    if (!Files.isDirectory(evidence)) return metadata;
    var snapshot = read(evidence);
    return metadata.withGapFill(lineage(snapshot, snapshot.rows()));
  }

  /**
   * Re-applies persisted gap-fill evidence to replayed rows so a lineage replay reconstructs the
   * same merged rows the artifact was written with. merge re-validates every snapshot row against
   * the plan, so tampered or stale evidence fails closed instead of silently diverging.
   */
  static Map<String, MinuteBar> applyPersisted(
      AcquisitionPlan plan,
      MarketDataMetadata metadata,
      Map<String, MinuteBar> existing,
      Path acquisitionRoot)
      throws IOException {
    Path evidence = DatabentoSnapshot.evidenceDirectory(acquisitionRoot);
    if (!Files.isDirectory(evidence)) return existing;
    var snapshot = read(evidence);
    return merge(plan, metadata, existing, snapshot).bars();
  }

  static Result merge(
      AcquisitionPlan plan,
      MarketDataMetadata metadata,
      Map<String, MinuteBar> existing,
      DatabentoSnapshot.Snapshot snapshot) {
    var candidates =
        plan.candidates().stream().filter(c -> snapshot.symbol().equals(c.ticker())).toList();
    if (candidates.size() != 1) {
      throw invalid("Gap-fill snapshot symbol does not match exactly one contract");
    }
    ContractCandidate candidate = candidates.getFirst();
    Map<String, Map<Instant, NoTradeEvidence.Kind>> evidence = new HashMap<>();
    for (var item : metadata.noTradeEvidence()) {
      evidence
          .computeIfAbsent(item.contractId(), unused -> new HashMap<>())
          .putIfAbsent(item.minuteStart(), item.kind());
    }
    Set<Instant> windowMinutes = new HashSet<>();
    for (CoverageWindow window : metadata.windows()) {
      if (!window.contractId().equals(candidate.contractId())) continue;
      Instant minute = window.start().truncatedTo(ChronoUnit.MINUTES);
      while (minute.isBefore(window.end())) {
        windowMinutes.add(minute);
        minute = minute.plusSeconds(60);
      }
    }
    Map<Instant, NoTradeEvidence.Kind> contractEvidence =
        evidence.getOrDefault(candidate.contractId(), Map.of());
    Map<String, MinuteBar> merged = new LinkedHashMap<>(existing);
    List<DatabentoBarsCsv.Row> accepted = new ArrayList<>();
    for (DatabentoBarsCsv.Row row : snapshot.rows()) {
      String key = candidate.contractId() + "@" + row.minute();
      if (merged.containsKey(key)) {
        throw invalid("Gap-fill row collides with an existing minute");
      }
      if (!windowMinutes.contains(row.minute())) {
        throw invalid("Gap-fill row is outside the declared coverage window");
      }
      if (contractEvidence.containsKey(row.minute())) {
        throw invalid("Gap-fill row targets a closure or evidence minute");
      }
      merged.put(key, row.toBar(candidate));
      accepted.add(row);
    }
    GapFill gapFill = lineage(snapshot, accepted);
    return new Result(merged, metadata.withGapFill(gapFill));
  }

  private static GapFill lineage(
      DatabentoSnapshot.Snapshot snapshot, List<DatabentoBarsCsv.Row> accepted) {
    return new GapFill(
        USAGE,
        snapshot.provider(),
        snapshot.dataset(),
        snapshot.schema(),
        snapshot.symbol(),
        snapshot.instrumentId(),
        snapshot.metadataSha256(),
        snapshot.barsCsvSha256(),
        snapshot.barCount(),
        snapshot.rawFileHashes(),
        coveredRanges(accepted),
        accepted.size(),
        snapshot.originalRole(),
        RIGHTS_LABEL);
  }

  private static List<GapFill.CoveredRange> coveredRanges(List<DatabentoBarsCsv.Row> rows) {
    List<Instant> minutes =
        rows.stream().map(DatabentoBarsCsv.Row::minute).sorted().distinct().toList();
    List<GapFill.CoveredRange> ranges = new ArrayList<>();
    Instant start = null;
    Instant previous = null;
    for (Instant minute : minutes) {
      if (start == null) {
        start = minute;
        previous = minute;
      } else if (previous.plusSeconds(60).equals(minute)) {
        previous = minute;
      } else {
        ranges.add(new GapFill.CoveredRange(start, previous.plusSeconds(60)));
        start = minute;
        previous = minute;
      }
    }
    if (start != null) ranges.add(new GapFill.CoveredRange(start, previous.plusSeconds(60)));
    return ranges;
  }

  static AcquisitionException invalid(String message) {
    return new AcquisitionException(MD_RESPONSE_INVALID, message);
  }
}
