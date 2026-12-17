package com.melg.trading.backtesting.reporting;

import com.melg.trading.core.backtesting.EquityPoint;
import com.melg.trading.core.backtesting.Fill;
import com.melg.trading.core.backtesting.OrderRole;
import com.melg.trading.core.backtesting.OrderStatus;
import com.melg.trading.core.backtesting.OrderType;
import com.melg.trading.core.backtesting.SimulatedOrder;
import com.melg.trading.core.backtesting.TradeRecord;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Renders deterministic CSV report artifacts from core report records. */
public final class CsvReportRenderer {
  private static final String SCHEMA = ManifestRenderer.SCHEMA_VERSION;

  private CsvReportRenderer() {}

  public static byte[] signals(List<SignalRow> rows) {
    var headers =
        List.of(
            "schema_version",
            "watermark_utc",
            "profile_id",
            "contract_id",
            "intent_id",
            "direction",
            "entry_policy",
            "entry_price",
            "stop_price",
            "target_price",
            "quantity",
            "available_at_utc",
            "expires_at_utc",
            "setup_id",
            "evidence_ids",
            "arbitration_status",
            "risk_decision_id",
            "risk_status",
            "rejection_reason",
            "order_id");
    var ordered =
        rows.stream()
            .sorted(
                Comparator.comparing(SignalRow::watermark)
                    .thenComparing(SignalRow::profileId)
                    .thenComparing(SignalRow::intentId))
            .toList();
    var data = new ArrayList<List<String>>();
    for (SignalRow row : ordered) {
      data.add(
          java.util.Arrays.asList(
              SCHEMA,
              instant(row.watermark()),
              text(row.profileId()),
              text(row.contractId()),
              text(row.intentId()),
              text(row.direction()),
              text(row.entryPolicy()),
              decimal(row.entryPrice()),
              decimal(row.stopPrice()),
              decimal(row.targetPrice()),
              Integer.toString(row.quantity()),
              instant(row.availableAt()),
              instant(row.expiresAt()),
              text(row.setupId()),
              String.join("|", row.evidenceIds()),
              text(row.arbitrationStatus()),
              text(row.riskDecisionId()),
              text(row.riskStatus()),
              text(row.rejectionReason()),
              text(row.orderId())));
    }
    return CsvSupport.render(headers, data);
  }

  public static byte[] rejectedSignals(List<RejectedSignalRow> rows) {
    var headers =
        List.of(
            "schema_version",
            "watermark_utc",
            "profile_id",
            "contract_id",
            "intent_id",
            "direction",
            "stage",
            "reason",
            "risk_decision_id");
    var ordered =
        rows.stream()
            .sorted(
                Comparator.comparing(RejectedSignalRow::watermark)
                    .thenComparing(RejectedSignalRow::profileId)
                    .thenComparing(RejectedSignalRow::intentId)
                    .thenComparing(RejectedSignalRow::stage))
            .toList();
    var data = new ArrayList<List<String>>();
    for (RejectedSignalRow row : ordered) {
      data.add(
          java.util.Arrays.asList(
              SCHEMA,
              instant(row.watermark()),
              text(row.profileId()),
              text(row.contractId()),
              text(row.intentId()),
              text(row.direction()),
              text(row.stage()),
              text(row.reason()),
              text(row.riskDecisionId())));
    }
    return CsvSupport.render(headers, data);
  }

  public static byte[] orders(List<SimulatedOrder> rows) {
    var headers =
        List.of(
            "schema_version",
            "order_id",
            "intent_id",
            "risk_decision_id",
            "profile_id",
            "contract_id",
            "direction",
            "role",
            "type",
            "quantity",
            "price",
            "submitted_at_utc",
            "available_at_utc",
            "expires_at_utc",
            "active_from_utc",
            "status",
            "terminal_at_utc",
            "terminal_reason",
            "evidence_ids",
            "planned_risk");
    var ordered =
        rows.stream()
            .sorted(
                Comparator.comparing(SimulatedOrder::submittedAt)
                    .thenComparing(SimulatedOrder::orderId))
            .toList();
    var data = new ArrayList<List<String>>();
    for (SimulatedOrder row : ordered) {
      data.add(
          java.util.Arrays.asList(
              SCHEMA,
              text(row.orderId()),
              text(row.intentId()),
              text(row.riskDecisionId()),
              text(row.profileId()),
              text(row.contractId()),
              text(row.direction()),
              role(row.role()),
              type(row.type()),
              Integer.toString(row.quantity()),
              decimal(row.price()),
              instant(row.submittedAt()),
              instant(row.availableAt()),
              instant(row.expiresAt()),
              instant(row.activeFrom()),
              status(row.status()),
              instant(row.terminalAt()),
              text(row.terminalReason()),
              String.join("|", row.evidenceIds()),
              decimal(row.plannedRisk())));
    }
    return CsvSupport.render(headers, data);
  }

  public static byte[] fills(List<Fill> rows) {
    var headers =
        List.of(
            "schema_version",
            "fill_id",
            "order_id",
            "intent_id",
            "risk_decision_id",
            "profile_id",
            "contract_id",
            "direction",
            "role",
            "quantity",
            "fill_price",
            "modeled_price",
            "slippage_amount",
            "fee",
            "spread_cost",
            "watermark_utc",
            "interval_start_utc",
            "interval_end_utc",
            "reason");
    var ordered =
        rows.stream()
            .sorted(
                Comparator.comparing(Fill::watermark)
                    .thenComparing(Fill::intervalStart)
                    .thenComparing(Fill::fillId))
            .toList();
    var data = new ArrayList<List<String>>();
    for (Fill row : ordered) {
      data.add(
          java.util.Arrays.asList(
              SCHEMA,
              text(row.fillId()),
              text(row.orderId()),
              text(row.intentId()),
              text(row.riskDecisionId()),
              text(row.profileId()),
              text(row.contractId()),
              text(row.direction()),
              role(row.role()),
              Integer.toString(row.quantity()),
              decimal(row.fillPrice()),
              decimal(row.modeledPrice()),
              decimal(row.slippageAmount()),
              decimal(row.fee()),
              decimal(row.spreadCost()),
              instant(row.watermark()),
              instant(row.intervalStart()),
              instant(row.intervalEnd()),
              text(row.reason())));
    }
    return CsvSupport.render(headers, data);
  }

  public static byte[] trades(List<TradeRecord> rows) {
    var headers =
        List.of(
            "schema_version",
            "trade_id",
            "intent_id",
            "risk_decision_id",
            "profile_id",
            "contract_id",
            "direction",
            "quantity",
            "entry_fill_id",
            "exit_fill_id",
            "entry_watermark_utc",
            "exit_watermark_utc",
            "entry_price",
            "exit_price",
            "planned_risk",
            "gross_pnl",
            "fees",
            "spread_cost",
            "slippage_cost",
            "net_pnl",
            "exit_reason",
            "ambiguity_marker");
    var ordered =
        rows.stream()
            .sorted(
                Comparator.comparing(TradeRecord::entryWatermark)
                    .thenComparing(TradeRecord::tradeId))
            .toList();
    var data = new ArrayList<List<String>>();
    for (TradeRecord row : ordered) {
      data.add(
          java.util.Arrays.asList(
              SCHEMA,
              text(row.tradeId()),
              text(row.intentId()),
              text(row.riskDecisionId()),
              text(row.profileId()),
              text(row.contractId()),
              text(row.direction()),
              Integer.toString(row.quantity()),
              text(row.entryFillId()),
              text(row.exitFillId()),
              instant(row.entryWatermark()),
              instant(row.exitWatermark()),
              decimal(row.entryPrice()),
              decimal(row.exitPrice()),
              decimal(row.plannedRisk()),
              decimal(row.grossPnl()),
              decimal(row.fees()),
              decimal(row.spreadCost()),
              decimal(row.slippageCost()),
              decimal(row.netPnl()),
              text(row.exitReason()),
              text(row.ambiguityMarker())));
    }
    return CsvSupport.render(headers, data);
  }

  public static byte[] equityCurve(List<EquityPoint> rows) {
    var headers =
        List.of(
            "schema_version",
            "watermark_utc",
            "cash",
            "realized_net_pnl",
            "unrealized_gross_pnl",
            "fees_cumulative",
            "spread_cumulative",
            "equity",
            "peak_equity",
            "drawdown",
            "drawdown_percent",
            "open_positions");
    var ordered = rows.stream().sorted(Comparator.comparing(EquityPoint::watermark)).toList();
    var data = new ArrayList<List<String>>();
    for (EquityPoint row : ordered) {
      data.add(
          java.util.Arrays.asList(
              SCHEMA,
              instant(row.watermark()),
              decimal(row.cash()),
              decimal(row.realizedNetPnl()),
              decimal(row.unrealizedGrossPnl()),
              decimal(row.feesCumulative()),
              decimal(row.spreadCumulative()),
              decimal(row.equity()),
              decimal(row.peakEquity()),
              decimal(row.drawdown()),
              decimal(row.drawdownPercent()),
              Integer.toString(row.openPositions())));
    }
    return CsvSupport.render(headers, data);
  }

  private static String text(Object value) {
    return value == null ? null : value.toString();
  }

  private static String decimal(BigDecimal value) {
    return value == null ? null : value.toPlainString();
  }

  private static String instant(Instant value) {
    return value == null ? null : value.toString();
  }

  private static String role(OrderRole role) {
    return role.name();
  }

  private static String type(OrderType type) {
    return type.name();
  }

  private static String status(OrderStatus status) {
    return status.name();
  }
}
