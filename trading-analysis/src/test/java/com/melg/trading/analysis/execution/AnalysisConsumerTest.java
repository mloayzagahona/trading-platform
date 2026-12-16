package com.melg.trading.analysis.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.AnalysisApi;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisProviderDescriptor;
import com.melg.trading.core.analysis.AnalysisProviderFactory;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.AnalysisResultListener;
import com.melg.trading.core.analysis.CapabilityId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AnalysisConsumerTest {
  private static final CapabilityId OUTPUT = new CapabilityId("output");
  private static final Instant TIME = Instant.parse("2026-01-01T00:00:00Z");

  @Test
  void freshInstancesDoNotCarryStateBetweenRuns() {
    var descriptor =
        new AnalysisProviderDescriptor("test", "1", AnalysisApi.CURRENT, Set.of(OUTPUT), Set.of());
    AnalysisProviderFactory provider =
        new AnalysisProviderFactory() {
          @Override
          public AnalysisProviderDescriptor descriptor() {
            return descriptor;
          }

          @Override
          public AnalysisInstance createInstance() {
            return new AnalysisInstance() {
              private int count;

              @Override
              public List<AnalysisResult> onSnapshot(
                  MarketSnapshot snapshot, java.util.Map<CapabilityId, AnalysisResult> inputs) {
                return List.of(
                    AnalysisResult.ready(
                        OUTPUT,
                        snapshot.watermark(),
                        BigDecimal.valueOf(++count),
                        snapshot.publishedAt()));
              }
            };
          }
        };
    var plan = new AnalysisProviderRegistry(List.of(provider)).resolve();
    var first = new AnalysisConsumer(plan, (snapshot, results) -> {});
    var second = new AnalysisConsumer(plan, (snapshot, results) -> {});
    assertNotSame(first, second);
    assertEquals(first.onSnapshot(snapshot(TIME)), second.onSnapshot(snapshot(TIME)));
    assertEquals(
        first.onSnapshot(snapshot(TIME.plusSeconds(60))),
        second.onSnapshot(snapshot(TIME.plusSeconds(60))));
    assertThrows(IllegalArgumentException.class, () -> first.onSnapshot(snapshot(TIME)));
  }

  @Test
  void observesOrderedResultsAfterSnapshotCompletes() {
    var observed = new java.util.ArrayList<List<AnalysisResult>>();
    AnalysisResultListener listener = (snapshot, results) -> observed.add(results);
    var consumer =
        new AnalysisConsumer(
            new AnalysisProviderRegistry(
                    List.of(
                        provider(
                            "first",
                            OUTPUT,
                            Set.of(),
                            (snapshot, inputs) ->
                                List.of(
                                    AnalysisResult.notReady(
                                        OUTPUT, snapshot.watermark(), snapshot.publishedAt())))))
                .resolve(),
            listener);
    var results = consumer.onSnapshot(snapshot(TIME));
    assertEquals(List.of(results), observed);
  }

  @Test
  void deliversSameWatermarkInputsAndEnforcesReadiness() {
    var upstream =
        provider(
            "upstream",
            OUTPUT,
            Set.of(),
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.notReady(OUTPUT, snapshot.watermark(), snapshot.publishedAt())));
    var dependentId = new CapabilityId("dependent");
    var dependent =
        provider(
            "dependent",
            dependentId,
            Set.of(OUTPUT),
            (snapshot, inputs) -> {
              assertThrows(UnsupportedOperationException.class, inputs::clear);
              assertEquals(snapshot.watermark(), inputs.get(OUTPUT).watermark());
              return List.of(
                  AnalysisResult.notReady(
                      dependentId, snapshot.watermark(), snapshot.publishedAt()));
            });
    var consumer = consumer(upstream, dependent);
    assertEquals(2, consumer.onSnapshot(snapshot(TIME)).size());
    var violating =
        provider(
            "dependent",
            dependentId,
            Set.of(OUTPUT),
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.ready(
                        dependentId,
                        snapshot.watermark(),
                        BigDecimal.ONE,
                        snapshot.publishedAt())));
    assertThrows(
        IllegalStateException.class,
        () -> consumer(upstream, violating).onSnapshot(snapshot(TIME)));
  }

  @Test
  void rejectsResultsAvailableOutsideSnapshotDeliveryTimeBeforeCallingDependents() {
    var calls = new java.util.concurrent.atomic.AtomicInteger();
    var upstream =
        provider(
            "upstream",
            OUTPUT,
            Set.of(),
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.ready(
                        OUTPUT,
                        snapshot.watermark(),
                        BigDecimal.ONE,
                        snapshot.publishedAt().plusSeconds(10))));
    var dependentId = new CapabilityId("dependent");
    var dependent =
        provider(
            "dependent",
            dependentId,
            Set.of(OUTPUT),
            (snapshot, inputs) -> {
              calls.incrementAndGet();
              return List.of(
                  AnalysisResult.ready(
                      dependentId, snapshot.watermark(), BigDecimal.ONE, snapshot.publishedAt()));
            });
    assertThrows(
        IllegalStateException.class,
        () -> consumer(upstream, dependent).onSnapshot(snapshot(TIME)));
    assertEquals(0, calls.get());
    var early =
        provider(
            "early",
            OUTPUT,
            Set.of(),
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.ready(
                        OUTPUT,
                        snapshot.watermark(),
                        BigDecimal.ONE,
                        snapshot.publishedAt().minusSeconds(1))));
    assertThrows(
        IllegalStateException.class, () -> consumer(early, dependent).onSnapshot(snapshot(TIME)));
    assertEquals(0, calls.get());
  }

  @Test
  void acceptsReadyDependentsAndRejectsInvalidOutputs() {
    var upstream =
        provider(
            "upstream",
            OUTPUT,
            Set.of(),
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.ready(
                        OUTPUT, snapshot.watermark(), BigDecimal.ONE, snapshot.publishedAt())));
    var dependentId = new CapabilityId("dependent");
    var dependent =
        provider(
            "dependent",
            dependentId,
            Set.of(OUTPUT),
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.ready(
                        dependentId,
                        snapshot.watermark(),
                        inputs.get(OUTPUT).value(),
                        snapshot.publishedAt())));
    assertEquals(2, consumer(upstream, dependent).onSnapshot(snapshot(TIME)).size());
    var missing = provider("missing", OUTPUT, Set.of(), (snapshot, inputs) -> List.of());
    assertThrows(IllegalStateException.class, () -> consumer(missing).onSnapshot(snapshot(TIME)));
    var wrongTime =
        provider(
            "wrong",
            OUTPUT,
            Set.of(),
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.ready(
                        OUTPUT, snapshot.watermark().plusSeconds(1), BigDecimal.ONE, TIME)));
    assertThrows(IllegalStateException.class, () -> consumer(wrongTime).onSnapshot(snapshot(TIME)));
  }

  @Test
  void providerFailurePropagatesOnceWithContextAndStopsExecution() {
    var calls = new java.util.concurrent.atomic.AtomicInteger();
    var dependentCalls = new java.util.concurrent.atomic.AtomicInteger();
    var observed = new java.util.concurrent.atomic.AtomicInteger();
    var failure = new IllegalArgumentException("fixture failure");
    var upstream =
        provider(
            "upstream",
            OUTPUT,
            Set.of(),
            (snapshot, inputs) -> {
              calls.incrementAndGet();
              throw failure;
            });
    var downstreamId = new CapabilityId("dependent");
    var downstream =
        provider(
            "downstream",
            downstreamId,
            Set.of(OUTPUT),
            (snapshot, inputs) -> {
              dependentCalls.incrementAndGet();
              return List.of();
            });
    var thrown =
        assertThrows(
            IllegalStateException.class,
            () ->
                new AnalysisConsumer(
                        new AnalysisProviderRegistry(List.of(upstream, downstream)).resolve(),
                        (snapshot, results) -> observed.incrementAndGet())
                    .onSnapshot(snapshot(TIME)));
    assertEquals(failure, thrown.getCause());
    assertTrue(thrown.getMessage().contains("upstream"));
    assertTrue(thrown.getMessage().contains("output"));
    assertTrue(thrown.getMessage().contains(TIME.toString()));
    assertEquals(1, calls.get());
    assertEquals(0, dependentCalls.get());
    assertEquals(0, observed.get());
  }

  @Test
  void identicalRunsAndExtendedPrefixesHaveIdenticalResults() {
    AnalysisProviderFactory stateful =
        new AnalysisProviderFactory() {
          private final AnalysisProviderDescriptor descriptor =
              new AnalysisProviderDescriptor(
                  "stateful", "1", AnalysisApi.CURRENT, Set.of(OUTPUT), Set.of());

          @Override
          public AnalysisProviderDescriptor descriptor() {
            return descriptor;
          }

          @Override
          public AnalysisInstance createInstance() {
            return new AnalysisInstance() {
              private int count;

              @Override
              public List<AnalysisResult> onSnapshot(
                  MarketSnapshot snapshot, Map<CapabilityId, AnalysisResult> inputs) {
                return List.of(
                    AnalysisResult.ready(
                        OUTPUT,
                        snapshot.watermark(),
                        BigDecimal.valueOf(++count),
                        snapshot.publishedAt()));
              }
            };
          }
        };
    var first = consumer(stateful);
    var second = consumer(stateful);
    var prefix =
        List.of(first.onSnapshot(snapshot(TIME)), first.onSnapshot(snapshot(TIME.plusSeconds(60))));
    var replayedPrefix =
        List.of(
            second.onSnapshot(snapshot(TIME)), second.onSnapshot(snapshot(TIME.plusSeconds(60))));
    second.onSnapshot(snapshot(TIME.plusSeconds(120)));
    assertEquals(prefix, replayedPrefix);
    var third = consumer(stateful);
    assertEquals(
        prefix,
        List.of(
            third.onSnapshot(snapshot(TIME)), third.onSnapshot(snapshot(TIME.plusSeconds(60)))));
  }

  private static AnalysisConsumer consumer(AnalysisProviderFactory... providers) {
    return new AnalysisConsumer(
        new AnalysisProviderRegistry(List.of(providers)).resolve(), (snapshot, results) -> {});
  }

  private static AnalysisProviderFactory provider(
      String id, CapabilityId output, Set<CapabilityId> required, AnalysisInstance instance) {
    var descriptor =
        new AnalysisProviderDescriptor(id, "1", AnalysisApi.CURRENT, Set.of(output), required);
    return new AnalysisProviderFactory() {
      @Override
      public AnalysisProviderDescriptor descriptor() {
        return descriptor;
      }

      @Override
      public AnalysisInstance createInstance() {
        return instance;
      }
    };
  }

  private static MarketSnapshot snapshot(Instant end) {
    var bar =
        new CandleBar(
            "test",
            Timeframe.MINUTE_1,
            end.minusSeconds(60),
            end,
            end,
            0,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            1,
            false);
    return new MarketSnapshot(end, List.of(new BarClosed(bar)));
  }
}
