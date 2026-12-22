package com.melg.trading.backtesting.warmup;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.backtesting.WarmupSession;
import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class WarmupHistory {
  private final Map<Timeframe, Set<SessionWindow>> unambiguous = new EnumMap<>(Timeframe.class);

  WarmupHistory(WarmupRequest request, Instant selectedOpen, Instant boundary) {
    var bars = new EnumMap<Timeframe, List<CandleBar>>(Timeframe.class);
    for (CandleBar bar : request.history()) {
      if (bar.contractId().equals(request.contractId())
          && !bar.truncated()
          && !bar.start().isBefore(selectedOpen)
          && !bar.end().isAfter(boundary)
          && !bar.availableAt().isAfter(boundary)) {
        bars.computeIfAbsent(bar.timeframe(), _ -> new ArrayList<>()).add(bar);
      }
    }
    bars.forEach((frame, candidates) -> unambiguous.put(frame, withoutOverlaps(candidates)));
  }

  long consecutiveDailyBars(List<WarmupSession> sessions) {
    List<SessionWindow> daily =
        sessions.stream()
            .map(session ->
                new SessionWindow(session.firstOpen(), session.intervals().getLast().end()))
            .toList();
    return verifiedTail(daily, verified(Timeframe.DAY_1, daily));
  }

  long verifiedMinutes(List<WarmupSession> sessions) {
    var scheduled = new ArrayList<SessionWindow>();
    for (WarmupSession session : sessions) {
      for (SessionWindow interval : session.intervals()) {
        for (Instant start = interval.start(); start.isBefore(interval.end()); ) {
          Instant end = start.plus(1, ChronoUnit.MINUTES);
          scheduled.add(new SessionWindow(start, end));
          start = end;
        }
      }
    }
    return verified(Timeframe.MINUTE_1, scheduled).size();
  }

  Set<SessionWindow> verified(Timeframe frame, List<SessionWindow> buckets) {
    var verified = new HashSet<>(buckets);
    verified.retainAll(unambiguous.getOrDefault(frame, Set.of()));
    return verified;
  }

  private static Set<SessionWindow> withoutOverlaps(List<CandleBar> candidates) {
    candidates.sort(Comparator.comparing(CandleBar::start));
    var unambiguous = new HashSet<SessionWindow>();
    Instant latestEnd = Instant.MIN;
    for (int i = 0; i < candidates.size(); i++) {
      CandleBar bar = candidates.get(i);
      boolean overlapsNext =
          i + 1 < candidates.size() && candidates.get(i + 1).start().isBefore(bar.end());
      if (!bar.start().isBefore(latestEnd) && !overlapsNext) {
        unambiguous.add(new SessionWindow(bar.start(), bar.end()));
      }
      if (bar.end().isAfter(latestEnd)) {
        latestEnd = bar.end();
      }
    }
    return unambiguous;
  }

  static long verifiedTail(List<SessionWindow> schedule, Set<SessionWindow> verified) {
    return schedule.reversed().stream().takeWhile(verified::contains).count();
  }
}
