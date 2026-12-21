package com.melg.trading.marketdata.governance;

import static com.melg.trading.marketdata.governance.InputOriginVerifier.Origin.LICENSED;
import static com.melg.trading.marketdata.governance.InputOriginVerifier.Origin.SYNTHETIC;
import static com.melg.trading.marketdata.governance.InputOriginVerifier.Origin.UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class EntitlementGateTest {
  private static final Instant NOW = Instant.parse("2026-12-18T15:00:00Z");
  private static final Instant TOMORROW = NOW.plusSeconds(86_400);
  private static final PlannedRange FULL_RANGE = new PlannedRange(NOW.minusSeconds(120), NOW);
  private static final PlannedRange PART_RANGE = new PlannedRange(NOW.minusSeconds(60), NOW);
  private static final String ACCOUNT = "eligible-account";
  private static final String DATASET = "example-generation";
  private static final String SOURCE = "licensed-source";

  @ParameterizedTest
  @EnumSource(Operation.class)
  void currentEvidenceAuthorizesOnlyExactRequestedScope(Operation operation) {
    var observations = new ArrayList<String>();
    var gate =
        new EntitlementGate(
            scope -> {
              observations.add("verified provenance");
              return LICENSED;
            },
            (scope, decisionInstant) -> {
              assertEquals(operation, scope.operation());
              assertEquals(NOW, decisionInstant);
              observations.add("checked evidence");
              return Optional.of(evidence(operation, NOW, TOMORROW, true));
            });
    gatedProbe(gate, datasetRequest(operation), observations);
    assertEquals(
        List.of("verified provenance", "checked evidence", "protected " + operation), observations);
  }

  @ParameterizedTest
  @EnumSource(Operation.class)
  void missingExpiredOrWrongScopeDeniedBeforeAccess(Operation operation) {
    AccessScope request = datasetRequest(operation);
    Operation wrongOperation = operation == Operation.ACQUIRE ? Operation.STORE : Operation.ACQUIRE;
    assertDenied(request, (scope, now) -> Optional.empty());
    assertDenied(
        request,
        (scope, now) -> {
          throw new IllegalStateException("unreadable evidence");
        });
    assertDenied(request, evidence(operation, NOW.minusSeconds(60), NOW, true));
    assertDenied(request, evidence(operation, NOW.minusSeconds(60), NOW.minusSeconds(1), true));
    assertDenied(request, evidence(operation, NOW.plusSeconds(1), TOMORROW, true));
    assertDenied(request, evidence(operation, NOW, TOMORROW, false));
    assertDenied(request, evidence(wrongOperation, NOW, TOMORROW, true));
    assertDenied(
        new AccessScope(operation, "input", SOURCE, "other-account", DATASET, null),
        evidence(operation, NOW, TOMORROW, true));
    assertDenied(
        new AccessScope(operation, "input", "other-source", ACCOUNT, DATASET, null),
        evidence(operation, NOW, TOMORROW, true));
    assertDenied(
        new AccessScope(operation, "input", SOURCE, ACCOUNT, "other-generation", null),
        evidence(operation, NOW, TOMORROW, true));
    var rangeRequest = new AccessScope(operation, "input", SOURCE, ACCOUNT, null, FULL_RANGE);
    assertDenied(rangeRequest, rangeEvidence(operation, PART_RANGE));
    assertDoesNotThrow(() ->
        new EntitlementGate(
                scope -> LICENSED,
                (scope, now) -> Optional.of(rangeEvidence(operation, FULL_RANGE)))
            .require(rangeRequest, NOW));
  }

  @ParameterizedTest
  @EnumSource(Operation.class)
  void syntheticAllowedWithoutVendorCredentials(Operation operation) {
    var gate =
        new EntitlementGate(
            scope -> SYNTHETIC,
            (scope, now) -> {
              throw new AssertionError("synthetic path accessed licensed evidence");
            });
    var request = new AccessScope(operation, "trusted fixture", "fixture", null, DATASET, null);
    assertDoesNotThrow(() -> gate.require(request, NOW));
  }

  @Test
  void revokedDatasetDeniesBeforeOriginAndEvidence() {
    var revocations =
        new RevocationCoordinator(
            Clock.fixed(NOW, ZoneOffset.UTC), (scope, effectiveAt) -> {}, (scope, now) -> {});
    revocations.suspend(
        new AccessScope(Operation.STORE, "governance", SOURCE, ACCOUNT, DATASET, null), NOW);
    var gate =
        new EntitlementGate(
            scope -> {
              throw new AssertionError("revoked scope reached provenance lookup");
            },
            (scope, now) -> {
              throw new AssertionError("revoked scope reached evidence lookup");
            },
            revocations);
    assertThrows(
        DataAccessDeniedException.class, () -> gate.require(datasetRequest(Operation.REPLAY), NOW));
  }

  @Test
  void licensedGateRejectsSyntheticOriginEvenWhenGateAllows() {
    var gate =
        new EntitlementGate(
            scope -> SYNTHETIC,
            (scope, now) -> {
              throw new AssertionError("synthetic path accessed licensed evidence");
            });
    var request = datasetRequest(Operation.REPLAY);
    assertDoesNotThrow(() -> gate.require(request, NOW));
    assertThrows(DataAccessDeniedException.class, () -> gate.requireLicensed(request, NOW));
  }

  @Test
  void licensedGateRequiresCurrentEvidence() {
    var gate =
        new EntitlementGate(
            scope -> LICENSED,
            (scope, now) -> Optional.of(evidence(Operation.STORE, NOW, TOMORROW, true)));
    assertDoesNotThrow(() -> gate.requireLicensed(datasetRequest(Operation.STORE), NOW));
    assertThrows(
        DataAccessDeniedException.class,
        () -> gate.requireLicensed(datasetRequest(Operation.REPLAY), NOW));
  }

  @Test
  void unknownOrMislabelledOriginDoesNotBypassGate() {
    var request =
        new AccessScope(
            Operation.REPLAY, "caller labelled this synthetic", SOURCE, ACCOUNT, DATASET, null);
    for (var origin : List.of(UNKNOWN, LICENSED)) {
      var gate = new EntitlementGate(scope -> origin, (scope, now) -> Optional.empty());
      var protectedCalls = new ArrayList<String>();
      assertThrows(
          DataAccessDeniedException.class, () -> gatedProbe(gate, request, protectedCalls));
      assertTrue(protectedCalls.isEmpty());
    }
  }

  @Test
  void ambiguousScopeFailsBeforeMetadataAccess() {
    var gate =
        new EntitlementGate(
            scope -> {
              throw new AssertionError("ambiguous scope reached provenance lookup");
            },
            (scope, now) -> {
              throw new AssertionError("ambiguous scope reached evidence lookup");
            });
    var both = new AccessScope(Operation.STORE, "input", SOURCE, ACCOUNT, DATASET, FULL_RANGE);
    var neither = new AccessScope(Operation.STORE, "input", SOURCE, ACCOUNT, null, null);
    assertThrows(DataAccessDeniedException.class, () -> gate.require(both, NOW));
    assertThrows(DataAccessDeniedException.class, () -> gate.require(neither, NOW));
  }

  @Test
  void unverifiedProvenanceFailureDoesNotLeakOrReachEvidence() {
    var gate =
        new EntitlementGate(
            scope -> {
              throw new IllegalStateException("credential-sentinel");
            },
            (scope, now) -> {
              throw new AssertionError("failed provenance reached evidence lookup");
            });
    var denied =
        assertThrows(
            DataAccessDeniedException.class,
            () -> gate.require(datasetRequest(Operation.REPLAY), NOW));
    assertFalse(denied.getMessage().contains("sentinel"));
    assertNull(denied.getCause());
  }

  @Test
  void plannedRangeCannotBeEmptyOrReversed() {
    assertThrows(IllegalArgumentException.class, () -> new PlannedRange(NOW, NOW));
    assertThrows(IllegalArgumentException.class, () -> new PlannedRange(TOMORROW, NOW));
  }

  @Test
  void denialOmitsCredentialsAndProtectedValues() {
    var request =
        new AccessScope(Operation.REPLAY, "protected-row-sentinel", SOURCE, ACCOUNT, DATASET, null);
    var gate =
        new EntitlementGate(
            scope -> LICENSED,
            (scope, now) -> {
              throw new IllegalStateException("credential-sentinel protected-row-sentinel");
            });
    var denied = assertThrows(DataAccessDeniedException.class, () -> gate.require(request, NOW));
    assertTrue(denied.getMessage().contains("DATA_ACCESS_DENIED"));
    assertFalse(denied.getMessage().contains("sentinel"));
    assertNull(denied.getCause());
  }

  private static void assertDenied(AccessScope request, EntitlementEvidence evidence) {
    assertDenied(request, (scope, now) -> Optional.of(evidence));
  }

  private static void assertDenied(AccessScope request, EntitlementLookup lookup) {
    var gate = new EntitlementGate(scope -> LICENSED, lookup);
    var protectedCalls = new ArrayList<String>();
    assertThrows(DataAccessDeniedException.class, () -> gatedProbe(gate, request, protectedCalls));
    assertTrue(protectedCalls.isEmpty());
  }

  private static void gatedProbe(
      EntitlementGate gate, AccessScope scope, List<String> observations) {
    gate.require(scope, NOW);
    observations.add("protected " + scope.operation());
  }

  private static AccessScope datasetRequest(Operation operation) {
    return new AccessScope(operation, "input", SOURCE, ACCOUNT, DATASET, null);
  }

  private static EntitlementEvidence evidence(
      Operation operation, Instant validFrom, Instant expiresAt, boolean retentionVerified) {
    return new EntitlementEvidence(
        "synthetic-approval-reference",
        ACCOUNT,
        SOURCE,
        Set.of(operation),
        Set.of(DATASET),
        null,
        validFrom,
        expiresAt,
        retentionVerified);
  }

  private static EntitlementEvidence rangeEvidence(Operation operation, PlannedRange coverage) {
    return new EntitlementEvidence(
        "synthetic-approval-reference",
        ACCOUNT,
        SOURCE,
        Set.of(operation),
        Set.of(),
        coverage,
        NOW,
        TOMORROW,
        true);
  }
}
