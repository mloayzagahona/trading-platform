package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_PLAN_INVALID;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_SCHEDULE_UNKNOWN;
import static com.melg.trading.marketdata.acquisition.AcquisitionPlanner.array;
import static com.melg.trading.marketdata.acquisition.AcquisitionPlanner.text;
import static java.time.ZoneOffset.UTC;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;

final class ScheduleRules {
  record Schedule(String root, String version, String hash, Set<PlannedRange> sessions) {}

  private ScheduleRules() {}

  static Schedule parse(String root, JsonNode response) {
    for (JsonNode product : array(response, "products", MD_SCHEDULE_UNKNOWN)) {
      if (!root.equals(text(product, "root", MD_SCHEDULE_UNKNOWN))) {
        continue;
      }
      var sessions = new HashSet<PlannedRange>();
      for (JsonNode session : array(product, "sessions", MD_SCHEDULE_UNKNOWN)) {
        try {
          if (!"OPEN".equals(text(session, "status", MD_SCHEDULE_UNKNOWN))) {
            throw unknown("Unknown session status");
          }
          sessions.add(
              new PlannedRange(
                  Instant.parse(text(session, "start", MD_SCHEDULE_UNKNOWN)),
                  Instant.parse(text(session, "end", MD_SCHEDULE_UNKNOWN))));
        } catch (DateTimeException | IllegalArgumentException e) {
          throw unknown("Invalid session interval");
        }
      }
      return new Schedule(
          root,
          text(response, "version", MD_SCHEDULE_UNKNOWN),
          text(response, "hash", MD_SCHEDULE_UNKNOWN),
          sessions);
    }
    throw unknown("Product schedule missing");
  }

  static PlannedRange window(List<Schedule> schedules, Instant searchStart, Instant cutoff) {
    var identity = schedules.getFirst();
    for (Schedule schedule : schedules) {
      if (!schedule.version().equals(identity.version())
          || !schedule.hash().equals(identity.hash())) {
        throw unknown("Schedule identities differ");
      }
    }
    Instant end =
        common(schedules, PlannedRange::endExclusive).stream()
            .filter(close -> !close.isAfter(cutoff))
            .max(Comparator.naturalOrder())
            .orElseThrow(
                () -> new AcquisitionException(MD_PLAN_INVALID, "No common eligible close"));
    Instant start =
        common(schedules, PlannedRange::startInclusive).stream()
            .filter(open ->
                !open.isBefore(searchStart)
                    && !open.atOffset(UTC).plusMonths(2).toInstant().isAfter(end))
            .min(Comparator.naturalOrder())
            .orElseThrow(() ->
                new AcquisitionException(MD_PLAN_INVALID, "No common opening spanning two months"));
    var actual = new PlannedRange(start, end);
    var expected = coverage(identity, actual);
    for (int i = 1; i < schedules.size(); i++) {
      if (!coverage(schedules.get(i), actual).equals(expected)) {
        throw unknown("A product is missing peer-declared coverage in the frozen window");
      }
    }
    return actual;
  }

  static List<PlannedRange> coverage(Schedule schedule, PlannedRange actual) {
    var merged = new ArrayList<PlannedRange>();
    var ordered =
        schedule.sessions().stream()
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

  static int budget(
      List<ContractCandidate> candidates, List<Schedule> schedules, PlannedRange actual) {
    int attempts = 5;
    var intervals = coverage(schedules.getFirst(), actual);
    for (ContractCandidate candidate : candidates) {
      PlannedRange contract = contractRange(candidate, actual);
      if (contract == null) continue;
      long minutes = 0;
      for (PlannedRange session : intervals) {
        PlannedRange eligible = intersection(contract, session);
        if (eligible != null) {
          minutes +=
              Duration.between(eligible.startInclusive(), eligible.endExclusive()).toMinutes();
        }
      }
      attempts = Math.addExact(attempts, Math.toIntExact(Math.ceilDiv(minutes, 50_000L)));
    }
    return attempts;
  }

  static PlannedRange contractRange(ContractCandidate candidate, PlannedRange window) {
    var dates = candidate.tradeDates();
    if (dates.isEmpty())
      throw new AcquisitionException(MD_PLAN_INVALID, "Contract trade dates missing");
    Instant start =
        dates.stream().min(LocalDate::compareTo).orElseThrow().atStartOfDay(UTC).toInstant();
    Instant end =
        dates.stream()
            .max(LocalDate::compareTo)
            .orElseThrow()
            .plusDays(1)
            .atStartOfDay(UTC)
            .toInstant();
    return intersection(window, new PlannedRange(start, end));
  }

  static PlannedRange intersection(PlannedRange a, PlannedRange b) {
    Instant start = max(a.startInclusive(), b.startInclusive());
    Instant end = min(a.endExclusive(), b.endExclusive());
    return start.isBefore(end) ? new PlannedRange(start, end) : null;
  }

  private static Set<Instant> common(
      List<Schedule> schedules, Function<PlannedRange, Instant> boundary) {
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
