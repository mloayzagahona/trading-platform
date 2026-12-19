package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Independent SQL/Java aggregate parity comparison. */
final class AggregateParity {
  private AggregateParity() {}

  static void require(List<ControlledAggregateSql.Row> sqlRows, List<ReducedBucket> javaRows) {
    if (sqlRows == null || sqlRows.size() != javaRows.size()) {
      throw AggregatePreparationErrors.parityMismatch();
    }
    for (int index = 0; index < sqlRows.size(); index++) {
      ControlledAggregateSql.Row row = sqlRows.get(index);
      ReducedBucket bucket = javaRows.get(index);
      Definition definition = bucket.definition();
      if (row == null
          || !Objects.equals(row.contractId, definition.key().contractId())
          || !Objects.equals(row.frame, definition.key().frame().name())
          || !Objects.equals(row.bucketStart, definition.key().start())
          || !Objects.equals(row.root, definition.root())
          || !Objects.equals(row.scheduledStart, definition.scheduledStart())
          || !Objects.equals(row.scheduledEnd, definition.scheduledEnd())
          || !Objects.equals(row.actualEnd, definition.actualEnd())
          || !Objects.equals(row.tradingDate, definition.tradingDate())
          || !Objects.equals(row.weekMonday, definition.weekMonday())
          || row.partialRange != definition.partialRange()
          || row.truncated != definition.truncated()
          || !Objects.equals(row.quality, bucket.quality().name())
          || row.expectedTradingMinutes != bucket.coverage().expectedTradingMinutes()
          || row.observedMinutes != bucket.coverage().observedMinutes()
          || row.verifiedNoTradeMinutes != bucket.coverage().verifiedNoTradeMinutes()
          || row.scheduledClosureMinutes != bucket.coverage().scheduledClosureMinutes()
          || row.unknownMinutes != bucket.coverage().unknownMinutes()
          || row.hasCandle != bucket.bar().isPresent()) {
        throw AggregatePreparationErrors.parityMismatch();
      }
      if (bucket.bar().isPresent()) {
        BucketBar bar = bucket.bar().get();
        if (!Objects.equals(row.barEnd, definition.actualEnd())
            || !Objects.equals(row.availability, definition.actualEnd())
            || !sameDecimal(row.open, bar.open())
            || !sameDecimal(row.high, bar.high())
            || !sameDecimal(row.low, bar.low())
            || !sameDecimal(row.close, bar.close())
            || !Objects.equals(row.volume, bar.volume())
            || !sameNullableDecimal(row.dollarVolume, bar.dollarVolume())
            || !Objects.equals(row.tradeCount, bar.tradeCount())) {
          throw AggregatePreparationErrors.parityMismatch();
        }
      } else if (row.barEnd != null
          || row.availability != null
          || row.open != null
          || row.high != null
          || row.low != null
          || row.close != null
          || row.volume != null
          || row.dollarVolume != null
          || row.tradeCount != null) {
        throw AggregatePreparationErrors.parityMismatch();
      }
    }
  }

  private static boolean sameDecimal(BigDecimal left, BigDecimal right) {
    return left != null && right != null && left.compareTo(right) == 0;
  }

  private static boolean sameNullableDecimal(BigDecimal left, BigDecimal right) {
    if (left == null || right == null) {
      return left == right;
    }
    return left.compareTo(right) == 0;
  }
}
