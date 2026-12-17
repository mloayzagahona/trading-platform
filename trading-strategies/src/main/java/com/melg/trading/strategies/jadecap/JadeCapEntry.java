package com.melg.trading.strategies.jadecap;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Exact price geometry for a JadeCap setup; order ownership remains with P4. */
record JadeCapEntry(Direction direction, BigDecimal limit, BigDecimal stop, BigDecimal tick) {
  static JadeCapEntry from(Direction direction, CandleBar setup, BigDecimal eq, BigDecimal tick) {
    boolean longSide = direction == Direction.LONG;
    BigDecimal limit = onTick(eq, tick, longSide ? RoundingMode.FLOOR : RoundingMode.CEILING);
    BigDecimal stop = longSide ? setup.low().subtract(tick) : setup.high().add(tick);
    return new JadeCapEntry(direction, limit, stop, tick);
  }

  BigDecimal targetFrom(BigDecimal fill) {
    var signedRisk = fill.subtract(stop);
    return onTick(
        fill.add(signedRisk.multiply(BigDecimal.valueOf(3))),
        tick,
        direction == Direction.LONG ? RoundingMode.CEILING : RoundingMode.FLOOR);
  }

  boolean validAt(BigDecimal fill) {
    return fill.signum() > 0
        && stop.signum() > 0
        && targetFrom(fill).signum() > 0
        && (direction == Direction.LONG ? fill.compareTo(stop) > 0 : fill.compareTo(stop) < 0);
  }

  boolean touchesParent(CandleBar bar) {
    return direction == Direction.LONG
        ? bar.low().compareTo(stop.add(tick)) <= 0
        : bar.high().compareTo(stop.subtract(tick)) >= 0;
  }

  private static BigDecimal onTick(BigDecimal price, BigDecimal tick, RoundingMode rounding) {
    return price.divide(tick, 0, rounding).multiply(tick);
  }
}
