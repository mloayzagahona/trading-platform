package com.melg.trading.backtesting.warmup;

import com.melg.trading.backtesting.warmup.WarmupReport.Dependency;
import com.melg.trading.backtesting.warmup.WarmupReport.Status;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.backtesting.WarmupSession;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Selects a calendar window and verifies the profile's finite, structural history requirements. */
public final class WarmupReadiness {
  private static final String M1_COVERAGE = "M1_SESSION_COVERAGE";
  private static final List<String> BASE_LIMITATIONS =
      List.of(
          "READINESS_COUNTS_DO_NOT_REPLAY_DETECTOR_STATE",
          "M1_COVERAGE_REQUIRES_OBSERVED_BARS_NOT_NO_TRADE_CLASSIFICATION",
          "H4_OBJECTIVE_HORIZON_IS_DECLARED_MINIMUM",
          "OLDER_FVG_STATE_NOT_VERIFIED",
          "POI_FALLBACK_STATE_NOT_VERIFIED",
          "OLDER_H4_OBJECTIVE_STATE_NOT_VERIFIED");

  public WarmupReport evaluate(WarmupRequest request) {
    List<WarmupSession> calendar = request.sessions();
    LocalDate requestedStart = request.initialWarmupStart();
    LocalDate evaluationDate = request.evaluationStartDate();
    int evaluationIndex = firstSessionOnOrAfter(calendar, evaluationDate);
    Instant boundary = calendar.get(evaluationIndex).firstOpen();
    int initialIndex = firstSessionOnOrAfter(calendar, requestedStart);
    int dailyFloor = request.requirement().dailyBiasPoiBars();
    int dailyStart = Math.min(initialIndex, Math.max(0, evaluationIndex - dailyFloor));
    List<WarmupSchedule.Floor> intraday = WarmupSchedule.floors(request, boundary);
    int selectedIndex = prependForIntradayFloors(calendar, dailyStart, intraday);
    List<WarmupSession> selected = calendar.subList(selectedIndex, evaluationIndex);
    int extendedSessions = initialIndex - selectedIndex;
    Optional<Instant> selectedOpen =
        selected.isEmpty() ? Optional.empty() : Optional.of(selected.getFirst().firstOpen());
    List<Dependency> dependencies =
        dependencies(request, selected, selectedOpen.orElse(boundary), boundary, intraday);
    Status status =
        dependencies.stream().allMatch(Dependency::ready) ? Status.READY : Status.NOT_READY;
    var limitations = new ArrayList<>(BASE_LIMITATIONS);
    if (extendedSessions > 0) {
      limitations.add("WARMUP_EXTENDED_ON_SAME_CONTRACT_ONLY");
    }
    if (selected.size() < dailyFloor) {
      limitations.add("INSUFFICIENT_CALENDAR_HISTORY");
    }
    return new WarmupReport(
        request.contractId(),
        request.requirement().profileId(),
        request.requirement().profileVersion(),
        request.calendarVersion(),
        request.calendarDigest(),
        requestedStart,
        selected.isEmpty() ? requestedStart : selected.getFirst().tradingDate(),
        selectedOpen,
        evaluationDate,
        boundary,
        status,
        extendedSessions,
        dependencies,
        limitations);
  }

  private static int firstSessionOnOrAfter(List<WarmupSession> calendar, LocalDate date) {
    int index = 0;
    while (calendar.get(index).tradingDate().isBefore(date)) {
      index++;
    }
    return index;
  }

  private static int prependForIntradayFloors(
      List<WarmupSession> calendar, int start, List<WarmupSchedule.Floor> intraday) {
    for (var floor : intraday) {
      int firstRequired = floor.schedule().size() - floor.required();
      if (firstRequired < 0) {
        return 0;
      }
      Instant requiredOpen = floor.schedule().get(firstRequired).start();
      while (start > 0 && calendar.get(start).firstOpen().isAfter(requiredOpen)) {
        start--;
      }
    }
    return start;
  }

  private static List<Dependency> dependencies(
      WarmupRequest request,
      List<WarmupSession> sessions,
      Instant selectedOpen,
      Instant boundary,
      List<WarmupSchedule.Floor> intraday) {
    var history = new WarmupHistory(request, selectedOpen, boundary);
    long scheduledMinutes = sessions.stream().mapToLong(WarmupSession::scheduledMinutes).sum();
    var dependencies = new ArrayList<Dependency>();
    dependencies.add(
        dependency(
            "DAILY_BIAS_POI",
            Timeframe.DAY_1,
            request.requirement().dailyBiasPoiBars(),
            sessions.size(),
            history.consecutiveDailyBars(sessions)));
    dependencies.add(
        dependency(
            M1_COVERAGE,
            Timeframe.MINUTE_1,
            scheduledMinutes,
            scheduledMinutes,
            history.verifiedMinutes(sessions)));
    for (var floor : intraday) {
      var scheduled = floor.from(selectedOpen);
      dependencies.add(
          dependency(
              floor.name(),
              floor.frame(),
              floor.required(),
              scheduled.size(),
              floor.verifiedBars(history, scheduled)));
    }
    return dependencies;
  }

  private static Dependency dependency(
      String name, Timeframe timeframe, long required, long scheduled, long verified) {
    boolean ready = verified >= required;
    String failure =
        name.equals(M1_COVERAGE) ? "M1_SESSION_COVERAGE_INCOMPLETE" : "INSUFFICIENT_" + name;
    return new Dependency(
        name, timeframe.label(), required, scheduled, verified, ready, ready ? "OK" : failure);
  }
}
