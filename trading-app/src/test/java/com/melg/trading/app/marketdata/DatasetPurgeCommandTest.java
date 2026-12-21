package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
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
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatasetPurgeCommandTest {
  private static final Instant NOW = Instant.parse("2026-12-20T15:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final RevocationScope SCOPE = new RevocationScope(new DatasetId("synthetic-copy"));
  private static final AccessScope ACCESS =
      new AccessScope(
          Operation.STORE, "request", "source", "account", SCOPE.datasetId().value(), null);
  private static final List<Location> COMPLETE_LOCATIONS =
      List.of(
          new Location("database-copy", Kind.DATABASE, false, Set.of()),
          new Location("aggregate-copy", Kind.AGGREGATE, false, Set.of()),
          new Location("archive-copy", Kind.ARCHIVE, false, Set.of()),
          new Location("cache-copy", Kind.CACHE, false, Set.of()),
          new Location("derived-copy", Kind.DERIVED, false, Set.of()),
          new Location("recovery-copy", Kind.RECOVERY, false, Set.of()));
  private final RevocationCoordinator revocations =
      new RevocationCoordinator(CLOCK, (scope, effectiveAt) -> {}, (scope, now) -> {});
  @TempDir Path root;

  @Test
  void terminationRemovesAffectedLogicalCopiesAndRepeatedPurgeDoesNotReviveAccess()
      throws Exception {
    Path copy = Files.writeString(root.resolve("archive"), "row-value-sentinel");
    var command =
        completeCommand(location -> {
          assertSuspended();
          if (location.kind() == Kind.ARCHIVE) {
            Files.deleteIfExists(copy);
          }
        });
    for (int repetition = 0; repetition < 2; repetition++) {
      var evidence = command.terminate(ACCESS, NOW);
      assertTrue(evidence.complete());
      assertTrue(evidence.locations().stream().allMatch(row -> row.outcome() == Outcome.REMOVED));
      assertEquals(COMPLETE_LOCATIONS.size(), evidence.locations().size());
      assertEquals(NOW, evidence.recordedAt());
      assertFalse(evidence.recoverableCopyRemains());
      assertFalse(Files.exists(copy));
      assertSuspended();
    }
  }

  @Test
  void sharedArtifactsAreEvaluatedForRemainingAuthorizedReferences() {
    var shared =
        new Location("shared-cache", Kind.CACHE, true, Set.of("authorized-reference-sentinel"));
    var locations =
        COMPLETE_LOCATIONS.stream()
            .map(location -> location.kind() == Kind.CACHE ? shared : location)
            .toList();
    var evidence =
        command(
                new PurgeInventory(locations),
                location -> {
                  if (location.locationId().equals("shared-cache")) {
                    throw new AssertionError("purged authorized references");
                  }
                })
            .terminate(ACCESS, NOW);
    assertFalse(evidence.complete());
    var exception =
        evidence.locations().stream()
            .filter(row -> row.locationId().equals("shared-cache"))
            .findFirst()
            .orElseThrow();
    assertEquals(Outcome.BINDING_EXCEPTION, exception.outcome());
    assertFalse(evidence.toString().contains("sentinel"));
  }

  @Test
  void recoverableWalOrBackupBlocksRealData() {
    var evidence =
        completeCommand(
                location -> {
                  if (location.kind() == Kind.RECOVERY) {
                    throw new IllegalStateException(
                        "credential-sentinel /private/path-sentinel row-value-sentinel");
                  }
                })
            .terminate(ACCESS, NOW);
    assertFalse(evidence.complete());
    assertTrue(evidence.recoverableCopyRemains());
    var failure =
        evidence.locations().stream()
            .filter(row -> row.kind() == Kind.RECOVERY)
            .findFirst()
            .orElseThrow();
    assertEquals(Outcome.FAILED, failure.outcome());
    assertEquals("PURGE_ACTION_FAILED", failure.failureCategory());
    assertFalse(evidence.toString().contains("sentinel"));
    assertThrows(
        DataAccessDeniedException.class,
        () ->
            readiness(approval(SCOPE.datasetId().value(), NOW.plusSeconds(1), true))
                .require(ACCESS, evidence, NOW));
  }

  @Test
  void readinessRequiresExactVerifiedApprovalAndCompleteEvidence() {
    var evidence = completeCommand(location -> {}).terminate(ACCESS, NOW);
    assertTrue(evidence.complete());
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
  void readinessDeniesEvidenceMissingTrackedLocationKind() {
    var missingKind =
        COMPLETE_LOCATIONS.stream().filter(location -> location.kind() != Kind.RECOVERY).toList();
    var evidence = command(new PurgeInventory(missingKind), location -> {}).terminate(ACCESS, NOW);
    assertFalse(evidence.complete());
    assertTrue(evidence.recoverableCopyRemains());
    var authorized = readiness(approval(SCOPE.datasetId().value(), NOW.plusSeconds(1), true));
    assertThrows(DataAccessDeniedException.class, () -> authorized.require(ACCESS, evidence, NOW));
  }

  @Test
  void completePurgeForDifferentDatasetDoesNotGrantReadiness() {
    var different = new RevocationScope(new DatasetId("protected-dataset-sentinel"));
    var differentAccess =
        new AccessScope(
            Operation.STORE, "request", "source", "account", different.datasetId().value(), null);
    var evidence = completeCommand(location -> {}).terminate(differentAccess, NOW);
    assertTrue(evidence.complete());
    var authorized = readiness(approval(SCOPE.datasetId().value(), NOW.plusSeconds(1), true));
    assertThrows(DataAccessDeniedException.class, () -> authorized.require(ACCESS, evidence, NOW));
    assertFalse(evidence.toString().contains("protected-dataset-sentinel"));
  }

  @Test
  void futureTerminationDoesNotDeleteBeforeSuspension() {
    var command =
        completeCommand(location -> {
          throw new AssertionError("deleted before suspension");
        });
    assertThrows(
        DataAccessDeniedException.class, () -> command.terminate(ACCESS, NOW.plusSeconds(1)));
    revocations.requireActive(SCOPE.datasetId());
  }

  @Test
  void purgeRequiresAuthorityConfirmedEffectiveRevocation() {
    var unconfirmed =
        new RevocationCoordinator(
            CLOCK, (scope, effectiveAt) -> {}, (scope, now) -> {}, dataset -> false);
    var inspected = new AtomicInteger();
    var purged = new AtomicInteger();
    var command =
        new DatasetPurgeCommand(
            unconfirmed,
            scope -> {
              inspected.incrementAndGet();
              return new PurgeInventory(COMPLETE_LOCATIONS);
            },
            location -> purged.incrementAndGet(),
            CLOCK);
    assertThrows(DataAccessDeniedException.class, () -> command.terminate(ACCESS, NOW));
    assertEquals(0, inspected.get());
    assertEquals(0, purged.get());

    var failingAuthority =
        new RevocationCoordinator(
            CLOCK,
            (scope, effectiveAt) -> {},
            (scope, now) -> {},
            dataset -> {
              throw new IllegalStateException("credential-sentinel");
            });
    var failingCommand =
        new DatasetPurgeCommand(
            failingAuthority,
            scope -> {
              inspected.incrementAndGet();
              return new PurgeInventory(COMPLETE_LOCATIONS);
            },
            location -> purged.incrementAndGet(),
            CLOCK);
    DataAccessDeniedException denied =
        assertThrows(DataAccessDeniedException.class, () -> failingCommand.terminate(ACCESS, NOW));
    assertFalse(denied.getMessage().contains("sentinel"));
    assertEquals(0, inspected.get());
    assertEquals(0, purged.get());
  }

  @Test
  void unauthorizedTerminationHasNoInventoryOrPurgeSideEffect() {
    var denial = new DataAccessDeniedException(Reason.INVALID_REQUEST);
    var coordinator =
        new RevocationCoordinator(
            CLOCK,
            (scope, effectiveAt) -> {
              throw new AssertionError("unauthorized suspension reached database access");
            },
            (scope, now) -> {
              throw denial;
            });
    var inspected = new AtomicInteger();
    var purged = new AtomicInteger();
    var command =
        new DatasetPurgeCommand(
            coordinator,
            scope -> {
              inspected.incrementAndGet();
              return new PurgeInventory(List.of());
            },
            location -> purged.incrementAndGet(),
            CLOCK);
    assertSame(
        denial,
        assertThrows(DataAccessDeniedException.class, () -> command.terminate(ACCESS, NOW)));
    assertEquals(0, inspected.get());
    assertEquals(0, purged.get());
    assertDoesNotThrow(() -> coordinator.requireActive(SCOPE.datasetId()));
  }

  @Test
  void readinessRejectsSyntheticOriginEvenWithCompletePurgeEvidence() {
    var evidence = completeCommand(location -> {}).terminate(ACCESS, NOW);
    assertTrue(evidence.complete());
    var synthetic =
        new EntitlementGate(
            scope -> Origin.SYNTHETIC,
            (scope, now) -> {
              throw new AssertionError("synthetic path accessed licensed evidence");
            });
    var denied =
        assertThrows(
            DataAccessDeniedException.class,
            () -> new RealDataReadiness(synthetic).require(ACCESS, evidence, NOW));
    assertFalse(denied.getMessage().contains("sentinel"));
  }

  private DatasetPurgeCommand completeCommand(PurgeAction action) {
    return command(new PurgeInventory(COMPLETE_LOCATIONS), action);
  }

  private DatasetPurgeCommand command(PurgeInventory inventory, PurgeAction action) {
    return new DatasetPurgeCommand(
        revocations,
        scope -> {
          assertSuspended(scope.datasetId());
          return inventory;
        },
        action,
        CLOCK);
  }

  private void assertSuspended() {
    assertSuspended(SCOPE.datasetId());
  }

  private void assertSuspended(DatasetId datasetId) {
    assertThrows(DataAccessDeniedException.class, () -> revocations.requireActive(datasetId));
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
