package com.melg.trading.analysis.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.replay.ResearchAnalysis.Rule;
import com.melg.trading.analysis.replay.ResearchAnalysis.Sample;
import com.melg.trading.analysis.replay.ResearchAnalysis.Value;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.StrictEligibility;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ResearchAnalysisTest {
  private static final String ROOT = "ES";
  private static final String CONTRACT = "ESZ6";
  private static final Instant T1430 = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant T1431 = Instant.parse("2026-12-18T14:31:00Z");
  private static final Instant T1432 = Instant.parse("2026-12-18T14:32:00Z");

  private static SnapshotBar bar(
      String root,
      String contract,
      Instant start,
      Instant end,
      String price,
      boolean eligible,
      String reason) {
    Key key = new Key(contract, MarketFrame.M1, start);
    BigDecimal value = new BigDecimal(price);
    BucketBar bucket =
        new BucketBar(key, end, value, value, value, value, 10L, new BigDecimal("1000.00"), 2L);
    StrictEligibility eligibility = new StrictEligibility(key, root, eligible, reason, "decision");
    LocalDate date = start.atZone(java.time.ZoneOffset.UTC).toLocalDate();
    return new SnapshotBar(
        bucket,
        date,
        date.minusDays(date.getDayOfWeek().getValue() - 1),
        new CoverageAssessment(1, 1, 0, 0, 0, 0L),
        Quality.COMPLETE,
        eligibility);
  }

  private static StrictInput input(String root, Optional<SnapshotBar> bar) {
    return new StrictInput(root, MarketFrame.M1, bar);
  }

  private static Value value(List<Value> values, String root) {
    return values.stream().filter(item -> item.root().equals(root)).findFirst().orElseThrow();
  }

  @Test
  void resetSeedsSuccessorAndDoesNotMixPrices() {
    ResearchAnalysis analysis = new ResearchAnalysis(Map.of(MarketFrame.M1, new Rule(1, 2)));
    SnapshotBar seed = bar(ROOT, CONTRACT, T1430, T1431, "20000.00", false, "INACTIVE_CONTRACT");
    SnapshotBar current = bar(ROOT, CONTRACT, T1431, T1432, "20000.25", true, "ACTIVE_CONTRACT");
    analysis.reset(new RootSeed(ROOT, Optional.of(CONTRACT), T1431, List.of(seed)));

    List<Value> values = analysis.accept(T1432, List.of(input(ROOT, Optional.of(current))));

    Sample sample = value(values, ROOT).sample().orElseThrow();
    assertEquals(1, sample.index());
    assertEquals(0, new BigDecimal("20000.125").compareTo(sample.sma()));
  }

  @Test
  void insufficientWarmupWaitsForLaterValidCloses() {
    ResearchAnalysis analysis = new ResearchAnalysis(Map.of(MarketFrame.M1, new Rule(1, 2)));
    analysis.reset(new RootSeed(ROOT, Optional.of(CONTRACT), T1430, List.of()));
    SnapshotBar first = bar(ROOT, CONTRACT, T1430, T1431, "20000.00", true, "ACTIVE_CONTRACT");
    SnapshotBar second = bar(ROOT, CONTRACT, T1431, T1432, "20000.25", true, "ACTIVE_CONTRACT");

    Value firstValue =
        value(analysis.accept(T1431, List.of(input(ROOT, Optional.of(first)))), ROOT);
    assertTrue(firstValue.sample().isEmpty());
    Value secondValue =
        value(analysis.accept(T1432, List.of(input(ROOT, Optional.of(second)))), ROOT);
    Sample sample = secondValue.sample().orElseThrow();
    assertEquals(1, sample.index());
    assertEquals(0, new BigDecimal("20000.125").compareTo(sample.sma()));
  }

  @Test
  void unavailableCorrelationDoesNotReuseOldValue() {
    ResearchAnalysis analysis = new ResearchAnalysis(Map.of(MarketFrame.M1, new Rule(1, 2)));
    SnapshotBar seed = bar(ROOT, CONTRACT, T1430, T1431, "20000.00", false, "INACTIVE_CONTRACT");
    analysis.reset(new RootSeed(ROOT, Optional.of(CONTRACT), T1431, List.of(seed)));

    Value unavailable = value(analysis.accept(T1432, List.of(input(ROOT, Optional.empty()))), ROOT);

    assertFalse(unavailable.sample().isPresent());
    assertEquals(Optional.of(CONTRACT), unavailable.contractId());
  }

  @Test
  void duplicateCorrelationIsNotReappended() {
    ResearchAnalysis analysis = new ResearchAnalysis(Map.of(MarketFrame.M1, new Rule(0, 1)));
    analysis.reset(new RootSeed(ROOT, Optional.of(CONTRACT), T1430, List.of()));
    SnapshotBar bar = bar(ROOT, CONTRACT, T1430, T1431, "20000.00", true, "ACTIVE_CONTRACT");

    Value first = value(analysis.accept(T1431, List.of(input(ROOT, Optional.of(bar)))), ROOT);
    Value second = value(analysis.accept(T1432, List.of(input(ROOT, Optional.of(bar)))), ROOT);

    assertEquals(0, first.sample().orElseThrow().index());
    assertEquals(0, second.sample().orElseThrow().index());
    assertEquals(0, new BigDecimal("20000.00").compareTo(second.sample().orElseThrow().sma()));
  }

  @Test
  void secondRootKeepsItsSeries() {
    ResearchAnalysis analysis = new ResearchAnalysis(Map.of(MarketFrame.M1, new Rule(0, 1)));
    analysis.reset(new RootSeed("ES", Optional.of("ESZ6"), T1430, List.of()));
    analysis.reset(new RootSeed("NQ", Optional.of("NQZ6"), T1430, List.of()));
    SnapshotBar es = bar("ES", "ESZ6", T1430, T1431, "100.00", true, "ACTIVE_CONTRACT");
    SnapshotBar nq = bar("NQ", "NQZ6", T1430, T1431, "200.00", true, "ACTIVE_CONTRACT");

    List<Value> values =
        analysis.accept(T1431, List.of(input("ES", Optional.of(es)), input("NQ", Optional.of(nq))));

    assertEquals(
        0, new BigDecimal("100.00").compareTo(value(values, "ES").sample().orElseThrow().sma()));
    assertEquals(
        0, new BigDecimal("200.00").compareTo(value(values, "NQ").sample().orElseThrow().sma()));
  }
}
