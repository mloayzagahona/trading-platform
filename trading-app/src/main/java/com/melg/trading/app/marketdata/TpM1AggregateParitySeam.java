package com.melg.trading.app.marketdata;

import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.TradingDateBounds;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.io.IOException;

/**
 * Fail-closed aggregate-parity gate applied after sanitization when staging reports STAGED: it
 * reloads the pinned calendar with the same deterministic inputs acquisition used, prepares the
 * seven frames through {@link TpM1AggregateGeneration}, and attaches the returned parity digest to
 * the outcome. A preparation failure — or an absent generator on a writer-shaped composition —
 * fails closed under {@value #AGGREGATE_PARITY_INVALID} while retaining the committed staging
 * evidence, so an un-aggregated STAGED outcome can never escape silently.
 */
final class TpM1AggregateParitySeam {
  static final String AGGREGATE_PARITY_INVALID = "AGGREGATE_PARITY_INVALID";
  static final String SANITIZED_REASON = "Aggregate preparation failed";

  private final TpM1AggregateGeneration generation;

  /** Accepts an absent generator and fails closed when a STAGED outcome arrives. */
  TpM1AggregateParitySeam(TpM1AggregateGeneration generation) {
    this.generation = generation;
  }

  CollectionOutcome applyStaged(TpM1Acquisition.Request request, CollectionOutcome staged) {
    if (generation == null) return aggregateFailure(staged);
    try {
      YamlExchangeCalendar calendar =
          CalendarLoader.loadPinned(request.calendarFile(), request.calendarDigest());
      TradingDateBounds.Result bounds = TradingDateBounds.resolve(calendar, request.tradingDates());
      return staged.withAggregateParityDigest(
          generation.generate(
              staged.staging().staged(), calendar, bounds.startInclusive(), bounds.endExclusive()));
    } catch (IOException | RuntimeException e) {
      return aggregateFailure(staged);
    }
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
