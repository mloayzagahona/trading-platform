package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.SnapshotException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Membership indexing and input validation for the independent Java reducer. */
final class ReferenceSupport {
  private ReferenceSupport() {}

  static Map<Key, List<Membership>> groupMemberships(
      BucketMapping mapping, Map<Key, Definition> definitions) {
    Map<Key, List<Membership>> byBucket = new LinkedHashMap<>();
    Set<String> seen = new HashSet<>();
    for (Membership membership : mapping.memberships()) {
      if (membership == null
          || membership.bucket() == null
          || membership.minuteStart() == null
          || membership.kind() == null) {
        throw invalid("bucket membership is incomplete");
      }
      if (!definitions.containsKey(membership.bucket())) {
        throw invalid("bucket membership has no definition");
      }
      if (membership.minuteStart().getNano() != 0
          || membership.minuteStart().getEpochSecond() % 60 != 0) {
        throw invalid("bucket membership is not minute aligned");
      }
      String identity =
          membership.bucket().contractId()
              + "|"
              + membership.bucket().frame()
              + "|"
              + membership.bucket().start()
              + "|"
              + membership.minuteStart();
      if (!seen.add(identity)) {
        throw invalid("duplicate bucket membership");
      }
      byBucket.computeIfAbsent(membership.bucket(), unused -> new ArrayList<>()).add(membership);
    }
    return byBucket;
  }

  static Map<String, Map<Instant, List<Membership>>> observationMemberships(BucketMapping mapping) {
    Map<String, Map<Instant, List<Membership>>> result = new HashMap<>();
    for (Membership membership : mapping.memberships()) {
      result
          .computeIfAbsent(membership.bucket().contractId(), unused -> new HashMap<>())
          .computeIfAbsent(membership.minuteStart(), unused -> new ArrayList<>())
          .add(membership);
    }
    return result;
  }

  static void validateBar(MinuteBar bar) {
    if (bar == null
        || bar.timeframe() == null
        || bar.timeframe() != com.melg.trading.core.Timeframe.MINUTE_1
        || bar.barStart() == null
        || bar.barEnd() == null
        || bar.barStart().getNano() != 0
        || bar.barStart().getEpochSecond() % 60 != 0
        || !bar.barEnd().equals(bar.barStart().plusSeconds(60))) {
      throw invalid("observed minute is not a valid aligned M1 bar");
    }
  }

  static SnapshotException invalid(String reason) {
    return new SnapshotException("MD_AGGREGATE_INVALID", reason);
  }
}
