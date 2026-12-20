package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.SnapshotException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DerivativeCsvPointerTest {
  private static final String PROFILE = "profile-a";
  private static final DatasetId TARGET_A = new DatasetId("csv-a");
  private static final DatasetId TARGET_B = new DatasetId("csv-b");
  private static final String DIGEST_A = "a".repeat(64);
  private static final String DIGEST_B = "b".repeat(64);

  @TempDir Path root;

  @Test
  void replaceWritesCompletePointerAndConverges() throws Exception {
    DerivativeCsvPointer pointer = new DerivativeCsvPointer(root);

    assertTrue(pointer.replace(PROFILE, TARGET_A, DIGEST_A));
    CsvSnapshotPointerCodec.Pointer first = readPointer();
    assertEquals(TARGET_A, first.datasetId());
    assertEquals(DIGEST_A, first.manifestDigest());

    assertFalse(pointer.replace(PROFILE, TARGET_A, DIGEST_A));
    assertTrue(pointer.replace(PROFILE, TARGET_B, DIGEST_B));
    CsvSnapshotPointerCodec.Pointer second = readPointer();
    assertEquals(TARGET_B, second.datasetId());
    assertEquals(DIGEST_B, second.manifestDigest());
    try (Stream<Path> files = Files.list(pointerPath().getParent())) {
      assertEquals(1, files.count());
    }
  }

  @Test
  void createsMissingPointer() throws Exception {
    DerivativeCsvPointer pointer = new DerivativeCsvPointer(root);

    assertTrue(pointer.replace(PROFILE, TARGET_A, DIGEST_A));
    assertEquals(TARGET_A, readPointer().datasetId());
  }

  @Test
  void rejectsSymlinkPointerWithoutTouchingTarget() throws Exception {
    Path external = root.resolve("external.json");
    byte[] externalBytes = "external bytes".getBytes(StandardCharsets.UTF_8);
    Files.write(external, externalBytes);
    Files.createDirectories(pointerPath().getParent());
    Files.createSymbolicLink(pointerPath(), external);
    DerivativeCsvPointer pointer = new DerivativeCsvPointer(root);

    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> pointer.replace(PROFILE, TARGET_A, DIGEST_A));

    assertEquals("MD_SNAPSHOT_CORRUPT", failure.category());
    assertArrayEquals(externalBytes, Files.readAllBytes(external));
    assertTrue(Files.isSymbolicLink(pointerPath()));
  }

  @Test
  void rejectsCorruptPointerWithoutReplacingIt() throws Exception {
    Files.createDirectories(pointerPath().getParent());
    byte[] corrupt = "not a pointer".getBytes(StandardCharsets.UTF_8);
    Files.write(pointerPath(), corrupt);
    DerivativeCsvPointer pointer = new DerivativeCsvPointer(root);

    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> pointer.replace(PROFILE, TARGET_A, DIGEST_A));

    assertEquals("MD_SNAPSHOT_CORRUPT", failure.category());
    assertArrayEquals(corrupt, Files.readAllBytes(pointerPath()));
  }

  @Test
  void unsupportedAtomicMoveFailsWithoutFallbackAndCleansStaging() throws Exception {
    DerivativeCsvPointer defaultPointer = new DerivativeCsvPointer(root);
    assertTrue(defaultPointer.replace(PROFILE, TARGET_A, DIGEST_A));
    byte[] oldBytes = Files.readAllBytes(pointerPath());
    DerivativeCsvPointer pointer =
        new DerivativeCsvPointer(
            root,
            (source, target) -> {
              throw new AtomicMoveNotSupportedException(
                  source.toString(), target.toString(), "unsupported");
            },
            () -> {});

    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> pointer.replace(PROFILE, TARGET_B, DIGEST_B));

    assertEquals("MD_SNAPSHOT_UNAVAILABLE", failure.category());
    assertArrayEquals(oldBytes, Files.readAllBytes(pointerPath()));
    assertEquals(1, profileFiles());
  }

  @Test
  void failureBeforeMovePreservesOldPointerAndCleansStaging() throws Exception {
    DerivativeCsvPointer defaultPointer = new DerivativeCsvPointer(root);
    assertTrue(defaultPointer.replace(PROFILE, TARGET_A, DIGEST_A));
    byte[] oldBytes = Files.readAllBytes(pointerPath());
    DerivativeCsvPointer pointer =
        new DerivativeCsvPointer(
            root,
            (source, target) -> Files.move(source, target, StandardCopyOption.REPLACE_EXISTING),
            () -> {
              throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "injected failure");
            });

    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> pointer.replace(PROFILE, TARGET_B, DIGEST_B));

    assertEquals("MD_SNAPSHOT_UNAVAILABLE", failure.category());
    assertArrayEquals(oldBytes, Files.readAllBytes(pointerPath()));
    assertEquals(1, profileFiles());
  }

  @Test
  void readersSeeOnlyCompletePointerStates() throws Exception {
    DerivativeCsvPointer defaultPointer = new DerivativeCsvPointer(root);
    assertTrue(defaultPointer.replace(PROFILE, TARGET_A, DIGEST_A));
    CountDownLatch staged = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    DerivativeCsvPointer writer =
        new DerivativeCsvPointer(
            root,
            (source, target) -> Files.move(source, target, StandardCopyOption.REPLACE_EXISTING),
            () -> {
              staged.countDown();
              await(release);
            });
    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread thread =
        Thread.ofPlatform()
            .start(() -> {
              try {
                writer.replace(PROFILE, TARGET_B, DIGEST_B);
              } catch (Throwable throwable) {
                failure.set(throwable);
              }
            });
    assertTrue(staged.await(5, TimeUnit.SECONDS));
    CsvSnapshotPointerCodec.Pointer before = readPointer();
    assertEquals(TARGET_A, before.datasetId());
    assertEquals(DIGEST_A, before.manifestDigest());
    release.countDown();
    thread.join(Duration.ofSeconds(5));
    assertFalse(thread.isAlive());
    assertNull(failure.get());
    CsvSnapshotPointerCodec.Pointer after = readPointer();
    assertEquals(TARGET_B, after.datasetId());
    assertEquals(DIGEST_B, after.manifestDigest());
  }

  @Test
  void rejectsInvalidPointerInputs() {
    DerivativeCsvPointer pointer = new DerivativeCsvPointer(root);

    assertEquals(
        "MD_PROFILE_INVALID",
        assertThrows(
                SnapshotException.class, () -> pointer.replace("../escape", TARGET_A, DIGEST_A))
            .category());
    assertEquals(
        "MD_SNAPSHOT_INVALID",
        assertThrows(SnapshotException.class, () -> pointer.replace(PROFILE, TARGET_A, " "))
            .category());
  }

  private CsvSnapshotPointerCodec.Pointer readPointer() throws Exception {
    return CsvSnapshotPointerCodec.parse(Files.readAllBytes(pointerPath()));
  }

  private Path pointerPath() {
    return root.resolve("profiles").resolve(PROFILE).resolve("current.json");
  }

  private long profileFiles() throws Exception {
    try (Stream<Path> files = Files.list(pointerPath().getParent())) {
      return files.count();
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(5, TimeUnit.SECONDS)) {
        throw new IllegalStateException("timed out waiting for replacement boundary");
      }
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted waiting for replacement boundary", exception);
    }
  }
}
