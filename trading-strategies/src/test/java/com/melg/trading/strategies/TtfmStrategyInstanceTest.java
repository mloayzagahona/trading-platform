package com.melg.trading.strategies;

import static com.melg.trading.strategies.TtfmStrategyTestSupport.BIAS_AVAILABLE;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.DECISION;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.EXPIRY;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.SESSION_END;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.WARM;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.alignment;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.bias;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.biasOnlyInput;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.biasWithId;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.cisd;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.cisdWithId;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.context;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.contextWithId;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.decisionInput;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.input;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.instance;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.objective;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.report;
import static com.melg.trading.strategies.TtfmStrategyTestSupport.wick;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.strategy.EvidenceClassification;
import com.melg.trading.core.strategy.ExecutionReportType;
import com.melg.trading.core.strategy.ProtectiveAction;
import com.melg.trading.core.strategy.StrategyDecision;
import com.melg.trading.core.strategy.StrategyOutcome;
import com.melg.trading.core.strategy.StrategyState;
import com.melg.trading.core.strategy.TradeIntent;
import com.melg.trading.core.strategy.TtfmCapabilities;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TtfmStrategyInstanceTest {
  @Test
  void insufficientDailyLookbackReportsNotReadyAndBlocksEntry() {
    var instance = instance();
    var evidence = new ArrayList<>(TtfmStrategyTestSupport.standardEvidence(DECISION));
    evidence.removeIf(e -> e.capabilityId().equals(TtfmCapabilities.BIAS));

    var outcome = instance.onSnapshot(input(DECISION, evidence, List.of(), "101.00"));

    assertTrue(outcome.intents().isEmpty());
    assertTrue(outcome.protectiveRequests().isEmpty());
    assertTrue(
        outcome.decisions().stream().noneMatch(d -> d.nextState() == StrategyState.ENTRY_ARMED));
    assertTrue(
        outcome.evidence().stream()
            .anyMatch(e ->
                e.capabilityId().equals(TtfmCapabilities.BIAS)
                    && e.classification() == EvidenceClassification.INSUFFICIENT_HISTORY));
  }

  @Test
  void warmupSuppressesEntriesAndPreservesCausalStateAtBoundary() {
    var instance = instance();
    var biasWarmup =
        instance.onSnapshot(
            input(BIAS_AVAILABLE, List.of(bias(BIAS_AVAILABLE)), List.of(), "101.00", true));
    assertTrue(biasWarmup.intents().isEmpty());
    assertTrue(
        biasWarmup.decisions().stream()
            .anyMatch(d -> d.nextState() == StrategyState.BIAS_CONFIRMED));
    var sessionBoundaryWarmup =
        instance.onSnapshot(input(WARM, List.of(bias(WARM)), List.of(), "101.00", true));
    assertTrue(
        sessionBoundaryWarmup.decisions().stream()
            .anyMatch(d -> d.nextState() == StrategyState.WICK_MONITORING));
    var warmupEvidence =
        List.of(
            bias(DECISION),
            wick(DECISION),
            context(DECISION),
            cisd(DECISION, "101.50", "100.00"),
            alignment(DECISION, EXPIRY.toString()),
            objective(DECISION, "106.00"));
    var warmupDecision =
        instance.onSnapshot(input(DECISION, warmupEvidence, List.of(), "101.00", true));
    assertTrue(warmupDecision.intents().isEmpty());
    assertTrue(warmupDecision.protectiveRequests().isEmpty());
    assertTrue(warmupDecision.targetModifications().isEmpty());
    assertTrue(
        warmupDecision.decisions().stream()
            .noneMatch(d -> d.nextState() == StrategyState.ENTRY_ARMED));
    assertTrue(
        warmupDecision.decisions().stream()
            .anyMatch(d -> d.nextState() == StrategyState.PROFILE_MONITORING));

    Instant boundary = Instant.parse("2026-03-09T10:01:00Z");
    var boundaryEvidence =
        List.of(
            bias(boundary),
            wick(boundary),
            context(boundary),
            cisd(boundary, "101.50", "100.00"),
            alignment(boundary, EXPIRY.toString()),
            objective(boundary, "106.00"));
    var boundaryOutcome =
        instance.onSnapshot(input(boundary, boundaryEvidence, List.of(), "101.00"));
    assertEquals(1, boundaryOutcome.intents().size());
    TradeIntent intent = boundaryOutcome.intents().getFirst();
    assertEquals(boundary, intent.availableAt());
    assertTrue(intent.evidenceIds().contains(TtfmStrategyTestSupport.BIAS_ID));
    assertTrue(
        boundaryOutcome.decisions().stream()
            .anyMatch(d -> d.nextState() == StrategyState.ENTRY_ARMED));
    assertTrue(
        boundaryOutcome.evidence().stream()
            .anyMatch(e ->
                e.capabilityId().equals(TtfmCapabilities.BIAS)
                    && e.classification() == EvidenceClassification.MATCH));
  }

  @Test
  void missingProtectedSwingContextPreventsEntryAuthorization() {
    var instance = instance();
    armWarmup(instance);
    var evidence = new ArrayList<>(TtfmStrategyTestSupport.standardEvidence(DECISION));
    evidence.removeIf(
        e -> e.capabilityId().equals(com.melg.trading.core.strategy.TtfmCapabilities.CONTEXT));

    var outcome = instance.onSnapshot(input(DECISION, evidence, List.of(), "101.00"));

    assertTrue(outcome.intents().isEmpty());
    assertTrue(
        outcome.decisions().stream().noneMatch(d -> d.nextState() == StrategyState.ENTRY_ARMED));
  }

  @Test
  void geometryAndRoomBoundaries() {
    var passing = instance();
    var outcome = arm(passing, "101.50", "100.00", "106.00", EXPIRY.toString());
    assertEquals(1, outcome.intents().size());
    TradeIntent intent = outcome.intents().getFirst();
    assertEquals(new BigDecimal("102.00"), intent.entryPrice());
    assertEquals(new BigDecimal("100.00"), intent.stopPrice());
    assertEquals(new BigDecimal("106.00"), intent.targetPrice());
    assertEquals(EXPIRY, intent.expiresAt());
    assertEquals(
        List.of("WICK_CONFIRMED", "PROFILE_MONITORING", "CONTINUATION_CONFIRMED", "ENTRY_ARMED"),
        outcome.decisions().stream()
            .filter(d -> d.watermark().equals(DECISION))
            .map(d -> d.nextState().name())
            .toList());

    var insufficient = instance();
    var rejected = arm(insufficient, "101.50", "100.00", "105.75", EXPIRY.toString());
    assertTrue(rejected.intents().isEmpty());
    assertTrue(
        rejected.decisions().stream()
            .anyMatch(d ->
                d.outcome().equals("REJECTED")
                    && d.reason().equals("insufficient objective room")));

    var minStop = instance();
    var stopOutcome = arm(minStop, "101.50", "100.25", "106.00", EXPIRY.toString());
    assertTrue(stopOutcome.intents().isEmpty());
    assertTrue(
        stopOutcome.decisions().stream().anyMatch(d -> d.reason().equals("minimum stop not met")));
  }

  @Test
  void emitsIntentsForConfiguredContractTickAndQuantity() {
    var config =
        TtfmProfileConfig.forInstrument(
            TtfmProfileConfig.PROFILE_ID, "CUSTOM-CONTRACT", new BigDecimal("0.05"), 2);
    var instance = instance(config, SESSION_END);
    var outcome = arm(instance, "101.50", "100.00", "106.00", EXPIRY.toString());
    assertEquals(1, outcome.intents().size());
    assertEquals("CUSTOM-CONTRACT", outcome.intents().getFirst().contractId());
    assertEquals(2, outcome.intents().getFirst().quantity());
  }

  @Test
  void staleTriggerRejectsBeforeArmingButPostArmingTouchDoesNotCancel() {
    // The decision snapshot's M1 bar high equals the trigger 102.00 -> stale reuse.
    var staleInput =
        input(
            DECISION,
            List.of(
                bias(DECISION),
                wick(DECISION),
                context(DECISION),
                cisd(DECISION, "101.50", "100.00"),
                alignment(DECISION, EXPIRY.toString()),
                objective(DECISION, "106.00")),
            List.of(),
            "102.00");
    var stale = instance();
    armWarmup(stale);
    var rejected = stale.onSnapshot(staleInput);
    assertTrue(rejected.intents().isEmpty());
    assertTrue(
        rejected.decisions().stream().anyMatch(d -> d.reason().equals("stale trigger reuse")));
    // Post-arming touch in a later M1 bar does not retroactively cancel the armed intention.
    var passing = instance();
    var armed = arm(passing, "101.50", "100.00", "106.00", EXPIRY.toString());
    var later =
        passing.onSnapshot(
            input(
                Instant.parse("2026-03-09T10:01:00Z"),
                List.of(
                    bias(Instant.parse("2026-03-09T10:01:00Z")),
                    wick(Instant.parse("2026-03-09T10:01:00Z")),
                    context(Instant.parse("2026-03-09T10:01:00Z")),
                    cisd(Instant.parse("2026-03-09T10:01:00Z"), "101.50", "100.00"),
                    alignment(Instant.parse("2026-03-09T10:01:00Z"), EXPIRY.toString()),
                    objective(Instant.parse("2026-03-09T10:01:00Z"), "106.00")),
                List.of(),
                "102.00"));
    assertEquals(1, armed.intents().size());
    assertTrue(later.intents().isEmpty());
    assertTrue(later.protectiveRequests().isEmpty());
  }

  @Test
  void expiryCisdCloseBackWickBreachAlignmentAndBiasLossCancelPendingEntry() {
    for (String variant : List.of("expiry", "cisd", "wick", "alignment", "bias")) {
      var instance = instance();
      var armed = arm(instance, "101.50", "100.00", "106.00", EXPIRY.toString());
      String intentId = armed.intents().getFirst().intentId();
      StrategyOutcome outcome;
      if (variant.equals("expiry")) {
        outcome = instance.onSnapshot(input(EXPIRY, List.of(), List.of(), "101.00"));
      } else {
        Instant next = Instant.parse("2026-03-09T10:01:00Z");
        List<com.melg.trading.core.analysis.EvidenceResult> evidence =
            new ArrayList<>(
                List.of(
                    bias(next),
                    wick(next),
                    context(next),
                    cisd(next, "101.50", "100.00"),
                    alignment(next, EXPIRY.toString()),
                    objective(next, "106.00")));
        switch (variant) {
          case "cisd" ->
              evidence.removeIf(e ->
                  e.capabilityId().value().equals("ttfm.cisd.v1")
                      || e.capabilityId().value().equals("ttfm.context.v1"));
          case "wick" -> evidence.removeIf(e -> e.capabilityId().value().equals("ttfm.wick.v1"));
          case "alignment" ->
              evidence.removeIf(e -> e.capabilityId().value().equals("ttfm.alignment.v1"));
          case "bias" -> evidence.clear();
          default -> {}
        }
        outcome = instance.onSnapshot(input(next, evidence, List.of(), "101.00"));
      }
      String expectedReason =
          switch (variant) {
            case "expiry" -> "entry expired";
            case "cisd" -> "CISD close-back";
            case "wick" -> "wick breached";
            case "alignment" -> "invalid alignment";
            default -> "bias invalidated";
          };
      assertTrue(
          outcome.protectiveRequests().stream()
              .anyMatch(p ->
                  p.action() == ProtectiveAction.CANCEL_ENTRY
                      && p.targetIntentId().equals(intentId)
                      && p.reason().equals(expectedReason)),
          variant + " " + outcome.protectiveRequests());
      assertTrue(
          outcome.decisions().stream().anyMatch(d -> d.nextState() == StrategyState.CANCEL_PENDING),
          variant);
    }
  }

  @Test
  void t20UnassociatedCisdMissingObjectiveAndCutoffRejectWithoutFallback() {
    var unassociated = instance();
    armWarmup(unassociated);
    var unassociatedEvidence =
        List.of(
            bias(DECISION),
            wick(DECISION),
            context(DECISION),
            cisd(DECISION, "101.50", "100.00"),
            alignment(
                DECISION,
                TtfmStrategyTestSupport.ALIGNMENT_ID,
                "cisd:long:other",
                EXPIRY.toString()),
            objective(DECISION, "106.00"));
    var unassociatedOutcome =
        unassociated.onSnapshot(input(DECISION, unassociatedEvidence, List.of(), "101.00"));
    assertTrue(unassociatedOutcome.intents().isEmpty());
    assertTrue(
        unassociatedOutcome.decisions().stream()
            .noneMatch(d -> d.nextState() == StrategyState.ENTRY_ARMED));
    assertTrue(
        unassociatedOutcome.decisions().stream()
            .anyMatch(d -> d.nextState() == StrategyState.PROFILE_MONITORING));

    var missingObjective = instance();
    armWarmup(missingObjective);
    var missingObjectiveEvidence =
        List.of(
            bias(DECISION),
            wick(DECISION),
            context(DECISION),
            cisd(DECISION, "101.50", "100.00"),
            alignment(DECISION, EXPIRY.toString()));
    var missingOutcome =
        missingObjective.onSnapshot(input(DECISION, missingObjectiveEvidence, List.of(), "101.00"));
    assertTrue(missingOutcome.intents().isEmpty());
    assertTrue(
        missingOutcome.decisions().stream()
            .anyMatch(
                d -> d.outcome().equals("REJECTED") && d.reason().equals("no eligible objective")));
    assertTrue(
        missingOutcome.decisions().stream()
            .noneMatch(d -> d.nextState() == StrategyState.ENTRY_ARMED));

    var consumedBeforeArming = instance();
    armWarmup(consumedBeforeArming);
    consumedBeforeArming.onSnapshot(
        input(
            DECISION, List.of(bias(DECISION), objective(DECISION, "106.00")), List.of(), "101.00"));
    Instant after = Instant.parse("2026-03-09T10:01:00Z");
    var consumedOutcome =
        consumedBeforeArming.onSnapshot(
            input(
                after,
                List.of(
                    bias(after),
                    wick(after),
                    context(after),
                    cisd(after, "101.50", "100.00"),
                    alignment(after, EXPIRY.toString())),
                List.of(),
                "101.00"));
    assertTrue(consumedOutcome.intents().isEmpty());
    assertTrue(
        consumedOutcome.decisions().stream()
            .anyMatch(
                d -> d.outcome().equals("REJECTED") && d.reason().equals("no eligible objective")));

    var consumedAfterArming = instance();
    var armed = arm(consumedAfterArming, "101.50", "100.00", "106.00", EXPIRY.toString());
    assertEquals(1, armed.intents().size());
    String intentId = armed.intents().getFirst().intentId();
    var cancelOutcome =
        consumedAfterArming.onSnapshot(
            input(
                after,
                List.of(
                    bias(after),
                    wick(after),
                    context(after),
                    cisd(after, "101.50", "100.00"),
                    alignment(after, EXPIRY.toString())),
                List.of(),
                "101.00"));
    assertTrue(
        cancelOutcome.protectiveRequests().stream()
            .anyMatch(p ->
                p.action() == ProtectiveAction.CANCEL_ENTRY
                    && p.targetIntentId().equals(intentId)
                    && p.reason().equals("objective consumed")));
    assertTrue(
        cancelOutcome.decisions().stream()
            .anyMatch(d ->
                d.nextState() == StrategyState.CANCEL_PENDING
                    && d.reason().equals("objective consumed")));

    var cutoffInstance = instance();
    armWarmup(cutoffInstance);
    Instant cutoff = EXPIRY;
    var cutoffEvidence =
        List.of(
            bias(cutoff),
            wick(cutoff),
            context(cutoff),
            cisd(cutoff, "101.50", "100.00"),
            alignment(cutoff, "2026-03-09T18:00:00Z"),
            objective(cutoff, "106.00"));
    var cutoffOutcome =
        cutoffInstance.onSnapshot(input(cutoff, cutoffEvidence, List.of(), "101.00"));
    assertTrue(cutoffOutcome.intents().isEmpty());
    assertTrue(
        cutoffOutcome.decisions().stream()
            .anyMatch(
                d -> d.outcome().equals("REJECTED") && d.reason().equals("no remaining time")));
    assertTrue(
        cutoffOutcome.decisions().stream()
            .noneMatch(d -> d.nextState() == StrategyState.ENTRY_ARMED));
  }

  @Test
  void flattenDeadlineCancelsPendingEntryAndRequestsExitForOpenPosition() {
    Instant earlyClose = Instant.parse("2026-03-09T13:00:00Z");
    var pending = instance(earlyClose, DECISION);
    var armed = arm(pending, "101.50", "100.00", "106.00", EXPIRY.toString());
    assertEquals(1, armed.intents().size());
    Instant deadline = Instant.parse("2026-03-09T12:59:00Z");
    var cancelled =
        pending.onSnapshot(
            input(
                deadline,
                List.of(
                    bias(deadline),
                    wick(deadline),
                    context(deadline),
                    cisd(deadline, "101.50", "100.00"),
                    alignment(deadline, EXPIRY.toString()),
                    objective(deadline, "106.00")),
                List.of(),
                "101.00"));
    assertTrue(
        cancelled.protectiveRequests().stream()
            .anyMatch(p ->
                p.action() == ProtectiveAction.CANCEL_ENTRY
                    && p.reason().equals("flatten deadline")));
    assertTrue(
        cancelled.decisions().stream()
            .anyMatch(d -> d.nextState() == StrategyState.CANCEL_PENDING));

    var open = instance(earlyClose, DECISION);
    var armedOpen = arm(open, "101.50", "100.00", "106.00", EXPIRY.toString());
    String intentId = armedOpen.intents().getFirst().intentId();
    var filled =
        open.onSnapshot(
            input(
                Instant.parse("2026-03-09T10:01:00Z"),
                List.of(
                    bias(Instant.parse("2026-03-09T10:01:00Z")),
                    wick(Instant.parse("2026-03-09T10:01:00Z")),
                    context(Instant.parse("2026-03-09T10:01:00Z")),
                    cisd(Instant.parse("2026-03-09T10:01:00Z"), "101.50", "100.00"),
                    alignment(Instant.parse("2026-03-09T10:01:00Z"), EXPIRY.toString()),
                    objective(Instant.parse("2026-03-09T10:01:00Z"), "106.00")),
                List.of(
                    report(
                        "fill-1",
                        intentId,
                        ExecutionReportType.FULL_FILL,
                        "102.00",
                        null,
                        Instant.parse("2026-03-09T10:01:00Z"))),
                "101.00"));
    assertTrue(filled.decisions().stream().anyMatch(d -> d.nextState() == StrategyState.IN_TRADE));
    var exit =
        open.onSnapshot(
            input(
                deadline,
                List.of(
                    bias(deadline),
                    wick(deadline),
                    context(deadline),
                    cisd(deadline, "101.50", "100.00"),
                    alignment(deadline, EXPIRY.toString()),
                    objective(deadline, "106.00")),
                List.of(),
                "101.00"));
    assertTrue(
        exit.protectiveRequests().stream()
            .anyMatch(p ->
                p.action() == ProtectiveAction.EXIT_POSITION
                    && p.reason().equals("flatten deadline")));
    assertTrue(
        exit.decisions().stream().anyMatch(d -> d.nextState() == StrategyState.EXIT_PENDING));
    var flat =
        open.onSnapshot(
            input(
                earlyClose,
                List.of(),
                List.of(
                    report(
                        "flat-1",
                        intentId,
                        ExecutionReportType.FLAT_CONFIRMED,
                        null,
                        "flatten",
                        earlyClose)),
                "101.00"));
    assertTrue(flat.decisions().stream().anyMatch(d -> d.nextState() == StrategyState.DONE));
  }

  @Test
  void rejectionConsumesSetupButNotFillAllowanceAndFreshEvidenceCanSubmit() {
    var instance = instance();
    var armed = arm(instance, "101.50", "100.00", "106.00", EXPIRY.toString());
    String intentId = armed.intents().getFirst().intentId();
    Instant next = Instant.parse("2026-03-09T10:01:00Z");
    var evidence = TtfmStrategyTestSupport.standardEvidence(next);
    var rejected =
        instance.onSnapshot(
            input(
                next,
                evidence,
                List.of(
                    report(
                        "rej-1",
                        intentId,
                        ExecutionReportType.REJECTED,
                        null,
                        "risk rejected",
                        next)),
                "101.00"));
    assertTrue(rejected.intents().isEmpty());
    assertTrue(
        rejected.decisions().stream()
            .anyMatch(d -> d.outcome().equals("REJECTED") && d.reason().equals("risk rejected")));
    var duplicateRejected =
        instance.onSnapshot(
            input(
                next.plusSeconds(60),
                TtfmStrategyTestSupport.standardEvidence(next.plusSeconds(60)),
                List.of(
                    report(
                        "rej-1",
                        intentId,
                        ExecutionReportType.REJECTED,
                        null,
                        "risk rejected",
                        next.plusSeconds(60))),
                "101.00"));
    assertTrue(
        duplicateRejected.decisions().stream().noneMatch(d -> d.outcome().equals("REJECTED")));
    // Same structural evidence at a later watermark must not resubmit.
    Instant w1 = Instant.parse("2026-03-09T10:02:00Z");
    var same =
        instance.onSnapshot(
            input(w1, TtfmStrategyTestSupport.standardEvidence(w1), List.of(), "101.00"));
    assertTrue(same.intents().isEmpty());
    // Fresh qualifying continuation evidence may submit under the same bias.
    Instant w2 = Instant.parse("2026-03-09T10:03:00Z");
    String freshContext = "context:long:fresh";
    String freshCisd = "cisd:long:fresh";
    String freshAlignment = "alignment:long:fresh";
    var freshEvidence =
        List.of(
            bias(w2),
            wick(w2),
            contextWithId(w2, freshContext),
            cisdWithId(w2, freshCisd, freshContext, "101.50", "100.00"),
            alignment(w2, freshAlignment, freshCisd, EXPIRY.toString()),
            objective(w2, "106.00"));
    var fresh = instance.onSnapshot(input(w2, freshEvidence, List.of(), "101.00"));
    assertEquals(1, fresh.intents().size());
  }

  @Test
  void fullFillRoomRecomputeDuplicateReportAndSupervisedTarget() {
    var failing = instance();
    var armed = arm(failing, "101.50", "100.00", "106.00", EXPIRY.toString());
    String intentId = armed.intents().getFirst().intentId();
    Instant fillAt = Instant.parse("2026-03-09T10:01:00Z");
    var evidence = TtfmStrategyTestSupport.standardEvidence(fillAt);
    var fill = report("fill-1", intentId, ExecutionReportType.FULL_FILL, "102.25", null, fillAt);
    var outcome = failing.onSnapshot(input(fillAt, evidence, List.of(fill), "101.00"));
    assertTrue(outcome.decisions().stream().anyMatch(d -> d.outcome().equals("FILL_RECORDED")));
    assertTrue(
        outcome.decisions().stream()
            .anyMatch(d ->
                d.nextState() == StrategyState.EXIT_PENDING
                    && d.reason().equals("actual-fill room failed")));
    assertTrue(
        outcome.protectiveRequests().stream()
            .anyMatch(p -> p.action() == ProtectiveAction.EXIT_POSITION));
    assertTrue(outcome.targetModifications().isEmpty());
    // Duplicate delivery does not repeat transitions.
    var duplicate =
        failing.onSnapshot(
            input(
                Instant.parse("2026-03-09T10:02:00Z"),
                TtfmStrategyTestSupport.standardEvidence(Instant.parse("2026-03-09T10:02:00Z")),
                List.of(fill),
                "101.00"));
    assertFalse(duplicate.decisions().stream().anyMatch(d -> d.outcome().equals("FILL_RECORDED")));

    var passing = instance();
    var armedPassing = arm(passing, "101.50", "100.00", "106.75", EXPIRY.toString());
    String passIntent = armedPassing.intents().getFirst().intentId();
    var fillPass =
        report("fill-pass", passIntent, ExecutionReportType.FULL_FILL, "102.25", null, fillAt);
    var passOutcome =
        passing.onSnapshot(
            input(
                fillAt,
                TtfmStrategyTestSupport.standardEvidence(fillAt),
                List.of(fillPass),
                "101.00"));
    // Objective 106.75 gives reward 4.50 at fill 102.25 = required 4.50 equality; target 106.75.
    assertTrue(
        passOutcome.decisions().stream()
            .anyMatch(d -> d.reason().contains("actual-fill 2R target 106.75")));
    assertEquals(1, passOutcome.targetModifications().size());
    var modification = passOutcome.targetModifications().getFirst();
    assertEquals("target:" + passIntent, modification.modificationId());
    assertEquals(new BigDecimal("106.75"), modification.targetPrice());
    assertEquals(fillAt, modification.availableAt());
    assertEquals("actual-fill 2R target", modification.reason());
  }

  @Test
  void cancelAcknowledgementAndUnresolvedRolloverAndDeterministicTrace() {
    var instance = instance();
    var armed = arm(instance, "101.50", "100.00", "106.00", EXPIRY.toString());
    String intentId = armed.intents().getFirst().intentId();
    Instant next = Instant.parse("2026-03-09T10:01:00Z");
    var evidenceWithoutWick = new ArrayList<>(TtfmStrategyTestSupport.standardEvidence(next));
    evidenceWithoutWick.removeIf(e -> e.capabilityId().value().equals("ttfm.wick.v1"));
    var cancel = instance.onSnapshot(input(next, evidenceWithoutWick, List.of(), "101.00"));
    assertTrue(
        cancel.decisions().stream().anyMatch(d -> d.nextState() == StrategyState.CANCEL_PENDING));
    Instant ackAt = Instant.parse("2026-03-09T10:02:00Z");
    var ack =
        instance.onSnapshot(
            input(
                ackAt,
                TtfmStrategyTestSupport.standardEvidence(ackAt),
                List.of(
                    report(
                        "ack-1",
                        intentId,
                        ExecutionReportType.CANCEL_ACKNOWLEDGED,
                        null,
                        "cancelled",
                        ackAt)),
                "101.00"));
    assertTrue(ack.decisions().stream().anyMatch(d -> d.outcome().equals("CANCEL_ACKNOWLEDGED")));
    assertTrue(ack.decisions().stream().noneMatch(d -> d.outcome().equals("FILL_RECORDED")));

    // Unresolved position blocks daily reset.
    var open = instance();
    var armedOpen = arm(open, "101.50", "100.00", "106.00", EXPIRY.toString());
    String openIntent = armedOpen.intents().getFirst().intentId();
    open.onSnapshot(
        input(
            next,
            TtfmStrategyTestSupport.standardEvidence(next),
            List.of(
                report(
                    "fill-open", openIntent, ExecutionReportType.FULL_FILL, "102.00", null, next)),
            "101.00"));
    Instant rollover = Instant.parse("2026-03-09T17:00:00Z");
    var newBias =
        biasWithId(
            rollover,
            "bias:long:next",
            Instant.parse("2026-03-10T00:00:00Z"),
            Instant.parse("2026-03-10T17:00:00Z"));
    var roll = open.onSnapshot(input(rollover, List.of(newBias), List.of(), "101.00"));
    assertTrue(roll.decisions().stream().anyMatch(d -> d.outcome().equals("RESET_BLOCKED")));
    assertTrue(
        roll.decisions().stream().noneMatch(d -> d.nextState() == StrategyState.BIAS_CONFIRMED));

    // Deterministic decision ids across fresh instances.
    var first = arm(instance(), "101.50", "100.00", "106.00", EXPIRY.toString());
    var second = arm(instance(), "101.50", "100.00", "106.00", EXPIRY.toString());
    assertEquals(
        first.decisions().stream().map(StrategyDecision::decisionId).toList(),
        second.decisions().stream().map(StrategyDecision::decisionId).toList());
    assertEquals(
        first.decisions().stream().map(StrategyDecision::reason).toList(),
        second.decisions().stream().map(StrategyDecision::reason).toList());
  }

  private static StrategyOutcome arm(
      TtfmStrategyInstance instance,
      String confirmationHigh,
      String protectedExtreme,
      String objectivePrice,
      String windowEnd) {
    armWarmup(instance);
    return instance.onSnapshot(
        decisionInput(DECISION, confirmationHigh, protectedExtreme, objectivePrice, windowEnd));
  }

  private static void armWarmup(TtfmStrategyInstance instance) {
    instance.onSnapshot(biasOnlyInput(BIAS_AVAILABLE, bias(BIAS_AVAILABLE)));
    instance.onSnapshot(input(WARM, List.of(bias(WARM)), List.of(), "101.00"));
  }
}
