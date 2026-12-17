package com.melg.trading.backtesting.reporting;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Allocates unique {@code run-NNNN} directories by atomically reserving the next sequential
 * identifier without clocks or randomness.
 */
public final class RunDirectoryAllocator {
  private static final Pattern RUN_DIRECTORY = Pattern.compile("run-(\\d{4,})");

  private RunDirectoryAllocator() {}

  /** Atomically reserves one fresh run directory under the results parent. */
  public static Reservation reserve(Path resultsParent) {
    if (!Files.isDirectory(resultsParent) || !Files.isWritable(resultsParent)) {
      throw new IllegalArgumentException(
          "results directory is missing, not a directory, or not writable: " + resultsParent);
    }
    long candidate = highestAllocated(resultsParent) + 1;
    while (true) {
      Path directory = resultsParent.resolve(String.format("run-%04d", candidate));
      Path marker = reservationMarker(resultsParent, directory.getFileName().toString());
      if (Files.exists(directory) || Files.exists(marker)) {
        candidate++;
        continue;
      }
      try {
        Files.createDirectory(marker);
        if (Files.exists(directory)) {
          Files.deleteIfExists(marker);
          candidate++;
          continue;
        }
        return new Reservation(directory, marker);
      } catch (FileAlreadyExistsException e) {
        candidate++;
      } catch (IOException e) {
        throw new IllegalStateException(
            "cannot reserve run directory under " + resultsParent + ": " + e.getMessage(), e);
      }
    }
  }

  private static long highestAllocated(Path resultsParent) {
    long max = 0;
    try (var entries = Files.list(resultsParent)) {
      for (Path entry : entries.toList()) {
        Matcher matcher = RUN_DIRECTORY.matcher(entry.getFileName().toString());
        if (matcher.matches()) {
          max = Math.max(max, Long.parseLong(matcher.group(1)));
        }
      }
    } catch (IOException e) {
      throw new IllegalStateException("cannot scan results directory: " + e.getMessage(), e);
    }
    return max;
  }

  private static Path reservationMarker(Path parent, String runName) {
    return parent.resolve("." + runName + ".reserve");
  }

  /** Owned atomic claim on one future run directory; closing releases the claim. */
  public static final class Reservation implements AutoCloseable {
    private final Path directory;
    private final Path marker;
    private boolean released;

    private Reservation(Path directory, Path marker) {
      this.directory = directory;
      this.marker = marker;
    }

    public Path directory() {
      return directory;
    }

    public boolean isHeld() {
      return !released && Files.isDirectory(marker);
    }

    public void release() {
      if (released) {
        return;
      }
      try {
        Files.deleteIfExists(marker);
        released = true;
      } catch (IOException e) {
        throw new IllegalStateException(
            "cannot release run reservation " + directory + ": " + e.getMessage(), e);
      }
    }

    @Override
    public void close() {
      release();
    }
  }
}
