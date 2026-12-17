package com.melg.trading.analysis.ttfm;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.core.strategy.TtfmCapabilities;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Causal TTFM 2027 evidence detectors exposed through the P2 analysis provider SPI. The provider
 * emits match-only numeric readiness and additive typed {@link EvidenceResult} records for bias,
 * wick, protected-swing context, CISD, alignment, and objectives.
 */
public final class TtfmDetectorProvider implements AnalysisProviderFactory {
  public static final String PROVIDER_ID = "ttfm-detectors";
  private static final AnalysisProviderDescriptor DESCRIPTOR =
      new AnalysisProviderDescriptor(
          PROVIDER_ID,
          "1",
          AnalysisApi.CURRENT,
          java.util.Set.copyOf(TtfmCapabilities.ALL),
          java.util.Set.of());
  private final TradingSessionCalendar calendar;

  public TtfmDetectorProvider(TradingSessionCalendar calendar) {
    this.calendar = Objects.requireNonNull(calendar, "calendar");
  }

  @Override
  public AnalysisProviderDescriptor descriptor() {
    return DESCRIPTOR;
  }

  @Override
  public AnalysisInstance createInstance() {
    return new DetectorInstance(calendar);
  }

  /** Detection state for one replay run. */
  static final class DetectorInstance implements AnalysisInstance {
    private final TradingSessionCalendar calendar;
    private final List<CandleBar> m1Bars = new ArrayList<>();
    private final List<CandleBar> m15Bars = new ArrayList<>();
    private final List<CandleBar> h1Bars = new ArrayList<>();
    private final List<CandleBar> h4Bars = new ArrayList<>();
    private final List<CandleBar> dailyBars = new ArrayList<>();
    private final List<M15Pivot> m15Pivots = new ArrayList<>();
    private final List<Gap> m15Gaps = new ArrayList<>();
    private final List<Gap> h4Gaps = new ArrayList<>();
    private final List<H4Pivot> h4Pivots = new ArrayList<>();
    private final List<Objective> objectives = new ArrayList<>();
    private final List<EvidenceResult> lastEvidence = new ArrayList<>();

    private ActiveBias activeBias;
    private ContextCandidate candidate;
    private EvidenceResult activeWick;
    private BigDecimal wickExtreme;
    private String wickGeneration;
    private int wickGenerationCounter;
    private int wickInvalidations;
    private boolean wickConfirmed;
    private BigDecimal sessionOpen;
    private BigDecimal runningExtreme;
    private Instant currentSessionStart;
    private Instant currentSessionEnd;
    private Instant previousM1Close;
    private EvidenceResult activeContext;
    private EvidenceResult activeCisd;
    private EvidenceResult activeAlignment;

    DetectorInstance(TradingSessionCalendar calendar) {
      this.calendar = calendar;
    }

    @Override
    public List<AnalysisResult> onSnapshot(
        MarketSnapshot snapshot, Map<CapabilityId, AnalysisResult> upstreamResults) {
      processSnapshot(snapshot);
      var results = new ArrayList<AnalysisResult>();
      for (CapabilityId capability : TtfmCapabilities.ALL) {
        boolean ready =
            lastEvidence.stream().anyMatch(item -> item.capabilityId().equals(capability));
        results.add(
            ready
                ? AnalysisResult.ready(
                    capability, snapshot.watermark(), BigDecimal.ONE, snapshot.publishedAt())
                : AnalysisResult.notReady(
                    capability, snapshot.watermark(), snapshot.publishedAt()));
      }
      return List.copyOf(results);
    }

    @Override
    public List<EvidenceResult> evidenceOnSnapshot(
        MarketSnapshot snapshot, Map<CapabilityId, AnalysisResult> upstreamResults) {
      if (!lastEvidence.isEmpty()
          && !lastEvidence.getFirst().watermark().equals(snapshot.watermark())) {
        processSnapshot(snapshot);
      }
      return lastEvidence.stream()
          .filter(item -> item.watermark().equals(snapshot.watermark()))
          .toList();
    }

    private void processSnapshot(MarketSnapshot snapshot) {
      lastEvidence.clear();
      List<CandleBar> entries = new ArrayList<>();
      for (var entry : snapshot.entries()) {
        entries.add(entry.bar());
      }
      entries.sort(
          Comparator.comparing(CandleBar::end).thenComparingInt(bar -> order(bar.timeframe())));
      for (CandleBar bar : entries) {
        switch (bar.timeframe()) {
          case MINUTE_1 -> onMinute(bar);
          case MINUTE_15 -> {
            if (!bar.truncated()) {
              onM15(bar);
            }
          }
          case HOUR_1 -> {
            if (!bar.truncated()) {
              onH1(bar);
            }
          }
          case HOUR_4 -> {
            if (!bar.truncated()) {
              onH4(bar);
            }
          }
          case DAY_1 -> {
            if (!bar.truncated()) {
              onDaily(bar);
            }
          }
          default -> {}
        }
      }
      publishEvidence(snapshot.watermark());
    }

    private static int order(Timeframe timeframe) {
      return switch (timeframe) {
        case MINUTE_1 -> 0;
        case MINUTE_5 -> 1;
        case MINUTE_15 -> 2;
        case HOUR_1 -> 3;
        case HOUR_4 -> 4;
        case DAY_1 -> 5;
      };
    }

    // ---------------------------------------------------------------- M1 / session / wick

    private void onMinute(CandleBar bar) {
      m1Bars.add(bar);
      if (previousM1Close == null || !bar.start().equals(previousM1Close)) {
        // A gap between consecutive minutes marks a new scheduled session.
        if (bar.start().isAfter(previousM1Close == null ? Instant.MIN : previousM1Close)) {
          startSession(bar);
        }
      } else if (sessionOpen == null) {
        startSession(bar);
      }
      previousM1Close = bar.end();
      if (sessionOpen == null) {
        startSession(bar);
      }
      if (activeBias != null && sessionOpen != null && inTargetSession(bar.end())) {
        if (activeWick == null && !wickBlocked()) {
          if (activeBias.direction == Direction.LONG) {
            runningExtreme = runningExtreme == null ? bar.low() : runningExtreme.min(bar.low());
          } else {
            runningExtreme = runningExtreme == null ? bar.high() : runningExtreme.max(bar.high());
          }
        }
      }
      if (activeWick != null) {
        boolean breached =
            activeBias.direction == Direction.LONG
                ? bar.low().compareTo(wickExtreme) < 0
                : bar.high().compareTo(wickExtreme) > 0;
        if (breached) {
          wickInvalidations++;
          activeWick = null;
          wickConfirmed = false;
          activeAlignment = null;
          if (activeBias != null) {
            if (activeBias.direction == Direction.LONG) {
              runningExtreme = bar.low();
            } else {
              runningExtreme = bar.high();
            }
          }
        }
        // But if this M1 bar belongs to the same snapshot as the first confirmation we avoid
        // checking a breach against a bar that closed before confirmation time.
        if (activeWick != null && bar.end().isAfter(activeWick.availableAt())) {
          // breach check above already applied
        }
      }
      // Objective consumption from every M1 bar at or after availability (touch includes equality).
      if (activeBias != null && inTargetSession(bar.end())) {
        objectives.forEach(objective -> {
          if (!objective.consumed && !objective.availableAt.isAfter(bar.end())) {
            if (objective.direction == Direction.LONG
                && bar.high().compareTo(objective.price) >= 0) {
              objective.consumed = true;
            } else if (objective.direction == Direction.SHORT
                && bar.low().compareTo(objective.price) <= 0) {
              objective.consumed = true;
            }
          }
        });
      }
    }

    private boolean wickBlocked() {
      return wickInvalidations >= 2;
    }

    private void startSession(CandleBar bar) {
      Optional<TradingSessionCalendar.SessionWindow> window = calendar.sessionFor(bar.start());
      currentSessionStart =
          window.map(TradingSessionCalendar.SessionWindow::start).orElse(bar.start());
      currentSessionEnd = window.map(TradingSessionCalendar.SessionWindow::end).orElse(null);
      sessionOpen = bar.open();
      runningExtreme =
          activeBias != null && inTargetSession(bar.end())
              ? (activeBias.direction == Direction.LONG ? bar.low() : bar.high())
              : null;
      if (activeBias == null || !inTargetSession(bar.end())) {
        activeWick = null;
        wickConfirmed = false;
        activeContext = null;
        activeCisd = null;
        activeAlignment = null;
      }
    }

    private boolean inTargetSession(Instant instant) {
      return activeBias != null
          && !instant.isBefore(activeBias.targetSessionStart)
          && instant.isBefore(activeBias.targetSessionEnd);
    }

    // ---------------------------------------------------------------- H1 EQ invalidation

    private void onH1(CandleBar bar) {
      h1Bars.add(bar);
      if (activeBias == null || !inTargetSession(bar.end())) {
        return;
      }
      boolean voided =
          activeBias.direction == Direction.LONG
              ? bar.close().compareTo(activeBias.eq) < 0
              : bar.close().compareTo(activeBias.eq) > 0;
      if (voided) {
        activeBias = null;
        activeWick = null;
        wickConfirmed = false;
        activeContext = null;
        activeCisd = null;
        activeAlignment = null;
        candidate = null;
      }
    }

    // ---------------------------------------------------------------- Daily bias

    private void onDaily(CandleBar bar) {
      dailyBars.add(bar);
      Optional<ActiveBias> bias = evaluateDailyBias(bar);
      // A daily close ends the prior target session and starts a new bias window.
      activeBias = bias.orElse(null);
      activeWick = null;
      wickConfirmed = false;
      activeContext = null;
      activeCisd = null;
      activeAlignment = null;
      candidate = null;
      wickInvalidations = 0;
      registeredPreviousSessionObjective(bar);
    }

    private void registeredPreviousSessionObjective(CandleBar dailyBar) {
      // The just-completed session becomes the previous session for the next target session.
      objectives.removeIf(objective -> objective.kind.equals("PREVIOUS_SESSION"));
      Instant validUntil =
          activeBias == null
              ? dailyBar.end().plus(Duration.ofDays(2))
              : activeBias.targetSessionEnd;
      if (dailyBar.close().compareTo(dailyBar.high()) < 0) {
        objectives.add(
            new Objective(
                "objective:prev-high:" + dailyBar.end(),
                Direction.LONG,
                dailyBar.high(),
                dailyBar.end(),
                validUntil,
                "PREVIOUS_SESSION",
                List.of(dailyBar),
                false));
      }
      if (dailyBar.close().compareTo(dailyBar.low()) > 0) {
        objectives.add(
            new Objective(
                "objective:prev-low:" + dailyBar.end(),
                Direction.SHORT,
                dailyBar.low(),
                dailyBar.end(),
                validUntil,
                "PREVIOUS_SESSION",
                List.of(dailyBar),
                false));
      }
    }

    private Optional<ActiveBias> evaluateDailyBias(CandleBar latest) {
      int n = dailyBars.size();
      if (n < 2) {
        return Optional.empty();
      }
      // Only contiguous eligible daily bars form patterns; in the synthetic feed every session has
      // one daily bar. Determine C2/C3 on the last two/three bars.
      List<Direction> directions = new ArrayList<>();
      String type = null;
      int formationStartIndex = n - 2;
      CandleBar c1 = dailyBars.get(n - 2);
      boolean c2Long =
          latest.low().compareTo(c1.low()) < 0 && latest.close().compareTo(c1.low()) > 0;
      boolean c2Short =
          latest.high().compareTo(c1.high()) > 0 && latest.close().compareTo(c1.high()) < 0;
      boolean c3Long = false;
      boolean c3Short = false;
      if (n >= 3) {
        CandleBar c1c = dailyBars.get(n - 3);
        CandleBar c2 = dailyBars.get(n - 2);
        c3Long =
            c2.close().compareTo(c1c.low()) < 0
                && latest.close().compareTo(c2.open().max(c2.close())) > 0;
        c3Short =
            c2.close().compareTo(c1c.high()) > 0
                && latest.close().compareTo(c2.open().min(c2.close())) < 0;
      }
      if (c2Long) {
        directions.add(Direction.LONG);
        type = "C2";
      }
      if (c2Short) {
        directions.add(Direction.SHORT);
        type = type == null ? "C2" : type;
      }
      if (type == null && (c3Long || c3Short)) {
        if (c3Long && c3Short) {
          return Optional.empty();
        }
        directions.add(c3Long ? Direction.LONG : Direction.SHORT);
        type = "C3";
        formationStartIndex = n - 3;
      }
      if (directions.size() != 1) {
        return Optional.empty();
      }
      Direction direction = directions.getFirst();
      // POI: previously available directional daily swing or FVG, then restricted fallback.
      var poi = findDailyPoi(direction, formationStartIndex, latest);
      if (poi == null) {
        return Optional.empty();
      }
      boolean withSwing = true;
      if (poi.kind.equals("SWING")) {
        withSwing =
            (direction == Direction.LONG && poi.swingType == PivotType.LOW)
                || (direction == Direction.SHORT && poi.swingType == PivotType.HIGH);
      }
      BigDecimal eq = equilibrium(direction, latest, "C3".equals(type) || withSwing);
      BigDecimal range = latest.high().subtract(latest.low());
      if (range.signum() <= 0) {
        return Optional.empty();
      }
      Optional<TradingSessionCalendar.SessionWindow> next = calendar.nextSessionAfter(latest.end());
      if (next.isEmpty()) {
        return Optional.empty();
      }
      String biasId = "bias:" + direction.name() + ":" + latest.end();
      List<CandleBar> sourceBars =
          "C3".equals(type)
              ? List.of(dailyBars.get(n - 3), dailyBars.get(n - 2), latest)
              : List.of(dailyBars.get(n - 2), latest);
      var attributes = new LinkedHashMap<String, String>();
      attributes.put("biasType", type);
      attributes.put("eq", eq.toPlainString());
      attributes.put("range", range.toPlainString());
      attributes.put("poiKind", poi.kind);
      attributes.put("targetSessionStart", next.get().start().toString());
      attributes.put("targetSessionEnd", next.get().end().toString());
      return Optional.of(
          new ActiveBias(
              biasId,
              direction,
              eq,
              range,
              latest.end(),
              next.get().start(),
              next.get().end(),
              sourceBars,
              attributes,
              type));
    }

    private DailyPoi findDailyPoi(
        Direction direction, int formationStartIndex, CandleBar formation) {
      int from = Math.max(0, formationStartIndex - 20);
      PivotType wantedSwing = direction == Direction.LONG ? PivotType.LOW : PivotType.HIGH;
      // most recent previously available directional swing within the prior 20 completed bars.
      for (int j = formationStartIndex - 1; j >= from; j--) {
        if (j + 2 >= formationStartIndex) {
          continue;
        }
        if (wantedSwing == PivotType.LOW && isPivot(dailyBars, j, true)) {
          BigDecimal level = dailyBars.get(j).low();
          if (overlaps(formation, level)) {
            return new DailyPoi(
                "SWING", PivotType.LOW, "daily-swing:" + dailyBars.get(j).end(), level);
          }
        }
        if (wantedSwing == PivotType.HIGH && isPivot(dailyBars, j, false)) {
          BigDecimal level = dailyBars.get(j).high();
          if (overlaps(formation, level)) {
            return new DailyPoi(
                "SWING", PivotType.HIGH, "daily-swing:" + dailyBars.get(j).end(), level);
          }
        }
      }
      // daily FVGs formed within the prior 20 completed bars.
      for (int i = formationStartIndex - 3; i >= from; i--) {
        CandleBar a = dailyBars.get(i);
        CandleBar c = dailyBars.get(i + 2);
        if (direction == Direction.LONG && a.high().compareTo(c.low()) < 0) {
          BigDecimal lower = a.high();
          BigDecimal upper = c.low();
          if (overlapsRange(formation, lower, upper)) {
            return new DailyPoi("FVG", PivotType.LOW, "daily-fvg:" + c.end(), upper);
          }
        }
        if (direction == Direction.SHORT && a.low().compareTo(c.high()) > 0) {
          BigDecimal lower = c.high();
          BigDecimal upper = a.low();
          if (overlapsRange(formation, lower, upper)) {
            return new DailyPoi("FVG", PivotType.HIGH, "daily-fvg:" + c.end(), lower);
          }
        }
      }
      // restricted opposing-candle fallback.
      for (int k = formationStartIndex - 1; k >= from; k--) {
        CandleBar candle = dailyBars.get(k);
        boolean opposite =
            direction == Direction.LONG
                ? candle.close().compareTo(candle.open()) < 0
                : candle.close().compareTo(candle.open()) > 0;
        if (!opposite) {
          continue;
        }
        BigDecimal bodyTop = candle.open().max(candle.close());
        BigDecimal bodyBottom = candle.open().min(candle.close());
        boolean broken = false;
        int breakIndex = -1;
        for (int m = k + 1; m < formationStartIndex; m++) {
          CandleBar test = dailyBars.get(m);
          for (int s = Math.max(0, m - 2); s + 2 < m; s++) {
            if (direction == Direction.LONG && isPivot(dailyBars, s, false)) {
              if (test.close().compareTo(dailyBars.get(s).high()) > 0) {
                broken = true;
                breakIndex = m;
                break;
              }
            }
            if (direction == Direction.SHORT && isPivot(dailyBars, s, true)) {
              if (test.close().compareTo(dailyBars.get(s).low()) < 0) {
                broken = true;
                breakIndex = m;
                break;
              }
            }
          }
          if (broken) {
            break;
          }
        }
        if (!broken) {
          continue;
        }
        boolean unvisited = true;
        for (int m = breakIndex + 1; m < formationStartIndex; m++) {
          CandleBar test = dailyBars.get(m);
          if (test.high().compareTo(bodyBottom) >= 0 && test.low().compareTo(bodyTop) <= 0) {
            unvisited = false;
            break;
          }
        }
        if (unvisited
            && formation.high().compareTo(bodyBottom) >= 0
            && formation.low().compareTo(bodyTop) <= 0) {
          return new DailyPoi("FALLBACK", wantedSwing, "fallback:" + candle.end(), bodyTop);
        }
      }
      return null;
    }

    private static boolean overlaps(CandleBar formation, BigDecimal level) {
      return formation.low().compareTo(level) <= 0 && formation.high().compareTo(level) >= 0;
    }

    private static boolean overlapsRange(CandleBar formation, BigDecimal lower, BigDecimal upper) {
      return formation.high().compareTo(lower) >= 0 && formation.low().compareTo(upper) <= 0;
    }

    static BigDecimal equilibrium(Direction direction, CandleBar bar, boolean fullRange) {
      return TtfmRules.equilibrium(direction, bar, fullRange);
    }

    // ---------------------------------------------------------------- H4 wick + alignment

    private void onH4(CandleBar bar) {
      h4Bars.add(bar);
      registerH4Fvg(bar);
      registerH4Pivot(bar);
      if (activeBias != null && inTargetSession(bar.end())) {
        maybeConfirmWick(bar);
        maybeDetectAlignment(bar);
      }
    }

    private void registerH4Fvg(CandleBar bar) {
      int n = h4Bars.size();
      if (n < 3) {
        return;
      }
      CandleBar a = h4Bars.get(n - 3);
      CandleBar b = h4Bars.get(n - 2);
      CandleBar c = h4Bars.get(n - 1);
      if (!a.end().equals(b.start()) || !b.end().equals(c.start())) {
        return;
      }
      if (a.high().compareTo(c.low()) < 0) {
        h4Gaps.add(new Gap(Direction.LONG, a.high(), c.low(), c.end(), "h4-fvg-bull:" + c.end()));
      } else if (a.low().compareTo(c.high()) > 0) {
        h4Gaps.add(new Gap(Direction.SHORT, c.high(), a.low(), c.end(), "h4-fvg-bear:" + c.end()));
      }
    }

    private void registerH4Pivot(CandleBar bar) {
      int n = h4Bars.size();
      if (n < 5) {
        return;
      }
      int c = n - 3;
      CandleBar center = h4Bars.get(c);
      boolean contiguous =
          center.end().equals(h4Bars.get(c - 1).start())
              && h4Bars.get(c - 1).start().equals(h4Bars.get(c - 2).end())
              && h4Bars.get(c + 1).start().equals(center.end())
              && h4Bars.get(c + 2).start().equals(h4Bars.get(c + 1).end());
      if (!contiguous) {
        return;
      }
      boolean low =
          center.low().compareTo(h4Bars.get(c - 1).low()) < 0
              && center.low().compareTo(h4Bars.get(c - 2).low()) < 0
              && center.low().compareTo(h4Bars.get(c + 1).low()) < 0
              && center.low().compareTo(h4Bars.get(c + 2).low()) < 0;
      boolean high =
          center.high().compareTo(h4Bars.get(c - 1).high()) > 0
              && center.high().compareTo(h4Bars.get(c - 2).high()) > 0
              && center.high().compareTo(h4Bars.get(c + 1).high()) > 0
              && center.high().compareTo(h4Bars.get(c + 2).high()) > 0;
      Instant availableAt = bar.end();
      if (low) {
        h4Pivots.add(
            new H4Pivot(
                "h4-pivot-low:" + center.end(),
                Direction.SHORT,
                center.low(),
                availableAt,
                List.of(h4Bars.get(c - 2), h4Bars.get(c - 1), center, h4Bars.get(c + 1), bar)));
      }
      if (high) {
        h4Pivots.add(
            new H4Pivot(
                "h4-pivot-high:" + center.end(),
                Direction.LONG,
                center.high(),
                availableAt,
                List.of(h4Bars.get(c - 2), h4Bars.get(c - 1), center, h4Bars.get(c + 1), bar)));
      }
      // Register confirmed H4 pivots as objectives unless already consumed at availability.
      if (low || high) {
        objectives.removeIf(objective -> objective.kind.equals("H4_SWING"));
        for (H4Pivot pivot : h4Pivots) {
          if (pivot.availableAt.equals(availableAt) || pivot.availableAt.isBefore(availableAt)) {
            boolean consumed =
                pivot.direction == Direction.LONG
                    ? bar.close().compareTo(pivot.price) >= 0
                    : bar.close().compareTo(pivot.price) <= 0;
            objectives.add(
                new Objective(
                    "objective:" + pivot.id,
                    pivot.direction,
                    pivot.price,
                    pivot.availableAt,
                    availableAt.plus(Duration.ofDays(2)),
                    "H4_SWING",
                    pivot.sourceBars,
                    consumed));
          }
        }
      }
    }

    private void maybeConfirmWick(CandleBar bar) {
      if (activeWick != null || wickBlocked() || activeBias == null) {
        return;
      }
      if (sessionOpen == null || runningExtreme == null) {
        return;
      }
      LocalTime localTime = ZonedDateTime.ofInstant(bar.end(), calendar.zone()).toLocalTime();
      if (localTime.isAfter(LocalTime.of(11, 0))) {
        return;
      }
      int n = h4Bars.size();
      if (n < 2) {
        return;
      }
      CandleBar prev = h4Bars.get(n - 2);
      if (!prev.end().equals(bar.start())) {
        return;
      }
      boolean directionalC2 =
          activeBias.direction == Direction.LONG
              ? bar.low().compareTo(prev.low()) < 0 && bar.close().compareTo(prev.low()) > 0
              : bar.high().compareTo(prev.high()) > 0 && bar.close().compareTo(prev.high()) < 0;
      if (!directionalC2) {
        return;
      }
      boolean location =
          h4Gaps.stream()
              .filter(gap ->
                  gap.direction == activeBias.direction && !gap.availableAt.isAfter(bar.start()))
              .anyMatch(gap -> gap.overlaps(bar));
      if (!location) {
        BigDecimal eq =
            bar.high().add(bar.low()).divide(BigDecimal.valueOf(2), 8, RoundingMode.HALF_UP);
        location =
            activeBias.direction == Direction.LONG
                ? bar.close().compareTo(eq) > 0
                : bar.close().compareTo(eq) < 0;
      }
      if (!location) {
        return;
      }
      BigDecimal adverse =
          activeBias.direction == Direction.LONG
              ? sessionOpen.subtract(runningExtreme)
              : runningExtreme.subtract(sessionOpen);
      if (adverse.signum() < 0) {
        adverse = BigDecimal.ZERO;
      }
      BigDecimal fraction = adverse.divide(activeBias.range, 8, RoundingMode.HALF_UP);
      if (fraction.compareTo(new BigDecimal("0.25")) > 0) {
        return;
      }
      wickConfirmed = true;
      wickExtreme = runningExtreme;
      wickGeneration = "gen-" + activeBias.targetSessionStart + "-" + (++wickGenerationCounter);
      var attributes = new LinkedHashMap<String, String>();
      attributes.put("extreme", wickExtreme.toPlainString());
      attributes.put("wickFraction", fraction.toPlainString());
      attributes.put("biasId", activeBias.id);
      attributes.put("confirmedH4End", bar.end().toString());
      activeWick =
          new EvidenceResult(
              TtfmCapabilities.WICK,
              bar.end(),
              bar.end(),
              "wick:" + wickGeneration,
              "WICK_CONFIRMATION",
              activeBias.direction.name(),
              List.of(bar),
              activeBias.id,
              wickGeneration,
              activeBias.targetSessionEnd,
              attributes);
    }

    private void maybeDetectAlignment(CandleBar bar) {
      if (activeBias == null || activeContext == null || activeCisd == null) {
        return;
      }
      if (!activeCisd.direction().equals(activeBias.direction.name())) {
        return;
      }
      // Associated CISD must close within the completed parent H4 interval.
      Instant cisdAvailable = activeCisd.availableAt();
      if (cisdAvailable.isBefore(bar.start()) || cisdAvailable.isAfter(bar.end())) {
        return;
      }
      int n = h4Bars.size();
      boolean alignedFormation = false;
      if (n >= 2) {
        CandleBar prev = h4Bars.get(n - 2);
        boolean contiguous = prev.end().equals(bar.start());
        if (contiguous) {
          boolean c2 =
              activeBias.direction == Direction.LONG
                  ? bar.low().compareTo(prev.low()) < 0 && bar.close().compareTo(prev.low()) > 0
                  : bar.high().compareTo(prev.high()) > 0 && bar.close().compareTo(prev.high()) < 0;
          alignedFormation = c2;
        }
        if (!alignedFormation && n >= 3) {
          CandleBar first = h4Bars.get(n - 3);
          boolean contiguous3 = contiguous && first.end().equals(prev.start());
          if (contiguous3) {
            boolean c3 =
                activeBias.direction == Direction.LONG
                    ? prev.close().compareTo(first.low()) < 0
                        && bar.close().compareTo(prev.open().max(prev.close())) > 0
                    : prev.close().compareTo(first.high()) > 0
                        && bar.close().compareTo(prev.open().min(prev.close())) < 0;
            alignedFormation = c3;
          }
        }
      }
      if (!alignedFormation) {
        return;
      }
      boolean location =
          h4Gaps.stream()
              .filter(gap ->
                  gap.direction == activeBias.direction && !gap.availableAt.isAfter(bar.start()))
              .anyMatch(gap -> gap.overlaps(bar));
      if (!location) {
        BigDecimal eq =
            bar.high().add(bar.low()).divide(BigDecimal.valueOf(2), 8, RoundingMode.HALF_UP);
        location =
            activeBias.direction == Direction.LONG
                ? bar.close().compareTo(eq) > 0
                : bar.close().compareTo(eq) < 0;
      }
      if (!location) {
        return;
      }
      Instant windowEnd = nextH4End(bar.end());
      var attributes = new LinkedHashMap<String, String>();
      attributes.put("h4End", bar.end().toString());
      attributes.put("windowEnd", windowEnd.toString());
      attributes.put("cisdId", activeCisd.evidenceId());
      attributes.put("contextId", activeContext.evidenceId());
      attributes.put("biasId", activeBias.id);
      attributes.put("h4Close", bar.close().toPlainString());
      activeAlignment =
          new EvidenceResult(
              TtfmCapabilities.ALIGNMENT,
              bar.end(),
              bar.end(),
              "alignment:" + activeBias.direction.name() + ":" + bar.end(),
              "H4_ALIGNMENT",
              activeBias.direction.name(),
              List.of(bar),
              activeCisd.evidenceId(),
              activeWick == null ? null : activeWick.generationId(),
              windowEnd,
              attributes);
    }

    private Instant nextH4End(Instant currentH4End) {
      Instant minute = currentH4End.minusSeconds(60);
      Optional<TradingSessionCalendar.SessionWindow> optional = calendar.sessionFor(minute);
      if (optional.isEmpty()) {
        return currentH4End.plus(Duration.ofHours(4));
      }
      var window = optional.get();
      long elapsed = Duration.between(window.start(), currentH4End).toSeconds();
      long chunk = Duration.ofHours(4).toSeconds();
      long bucket = elapsed / chunk;
      Instant next = window.start().plusSeconds((bucket + 1) * chunk);
      return next.isAfter(window.end()) ? window.end() : next;
    }

    // ---------------------------------------------------------------- M15 context + CISD

    private void onM15(CandleBar bar) {
      m15Bars.add(bar);
      int index = m15Bars.size() - 1;
      registerM15Pivot(index);
      updateM15Gaps(index, bar);
      boolean newContext = detectContextCandidate(index, bar);
      if (candidate != null && candidate.confirmedIndex < 0) {
        updateCandidateExtreme(index, bar);
      }
      if (candidate != null && candidate.confirmedIndex < 0 && !newContext) {
        maybeConfirmCisd(index, bar);
      }
      if (activeCisd != null) {
        boolean closeBack =
            activeCisd.direction().equals(Direction.LONG.name())
                ? bar.close().compareTo(level(activeCisd)) <= 0
                : bar.close().compareTo(level(activeCisd)) >= 0;
        if (closeBack && !bar.end().equals(activeCisd.availableAt())) {
          activeCisd = null;
          activeContext = null;
          activeAlignment = null;
        }
      }
    }

    private void registerM15Pivot(int index) {
      if (index < 4) {
        return;
      }
      int c = index - 2;
      CandleBar center = m15Bars.get(c);
      boolean contiguous =
          m15Bars.get(c - 2).end().equals(m15Bars.get(c - 1).start())
              && m15Bars.get(c - 1).end().equals(center.start())
              && center.end().equals(m15Bars.get(c + 1).start())
              && m15Bars.get(c + 1).end().equals(m15Bars.get(c + 2).start());
      if (!contiguous) {
        return;
      }
      boolean low =
          center.low().compareTo(m15Bars.get(c - 2).low()) < 0
              && center.low().compareTo(m15Bars.get(c - 1).low()) < 0
              && center.low().compareTo(m15Bars.get(c + 1).low()) < 0
              && center.low().compareTo(m15Bars.get(c + 2).low()) < 0;
      boolean high =
          center.high().compareTo(m15Bars.get(c - 2).high()) > 0
              && center.high().compareTo(m15Bars.get(c - 1).high()) > 0
              && center.high().compareTo(m15Bars.get(c + 1).high()) > 0
              && center.high().compareTo(m15Bars.get(c + 2).high()) > 0;
      if (low) {
        m15Pivots.add(
            new M15Pivot(
                "m15-pivot-low:" + center.end(),
                PivotType.LOW,
                center.low(),
                m15Bars.get(index).end(),
                c));
      }
      if (high) {
        m15Pivots.add(
            new M15Pivot(
                "m15-pivot-high:" + center.end(),
                PivotType.HIGH,
                center.high(),
                m15Bars.get(index).end(),
                c));
      }
    }

    private void updateM15Gaps(int index, CandleBar bar) {
      // Update existing gaps: touch, far-edge invalidation.
      for (Gap gap : new ArrayList<>(m15Gaps)) {
        if (gap.invalidated) {
          continue;
        }
        if (gap.overlaps(bar)) {
          gap.touched = true;
          boolean closeBeyond =
              gap.direction == Direction.LONG
                  ? bar.close().compareTo(gap.lower) < 0
                  : bar.close().compareTo(gap.upper) > 0;
          if (closeBeyond) {
            gap.invalidated = true;
          }
        }
      }
      if (index < 2) {
        return;
      }
      CandleBar a = m15Bars.get(index - 2);
      CandleBar b = m15Bars.get(index - 1);
      CandleBar c = bar;
      if (!a.end().equals(b.start()) || !b.end().equals(c.start())) {
        return;
      }
      if (a.high().compareTo(c.low()) < 0) {
        m15Gaps.add(new Gap(Direction.LONG, a.high(), c.low(), c.end(), "m15-fvg-bull:" + c.end()));
      } else if (a.low().compareTo(c.high()) > 0) {
        m15Gaps.add(
            new Gap(Direction.SHORT, c.high(), a.low(), c.end(), "m15-fvg-bear:" + c.end()));
      }
    }

    private boolean detectContextCandidate(int index, CandleBar bar) {
      if (activeBias == null || !inTargetSession(bar.end())) {
        return false;
      }
      Direction direction = activeBias.direction;
      M15Pivot sweepPivot = null;
      for (int p = m15Pivots.size() - 1; p >= 0; p--) {
        M15Pivot pivot = m15Pivots.get(p);
        if (pivot.type != (direction == Direction.LONG ? PivotType.LOW : PivotType.HIGH)) {
          continue;
        }
        if (pivot.availableAt.isAfter(bar.start())) {
          continue;
        }
        if (index - pivot.centerIndex > 20) {
          continue;
        }
        boolean alreadySwept = false;
        for (int k = pivot.centerIndex + 3; k < index; k++) {
          if (direction == Direction.LONG
              ? m15Bars.get(k).low().compareTo(pivot.price) < 0
              : m15Bars.get(k).high().compareTo(pivot.price) > 0) {
            alreadySwept = true;
            break;
          }
        }
        if (alreadySwept) {
          continue;
        }
        boolean swept =
            direction == Direction.LONG
                ? bar.low().compareTo(pivot.price) < 0
                : bar.high().compareTo(pivot.price) > 0;
        if (swept) {
          sweepPivot = pivot;
          break;
        }
      }
      Gap fvg = null;
      for (int g = m15Gaps.size() - 1; g >= 0; g--) {
        Gap gap = m15Gaps.get(g);
        if (gap.direction != direction || gap.touched || gap.invalidated) {
          continue;
        }
        if (gap.availableAt.isAfter(bar.start())) {
          continue;
        }
        if (gap.overlaps(bar)) {
          boolean closeBeyond =
              direction == Direction.LONG
                  ? bar.close().compareTo(gap.lower) < 0
                  : bar.close().compareTo(gap.upper) > 0;
          if (closeBeyond) {
            gap.invalidated = true;
            continue;
          }
          fvg = gap;
          break;
        }
      }
      if (sweepPivot == null && fvg == null) {
        return false;
      }
      // Newer qualifying context supersedes the unconfirmed old candidate before confirmation.
      String contextId =
          "context:"
              + direction.name()
              + ":"
              + (sweepPivot != null ? sweepPivot.id : fvg.id)
              + ":"
              + bar.end();
      String contextType =
          sweepPivot != null && fvg != null ? "BOTH" : (sweepPivot != null ? "SWEEP" : "FVG");
      BigDecimal extreme = direction == Direction.LONG ? bar.low() : bar.high();
      candidate =
          new ContextCandidate(
              contextId,
              direction,
              sweepPivot == null ? null : sweepPivot.id,
              fvg == null ? null : fvg.id,
              contextType,
              index,
              index,
              extreme,
              bar.end());
      if (fvg != null) {
        fvg.touched = true;
      }
      return true;
    }

    private void updateCandidateExtreme(int index, CandleBar bar) {
      if (candidate == null) {
        return;
      }
      boolean newExtreme =
          candidate.direction == Direction.LONG
              ? bar.low().compareTo(candidate.protectedExtreme) < 0
              : bar.high().compareTo(candidate.protectedExtreme) > 0;
      if (newExtreme) {
        candidate.protectedExtreme = candidate.direction == Direction.LONG ? bar.low() : bar.high();
        candidate.extremeIndex = index;
      }
    }

    private void maybeConfirmCisd(int index, CandleBar bar) {
      if (candidate == null || candidate.confirmedIndex >= 0 || activeBias == null) {
        return;
      }
      int extremeIndex = candidate.extremeIndex;
      if (index <= extremeIndex) {
        return;
      }
      RunInfo run = opposingRun(candidate.direction, extremeIndex);
      boolean confirms =
          candidate.direction == Direction.LONG
              ? bar.close().compareTo(run.level) > 0
              : bar.close().compareTo(run.level) < 0;
      if (!confirms) {
        return;
      }
      candidate.confirmedIndex = index;
      String contextId = candidate.contextId;
      var contextAttributes = new LinkedHashMap<String, String>();
      contextAttributes.put("contextId", contextId);
      contextAttributes.put("contextType", candidate.contextType);
      contextAttributes.put("protectedExtreme", candidate.protectedExtreme.toPlainString());
      contextAttributes.put("pivotId", candidate.pivotId == null ? "" : candidate.pivotId);
      contextAttributes.put("fvgId", candidate.fvgId == null ? "" : candidate.fvgId);
      contextAttributes.put("biasId", activeBias.id);
      activeContext =
          new EvidenceResult(
              TtfmCapabilities.CONTEXT,
              bar.end(),
              bar.end(),
              contextId,
              "PROTECTED_SWING",
              candidate.direction.name(),
              List.of(m15Bars.get(candidate.extremeIndex), bar),
              candidate.pivotId == null ? candidate.fvgId : candidate.pivotId,
              null,
              activeBias.targetSessionEnd,
              contextAttributes);

      var cisdAttributes = new LinkedHashMap<String, String>();
      cisdAttributes.put("level", run.level.toPlainString());
      cisdAttributes.put("confirmationHigh", bar.high().toPlainString());
      cisdAttributes.put("confirmationLow", bar.low().toPlainString());
      cisdAttributes.put("protectedExtreme", candidate.protectedExtreme.toPlainString());
      cisdAttributes.put("contextId", contextId);
      cisdAttributes.put("runStart", run.startBar.end().toString());
      cisdAttributes.put("biasId", activeBias.id);
      activeCisd =
          new EvidenceResult(
              TtfmCapabilities.CISD,
              bar.end(),
              bar.end(),
              "cisd:" + candidate.direction.name() + ":" + bar.end(),
              "M15_CISD",
              candidate.direction.name(),
              List.of(run.startBar, m15Bars.get(extremeIndex), bar),
              contextId,
              null,
              activeBias.targetSessionEnd,
              cisdAttributes);
    }

    private RunInfo opposingRun(Direction direction, int extremeIndex) {
      var run = TtfmRules.opposingRun(m15Bars, direction, extremeIndex, currentSessionStart);
      return new RunInfo(run.startIndex(), run.level(), run.startBar());
    }

    private static BigDecimal level(EvidenceResult cisd) {
      return new BigDecimal(cisd.attributes().get("level"));
    }

    // ---------------------------------------------------------------- evidence publication

    private void publishEvidence(Instant watermark) {
      if (activeBias != null && !watermark.isAfter(activeBias.availableAt)) {
        // bias not yet available (should not happen)
      }
      if (activeBias != null && watermark.isBefore(activeBias.targetSessionEnd)) {
        lastEvidence.add(copyWithWatermark(biasEvidence(), watermark));
      }
      if (activeWick != null && watermark.isBefore(activeWick.validUntil())) {
        lastEvidence.add(copyWithWatermark(activeWick, watermark));
      }
      if (activeContext != null && watermark.isBefore(activeContext.validUntil())) {
        lastEvidence.add(copyWithWatermark(activeContext, watermark));
      }
      if (activeCisd != null && watermark.isBefore(activeCisd.validUntil())) {
        lastEvidence.add(copyWithWatermark(activeCisd, watermark));
      }
      if (activeAlignment != null && watermark.isBefore(activeAlignment.validUntil())) {
        lastEvidence.add(copyWithWatermark(activeAlignment, watermark));
      }
      if (activeBias != null && inTargetSession(watermark)) {
        for (Objective objective : objectives) {
          if (objective.consumed || watermark.isBefore(objective.availableAt)) {
            continue;
          }
          if (watermark.isAfter(objective.validUntil)) {
            continue;
          }
          var attributes = new LinkedHashMap<String, String>();
          attributes.put("price", objective.price.toPlainString());
          attributes.put("kind", objective.kind);
          lastEvidence.add(
              new EvidenceResult(
                  TtfmCapabilities.OBJECTIVE,
                  watermark,
                  objective.availableAt,
                  objective.id,
                  "OBJECTIVE",
                  objective.direction.name(),
                  objective.sourceBars,
                  null,
                  null,
                  objective.validUntil,
                  attributes));
        }
      }
    }

    private EvidenceResult biasEvidence() {
      return new EvidenceResult(
          TtfmCapabilities.BIAS,
          activeBias.availableAt,
          activeBias.availableAt,
          activeBias.id,
          "DAILY_BIAS",
          activeBias.direction.name(),
          activeBias.sourceBars,
          null,
          null,
          activeBias.targetSessionEnd,
          activeBias.attributes);
    }

    private static EvidenceResult copyWithWatermark(EvidenceResult item, Instant watermark) {
      return new EvidenceResult(
          item.capabilityId(),
          watermark,
          item.availableAt(),
          item.evidenceId(),
          item.kind(),
          item.direction(),
          item.sourceBars(),
          item.parentId(),
          item.generationId(),
          item.validUntil(),
          item.attributes());
    }
  }

  // ---------------------------------------------------------------- nested value types

  private static boolean isPivot(List<CandleBar> bars, int index, boolean low) {
    if (index < 2 || index + 2 >= bars.size()) {
      return false;
    }
    CandleBar center = bars.get(index);
    if (low) {
      return center.low().compareTo(bars.get(index - 1).low()) < 0
          && center.low().compareTo(bars.get(index - 2).low()) < 0
          && center.low().compareTo(bars.get(index + 1).low()) < 0
          && center.low().compareTo(bars.get(index + 2).low()) < 0;
    }
    return center.high().compareTo(bars.get(index - 1).high()) > 0
        && center.high().compareTo(bars.get(index - 2).high()) > 0
        && center.high().compareTo(bars.get(index + 1).high()) > 0
        && center.high().compareTo(bars.get(index + 2).high()) > 0;
  }

  private enum PivotType {
    LOW,
    HIGH
  }

  private record DailyPoi(String kind, PivotType swingType, String id, BigDecimal level) {}

  private record ActiveBias(
      String id,
      Direction direction,
      BigDecimal eq,
      BigDecimal range,
      Instant availableAt,
      Instant targetSessionStart,
      Instant targetSessionEnd,
      List<CandleBar> sourceBars,
      Map<String, String> attributes,
      String type) {}

  private static final class ContextCandidate {
    final String contextId;
    final Direction direction;
    final String pivotId;
    final String fvgId;
    final String contextType;
    final int startIndex;
    int extremeIndex;
    BigDecimal protectedExtreme;
    final Instant createdBarEnd;
    int confirmedIndex = -1;

    ContextCandidate(
        String contextId,
        Direction direction,
        String pivotId,
        String fvgId,
        String contextType,
        int startIndex,
        int extremeIndex,
        BigDecimal protectedExtreme,
        Instant createdBarEnd) {
      this.contextId = contextId;
      this.direction = direction;
      this.pivotId = pivotId;
      this.fvgId = fvgId;
      this.contextType = contextType;
      this.startIndex = startIndex;
      this.extremeIndex = extremeIndex;
      this.protectedExtreme = protectedExtreme;
      this.createdBarEnd = createdBarEnd;
    }
  }

  private record RunInfo(int startIndex, BigDecimal level, CandleBar startBar) {}

  private record M15Pivot(
      String id, PivotType type, BigDecimal price, Instant availableAt, int centerIndex) {}

  private static final class Gap {
    final Direction direction;
    final BigDecimal lower;
    final BigDecimal upper;
    final Instant availableAt;
    final String id;
    boolean touched;
    boolean invalidated;

    Gap(Direction direction, BigDecimal lower, BigDecimal upper, Instant availableAt, String id) {
      this.direction = direction;
      this.lower = lower;
      this.upper = upper;
      this.availableAt = availableAt;
      this.id = id;
    }

    boolean overlaps(CandleBar bar) {
      return bar.high().compareTo(lower) >= 0 && bar.low().compareTo(upper) <= 0;
    }
  }

  private record H4Pivot(
      String id,
      Direction direction,
      BigDecimal price,
      Instant availableAt,
      List<CandleBar> sourceBars) {}

  private static final class Objective {
    final String id;
    final Direction direction;
    final BigDecimal price;
    final Instant availableAt;
    final Instant validUntil;
    final String kind;
    final List<CandleBar> sourceBars;
    boolean consumed;

    Objective(
        String id,
        Direction direction,
        BigDecimal price,
        Instant availableAt,
        Instant validUntil,
        String kind,
        List<CandleBar> sourceBars,
        boolean consumed) {
      this.id = id;
      this.direction = direction;
      this.price = price;
      this.availableAt = availableAt;
      this.validUntil = validUntil;
      this.kind = kind;
      this.sourceBars = sourceBars;
      this.consumed = consumed;
    }
  }
}
