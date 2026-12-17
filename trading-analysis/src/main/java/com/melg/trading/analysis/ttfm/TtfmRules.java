package com.melg.trading.analysis.ttfm;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

/** Pure TTFM rule helpers shared by the causal detectors and focused unit tests. */
final class TtfmRules {
  private TtfmRules() {}

  static BigDecimal equilibrium(Direction direction, CandleBar bar, boolean fullRange) {
    if (fullRange) {
      return bar.high().add(bar.low()).divide(BigDecimal.valueOf(2), 8, RoundingMode.HALF_UP);
    }
    return direction == Direction.LONG
        ? bar.close().add(bar.low()).divide(BigDecimal.valueOf(2), 8, RoundingMode.HALF_UP)
        : bar.close().add(bar.high()).divide(BigDecimal.valueOf(2), 8, RoundingMode.HALF_UP);
  }

  record RunInfo(int startIndex, BigDecimal level, CandleBar startBar) {}

  static RunInfo opposingRun(
      List<CandleBar> bars, Direction direction, int extremeIndex, Instant sessionStart) {
    int start = extremeIndex;
    int interleavings = 0;
    for (int i = extremeIndex - 1; i >= 0; i--) {
      CandleBar bar = bars.get(i);
      if (sessionStart != null && bar.end().isBefore(sessionStart)) {
        break;
      }
      if (bars.get(i + 1).start().compareTo(bar.end()) != 0) {
        break;
      }
      BigDecimal body = bar.close().subtract(bar.open()).abs();
      boolean doji = body.signum() == 0;
      boolean opposing =
          direction == Direction.LONG
              ? bar.close().compareTo(bar.open()) < 0
              : bar.close().compareTo(bar.open()) > 0;
      if (opposing || doji) {
        start = i;
        continue;
      }
      if (interleavings == 0) {
        BigDecimal priorBody = precedingNonDojiBody(bars, i);
        if (priorBody.signum() > 0
            && body.multiply(BigDecimal.valueOf(2)).compareTo(priorBody) <= 0) {
          interleavings++;
          start = i;
          continue;
        }
      }
      break;
    }
    return new RunInfo(start, bars.get(start).open(), bars.get(start));
  }

  private static BigDecimal precedingNonDojiBody(List<CandleBar> bars, int index) {
    for (int j = index - 1; j >= 0; j--) {
      CandleBar bar = bars.get(j);
      BigDecimal body = bar.close().subtract(bar.open()).abs();
      if (body.signum() > 0) {
        return body;
      }
    }
    return BigDecimal.ZERO;
  }
}
