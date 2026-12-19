package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Strict coverage classification over frozen metadata and bars. */
public final class MinuteCoverage {
  private MinuteCoverage() {}

  public static CoverageAssessment assess(
      MarketDataMetadata metadata, java.util.stream.Stream<MinuteBar> bars) {
    Objects.requireNonNull(metadata, "metadata");
    Objects.requireNonNull(bars, "bars");
    List<MinuteBar> materialized = bars.toList();
    Map<String, List<MarketDataMetadata.NoTradeEvidence>> evidenceByContract =
        metadata.noTradeEvidence().stream()
            .collect(Collectors.groupingBy(MarketDataMetadata.NoTradeEvidence::contractId));
    Set<String> observedKeys =
        materialized.stream()
            .map(b -> b.contractId() + "|" + b.barStart().getEpochSecond())
            .collect(Collectors.toSet());

    long expected = 0;
    long observed = 0;
    long noTrade = 0;
    long closure = 0;
    long unknown = 0;
    for (MarketDataMetadata.CoverageWindow window : metadata.windows()) {
      Instant minute = window.start().truncatedTo(ChronoUnit.MINUTES);
      while (minute.isBefore(window.end())) {
        expected++;
        boolean matched = false;
        for (MarketDataMetadata.NoTradeEvidence e :
            evidenceByContract.getOrDefault(window.contractId(), List.of())) {
          if (e.minuteStart().equals(minute)) {
            matched = true;
            if (e.kind() == MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE) {
              closure++;
            } else {
              noTrade++;
            }
            break;
          }
        }
        if (!matched) {
          if (observedKeys.contains(window.contractId() + "|" + minute.getEpochSecond())) {
            observed++;
          } else {
            unknown++;
          }
        }
        minute = minute.plusSeconds(60);
      }
    }
    return new CoverageAssessment(expected, observed, noTrade, closure, unknown);
  }
}
