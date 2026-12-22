package com.melg.trading.backtesting.warmup;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Structural readiness at the first evaluation session open, not a detector or trade decision. */
public record WarmupReport(
    String contractId,
    String profileId,
    String profileVersion,
    String calendarVersion,
    String calendarDigest,
    LocalDate initialWarmupStart,
    LocalDate selectedWarmupStart,
    Optional<Instant> selectedWarmupOpen,
    LocalDate evaluationStartDate,
    Instant evaluationBoundary,
    Status status,
    int extendedSessions,
    List<Dependency> dependencies,
    List<String> limitations) {
  public WarmupReport {
    Objects.requireNonNull(contractId, "contractId");
    Objects.requireNonNull(profileId, "profileId");
    Objects.requireNonNull(profileVersion, "profileVersion");
    Objects.requireNonNull(calendarVersion, "calendarVersion");
    Objects.requireNonNull(calendarDigest, "calendarDigest");
    Objects.requireNonNull(initialWarmupStart, "initialWarmupStart");
    Objects.requireNonNull(selectedWarmupStart, "selectedWarmupStart");
    Objects.requireNonNull(selectedWarmupOpen, "selectedWarmupOpen");
    Objects.requireNonNull(evaluationStartDate, "evaluationStartDate");
    Objects.requireNonNull(evaluationBoundary, "evaluationBoundary");
    Objects.requireNonNull(status, "status");
    dependencies = List.copyOf(dependencies);
    limitations = List.copyOf(limitations);
    if (extendedSessions < 0
        || (extendedSessions > 0) != selectedWarmupStart.isBefore(initialWarmupStart)
        || !initialWarmupStart.isBefore(evaluationStartDate)
        || !selectedWarmupStart.isBefore(evaluationStartDate)
        || selectedWarmupOpen.filter(open -> !open.isBefore(evaluationBoundary)).isPresent()
        || (selectedWarmupOpen.isEmpty() && !selectedWarmupStart.equals(initialWarmupStart))) {
      throw new IllegalArgumentException("inconsistent warmup window");
    }
    if (dependencies.isEmpty()
        || (status == Status.READY) != dependencies.stream().allMatch(Dependency::ready)) {
      throw new IllegalArgumentException("status must agree with dependency readiness");
    }
  }

  public enum Status {
    READY,
    NOT_READY
  }

  public record Dependency(
      String name,
      String timeframe,
      long requiredBars,
      long scheduledBars,
      long verifiedBars,
      boolean ready,
      String reason) {
    public Dependency {
      Objects.requireNonNull(name, "name");
      Objects.requireNonNull(timeframe, "timeframe");
      Objects.requireNonNull(reason, "reason");
      if (requiredBars < 0
          || verifiedBars < 0
          || verifiedBars > scheduledBars
          || ready != (verifiedBars >= requiredBars)) {
        throw new IllegalArgumentException("inconsistent warmup dependency counts");
      }
    }
  }
}
