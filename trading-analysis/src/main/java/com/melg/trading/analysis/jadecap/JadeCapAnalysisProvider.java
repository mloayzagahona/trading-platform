package com.melg.trading.analysis.jadecap;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.ExchangeCalendar;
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
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Factory for the independent, per-run JadeCap outside-bar and location/EQ analysis. */
public final class JadeCapAnalysisProvider implements AnalysisProviderFactory {
  public static final String PROVIDER_ID = "jadecap-detectors";
  public static final int MAX_LOOKBACK = 120;
  public static final CapabilityId OUTSIDE = new CapabilityId("jadecap.outside-bar.v1");
  public static final CapabilityId LOCATION_EQ = new CapabilityId("jadecap.location-eq.v1");
  private static final AnalysisProviderDescriptor DESCRIPTOR =
      new AnalysisProviderDescriptor(
          PROVIDER_ID, "1", AnalysisApi.CURRENT, Set.of(OUTSIDE, LOCATION_EQ), Set.of());

  private final int lookback;
  private final ExchangeCalendar calendar;

  public JadeCapAnalysisProvider(int lookback, ExchangeCalendar calendar) {
    if (lookback < 1 || lookback > MAX_LOOKBACK) {
      throw new IllegalArgumentException(
          "JadeCap location lookback must be between 1 and " + MAX_LOOKBACK);
    }
    this.lookback = lookback;
    this.calendar = Objects.requireNonNull(calendar, "calendar");
  }

  @Override
  public AnalysisProviderDescriptor descriptor() {
    return DESCRIPTOR;
  }

  @Override
  public AnalysisInstance createInstance() {
    return new Detector(lookback, calendar);
  }

  private record ObservedBar(CandleBar bar, Instant publishedAt) {}

  private static final class Detector implements AnalysisInstance {
    private final int lookback;
    private final ExchangeCalendar calendar;
    private final ArrayDeque<ObservedBar> history = new ArrayDeque<>();
    private List<EvidenceResult> evidence = List.of();

    Detector(int lookback, ExchangeCalendar calendar) {
      this.lookback = lookback;
      this.calendar = calendar;
    }

    @Override
    public List<AnalysisResult> onSnapshot(
        MarketSnapshot snapshot, Map<CapabilityId, AnalysisResult> upstreamResults) {
      evidence =
          snapshot.entries().stream()
              .map(BarClosed::bar)
              .filter(bar -> bar.timeframe() == Timeframe.HOUR_1)
              .findFirst()
              .map(bar -> evaluate(snapshot, bar))
              .orElse(List.of());
      return List.of(result(snapshot, OUTSIDE, "range"), result(snapshot, LOCATION_EQ, "eq"));
    }

    @Override
    public List<EvidenceResult> evidenceOnSnapshot(
        MarketSnapshot snapshot, Map<CapabilityId, AnalysisResult> upstreamResults) {
      return evidence;
    }

    private AnalysisResult result(MarketSnapshot snapshot, CapabilityId id, String value) {
      return evidence.stream()
          .filter(item -> item.capabilityId().equals(id))
          .findFirst()
          .map(item ->
              AnalysisResult.ready(
                  id,
                  snapshot.watermark(),
                  new BigDecimal(item.attributes().get(value)),
                  snapshot.publishedAt()))
          .orElseGet(
              () -> AnalysisResult.notReady(id, snapshot.watermark(), snapshot.publishedAt()));
    }

    private List<EvidenceResult> evaluate(MarketSnapshot snapshot, CandleBar setup) {
      if (!JadeCapPatterns.complete(setup)) {
        history.clear();
        return List.of();
      }
      ObservedBar prior = history.peekLast();
      if (prior != null && breaksHistory(prior.bar(), setup)) {
        history.clear();
        prior = null;
      }
      List<EvidenceResult> matches = List.of();
      if (prior != null) {
        var direction = JadeCapPatterns.outside(prior.bar(), setup);
        if (direction.isPresent()) {
          matches = matches(snapshot, prior.bar(), setup, direction.orElseThrow());
        }
      }
      if (history.size() == lookback) {
        history.removeFirst();
      }
      history.addLast(new ObservedBar(setup, snapshot.publishedAt()));
      return matches;
    }

    private boolean breaksHistory(CandleBar prior, CandleBar setup) {
      if (!prior.contractId().equals(setup.contractId()) || prior.end().isAfter(setup.start())) {
        return true;
      }
      for (Instant minute = prior.end();
          minute.isBefore(setup.start());
          minute = minute.plusSeconds(60)) {
        if (calendar.isTradingMinute(minute)) {
          return true;
        }
      }
      return false;
    }

    private List<EvidenceResult> matches(
        MarketSnapshot snapshot, CandleBar prior, CandleBar setup, Direction direction) {
      boolean ready =
          history.size() == lookback
              && history.stream().noneMatch(bar -> bar.publishedAt().isAfter(setup.start()));
      var reference = history.stream().map(ObservedBar::bar).toList();
      boolean qualified = ready && JadeCapPatterns.atExtreme(direction, setup, reference);
      String location =
          !ready
              ? "LOCATION_HISTORY_UNAVAILABLE"
              : qualified ? "LOCATION_QUALIFIED" : "LOCATION_NOT_AT_EXTREME";
      String setupId = "jadecap:" + setup.contractId() + ":" + setup.end() + ":" + direction;
      var attributes =
          Map.of(
              "range", setup.high().subtract(setup.low()).toPlainString(),
              "eq", setup.high().add(setup.low()).divide(BigDecimal.TWO).toPlainString(),
              "lookback", Integer.toString(lookback),
              "location", location);
      var outside = match(snapshot, OUTSIDE, setupId, direction, List.of(prior, setup), attributes);
      if (!qualified) {
        return List.of(outside);
      }
      var sources = new ArrayList<>(reference);
      sources.add(setup);
      return List.of(
          outside, match(snapshot, LOCATION_EQ, setupId, direction, sources, attributes));
    }

    private static EvidenceResult match(
        MarketSnapshot snapshot,
        CapabilityId capability,
        String setupId,
        Direction direction,
        List<CandleBar> sources,
        Map<String, String> attributes) {
      return new EvidenceResult(
          capability,
          snapshot.watermark(),
          snapshot.publishedAt(),
          setupId + ":" + capability.value(),
          capability.value(),
          direction.name(),
          sources,
          setupId,
          setupId,
          null,
          attributes);
    }
  }
}
