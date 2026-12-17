package com.melg.trading.core.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.analysis.Readiness;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StrategyContractsTest {
  private static final Instant TIME = Instant.parse("2026-03-09T14:00:00Z");
  private static final CapabilityId CAP = new CapabilityId("ttfm.bias");
  private static final BigDecimal ENTRY = new BigDecimal("21500.00");
  private static final BigDecimal STOP = new BigDecimal("21498.00");
  private static final BigDecimal TARGET = new BigDecimal("21504.00");

  @Test
  void profileDescriptorValidatesIdentityApiPriorityAndCapabilities() {
    var input = new HashSet<>(Set.of(CAP));
    var descriptor = new StrategyProfileDescriptor("TTFM", "1", StrategyApi.CURRENT, 10, input);
    input.clear();
    assertEquals(Set.of(CAP), descriptor.requiredCapabilities());
    assertEquals("1", StrategyApi.CURRENT);
    assertThrows(
        UnsupportedOperationException.class, () -> descriptor.requiredCapabilities().clear());
    assertThrows(
        IllegalArgumentException.class,
        () -> new StrategyProfileDescriptor(" ", "1", StrategyApi.CURRENT, 0, Set.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new StrategyProfileDescriptor("p", "", StrategyApi.CURRENT, 0, Set.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new StrategyProfileDescriptor("p", "1", "", 0, Set.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new StrategyProfileDescriptor("p", "1", StrategyApi.CURRENT, -1, Set.of()));
  }

  @Test
  void factoryCreatesFreshInstancesWithSnapshotResultsAndEvidence() {
    var descriptor =
        new StrategyProfileDescriptor("profile", "1", StrategyApi.CURRENT, 0, Set.of(CAP));
    StrategyProviderFactory factory =
        new StrategyProviderFactory() {
          @Override
          public StrategyProfileDescriptor descriptor() {
            return descriptor;
          }

          @Override
          public StrategyInstance createInstance() {
            return input ->
                new StrategyOutcome(
                    List.of(
                        new StrategyDecision(
                            "d1",
                            input.snapshot().watermark(),
                            "profile",
                            StrategyState.IDLE,
                            StrategyState.BIAS_CONFIRMED,
                            "TRANSITION",
                            "bias",
                            List.of("e1"),
                            "g1")),
                    List.of(),
                    List.of(),
                    List.of());
          }
        };
    assertEquals(descriptor, factory.descriptor());
    var bar =
        new CandleBar(
            "MNQ",
            Timeframe.MINUTE_1,
            TIME.minusSeconds(60),
            TIME,
            TIME,
            0,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            1,
            false);
    var snapshot = new MarketSnapshot(TIME, List.of(new com.melg.trading.core.BarClosed(bar)));
    var result =
        factory
            .createInstance()
            .onSnapshot(
                new StrategyInput(
                    snapshot,
                    List.of(AnalysisResult.ready(CAP, TIME, BigDecimal.ONE, TIME)),
                    List.of(),
                    List.of()));
    assertEquals(1, result.decisions().size());
    assertEquals(StrategyState.BIAS_CONFIRMED, result.decisions().getFirst().nextState());
  }

  @Test
  void evidenceContractValidatesAndCopies() {
    var bar =
        new CandleBar(
            "MNQ",
            Timeframe.MINUTE_1,
            TIME.minusSeconds(60),
            TIME,
            TIME,
            0,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            1,
            false);
    var evidence =
        new EvidenceResult(
            CAP,
            TIME,
            TIME.minusSeconds(15),
            "ev-1",
            "CISD",
            "LONG",
            List.of(bar),
            "parent",
            "gen",
            TIME.plusSeconds(3600),
            Map.of("level", "21499"));
    assertEquals("ev-1", evidence.evidenceId());
    assertThrows(UnsupportedOperationException.class, () -> evidence.sourceBars().clear());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new EvidenceResult(
                CAP, TIME, TIME, " ", "CISD", "LONG", List.of(), null, null, null, Map.of()));
    assertThrows(
        NullPointerException.class,
        () ->
            new EvidenceResult(
                CAP, TIME, TIME, "ev", "CISD", "LONG", List.of(), null, null, null, null));
    var observation =
        new StrategyEvidenceObservation(
            CAP, EvidenceClassification.MATCH, "ev-1", TIME, List.of(bar), "p", "g", TIME);
    assertEquals(EvidenceClassification.MATCH, observation.classification());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new StrategyEvidenceObservation(
                CAP, EvidenceClassification.MATCH, null, TIME, List.of(), null, null, null));
    assertEquals(EvidenceClassification.NO_MATCH, EvidenceClassification.valueOf("NO_MATCH"));
    assertEquals(
        EvidenceClassification.INSUFFICIENT_HISTORY,
        EvidenceClassification.valueOf("INSUFFICIENT_HISTORY"));
  }

  @Test
  void p2AnalysisResultAndReadinessRemainUnchanged() {
    assertEquals(2, Readiness.values().length);
    assertEquals(Readiness.NOT_READY, Readiness.valueOf("NOT_READY"));
    assertEquals(Readiness.READY, Readiness.valueOf("READY"));
    var bar =
        new CandleBar(
            "MNQ",
            Timeframe.MINUTE_1,
            TIME.minusSeconds(60),
            TIME,
            TIME,
            0,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            1,
            false);
    var snapshot = new MarketSnapshot(TIME, List.of(new com.melg.trading.core.BarClosed(bar)));
    AnalysisInstance instance = (s, upstream) -> List.of(AnalysisResult.notReady(CAP, TIME, TIME));
    assertEquals(1, instance.onSnapshot(snapshot, Map.of()).size());
    var evidence = instance.evidenceOnSnapshot(snapshot, Map.of());
    assertTrue(evidence.isEmpty());
    assertEquals(AnalysisApi.CURRENT, "1");
    var descriptor =
        new AnalysisProviderDescriptor("p", "1", AnalysisApi.CURRENT, Set.of(CAP), Set.of());
    assertEquals("1", descriptor.apiVersion());
  }

  @Test
  void tradeIntentValidatesGeometryAndExclusiveExpiry() {
    var intent = longIntent("i1", "profile", "MNQ", ENTRY, STOP, TARGET);
    assertEquals(Direction.LONG, intent.direction());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TradeIntent(
                "i1",
                "profile",
                "MNQ",
                Direction.LONG,
                "RESTING_STOP",
                ENTRY,
                new BigDecimal("21501"),
                TARGET,
                1,
                TIME,
                TIME.plusSeconds(60),
                "setup",
                List.of()));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TradeIntent(
                "i1",
                "profile",
                "MNQ",
                Direction.SHORT,
                "RESTING_STOP",
                ENTRY,
                STOP,
                TARGET,
                1,
                TIME,
                TIME.plusSeconds(60),
                "setup",
                List.of()));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TradeIntent(
                "i1",
                "profile",
                "MNQ",
                Direction.LONG,
                "RESTING_STOP",
                ENTRY,
                STOP,
                TARGET,
                1,
                TIME,
                TIME,
                "setup",
                List.of()));
  }

  @Test
  void executionReportRequiresFillPriceAndPositiveQuantity() {
    var fill =
        new ExecutionReport(
            "r1",
            "i1",
            "MNQ",
            ExecutionReportType.FULL_FILL,
            new BigDecimal("21500.25"),
            1,
            null,
            TIME);
    assertEquals(new BigDecimal("21500.25"), fill.price());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ExecutionReport(
                "r1", "i1", "MNQ", ExecutionReportType.FULL_FILL, null, 1, null, TIME));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ExecutionReport(
                "r1", "i1", "MNQ", ExecutionReportType.FULL_FILL, ENTRY, 0, null, TIME));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ExecutionReport(
                "r1", "i1", "MNQ", ExecutionReportType.REJECTED, null, -1, null, TIME));
    new ExecutionReport("r1", "i1", "MNQ", ExecutionReportType.REJECTED, null, 0, null, TIME);
  }

  @Test
  void arbitrationContractsCarryExposureAndDeterministicResult() {
    var candidate =
        new ArbitrationCandidate("p1", 5, longIntent("i1", "p1", "MNQ", ENTRY, STOP, TARGET));
    var request = new ArbitrationRequest(TIME, List.of(candidate), Set.of("OTHER"));
    assertEquals(TIME, request.watermark());
    assertEquals(1, request.candidates().size());
    var result =
        new ArbitrationResult(
            List.of(new ArbitrationDecision("i1", "p1", ArbitrationStatus.SELECTED, "priority")));
    assertEquals(1, result.selected().size());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new ArbitrationCandidate("p", -1, longIntent("i1", "p1", "MNQ", ENTRY, STOP, TARGET)));
    assertThrows(
        IllegalArgumentException.class,
        () -> new ArbitrationDecision("i1", "p1", ArbitrationStatus.SELECTED, " "));
  }

  private static TradeIntent longIntent(
      String id,
      String profile,
      String contract,
      BigDecimal entry,
      BigDecimal stop,
      BigDecimal target) {
    return new TradeIntent(
        id,
        profile,
        contract,
        Direction.LONG,
        "RESTING_STOP",
        entry,
        stop,
        target,
        1,
        TIME,
        TIME.plusSeconds(3600),
        "setup-" + id,
        List.of("ev"));
  }
}
