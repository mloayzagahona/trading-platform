package com.melg.trading.backtesting;

import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.EquityPoint;
import com.melg.trading.core.backtesting.Fill;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.backtesting.LedgerSnapshot;
import com.melg.trading.core.backtesting.OpenPosition;
import com.melg.trading.core.backtesting.OrderRole;
import com.melg.trading.core.backtesting.TradeRecord;
import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Cash, position, reservation, trade, and mark-to-market equity ledger for one run. */
final class TradingLedger {
  record Reservation(String orderId, String contractId, BigDecimal amount) {}

  static final class PositionState {
    final String intentId;
    final String riskDecisionId;
    final String profileId;
    final String contractId;
    final Direction direction;
    final int quantity;
    final Instant entryWatermark;
    final BigDecimal entryPrice;
    final BigDecimal plannedRisk;
    BigDecimal stopPrice;
    BigDecimal targetPrice;
    Instant targetActiveFrom;
    final String entryOrderId;
    final String entryFillId;
    final List<String> evidenceIds;
    final BigDecimal entryFees;
    final BigDecimal entrySpreadCost;
    final BigDecimal entrySlippageCost;

    private PositionState(
        String intentId,
        String riskDecisionId,
        String profileId,
        String contractId,
        Direction direction,
        int quantity,
        Instant entryWatermark,
        BigDecimal entryPrice,
        BigDecimal plannedRisk,
        BigDecimal stopPrice,
        BigDecimal targetPrice,
        Instant targetActiveFrom,
        String entryOrderId,
        String entryFillId,
        List<String> evidenceIds,
        BigDecimal entryFees,
        BigDecimal entrySpreadCost,
        BigDecimal entrySlippageCost) {
      this.intentId = intentId;
      this.riskDecisionId = riskDecisionId;
      this.profileId = profileId;
      this.contractId = contractId;
      this.direction = direction;
      this.quantity = quantity;
      this.entryWatermark = entryWatermark;
      this.entryPrice = entryPrice;
      this.plannedRisk = plannedRisk;
      this.stopPrice = stopPrice;
      this.targetPrice = targetPrice;
      this.targetActiveFrom = targetActiveFrom;
      this.entryOrderId = entryOrderId;
      this.entryFillId = entryFillId;
      this.evidenceIds = List.copyOf(evidenceIds);
      this.entryFees = entryFees;
      this.entrySpreadCost = entrySpreadCost;
      this.entrySlippageCost = entrySlippageCost;
    }
  }

  private final BacktestConfiguration config;
  private final InstrumentFacts instrument;
  private BigDecimal cash;
  private BigDecimal realizedNetPnl = Monetary.ZERO_MONEY;
  private BigDecimal feesCumulative = Monetary.ZERO_MONEY;
  private BigDecimal spreadCumulative = Monetary.ZERO_MONEY;
  private BigDecimal slippageCumulative = Monetary.ZERO_MONEY;
  private BigDecimal peakEquity;
  private BigDecimal lastEquity;
  private Instant lastMarkWatermark;
  private BigDecimal lastMarkPrice;
  private PositionState position;
  private final Map<String, Reservation> reservations = new LinkedHashMap<>();
  private final List<Fill> fills = new ArrayList<>();
  private final List<TradeRecord> trades = new ArrayList<>();
  private final List<EquityPoint> equityCurve = new ArrayList<>();

  TradingLedger(BacktestConfiguration config, InstrumentFacts instrument) {
    this.config = Objects.requireNonNull(config, "config");
    this.instrument = Objects.requireNonNull(instrument, "instrument");
    this.cash = Monetary.money(config.initialCapital());
    this.peakEquity = Monetary.money(config.initialCapital());
    this.lastEquity = this.peakEquity;
  }

  BacktestConfiguration configuration() {
    return config;
  }

  InstrumentFacts instrument() {
    return instrument;
  }

  BigDecimal cash() {
    return cash;
  }

  BigDecimal realizedNetPnl() {
    return realizedNetPnl;
  }

  BigDecimal feesCumulative() {
    return feesCumulative;
  }

  BigDecimal spreadCumulative() {
    return spreadCumulative;
  }

  BigDecimal slippageCumulative() {
    return slippageCumulative;
  }

  BigDecimal lastEquity() {
    return lastEquity;
  }

  Instant lastMarkWatermark() {
    return lastMarkWatermark;
  }

  BigDecimal lastMarkPrice() {
    return lastMarkPrice;
  }

  List<Fill> fills() {
    return List.copyOf(fills);
  }

  List<TradeRecord> trades() {
    return List.copyOf(trades);
  }

  List<EquityPoint> equityCurve() {
    return List.copyOf(equityCurve);
  }

  Optional<PositionState> position() {
    return Optional.ofNullable(position);
  }

  boolean hasOpenPosition() {
    return position != null;
  }

  boolean isExposed(String contractId) {
    if (position != null && position.contractId.equals(contractId)) {
      return true;
    }
    return reservations.values().stream().anyMatch(r -> r.contractId().equals(contractId));
  }

  Set<String> exposedContracts() {
    var exposed = new LinkedHashSet<String>();
    reservations.values().forEach(r -> exposed.add(r.contractId()));
    if (position != null) {
      exposed.add(position.contractId);
    }
    return Set.copyOf(exposed);
  }

  BigDecimal reservedRiskTotal() {
    BigDecimal total = Monetary.ZERO_MONEY;
    for (Reservation reservation : reservations.values()) {
      total = total.add(reservation.amount());
    }
    if (position != null) {
      total = total.add(position.plannedRisk);
    }
    return Monetary.money(total);
  }

  void reserve(String orderId, String contractId, BigDecimal amount) {
    reservations.put(orderId, new Reservation(orderId, contractId, Monetary.money(amount)));
  }

  boolean releaseReservation(String orderId) {
    return reservations.remove(orderId) != null;
  }

  BigDecimal equityAt(BigDecimal markPrice) {
    return Monetary.money(cash.add(unrealizedGross(markPrice)));
  }

  BigDecimal availableRisk(BigDecimal markPrice) {
    return Monetary.money(equityAt(markPrice).subtract(reservedRiskTotal()));
  }

  Fill applyEntryFill(
      WorkingOrder order,
      BigDecimal fillPrice,
      BigDecimal modeledPrice,
      Instant watermark,
      Instant intervalStart,
      Instant intervalEnd,
      String fillId,
      String reason) {
    if (position != null) {
      throw new IllegalStateException("ledger already holds an open position");
    }
    BigDecimal fee = sideFee(order.quantity);
    BigDecimal spread = sideEntrySpreadCost(order.quantity);
    BigDecimal slippage = slippageAmount(order.quantity, fillPrice, modeledPrice);
    cash = Monetary.money(cash.subtract(fee).subtract(spread));
    feesCumulative = Monetary.money(feesCumulative.add(fee));
    spreadCumulative = Monetary.money(spreadCumulative.add(spread));
    slippageCumulative = Monetary.money(slippageCumulative.add(slippage));
    reservations.remove(order.orderId);
    Fill fill =
        new Fill(
            fillId,
            order.orderId,
            order.intentId,
            order.riskDecisionId,
            order.profileId,
            order.contractId,
            order.direction,
            OrderRole.ENTRY,
            order.quantity,
            fillPrice,
            modeledPrice,
            slippage,
            fee,
            spread,
            watermark,
            intervalStart,
            intervalEnd,
            reason);
    fills.add(fill);
    position =
        new PositionState(
            order.intentId,
            order.riskDecisionId,
            order.profileId,
            order.contractId,
            order.direction,
            order.quantity,
            watermark,
            fillPrice,
            order.plannedRisk,
            Objects.requireNonNull(order.stopPrice, "entry stopPrice"),
            Objects.requireNonNull(order.targetPrice, "entry targetPrice"),
            watermark,
            order.orderId,
            fillId,
            order.evidenceIds,
            fee,
            spread,
            slippage);
    return fill;
  }

  Fill applyExitFill(
      WorkingOrder order,
      BigDecimal fillPrice,
      BigDecimal modeledPrice,
      Instant watermark,
      Instant intervalStart,
      Instant intervalEnd,
      String fillId,
      String reason,
      String exitReason,
      String ambiguityMarker,
      BigDecimal stopPrice,
      BigDecimal targetPrice) {
    if (position == null) {
      throw new IllegalStateException("exit fill requires an open position");
    }
    PositionState closing = position;
    BigDecimal fee = sideFee(closing.quantity);
    BigDecimal spread = sideExitSpreadCost(closing.quantity, closing.entrySpreadCost);
    BigDecimal slippage = slippageAmount(closing.quantity, fillPrice, modeledPrice);
    BigDecimal side =
        closing.direction == Direction.LONG ? BigDecimal.ONE : BigDecimal.ONE.negate();
    BigDecimal gross =
        Monetary.money(
            side.multiply(fillPrice.subtract(closing.entryPrice))
                .multiply(instrument.pointValue())
                .multiply(BigDecimal.valueOf(closing.quantity)));
    BigDecimal totalFees = Monetary.money(closing.entryFees.add(fee));
    BigDecimal totalSpread = Monetary.money(closing.entrySpreadCost.add(spread));
    BigDecimal totalSlippage = Monetary.money(closing.entrySlippageCost.add(slippage));
    BigDecimal net = Monetary.money(gross.subtract(totalFees).subtract(totalSpread));
    cash = Monetary.money(cash.add(gross).subtract(fee).subtract(spread));
    feesCumulative = Monetary.money(feesCumulative.add(fee));
    spreadCumulative = Monetary.money(spreadCumulative.add(spread));
    slippageCumulative = Monetary.money(slippageCumulative.add(slippage));
    realizedNetPnl = Monetary.money(realizedNetPnl.add(net));
    Fill fill =
        new Fill(
            fillId,
            order.orderId,
            closing.intentId,
            closing.riskDecisionId,
            closing.profileId,
            closing.contractId,
            closing.direction,
            order.role,
            closing.quantity,
            fillPrice,
            modeledPrice,
            slippage,
            fee,
            spread,
            watermark,
            intervalStart,
            intervalEnd,
            reason);
    fills.add(fill);
    trades.add(
        new TradeRecord(
            "trade:" + closing.intentId,
            closing.intentId,
            closing.riskDecisionId,
            closing.profileId,
            closing.contractId,
            closing.direction,
            closing.quantity,
            closing.entryFillId,
            fillId,
            closing.entryWatermark,
            watermark,
            closing.entryPrice,
            fillPrice,
            closing.plannedRisk,
            gross,
            totalFees,
            totalSpread,
            totalSlippage,
            net,
            exitReason,
            ambiguityMarker));
    position = null;
    return fill;
  }

  EquityPoint mark(Instant watermark, BigDecimal markPrice) {
    Objects.requireNonNull(watermark, "watermark");
    Objects.requireNonNull(markPrice, "markPrice");
    BigDecimal unrealized = unrealizedGross(markPrice);
    BigDecimal equity = Monetary.money(cash.add(unrealized));
    if (equity.compareTo(peakEquity) > 0) {
      peakEquity = equity;
    }
    BigDecimal drawdown = Monetary.money(peakEquity.subtract(equity));
    BigDecimal drawdownPercent =
        peakEquity.signum() > 0
            ? Monetary.percent(
                drawdown
                    .divide(peakEquity, 12, java.math.RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)))
            : Monetary.ZERO_PERCENT;
    lastMarkWatermark = watermark;
    lastMarkPrice = markPrice;
    lastEquity = equity;
    EquityPoint point =
        new EquityPoint(
            watermark,
            cash,
            realizedNetPnl,
            unrealized,
            feesCumulative,
            spreadCumulative,
            equity,
            peakEquity,
            drawdown,
            drawdownPercent,
            position == null ? 0 : 1);
    equityCurve.add(point);
    return point;
  }

  OpenPosition openPosition() {
    if (position == null) {
      return null;
    }
    BigDecimal mark = lastMarkPrice == null ? position.entryPrice : lastMarkPrice;
    Instant markWatermark = lastMarkWatermark == null ? position.entryWatermark : lastMarkWatermark;
    return new OpenPosition(
        position.intentId,
        position.riskDecisionId,
        position.profileId,
        position.contractId,
        position.direction,
        position.quantity,
        position.entryWatermark,
        position.entryPrice,
        position.plannedRisk,
        position.stopPrice,
        position.targetPrice,
        markWatermark,
        mark,
        unrealizedGross(mark),
        Monetary.money(position.entryFees.add(position.entrySpreadCost)),
        position.entryOrderId,
        position.entryFillId,
        position.evidenceIds);
  }

  LedgerSnapshot snapshot() {
    BigDecimal mark = lastMarkPrice == null ? cash : lastMarkPrice;
    BigDecimal unrealized = unrealizedGross(mark);
    return new LedgerSnapshot(
        lastMarkWatermark == null ? Instant.EPOCH : lastMarkWatermark,
        cash,
        realizedNetPnl,
        unrealized,
        feesCumulative,
        spreadCumulative,
        Monetary.money(cash.add(unrealized)),
        position == null ? 0 : 1);
  }

  private BigDecimal unrealizedGross(BigDecimal markPrice) {
    if (position == null) {
      return Monetary.ZERO_MONEY;
    }
    BigDecimal side =
        position.direction == Direction.LONG ? BigDecimal.ONE : BigDecimal.ONE.negate();
    return Monetary.money(
        side.multiply(markPrice.subtract(position.entryPrice))
            .multiply(instrument.pointValue())
            .multiply(BigDecimal.valueOf(position.quantity)));
  }

  private BigDecimal sideFee(int quantity) {
    return Monetary.money(config.feePerContractPerSide().multiply(BigDecimal.valueOf(quantity)));
  }

  private BigDecimal sideEntrySpreadCost(int quantity) {
    return Monetary.entrySpreadShare(instrument, config.spreadTicks(), quantity);
  }

  private BigDecimal sideExitSpreadCost(int quantity, BigDecimal entrySpread) {
    return Monetary.exitSpreadShare(instrument, config.spreadTicks(), quantity, entrySpread);
  }

  private BigDecimal slippageAmount(int quantity, BigDecimal fillPrice, BigDecimal modeledPrice) {
    return Monetary.money(
        fillPrice
            .subtract(modeledPrice)
            .abs()
            .multiply(instrument.pointValue())
            .multiply(BigDecimal.valueOf(quantity)));
  }
}
