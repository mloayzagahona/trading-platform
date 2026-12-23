package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.StrictEligibility;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;

/** Maps one controlled snapshot_bars result row into an immutable bar. */
final class SnapshotBarMapper {
  private SnapshotBarMapper() {}

  static SnapshotBar map(ResultSet rs) throws SQLException {

    String contractId = rs.getString("contract_id");
    MarketFrame frame = MarketFrame.valueOf(rs.getString("frame"));
    Instant start = rs.getTimestamp("bar_start").toInstant();
    Instant actualEnd = rs.getTimestamp("actual_end").toInstant();
    Instant availability = rs.getTimestamp("availability").toInstant();
    if (!actualEnd.equals(availability)) {
      throw new SQLException("snapshot bar availability differs from actual end");
    }
    BigDecimal dollarVolume = rs.getBigDecimal("dollar_volume");
    Object tradeCountObject = rs.getObject("trade_count");
    Long tradeCount = tradeCountObject == null ? null : ((Number) tradeCountObject).longValue();
    BucketMapping.Key key = new BucketMapping.Key(contractId, frame, start);
    BucketBar bar =
        new BucketBar(
            key,
            actualEnd,
            rs.getBigDecimal("open"),
            rs.getBigDecimal("high"),
            rs.getBigDecimal("low"),
            rs.getBigDecimal("close"),
            rs.getLong("volume"),
            dollarVolume,
            tradeCount);
    CoverageAssessment coverage =
        new CoverageAssessment(
            rs.getLong("expected_trading_minutes"),
            rs.getLong("observed_minutes"),
            rs.getLong("verified_no_trade_minutes"),
            rs.getLong("scheduled_closure_minutes"),
            rs.getLong("unknown_minutes"),
            0L);
    Quality quality = Quality.valueOf(rs.getString("quality"));
    String root = rs.getString("root");
    String decisionReference = rs.getString("decision_reference");
    StrictEligibility eligibility =
        new StrictEligibility(
            key,
            root,
            rs.getBoolean("eligible"),
            rs.getString("eligibility_reason"),
            decisionReference);
    return new SnapshotBar(
        bar,
        rs.getObject("trading_date", LocalDate.class),
        rs.getObject("week_monday", LocalDate.class),
        coverage,
        quality,
        eligibility);
  }
}
