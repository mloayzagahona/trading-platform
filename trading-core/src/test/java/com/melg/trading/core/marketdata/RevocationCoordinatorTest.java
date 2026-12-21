package com.melg.trading.core.marketdata;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RevocationCoordinatorTest {
  private static final Instant NOW = Instant.parse("2026-12-20T15:00:00Z");
  private static final DatasetId ID = new DatasetId("protected-dataset-sentinel");
  private static final AccessScope AUTHORIZATION =
      new AccessScope(
          AccessScope.Operation.STORE, "governance", "source", "account", ID.value(), null);
  private static final DataAccessGate ALLOW = (scope, now) -> {};

  @Test
  void effectiveInstantControlsDenial() {
    ManualClock clock = new ManualClock();
    RevocationCoordinator coordinator =
        new RevocationCoordinator(clock, (scope, effectiveAt) -> {}, ALLOW);
    coordinator.suspend(AUTHORIZATION, NOW.plusSeconds(60));
    assertDoesNotThrow(() -> coordinator.requireActive(ID));
    clock.advance(Duration.ofSeconds(60));
    DataAccessDeniedException denied =
        assertThrows(DataAccessDeniedException.class, () -> coordinator.requireActive(ID));
    assertTrue(denied.getMessage().contains("DATA_ACCESS_DENIED"));
    assertFalse(denied.getMessage().contains(ID.value()));
    assertNull(denied.getCause());
    coordinator.suspend(AUTHORIZATION, NOW.plusSeconds(600));
    assertThrows(DataAccessDeniedException.class, () -> coordinator.requireActive(ID));
    assertDoesNotThrow(() -> coordinator.requireActive(new DatasetId("unaffected")));
  }

  @Test
  void failedExternalSuspensionCannotRestoreLocalAccess() {
    RevocationCoordinator[] holder = new RevocationCoordinator[1];
    holder[0] =
        new RevocationCoordinator(
            new ManualClock(),
            (scope, effectiveAt) -> {
              assertThrows(
                  DataAccessDeniedException.class,
                  () -> holder[0].requireActive(scope.datasetId()));
              throw new IllegalStateException("external service failed");
            },
            ALLOW);
    assertThrows(IllegalStateException.class, () -> holder[0].suspend(AUTHORIZATION, NOW));
    assertThrows(DataAccessDeniedException.class, () -> holder[0].requireActive(ID));
  }

  @Test
  void unauthorizedSuspensionHasNoLocalOrExternalSideEffect() {
    AtomicInteger externalCalls = new AtomicInteger();
    RevocationCoordinator coordinator =
        new RevocationCoordinator(
            new ManualClock(),
            (scope, effectiveAt) -> externalCalls.incrementAndGet(),
            (scope, now) -> {
              throw new DataAccessDeniedException(DataAccessDeniedException.Reason.INVALID_REQUEST);
            });
    assertThrows(DataAccessDeniedException.class, () -> coordinator.suspend(AUTHORIZATION, NOW));
    assertEquals(0, externalCalls.get());
    assertDoesNotThrow(() -> coordinator.requireActive(ID));
  }

  @Test
  void durableLookupDeniesWithoutLocalSuspensionAndFailsClosed() {
    AtomicBoolean persisted = new AtomicBoolean();
    RevocationCoordinator coordinator =
        new RevocationCoordinator(
            new ManualClock(), (scope, effectiveAt) -> {}, ALLOW, id -> persisted.get());
    assertDoesNotThrow(() -> coordinator.requireActive(ID));
    persisted.set(true);
    assertThrows(DataAccessDeniedException.class, () -> coordinator.requireActive(ID));

    RevocationCoordinator failing =
        new RevocationCoordinator(
            new ManualClock(),
            (scope, effectiveAt) -> {},
            ALLOW,
            id -> {
              throw new IllegalStateException("credential-sentinel");
            });
    DataAccessDeniedException denied =
        assertThrows(DataAccessDeniedException.class, () -> failing.requireActive(ID));
    assertFalse(denied.getMessage().contains("sentinel"));
    assertNull(denied.getCause());
  }

  private static final class ManualClock extends Clock {
    private Instant now = NOW;

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return Clock.fixed(now, zone);
    }
  }
}
