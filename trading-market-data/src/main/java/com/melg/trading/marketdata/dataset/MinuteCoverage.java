package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Strict coverage classification over frozen metadata and bars. */
public final class MinuteCoverage {
  private MinuteCoverage() {}

  public static CoverageAssessment assess(
      MarketDataMetadata metadata, java.util.stream.Stream<MinuteBar> bars) {
    Objects.requireNonNull(metadata, "metadata");
    Objects.requireNonNull(bars, "bars");
    Map<String, Map<Instant, MarketDataMetadata.NoTradeEvidence.Kind>> evidenceByContract =
        new HashMap<>();
    for (var evidence : metadata.noTradeEvidence()) {
      evidenceByContract
          .computeIfAbsent(evidence.contractId(), unused -> new HashMap<>())
          .putIfAbsent(evidence.minuteStart(), evidence.kind());
    }
    Map<String, Set<Long>> observedKeys = new HashMap<>();
    bars.sequential()
        .forEach(bar ->
            observedKeys
                .computeIfAbsent(bar.contractId(), unused -> new HashSet<>())
                .add(bar.barStart().getEpochSecond()));

    long expected = 0;
    long observed = 0;
    long noTrade = 0;
    long closure = 0;
    long unknown = 0;
    for (MarketDataMetadata.CoverageWindow window : metadata.windows()) {
      Instant minute = window.start().truncatedTo(ChronoUnit.MINUTES);
      var evidence = evidenceByContract.getOrDefault(window.contractId(), Map.of());
      var observedMinutes = observedKeys.getOrDefault(window.contractId(), Set.of());
      while (minute.isBefore(window.end())) {
        expected++;
        var kind = evidence.get(minute);
        boolean observedThisMinute = observedMinutes.contains(minute.getEpochSecond());
        if (kind == MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE) {
          if (observedThisMinute) {
            unknown++;
          } else {
            closure++;
          }
        } else if (kind == MarketDataMetadata.NoTradeEvidence.Kind.NO_TRADE) {
          noTrade++;
        } else if (observedThisMinute) {
          observed++;
        } else {
          unknown++;
        }
        minute = minute.plusSeconds(60);
      }
    }
    return new CoverageAssessment(expected, observed, noTrade, closure, unknown);
  }
}
