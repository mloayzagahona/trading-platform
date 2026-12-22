package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.MinuteBar;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Maps observed bars to the frozen calendar's trading days and records label evidence. */
final class LabelReconciliation {
  private static final ZoneOffset UTC = ZoneOffset.UTC;
  private static final Comparator<SessionKey> SESSION_ORDER =
      Comparator.comparing(SessionKey::contractId).thenComparing(SessionKey::tradingDay);
  private static final Comparator<LabelKey> LABEL_ORDER =
      Comparator.comparing(LabelKey::contractId).thenComparing(LabelKey::vendorLabel);
  private static final Comparator<MismatchKey> MISMATCH_ORDER =
      Comparator.comparing(MismatchKey::contractId)
          .thenComparing(MismatchKey::tradingDay)
          .thenComparing(MismatchKey::vendorLabel);

  private LabelReconciliation() {}

  enum UnresolvedReason {
    NO_CALENDAR_SESSION,
    MULTIPLE_CALENDAR_SESSIONS
  }

  enum DiscrepancyType {
    VENDOR_LABEL_MISMATCH,
    VENDOR_LABEL_SPANS_MULTIPLE_UTC_DATES,
    VENDOR_LABEL_MULTIPLE_CALENDAR_SESSIONS,
    OBSERVED_BARS_BELOW_SCHEDULED
  }

  record Summary(
      int bars,
      int sessions,
      int matchedBars,
      int mismatchedBars,
      int unlabeledBars,
      int unresolvedBars,
      int discrepancies) {}

  record Interval(Instant open, Instant close) {}

  record SessionEvidence(
      String contractId,
      LocalDate tradingDay,
      List<Interval> calendarIntervals,
      long expectedScheduledMinutes,
      int observedBars,
      int unlabeledBars,
      List<LocalDate> vendorLabels,
      List<LocalDate> utcDates,
      Instant firstBarStart,
      Instant lastBarStart) {
    SessionEvidence {
      calendarIntervals = List.copyOf(calendarIntervals);
      vendorLabels = List.copyOf(vendorLabels);
      utcDates = List.copyOf(utcDates);
    }
  }

  sealed interface Discrepancy
      permits VendorLabelMismatch,
          VendorLabelSpansMultipleUtcDates,
          VendorLabelMultipleCalendarSessions,
          ObservedBarsBelowScheduled {
    DiscrepancyType type();

    String contractId();

    String sortKey();

    String disposition();
  }

  record VendorLabelMismatch(
      String contractId,
      LocalDate calendarTradingDay,
      LocalDate vendorLabel,
      int bars,
      Instant firstBarStart,
      Instant lastBarStart)
      implements Discrepancy {
    @Override
    public DiscrepancyType type() {
      return DiscrepancyType.VENDOR_LABEL_MISMATCH;
    }

    @Override
    public String sortKey() {
      return calendarTradingDay + "|" + vendorLabel;
    }

    @Override
    public String disposition() {
      return "CALENDAR_AUTHORITATIVE";
    }
  }

  record VendorLabelSpansMultipleUtcDates(
      String contractId,
      LocalDate vendorLabel,
      List<LocalDate> calendarTradingDays,
      int bars,
      List<LocalDate> utcDates,
      Instant firstBarStart,
      Instant lastBarStart)
      implements Discrepancy {
    VendorLabelSpansMultipleUtcDates {
      calendarTradingDays = List.copyOf(calendarTradingDays);
      utcDates = List.copyOf(utcDates);
    }

    @Override
    public DiscrepancyType type() {
      return DiscrepancyType.VENDOR_LABEL_SPANS_MULTIPLE_UTC_DATES;
    }

    @Override
    public String sortKey() {
      return vendorLabel.toString();
    }

    @Override
    public String disposition() {
      return "CALENDAR_AUTHORITATIVE";
    }
  }

  record VendorLabelMultipleCalendarSessions(
      String contractId,
      LocalDate vendorLabel,
      List<LocalDate> calendarTradingDays,
      int bars,
      Instant firstBarStart,
      Instant lastBarStart)
      implements Discrepancy {
    VendorLabelMultipleCalendarSessions {
      calendarTradingDays = List.copyOf(calendarTradingDays);
    }

    @Override
    public DiscrepancyType type() {
      return DiscrepancyType.VENDOR_LABEL_MULTIPLE_CALENDAR_SESSIONS;
    }

    @Override
    public String sortKey() {
      return vendorLabel.toString();
    }

    @Override
    public String disposition() {
      return "CALENDAR_AUTHORITATIVE";
    }
  }

  record ObservedBarsBelowScheduled(
      String contractId,
      LocalDate calendarTradingDay,
      long expectedScheduledMinutes,
      int observedBars,
      long missingMinutes)
      implements Discrepancy {
    @Override
    public DiscrepancyType type() {
      return DiscrepancyType.OBSERVED_BARS_BELOW_SCHEDULED;
    }

    @Override
    public String sortKey() {
      return calendarTradingDay.toString();
    }

    @Override
    public String disposition() {
      return "DEFERRED_TO_COVERAGE_CLASSIFICATION";
    }
  }

  record Unresolved(
      UnresolvedReason reason,
      String contractId,
      Instant barStart,
      LocalDate vendorSessionEndDate) {}

  record Result(
      boolean blocked,
      Summary summary,
      List<SessionEvidence> sessions,
      List<Discrepancy> discrepancies,
      List<Unresolved> unresolved) {
    Result {
      sessions = List.copyOf(sessions);
      discrepancies = List.copyOf(discrepancies);
      unresolved = List.copyOf(unresolved);
    }
  }

  private record SessionKey(String contractId, LocalDate tradingDay) {}

  private record LabelKey(String contractId, LocalDate vendorLabel) {}

  private record MismatchKey(String contractId, LocalDate tradingDay, LocalDate vendorLabel) {}

  private static final class SessionAccumulator {
    int observedBars;
    int unlabeledBars;
    final Set<LocalDate> vendorLabels = new TreeSet<>();
    final Set<LocalDate> utcDates = new TreeSet<>();
    Instant firstBarStart;
    Instant lastBarStart;

    void add(MinuteBar bar, LocalDate label) {
      observedBars++;
      if (label == null) unlabeledBars++;
      else vendorLabels.add(label);
      utcDates.add(bar.barStart().atOffset(UTC).toLocalDate());
      if (firstBarStart == null || bar.barStart().isBefore(firstBarStart)) {
        firstBarStart = bar.barStart();
      }
      if (lastBarStart == null || bar.barStart().isAfter(lastBarStart)) {
        lastBarStart = bar.barStart();
      }
    }
  }

  private static final class SpanAccumulator {
    int bars;
    Instant firstBarStart;
    Instant lastBarStart;

    void add(Instant barStart) {
      bars++;
      if (firstBarStart == null || barStart.isBefore(firstBarStart)) firstBarStart = barStart;
      if (lastBarStart == null || barStart.isAfter(lastBarStart)) lastBarStart = barStart;
    }
  }

  private static final class LabelGroupAccumulator {
    final SpanAccumulator bounds = new SpanAccumulator();
    final Set<LocalDate> utcDates = new TreeSet<>();
    final Set<LocalDate> calendarTradingDays = new TreeSet<>();
  }

  static Result reconcile(
      AcquisitionPlan plan, Map<String, MinuteBar> bars, Map<String, LocalDate> vendorLabels) {
    Map<String, List<OpenSession>> planSessions = new TreeMap<>();
    plan.candidates().stream()
        .sorted(Comparator.comparing(ContractCandidate::contractId))
        .forEach(candidate ->
            planSessions
                .computeIfAbsent(candidate.contractId(), ignored -> new ArrayList<>())
                .addAll(plan.sessionsFor(candidate)));

    Map<SessionKey, SessionAccumulator> sessions = new TreeMap<>(SESSION_ORDER);
    Map<LabelKey, LabelGroupAccumulator> labelGroups = new TreeMap<>(LABEL_ORDER);
    Map<MismatchKey, SpanAccumulator> mismatches = new TreeMap<>(MISMATCH_ORDER);
    var unresolved = new ArrayList<Unresolved>();
    int matched = 0;
    int mismatched = 0;
    int unlabeled = 0;

    var orderedBars =
        bars.values().stream()
            .sorted(Comparator.comparing(MinuteBar::barStart).thenComparing(MinuteBar::contractId))
            .toList();
    for (MinuteBar bar : orderedBars) {
      LocalDate label = vendorLabels.get(RangeFetchLoop.key(bar));
      List<OpenSession> candidateSessions = planSessions.getOrDefault(bar.contractId(), List.of());
      var tradingDays = new TreeSet<LocalDate>();
      for (OpenSession session : candidateSessions) {
        var range = session.range();
        if (!bar.barStart().isBefore(range.startInclusive())
            && bar.barStart().isBefore(range.endExclusive())) {
          tradingDays.add(session.tradingDate());
        }
      }
      if (tradingDays.isEmpty()) {
        unresolved.add(
            new Unresolved(
                UnresolvedReason.NO_CALENDAR_SESSION, bar.contractId(), bar.barStart(), label));
        continue;
      }
      if (tradingDays.size() > 1) {
        unresolved.add(
            new Unresolved(
                UnresolvedReason.MULTIPLE_CALENDAR_SESSIONS,
                bar.contractId(),
                bar.barStart(),
                label));
        continue;
      }
      LocalDate tradingDay = tradingDays.getFirst();
      var sessionKey = new SessionKey(bar.contractId(), tradingDay);
      sessions.computeIfAbsent(sessionKey, ignored -> new SessionAccumulator()).add(bar, label);
      if (label == null) {
        unlabeled++;
        continue;
      }
      var labelKey = new LabelKey(bar.contractId(), label);
      var labelGroup =
          labelGroups.computeIfAbsent(labelKey, ignored -> new LabelGroupAccumulator());
      labelGroup.bounds.add(bar.barStart());
      labelGroup.utcDates.add(bar.barStart().atOffset(UTC).toLocalDate());
      labelGroup.calendarTradingDays.add(tradingDay);
      if (label.equals(tradingDay)) {
        matched++;
      } else {
        mismatched++;
        mismatches
            .computeIfAbsent(
                new MismatchKey(bar.contractId(), tradingDay, label),
                ignored -> new SpanAccumulator())
            .add(bar.barStart());
      }
    }

    var evidence = new ArrayList<SessionEvidence>();
    for (Map.Entry<SessionKey, SessionAccumulator> entry : sessions.entrySet()) {
      SessionKey key = entry.getKey();
      SessionAccumulator accumulator = entry.getValue();
      List<Interval> intervals =
          intervalsFor(planSessions.getOrDefault(key.contractId(), List.of()), key.tradingDay());
      long expected =
          intervals.stream()
              .mapToLong(
                  interval -> Duration.between(interval.open(), interval.close()).toMinutes())
              .sum();
      evidence.add(
          new SessionEvidence(
              key.contractId(),
              key.tradingDay(),
              intervals,
              expected,
              accumulator.observedBars,
              accumulator.unlabeledBars,
              List.copyOf(accumulator.vendorLabels),
              List.copyOf(accumulator.utcDates),
              accumulator.firstBarStart,
              accumulator.lastBarStart));
    }

    var discrepancies = new ArrayList<Discrepancy>();
    mismatches.forEach((key, accumulator) ->
        discrepancies.add(
            new VendorLabelMismatch(
                key.contractId(),
                key.tradingDay(),
                key.vendorLabel(),
                accumulator.bars,
                accumulator.firstBarStart,
                accumulator.lastBarStart)));
    labelGroups.forEach((key, accumulator) -> {
      if (accumulator.utcDates.size() > 1) {
        discrepancies.add(
            new VendorLabelSpansMultipleUtcDates(
                key.contractId(),
                key.vendorLabel(),
                List.copyOf(accumulator.calendarTradingDays),
                accumulator.bounds.bars,
                List.copyOf(accumulator.utcDates),
                accumulator.bounds.firstBarStart,
                accumulator.bounds.lastBarStart));
      }
      if (accumulator.calendarTradingDays.size() > 1) {
        discrepancies.add(
            new VendorLabelMultipleCalendarSessions(
                key.contractId(),
                key.vendorLabel(),
                List.copyOf(accumulator.calendarTradingDays),
                accumulator.bounds.bars,
                accumulator.bounds.firstBarStart,
                accumulator.bounds.lastBarStart));
      }
    });
    for (SessionEvidence session : evidence) {
      if (session.observedBars() < session.expectedScheduledMinutes()) {
        discrepancies.add(
            new ObservedBarsBelowScheduled(
                session.contractId(),
                session.tradingDay(),
                session.expectedScheduledMinutes(),
                session.observedBars(),
                session.expectedScheduledMinutes() - session.observedBars()));
      }
    }
    discrepancies.sort(
        Comparator.comparing((Discrepancy discrepancy) -> discrepancy.type().name())
            .thenComparing(Discrepancy::contractId)
            .thenComparing(Discrepancy::sortKey));
    unresolved.sort(
        Comparator.comparing(Unresolved::barStart).thenComparing(Unresolved::contractId));

    var summary =
        new Summary(
            bars.size(),
            evidence.size(),
            matched,
            mismatched,
            unlabeled,
            unresolved.size(),
            discrepancies.size());
    return new Result(!unresolved.isEmpty(), summary, evidence, discrepancies, unresolved);
  }

  private static List<Interval> intervalsFor(List<OpenSession> sessions, LocalDate tradingDay) {
    var matching = new LinkedHashSet<OpenSession>();
    for (OpenSession session : sessions) {
      if (session.tradingDate().equals(tradingDay)) matching.add(session);
    }
    return matching.stream()
        .map(session ->
            new Interval(session.range().startInclusive(), session.range().endExclusive()))
        .toList();
  }
}
