package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.core.marketdata.MarketFrame;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;

/** Dated product calendar mapper for D4 aggregate and M1 frame definitions. */
public final class CalendarBucketMapper {
  static final List<MarketFrame> AGGREGATE_FRAMES =
      List.of(
          MarketFrame.M5,
          MarketFrame.M15,
          MarketFrame.M30,
          MarketFrame.H1,
          MarketFrame.H4,
          MarketFrame.D1,
          MarketFrame.W1);

  private CalendarBucketMapper() {}

  public static BucketMapping map(
      MarketDataMetadata metadata,
      List<CalendarDefinition> calendars,
      Map<String, PlannedRange> listingByContract,
      Instant closedThrough) {
    Objects.requireNonNull(metadata, "metadata");
    Objects.requireNonNull(calendars, "calendars");
    Objects.requireNonNull(listingByContract, "listingByContract");
    Objects.requireNonNull(closedThrough, "closedThrough");

    Map<String, CalendarIndex> calendarByRoot = CalendarIndex.indexCalendars(calendars);
    Map<String, ContractTick> ticks = CalendarContractIndex.indexContracts(metadata);
    Map<String, Map<Instant, NoTradeEvidence.Kind>> evidence =
        CalendarContractIndex.indexEvidence(metadata, ticks, calendarByRoot);
    CalendarContractIndex.validateListingRanges(listingByContract);

    List<Definition> definitions = new ArrayList<>();
    List<Membership> memberships = new ArrayList<>();
    List<ContractTick> orderedTicks =
        ticks.values().stream().sorted(Comparator.comparing(ContractTick::contractId)).toList();
    for (ContractTick tick : orderedTicks) {
      CalendarIndex calendar = calendarByRoot.get(tick.root());
      if (calendar == null) {
        throw CalendarIndex.invalid("missing dated calendar for contract root");
      }
      List<PlannedRange> windows =
          CalendarContractIndex.contractWindows(metadata, tick.contractId(), calendar);
      List<PlannedRange> effective =
          ContractRangeMath.effectiveRanges(windows, listingByContract.get(tick.contractId()));
      if (effective.isEmpty()) {
        continue;
      }
      Map<Instant, NoTradeEvidence.Kind> contractEvidence =
          evidence.getOrDefault(tick.contractId(), Map.of());
      Map<MarketFrame, NavigableSet<Instant>> grids = BucketGrids.aggregateGrids(calendar);
      BucketMembershipMapper.mapContract(
          tick,
          calendar,
          contractEvidence,
          effective,
          closedThrough,
          grids,
          definitions,
          memberships);
    }
    definitions.sort(definitionOrder());
    memberships.sort(membershipOrder());
    return new BucketMapping(definitions, memberships);
  }

  private static Comparator<Definition> definitionOrder() {
    return Comparator.comparing(Definition::key, keyOrder());
  }

  static Comparator<Key> keyOrder() {
    return Comparator.comparing(Key::contractId)
        .thenComparing(key -> key.frame().ordinal())
        .thenComparing(Key::start);
  }

  private static Comparator<Membership> membershipOrder() {
    return Comparator.comparing((Membership membership) -> membership.bucket().contractId())
        .thenComparing(membership -> membership.bucket().frame().ordinal())
        .thenComparing(membership -> membership.bucket().start())
        .thenComparing(Membership::minuteStart);
  }
}
