package com.melg.trading.core.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AnalysisContractsTest {
  private static final CapabilityId ID = new CapabilityId("average.v1");
  private static final Instant TIME = Instant.parse("2026-01-01T00:00:00Z");

  @Test
  void descriptorDefensivelyCopiesCapabilities() {
    var provided = new HashSet<>(Set.of(ID));
    var descriptor = new AnalysisProviderDescriptor("provider", "1", "1", provided, Set.of());
    provided.clear();
    assertEquals(Set.of(ID), descriptor.providedCapabilities());
    assertThrows(
        UnsupportedOperationException.class, () -> descriptor.providedCapabilities().clear());
  }

  @Test
  void descriptorRejectsBlankIdentityAndVersions() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new AnalysisProviderDescriptor(" ", "1", "1", Set.of(ID), Set.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new AnalysisProviderDescriptor("id", "", "1", Set.of(ID), Set.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new AnalysisProviderDescriptor("id", "1", "", Set.of(ID), Set.of()));
  }

  @Test
  void resultRequiresValueExactlyWhenReady() {
    var notReady = AnalysisResult.notReady(ID, TIME, TIME);
    assertEquals(Readiness.NOT_READY, notReady.readiness());
    assertNull(notReady.value());
    assertEquals(BigDecimal.ONE, AnalysisResult.ready(ID, TIME, BigDecimal.ONE, TIME).value());
    assertThrows(IllegalArgumentException.class, () -> AnalysisResult.ready(ID, TIME, null, TIME));
    assertThrows(
        IllegalArgumentException.class,
        () -> new AnalysisResult(ID, TIME, Readiness.NOT_READY, BigDecimal.ONE, TIME));
  }

  @Test
  void factoryCreatesInstancesThatReceiveSnapshotAndUpstreamResults() {
    var descriptor =
        new AnalysisProviderDescriptor("id", "1", AnalysisApi.CURRENT, Set.of(ID), Set.of());
    AnalysisProviderFactory factory =
        new AnalysisProviderFactory() {
          @Override
          public AnalysisProviderDescriptor descriptor() {
            return descriptor;
          }

          @Override
          public AnalysisInstance createInstance() {
            return (snapshot, upstream) ->
                List.of(
                    AnalysisResult.ready(
                        ID,
                        snapshot.watermark(),
                        upstream.get(ID).value(),
                        snapshot.publishedAt()));
          }
        };
    var bar =
        new CandleBar(
            "test",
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
    var snapshot = new MarketSnapshot(TIME, List.of(new BarClosed(bar)));
    var input = AnalysisResult.ready(ID, TIME, BigDecimal.ONE, TIME);
    assertEquals(descriptor, factory.descriptor());
    assertEquals(List.of(input), factory.createInstance().onSnapshot(snapshot, Map.of(ID, input)));
  }
}
