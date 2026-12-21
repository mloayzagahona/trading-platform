package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.marketdata.DatasetPurgeCommand.PurgeAction;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RevocationScope;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeEvidence.Outcome;
import com.melg.trading.marketdata.governance.PurgeInventory;
import com.melg.trading.marketdata.governance.PurgeInventory.Kind;
import com.melg.trading.marketdata.governance.PurgeInventory.Location;
import com.melg.trading.marketdata.governance.RealDataReadiness;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatasetPurgeCommandTest {
  private static final Instant NOW = Instant.parse("2026-12-20T15:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final RevocationScope SCOPE = new RevocationScope(new DatasetId("synthetic-copy"));
  private static final AccessScope ACCESS =
      new AccessScope(
          Operation.STORE, "request", "source", "account", SCOPE.datasetId().value(), null);
  private final RevocationCoordinator revocations = new RevocationCoordinator(CLOCK);
  @TempDir Path root;

  @Test
  void terminationRemovesAffectedLogicalCopiesAndRepeatedPurgeDoesNotReviveAccess()
      throws Exception {
    Path copy = Files.writeString(root.resolve("archive"), "row-value-sentinel");
    var command =
        new DatasetPurgeCommand(
            revocations,
            scope -> {
              assertEquals(SCOPE, scope);
              assertSuspended();
              return new PurgeInventory(
                  List.of(new Location("copy-a", Kind.ARCHIVE, false, Set.of())));
            },
            location -> {
              assertSuspended();
              Files.deleteIfExists(copy);
            },
            CLOCK);
    for (int repetition = 0; repetition < 2; repetition++) {
      var evidence = command.terminate(SCOPE, NOW);
      assertTrue(evidence.complete());
      assertEquals(Outcome.REMOVED, evidence.locations().getFirst().outcome());
      assertEquals(NOW, evidence.recordedAt());
      assertFalse(evidence.recoverableCopyRemains());
      assertFalse(Files.exists(copy));
      assertSuspended();
    }
  }

  @Test
  void sharedArtifactsAreEvaluatedForRemainingAuthorizedReferences() {
    var evidence =
        command(
                new Location(
                    "shared-cache", Kind.CACHE, true, Set.of("authorized-reference-sentinel")),
                location -> {
                  throw new AssertionError("purged authorized references");
                })
            .terminate(SCOPE, NOW);
    assertFalse(evidence.complete());
    assertEquals(Outcome.BINDING_EXCEPTION, evidence.locations().getFirst().outcome());
    assertFalse(evidence.toString().contains("sentinel"));
  }

  @Test
  void recoverableWalOrBackupBlocksRealData() {
    var evidence =
        command(
                new Location("recovery", Kind.RECOVERY, false, Set.of()),
                location -> {
                  throw new IllegalStateException(
                      "credential-sentinel /private/path-sentinel row-value-sentinel");
                })
            .terminate(SCOPE, NOW);
    assertTrue(evidence.recoverableCopyRemains());
    assertEquals(Outcome.FAILED, evidence.locations().getFirst().outcome());
    assertEquals("PURGE_ACTION_FAILED", evidence.locations().getFirst().failureCategory());
    assertFalse(evidence.toString().contains("sentinel"));
    assertThrows(
        DataAccessDeniedException.class,
        () ->
            readiness(approval(SCOPE.datasetId().value(), NOW.plusSeconds(1), true))
                .require(ACCESS, evidence, NOW));
  }

  @Test
  void readinessRequiresExactVerifiedApprovalAndCompleteEvidence() {
    var evidence =
        command(new Location("copy", Kind.DERIVED, false, Set.of()), location -> {})
            .terminate(SCOPE, NOW);
    for (var approval :
        List.of(
            Optional.<EntitlementEvidence>empty(),
            approval(SCOPE.datasetId().value(), NOW, true),
            approval("different-dataset", NOW.plusSeconds(1), true),
            approval(SCOPE.datasetId().value(), NOW.plusSeconds(1), false))) {
      assertThrows(
          DataAccessDeniedException.class,
          () -> readiness(approval).require(ACCESS, evidence, NOW));
    }
    var authorized = readiness(approval(SCOPE.datasetId().value(), NOW.plusSeconds(1), true));
    authorized.require(ACCESS, evidence, NOW);
    assertThrows(DataAccessDeniedException.class, () -> authorized.require(ACCESS, null, NOW));
    assertThrows(
        DataAccessDeniedException.class,
        () ->
            authorized.require(ACCESS, new PurgeEvidence(SCOPE.datasetId(), NOW, List.of()), NOW));
    var denial = new DataAccessDeniedException(Reason.INVALID_REQUEST);
    var rejecting =
        new RealDataReadiness((scope, at) -> {
          throw denial;
        });
    assertSame(
        denial,
        assertThrows(DataAccessDeniedException.class, () -> rejecting.require(ACCESS, null, NOW)));
  }

  @Test
  void completePurgeForDifferentDatasetDoesNotGrantReadiness() {
    var different = new RevocationScope(new DatasetId("protected-dataset-sentinel"));
    var evidence =
        command(new Location("copy", Kind.DERIVED, false, Set.of()), location -> {})
            .terminate(different, NOW);
    var authorized = readiness(approval(SCOPE.datasetId().value(), NOW.plusSeconds(1), true));
    assertThrows(DataAccessDeniedException.class, () -> authorized.require(ACCESS, evidence, NOW));
    assertFalse(evidence.toString().contains("protected-dataset-sentinel"));
  }

  @Test
  void futureTerminationDoesNotDeleteBeforeSuspension() {
    var command =
        command(
            new Location("copy", Kind.DATABASE, false, Set.of()),
            location -> {
              throw new AssertionError("deleted before suspension");
            });
    assertThrows(
        DataAccessDeniedException.class, () -> command.terminate(SCOPE, NOW.plusSeconds(1)));
    revocations.requireActive(SCOPE.datasetId());
  }

  private DatasetPurgeCommand command(Location location, PurgeAction action) {
    return new DatasetPurgeCommand(
        revocations, scope -> new PurgeInventory(List.of(location)), action, CLOCK);
  }

  private void assertSuspended() {
    assertThrows(
        DataAccessDeniedException.class, () -> revocations.requireActive(SCOPE.datasetId()));
  }

  private static RealDataReadiness readiness(Optional<EntitlementEvidence> approval) {
    return new RealDataReadiness(
        new EntitlementGate(scope -> Origin.LICENSED, (scope, at) -> approval));
  }

  private static Optional<EntitlementEvidence> approval(
      String dataset, Instant expiry, boolean retention) {
    return Optional.of(
        new EntitlementEvidence(
            "reviewed",
            "account",
            "source",
            Set.of(Operation.STORE),
            Set.of(dataset),
            null,
            NOW.minusSeconds(1),
            expiry,
            retention));
  }
}
