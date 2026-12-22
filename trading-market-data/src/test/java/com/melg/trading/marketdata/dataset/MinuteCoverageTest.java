package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import java.math.BigDecimal;
import java.time.Instant;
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
}
