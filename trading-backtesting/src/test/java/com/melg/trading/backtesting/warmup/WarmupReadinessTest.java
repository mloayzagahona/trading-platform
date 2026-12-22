package com.melg.trading.backtesting.warmup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.backtesting.WarmupRequirement;
import com.melg.trading.core.backtesting.WarmupSession;
import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class WarmupReadinessTest {
  private static final String CONTRACT = "SYNTHETIC";
  private static final String CALENDAR_VERSION = "synthetic-v1";
  private static final String CALENDAR_DIGEST = "0".repeat(64);
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final LocalDate OCTOBER_1 = LocalDate.parse("2026-10-01");
  private static final LocalDate SEPTEMBER_28 = LocalDate.parse("2026-09-28");
  private static final LocalDate NOVEMBER_2 = LocalDate.parse("2026-11-02");
  private static final WarmupRequirement TTFM =
      new WarmupRequirement("ttfm", "0.7", 25, 22, 5, 20, 1);
  private static final WarmupRequirement ONE = new WarmupRequirement("ttfm", "0.7", 1, 1, 1, 1, 1);
  private static final List<String> BASE_LIMITATIONS =
      List.of(
          "READINESS_COUNTS_DO_NOT_REPLAY_DETECTOR_STATE",
          "M1_COVERAGE_REQUIRES_OBSERVED_BARS_NOT_NO_TRADE_CLASSIFICATION",
          "H4_OBJECTIVE_HORIZON_IS_DECLARED_MINIMUM",
          "OLDER_FVG_STATE_NOT_VERIFIED",
          "POI_FALLBACK_STATE_NOT_VERIFIED",
          "OLDER_H4_OBJECTIVE_STATE_NOT_VERIFIED");

  @Test
  void selectsSeptember28WhenOctober1StartsWith22SessionsAndRequires25DailyBars() {
    WarmupReport report = evaluate(readyOctober(OCTOBER_1));

    assertEquals(WarmupReport.Status.READY, report.status());
    assertEquals(OCTOBER_1, report.initialWarmupStart());
    assertEquals(SEPTEMBER_28, report.selectedWarmupStart());
    assertEquals(Optional.of(Instant.parse("2026-09-27T22:00:00Z")), report.selectedWarmupOpen());
    assertEquals(3, report.extendedSessions());
    assertEquals(Instant.parse("2026-11-01T23:00:00Z"), report.evaluationBoundary());
    assertEquals(CALENDAR_VERSION, report.calendarVersion());
    assertEquals(CALENDAR_DIGEST, report.calendarDigest());
    assertEquals(
        List.of(
            "DAILY_BIAS_POI",
            "M1_SESSION_COVERAGE",
            "M15_CONTEXT",
            "H4_WICK_ALIGNMENT",
            "H1_EQ_INVALIDATION",
            "H4_OBJECTIVE"),
        report.dependencies().stream().map(WarmupReport.Dependency::name).toList());
    assertEquals(
        withItem(BASE_LIMITATIONS, "WARMUP_EXTENDED_ON_SAME_CONTRACT_ONLY"), report.limitations());
  }

  @Test
  void keepsRequestedStartWhenRequiredHistoryAlreadyFits() {
    WarmupRequest request = readyOctober(SEPTEMBER_28);
    var sessions =
        withItem(request.sessions().reversed(), regularSession(SEPTEMBER_28.minusDays(3)));
    WarmupReport report = evaluate(copy(request, sessions, request.history().reversed()));

    assertEquals(WarmupReport.Status.READY, report.status());
    assertEquals(SEPTEMBER_28, report.selectedWarmupStart());
    assertEquals(0, report.extendedSessions());
    assertEquals(BASE_LIMITATIONS, report.limitations());
    assertEquals(evaluate(request), report);
  }

  @Test
  void usesCalendarSessionIntervalsForSplitAndDstSessions() {
    var split =
        new WarmupSession(
            LocalDate.parse("2026-11-27"),
            List.of(
                new SessionWindow(
                    Instant.parse("2026-11-25T23:00:00Z"), Instant.parse("2026-11-26T18:00:00Z")),
                new SessionWindow(
                    Instant.parse("2026-11-26T23:00:00Z"), Instant.parse("2026-11-27T18:15:00Z"))));
    var evaluation = regularSession(LocalDate.parse("2026-11-30"));
    WarmupReport report = evaluate(request(split.tradingDate(), ONE, evaluation, List.of(split)));

    assertEquals(WarmupReport.Status.READY, report.status());
    assertEquals(Optional.of(Instant.parse("2026-11-25T23:00:00Z")), report.selectedWarmupOpen());
    assertEquals(Instant.parse("2026-11-29T23:00:00Z"), report.evaluationBoundary());
    assertCounts(report, "DAILY_BIAS_POI", 1, 1, 1, true);
    assertCounts(report, "M1_SESSION_COVERAGE", 2295, 2295, 2295, true);
  }

  @Test
  void blocksWhenM1CoverageHasAnUnknownMinute() {
    WarmupRequest request = readyOctober(OCTOBER_1);
    var history = new ArrayList<>(request.history());
    history.remove(1);
    WarmupReport report = evaluate(copy(request, request.sessions(), history));

    assertEquals(WarmupReport.Status.NOT_READY, report.status());
    assertCounts(report, "M1_SESSION_COVERAGE", 34500, 34500, 34499, false);
    assertEquals(
        "M1_SESSION_COVERAGE_INCOMPLETE", dependency(report, "M1_SESSION_COVERAGE").reason());
  }

  @Test
  void excludesTruncatedFutureAndForeignContractBars() {
    WarmupRequest request = readyOctober(OCTOBER_1);
    var history = new ArrayList<>(request.history());
    CandleBar daily =
        history.stream().filter(bar -> bar.timeframe() == Timeframe.DAY_1).toList().getLast();
    history.add(candle(CONTRACT, Timeframe.DAY_1, daily.start(), daily.end(), daily.end(), true));
    history.add(candle("OTHER", Timeframe.DAY_1, daily.start(), daily.end(), daily.end(), false));
    history.add(
        candle(
            CONTRACT,
            Timeframe.DAY_1,
            daily.start(),
            daily.end(),
            Instant.parse("2026-11-01T23:00:00.000000001Z"),
            false));
    history.addAll(completeHistory(List.of(request.sessions().getLast())));

    WarmupReport report = evaluate(copy(request, request.sessions(), history));

    assertEquals(WarmupReport.Status.READY, report.status());
    assertCounts(report, "DAILY_BIAS_POI", 25, 25, 25, true);
  }

  @Test
  void blocksWhenOnlyTwentyTwoDailyBarsExist() {
    var permitted =
        weekdays(LocalDate.parse("2026-09-30"), LocalDate.parse("2026-10-30")).stream()
            .filter(session -> !session.tradingDate().equals(OCTOBER_1))
            .toList();
    WarmupReport report = evaluate(request(OCTOBER_1, TTFM, regularSession(NOVEMBER_2), permitted));

    assertEquals(WarmupReport.Status.NOT_READY, report.status());
    assertEquals(LocalDate.parse("2026-09-30"), report.selectedWarmupStart());
    assertEquals(Optional.of(Instant.parse("2026-09-29T22:00:00Z")), report.selectedWarmupOpen());
    assertEquals(1, report.extendedSessions());
    assertCounts(report, "DAILY_BIAS_POI", 25, 22, 22, false);
    assertEquals(
        withItem(
            withItem(BASE_LIMITATIONS, "WARMUP_EXTENDED_ON_SAME_CONTRACT_ONLY"),
            "INSUFFICIENT_CALENDAR_HISTORY"),
        report.limitations());
  }

  @Test
  void distinguishesScheduledCapacityFromUsableHistory() {
    var preceding = regularSession(LocalDate.parse("2026-10-30"));
    var evaluation = regularSession(NOVEMBER_2);
    var requirement = new WarmupRequirement("ttfm", "0.7", 1, 1, 1, 6, 1);
    WarmupRequest request =
        request(preceding.tradingDate(), requirement, evaluation, List.of(preceding));
    WarmupReport shortCalendar = evaluate(request);
    WarmupReport noHistory = evaluate(copy(request, request.sessions(), List.of()));

    assertEquals(WarmupReport.Status.NOT_READY, shortCalendar.status());
    assertCounts(shortCalendar, "H4_OBJECTIVE", 6, 5, 5, false);
    assertFalse(shortCalendar.limitations().contains("INSUFFICIENT_CALENDAR_HISTORY"));
    assertCounts(noHistory, "DAILY_BIAS_POI", 1, 1, 0, false);
    assertCounts(noHistory, "H4_OBJECTIVE", 6, 5, 0, false);
    assertEquals(shortCalendar.selectedWarmupOpen(), noHistory.selectedWarmupOpen());
  }

  @Test
  void requiresTheMostRecentDailySessionsAndDoesNotReplaceAHoleWithAnOlderBar() {
    var sessions = weekdays(LocalDate.parse("2026-10-28"), LocalDate.parse("2026-10-30"));
    var requirement = new WarmupRequirement("ttfm", "0.7", 2, 1, 1, 1, 1);
    WarmupRequest request =
        request(
            sessions.getFirst().tradingDate(), requirement, regularSession(NOVEMBER_2), sessions);
    var history = new ArrayList<>(request.history());
    WarmupSession middle = sessions.get(1);
    Instant close = middle.intervals().getLast().end();
    history.removeIf(
        bar -> bar.timeframe() == Timeframe.DAY_1 && bar.start().equals(middle.firstOpen()));
    history.add(
        candle(
            CONTRACT, Timeframe.DAY_1, middle.firstOpen(), close.minusSeconds(60), close, false));

    WarmupReport report = evaluate(copy(request, request.sessions(), history));

    assertEquals(WarmupReport.Status.NOT_READY, report.status());
    assertCounts(report, "DAILY_BIAS_POI", 2, 3, 1, false);
  }

  @Test
  void doesNotCountDuplicateOrOverlappingBarsAsEvidence() {
    var preceding = regularSession(LocalDate.parse("2026-10-30"));
    WarmupRequest request =
        request(preceding.tradingDate(), ONE, regularSession(NOVEMBER_2), List.of(preceding));
    var history = new ArrayList<>(request.history());
    history.add(history.getFirst());
    history.add(history.get(1));
    CandleBar h4 =
        history.stream()
            .filter(bar -> bar.timeframe() == Timeframe.HOUR_4)
            .findFirst()
            .orElseThrow();
    history.add(h4);
    Instant overlappingStart = preceding.firstOpen().plusSeconds(60);
    history.add(
        candle(Timeframe.HOUR_4, overlappingStart, overlappingStart.plus(Duration.ofHours(4))));

    WarmupReport report = evaluate(copy(request, request.sessions(), history));

    assertCounts(report, "DAILY_BIAS_POI", 1, 1, 0, false);
    assertCounts(report, "M1_SESSION_COVERAGE", 1380, 1380, 1379, false);
    assertCounts(report, "H4_WICK_ALIGNMENT", 1, 5, 3, true);
    assertCounts(report, "H4_OBJECTIVE", 1, 5, 1, true);
  }

  @Test
  void rejectsTheLastScheduledH4WhenAnOffGridCandleOverlapsIt() {
    var preceding = regularSession(LocalDate.parse("2026-10-30"));
    WarmupRequest request =
        request(preceding.tradingDate(), ONE, regularSession(NOVEMBER_2), List.of(preceding));
    SessionWindow lastH4 = request.scheduledIntraday().get(Timeframe.HOUR_4).getLast();
    var overlap =
        candle(Timeframe.HOUR_4, lastH4.start().plusSeconds(60), lastH4.end().plusSeconds(60));

    assertEquals(WarmupReport.Status.READY, evaluate(request).status());
    WarmupReport report =
        evaluate(copy(request, request.sessions(), withItem(request.history(), overlap)));

    assertEquals(WarmupReport.Status.NOT_READY, report.status());
    assertCounts(report, "H4_WICK_ALIGNMENT", 1, 5, 0, false);
    assertCounts(report, "H4_OBJECTIVE", 1, 5, 0, false);
  }

  @Test
  void acceptsExactBoundaryBarsButNotShiftedOrLateReplacements() {
    Instant open = Instant.parse("2026-10-30T18:00:00Z");
    Instant boundary = Instant.parse("2026-10-30T22:00:00Z");
    var preceding =
        new WarmupSession(
            LocalDate.parse("2026-10-30"), List.of(new SessionWindow(open, boundary)));
    var evaluation =
        new WarmupSession(
            NOVEMBER_2, List.of(new SessionWindow(boundary, boundary.plusSeconds(14400))));
    WarmupRequest request = request(preceding.tradingDate(), ONE, evaluation, List.of(preceding));
    var history = new ArrayList<>(request.history());
    history.removeIf(bar -> bar.timeframe() == Timeframe.MINUTE_1 && bar.end().equals(boundary));
    history.add(
        candle(
            CONTRACT,
            Timeframe.MINUTE_1,
            boundary.minusSeconds(60),
            boundary,
            boundary.plusNanos(1),
            false));
    history.add(candle(Timeframe.MINUTE_1, boundary.minusSeconds(90), boundary.minusSeconds(30)));
    history.add(candle(Timeframe.MINUTE_1, boundary, boundary.plusSeconds(60)));

    WarmupReport exact = evaluate(request);
    WarmupReport altered = evaluate(copy(request, request.sessions(), history));

    assertEquals(WarmupReport.Status.READY, exact.status());
    assertCounts(exact, "M1_SESSION_COVERAGE", 240, 240, 240, true);
    assertEquals(WarmupReport.Status.NOT_READY, altered.status());
    assertCounts(altered, "M1_SESSION_COVERAGE", 240, 240, 238, false);
    assertCounts(altered, "H4_WICK_ALIGNMENT", 1, 1, 1, true);
  }

  @Test
  void gapsInTheLatestScheduledRunsCannotBeFilledByOlderHistory() {
    var sessions = weekdays(LocalDate.parse("2026-10-29"), LocalDate.parse("2026-10-30"));
    var requirement = new WarmupRequirement("ttfm", "0.7", 2, 22, 5, 8, 1);
    WarmupRequest request =
        request(
            sessions.getFirst().tradingDate(), requirement, regularSession(NOVEMBER_2), sessions);
    Instant latestOpen = sessions.getLast().firstOpen();
    var history =
        request.history().stream()
            .filter(bar ->
                !(bar.timeframe() == Timeframe.HOUR_4
                    && bar.start().equals(latestOpen.plusSeconds(720 * 60))))
            .filter(bar ->
                !(bar.timeframe() == Timeframe.MINUTE_15
                    && bar.start().equals(latestOpen.plusSeconds(1080 * 60))))
            .toList();

    WarmupReport report = evaluate(copy(request, request.sessions(), history));

    assertEquals(WarmupReport.Status.NOT_READY, report.status());
    assertCounts(report, "M15_CONTEXT", 22, 92, 19, false);
    assertCounts(report, "H4_WICK_ALIGNMENT", 5, 5, 1, false);
    assertCounts(report, "H4_OBJECTIVE", 8, 10, 7, false);
  }

  @Test
  void extendsBeyondDailyFloorUntilLatestObjectiveWindowFits() {
    var sessions = weekdays(LocalDate.parse("2026-10-28"), LocalDate.parse("2026-10-30"));
    var requirement = new WarmupRequirement("ttfm", "0.7", 1, 1, 1, 6, 1);
    LocalDate requested = sessions.getLast().tradingDate();
    WarmupReport report =
        evaluate(request(requested, requirement, regularSession(NOVEMBER_2), sessions));

    assertEquals(WarmupReport.Status.READY, report.status());
    assertEquals(LocalDate.parse("2026-10-29"), report.selectedWarmupStart());
    assertEquals(1, report.extendedSessions());
    assertCounts(report, "H4_OBJECTIVE", 6, 10, 6, true);
  }

  @Test
  void extendsToAnOlderCapableRunWhenTheLatestSessionIsScheduledShort() {
    var earlier = regularSession(LocalDate.parse("2026-10-29"));
    var earlyClose = shortSession("2026-10-30", "2026-10-29T23:00:00Z", "2026-10-30T03:00:00Z");
    var requirement = new WarmupRequirement("ttfm", "0.7", 1, 22, 5, 1, 1);
    WarmupReport report =
        evaluate(
            request(
                earlyClose.tradingDate(),
                requirement,
                regularSession(NOVEMBER_2),
                List.of(earlier, earlyClose)));

    assertEquals(WarmupReport.Status.READY, report.status());
    assertEquals(earlier.tradingDate(), report.selectedWarmupStart());
    assertEquals(1, report.extendedSessions());
    assertCounts(report, "M15_CONTEXT", 22, 92, 92, true);
    assertCounts(report, "H4_WICK_ALIGNMENT", 5, 5, 5, true);
  }

  @Test
  void trustsClippedUpstreamBucketsRatherThanDividingTheOpenSpanByFourHours() {
    var session = shortSession("2026-10-30", "2026-10-29T23:00:00Z", "2026-10-30T07:00:00Z");
    var requirement = new WarmupRequirement("ttfm", "0.7", 1, 1, 1, 2, 1);
    WarmupRequest standard =
        request(session.tradingDate(), requirement, regularSession(NOVEMBER_2), List.of(session));
    var schedule = new EnumMap<>(standard.scheduledIntraday());
    var eligible =
        new SessionWindow(
            Instant.parse("2026-10-30T02:00:00Z"), Instant.parse("2026-10-30T06:00:00Z"));
    schedule.put(Timeframe.HOUR_4, List.of(eligible));
    WarmupReport offGrid = evaluate(withSchedule(standard, schedule));
    var exactHistory =
        standard.history().stream().filter(bar -> bar.timeframe() != Timeframe.HOUR_4).toList();
    WarmupReport exact =
        evaluate(
            copy(
                withSchedule(standard, schedule),
                standard.sessions(),
                withItem(
                    exactHistory, candle(Timeframe.HOUR_4, eligible.start(), eligible.end()))));

    assertCounts(offGrid, "H4_OBJECTIVE", 2, 1, 0, false);
    assertCounts(exact, "H4_OBJECTIVE", 2, 1, 1, false);
  }

  @Test
  void requiresTheThreeSchedulesAndRejectsAmbiguousOrOutOfSessionBuckets() {
    var prior = regularSession(OCTOBER_1);
    WarmupRequest request = request(OCTOBER_1, ONE, regularSession(NOVEMBER_2), List.of(prior));
    var schedule = new EnumMap<>(request.scheduledIntraday());
    List<SessionWindow> h4Buckets = schedule.remove(Timeframe.HOUR_4);
    assertThrows(IllegalArgumentException.class, () -> withSchedule(request, schedule));
    schedule.put(Timeframe.HOUR_4, withItem(h4Buckets, h4Buckets.getFirst()));
    assertThrows(IllegalArgumentException.class, () -> withSchedule(request, schedule));
    Instant close = prior.intervals().getLast().end();
    schedule.put(
        Timeframe.HOUR_4,
        List.of(new SessionWindow(close.minusSeconds(7200), close.plusSeconds(7200))));
    assertThrows(IllegalArgumentException.class, () -> withSchedule(request, schedule));
  }

  @Test
  void normalizesAndCopiesTheSuppliedSchedule() {
    var prior = regularSession(OCTOBER_1);
    WarmupRequest request = request(OCTOBER_1, ONE, regularSession(NOVEMBER_2), List.of(prior));
    var schedule = new EnumMap<>(request.scheduledIntraday());
    var reversed = new ArrayList<>(schedule.get(Timeframe.HOUR_4).reversed());
    schedule.put(Timeframe.HOUR_4, reversed);
    WarmupRequest copied = withSchedule(request, schedule);
    reversed.clear();
    schedule.clear();

    assertEquals(evaluate(request), evaluate(copied));
  }

  @Test
  void aggregatesCannotIncludeAScheduledBreak() {
    Instant open = Instant.parse("2026-10-30T12:00:00Z");
    var split =
        new WarmupSession(
            LocalDate.parse("2026-10-30"),
            List.of(
                new SessionWindow(open, open.plusSeconds(10800)),
                new SessionWindow(open.plusSeconds(14400), open.plusSeconds(25200))));
    WarmupRequest request =
        request(split.tradingDate(), ONE, regularSession(NOVEMBER_2), List.of(split));
    var history =
        withItem(request.history(), candle(Timeframe.HOUR_4, open, open.plusSeconds(14400)));

    WarmupReport report = evaluate(copy(request, request.sessions(), history));

    assertCounts(report, "M1_SESSION_COVERAGE", 360, 360, 360, true);
    assertCounts(report, "H4_OBJECTIVE", 1, 0, 0, false);
  }

  @Test
  void reportsAnEmptyAllowedWarmupWindow() {
    WarmupReport report = evaluate(request(OCTOBER_1, TTFM, regularSession(NOVEMBER_2), List.of()));

    assertEquals(WarmupReport.Status.NOT_READY, report.status());
    assertEquals(OCTOBER_1, report.selectedWarmupStart());
    assertEquals(Optional.empty(), report.selectedWarmupOpen());
    assertEquals(0, report.extendedSessions());
    assertCounts(report, "DAILY_BIAS_POI", 25, 0, 0, false);
    assertEquals(withItem(BASE_LIMITATIONS, "INSUFFICIENT_CALENDAR_HISTORY"), report.limitations());
  }

  @Test
  void rejectsMissingEvaluationSessionAndDuplicateCalendarDates() {
    var prior = regularSession(OCTOBER_1);
    var evaluation = regularSession(NOVEMBER_2);
    assertThrows(
        IllegalArgumentException.class,
        () ->
            evaluate(
                new WarmupRequest(
                    CONTRACT,
                    CALENDAR_VERSION,
                    CALENDAR_DIGEST,
                    OCTOBER_1,
                    NOVEMBER_2,
                    ONE,
                    List.of(prior),
                    syntheticSchedule(completeHistory(List.of(prior))),
                    List.of())));
    assertThrows(
        IllegalArgumentException.class,
        () -> request(OCTOBER_1, ONE, evaluation, List.of(prior, prior)));
  }

  private static WarmupRequest readyOctober(LocalDate initial) {
    return request(
        initial,
        TTFM,
        regularSession(NOVEMBER_2),
        weekdays(SEPTEMBER_28, LocalDate.parse("2026-10-30")));
  }

  private static List<WarmupSession> weekdays(LocalDate first, LocalDate last) {
    return first
        .datesUntil(last.plusDays(1))
        .filter(date ->
            date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY)
        .map(WarmupReadinessTest::regularSession)
        .toList();
  }

  private static WarmupSession regularSession(LocalDate date) {
    Instant open = date.minusDays(1).atTime(18, 0).atZone(NEW_YORK).toInstant();
    Instant end = date.atTime(17, 0).atZone(NEW_YORK).toInstant();
    return new WarmupSession(date, List.of(new SessionWindow(open, end)));
  }

  private static WarmupSession shortSession(String date, String open, String close) {
    return new WarmupSession(
        LocalDate.parse(date),
        List.of(new SessionWindow(Instant.parse(open), Instant.parse(close))));
  }

  private static WarmupRequest request(
      LocalDate initial,
      WarmupRequirement requirement,
      WarmupSession evaluation,
      List<WarmupSession> prior) {
    List<CandleBar> history = completeHistory(prior);
    return new WarmupRequest(
        CONTRACT,
        CALENDAR_VERSION,
        CALENDAR_DIGEST,
        initial,
        evaluation.tradingDate(),
        requirement,
        withItem(prior, evaluation),
        syntheticSchedule(history),
        history);
  }

  private static WarmupRequest copy(
      WarmupRequest request, List<WarmupSession> sessions, List<CandleBar> history) {
    return new WarmupRequest(
        request.contractId(),
        request.calendarVersion(),
        request.calendarDigest(),
        request.initialWarmupStart(),
        request.evaluationStartDate(),
        request.requirement(),
        sessions,
        request.scheduledIntraday(),
        history);
  }

  private static WarmupRequest withSchedule(
      WarmupRequest request, Map<Timeframe, List<SessionWindow>> schedule) {
    return new WarmupRequest(
        request.contractId(),
        request.calendarVersion(),
        request.calendarDigest(),
        request.initialWarmupStart(),
        request.evaluationStartDate(),
        request.requirement(),
        request.sessions(),
        schedule,
        request.history());
  }

  private static Map<Timeframe, List<SessionWindow>> syntheticSchedule(List<CandleBar> complete) {
    var schedule = new EnumMap<Timeframe, List<SessionWindow>>(Timeframe.class);
    for (Timeframe timeframe : List.of(Timeframe.MINUTE_15, Timeframe.HOUR_1, Timeframe.HOUR_4)) {
      schedule.put(
          timeframe,
          complete.stream()
              .filter(bar -> bar.timeframe() == timeframe)
              .map(bar -> new SessionWindow(bar.start(), bar.end()))
              .toList());
    }
    return schedule;
  }

  private static List<CandleBar> completeHistory(List<WarmupSession> sessions) {
    var history = new ArrayList<CandleBar>();
    for (WarmupSession session : sessions) {
      history.add(
          candle(Timeframe.DAY_1, session.firstOpen(), session.intervals().getLast().end()));
      for (SessionWindow interval : session.intervals()) {
        addFrame(history, interval, Timeframe.MINUTE_1, Duration.ofMinutes(1));
        addFrame(history, interval, Timeframe.MINUTE_15, Duration.ofMinutes(15));
        addFrame(history, interval, Timeframe.HOUR_1, Duration.ofHours(1));
        addFrame(history, interval, Timeframe.HOUR_4, Duration.ofHours(4));
      }
    }
    return history;
  }

  private static void addFrame(
      List<CandleBar> history, SessionWindow interval, Timeframe timeframe, Duration duration) {
    for (Instant start = interval.start();
        !start.plus(duration).isAfter(interval.end());
        start = start.plus(duration)) {
      history.add(candle(timeframe, start, start.plus(duration)));
    }
  }

  private static CandleBar candle(Timeframe timeframe, Instant start, Instant end) {
    return candle(CONTRACT, timeframe, start, end, end, false);
  }

  private static CandleBar candle(
      String contract,
      Timeframe timeframe,
      Instant start,
      Instant end,
      Instant available,
      boolean truncated) {
    return new CandleBar(
        contract,
        timeframe,
        start,
        end,
        available,
        0,
        BigDecimal.TEN,
        BigDecimal.TEN,
        BigDecimal.TEN,
        BigDecimal.TEN,
        1,
        truncated);
  }

  private static <T> List<T> withItem(List<T> items, T item) {
    var copy = new ArrayList<>(items);
    copy.add(item);
    return List.copyOf(copy);
  }

  private static WarmupReport evaluate(WarmupRequest request) {
    return new WarmupReadiness().evaluate(request);
  }

  private static WarmupReport.Dependency dependency(WarmupReport report, String name) {
    return report.dependencies().stream()
        .filter(item -> item.name().equals(name))
        .findFirst()
        .orElseThrow();
  }

  private static void assertCounts(
      WarmupReport report,
      String name,
      long required,
      long scheduled,
      long verified,
      boolean ready) {
    WarmupReport.Dependency entry = dependency(report, name);
    assertEquals(required, entry.requiredBars(), name);
    assertEquals(scheduled, entry.scheduledBars(), name);
    assertEquals(verified, entry.verifiedBars(), name);
    assertEquals(ready, entry.ready(), name);
  }
}
