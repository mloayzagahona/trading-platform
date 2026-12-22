package com.melg.trading.backtesting.warmup;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import java.time.Instant;
import java.util.List;

final class WarmupSchedule {
  private WarmupSchedule() {}

  static List<Floor> floors(WarmupRequest request, Instant boundary) {
    var requirement = request.requirement();
    List<SessionWindow> m15 = before(request, Timeframe.MINUTE_15, boundary);
    List<SessionWindow> h1 = before(request, Timeframe.HOUR_1, boundary);
    List<SessionWindow> h4 = before(request, Timeframe.HOUR_4, boundary);
    return List.of(
        contiguous("M15_CONTEXT", Timeframe.MINUTE_15, requirement.m15ContextBars(), m15),
        contiguous("H4_WICK_ALIGNMENT", Timeframe.HOUR_4, requirement.h4WickAlignmentBars(), h4),
        new Floor(
            "H1_EQ_INVALIDATION",
            Timeframe.HOUR_1,
            requirement.h1InvalidationBars(),
            h1,
            Evidence.ALL),
        new Floor(
            "H4_OBJECTIVE",
            Timeframe.HOUR_4,
            requirement.h4ObjectiveBars(),
            h4,
            Evidence.REQUIRED_SUFFIX));
  }

  private static List<SessionWindow> before(
      WarmupRequest request, Timeframe frame, Instant boundary) {
    return request.scheduledIntraday().get(frame).stream()
        .takeWhile(bucket -> !bucket.end().isAfter(boundary))
        .toList();
  }

  private static Floor contiguous(
      String name, Timeframe frame, int required, List<SessionWindow> schedule) {
    List<SessionWindow> longest = List.of();
    for (int end = schedule.size(); end > 0; ) {
      int start = end - 1;
      while (start > 0 && schedule.get(start - 1).end().equals(schedule.get(start).start())) {
        start--;
      }
      List<SessionWindow> run = schedule.subList(start, end);
      if (run.size() >= required) {
        return new Floor(name, frame, required, run, Evidence.CONTIGUOUS_TAIL);
      }
      if (run.size() > longest.size()) {
        longest = run;
      }
      end = start;
    }
    return new Floor(name, frame, required, longest, Evidence.CONTIGUOUS_TAIL);
  }

  record Floor(
      String name, Timeframe frame, int required, List<SessionWindow> schedule, Evidence evidence) {
    List<SessionWindow> from(Instant selectedOpen) {
      return schedule.stream().dropWhile(bucket -> bucket.start().isBefore(selectedOpen)).toList();
    }

    long verifiedBars(WarmupHistory history, List<SessionWindow> selected) {
      return switch (evidence) {
        case ALL -> history.verified(frame, selected).size();
        case REQUIRED_SUFFIX ->
            history
                .verified(
                    frame,
                    selected.subList(Math.max(0, selected.size() - required), selected.size()))
                .size();
        case CONTIGUOUS_TAIL ->
            WarmupHistory.verifiedTail(selected, history.verified(frame, selected));
      };
    }
  }

  enum Evidence {
    ALL,
    REQUIRED_SUFFIX,
    CONTIGUOUS_TAIL
  }
}
