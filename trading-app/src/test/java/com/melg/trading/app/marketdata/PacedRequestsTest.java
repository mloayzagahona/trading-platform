package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PacedRequestsTest {
  @TempDir Path dir;
  final VirtualClock clock = new VirtualClock();
  final Instant deadline = clock.instant().plusSeconds(600);

  PacedRequests paced() {
    return new PacedRequests(dir, clock, clock::advance);
  }

  @Test
  void eightAttemptsStartAtFifteenSecondSpacing() {
    var starts = new ArrayList<Long>();
    for (int i = 0; i < 8; i++) {
      paced()
          .execute(
              deadline,
              () -> {
                starts.add(clock.millis());
                return null;
              });
    }
    for (int i = 1; i < starts.size(); i++) assertTrue(starts.get(i) - starts.get(i - 1) >= 15_000);
    for (int i = 4; i < starts.size(); i++) assertTrue(starts.get(i) - starts.get(i - 4) >= 60_000);
  }

  @Test
  void delayedTransportCannotConsumeNextWritersSpacing() {
    paced()
        .execute(
            deadline,
            () -> {
              clock.advance(20_000);
              return null;
            });
    // Rate is anchored to the send, not completion: a slow 20s transport must not push the
    // next send out by an additional spacing window, so the second send proceeds immediately.
    long beforeSecond = clock.millis();
    paced()
        .execute(
            deadline,
            () -> {
              assertEquals(beforeSecond, clock.millis());
              return null;
            });
  }

  @Test
  void seededHistoryBlocksUntilRollingWindowClears() throws Exception {
    long start = clock.millis();
    Files.writeString(
        dir.resolve("history.json"),
        "{\"startsMillis\":["
            + (start - 4000)
            + ","
            + (start - 3000)
            + ","
            + (start - 2000)
            + ","
            + (start - 1000)
            + "]}");
    paced()
        .execute(
            deadline,
            () -> {
              assertEquals(start + 56_000, clock.millis());
              return null;
            });
  }

  @Test
  void loadReturnsStartsDespiteInFlightFlag() throws Exception {
    long now = clock.millis();
    Files.writeString(
        dir.resolve("history.json"),
        "{\"startsMillis\":[" + (now - 2000) + "," + (now - 1000) + "],\"inFlight\":true}");
    assertEquals(List.of(now - 2000, now - 1000), PacingHistory.load(dir));
  }

  @Test
  void crashedInFlightHistoryKeepsStartsAndCountsTheSend() throws Exception {
    long start = clock.millis();
    Files.writeString(
        dir.resolve("history.json"),
        "{\"startsMillis\":["
            + (start - 4000)
            + ","
            + (start - 3000)
            + ","
            + (start - 2000)
            + ","
            + (start - 1000)
            + "],\"inFlight\":true}");
    paced()
        .execute(
            deadline,
            () -> {
              assertEquals(start + 56_000, clock.millis());
              return null;
            });
  }

  @Test
  void sendSpacingIgnoresTransportDuration() {
    var monotonic = new AtomicLong();
    var paced =
        new PacedRequests(
            dir,
            clock,
            millis -> {
              monotonic.addAndGet(millis * 1_000_000L);
              clock.advance(millis);
            },
            monotonic::get);
    var firstSend = new long[1];
    paced.execute(
        deadline,
        () -> {
          firstSend[0] = clock.millis();
          clock.advance(20_000);
          monotonic.addAndGet(20_000L * 1_000_000L);
          return null;
        });
    paced.execute(
        deadline,
        () -> {
          assertEquals(firstSend[0] + 20_000, clock.millis());
          return null;
        });
  }

  @Test
  void missingHistoryImposesSixtySecondCooldown() {
    long start = clock.millis();
    paced()
        .execute(
            deadline,
            () -> {
              assertEquals(start + 60_000, clock.millis());
              return null;
            });
  }

  @Test
  void secondWriterIsRejectedWithoutIssuingRequestWhenLockHeld() throws Exception {
    try (var channel =
            FileChannel.open(
                dir.resolve("history.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        var lock = channel.lock()) {
      assertTrue(lock.isValid());
      assertBlocked(deadline, Category.MD_BUDGET_DENIED);
    }
  }

  @Test
  void deadlineStopsRequestWithoutCallingSupplier() {
    assertBlocked(clock.instant().minusSeconds(1), Category.MD_DEADLINE);
  }

  @Test
  void cooldownLongerThanRemainingDeadlineReturnsDeadlineWithoutSleeping() {
    var start = clock.instant();
    assertBlocked(start.plusSeconds(30), Category.MD_DEADLINE);
    assertEquals(start, clock.instant());
  }

  @Test
  void wallClockJumpDoesNotShortenTransportSpacing() {
    var monotonic = new AtomicLong();
    var paced =
        new PacedRequests(
            dir,
            clock,
            millis -> {
              monotonic.addAndGet(millis * 1_000_000L);
              clock.advance(millis);
            },
            monotonic::get);
    var starts = new ArrayList<Long>();
    paced.execute(
        deadline,
        () -> {
          starts.add(monotonic.get());
          return null;
        });
    clock.advance(Duration.ofHours(1).toMillis());
    var limit = clock.instant().plusSeconds(600);
    paced.execute(
        limit,
        () -> {
          starts.add(monotonic.get());
          return null;
        });
    assertTrue(starts.get(1) - starts.get(0) >= Duration.ofSeconds(15).toNanos());
  }

  @Test
  void historyFileIsOwnerOnly() throws Exception {
    paced().execute(deadline, () -> null);
    assertEquals(
        java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"),
        Files.getPosixFilePermissions(dir.resolve("history.json")));
  }

  @Test
  void symlinkedHistoryIsRejected() throws Exception {
    Path target = dir.resolve("actual-history.json");
    Files.writeString(target, "{\"startsMillis\":[]}");
    Files.createSymbolicLink(dir.resolve("history.json"), target);
    var failure =
        assertThrows(
            java.io.UncheckedIOException.class,
            () -> paced().execute(deadline, () -> fail("unexpected")));
    assertTrue(failure.getCause() instanceof java.io.IOException);
    assertEquals("{\"startsMillis\":[]}", Files.readString(target));
  }

  private void assertBlocked(Instant limit, Category category) {
    assertEquals(
        category,
        assertThrows(
                AcquisitionException.class,
                () -> paced().execute(limit, () -> fail("unexpected attempt")))
            .category());
  }

  static final class VirtualClock extends Clock {
    private final AtomicLong time;
    private final ZoneId zone;

    VirtualClock() {
      this(new AtomicLong(Instant.parse("2026-12-18T21:00:00Z").toEpochMilli()), ZoneOffset.UTC);
    }

    private VirtualClock(AtomicLong time, ZoneId zone) {
      this.time = time;
      this.zone = zone;
    }

    void advance(long millis) {
      time.addAndGet(millis);
    }

    @Override
    public Instant instant() {
      return Instant.ofEpochMilli(time.get());
    }

    @Override
    public ZoneId getZone() {
      return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return new VirtualClock(time, zone);
    }
  }
}
