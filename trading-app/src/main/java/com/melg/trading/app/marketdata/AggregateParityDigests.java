package com.melg.trading.app.marketdata;

import java.util.Comparator;
import java.util.List;

/** Canonical parity digest for SQL aggregate rows. */
final class AggregateParityDigests {
  private AggregateParityDigests() {}

  static String parityDigest(String mappingDigest, List<ControlledAggregateSql.Row> rows) {
    StringBuilder sb = new StringBuilder(AggregateDigestSupport.PARITY_PREFIX);
    AggregateDigestSupport.field(sb, "mappingDigest", mappingDigest);
    List<ControlledAggregateSql.Row> ordered =
        rows.stream()
            .sorted(
                Comparator.comparing((ControlledAggregateSql.Row r) -> r.contractId)
                    .thenComparing(r -> AggregateDigestSupport.frameOrder(r.frame))
                    .thenComparing(r -> r.bucketStart))
            .toList();
    for (ControlledAggregateSql.Row row : ordered) {
      AggregateDigestSupport.field(sb, "contract", row.contractId);
      AggregateDigestSupport.field(sb, "frame", row.frame);
      AggregateDigestSupport.field(sb, "bucketStart", row.bucketStart.toString());
      AggregateDigestSupport.field(sb, "root", row.root);
      AggregateDigestSupport.field(sb, "scheduledStart", row.scheduledStart.toString());
      AggregateDigestSupport.field(sb, "scheduledEnd", row.scheduledEnd.toString());
      AggregateDigestSupport.field(sb, "actualEnd", row.actualEnd.toString());
      AggregateDigestSupport.field(sb, "tradingDate", row.tradingDate.toString());
      AggregateDigestSupport.field(sb, "weekMonday", row.weekMonday.toString());
      AggregateDigestSupport.field(sb, "partialRange", Boolean.toString(row.partialRange));
      AggregateDigestSupport.field(sb, "truncated", Boolean.toString(row.truncated));
      AggregateDigestSupport.field(sb, "hasCandle", Boolean.toString(row.hasCandle));
      AggregateDigestSupport.nullableInstant(sb, "barEnd", row.barEnd);
      AggregateDigestSupport.nullableInstant(sb, "availability", row.availability);
      AggregateDigestSupport.nullableDecimal(sb, "open", row.open);
      AggregateDigestSupport.nullableDecimal(sb, "high", row.high);
      AggregateDigestSupport.nullableDecimal(sb, "low", row.low);
      AggregateDigestSupport.nullableDecimal(sb, "close", row.close);
      AggregateDigestSupport.nullableInteger(sb, "volume", row.volume);
      AggregateDigestSupport.nullableDecimal(sb, "dollarVolume", row.dollarVolume);
      AggregateDigestSupport.nullableInteger(sb, "tradeCount", row.tradeCount);
      AggregateDigestSupport.field(sb, "expected", Long.toString(row.expectedTradingMinutes));
      AggregateDigestSupport.field(sb, "observed", Long.toString(row.observedMinutes));
      AggregateDigestSupport.field(
          sb, "verifiedNoTrade", Long.toString(row.verifiedNoTradeMinutes));
      AggregateDigestSupport.field(
          sb, "scheduledClosure", Long.toString(row.scheduledClosureMinutes));
      AggregateDigestSupport.field(sb, "unknown", Long.toString(row.unknownMinutes));
      AggregateDigestSupport.field(sb, "quality", row.quality);
    }
    return AggregateDigestSupport.sha256(sb.toString());
  }
}
