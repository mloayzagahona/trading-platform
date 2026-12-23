package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketMapping.MinuteKind;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.marketdata.dataset.CalendarIndex.CalendarMinute;
import java.time.Instant;
import java.util.List;

/** Minute inclusion and membership-kind rules shared by bucket mapping. */
final class MembershipRules {
  private MembershipRules() {}

  static boolean inRange(Instant minute, List<PlannedRange> ranges) {
    for (PlannedRange range : ranges) {
      if (!minute.isBefore(range.startInclusive()) && minute.isBefore(range.endExclusive())) {
        return true;
      }
    }
    return false;
  }

  static MinuteKind minuteKind(CalendarMinute info, NoTradeEvidence.Kind evidenceKind) {
    if (info.trading()) {
      if (evidenceKind == NoTradeEvidence.Kind.NO_TRADE
          || evidenceKind == NoTradeEvidence.Kind.DOCUMENTED_HALT) {
        return MinuteKind.VERIFIED_NO_TRADE;
      }
      if (evidenceKind == NoTradeEvidence.Kind.SCHEDULED_CLOSURE) {
        throw CalendarIndex.invalid("contradictory calendar evidence");
      }
      return MinuteKind.SCHEDULED_TRADING;
    }
    if (evidenceKind == NoTradeEvidence.Kind.NO_TRADE
        || evidenceKind == NoTradeEvidence.Kind.DOCUMENTED_HALT) {
      throw CalendarIndex.invalid("contradictory calendar evidence");
    }
    return MinuteKind.CLOSURE;
  }
}
