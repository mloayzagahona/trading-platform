package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.marketdata.dataset.CalendarIndex.CalendarMinute;
import com.melg.trading.marketdata.dataset.NaturalBucketBuilder.NaturalBucket;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;

/** Writes frame definitions and minute memberships for one contract. */
final class BucketMembershipMapper {
  private BucketMembershipMapper() {}

  static void mapContract(
      ContractTick tick,
      CalendarIndex calendar,
      Map<Instant, NoTradeEvidence.Kind> evidence,
      List<PlannedRange> effective,
      Instant closedThrough,
      Map<MarketFrame, NavigableSet<Instant>> grids,
      List<Definition> definitions,
      List<Membership> memberships) {
    mapM1(tick, calendar, evidence, effective, closedThrough, definitions, memberships);
    for (MarketFrame frame : CalendarBucketMapper.AGGREGATE_FRAMES) {
      for (NaturalBucket natural :
          NaturalBucketBuilder.naturalBuckets(calendar, frame, grids.get(frame))) {
        addClippedBucket(
            tick, calendar, evidence, effective, closedThrough, natural, definitions, memberships);
      }
    }
  }

  private static void mapM1(
      ContractTick tick,
      CalendarIndex calendar,
      Map<Instant, NoTradeEvidence.Kind> evidence,
      List<PlannedRange> effective,
      Instant closedThrough,
      List<Definition> definitions,
      List<Membership> memberships) {
    for (PlannedRange range : effective) {
      for (Instant minute = range.startInclusive();
          minute.isBefore(range.endExclusive());
          minute = minute.plusSeconds(60)) {
        Instant minuteEnd = minute.plusSeconds(60);
        if (minuteEnd.isAfter(closedThrough)) {
          continue;
        }
        CalendarMinute info = calendar.minutes().get(minute);
        if (info == null) {
          throw CalendarIndex.invalid("dated calendar coverage is incomplete");
        }
        Key key = new Key(tick.contractId(), MarketFrame.M1, minute);
        LocalDate weekMonday = BucketGrids.monday(info.day().tradingDate());
        Definition definition =
            new Definition(
                key,
                tick.root(),
                minute,
                minuteEnd,
                minuteEnd,
                info.day().tradingDate(),
                weekMonday,
                false,
                false);
        definitions.add(definition);
        memberships.add(
            new Membership(key, minute, MembershipRules.minuteKind(info, evidence.get(minute))));
      }
    }
  }

  private static void addClippedBucket(
      ContractTick tick,
      CalendarIndex calendar,
      Map<Instant, NoTradeEvidence.Kind> evidence,
      List<PlannedRange> effective,
      Instant closedThrough,
      NaturalBucket natural,
      List<Definition> definitions,
      List<Membership> memberships) {
    if (natural.naturalEnd().isAfter(closedThrough)) {
      return;
    }
    List<Instant> included = new ArrayList<>();
    for (Instant minute : natural.minutes()) {
      if (MembershipRules.inRange(minute, effective)) {
        included.add(minute);
      }
    }
    if (included.isEmpty()) {
      return;
    }
    Instant actualStart = included.getFirst();
    Instant actualEnd = included.getLast().plusSeconds(60);
    boolean partialRange = included.size() < natural.minutes().size();
    Key key = new Key(tick.contractId(), natural.frame(), actualStart);
    Definition definition =
        new Definition(
            key,
            tick.root(),
            natural.naturalStart(),
            natural.naturalEnd(),
            actualEnd,
            natural.tradingDate(),
            natural.weekMonday(),
            partialRange,
            natural.truncated());
    definitions.add(definition);
    for (Instant minute : included) {
      CalendarMinute info = calendar.minutes().get(minute);
      if (info == null) {
        throw CalendarIndex.invalid("dated calendar coverage is incomplete");
      }
      memberships.add(
          new Membership(key, minute, MembershipRules.minuteKind(info, evidence.get(minute))));
    }
  }
}
