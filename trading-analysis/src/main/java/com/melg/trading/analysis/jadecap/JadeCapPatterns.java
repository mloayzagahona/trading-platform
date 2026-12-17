package com.melg.trading.analysis.jadecap;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.strategy.Direction;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Independent predicates for JadeCap formation and location. */
final class JadeCapPatterns {
  private JadeCapPatterns() {}

  static boolean complete(CandleBar bar) {
    return !bar.truncated()
        && Duration.between(bar.start(), bar.end()).equals(Duration.ofHours(1))
        && bar.volume() >= 0
        && bar.low().signum() > 0
        && bar.low().compareTo(bar.open().min(bar.close())) <= 0
        && bar.high().compareTo(bar.open().max(bar.close())) >= 0;
  }

  static Optional<Direction> outside(CandleBar prior, CandleBar setup) {
    if (!complete(prior)
        || !complete(setup)
        || !prior.contractId().equals(setup.contractId())
        || !prior.end().equals(setup.start())
        || setup.high().compareTo(setup.low()) == 0) {
      return Optional.empty();
    }
    if (setup.low().compareTo(prior.low()) < 0 && setup.close().compareTo(prior.high()) > 0) {
      return Optional.of(Direction.LONG);
    }
    if (setup.high().compareTo(prior.high()) > 0 && setup.close().compareTo(prior.low()) < 0) {
      return Optional.of(Direction.SHORT);
    }
    return Optional.empty();
  }

  static boolean atExtreme(Direction direction, CandleBar setup, List<CandleBar> preceding) {
    return switch (direction) {
      case LONG -> preceding.stream().allMatch(bar -> setup.low().compareTo(bar.low()) <= 0);
      case SHORT -> preceding.stream().allMatch(bar -> setup.high().compareTo(bar.high()) >= 0);
    };
  }
}
