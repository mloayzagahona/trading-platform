package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_PLAN_INVALID;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_SCHEDULE_UNKNOWN;
import static java.time.ZoneOffset.UTC;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class ScheduleRules {
  private static final int BASE_ATTEMPTS = 5;
  private static final long PAGE_ROWS = 50_000L;

  private ScheduleRules() {}

  static ScheduleDocument.Window window(
      List<ScheduleDocument.Schedule> schedules, Instant searchStart, Instant cutoff) {
    for (ScheduleDocument.Schedule schedule : schedules) {
      if (schedule.intervals().isEmpty()) {
        throw unknown("No dated sessions for " + schedule.root());
      }
    }
    Instant end =
        common(schedules, session -> session.intervals().getLast().close()).stream()
            .filter(close -> !close.isAfter(cutoff))
            .max(Comparator.naturalOrder())
            .orElseThrow(
                () -> new AcquisitionException(MD_PLAN_INVALID, "No common eligible close"));
    Instant start =
        common(schedules, session -> session.intervals().getFirst().open()).stream()
            .filter(open ->
                !open.isBefore(searchStart)
                    && !open.atOffset(UTC).plusMonths(2).toInstant().isAfter(end))
            .min(Comparator.naturalOrder())
            .orElseThrow(() ->
                new AcquisitionException(MD_PLAN_INVALID, "No common opening spanning two months"));
    var actual = new PlannedRange(start, end);
    for (ScheduleDocument.Schedule schedule : schedules) {
      if (coverage(schedule, actual).isEmpty()) {
        throw unknown("No eligible coverage for " + schedule.root() + " in the frozen window");
      }
    }
    ScheduleDocument.Schedule identity = schedules.getFirst();
    return new ScheduleDocument.Window(
        actual, identity.tradingDateOpening(start), identity.tradingDateClosing(end));
  }

  static List<PlannedRange> coverage(ScheduleDocument.Schedule schedule, PlannedRange actual) {
    var merged = new ArrayList<PlannedRange>();
    var ordered =
        schedule.intervals().stream()
            .sorted(Comparator.comparing(PlannedRange::startInclusive))
            .toList();
    for (PlannedRange session : ordered) {
      Instant start = max(actual.startInclusive(), session.startInclusive());
      Instant end = min(actual.endExclusive(), session.endExclusive());
      if (!start.isBefore(end)) {
        continue;
      }
      if (!merged.isEmpty() && !start.isAfter(merged.getLast().endExclusive())) {
        PlannedRange previous = merged.removeLast();
        merged.add(new PlannedRange(previous.startInclusive(), max(end, previous.endExclusive())));
      } else {
        merged.add(new PlannedRange(start, end));
      }
    }
    return merged;
  }

  static List<OpenSession> openSessions(ScheduleDocument.Schedule schedule, PlannedRange actual) {
    var sessions = new ArrayList<OpenSession>();
    for (CalendarSession session : schedule.sessions()) {
      for (TradingInterval interval : session.intervals()) {
        PlannedRange range =
            intersection(actual, new PlannedRange(interval.open(), interval.close()));
        if (range != null) sessions.add(new OpenSession(session.tradingDay(), range));
      }
    }
    sessions.sort(Comparator.comparing(session -> session.range().startInclusive()));
    return List.copyOf(sessions);
  }

  static void requireCandidateCoverage(
      ScheduleDocument.Schedule schedule, List<ContractCandidate> candidates, PlannedRange actual) {
    var covered = new ArrayList<PlannedRange>();
    for (ContractCandidate candidate : candidates) {
      if (!candidate.root().equals(schedule.root())) continue;
      PlannedRange range = contractRange(candidate, schedule, actual);
      if (range != null) covered.add(range);
    }
    covered.sort(Comparator.comparing(PlannedRange::startInclusive));
    var merged = new ArrayList<PlannedRange>();
    for (PlannedRange range : covered) {
      if (!merged.isEmpty() && !range.startInclusive().isAfter(merged.getLast().endExclusive())) {
        PlannedRange previous = merged.removeLast();
        merged.add(
            new PlannedRange(
                previous.startInclusive(), max(previous.endExclusive(), range.endExclusive())));
      } else {
        merged.add(range);
      }
    }
    for (PlannedRange session : coverage(schedule, actual)) {
      boolean coveredByContract =
          merged.stream()
              .anyMatch(range ->
                  !range.startInclusive().isAfter(session.startInclusive())
                      && !range.endExclusive().isBefore(session.endExclusive()));
      if (!coveredByContract) {
        throw new AcquisitionException(
            MD_PLAN_INVALID, "Contracts for " + schedule.root() + " do not cover the window");
      }
    }
  }

  static int pageBudget(
      List<ContractCandidate> candidates,
      List<ScheduleDocument.Schedule> schedules,
      PlannedRange actual) {
    int attempts = 0;
    var byRoot =
        schedules.stream()
            .collect(Collectors.toMap(ScheduleDocument.Schedule::root, Function.identity()));
    for (ContractCandidate candidate : candidates) {
      var schedule = byRoot.get(candidate.root());
      if (schedule == null) throw unknown("No schedule for root " + candidate.root());
      PlannedRange contract = contractRange(candidate, schedule, actual);
      if (contract == null) continue;
      long minutes = 0;
      for (PlannedRange session : coverage(schedule, actual)) {
        PlannedRange eligible = intersection(contract, session);
        if (eligible != null) {
          minutes +=
              Duration.between(eligible.startInclusive(), eligible.endExclusive()).toMinutes();
        }
      }
      attempts = Math.addExact(attempts, Math.toIntExact(Math.ceilDiv(minutes, PAGE_ROWS)));
    }
    return attempts;
  }

  /** Attempt budget for the clipped fetch ranges a refresh actually issues. */
  static int budgetForRanges(Collection<List<PlannedRange>> ranges) {
    int attempts = BASE_ATTEMPTS;
    for (List<PlannedRange> perContract : ranges) {
      for (PlannedRange range : perContract) {
        long minutes = Duration.between(range.startInclusive(), range.endExclusive()).toMinutes();
        attempts = Math.addExact(attempts, Math.toIntExact(Math.ceilDiv(minutes, PAGE_ROWS)));
      }
    }
    return attempts;
  }

  static PlannedRange contractRange(
      ContractCandidate candidate, ScheduleDocument.Schedule schedule, PlannedRange window) {
    DateSpan dates = contractDates(candidate);
    return TradingDateBounds.span(schedule.sessions(), dates.first(), dates.last())
        .map(span -> intersection(window, span))
        .orElse(null);
  }

  static PlannedRange contractRange(
      ContractCandidate candidate, List<OpenSession> openSessions, PlannedRange window) {
    DateSpan dates = contractDates(candidate);
    var intervals = new ArrayList<PlannedRange>();
    for (OpenSession session : openSessions) {
      if (session.tradingDate().isBefore(dates.first())
          || session.tradingDate().isAfter(dates.last())) {
        continue;
      }
      intervals.add(session.range());
    }
    return TradingDateBounds.span(intervals).map(span -> intersection(window, span)).orElse(null);
  }

  static PlannedRange intersection(PlannedRange a, PlannedRange b) {
    Instant start = max(a.startInclusive(), b.startInclusive());
    Instant end = min(a.endExclusive(), b.endExclusive());
    return start.isBefore(end) ? new PlannedRange(start, end) : null;
  }

  private record DateSpan(LocalDate first, LocalDate last) {}

  private static DateSpan contractDates(ContractCandidate candidate) {
    var dates = candidate.tradeDates();
    if (dates == null || dates.isEmpty()) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Contract trade dates missing");
    }
    LocalDate first = dates.stream().min(LocalDate::compareTo).orElseThrow();
    LocalDate last = dates.stream().max(LocalDate::compareTo).orElseThrow();
    if (candidate.expiry() != null && last.isAfter(candidate.expiry())) {
      last = candidate.expiry();
    }
    return new DateSpan(first, last);
  }

  private static Set<Instant> common(
      List<ScheduleDocument.Schedule> schedules, Function<CalendarSession, Instant> boundary) {
    Set<Instant> common =
        schedules.getFirst().sessions().stream().map(boundary).collect(Collectors.toSet());
    for (int i = 1; i < schedules.size(); i++) {
      common.retainAll(
          schedules.get(i).sessions().stream().map(boundary).collect(Collectors.toSet()));
    }
    return common;
  }

  private static Instant max(Instant a, Instant b) {
    return a.isAfter(b) ? a : b;
  }

  private static Instant min(Instant a, Instant b) {
    return a.isBefore(b) ? a : b;
  }

  private static AcquisitionException unknown(String reason) {
    return new AcquisitionException(MD_SCHEDULE_UNKNOWN, reason);
  }
}
