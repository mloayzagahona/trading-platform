package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MinuteCoverageTest {
  private static final String CONTRACT = "ESM1";

  private static MinuteBar bar(Instant start) {
    return new MinuteBar(
        CONTRACT,
        Timeframe.MINUTE_1,
        start,
        start.plusSeconds(60),
        new BigDecimal("1.00"),
        new BigDecimal("1.50"),
        new BigDecimal("0.75"),
        new BigDecimal("1.25"),
        100,
        null,
        null,
        1,
        1,
        1,
        0,
        Quality.COMPLETE,
        "src");
  }

  private static MarketDataMetadata metadata(
      Instant start, Instant end, List<Instant> closures, List<Instant> noTrades) {
    return metadata(start, end, closures, noTrades, List.of());
  }

  private static MarketDataMetadata metadata(
      Instant start,
      Instant end,
      List<Instant> closures,
      List<Instant> noTrades,
      List<Instant> halts) {
    List<MarketDataMetadata.NoTradeEvidence> evidence = new java.util.ArrayList<>();
    for (Instant m : closures) {
      evidence.add(
          new MarketDataMetadata.NoTradeEvidence(
              CONTRACT,
              m,
              MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
              "session close"));
    }
    for (Instant m : noTrades) {
      evidence.add(
          new MarketDataMetadata.NoTradeEvidence(
              CONTRACT, m, MarketDataMetadata.NoTradeEvidence.Kind.NO_TRADE, "proven no trade"));
    }
    for (Instant m : halts) {
      evidence.add(
          new MarketDataMetadata.NoTradeEvidence(
              CONTRACT,
              m,
              MarketDataMetadata.NoTradeEvidence.Kind.DOCUMENTED_HALT,
              "documented halt"));
    }
    return new MarketDataMetadata(
        "synthetic-fixture-2",
        List.of(
            new MarketDataMetadata.ContractTick(
                "ES", "CME", "ES", CONTRACT, new BigDecimal("0.25"))),
        List.of(new MarketDataMetadata.CoverageWindow(CONTRACT, start, end)),
        new MarketDataMetadata.ScheduleVersion("2026.12", start, end),
        evidence,
        Map.of(),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  @Test
  void classifiesEveryDeclaredMinute() {
    Instant start = Instant.parse("2026-12-18T14:00:00Z");
    Instant end = start.plusSeconds(240);
    Instant closure = start;
    Instant observed = start.plusSeconds(60);
    Instant noTrade = start.plusSeconds(120);
    Instant unknown = start.plusSeconds(180);
    MarketDataMetadata meta = metadata(start, end, List.of(closure), List.of(noTrade));

    CoverageAssessment assessment =
        MinuteCoverage.assess(meta, java.util.stream.Stream.of(bar(observed)));

    assertEquals(4, assessment.expectedTradingMinutes());
    assertEquals(1, assessment.scheduledClosureMinutes());
    assertEquals(1, assessment.observedMinutes());
    assertEquals(1, assessment.verifiedNoTradeMinutes());
    assertEquals(1, assessment.unknownMinutes());
  }

  @Test
  void observedBarCountsAsObservedWithoutEvidence() {
    Instant start = Instant.parse("2026-12-18T14:00:00Z");
    Instant end = start.plusSeconds(60);
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of());

    CoverageAssessment assessment =
        MinuteCoverage.assess(meta, java.util.stream.Stream.of(bar(start)));

    assertEquals(1, assessment.expectedTradingMinutes());
    assertEquals(1, assessment.observedMinutes());
    assertEquals(0, assessment.unknownMinutes());
  }

  @Test
  void noTradeEvidenceWinsOverBar() {
    Instant start = Instant.parse("2026-12-18T14:00:00Z");
    Instant end = start.plusSeconds(60);
    // bar and evidence at the same minute: evidence is affirmative and wins
    MarketDataMetadata meta = metadata(start, end, List.of(), List.of(start));

    CoverageAssessment assessment =
        MinuteCoverage.assess(meta, java.util.stream.Stream.of(bar(start)));

    assertEquals(1, assessment.verifiedNoTradeMinutes());
    assertEquals(0, assessment.observedMinutes());
    assertEquals(0, assessment.unknownMinutes());
  }

  @Test
  void observedBarOnScheduledClosureMinuteCountsAsUnknown() {
    Instant start = Instant.parse("2026-12-18T14:00:00Z");
    Instant end = start.plusSeconds(60);
    // closure evidence at start plus a bar at start itself: the bar contradicts the
    // closure, so the minute is unknown rather than a closure or an observation
    MarketDataMetadata meta = metadata(start, end, List.of(start), List.of());

    CoverageAssessment assessment =
        MinuteCoverage.assess(meta, java.util.stream.Stream.of(bar(start)));

    assertEquals(1, assessment.expectedTradingMinutes());
    assertEquals(0, assessment.scheduledClosureMinutes());
    assertEquals(0, assessment.observedMinutes());
    assertEquals(1, assessment.unknownMinutes());
  }

  @Test
  void documentedHaltMinutesClassifySeparatelyAndDoNotBlock() {
    Instant start = Instant.parse("2026-12-18T14:00:00Z");
    Instant end = start.plusSeconds(180);
    Instant observed = start;
    Instant firstHalt = start.plusSeconds(60);
    Instant secondHalt = start.plusSeconds(120);
    // corroborated halt minutes with no bars classify into documentedHaltMinutes and leave
    // no unknown residue behind them
    MarketDataMetadata meta =
        metadata(start, end, List.of(), List.of(), List.of(firstHalt, secondHalt));

    CoverageAssessment assessment =
        MinuteCoverage.assess(meta, java.util.stream.Stream.of(bar(observed)));

    assertEquals(3, assessment.expectedTradingMinutes());
    assertEquals(1, assessment.observedMinutes());
    assertEquals(2, assessment.documentedHaltMinutes());
    assertEquals(0, assessment.verifiedNoTradeMinutes());
    assertEquals(0, assessment.scheduledClosureMinutes());
    assertEquals(0, assessment.unknownMinutes());
  }

  @Test
  void observedBarOnDocumentedHaltMinuteIsUnknownContradiction() {
    Instant start = Instant.parse("2026-12-18T14:00:00Z");
    Instant end = start.plusSeconds(120);
    Instant contradictedHalt = start;
    Instant cleanHalt = start.plusSeconds(60);
    // a bar on a halt minute contradicts the halt — strict mirror of the existing
    // SCHEDULED_CLOSURE rule: only the contradicted minute flips to unknown, the clean
    // halt minute stays counted as a halt
    MarketDataMetadata meta =
        metadata(start, end, List.of(), List.of(), List.of(contradictedHalt, cleanHalt));

    CoverageAssessment assessment =
        MinuteCoverage.assess(meta, java.util.stream.Stream.of(bar(contradictedHalt)));

    assertEquals(2, assessment.expectedTradingMinutes());
    assertEquals(1, assessment.documentedHaltMinutes());
    assertEquals(0, assessment.observedMinutes());
    assertEquals(1, assessment.unknownMinutes());
  }

  @Test
  void verifiedNoTradeMinuteProducesNoFabricatedBar() {
    Instant start = Instant.parse("2026-12-18T14:00:00Z");
    Instant end = start.plusSeconds(240);
    Instant noTrade = start;
    Instant noTradeWithBar = start.plusSeconds(60);
    Instant halt = start.plusSeconds(120);
    // the single input bar sits on a no-trade minute: affirmative evidence wins and no
    // evidenced minute is ever materialized as an observation downstream of classification
    MarketDataMetadata meta =
        metadata(start, end, List.of(), List.of(noTrade, noTradeWithBar), List.of(halt));

    CoverageAssessment assessment =
        MinuteCoverage.assess(meta, java.util.stream.Stream.of(bar(noTradeWithBar)));

    assertEquals(4, assessment.expectedTradingMinutes());
    assertEquals(2, assessment.verifiedNoTradeMinutes());
    assertEquals(1, assessment.documentedHaltMinutes());
    assertEquals(0, assessment.observedMinutes());
    assertEquals(1, assessment.unknownMinutes());
  }

  @Test
  void assessBySessionSumsToGlobalTotals() {
    Instant start = Instant.parse("2026-12-18T14:00:00Z");
    Instant end = start.plusSeconds(360);
    Instant observed = start;
    Instant noTrade = start.plusSeconds(60);
    Instant halt = start.plusSeconds(120);
    Instant closure = start.plusSeconds(180);
    MarketDataMetadata meta =
        metadata(start, end, List.of(closure), List.of(noTrade), List.of(halt));
    LocalDate sessionDay = LocalDate.parse("2026-12-18");
    List<MinuteCoverage.SessionSpan> sessions =
        List.of(
            new MinuteCoverage.SessionSpan(CONTRACT, sessionDay, start, start.plusSeconds(180)),
            new MinuteCoverage.SessionSpan(CONTRACT, sessionDay, start.plusSeconds(180), end));

    List<MinuteCoverage.SessionCoverage> bySession =
        MinuteCoverage.assessBySession(meta, java.util.stream.Stream.of(bar(observed)), sessions);
    CoverageAssessment totals =
        MinuteCoverage.assess(meta, java.util.stream.Stream.of(bar(observed)));

    assertEquals(2, bySession.size());
    long expectedSum = 0;
    long observedSum = 0;
    long closureSum = 0;
    long haltSum = 0;
    long noTradeSum = 0;
    long unknownSum = 0;
    for (MinuteCoverage.SessionCoverage session : bySession) {
      assertEquals(CONTRACT, session.contractId());
      assertEquals(sessionDay, session.tradingDay());
      expectedSum += session.expectedMinutes();
      observedSum += session.observedMinutes();
      closureSum += session.scheduledClosureMinutes();
      haltSum += session.documentedHaltMinutes();
      noTradeSum += session.verifiedNoTradeMinutes();
      unknownSum += session.unknownGapMinutes();
    }
    assertEquals(totals.expectedTradingMinutes(), expectedSum);
    assertEquals(totals.observedMinutes(), observedSum);
    assertEquals(totals.scheduledClosureMinutes(), closureSum);
    assertEquals(totals.documentedHaltMinutes(), haltSum);
    assertEquals(totals.verifiedNoTradeMinutes(), noTradeSum);
    assertEquals(totals.unknownMinutes(), unknownSum);
    // pin the per-session shape too: session one carries observed/no-trade/halt;
    // session two carries the closure plus one contiguous unknown run over its last
    // two minutes (start.plusSeconds(240) through end)
    MinuteCoverage.SessionCoverage first = bySession.get(0);
    MinuteCoverage.SessionCoverage second = bySession.get(1);
    assertEquals(3, first.expectedMinutes());
    assertEquals(1, first.observedMinutes());
    assertEquals(0, first.scheduledClosureMinutes());
    assertEquals(1, first.documentedHaltMinutes());
    assertEquals(1, first.verifiedNoTradeMinutes());
    assertEquals(0, first.unknownGapMinutes());
    assertEquals(List.of(), first.unknownRanges());
    assertEquals(3, second.expectedMinutes());
    assertEquals(0, second.observedMinutes());
    assertEquals(1, second.scheduledClosureMinutes());
    assertEquals(0, second.documentedHaltMinutes());
    assertEquals(0, second.verifiedNoTradeMinutes());
    assertEquals(2, second.unknownGapMinutes());
    assertEquals(
        List.of(new MinuteCoverage.UnknownRange(start.plusSeconds(240), end)),
        second.unknownRanges());
  }
}
