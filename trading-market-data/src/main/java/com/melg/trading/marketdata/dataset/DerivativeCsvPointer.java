package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.SnapshotException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/** Atomic writer for the derivative CSV profile pointer. */
public final class DerivativeCsvPointer {
  @FunctionalInterface
  interface AtomicMove {
    void move(Path source, Path target) throws IOException;
  }

  private static final AtomicMove DEFAULT_MOVE =
      (source, target) ->
          Files.move(
              source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
  private static final Map<LockKey, ReentrantLock> PROFILE_LOCKS = new ConcurrentHashMap<>();

  private final Path root;
  private final AtomicMove move;
  private final Runnable beforeMove;

  public DerivativeCsvPointer(Path root) {
    this(root, DEFAULT_MOVE, () -> {});
  }

  DerivativeCsvPointer(Path root, AtomicMove move, Runnable beforeMove) {
    this.root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
    this.move = Objects.requireNonNull(move, "move");
    this.beforeMove = Objects.requireNonNull(beforeMove, "beforeMove");
  }

  public <T> T withProfileLock(String profileId, Supplier<T> action) {
    if (!CsvSnapshotPointerCodec.safeComponent(profileId)) {
      throw new SnapshotException("MD_PROFILE_INVALID", "profile is required");
    }
    Objects.requireNonNull(action, "action");
    ReentrantLock lock =
        PROFILE_LOCKS.computeIfAbsent(new LockKey(root, profileId), _ -> new ReentrantLock());
    lock.lock();
    try {
      return action.get();
    } finally {
      lock.unlock();
    }
  }

  public boolean replace(String profileId, DatasetId csvTargetId, String manifestDigest) {
    if (!CsvSnapshotPointerCodec.safeComponent(profileId)) {
      throw new SnapshotException("MD_PROFILE_INVALID", "profile is required");
    }
    if (csvTargetId == null || !CsvSnapshotPointerCodec.safeComponent(csvTargetId.value())) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "snapshot identity is missing");
    }
    if (manifestDigest == null || manifestDigest.isBlank()) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "manifest digest is required");
    }
    byte[] pointerBytes = CsvSnapshotPointerCodec.bytes(csvTargetId, manifestDigest);
    Path profileDir = root.resolve("profiles").resolve(profileId);
    Path pointerPath = profileDir.resolve("current.json");
    requireLayout(pointerPath);
    try {
      if (Files.exists(pointerPath, LinkOption.NOFOLLOW_LINKS)) {
        if (!Files.isRegularFile(pointerPath, LinkOption.NOFOLLOW_LINKS)) {
          throw corrupt();
        }
        CsvSnapshotPointerCodec.Pointer current =
            CsvSnapshotPointerCodec.parse(Files.readAllBytes(pointerPath));
        if (current.datasetId().equals(csvTargetId)
            && current.manifestDigest().equals(manifestDigest)) {
          return false;
        }
      }
      Files.createDirectories(profileDir);
      requireLayout(pointerPath);
      Path staged = profileDir.resolve(".current.json." + UUID.randomUUID() + ".tmp");
      try {
        writeStaged(staged, pointerBytes);
        beforeMove.run();
        move.move(staged, pointerPath);
        forceDirectory(profileDir);
      } catch (SnapshotException exception) {
        deleteQuietly(staged);
        throw exception;
      } catch (AtomicMoveNotSupportedException exception) {
        deleteQuietly(staged);
        throw new SnapshotException(
            "MD_SNAPSHOT_UNAVAILABLE", "atomic pointer replacement unsupported");
      } catch (IOException exception) {
        deleteQuietly(staged);
        throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "pointer replacement failed");
      } catch (RuntimeException exception) {
        deleteQuietly(staged);
        if (exception instanceof SnapshotException snapshot) {
          throw snapshot;
        }
        throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "pointer replacement failed");
      }
      return true;
    } catch (SnapshotException exception) {
      throw exception;
    } catch (IOException exception) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "pointer update unavailable");
    }
  }

  private void requireLayout(Path target) {
    try {
      CanonicalM1.requireNoSymlinks(root, target);
    } catch (M1Exception exception) {
      throw corrupt();
    }
  }

  private static void writeStaged(Path staged, byte[] bytes) throws IOException {
    try (FileChannel channel =
        FileChannel.open(
            staged,
            StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE,
            StandardOpenOption.TRUNCATE_EXISTING)) {
      ByteBuffer buffer = ByteBuffer.wrap(bytes);
      while (buffer.hasRemaining()) {
        channel.write(buffer);
      }
      channel.force(true);
    }
  }

  private static void forceDirectory(Path directory) throws IOException {
    try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
      channel.force(true);
    }
  }

  private static void deleteQuietly(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException ignored) {
      // The owned staging path is best effort cleanup after a failed replacement.
    }
  }

  private static SnapshotException corrupt() {
    return new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot pointer is corrupt");
  }

  private record LockKey(Path root, String profileId) {}
}
