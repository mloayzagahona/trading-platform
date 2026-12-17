package com.melg.trading.backtesting.reporting;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Atomically publishes complete success suites or a single failed run manifest. */
public final class ReportPublisher {
  public static final String MANIFEST_FILE_NAME = "run-manifest.json";

  public Path publishSuccess(
      RunDirectoryAllocator.Reservation reservation, Map<String, byte[]> artifacts) {
    return publishDirectory(reservation, artifacts);
  }

  public Path publishFailure(RunDirectoryAllocator.Reservation reservation, byte[] failedManifest) {
    return publishDirectory(reservation, Map.of(MANIFEST_FILE_NAME, failedManifest));
  }

  private Path publishDirectory(
      RunDirectoryAllocator.Reservation reservation, Map<String, byte[]> artifacts) {
    if (reservation == null || !reservation.isHeld()) {
      throw new IllegalStateException("run directory reservation is missing or not held");
    }
    Path finalDirectory = reservation.directory();
    Path parent = finalDirectory.getParent();
    if (parent == null) {
      throw new IllegalArgumentException(
          "final run directory requires a parent: " + finalDirectory);
    }
    if (Files.exists(finalDirectory)) {
      throw new IllegalStateException("run directory already exists: " + finalDirectory);
    }
    Path temporary = null;
    try {
      temporary = Files.createTempDirectory(parent, "." + finalDirectory.getFileName() + ".tmp-");
      var names = new ArrayList<>(artifacts.keySet());
      names.sort(Comparator.naturalOrder());
      for (String name : names) {
        Files.write(temporary.resolve(name), artifacts.get(name));
      }
      if (!reservation.isHeld()) {
        throw new IllegalStateException("run directory reservation was released before publish");
      }
      if (Files.exists(finalDirectory)) {
        throw new IllegalStateException("run directory already exists: " + finalDirectory);
      }
      Files.move(temporary, finalDirectory, StandardCopyOption.ATOMIC_MOVE);
      temporary = null;
      return finalDirectory;
    } catch (IOException e) {
      throw new IllegalStateException(
          "failed to publish run directory " + finalDirectory + ": " + e.getMessage(), e);
    } finally {
      if (temporary != null) {
        deleteQuietly(temporary);
      }
    }
  }

  private static void deleteRecursively(Path root) throws IOException {
    if (!Files.exists(root)) {
      return;
    }
    try (var paths = Files.walk(root)) {
      List<Path> ordered = new ArrayList<>(paths.toList());
      ordered.sort(Comparator.reverseOrder());
      for (Path path : ordered) {
        Files.deleteIfExists(path);
      }
    }
  }

  private static void deleteQuietly(Path path) {
    try {
      deleteRecursively(path);
    } catch (IOException ignored) {
      // Best effort cleanup; the original publication failure remains the diagnostic.
    }
  }

  public static byte[] utf8(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}
