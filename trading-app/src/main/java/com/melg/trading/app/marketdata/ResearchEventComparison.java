package com.melg.trading.app.marketdata;

import com.melg.trading.app.marketdata.ResearchRunTrace.Event;
import com.melg.trading.app.marketdata.ResearchRunTrace.Group;
import com.melg.trading.app.marketdata.ResearchRunTrace.Roll;
import com.melg.trading.app.marketdata.ResearchRunTrace.Strict;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StrictEligibility;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

final class ResearchEventComparison {
  private ResearchEventComparison() {}

  static void requireEvents(List<Event> left, List<Event> right) {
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
