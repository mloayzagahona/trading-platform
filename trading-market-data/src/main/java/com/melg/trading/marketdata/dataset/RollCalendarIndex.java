package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Indexes frozen calendars, candidates, and completed D1 volume evidence. */
final class RollCalendarIndex {
  private RollCalendarIndex() {}

  record Session(Instant open, Instant close, LocalDate tradingDate) {}

  static Map<String, List<Session>> sessionsByRoot(List<CalendarDefinition> calendars) {
    Map<String, List<Session>> result = new LinkedHashMap<>();
    for (CalendarDefinition calendar : calendars) {
      if (calendar == null || calendar.root() == null || calendar.root().isBlank()) {
        throw RollSupport.invalid("roll calendar is invalid");
      }
      if (result.containsKey(calendar.root())) {
        throw RollSupport.invalid("duplicate roll calendar");
      }
      List<Session> sessions = new ArrayList<>();
      for (Day day : calendar.days()) {
        if (day.tradingSegments().isEmpty()) {
          continue;
        }
        Instant open =
            day.tradingSegments().stream()
                .map(segment -> segment.startInclusive())
                .min(Instant::compareTo)
                .orElseThrow();
        Instant close =
            day.tradingSegments().stream()
                .map(segment -> segment.endExclusive())
                .max(Instant::compareTo)
                .orElseThrow();
        sessions.add(new Session(open, close, day.tradingDate()));
      }
      sessions.sort(Comparator.comparing(Session::open).thenComparing(Session::tradingDate));
      result.put(calendar.root(), List.copyOf(sessions));
    }
    return result;
  }

  static Map<String, ReducedBucket> dailyIndex(List<ReducedBucket> closedDaily) {
    Map<String, ReducedBucket> result = new HashMap<>();
    for (ReducedBucket bucket : closedDaily) {
      if (bucket == null || bucket.definition() == null || bucket.definition().key() == null) {
        throw RollSupport.invalid("roll daily evidence is invalid");
      }
      if (bucket.definition().key().frame() != MarketFrame.D1) {
        continue;
      }
      String key = bucket.definition().key().contractId() + "|" + bucket.definition().tradingDate();
      if (result.put(key, bucket) != null) {
        throw RollSupport.invalid("duplicate roll daily evidence");
      }
    }
    return result;
  }

  static Map<String, List<Candidate>> candidatesByRoot(RollPolicy policy) {
    Map<String, List<Candidate>> result = new LinkedHashMap<>();
    for (Candidate candidate : policy.candidates()) {
      if (candidate == null || candidate.root() == null || candidate.root().isBlank()) {
        throw RollSupport.invalid("roll candidate is invalid");
      }
      result.computeIfAbsent(candidate.root(), unused -> new ArrayList<>()).add(candidate);
    }
    return result;
  }

  static Optional<Long> volumeFor(
      Map<String, ReducedBucket> dailyByKey, String contractId, LocalDate tradingDate) {
    if (contractId == null) {
      return Optional.empty();
    }
    ReducedBucket bucket = dailyByKey.get(contractId + "|" + tradingDate);
    if (bucket == null || bucket.quality() != Quality.COMPLETE) {
      return Optional.empty();
    }
    CoverageAssessment coverage = bucket.coverage();
    if (coverage == null
        || coverage.expectedTradingMinutes() <= 0
        || coverage.unknownMinutes() > 0) {
      return Optional.empty();
    }
    if (bucket.bar().isPresent()) {
      return Optional.of(bucket.bar().get().volume());
    }
    if (coverage.observedMinutes() != 0
        || coverage.verifiedNoTradeMinutes() + coverage.scheduledClosureMinutes()
            != coverage.expectedTradingMinutes()) {
      return Optional.empty();
    }
    return Optional.of(0L);
  }
}
