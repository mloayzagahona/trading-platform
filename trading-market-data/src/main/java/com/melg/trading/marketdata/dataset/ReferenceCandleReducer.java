package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.BucketMapping.MinuteKind;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** Independent Java reference reducer for D4 parity verification. */
public final class ReferenceCandleReducer {
  private ReferenceCandleReducer() {}

  public record ReducedBucket(
      BucketMapping.Definition definition,
      CoverageAssessment coverage,
      Quality quality,
      Optional<BucketBar> bar) {}

  public static List<ReducedBucket> reduce(BucketMapping mapping, Stream<MinuteBar> bars) {
    if (mapping == null || bars == null) {
      throw ReferenceSupport.invalid("mapping or bars missing");
    }
    Map<Key, Definition> definitions = indexDefinitions(mapping);
    Map<Key, List<Membership>> memberships =
        ReferenceSupport.groupMemberships(mapping, definitions);
    Map<String, Map<Instant, List<Membership>>> membershipIndex =
        ReferenceSupport.observationMemberships(mapping);
    Map<Key, List<MinuteBar>> observedByBucket = new HashMap<>();
    collectObservedBars(bars, membershipIndex, observedByBucket);
    List<Result> results = new ArrayList<>();
    for (Definition definition : definitions.values()) {
      if (definition.key().frame() == MarketFrame.M1) {
        continue;
      }
      results.add(new Result(reduceBucket(definition, memberships, observedByBucket)));
    }
    results.sort(
        Comparator.comparing((Result result) -> result.bucket().definition().key().contractId())
            .thenComparing(result -> result.bucket().definition().key().frame().ordinal())
            .thenComparing(result -> result.bucket().definition().key().start()));
    return results.stream().map(Result::bucket).toList();
  }

  private static Map<Key, Definition> indexDefinitions(BucketMapping mapping) {
    Map<Key, Definition> definitions = new LinkedHashMap<>();
    for (Definition definition : mapping.definitions()) {
      if (definition == null || definition.key() == null) {
        throw ReferenceSupport.invalid("bucket definition is incomplete");
      }
      if (definitions.put(definition.key(), definition) != null) {
        throw ReferenceSupport.invalid("duplicate bucket definition");
      }
    }
    return definitions;
  }

  private static void collectObservedBars(
      Stream<MinuteBar> bars,
      Map<String, Map<Instant, List<Membership>>> membershipIndex,
      Map<Key, List<MinuteBar>> observedByBucket) {
    Set<String> observedMinutes = new HashSet<>();
    bars.sequential()
        .forEach(bar -> {
          ReferenceSupport.validateBar(bar);
          String observedIdentity = bar.contractId() + "|" + bar.barStart();
          if (!observedMinutes.add(observedIdentity)) {
            throw ReferenceSupport.invalid("duplicate observed minute");
          }
          Map<Instant, List<Membership>> contractMembership = membershipIndex.get(bar.contractId());
          List<Membership> matching =
              contractMembership == null
                  ? List.of()
                  : contractMembership.getOrDefault(bar.barStart(), List.of());
          if (matching.isEmpty()) {
            throw ReferenceSupport.invalid("observed minute is outside valid membership");
          }
          MinuteKind firstKind = matching.getFirst().kind();
          for (Membership membership : matching) {
            if (membership.kind() != firstKind) {
              throw ReferenceSupport.invalid("contradictory membership evidence");
            }
            if (membership.kind() != MinuteKind.SCHEDULED_TRADING) {
              throw ReferenceSupport.invalid("observed minute contradicts membership evidence");
            }
            if (membership.bucket().frame() != MarketFrame.M1) {
              observedByBucket
                  .computeIfAbsent(membership.bucket(), unused -> new ArrayList<>())
                  .add(bar);
            }
          }
        });
  }

  private static ReducedBucket reduceBucket(
      Definition definition,
      Map<Key, List<Membership>> memberships,
      Map<Key, List<MinuteBar>> observedByBucket) {
    return ReferenceBucketReducer.reduce(definition, memberships, observedByBucket);
  }

  private record Result(ReducedBucket bucket) {}
}
