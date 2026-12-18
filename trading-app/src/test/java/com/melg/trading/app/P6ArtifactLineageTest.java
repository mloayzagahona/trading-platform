package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.analysis.AnalysisBatchListener;
import com.melg.trading.core.analysis.EvidenceResult;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Parsed artifact joins for every P4 order role and listener source-bar evidence. */
class P6ArtifactLineageTest {
  @TempDir Path results;

  @Test
  void knownAnswerRunLinksEveryOrderThroughRiskIntentAndListenerEvidence() throws Exception {
    var evidence = new ArrayList<EvidenceResult>();
    var app = TradingApplication.application();
    app.addInitializers(context -> {
      AnalysisBatchListener listener = batch -> evidence.addAll(batch.evidence());
      context.getBeanFactory().registerSingleton("p6LineageEvidence", listener);
    });
    try (var context = app.run(P4FixtureReplayTest.p4Args(results, "2026-03-09T14:02:00Z"))) {
      assertTrue(context.isActive());
    }
    Path run = results.resolve("run-0001");
    assertLineage(run, evidence);
    var orders = P6Csv.read(run.resolve("orders.csv"));
    assertEquals(
        java.util.Set.of("ENTRY", "EXIT", "PROTECTIVE_STOP", "PROTECTIVE_TARGET"),
        orders.stream().map(row -> row.get("role")).collect(Collectors.toSet()));
  }

  static void assertLineage(Path run, List<EvidenceResult> listenerEvidence) throws IOException {
    var signals = indexByIntent(P6Csv.read(run.resolve("signals.csv")));
    var rejected = indexByIntent(P6Csv.read(run.resolve("rejected-signals.csv")));
    var orders = P6Csv.read(run.resolve("orders.csv"));
    var fills = P6Csv.read(run.resolve("fills.csv"));
    var evidenceById = new LinkedHashMap<String, List<EvidenceResult>>();
    for (EvidenceResult item : listenerEvidence) {
      evidenceById.computeIfAbsent(item.evidenceId(), ignored -> new ArrayList<>()).add(item);
    }

    var ordersById = new LinkedHashMap<String, P6Csv.Row>();
    for (P6Csv.Row order : orders) {
      String key = key(order.get("profile_id"), order.get("intent_id"));
      P6Csv.Row signal = signals.get(key);
      assertNotNull(signal, "missing signal for order " + order.get("order_id"));
      assertFalse(rejected.containsKey(key), "order references rejected intent " + key);
      assertEquals(signal.get("risk_decision_id"), order.get("risk_decision_id"), key);
      assertEquals(signal.list("evidence_ids"), order.list("evidence_ids"), key);
      assertFalse(order.list("evidence_ids").isEmpty(), key);
      for (String evidenceId : order.list("evidence_ids")) {
        var matches = evidenceById.getOrDefault(evidenceId, List.of());
        assertFalse(matches.isEmpty(), "unresolved evidence " + evidenceId + " for " + key);
        assertTrue(
            matches.stream().anyMatch(item -> !item.sourceBars().isEmpty()),
            "no source bars for " + evidenceId);
      }
      assertNull(ordersById.put(order.get("order_id"), order), "duplicate order ID");
    }
    var fillsById = new LinkedHashMap<String, P6Csv.Row>();
    for (P6Csv.Row fill : fills) {
      P6Csv.Row order = ordersById.get(fill.get("order_id"));
      assertNotNull(order, "fill references missing order " + fill.get("order_id"));
      assertEquals(order.get("intent_id"), fill.get("intent_id"));
      assertEquals(order.get("risk_decision_id"), fill.get("risk_decision_id"));
      assertEquals(order.get("profile_id"), fill.get("profile_id"));
      assertNull(fillsById.put(fill.get("fill_id"), fill), "duplicate fill ID");
    }
    for (P6Csv.Row trade : P6Csv.read(run.resolve("trades.csv"))) {
      assertNotEquals(trade.get("entry_fill_id"), trade.get("exit_fill_id"));
      P6Csv.Row entry = fillsById.get(trade.get("entry_fill_id"));
      P6Csv.Row exit = fillsById.get(trade.get("exit_fill_id"));
      assertNotNull(entry, "trade references missing entry fill " + trade.get("trade_id"));
      assertNotNull(exit, "trade references missing exit fill " + trade.get("trade_id"));
      assertEquals(trade.get("intent_id"), entry.get("intent_id"));
      assertEquals(trade.get("risk_decision_id"), entry.get("risk_decision_id"));
      assertEquals(trade.get("profile_id"), entry.get("profile_id"));
      assertEquals(trade.get("intent_id"), exit.get("intent_id"));
      assertEquals(trade.get("risk_decision_id"), exit.get("risk_decision_id"));
      assertEquals(trade.get("profile_id"), exit.get("profile_id"));
    }
  }

  private static Map<String, P6Csv.Row> indexByIntent(List<P6Csv.Row> rows) {
    var indexed = new LinkedHashMap<String, P6Csv.Row>();
    for (P6Csv.Row row : rows) {
      String key = key(row.get("profile_id"), row.get("intent_id"));
      assertFalse(indexed.containsKey(key), "duplicate artifact row " + key);
      indexed.put(key, row);
    }
    return indexed;
  }

  private static String key(String profileId, String intentId) {
    return profileId + "|" + intentId;
  }
}
