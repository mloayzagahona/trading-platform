package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/** Decodes persisted aggregate and calendar rows into domain values. */
final class RollEvidenceDecoders {
  private RollEvidenceDecoders() {}

  static List<ReducedBucket> reducedBucketsFromRows(List<ControlledAggregateSql.Row> rows) {
    List<ReducedBucket> result = new ArrayList<>();
    for (ControlledAggregateSql.Row row : rows) {
      try {
        Key key = new Key(row.contractId, MarketFrame.valueOf(row.frame), row.bucketStart);
        Definition definition =
            new Definition(
                key,
                row.root,
                row.scheduledStart,
                row.scheduledEnd,
                row.actualEnd,
                row.tradingDate,
                row.weekMonday,
                row.partialRange,
                row.truncated);
        CoverageAssessment coverage =
            new CoverageAssessment(
                row.expectedTradingMinutes,
                row.observedMinutes,
                row.verifiedNoTradeMinutes,
                row.scheduledClosureMinutes,
                row.unknownMinutes,
                0L);
        Optional<BucketBar> bar;
        if (row.hasCandle) {
          if (row.open == null
              || row.high == null
              || row.low == null
              || row.close == null
              || row.volume == null) {
            throw RollPayloadSupport.invalid("persisted aggregate row is incomplete");
          }
          bar =
              Optional.of(
                  new BucketBar(
                      key,
                      row.actualEnd,
                      row.open,
                      row.high,
                      row.low,
                      row.close,
                      row.volume,
                      row.dollarVolume,
                      row.tradeCount));
        } else {
          bar = Optional.empty();
        }
        result.add(new ReducedBucket(definition, coverage, Quality.valueOf(row.quality), bar));
      } catch (RuntimeException exception) {
        if (exception instanceof SnapshotException snapshot) {
          throw snapshot;
        }
        throw RollPayloadSupport.invalid("persisted aggregate row is invalid");
      }
    }
    return List.copyOf(result);
  }

  static List<CalendarDefinition> calendarsFromRows(List<ControlledRollSql.CalendarRow> rows) {
    List<CalendarDefinition> result = new ArrayList<>();
    for (ControlledRollSql.CalendarRow row : rows) {
      try {
        JsonNode daysNode = RollPayloadSupport.JSON.readTree(row.days());
        List<Day> days = new ArrayList<>();
        for (JsonNode dayNode : daysNode) {
          days.add(
              new Day(
                  LocalDate.parse(dayNode.path("tradingDate").asText()),
                  segments(dayNode.path("tradingSegments")),
                  segments(dayNode.path("closedSegments"))));
        }
        CalendarDefinition calendar =
            new CalendarDefinition(
                row.root(), row.version(), row.digest(), ZoneId.of(row.zone()), days);
        if (!calendar.computedDigest().equals(calendar.digest())) {
          throw RollPayloadSupport.invalid("persisted calendar digest mismatch");
        }
        result.add(calendar);
      } catch (RuntimeException exception) {
        if (exception instanceof SnapshotException snapshot) {
          throw snapshot;
        }
        throw RollPayloadSupport.invalid("persisted calendar is invalid");
      }
    }
    return List.copyOf(result);
  }

  private static List<PlannedRange> segments(JsonNode node) {
    List<PlannedRange> ranges = new ArrayList<>();
    for (JsonNode segment : node) {
      ranges.add(
          new PlannedRange(
              Instant.parse(segment.path("start").asText()),
              Instant.parse(segment.path("end").asText())));
    }
    return List.copyOf(ranges);
  }
}
