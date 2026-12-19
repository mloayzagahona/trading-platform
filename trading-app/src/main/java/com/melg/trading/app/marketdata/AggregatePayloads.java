package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Serialization and frozen-metadata decoding facade for D4 preparation. */
final class AggregatePayloads {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private AggregatePayloads() {}

  static MarketDataMetadata metadataFromFrozen(String frozen) {
    return AggregateFrozenPayloads.metadataFromFrozen(frozen);
  }

  static CoverageAssessment coverageFromJson(String json) {
    return AggregateFrozenPayloads.coverageFromJson(json);
  }

  static String mappingDigest(
      BucketMapping mapping, List<CalendarDefinition> calendars, Instant closedThrough) {
    return AggregateMappingDigests.mappingDigest(mapping, calendars, closedThrough);
  }

  static String parityDigest(String mappingDigest, List<ControlledAggregateSql.Row> rows) {
    return AggregateParityDigests.parityDigest(mappingDigest, rows);
  }

  static String calendarsJson(List<CalendarDefinition> calendars) {
    List<Map<String, Object>> payload = new ArrayList<>();
    for (CalendarDefinition calendar : calendars) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("root", calendar.root());
      item.put("version", calendar.version());
      item.put("digest", calendar.digest());
      item.put("zone", calendar.zone().getId());
      List<Map<String, Object>> days = new ArrayList<>();
      for (CalendarDefinition.Day day : calendar.days()) {
        Map<String, Object> dayMap = new LinkedHashMap<>();
        dayMap.put("tradingDate", day.tradingDate().toString());
        dayMap.put("tradingSegments", segmentsJson(day.tradingSegments()));
        dayMap.put("closedSegments", segmentsJson(day.closedSegments()));
        days.add(dayMap);
      }
      item.put("days", days);
      payload.add(item);
    }
    return JSON.writeValueAsString(payload);
  }

  private static List<Map<String, Object>> segmentsJson(List<PlannedRange> ranges) {
    List<Map<String, Object>> items = new ArrayList<>();
    for (PlannedRange range : ranges) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("start", range.startInclusive().toString());
      item.put("end", range.endExclusive().toString());
      items.add(item);
    }
    return items;
  }

  static String definitionsJson(BucketMapping mapping) {
    List<Map<String, Object>> payload = new ArrayList<>();
    for (Definition definition : mapping.definitions()) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("contract_id", definition.key().contractId());
      item.put("frame", definition.key().frame().name());
      item.put("bucket_start", definition.key().start().toString());
      item.put("root", definition.root());
      item.put("scheduled_start", definition.scheduledStart().toString());
      item.put("scheduled_end", definition.scheduledEnd().toString());
      item.put("actual_end", definition.actualEnd().toString());
      item.put("trading_date", definition.tradingDate().toString());
      item.put("week_monday", definition.weekMonday().toString());
      item.put("partial_range", definition.partialRange());
      item.put("truncated", definition.truncated());
      payload.add(item);
    }
    return JSON.writeValueAsString(payload);
  }

  static String membershipsJson(BucketMapping mapping) {
    List<Map<String, Object>> payload = new ArrayList<>();
    for (Membership membership : mapping.memberships()) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("contract_id", membership.bucket().contractId());
      item.put("frame", membership.bucket().frame().name());
      item.put("bucket_start", membership.bucket().start().toString());
      item.put("minute_start", membership.minuteStart().toString());
      item.put("kind", membership.kind().name());
      payload.add(item);
    }
    return JSON.writeValueAsString(payload);
  }
}
