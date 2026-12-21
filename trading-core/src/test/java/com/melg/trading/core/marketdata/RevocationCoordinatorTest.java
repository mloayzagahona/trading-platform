package com.melg.trading.core.marketdata;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RevocationCoordinatorTest {
  private static final Instant NOW = Instant.parse("2026-12-20T15:00:00Z");
  private static final DatasetId ID = new DatasetId("protected-dataset-sentinel");
  private static final RevocationScope SCOPE = new RevocationScope(ID);

  @Test
  void effectiveInstantControlsDenial() {
    ManualClock clock = new ManualClock();
    RevocationCoordinator coordinator = new RevocationCoordinator(clock);
    coordinator.suspend(SCOPE, NOW.plusSeconds(60));
    assertDoesNotThrow(() -> coordinator.requireActive(ID));
    clock.advance(Duration.ofSeconds(60));
    DataAccessDeniedException denied =
        assertThrows(DataAccessDeniedException.class, () -> coordinator.requireActive(ID));
    assertTrue(denied.getMessage().contains("DATA_ACCESS_DENIED"));
    assertFalse(denied.getMessage().contains(ID.value()));
    assertNull(denied.getCause());
    coordinator.suspend(SCOPE, NOW.plusSeconds(600));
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
            });
    assertThrows(IllegalStateException.class, () -> holder[0].suspend(SCOPE, NOW));
    assertThrows(DataAccessDeniedException.class, () -> holder[0].requireActive(ID));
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
