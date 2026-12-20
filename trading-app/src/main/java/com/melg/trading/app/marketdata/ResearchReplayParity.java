package com.melg.trading.app.marketdata;

import com.melg.trading.analysis.replay.ResearchAnalysis.Sample;
import com.melg.trading.analysis.replay.ResearchAnalysis.Value;
import com.melg.trading.app.marketdata.ResearchRunTrace.Event;
import com.melg.trading.app.marketdata.ResearchRunTrace.Group;
import com.melg.trading.app.marketdata.ResearchRunTrace.Roll;
import com.melg.trading.app.marketdata.ResearchRunTrace.Strict;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.StrictEligibility;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Semantic CSV and DB parity comparison with independent logical result checks. */
public final class ResearchReplayParity {
  private ResearchReplayParity() {}

  public static void requireMatch(ResearchReplayResult csv, ResearchReplayResult db) {
    Objects.requireNonNull(csv, "csv");
    Objects.requireNonNull(db, "db");
    require(Objects.equals(csv.m1LogicalDigest(), db.m1LogicalDigest()), "M1 logical digest");
    requireTrace(csv.trace(), db.trace());
    requireValues(csv.values(), db.values());
  }

  public static void requireSameFinalizedPrefix(
      ResearchReplayResult earlier, ResearchReplayResult appended) {
    Objects.requireNonNull(earlier, "earlier");
    Objects.requireNonNull(appended, "appended");
    requireTrace(earlier.trace(), appended.trace());
    requireValues(earlier.values(), appended.values());
  }

  private static void requireTrace(ResearchRunTrace left, ResearchRunTrace right) {
    requireIdentity(left.identity(), right.identity());
    requireEvents(left.events(), right.events());
    requireEmptyBuckets(left.finalizedEmptyBuckets(), right.finalizedEmptyBuckets());
  }

  private static void requireIdentity(
      ResearchRunTrace.RunIdentity left, ResearchRunTrace.RunIdentity right) {
    require(left.range().equals(right.range()), "identity range");
    require(left.warmupFrom().equals(right.warmupFrom()), "identity warmup");
    require(left.rules().equals(right.rules()), "identity rules");
    require(Objects.equals(left.sourceIdentity(), right.sourceIdentity()), "identity source");
    require(
        Objects.equals(left.rights().reference(), right.rights().reference())
            && Objects.equals(left.rights().source(), right.rights().source())
            && Objects.equals(left.rights().account(), right.rights().account())
            && Objects.equals(left.rights().validFrom(), right.rights().validFrom())
            && Objects.equals(left.rights().validUntil(), right.rights().validUntil()),
        "identity rights");
    require(left.calendars().equals(right.calendars()), "identity calendars");
    require(
        Objects.equals(left.rollPolicyDigest(), right.rollPolicyDigest()), "identity roll policy");
    require(Objects.equals(left.numericPolicy(), right.numericPolicy()), "identity numeric policy");
  }

  private static void requireEvents(List<Event> left, List<Event> right) {
    require(left.size() == right.size(), "event count");
    for (int index = 0; index < left.size(); index++) {
      requireEvent(left.get(index), right.get(index), index);
    }
  }

  private static void requireEvent(Event left, Event right, int index) {
    require(left.getClass() == right.getClass(), "event type at " + index);
    if (left instanceof Roll rollLeft && right instanceof Roll rollRight) {
      requireRoll(rollLeft.roll(), rollRight.roll());
    } else if (left instanceof Group groupLeft && right instanceof Group groupRight) {
      requireGroup(groupLeft.group(), groupRight.group());
    } else if (left instanceof Strict strictLeft && right instanceof Strict strictRight) {
      require(strictLeft.asOf().equals(strictRight.asOf()), "strict asOf at " + index);
      requireInputs(strictLeft.inputs(), strictRight.inputs());
    } else {
      throw mismatch("unknown event");
    }
  }

  private static void requireRoll(RollDecision left, RollDecision right) {
    require(
        Objects.equals(left.root(), right.root())
            && Objects.equals(left.priorContractId(), right.priorContractId())
            && Objects.equals(left.selectedContractId(), right.selectedContractId())
            && Objects.equals(left.decisionTime(), right.decisionTime())
            && Objects.equals(left.effectiveTime(), right.effectiveTime())
            && Objects.equals(left.priorVolume(), right.priorVolume())
            && Objects.equals(left.selectedVolume(), right.selectedVolume())
            && Objects.equals(left.reason(), right.reason())
            && Objects.equals(left.evidenceReferences(), right.evidenceReferences())
            && Objects.equals(left.policyDigest(), right.policyDigest()),
        "roll decision");
  }

  private static void requireGroup(ResearchSnapshot left, ResearchSnapshot right) {
    require(left.watermark().equals(right.watermark()), "group watermark");
    require(left.asOf().equals(right.asOf()), "group asOf");
    require(left.bars().size() == right.bars().size(), "group bar count");
    for (int index = 0; index < left.bars().size(); index++) {
      requireBar(left.bars().get(index), right.bars().get(index));
    }
  }

  private static void requireInputs(List<StrictInput> left, List<StrictInput> right) {
    require(left.size() == right.size(), "strict input count");
    for (int index = 0; index < left.size(); index++) {
      StrictInput a = left.get(index);
      StrictInput b = right.get(index);
      require(a.root().equals(b.root()), "strict root");
      require(a.frame() == b.frame(), "strict frame");
      require(a.bar().isPresent() == b.bar().isPresent(), "strict availability");
      if (a.bar().isPresent()) {
        requireBar(a.bar().get(), b.bar().get());
      }
    }
  }

  private static void requireBar(SnapshotBar left, SnapshotBar right) {
    require(left.key().equals(right.key()), "bar key");
    require(left.bar().actualEnd().equals(right.bar().actualEnd()), "bar actual end");
    requireDecimal(left.open(), right.open(), "bar open");
    requireDecimal(left.high(), right.high(), "bar high");
    requireDecimal(left.low(), right.low(), "bar low");
    requireDecimal(left.close(), right.close(), "bar close");
    require(left.volume() == right.volume(), "bar volume");
    requireDecimal(left.dollarVolume(), right.dollarVolume(), "bar dollar volume");
    require(Objects.equals(left.tradeCount(), right.tradeCount()), "bar trade count");
    require(left.tradingDate().equals(right.tradingDate()), "bar trading date");
    require(left.weekMonday().equals(right.weekMonday()), "bar week");
    require(left.coverage().equals(right.coverage()), "bar coverage");
    require(left.quality() == right.quality(), "bar quality");
    requireEligibility(left.eligibility(), right.eligibility());
  }

  private static void requireEligibility(StrictEligibility left, StrictEligibility right) {
    require(
        left.bucket().equals(right.bucket())
            && Objects.equals(left.root(), right.root())
            && left.eligible() == right.eligible()
            && Objects.equals(left.reason(), right.reason())
            && Objects.equals(left.decisionReference(), right.decisionReference()),
        "bar eligibility");
  }

  private static void requireEmptyBuckets(
      List<SnapshotMetadata.BucketSummary> left, List<SnapshotMetadata.BucketSummary> right) {
    List<SnapshotMetadata.BucketSummary> a = sortedBuckets(left);
    List<SnapshotMetadata.BucketSummary> b = sortedBuckets(right);
    require(a.size() == b.size(), "finalized empty bucket count");
    for (int index = 0; index < a.size(); index++) {
      requireBucket(a.get(index), b.get(index));
    }
  }

  private static List<SnapshotMetadata.BucketSummary> sortedBuckets(
      List<SnapshotMetadata.BucketSummary> buckets) {
    return buckets.stream()
        .sorted(
            Comparator.comparing((SnapshotMetadata.BucketSummary item) -> item.key().contractId())
                .thenComparingInt(item -> item.key().frame().ordinal())
                .thenComparing(item -> item.key().start()))
        .toList();
  }

  private static void requireBucket(
      SnapshotMetadata.BucketSummary left, SnapshotMetadata.BucketSummary right) {
    require(left.key().equals(right.key()), "empty bucket key");
    require(Objects.equals(left.root(), right.root()), "empty bucket root");
    require(left.scheduledStart().equals(right.scheduledStart()), "empty bucket scheduled start");
    require(left.scheduledEnd().equals(right.scheduledEnd()), "empty bucket scheduled end");
    require(left.actualEnd().equals(right.actualEnd()), "empty bucket actual end");
    require(left.tradingDate().equals(right.tradingDate()), "empty bucket trading date");
    require(left.weekMonday().equals(right.weekMonday()), "empty bucket week");
    require(left.partialRange() == right.partialRange(), "empty bucket partial range");
    require(left.truncated() == right.truncated(), "empty bucket truncated");
    require(left.hasCandle() == right.hasCandle(), "empty bucket candle");
    require(left.coverage().equals(right.coverage()), "empty bucket coverage");
    require(left.quality() == right.quality(), "empty bucket quality");
  }

  private static void requireValues(List<Value> left, List<Value> right) {
    require(left.size() == right.size(), "analysis value count");
    for (int index = 0; index < left.size(); index++) {
      Value a = left.get(index);
      Value b = right.get(index);
      require(a.root().equals(b.root()), "analysis root");
      require(a.contractId().equals(b.contractId()), "analysis contract");
      require(a.frame() == b.frame(), "analysis frame");
      require(a.asOf().equals(b.asOf()), "analysis asOf");
      require(a.sample().isPresent() == b.sample().isPresent(), "analysis sample presence");
      if (a.sample().isPresent()) {
        Sample sampleA = a.sample().get();
        Sample sampleB = b.sample().get();
        require(sampleA.index() == sampleB.index(), "analysis sample index");
        requireDecimal(sampleA.sma(), sampleB.sma(), "analysis sample sma");
      }
    }
  }

  private static void requireDecimal(BigDecimal left, BigDecimal right, String label) {
    if (left == null || right == null) {
      require(left == null && right == null, label);
    } else {
      require(left.compareTo(right) == 0, label);
    }
  }

  private static void require(boolean condition, String label) {
    if (!condition) {
      throw mismatch(label);
    }
  }

  private static SnapshotException mismatch(String label) {
    return new SnapshotException("MD_PARITY_MISMATCH", label);
  }
}
