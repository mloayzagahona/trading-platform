package com.melg.trading.app.marketdata;

import com.melg.trading.app.marketdata.ColdBenchmarkResult.Coverage;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

final class ColdCoverageEvidence {
  private ColdCoverageEvidence() {}

  static List<Coverage> read(Connection connection, DatasetId id, Instant from)
      throws SQLException {
    try (var statement =
        connection.prepareStatement(
            """
            SELECT root, frame, min(bucket_start), max(actual_end), bool_and(strict)
            FROM (
                SELECT b.root, b.frame, b.bucket_start, b.actual_end, COALESCE(s.eligible, false) AS strict
                FROM market_data.bucket_definition b
                LEFT JOIN market_data.strict_eligibility s
                       USING (dataset_id, contract_id, frame, bucket_start)
                WHERE b.dataset_id = ?::uuid AND b.frame <> 'M1' AND b.bucket_start >= ?
                UNION ALL
                SELECT b.root, b.frame, b.bucket_start, b.actual_end,
                       m.kind = 'VERIFIED_NO_TRADE' OR c.bar_start IS NOT NULL
                FROM market_data.bucket_definition b
                JOIN market_data.bucket_membership m USING (dataset_id, contract_id, frame, bucket_start)
                LEFT JOIN market_data.candle_1m c ON c.dataset_id = b.dataset_id
                       AND c.contract_id = b.contract_id AND c.bar_start = b.bucket_start
                WHERE b.dataset_id = ?::uuid AND b.frame = 'M1' AND b.bucket_start >= ?
                  AND m.kind <> 'CLOSURE'
            ) evidence GROUP BY root, frame ORDER BY root, frame
            """)) {
      statement.setString(1, id.value());
      statement.setObject(2, from.atOffset(ZoneOffset.UTC));
      statement.setString(3, id.value());
      statement.setObject(4, from.atOffset(ZoneOffset.UTC));
      try (var rows = statement.executeQuery()) {
        List<Coverage> coverage = new ArrayList<>();
        while (rows.next()) {
          coverage.add(
              new Coverage(
                  rows.getString(1),
                  MarketFrame.valueOf(rows.getString(2)),
                  rows.getObject(3, OffsetDateTime.class).toInstant(),
                  rows.getObject(4, OffsetDateTime.class).toInstant(),
                  rows.getBoolean(5)));
        }
        return coverage;
      }
    }
  }
}
