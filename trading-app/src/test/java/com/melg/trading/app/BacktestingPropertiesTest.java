package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.NestedExceptionUtils;

class BacktestingPropertiesTest {
  @TempDir Path results;

  @Test
  void validConfigurationBuildsCoreConfigurationAndRejectsUnknownKeys() {
    var properties =
        new BacktestingProperties(
            "10000.00",
            1,
            1,
            1,
            "0.40",
            1,
            1,
            "TRADE_PRICE_PROXY",
            "STOP_FIRST",
            "STRICT_TRADE_THROUGH",
            "MARK_OPEN_AND_FLAG",
            "REJECT_OPPOSING",
            null,
            null);
    var core = properties.toConfiguration();
    assertEquals(new BigDecimal("10000.00"), core.initialCapital());
    assertEquals(new BigDecimal("0.40"), core.feePerContractPerSide());
    BacktestingProperties.rejectUnknownKeys(java.util.Map.of("initial-capital", "10000.00"));
    var failure =
        assertThrows(
            RuntimeException.class,
            () -> BacktestingProperties.rejectUnknownKeys(java.util.Map.of("surprise", "x")));
    assertTrue(failure.getMessage().contains("trading.backtesting.surprise"));
    assertThrows(
        RuntimeException.class,
        () ->
            new BacktestingProperties(
                "10000.00",
                1,
                1,
                1,
                "0.40",
                1,
                1,
                "TRADE_PRICE_PROXY",
                "STOP_FIRST",
                "STRICT_TRADE_THROUGH",
                "MARK_OPEN_AND_FLAG",
                "REJECT_OPPOSING",
                "0.00",
                null));
  }

  @Test
  void offsetLessEvaluationStartIsRejected() {
    var failure =
        assertThrows(MarketDataInputException.class, () -> evaluationStart("2026-03-09T14:00:00"));
    assertTrue(failure.getMessage().contains("offset-bearing ISO-8601"));
  }

  @Test
  void nonMinuteAlignedEvaluationStartIsRejected() {
    var failure =
        assertThrows(MarketDataInputException.class, () -> evaluationStart("2026-03-09T14:00:30Z"));
    assertTrue(failure.getMessage().contains("minute-aligned"));
  }

  @Test
  void fractionalSecondEvaluationStartIsRejected() {
    var failure =
        assertThrows(
            MarketDataInputException.class, () -> evaluationStart("2026-03-09T14:00:00.500Z"));
    assertTrue(failure.getMessage().contains("minute-aligned"));
  }

  @Test
  void minuteAlignedEvaluationStartIsAccepted() {
    var properties = evaluationStart("2026-03-09T14:00:00Z");
    assertEquals(
        Instant.parse("2026-03-09T14:00:00Z"), properties.toConfiguration().evaluationStart());
  }

  @Test
  void offsetBearingMinuteAlignedEvaluationStartIsAccepted() {
    var properties = evaluationStart("2026-11-01T00:00:00-04:00");
    assertEquals(
        Instant.parse("2026-11-01T04:00:00Z"), properties.toConfiguration().evaluationStart());
  }

  private static BacktestingProperties evaluationStart(String value) {
    return new BacktestingProperties(
        "10000.00",
        1,
        1,
        1,
        "0.40",
        1,
        1,
        "TRADE_PRICE_PROXY",
        "STOP_FIRST",
        "STRICT_TRADE_THROUGH",
        "MARK_OPEN_AND_FLAG",
        "REJECT_OPPOSING",
        null,
        value);
  }

  @Test
  void invalidBacktestingInputRejectsBeforeOpeningSource() throws Exception {
    var opened = new java.util.concurrent.atomic.AtomicInteger();
    var application = TradingApplication.application();
    application.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton(
          "probeSource",
          (com.melg.trading.core.BarSource)
              () -> {
                opened.incrementAndGet();
                return java.util.stream.Stream.of(
                    new com.melg.trading.core.CandleBar(
                        "MNQ-SYNTHETIC",
                        Timeframe.MINUTE_1,
                        Instant.parse("2026-01-15T14:30:00Z"),
                        Instant.parse("2026-01-15T14:31:00Z"),
                        Instant.parse("2026-01-15T14:31:00Z"),
                        0,
                        BigDecimal.ONE,
                        BigDecimal.ONE,
                        BigDecimal.ONE,
                        BigDecimal.ONE,
                        1,
                        false));
              });
    });
    String[] base = AnalysisReplayFixture.replayArgs(results);
    String[] args = new String[base.length + 2];
    System.arraycopy(base, 0, args, 0, base.length);
    args[base.length] = "--trading.backtesting.initial-capital=10000.00";
    args[base.length + 1] = "--trading.backtesting.quantity=1";
    var failure = assertThrows(RuntimeException.class, () -> application.run(args));
    assertTrue(
        NestedExceptionUtils.getMostSpecificCause(failure)
            .getMessage()
            .contains("trading.backtesting"),
        NestedExceptionUtils.getMostSpecificCause(failure)::getMessage);
    assertEquals(0, opened.get());

    var unknownApp = TradingApplication.application();
    unknownApp.addInitializers(context -> {
      var beans = context.getBeanFactory();
      beans.registerSingleton(
          "probeSource2",
          (com.melg.trading.core.BarSource)
              () -> {
                opened.incrementAndGet();
                return java.util.stream.Stream.empty();
              });
    });
    String[] unknownArgs =
        new String[P4FixtureReplayTest.p4Args(results, "2026-03-09T14:02:00Z").length + 1];
    String[] valid = P4FixtureReplayTest.p4Args(results, "2026-03-09T14:02:00Z");
    System.arraycopy(valid, 0, unknownArgs, 0, valid.length);
    unknownArgs[valid.length] = "--trading.backtesting.surprise=true";
    var unknownFailure = assertThrows(RuntimeException.class, () -> unknownApp.run(unknownArgs));
    assertTrue(
        NestedExceptionUtils.getMostSpecificCause(unknownFailure)
            .getMessage()
            .contains("unknown backtesting property"),
        NestedExceptionUtils.getMostSpecificCause(unknownFailure)::getMessage);
  }

  @Test
  void yamlSessionCalendarAdapterHonorsAllIntervalsAndNextSession() {
    ZoneId zone = ZoneId.of("UTC");
    var day1 =
        new CalendarSession(
            LocalDate.parse("2026-03-09"),
            List.of(
                new TradingInterval(
                    Instant.parse("2026-03-09T08:00:00Z"), Instant.parse("2026-03-09T10:00:00Z")),
                new TradingInterval(
                    Instant.parse("2026-03-09T11:00:00Z"), Instant.parse("2026-03-09T13:00:00Z"))));
    var day2 =
        new CalendarSession(
            LocalDate.parse("2026-03-10"),
            List.of(
                new TradingInterval(
                    Instant.parse("2026-03-10T08:00:00Z"), Instant.parse("2026-03-10T13:00:00Z"))));
    var yaml = new YamlExchangeCalendar("multi", "v1", zone, Set.of(), List.of(day1, day2));
    var calendar = new YamlTradingSessionCalendar(yaml);
    assertEquals(zone, calendar.zone());
    var secondInterval = calendar.sessionFor(Instant.parse("2026-03-09T12:00:00Z")).orElseThrow();
    assertEquals(Instant.parse("2026-03-09T08:00:00Z"), secondInterval.start());
    assertEquals(Instant.parse("2026-03-09T13:00:00Z"), secondInterval.end());
    assertTrue(calendar.sessionFor(Instant.parse("2026-03-09T10:30:00Z")).isEmpty());
    var next = calendar.nextSessionAfter(Instant.parse("2026-03-09T13:00:00Z")).orElseThrow();
    assertEquals(Instant.parse("2026-03-10T08:00:00Z"), next.start());
    assertEquals(Instant.parse("2026-03-10T13:00:00Z"), next.end());
    assertTrue(calendar.nextSessionAfter(Instant.parse("2026-03-10T13:00:00Z")).isEmpty());
  }

  @Test
  void inputDigestMatchesFileHash() throws Exception {
    Path file = results.resolve("sample.txt");
    Files.writeString(file, "hello");
    assertEquals(
        "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
        InputDigest.sha256(file));
    assertThrows(RuntimeException.class, () -> InputDigest.sha256(results.resolve("missing.txt")));
  }
}
