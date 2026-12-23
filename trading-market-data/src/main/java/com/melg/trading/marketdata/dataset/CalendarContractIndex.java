package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.CoverageWindow;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.marketdata.dataset.CalendarIndex.CalendarMinute;
import com.melg.trading.marketdata.dataset.CalendarIndex.Segment;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Contract metadata, no-trade evidence, and coverage-window validation. */
final class CalendarContractIndex {
  private CalendarContractIndex() {}

  static Map<String, ContractTick> indexContracts(MarketDataMetadata metadata) {
    Map<String, ContractTick> ticks = new LinkedHashMap<>();
    for (ContractTick tick : metadata.contracts()) {
      if (tick == null
          || tick.contractId() == null
          || tick.contractId().isBlank()
          || tick.root() == null
          || tick.root().isBlank()) {
        throw CalendarIndex.invalid("contract metadata is incomplete");
      }
      if (ticks.put(tick.contractId(), tick) != null) {
        throw CalendarIndex.invalid("duplicate contract metadata");
      }
    }
    return ticks;
  }

  static Map<String, Map<Instant, NoTradeEvidence.Kind>> indexEvidence(
      MarketDataMetadata metadata,
      Map<String, ContractTick> ticks,
      Map<String, CalendarIndex> calendars) {
    Map<String, Map<Instant, NoTradeEvidence.Kind>> byContract = new HashMap<>();
    for (NoTradeEvidence item : metadata.noTradeEvidence()) {
      if (item == null
          || !ticks.containsKey(item.contractId())
          || !CalendarIndex.minuteAligned(item.minuteStart())) {
        throw CalendarIndex.invalid("evidence is outside the dated contract scope");
      }
      ContractTick tick = ticks.get(item.contractId());
      CalendarIndex calendar = calendars.get(tick.root());
      if (calendar == null) {
        throw CalendarIndex.invalid("missing dated calendar for contract root");
      }
      CalendarMinute minute = calendar.minutes().get(item.minuteStart());
      if (minute == null) {
        throw CalendarIndex.invalid("evidence is outside the dated calendar");
      }
      if (item.kind() == NoTradeEvidence.Kind.NO_TRADE && !minute.trading()) {
        throw CalendarIndex.invalid("contradictory calendar evidence");
      }
      if (item.kind() == NoTradeEvidence.Kind.DOCUMENTED_HALT && !minute.trading()) {
        throw CalendarIndex.invalid("contradictory calendar evidence");
      }
      if (item.kind() == NoTradeEvidence.Kind.SCHEDULED_CLOSURE && minute.trading()) {
        throw CalendarIndex.invalid("contradictory calendar evidence");
      }
      Map<Instant, NoTradeEvidence.Kind> contract =
          byContract.computeIfAbsent(item.contractId(), unused -> new HashMap<>());
      if (contract.putIfAbsent(item.minuteStart(), item.kind()) != null) {
        throw CalendarIndex.invalid("contradictory calendar evidence");
      }
    }
    return byContract;
  }

  static void validateListingRanges(Map<String, PlannedRange> listingByContract) {
    for (PlannedRange range : listingByContract.values()) {
      if (range == null
          || !CalendarIndex.minuteAligned(range.startInclusive())
          || !CalendarIndex.minuteAligned(range.endExclusive())) {
        throw CalendarIndex.invalid("listing range is not minute aligned");
      }
    }
  }

  static List<PlannedRange> contractWindows(
      MarketDataMetadata metadata, String contractId, CalendarIndex calendar) {
    List<PlannedRange> windows = new ArrayList<>();
    for (CoverageWindow window : metadata.windows()) {
      if (!contractId.equals(window.contractId())) {
        continue;
      }
      if (!CalendarIndex.minuteAligned(window.start())
          || !CalendarIndex.minuteAligned(window.end())) {
        throw CalendarIndex.invalid("coverage window is not minute aligned");
      }
      requireCalendarCoverage(calendar, window.start(), window.end());
      windows.add(new PlannedRange(window.start(), window.end()));
    }
    return ContractRangeMath.mergeRanges(windows);
  }

  private static void requireCalendarCoverage(CalendarIndex calendar, Instant start, Instant end) {
    Instant cursor = start;
    for (Segment segment : calendar.segments()) {
      if (!segment.end().isAfter(cursor)) {
        continue;
      }
      if (!segment.start().isBefore(end)) {
        break;
      }
      if (segment.start().isAfter(cursor)) {
        throw CalendarIndex.invalid("dated calendar coverage is incomplete");
      }
      if (segment.end().isAfter(cursor)) {
        cursor = segment.end();
      }
      if (!cursor.isBefore(end)) {
        return;
      }
    }
    throw CalendarIndex.invalid("dated calendar coverage is incomplete");
  }
}
