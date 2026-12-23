package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Coverage and quality reduction for one reference bucket. */
final class ReferenceBucketReducer {
  private ReferenceBucketReducer() {}

  static ReducedBucket reduce(
      Definition definition,
      Map<Key, List<Membership>> memberships,
      Map<Key, List<MinuteBar>> observedByBucket) {
    List<Membership> bucketMemberships = memberships.get(definition.key());
    if (bucketMemberships == null || bucketMemberships.isEmpty()) {
      throw ReferenceSupport.invalid("bucket has no membership");
    }
    List<Membership> ordered =
        bucketMemberships.stream().sorted(Comparator.comparing(Membership::minuteStart)).toList();
    long expected = ordered.size();
    long observed = 0;
    long verifiedNoTrade = 0;
    long closure = 0;
    long unknown = 0;
    boolean invalidQuality = false;
    for (Membership membership : ordered) {
      List<MinuteBar> matchingBars =
          observedByBucket.getOrDefault(definition.key(), List.of()).stream()
              .filter(bar -> bar.barStart().equals(membership.minuteStart()))
              .toList();
      switch (membership.kind()) {
        case SCHEDULED_TRADING -> {
          if (matchingBars.isEmpty()) {
            unknown++;
          } else {
            observed++;
            if (matchingBars.stream().anyMatch(bar -> bar.quality() == Quality.INVALID)) {
              invalidQuality = true;
            }
          }
        }
        case VERIFIED_NO_TRADE -> {
          if (!matchingBars.isEmpty()) {
            throw ReferenceSupport.invalid("observed minute contradicts membership evidence");
          }
          verifiedNoTrade++;
        }
        case CLOSURE -> {
          if (!matchingBars.isEmpty()) {
            throw ReferenceSupport.invalid("observed minute contradicts membership evidence");
          }
          closure++;
        }
      }
    }
    CoverageAssessment coverage =
        new CoverageAssessment(expected, observed, verifiedNoTrade, closure, unknown, 0L);
    Quality quality =
        invalidQuality
            ? Quality.INVALID
            : unknown > 0
                ? Quality.UNKNOWN_GAP
                : definition.partialRange()
                    ? Quality.PARTIAL_RANGE
                    : definition.truncated() ? Quality.TRUNCATED : Quality.COMPLETE;
    List<MinuteBar> barsForBucket = observedByBucket.getOrDefault(definition.key(), List.of());
    Optional<BucketBar> reducedBar =
        barsForBucket.isEmpty()
            ? Optional.empty()
            : Optional.of(ReferenceBarAggregator.reduce(definition, barsForBucket));
    return new ReducedBucket(definition, coverage, quality, reducedBar);
  }
}
