package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.TradingDateBounds;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/**
 * Fail-closed aggregate-parity gate applied after sanitization when staging reports STAGED: it
 * reloads the pinned calendar with the same deterministic inputs acquisition used, derives the
 * single contract root from the frozen plan the runner used — the product identity the dated
 * calendar must resolve under, never the calendar document's exchange-level id — prepares the seven
 * frames through {@link TpM1AggregateGeneration}, and attaches the returned parity digest to the
 * outcome. A preparation failure — or an absent generator on a writer-shaped composition — fails
 * closed under {@value #AGGREGATE_PARITY_INVALID} while retaining the committed staging evidence,
 * so an un-aggregated STAGED outcome can never escape silently.
 */
final class TpM1AggregateParitySeam {
  static final String AGGREGATE_PARITY_INVALID = "AGGREGATE_PARITY_INVALID";
  static final String SANITIZED_REASON = "Aggregate preparation failed";

  private final TpM1AggregateGeneration generation;

  /** Accepts an absent generator and fails closed when a STAGED outcome arrives. */
  TpM1AggregateParitySeam(TpM1AggregateGeneration generation) {
    this.generation = generation;
  }

  CollectionOutcome applyStaged(
      TpM1Acquisition.Request request, CollectionOutcome staged, AcquisitionPlan plan) {
    if (generation == null) return aggregateFailure(staged);
    try {
      YamlExchangeCalendar calendar =
          CalendarLoader.loadPinned(request.calendarFile(), request.calendarDigest());
      TradingDateBounds.Result bounds = TradingDateBounds.resolve(calendar, request.tradingDates());
      String root = contractRoot(plan);
      return staged.withAggregateParityDigest(
          generation.generate(
              staged.staging().staged(),
              calendar,
              root,
              bounds.startInclusive(),
              bounds.endExclusive()));
    } catch (IOException | RuntimeException e) {
      return aggregateFailure(staged);
    }
  }

  /** The frozen plan's single contract root; anything else fails closed under the seam's catch. */
  private static String contractRoot(AcquisitionPlan plan) {
    if (plan == null) {
      throw new IllegalArgumentException("frozen acquisition plan is missing");
    }
    Set<String> roots = new HashSet<>();
    for (AcquisitionPlan.ContractCandidate candidate : plan.candidates()) {
      roots.add(candidate.root());
    }
    if (roots.size() != 1) {
      throw new IllegalArgumentException("aggregate parity requires exactly one contract root");
    }
    return roots.iterator().next();
  }

  private static CollectionOutcome aggregateFailure(CollectionOutcome staged) {
    return new CollectionOutcome(
        AcquisitionLifecycle.FAILED,
        AGGREGATE_PARITY_INVALID,
        SANITIZED_REASON,
        staged.datasetId(),
        staged.canonicalDigest(),
        staged.staging(),
        null,
        null);
  }
}
