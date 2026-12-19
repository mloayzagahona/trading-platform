package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Half-open reuse and re-fetch segments of a new frozen window. */
public record RefreshWindow(List<PlannedRange> reuseRanges, List<PlannedRange> refetchRanges) {
  public RefreshWindow {
    reuseRanges = List.copyOf(reuseRanges);
    refetchRanges = List.copyOf(refetchRanges);
  }

  public static RefreshWindow forPlan(
      AcquisitionPlan next, AcquisitionPlan previous, Duration overlap) {
    PlannedRange common = intersection(next.actualCoverage(), previous.actualCoverage());
    PlannedRange review = reviewRange(next, previous, overlap);
    if (common == null) return new RefreshWindow(List.of(), List.of(next.actualCoverage()));
    var reuse = new ArrayList<PlannedRange>(2);
    var refetch = new ArrayList<PlannedRange>(3);
    add(refetch, next.windowStart(), common.startInclusive());
    if (review == null) {
      reuse.add(common);
    } else {
      refetch.add(review);
      add(reuse, common.startInclusive(), review.startInclusive());
      add(reuse, review.endExclusive(), common.endExclusive());
    }
    add(refetch, common.endExclusive(), next.windowEnd());
    return new RefreshWindow(reuse, refetch);
  }

  static PlannedRange reviewRange(
      AcquisitionPlan next, AcquisitionPlan previous, Duration overlap) {
    if (overlap.isNegative() || overlap.getNano() != 0 || overlap.getSeconds() % 60 != 0) {
      throw new IllegalArgumentException(
          "Refresh overlap must be a nonnegative whole number of minutes");
    }
    if (overlap.isZero()) return null;
    Instant end =
        overlap.compareTo(Duration.between(next.windowStart(), next.windowEnd())) >= 0
            ? next.windowEnd()
            : next.windowStart().plus(overlap);
    return intersection(new PlannedRange(next.windowStart(), end), previous.actualCoverage());
  }

  private static PlannedRange intersection(PlannedRange a, PlannedRange b) {
    Instant start =
        a.startInclusive().isAfter(b.startInclusive()) ? a.startInclusive() : b.startInclusive();
    Instant end = a.endExclusive().isBefore(b.endExclusive()) ? a.endExclusive() : b.endExclusive();
    return start.isBefore(end) ? new PlannedRange(start, end) : null;
  }

  static boolean contains(PlannedRange range, Instant time) {
    return range != null
        && !time.isBefore(range.startInclusive())
        && time.isBefore(range.endExclusive());
  }

  private static void add(List<PlannedRange> ranges, Instant start, Instant end) {
    if (start.isBefore(end)) ranges.add(new PlannedRange(start, end));
  }
}
