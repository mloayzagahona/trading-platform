package com.melg.trading.app.marketdata;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_BUDGET_DENIED;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_DEADLINE;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.RawPage;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.function.Supplier;

final class PacedRequests {
  private static final long WINDOW = 60_000;
  private static final long SPACING = 15_000;
  private final Path dir;
  private final Clock clock;
  private final Sleeper sleeper;

  @FunctionalInterface
  interface Sleeper {
    void sleepMillis(long millis) throws InterruptedException;
  }

  PacedRequests(Path budgetDir, Clock clock, Sleeper sleeper) {
    this.dir = budgetDir;
    this.clock = clock;
    this.sleeper = sleeper;
  }

  RawPage execute(Instant deadline, Supplier<RawPage> attempt) {
    check(deadline);
    boolean cooled = false;
    try {
      Files.createDirectories(dir);
      try (var channel =
          FileChannel.open(
              dir.resolve("history.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
        while (true) {
          long wait;
          try (var lock = acquire(channel, deadline)) {
            if (!lock.isValid()) throw denied();
            check(deadline);
            var starts = PacingHistory.load(dir);
            if (starts == null && !cooled) {
              wait = WINDOW;
              cooled = true;
            } else {
              if (starts == null) starts = new ArrayList<>();
              long now = clock.millis();
              wait = earliest(starts, now) - now;
              if (wait <= 0) {
                Instant start = clock.instant();
                check(start, deadline);
                long startMillis = start.toEpochMilli();
                starts.removeIf(previous -> previous <= startMillis - WINDOW);
                starts.add(startMillis);
                PacingHistory.save(dir, starts);
              }
            }
          }
          if (wait <= 0) {
            check(deadline);
            return attempt.get();
          }
          pause(deadline, wait);
        }
      }
    } catch (IOException e) {
      throw denied();
    }
  }

  private static long earliest(ArrayList<Long> starts, long now) {
    if (starts.isEmpty()) return now;
    long next = starts.getLast() + SPACING;
    if (starts.size() >= 4) next = Math.max(next, starts.get(starts.size() - 4) + WINDOW);
    return Math.max(now, next);
  }

  private FileLock acquire(FileChannel channel, Instant deadline) throws IOException {
    long started = System.nanoTime();
    while (true) {
      check(deadline);
      try {
        FileLock lock = channel.tryLock();
        if (lock != null) return lock;
      } catch (OverlappingFileLockException e) {
        // An overlapping JVM writer is subject to the same bound as a separate process.
      }
      long remaining = Duration.ofSeconds(2).toNanos() - (System.nanoTime() - started);
      if (remaining <= 0) throw denied();
      long millis = Math.min(20, Math.max(1, Duration.ofNanos(remaining).toMillis()));
      if (!clock.instant().plusMillis(millis).isBefore(deadline)) throw expired();
      try {
        Thread.sleep(millis);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw denied();
      }
    }
  }

  Clock clock() {
    return clock;
  }

  void pause(Instant deadline, long millis) {
    Instant now = clock.instant();
    check(now, deadline);
    if (Duration.ofMillis(millis).compareTo(Duration.between(now, deadline)) >= 0) throw expired();
    try {
      if (millis > 0) sleeper.sleepMillis(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw denied();
    }
    check(deadline);
  }

  private void check(Instant deadline) {
    check(clock.instant(), deadline);
  }

  private static void check(Instant now, Instant deadline) {
    if (!now.isBefore(deadline)) throw expired();
  }

  private static AcquisitionException expired() {
    return new AcquisitionException(MD_DEADLINE, "Request deadline reached");
  }

  private static AcquisitionException denied() {
    return new AcquisitionException(MD_BUDGET_DENIED, "Shared attempt history unavailable");
  }
}
