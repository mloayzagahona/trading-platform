package com.melg.trading.backtesting;

import static com.melg.trading.backtesting.BacktestingFixtures.T0;
import static com.melg.trading.backtesting.BacktestingFixtures.bar;
import static com.melg.trading.backtesting.BacktestingFixtures.config;
import static com.melg.trading.backtesting.BacktestingFixtures.instrument;
import static com.melg.trading.backtesting.BacktestingFixtures.longMarket;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.backtesting.RiskDecision;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Matched active-stop/target pair differing only in the exit bar's low. */
class P6AmbiguitySensitivityTest {
  @Test
  void singleLowEditSwitchesAmbiguousStopToTargetOnlyExit() {
    CandleBar ambiguousBar = exitBar("19989.00");
    CandleBar targetOnlyBar = exitBar("19990.25");
    assertEquals(ambiguousBar.start(), targetOnlyBar.start());
    assertEquals(ambiguousBar.end(), targetOnlyBar.end());
    assertEquals(ambiguousBar.open(), targetOnlyBar.open());
    assertEquals(ambiguousBar.high(), targetOnlyBar.high());
    assertEquals(ambiguousBar.close(), targetOnlyBar.close());
    assertEquals(ambiguousBar.volume(), targetOnlyBar.volume());
    assertNotEquals(ambiguousBar.low(), targetOnlyBar.low());

    Result ambiguous = run(ambiguousBar);
    Result targetOnly = run(targetOnlyBar);

    assertEquals(1, ambiguous.ledger().trades().size());
    assertEquals(1, targetOnly.ledger().trades().size());
    assertEquals(2, ambiguous.ledger().fills().size());
    assertEquals(2, targetOnly.ledger().fills().size());

    assertEquals(new BigDecimal("19989.75"), ambiguous.ledger().fills().get(1).fillPrice());
    assertEquals(new BigDecimal("20010.00"), targetOnly.ledger().fills().get(1).fillPrice());
    assertEquals(new BigDecimal("-22.30"), ambiguous.ledger().trades().getFirst().netPnl());
    assertEquals(new BigDecimal("18.20"), targetOnly.ledger().trades().getFirst().netPnl());
    assertEquals(
        new BigDecimal("40.50"),
        targetOnly
            .ledger()
            .trades()
            .getFirst()
            .netPnl()
            .subtract(ambiguous.ledger().trades().getFirst().netPnl()));

    assertEquals("STOP_FIRST_AMBIGUOUS", ambiguous.ledger().trades().getFirst().ambiguityMarker());
    assertNull(targetOnly.ledger().trades().getFirst().ambiguityMarker());
    assertEquals(1, ambiguityEvents(ambiguous.journal()));
    assertEquals(0, ambiguityEvents(targetOnly.journal()));
    assertTrue(ambiguous.ledger().fills().get(1).reason().equals("STOP"));
    assertEquals("TARGET", targetOnly.ledger().fills().get(1).reason());
  }

  private static Result run(CandleBar exitBar) {
    var config = config();
    var ledger = new TradingLedger(config, instrument());
    var risk = new RiskManager(config, instrument());
    var journal = new EventJournal();
    var simulator = new ExecutionSimulator(config, instrument(), ledger, journal);
    var intent = longMarket("matched", "20000.00", "19990.00", "20010.00");
    RiskDecision decision =
        risk.validate(intent, BacktestingFixtures.PROFILE, T0, ledger, new BigDecimal("20000.00"));
    simulator.submitEntry(intent, decision, T0);
    assertEquals(
        1,
        simulator
            .processInterval(
                bar(T0.plusSeconds(60), "20000.00", "20001.00", "19999.00", "20000.00"),
                T0.plusSeconds(60))
            .size());
    var exitReports = simulator.processInterval(exitBar, T0.plusSeconds(120));
    assertEquals(1, exitReports.size());
    return new Result(ledger, journal);
  }

  private static long ambiguityEvents(EventJournal journal) {
    return journal.events().stream()
        .filter(event -> event.type().equals("AMBIGUITY_RESOLVED"))
        .count();
  }

  private static CandleBar exitBar(String low) {
    return bar(T0.plusSeconds(120), "20000.00", "20011.00", low, "20000.00");
  }

  private record Result(TradingLedger ledger, EventJournal journal) {}
}
