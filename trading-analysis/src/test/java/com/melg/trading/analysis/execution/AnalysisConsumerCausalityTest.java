package com.melg.trading.analysis.execution;

import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.DEPENDENT;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.OUTPUT;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.TIME;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.consumer;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.provider;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.snapshot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.CapabilityId;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AnalysisConsumerCausalityTest {
  @Test
  void deliversImmutableSameWatermarkInputsAndEnforcesReadiness() {
    var upstream =
        provider(
            "upstream",
            OUTPUT,
            Set.of(),
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.notReady(OUTPUT, snapshot.watermark(), snapshot.publishedAt())));
    var dependent =
        provider(
            "dependent",
            DEPENDENT,
            Set.of(OUTPUT),
            (snapshot, inputs) -> {
              assertThrows(UnsupportedOperationException.class, inputs::clear);
              assertEquals(snapshot.watermark(), inputs.get(OUTPUT).watermark());
              return List.of(
                  AnalysisResult.notReady(DEPENDENT, snapshot.watermark(), snapshot.publishedAt()));
            });
    assertEquals(2, consumer(upstream, dependent).onSnapshot(snapshot(TIME)).size());

    var violating =
        provider(
            "dependent",
            DEPENDENT,
            Set.of(OUTPUT),
            (snapshot, inputs) -> ready(DEPENDENT, snapshot));
    assertThrows(
        IllegalStateException.class,
        () -> consumer(upstream, violating).onSnapshot(snapshot(TIME)));
  }

  @Test
  void acceptsReadyDependents() {
    var upstream =
        provider("upstream", OUTPUT, Set.of(), (snapshot, inputs) -> ready(OUTPUT, snapshot));
    var dependent =
        provider(
            "dependent",
            DEPENDENT,
            Set.of(OUTPUT),
            (snapshot, inputs) ->
                List.of(
                    AnalysisResult.ready(
                        DEPENDENT,
                        snapshot.watermark(),
                        inputs.get(OUTPUT).value(),
                        snapshot.publishedAt())));
    assertEquals(2, consumer(upstream, dependent).onSnapshot(snapshot(TIME)).size());
  }

  @Test
  void rejectsEarlyAndDelayedResultsBeforeCallingDependents() {
    var calls = new AtomicInteger();
    var dependent =
        provider(
            "dependent",
            DEPENDENT,
            Set.of(OUTPUT),
            (snapshot, inputs) -> {
              calls.incrementAndGet();
              return ready(DEPENDENT, snapshot);
            });
    for (long offset : List.of(-1L, 10L)) {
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
                          snapshot.publishedAt().plusSeconds(offset))));
      assertThrows(
          IllegalStateException.class,
          () -> consumer(upstream, dependent).onSnapshot(snapshot(TIME)));
      assertEquals(0, calls.get());
    }
  }

  @Test
  void rejectsMissingResultsAndWrongWatermarks() {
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

  private static List<AnalysisResult> ready(CapabilityId capability, MarketSnapshot snapshot) {
    return List.of(
        AnalysisResult.ready(
            capability, snapshot.watermark(), BigDecimal.ONE, snapshot.publishedAt()));
  }
}
