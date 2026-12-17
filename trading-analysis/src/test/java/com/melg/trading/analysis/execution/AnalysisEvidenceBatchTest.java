package com.melg.trading.analysis.execution;

import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.OUTPUT;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.TIME;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.descriptor;
import static com.melg.trading.analysis.execution.AnalysisExecutionFixture.snapshot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.execution.AnalysisExecutionFixture.ProviderFactory;
import com.melg.trading.analysis.registry.AnalysisProviderRegistry;
import com.melg.trading.core.analysis.AnalysisInstance;
import com.melg.trading.core.analysis.AnalysisResult;
import com.melg.trading.core.analysis.EvidenceResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AnalysisEvidenceBatchTest {
  @Test
  void emitsTypedEvidenceAlongsideReadyResultAndKeepsOriginalAvailability() {
    var instance =
        new AnalysisInstance() {
          @Override
          public List<AnalysisResult> onSnapshot(
              com.melg.trading.core.MarketSnapshot snapshot,
              Map<com.melg.trading.core.analysis.CapabilityId, AnalysisResult> upstream) {
            return List.of(
                AnalysisResult.ready(
                    OUTPUT, snapshot.watermark(), BigDecimal.ONE, snapshot.publishedAt()));
          }

          @Override
          public List<EvidenceResult> evidenceOnSnapshot(
              com.melg.trading.core.MarketSnapshot snapshot,
              Map<com.melg.trading.core.analysis.CapabilityId, AnalysisResult> upstream) {
            return List.of(
                new EvidenceResult(
                    OUTPUT,
                    snapshot.watermark(),
                    snapshot.publishedAt().minusSeconds(900),
                    "ev-1",
                    "CISD",
                    "LONG",
                    List.of(),
                    "parent",
                    "gen",
                    snapshot.watermark().plusSeconds(3600),
                    Map.of()));
          }
        };
    var consumer =
        new AnalysisConsumer(
            new AnalysisProviderRegistry(
                    List.of(new ProviderFactory(descriptor("p", OUTPUT, Set.of()), () -> instance)))
                .resolve());
    var batch = consumer.process(snapshot(TIME));
    assertEquals(1, batch.results().size());
    assertEquals(1, batch.evidence().size());
    assertEquals(TIME.minusSeconds(900), batch.evidence().getFirst().availableAt());
  }

  @Test
  void preservesOriginalEvidenceAvailabilityAcrossLaterWatermarks() {
    var original = TIME.minusSeconds(900);
    var instance =
        new AnalysisInstance() {
          @Override
          public List<AnalysisResult> onSnapshot(
              com.melg.trading.core.MarketSnapshot snapshot,
              Map<com.melg.trading.core.analysis.CapabilityId, AnalysisResult> upstream) {
            return List.of(
                AnalysisResult.ready(
                    OUTPUT, snapshot.watermark(), BigDecimal.ONE, snapshot.publishedAt()));
          }

          @Override
          public List<EvidenceResult> evidenceOnSnapshot(
              com.melg.trading.core.MarketSnapshot snapshot,
              Map<com.melg.trading.core.analysis.CapabilityId, AnalysisResult> upstream) {
            return List.of(
                new EvidenceResult(
                    OUTPUT,
                    snapshot.watermark(),
                    original,
                    "stable-evidence",
                    "CISD",
                    "LONG",
                    List.of(),
                    "parent",
                    "gen",
                    snapshot.watermark().plusSeconds(3600),
                    Map.of("level", "100")));
          }
        };
    var consumer =
        new AnalysisConsumer(
            new AnalysisProviderRegistry(
                    List.of(new ProviderFactory(descriptor("p", OUTPUT, Set.of()), () -> instance)))
                .resolve());
    var first = consumer.process(snapshot(TIME));
    var second = consumer.process(snapshot(TIME.plusSeconds(60)));
    assertEquals(original, first.evidence().getFirst().availableAt());
    assertEquals(original, second.evidence().getFirst().availableAt());
    assertEquals("stable-evidence", second.evidence().getFirst().evidenceId());
    assertEquals(TIME.plusSeconds(60), second.results().getFirst().availableAt());
    assertEquals(TIME.plusSeconds(60), second.results().getFirst().watermark());
  }

  @Test
  void evidenceWithNotReadyResultOrWrongCapabilityFails() {
    var notReady =
        new AnalysisInstance() {
          @Override
          public List<AnalysisResult> onSnapshot(
              com.melg.trading.core.MarketSnapshot snapshot,
              Map<com.melg.trading.core.analysis.CapabilityId, AnalysisResult> upstream) {
            return List.of(
                AnalysisResult.notReady(OUTPUT, snapshot.watermark(), snapshot.publishedAt()));
          }

          @Override
          public List<EvidenceResult> evidenceOnSnapshot(
              com.melg.trading.core.MarketSnapshot snapshot,
              Map<com.melg.trading.core.analysis.CapabilityId, AnalysisResult> upstream) {
            return List.of(
                new EvidenceResult(
                    OUTPUT,
                    snapshot.watermark(),
                    snapshot.watermark(),
                    "ev",
                    "CISD",
                    "LONG",
                    List.of(),
                    null,
                    null,
                    null,
                    Map.of()));
          }
        };
    var consumer =
        new AnalysisConsumer(
            new AnalysisProviderRegistry(
                    List.of(new ProviderFactory(descriptor("p", OUTPUT, Set.of()), () -> notReady)))
                .resolve());
    var failure = assertThrows(IllegalStateException.class, () -> consumer.process(snapshot(TIME)));
    assertTrue(failure.getMessage().contains("provider=p"));
    assertTrue(failure.getCause().getMessage().contains("READY"));
  }
}
