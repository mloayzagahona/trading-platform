package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Effective coverage clipping and merging for one contract. */
final class ContractRangeMath {
  private ContractRangeMath() {}

  static List<PlannedRange> effectiveRanges(List<PlannedRange> windows, PlannedRange listing) {
    List<PlannedRange> clipped = new ArrayList<>();
    for (PlannedRange window : windows) {
      if (listing == null) {
        clipped.add(window);
        continue;
      }
      Instant start =
          window.startInclusive().isAfter(listing.startInclusive())
              ? window.startInclusive()
              : listing.startInclusive();
      Instant end =
          window.endExclusive().isBefore(listing.endExclusive())
              ? window.endExclusive()
              : listing.endExclusive();
      if (start.isBefore(end)) {
        clipped.add(new PlannedRange(start, end));
      }
    }
    return mergeRanges(clipped);
  }

  static List<PlannedRange> mergeRanges(List<PlannedRange> ranges) {
    List<PlannedRange> ordered =
        ranges.stream().sorted(Comparator.comparing(PlannedRange::startInclusive)).toList();
    List<PlannedRange> merged = new ArrayList<>();
    for (PlannedRange range : ordered) {
      if (merged.isEmpty() || range.startInclusive().isAfter(merged.getLast().endExclusive())) {
        merged.add(range);
      } else {
        PlannedRange previous = merged.removeLast();
        Instant end =
            range.endExclusive().isAfter(previous.endExclusive())
                ? range.endExclusive()
                : previous.endExclusive();
        merged.add(new PlannedRange(previous.startInclusive(), end));
      }
    }
    return merged;
  }
}
