package com.melg.trading.core.marketdata;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Immutable, frozen acquisition plan: window, warmup, dated candidates, budget. */
public record AcquisitionPlan(
    String planId,
    Instant asOf,
    Instant windowStart,
    Instant windowEnd,
    Duration warmup,
    PlannedRange requestedCoverage,
    PlannedRange actualCoverage,
    List<ContractCandidate> candidates,
    String scheduleVersion,
    String scheduleHash,
    int attemptBudget,
    String requestFingerprint,
    String source,
    String account,
    List<OpenSession> openSessions,
    int planningAttempts,
    Map<String, List<OpenSession>> productSessions,
    String rightsReference) {

  public AcquisitionPlan(
      String planId,
      Instant asOf,
      Instant windowStart,
      Instant windowEnd,
      Duration warmup,
      PlannedRange requestedCoverage,
      PlannedRange actualCoverage,
      List<ContractCandidate> candidates,
      String scheduleVersion,
      String scheduleHash,
      int attemptBudget,
      String requestFingerprint,
      String source,
      String account,
      List<OpenSession> openSessions,
      int planningAttempts,
      String rightsReference) {
    this(
        planId,
        asOf,
        windowStart,
        windowEnd,
        warmup,
        requestedCoverage,
        actualCoverage,
        candidates,
        scheduleVersion,
        scheduleHash,
        attemptBudget,
        requestFingerprint,
        source,
        account,
        openSessions,
        planningAttempts,
        Map.of(),
        rightsReference);
  }

  /** One trading-date-bearing open session interval frozen in the plan. */
  public record OpenSession(LocalDate tradingDate, PlannedRange range) {
    public OpenSession {
      Objects.requireNonNull(tradingDate, "tradingDate");
      requirePresent(range, "range");
    }
  }

  public AcquisitionPlan {
    requireNonBlank(planId, "planId");
    Objects.requireNonNull(asOf, "asOf");
    Objects.requireNonNull(windowStart, "windowStart");
    Objects.requireNonNull(windowEnd, "windowEnd");
    requirePresent(warmup, "warmup");
    if (!windowStart.isBefore(windowEnd)) {
      throw new IllegalArgumentException("window must have positive duration");
    }
    if (warmup.isNegative()) {
      throw new IllegalArgumentException("warmup must not be negative");
    }
    requirePresent(requestedCoverage, "requestedCoverage");
    requirePresent(actualCoverage, "actualCoverage");
    requirePresent(candidates, "candidates");
    if (candidates.isEmpty()) {
      throw new IllegalArgumentException("candidates must not be empty");
    }
    if (planningAttempts < 0 || attemptBudget < planningAttempts) {
      throw new IllegalArgumentException("attempt budget must include the planning attempts");
    }
    Objects.requireNonNull(scheduleVersion, "scheduleVersion");
    Objects.requireNonNull(scheduleHash, "scheduleHash");
    requireNonBlank(requestFingerprint, "requestFingerprint");
    requireNonBlank(source, "source");
    requireNonBlank(account, "account");
    requireNonBlank(rightsReference, "rightsReference");
    candidates = List.copyOf(candidates);
    openSessions = validatedSessions(openSessions, windowStart, windowEnd);
    productSessions =
        productSessions.entrySet().stream()
            .collect(
                Collectors.toUnmodifiableMap(
                    Map.Entry::getKey,
                    entry -> validatedSessions(entry.getValue(), windowStart, windowEnd)));
    if (!productSessions.isEmpty()) {
      for (ContractCandidate candidate : candidates) {
        if (!productSessions.containsKey(candidate.root())) {
          throw new IllegalArgumentException("missing sessions for a candidate product");
        }
      }
    }
  }

  public List<OpenSession> sessionsFor(ContractCandidate candidate) {
    return productSessions.getOrDefault(candidate.root(), openSessions);
  }

  private static List<OpenSession> validatedSessions(
      List<OpenSession> openSessions, Instant windowStart, Instant windowEnd) {
    var sessions = List.copyOf(openSessions);
    Instant previousEnd = windowStart;
    for (OpenSession session : sessions) {
      PlannedRange range = session.range();
      if (range.startInclusive().isBefore(previousEnd) || range.endExclusive().isAfter(windowEnd)) {
        throw new IllegalArgumentException(
            "open sessions must be ordered within the frozen window");
      }
      previousEnd = range.endExclusive();
    }
    if (sessions.isEmpty()) {
      throw new IllegalArgumentException("open sessions must not be empty");
    }
    return sessions;
  }

  /** Dated outright contract candidate retained by the frozen plan. */
  public record ContractCandidate(
      String root,
      String venue,
      String contractId,
      String ticker,
      LocalDate expiry,
      BigDecimal tickSize,
      List<LocalDate> tradeDates,
      String currency,
      BigDecimal multiplier) {

    public ContractCandidate(
        String root,
        String venue,
        String contractId,
        String ticker,
        LocalDate expiry,
        BigDecimal tickSize,
        List<LocalDate> tradeDates) {
      this(root, venue, contractId, ticker, expiry, tickSize, tradeDates, null, null);
    }

    public ContractCandidate {
      tradeDates = List.copyOf(tradeDates);
      if ((currency == null) != (multiplier == null)
          || (currency != null && (currency.isBlank() || multiplier.signum() <= 0))) {
        throw new IllegalArgumentException(
            "currency and positive multiplier must be supplied together");
      }
    }
  }

  private static void requireNonBlank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }

  private static <T> void requirePresent(T value, String name) {
    if (value == null) {
      throw new IllegalArgumentException(name + " must not be null");
    }
  }
}
