package com.melg.trading.analysis.execution;

import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.DEPENDENT;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.OUTPUT;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.TIME;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.consumer;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.descriptor;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.provider;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.snapshot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.execution.AnalysisExecutionFixture.ProviderFactory;
import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.analysis.AnalysisResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AnalysisConsumerRunTest {
  @Test
  void independentRunsHaveFreshStateAndAnInvariantPrefix() {
    var stateful =
        new ProviderFactory(
            descriptor("stateful", OUTPUT, Set.of()),
            () -> {
              var count = new AtomicInteger();
              return (snapshot, inputs) ->
                  List.of(
                      AnalysisResult.ready(
                          OUTPUT,
                          snapshot.watermark(),
                          BigDecimal.valueOf(count.incrementAndGet()),
                          snapshot.publishedAt()));
            });
    var plan = new AnalysisProviderRegistry(List.of(stateful)).resolve();
    var prefixRun = new AnalysisConsumer(plan);
    var snapshots = List.of(snapshot(TIME), snapshot(TIME.plusSeconds(60)));
    var prefix = snapshots.stream().map(prefixRun::onSnapshot).toList();

    var fullRun = new AnalysisConsumer(plan);
    var replayedPrefix = snapshots.stream().map(fullRun::onSnapshot).toList();
    fullRun.onSnapshot(snapshot(TIME.plusSeconds(120)));
    assertEquals(prefix, replayedPrefix);
    assertEquals(prefix, snapshots.stream().map(new AnalysisConsumer(plan)::onSnapshot).toList());
    assertThrows(IllegalArgumentException.class, () -> fullRun.onSnapshot(snapshot(TIME)));
  }

  @Test
  void providerFailurePropagatesOnceWithContextAndStopsExecution() {
    var calls = new AtomicInteger();
    var dependentCalls = new AtomicInteger();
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
    var downstream =
        provider(
            "downstream",
            DEPENDENT,
            Set.of(OUTPUT),
            (snapshot, inputs) -> {
              dependentCalls.incrementAndGet();
              return List.of();
            });
    var thrown =
        assertThrows(
            IllegalStateException.class,
            () -> consumer(upstream, downstream).onSnapshot(snapshot(TIME)));
    assertSame(failure, thrown.getCause());
    assertTrue(thrown.getMessage().contains("upstream"));
    assertTrue(thrown.getMessage().contains("output"));
    assertTrue(thrown.getMessage().contains(TIME.toString()));
    assertEquals(1, calls.get());
    assertEquals(0, dependentCalls.get());
  }
}
