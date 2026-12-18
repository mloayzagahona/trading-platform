package com.melg.trading.marketdata.aggregation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SessionBarAggregatorTest {
  private static final LocalDate DAY = LocalDate.of(2026, 1, 15);

  @Test
  void aggregatesConstituentBarsIntoKnownAnswerOhlcv() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(Timeframe.MINUTE_5), range("10:00", "11:00"));

    // Five one-minute bars whose high/low/close/volume make the 5m aggregate deterministic.
    List<CandleBar> closed =
        aggregator.accept(bar("10:01", "20001.00", "20001.00", "20000.00", "20001.00", 1));
    closed = aggregator.accept(bar("10:02", "20002.00", "20003.00", "20002.00", "20003.00", 2));
    closed = aggregator.accept(bar("10:03", "20000.50", "20000.50", "19999.75", "19999.75", 3));
    closed = aggregator.accept(bar("10:04", "20004.00", "20004.00", "20003.00", "20004.00", 4));
    closed = aggregator.accept(bar("10:05", "20005.00", "20005.00", "20004.00", "20005.00", 5));

    // The fifth accept finalizes the 5m bucket that closed at 10:05 alongside the base bar.
    assertEquals(2, closed.size());
    CandleBar aggregate = closed.get(1);
    assertEquals(Timeframe.MINUTE_5, aggregate.timeframe());
    assertEquals(instant("10:00"), aggregate.start());
    assertEquals(instant("10:05"), aggregate.end());
    assertEquals(new BigDecimal("20001.00"), aggregate.open());
    assertEquals(new BigDecimal("20005.00"), aggregate.high());
    assertEquals(new BigDecimal("19999.75"), aggregate.low());
    assertEquals(new BigDecimal("20005.00"), aggregate.close());
    assertEquals(15L, aggregate.volume());
    assertFalse(aggregate.truncated());
  }

  @Test
  void publishesBaseBarsOnlyInsideTheRunRange() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    // Range starts at 10:02, so the bars closing at 10:01 and 10:02 are excluded, while bars
    // closing after 10:02 up to 10:05 are included.
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(), range("10:02", "10:05"));

    assertEquals(List.of(), aggregator.accept(barClosingAt("10:01")));
    assertEquals(List.of(), aggregator.accept(barClosingAt("10:02")));
    assertEquals(1, aggregator.accept(barClosingAt("10:03")).size());
    assertEquals(1, aggregator.accept(barClosingAt("10:04")).size());
    assertEquals(1, aggregator.accept(barClosingAt("10:05")).size());
  }

  @Test
  void withholdsTheCroppedFirstAggregateWhenWarmUpRowsAreUnavailable() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    // Range starts mid-bucket at 10:02 with no warm-up: the 10:00-10:04 bucket is cropped.
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(Timeframe.MINUTE_5), range("10:02", "11:00"));

    aggregator.accept(barClosingAt("10:03"));
    aggregator.accept(barClosingAt("10:04"));
    // The cropped 10:00-10:04 aggregate must be withheld; only base bars publish.
    List<CandleBar> closed = aggregator.accept(barClosingAt("10:05"));
    assertEquals(1, closed.size());
    assertEquals(Timeframe.MINUTE_1, closed.get(0).timeframe());
  }

  @Test
  void publishesTheCompleteFirstAggregateWhenWarmUpRowsAreAvailable() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    // Range starts mid-bucket at 10:02 but warm-up rows for the first two minutes are available,
    // so the first aggregate completes and publishes.
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(Timeframe.MINUTE_5), range("10:02", "11:00"));

    aggregator.accept(barClosingAt("10:01")); // warm-up
    aggregator.accept(barClosingAt("10:02")); // warm-up
    aggregator.accept(barClosingAt("10:03"));
    aggregator.accept(barClosingAt("10:04"));
    List<CandleBar> closed = aggregator.accept(barClosingAt("10:05"));
    assertEquals(2, closed.size());
    assertEquals(Timeframe.MINUTE_5, closed.get(1).timeframe());
    assertFalse(closed.get(1).truncated());
  }

  @Test
  void withholdsAFormingBucketAtEndOfFile() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(Timeframe.MINUTE_5), range("10:00", "11:00"));

    // Only four of the five minutes of the first bucket arrive; end-of-file must not finalize it.
    List<CandleBar> published = new ArrayList<>();
    published.addAll(aggregator.accept(barClosingAt("10:01")));
    published.addAll(aggregator.accept(barClosingAt("10:02")));
    published.addAll(aggregator.accept(barClosingAt("10:03")));
    published.addAll(aggregator.accept(barClosingAt("10:04")));

    // The bucket is still forming, so only base bars publish.
    assertEquals(4, countTimeframe(published, Timeframe.MINUTE_1));
    assertEquals(0, countTimeframe(published, Timeframe.MINUTE_5));
  }

  @Test
  void publishesATruncatedBarAtAScheduledBreak() {
    // A break at 10:02 shortens the 10:00 bucket to two minutes; it must publish with TRUNCATED.
    YamlExchangeCalendar calendar =
        calendar(singleSession(interval("10:00", "10:02"), interval("10:12", "11:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(Timeframe.MINUTE_5), range("10:00", "11:00"));

    aggregator.accept(barClosingAt("10:01"));
    List<CandleBar> closed = aggregator.accept(barClosingAt("10:02"));

    CandleBar truncated =
        closed.stream()
            .filter(bar -> bar.timeframe() == Timeframe.MINUTE_5)
            .findFirst()
            .orElseThrow();
    assertTrue(truncated.truncated());
    assertEquals(instant("10:00"), truncated.start());
    assertEquals(instant("10:02"), truncated.end());
  }

  @Test
  void restartsTheIntradayGridAtAScheduledReopen() {
    // The 5m bucket starting 10:00 is cut by a 10:02 break; after the 10:12 reopen the next full
    // 5m close must occur at 10:17, not on the pre-break grid.
    YamlExchangeCalendar calendar =
        calendar(singleSession(interval("10:00", "10:02"), interval("10:12", "11:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(Timeframe.MINUTE_5), range("10:00", "11:00"));

    // Feed the pre-break minutes, then the reopened grid's minutes. The reopened grid must close
    // its first full bucket at 10:17 (the fifth minute after reopen).
    List<CandleBar> published = new ArrayList<>();
    published.addAll(aggregator.accept(barClosingAt("10:01")));
    published.addAll(aggregator.accept(barClosingAt("10:02")));
    for (int minute = 13; minute <= 17; minute++) {
      published.addAll(aggregator.accept(barClosingAt("10:" + minute)));
    }

    List<CandleBar> fiveMinuteBars =
        published.stream().filter(bar -> bar.timeframe() == Timeframe.MINUTE_5).toList();
    assertEquals(2, fiveMinuteBars.size());
    // The pre-break bucket published truncated at the break...
    assertTrue(fiveMinuteBars.get(0).truncated());
    assertEquals(instant("10:00"), fiveMinuteBars.get(0).start());
    assertEquals(instant("10:02"), fiveMinuteBars.get(0).end());
    // ...and the reopened grid's first full bucket closes at 10:17, not on the pre-break grid.
    assertFalse(fiveMinuteBars.get(1).truncated());
    assertEquals(instant("10:12"), fiveMinuteBars.get(1).start());
    assertEquals(instant("10:17"), fiveMinuteBars.get(1).end());
  }

  @Test
  void futureOnlyInputEditDoesNotChangePublishedAggregateOhlcvThroughWatermark() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "10:15")));
    List<Timeframe> timeframes = List.of(Timeframe.MINUTE_1, Timeframe.MINUTE_5);
    SessionBarAggregator baseline =
        new SessionBarAggregator(calendar, timeframes, range("10:00", "10:15"));
    SessionBarAggregator edited =
        new SessionBarAggregator(calendar, timeframes, range("10:00", "10:15"));
    List<CandleBar> baselinePublished = new ArrayList<>();
    List<CandleBar> editedPublished = new ArrayList<>();
    for (int minute = 1; minute <= 15; minute++) {
      boolean future = minute > 10;
      String close = String.format("10:%02d", minute);
      baselinePublished.addAll(
          baseline.accept(
              bar(close, "20000.00", "20001.00", "19999.00", future ? "20000.25" : "20000.50", 1)));
      editedPublished.addAll(
          edited.accept(
              bar(
                  close,
                  "20000.00",
                  future ? "20010.00" : "20001.00",
                  future ? "19990.00" : "19999.00",
                  future ? "20005.00" : "20000.50",
                  future ? 100 : 1)));
    }

    Instant watermark = instant("10:10");
    List<CandleBar> baselinePrefix =
        baselinePublished.stream().filter(bar -> !bar.end().isAfter(watermark)).toList();
    List<CandleBar> editedPrefix =
        editedPublished.stream().filter(bar -> !bar.end().isAfter(watermark)).toList();
    assertEquals(baselinePrefix, editedPrefix);
    assertEquals(
        2, baselinePrefix.stream().filter(bar -> bar.timeframe() == Timeframe.MINUTE_5).count());
    assertEquals(
        10, baselinePrefix.stream().filter(bar -> bar.timeframe() == Timeframe.MINUTE_1).count());
    List<CandleBar> baselineAfter =
        baselinePublished.stream().filter(bar -> bar.end().isAfter(watermark)).toList();
    List<CandleBar> editedAfter =
        editedPublished.stream().filter(bar -> bar.end().isAfter(watermark)).toList();
    assertFalse(baselineAfter.isEmpty());
    assertNotEquals(baselineAfter, editedAfter);
  }

  @Test
  void producesIdenticalBoundariesAcrossAProcessRestart() {
    // Bucket boundaries are calendar-derived, so a process restart (a fresh aggregator built from
    // the same calendar revision and configuration) cannot shift them. Simulate the restart by
    // replaying the same stream through two independent aggregators and comparing boundaries.
    YamlExchangeCalendar calendar =
        calendar(singleSession(interval("10:00", "10:02"), interval("10:12", "11:00")));
    ReplayRange range = range("10:00", "11:00");
    List<CandleBar> stream = new ArrayList<>();
    stream.add(barClosingAt("10:01"));
    stream.add(barClosingAt("10:02"));
    for (int minute = 13; minute <= 17; minute++) {
      stream.add(barClosingAt("10:" + minute));
    }

    SessionBarAggregator beforeRestart =
        new SessionBarAggregator(calendar, List.of(Timeframe.MINUTE_5), range);
    List<CandleBar> firstRun = new ArrayList<>();
    for (CandleBar bar : stream) {
      firstRun.addAll(beforeRestart.accept(bar));
    }

    // Simulated restart: same calendar revision, same configuration, fresh in-memory state.
    SessionBarAggregator afterRestart =
        new SessionBarAggregator(calendar, List.of(Timeframe.MINUTE_5), range);
    List<CandleBar> secondRun = new ArrayList<>();
    for (CandleBar bar : stream) {
      secondRun.addAll(afterRestart.accept(bar));
    }

    assertEquals(firstRun, secondRun);
    assertFalse(firstRun.isEmpty());
  }

  @Test
  void failsOnAMissingScheduledMinuteInsideTheRunRange() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(), range("10:00", "11:00"), Path.of("bars.csv"));

    aggregator.accept(barClosingAt("10:01"));
    // Skip 10:02-10:04 and jump to 10:06: the scheduled in-range minute closing at 10:02 is
    // missing, so the run must fail.
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class, () -> aggregator.accept(barClosingAt("10:06")));
    assertEquals(Path.of("bars.csv").toString(), failure.file());
    assertNull(failure.row());
    assertTrue(failure.diagnostic().contains("Missing scheduled minute"));
  }

  @Test
  void failsOnAMissingLeadingMinuteInsideTheRunRange() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    // Range starts at 10:00 but the first observed minute is 10:03: the in-range minutes closing
    // at 10:01 and 10:02 are missing, so the run must fail.
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(), range("10:00", "11:00"), Path.of("bars.csv"));

    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class, () -> aggregator.accept(barClosingAt("10:04")));
    assertEquals(Path.of("bars.csv").toString(), failure.file());
    assertNull(failure.row());
    assertTrue(failure.diagnostic().contains("Missing scheduled minute"));
  }

  @Test
  void failsOnAnUnexpectedNonTradingMinute() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(), range("10:00", "11:00"), Path.of("bars.csv"));

    // 11:30 is outside the declared session, so it is not a trading minute.
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class, () -> aggregator.accept(barClosingAt("11:31")));
    assertTrue(failure.getMessage().contains("Unexpected trading minute"));
  }

  @Test
  void failsOnOutOfOrderBars() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    // The range starts at 10:01 so the first observed minute (10:01) needs no warm-up; the next
    // bar closes at 10:01, which is out of order.
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(), range("10:01", "11:00"));

    aggregator.accept(barClosingAt("10:02"));
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class, () -> aggregator.accept(barClosingAt("10:01")));
    assertTrue(failure.getMessage().contains("out of order"));
  }

  @Test
  void completesTheDailyBarOnAnEarlyCloseDay() {
    // Early close: the session ends at 13:00 instead of 17:00. The 1d bar is complete when every
    // scheduled minute has a constituent bar, even though the session ended early.
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "13:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(Timeframe.DAY_1), range("10:00", "13:00"));

    // Feed every scheduled minute: closes 10:01 through 13:00 cover minutes 10:00 through 12:59.
    Instant delayedAvailability = instant("13:01");
    aggregator.accept(barClosingAt(instant("10:01"), delayedAvailability));
    List<CandleBar> lastClosed = List.of();
    for (Instant close = instant("10:02");
        !close.isAfter(instant("13:00"));
        close = close.plusSeconds(60)) {
      lastClosed = aggregator.accept(barClosingAt(close));
    }

    // The final scheduled minute (12:59, closing at 13:00) completes the 1d bar.
    CandleBar daily =
        lastClosed.stream()
            .filter(bar -> bar.timeframe() == Timeframe.DAY_1)
            .findFirst()
            .orElseThrow();
    assertEquals(instant("10:00"), daily.start());
    assertEquals(instant("13:00"), daily.end());
    assertEquals(delayedAvailability, daily.availableAt());
    assertFalse(daily.truncated());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void dailyCoverageCountsOnlyScheduledMinutesOfThatSession(boolean hasAllWarmUpMinutes) {
    YamlExchangeCalendar calendar =
        calendar(
            singleSession(interval("10:00", "10:02"), interval("10:04", "10:05")),
            new CalendarSession(DAY.plusDays(1), List.of(interval("10:02", "10:04"))));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(Timeframe.DAY_1), range("10:02", "10:05"));

    aggregator.accept(barClosingAt("10:01"));
    if (hasAllWarmUpMinutes) {
      aggregator.accept(barClosingAt("10:02"));
    }
    aggregator.accept(barClosingAt("10:03"));
    List<CandleBar> otherSession = aggregator.accept(barClosingAt("10:04"));
    List<CandleBar> firstSession = aggregator.accept(barClosingAt("10:05"));
    aggregator.finish();

    assertEquals(2, otherSession.size());
    assertEquals(instant("10:02"), otherSession.get(1).start());
    assertEquals(2, otherSession.get(1).volume());
    assertEquals(barClosingAt("10:05"), firstSession.get(0));
    assertEquals(hasAllWarmUpMinutes ? 2 : 1, firstSession.size());
    if (hasAllWarmUpMinutes) {
      assertEquals(instant("10:00"), firstSession.get(1).start());
      assertEquals(3, firstSession.get(1).volume());
    }
  }

  @Test
  void withholdsDailyBarWhenAnInteriorWarmUpMinuteIsMissing() {
    YamlExchangeCalendar calendar =
        calendar(singleSession(interval("10:00", "10:02"), interval("10:04", "10:05")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(Timeframe.DAY_1), range("10:02", "10:05"));
    aggregator.accept(barClosingAt("10:01"));

    CandleBar finalBar = barClosingAt("10:05");
    assertEquals(List.of(finalBar), aggregator.accept(finalBar));
    aggregator.finish();
  }

  @Test
  void failsOnAMissingTrailingMinuteAtEndOfFile() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    // The range extends to 11:00 but the stream ends at 10:30: the scheduled minutes closing
    // after 10:30 are missing, so finish must fail the run.
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(), range("10:00", "11:00"), Path.of("bars.csv"));

    for (Instant close = instant("10:01");
        !close.isAfter(instant("10:30"));
        close = close.plusSeconds(60)) {
      aggregator.accept(barClosingAt(close));
    }

    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, aggregator::finish);
    assertEquals(Path.of("bars.csv").toString(), failure.file());
    assertNull(failure.row());
    assertTrue(failure.diagnostic().contains("Missing scheduled minute"));
    // The last observed bar closed at 10:30 (covering minute 10:29); minute 10:30 is the first
    // scheduled minute without a row.
    assertTrue(failure.diagnostic().contains(instant("10:30").toString()));
  }

  @Test
  void finishPassesWhenEveryScheduledMinuteIsObserved() {
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(), range("10:00", "11:00"), Path.of("bars.csv"));

    for (Instant close = instant("10:01");
        !close.isAfter(instant("11:00"));
        close = close.plusSeconds(60)) {
      aggregator.accept(barClosingAt(close));
    }

    aggregator.finish(); // no throw
  }

  @Test
  void finishPassesWhenTheRangeCoversOnlyClosures() {
    // The session closes at 11:00 but the range starts at 12:00: no scheduled minute falls inside
    // the range, so an empty stream is complete.
    YamlExchangeCalendar calendar = calendar(singleSession(interval("10:00", "11:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(), range("12:00", "13:00"));

    aggregator.finish(); // no throw
  }

  @Test
  void finishFailsWhenOnlyWarmUpRowsWereObserved() {
    // The session opens at 09:00 but the range starts at 10:00. Warm-up rows close before start;
    // the first in-range scheduled minute is still missing, so finish must fail.
    YamlExchangeCalendar calendar = calendar(singleSession(interval("09:00", "11:00")));
    SessionBarAggregator aggregator =
        new SessionBarAggregator(calendar, List.of(), range("10:00", "11:00"), Path.of("bars.csv"));

    aggregator.accept(barClosingAt(instant("09:59"))); // warm-up
    aggregator.accept(barClosingAt(instant("10:00"))); // closes exactly at start: excluded

    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, aggregator::finish);
    assertEquals(Path.of("bars.csv").toString(), failure.file());
    assertNull(failure.row());
    assertTrue(failure.diagnostic().contains("Missing scheduled minute"));
  }

  private static int countTimeframe(List<CandleBar> bars, Timeframe timeframe) {
    return (int) bars.stream().filter(bar -> bar.timeframe() == timeframe).count();
  }

  private static YamlExchangeCalendar calendar(CalendarSession... sessions) {
    return new YamlExchangeCalendar("XNYS", "2026-01", ZoneOffset.UTC, Set.of(), List.of(sessions));
  }

  private static CalendarSession singleSession(TradingInterval... intervals) {
    return new CalendarSession(DAY, List.of(intervals));
  }

  private static TradingInterval interval(String open, String close) {
    return new TradingInterval(instant(open), instant(close));
  }

  private static ReplayRange range(String start, String end) {
    return new ReplayRange(instant(start), instant(end));
  }

  private static Instant instant(String hhmm) {
    String[] parts = hhmm.split(":");
    return DAY.atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .plusSeconds(Long.parseLong(parts[0]) * 3600 + Long.parseLong(parts[1]) * 60);
  }

  private static CandleBar barClosingAt(String close) {
    return barClosingAt(instant(close));
  }

  private static CandleBar barClosingAt(Instant close) {
    return barClosingAt(close, close);
  }

  private static CandleBar barClosingAt(Instant close, Instant availableAt) {
    BigDecimal price = new BigDecimal("20000.00");
    return new CandleBar(
        "MNQ-SYNTHETIC",
        Timeframe.MINUTE_1,
        close.minusSeconds(60),
        close,
        availableAt,
        0L,
        price,
        price,
        price,
        price,
        1,
        false);
  }

  private static CandleBar bar(
      String close, String open, String high, String low, String closePrice, long volume) {
    Instant end = instant(close);
    return new CandleBar(
        "MNQ-SYNTHETIC",
        Timeframe.MINUTE_1,
        end.minusSeconds(60),
        end,
        end,
        0L,
        new BigDecimal(open),
        new BigDecimal(high),
        new BigDecimal(low),
        new BigDecimal(closePrice),
        volume,
        false);
  }
}
