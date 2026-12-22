package com.melg.trading.backtesting.warmup;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.backtesting.WarmupRequirement;
import com.melg.trading.core.backtesting.WarmupSession;
import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Supplies the authorized sessions, upstream eligible intraday buckets, and completed history.
 * Supply a schedule for each of M15, H1, and H4. A schedule can be empty if no buckets are
 * eligible.
 */
public record WarmupRequest(
    String contractId,
    String calendarVersion,
    String calendarDigest,
    LocalDate initialWarmupStart,
    LocalDate evaluationStartDate,
    WarmupRequirement requirement,
    List<WarmupSession> sessions,
    Map<Timeframe, List<SessionWindow>> scheduledIntraday,
    List<CandleBar> history) {
  private static final Set<Timeframe> INTRADAY_FRAMES =
      Set.of(Timeframe.MINUTE_15, Timeframe.HOUR_1, Timeframe.HOUR_4);

  public WarmupRequest {
    if (Objects.requireNonNull(contractId, "contractId").isBlank()
        || Objects.requireNonNull(calendarVersion, "calendarVersion").isBlank()) {
      throw new IllegalArgumentException("contractId and calendarVersion must not be blank");
    }
    if (!Objects.requireNonNull(calendarDigest, "calendarDigest").matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException("calendarDigest must be a lowercase SHA-256 digest");
    }
    Objects.requireNonNull(requirement, "requirement");
    if (!Objects.requireNonNull(initialWarmupStart, "initialWarmupStart")
        .isBefore(Objects.requireNonNull(evaluationStartDate, "evaluationStartDate"))) {
      throw new IllegalArgumentException("initialWarmupStart must precede evaluationStartDate");
    }
    sessions =
        List.copyOf(sessions).stream()
            .sorted(Comparator.comparing(WarmupSession::tradingDate))
            .toList();
    if (sessions.stream().noneMatch(session -> session.tradingDate().equals(evaluationStartDate))) {
      throw new IllegalArgumentException(
          "calendar has no evaluation session for " + evaluationStartDate);
    }
    for (int i = 1; i < sessions.size(); i++) {
      WarmupSession previous = sessions.get(i - 1);
      WarmupSession current = sessions.get(i);
      if (previous.tradingDate().equals(current.tradingDate())
          || current.firstOpen().isBefore(previous.intervals().getLast().end())) {
        throw new IllegalArgumentException(
            "calendar sessions must have distinct dates and occur in trading-date order without overlap");
      }
    }
    scheduledIntraday = normalizeSchedule(sessions, scheduledIntraday);
    history = List.copyOf(history);
  }

  private static Map<Timeframe, List<SessionWindow>> normalizeSchedule(
      List<WarmupSession> sessions, Map<Timeframe, List<SessionWindow>> supplied) {
    if (!supplied.keySet().equals(INTRADAY_FRAMES)) {
      throw new IllegalArgumentException("scheduledIntraday must contain exactly M15, H1, and H4");
    }
    var openings = new ArrayList<SessionWindow>();
    for (WarmupSession session : sessions) {
      for (SessionWindow interval : session.intervals()) {
        if (!interval.start().equals(session.firstOpen())
            && openings.getLast().end().equals(interval.start())) {
          var previous = openings.removeLast();
          openings.add(new SessionWindow(previous.start(), interval.end()));
        } else {
          openings.add(interval);
        }
      }
    }
    var result = new EnumMap<Timeframe, List<SessionWindow>>(Timeframe.class);
    for (Timeframe frame : INTRADAY_FRAMES) {
      List<SessionWindow> buckets =
          List.copyOf(supplied.get(frame)).stream()
              .sorted(Comparator.comparing(SessionWindow::start))
              .toList();
      validateBuckets(frame, buckets, openings);
      result.put(frame, buckets);
    }
    return Map.copyOf(result);
  }

  private static void validateBuckets(
      Timeframe frame, List<SessionWindow> buckets, List<SessionWindow> openings) {
    int openIndex = 0;
    Instant previousEnd = Instant.MIN;
    for (SessionWindow bucket : buckets) {
      while (openIndex < openings.size()
          && !openings.get(openIndex).end().isAfter(bucket.start())) {
        openIndex++;
      }
      if (openIndex == openings.size()
          || bucket.start().isBefore(openings.get(openIndex).start())
          || bucket.end().isAfter(openings.get(openIndex).end())
          || bucket.start().isBefore(previousEnd)
          || !bucket.start().equals(bucket.start().truncatedTo(ChronoUnit.MINUTES))
          || !bucket.end().equals(bucket.end().truncatedTo(ChronoUnit.MINUTES))) {
        throw new IllegalArgumentException(
            "Invalid scheduled " + frame.label() + " bucket: " + bucket);
      }
      previousEnd = bucket.end();
    }
  }
}
