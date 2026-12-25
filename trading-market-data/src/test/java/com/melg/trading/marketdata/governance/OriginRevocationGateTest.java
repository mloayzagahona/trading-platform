package com.melg.trading.marketdata.governance;

import static com.melg.trading.marketdata.governance.InputOriginVerifier.Origin.LICENSED;
import static com.melg.trading.marketdata.governance.InputOriginVerifier.Origin.SYNTHETIC;
import static com.melg.trading.marketdata.governance.InputOriginVerifier.Origin.UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationGate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class OriginRevocationGateTest {
  private static final Instant NOW = Instant.parse("2026-12-18T15:00:00Z");
  private static final PlannedRange FULL_RANGE = new PlannedRange(NOW.minusSeconds(120), NOW);
  private static final String ACCOUNT = "eligible-account";
  private static final String DATASET = "example-generation";
  private static final String SOURCE = "licensed-source";
  private static final String INVALID_REQUEST_MESSAGE =
      "DATA_ACCESS_DENIED: request scope is incomplete or ambiguous";
  private static final String UNVERIFIED_ORIGIN_MESSAGE =
      "DATA_ACCESS_DENIED: input origin could not be verified";

  @Test
  void malformedScopesFailBeforeAnyCollaboratorIsConsulted() {
    var gate =
        new OriginRevocationGate(
            scope -> {
              throw new AssertionError("malformed scope reached provenance lookup");
            },
            RevocationGate.NONE);
    var nullOperation = new AccessScope(null, "input", SOURCE, ACCOUNT, DATASET, null);
    var blankSource = new AccessScope(Operation.STORE, "input", "", ACCOUNT, DATASET, null);
    var blankInputReference = new AccessScope(Operation.STORE, "", SOURCE, ACCOUNT, DATASET, null);
    var blankDataset = new AccessScope(Operation.STORE, "input", SOURCE, ACCOUNT, "  ", null);
    var bothPresent =
        new AccessScope(Operation.STORE, "input", SOURCE, ACCOUNT, DATASET, FULL_RANGE);
    var neitherPresent = new AccessScope(Operation.STORE, "input", SOURCE, ACCOUNT, null, null);
    assertRejected(INVALID_REQUEST_MESSAGE, () -> gate.require(null, NOW));
    assertRejected(INVALID_REQUEST_MESSAGE, () -> gate.requireLicensed(null, NOW));
    assertRejected(
        INVALID_REQUEST_MESSAGE, () -> gate.require(datasetRequest(Operation.STORE), null));
    assertRejected(INVALID_REQUEST_MESSAGE, () -> gate.require(nullOperation, NOW));
    assertRejected(INVALID_REQUEST_MESSAGE, () -> gate.require(blankSource, NOW));
    assertRejected(INVALID_REQUEST_MESSAGE, () -> gate.require(blankInputReference, NOW));
    assertRejected(INVALID_REQUEST_MESSAGE, () -> gate.require(blankDataset, NOW));
    assertRejected(INVALID_REQUEST_MESSAGE, () -> gate.require(bothPresent, NOW));
    assertRejected(INVALID_REQUEST_MESSAGE, () -> gate.require(neitherPresent, NOW));
  }

  @Test
  void revokedDatasetDeniesWithTheUnwrappedRevocationException() {
    var denial = new DataAccessDeniedException(Reason.REVOKED);
    var consulted = new ArrayList<DatasetId>();
    RevocationGate revocations =
        datasetId -> {
          consulted.add(datasetId);
          throw denial;
        };
    var gate =
        new OriginRevocationGate(
            scope -> {
              throw new AssertionError("revoked scope reached provenance lookup");
            },
            revocations);
    var thrown =
        assertThrows(
            DataAccessDeniedException.class,
            () -> gate.require(datasetRequest(Operation.STORE), NOW));
    assertSame(denial, thrown);
    assertEquals(List.of(new DatasetId(DATASET)), consulted);
  }

  @Test
  void noneRevocationGateSkipsTheRevocationCheck() {
    // RevocationGate.NONE is the sentinel the requireActive guard compares against.
    var gate = new OriginRevocationGate(scope -> SYNTHETIC, RevocationGate.NONE);
    assertDoesNotThrow(() -> gate.require(datasetRequest(Operation.REPLAY), NOW));
  }

  @Test
  void revocationIsNeverConsultedWithoutADatasetId() {
    var consulted = new ArrayList<DatasetId>();
    var gate = new OriginRevocationGate(scope -> LICENSED, consulted::add);
    assertDoesNotThrow(() -> gate.require(rangeRequest(Operation.ACQUIRE), NOW));
    assertDoesNotThrow(() -> gate.requireLicensed(rangeRequest(Operation.ACQUIRE), NOW));
    assertTrue(consulted.isEmpty());
  }

  @Test
  void verifierFailureDeniesWithoutLeakingDetails() {
    var gate =
        new OriginRevocationGate(
            scope -> {
              throw new IllegalStateException("credential-sentinel");
            },
            RevocationGate.NONE);
    var denied =
        assertThrows(
            DataAccessDeniedException.class,
            () -> gate.require(datasetRequest(Operation.REPLAY), NOW));
    assertEquals(UNVERIFIED_ORIGIN_MESSAGE, denied.getMessage());
    assertFalse(denied.getMessage().contains("sentinel"));
    assertNull(denied.getCause());
  }

  @Test
  void unknownOriginIsDeniedByBothGates() {
    var gate = new OriginRevocationGate(scope -> UNKNOWN, RevocationGate.NONE);
    var request = datasetRequest(Operation.REPLAY);
    assertRejected(UNVERIFIED_ORIGIN_MESSAGE, () -> gate.require(request, NOW));
    assertRejected(UNVERIFIED_ORIGIN_MESSAGE, () -> gate.requireLicensed(request, NOW));
  }

  @Test
  void syntheticOriginPassesRequireButNotRequireLicensed() {
    var gate = new OriginRevocationGate(scope -> SYNTHETIC, RevocationGate.NONE);
    var request = datasetRequest(Operation.REPLAY);
    assertDoesNotThrow(() -> gate.require(request, NOW));
    assertRejected(UNVERIFIED_ORIGIN_MESSAGE, () -> gate.requireLicensed(request, NOW));
  }

  @Test
  void licensedOriginPassesBothGatesWithOnlyTheTwoCollaborators() {
    var gate = new OriginRevocationGate(scope -> LICENSED, RevocationGate.NONE);
    var request = datasetRequest(Operation.STORE);
    assertDoesNotThrow(() -> gate.require(request, NOW));
    assertDoesNotThrow(() -> gate.requireLicensed(request, NOW));
  }

  @Test
  void absentAccountDoesNotAffectLicensedScopes() {
    var gate = new OriginRevocationGate(scope -> LICENSED, RevocationGate.NONE);
    var request = new AccessScope(Operation.STORE, "input", SOURCE, null, DATASET, null);
    assertDoesNotThrow(() -> gate.require(request, NOW));
    assertDoesNotThrow(() -> gate.requireLicensed(request, NOW));
  }

  @Test
  void denialsNeverIncludeUncoveredScope() {
    var requests = List.of(datasetRequest(Operation.STORE), rangeRequest(Operation.ACQUIRE));
    for (var origin : InputOriginVerifier.Origin.values()) {
      var gate = new OriginRevocationGate(scope -> origin, RevocationGate.NONE);
      for (var request : requests) {
        try {
          gate.require(request, NOW);
        } catch (DataAccessDeniedException exception) {
          assertDenialMessageInVocabulary(exception);
        }
        try {
          gate.requireLicensed(request, NOW);
        } catch (DataAccessDeniedException exception) {
          assertDenialMessageInVocabulary(exception);
        }
      }
    }
  }

  @Test
  void collaboratorsAreMandatory() {
    var missingOrigins =
        assertThrows(
            NullPointerException.class, () -> new OriginRevocationGate(null, RevocationGate.NONE));
    assertEquals("origins", missingOrigins.getMessage());
    var missingRevocations =
        assertThrows(
            NullPointerException.class, () -> new OriginRevocationGate(scope -> LICENSED, null));
    assertEquals("revocations", missingRevocations.getMessage());
  }

  private static void assertRejected(String message, Executable call) {
    assertEquals(message, assertThrows(DataAccessDeniedException.class, call).getMessage());
  }

  private static void assertDenialMessageInVocabulary(DataAccessDeniedException exception) {
    assertTrue(
        INVALID_REQUEST_MESSAGE.equals(exception.getMessage())
            || UNVERIFIED_ORIGIN_MESSAGE.equals(exception.getMessage()),
        () -> "unexpected denial message: " + exception.getMessage());
  }

  private static AccessScope datasetRequest(Operation operation) {
    return new AccessScope(operation, "input", SOURCE, ACCOUNT, DATASET, null);
  }

  private static AccessScope rangeRequest(Operation operation) {
    return new AccessScope(operation, "input", SOURCE, ACCOUNT, null, FULL_RANGE);
  }
}
