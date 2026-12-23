package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Strict coverage classification over frozen metadata and bars. */
public final class MinuteCoverage {
  private MinuteCoverage() {}

  /** Caller-supplied session span; spans must tile the declared windows without overlap. */
  public record SessionSpan(
      String contractId, LocalDate tradingDay, Instant startInclusive, Instant endExclusive) {}

  public record SessionCoverage(
      LocalDate tradingDay,
      String contractId,
      long expectedMinutes,
      long observedMinutes,
      long scheduledClosureMinutes,
      long documentedHaltMinutes,
      long verifiedNoTradeMinutes,
      long unknownGapMinutes,
      List<UnknownRange> unknownRanges) {}

  public record UnknownRange(Instant startInclusive, Instant endExclusive) {}

  public static CoverageAssessment assess(
      MarketDataMetadata metadata, java.util.stream.Stream<MinuteBar> bars) {
    Objects.requireNonNull(metadata, "metadata");
    Objects.requireNonNull(bars, "bars");
    var evidenceByContract = evidenceByContract(metadata);
    var observedKeys = observedKeys(bars);

    Counters counters = new Counters();
    for (MarketDataMetadata.CoverageWindow window : metadata.windows()) {
      Instant minute = window.start().truncatedTo(ChronoUnit.MINUTES);
      var evidence = evidenceByContract.getOrDefault(window.contractId(), Map.of());
      var observedMinutes = observedKeys.getOrDefault(window.contractId(), Set.of());
      while (minute.isBefore(window.end())) {
        counters.add(
            classify(evidence.get(minute), observedMinutes.contains(minute.getEpochSecond())));
        minute = minute.plusSeconds(60);
      }
    }
    return new CoverageAssessment(
        counters.expected,
        counters.observed,
        counters.verifiedNoTrade,
        counters.closure,
        counters.unknown,
        counters.halt);
  }

  /** Classifies each session with the same per-minute rules as {@link #assess}. */
  public static List<SessionCoverage> assessBySession(
      MarketDataMetadata metadata,
      java.util.stream.Stream<MinuteBar> bars,
      List<SessionSpan> sessions) {
    Objects.requireNonNull(metadata, "metadata");
    Objects.requireNonNull(bars, "bars");
    Objects.requireNonNull(sessions, "sessions");
    var evidenceByContract = evidenceByContract(metadata);
    var observedKeys = observedKeys(bars);

    List<SessionCoverage> result = new ArrayList<>();
    for (SessionSpan session : sessions) {
      Counters counters = new Counters();
      List<UnknownRange> unknownRanges = new ArrayList<>();
      Instant unknownRunStart = null;
      Instant minute = session.startInclusive().truncatedTo(ChronoUnit.MINUTES);
      var evidence = evidenceByContract.getOrDefault(session.contractId(), Map.of());
      var observedMinutes = observedKeys.getOrDefault(session.contractId(), Set.of());
      while (minute.isBefore(session.endExclusive())) {
        MinuteClass minuteClass =
            classify(evidence.get(minute), observedMinutes.contains(minute.getEpochSecond()));
        counters.add(minuteClass);
        if (minuteClass == MinuteClass.UNKNOWN) {
          if (unknownRunStart == null) {
            unknownRunStart = minute;
          }
        } else if (unknownRunStart != null) {
          unknownRanges.add(new UnknownRange(unknownRunStart, minute));
          unknownRunStart = null;
        }
        minute = minute.plusSeconds(60);
      }
      if (unknownRunStart != null) {
        unknownRanges.add(new UnknownRange(unknownRunStart, minute));
      }
      result.add(
          new SessionCoverage(
              session.tradingDay(),
              session.contractId(),
              counters.expected,
              counters.observed,
              counters.closure,
              counters.halt,
              counters.verifiedNoTrade,
              counters.unknown,
              List.copyOf(unknownRanges)));
    }
    return List.copyOf(result);
  }

  private static Map<String, Map<Instant, MarketDataMetadata.NoTradeEvidence.Kind>>
      evidenceByContract(MarketDataMetadata metadata) {
    Map<String, Map<Instant, MarketDataMetadata.NoTradeEvidence.Kind>> byContract = new HashMap<>();
    for (var evidence : metadata.noTradeEvidence()) {
      byContract
          .computeIfAbsent(evidence.contractId(), unused -> new HashMap<>())
          .putIfAbsent(evidence.minuteStart(), evidence.kind());
    }
    return byContract;
  }

  private static Map<String, Set<Long>> observedKeys(java.util.stream.Stream<MinuteBar> bars) {
    Map<String, Set<Long>> observed = new HashMap<>();
    bars.sequential()
        .forEach(bar ->
            observed
                .computeIfAbsent(bar.contractId(), unused -> new HashSet<>())
                .add(bar.barStart().getEpochSecond()));
    return observed;
  }

  private enum MinuteClass {
    OBSERVED,
    VERIFIED_NO_TRADE,
    SCHEDULED_CLOSURE,
    DOCUMENTED_HALT,
    UNKNOWN
  }

  private static MinuteClass classify(
      MarketDataMetadata.NoTradeEvidence.Kind kind, boolean observedThisMinute) {
    if (kind == MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE) {
      return observedThisMinute ? MinuteClass.UNKNOWN : MinuteClass.SCHEDULED_CLOSURE;
    }
    if (kind == MarketDataMetadata.NoTradeEvidence.Kind.DOCUMENTED_HALT) {
      return observedThisMinute ? MinuteClass.UNKNOWN : MinuteClass.DOCUMENTED_HALT;
    }
    if (kind == MarketDataMetadata.NoTradeEvidence.Kind.NO_TRADE) {
      return MinuteClass.VERIFIED_NO_TRADE;
    }
    return observedThisMinute ? MinuteClass.OBSERVED : MinuteClass.UNKNOWN;
  }

  /** Shared per-minute tallies so the global and per-session walks count identically. */
  private static final class Counters {
    private long expected;
    private long observed;
    private long verifiedNoTrade;
    private long closure;
    private long halt;
    private long unknown;

    private void add(MinuteClass minuteClass) {
      expected++;
      switch (minuteClass) {
        case OBSERVED -> observed++;
        case VERIFIED_NO_TRADE -> verifiedNoTrade++;
        case SCHEDULED_CLOSURE -> closure++;
        case DOCUMENTED_HALT -> halt++;
        case UNKNOWN -> unknown++;
      }
    }
  }
}
