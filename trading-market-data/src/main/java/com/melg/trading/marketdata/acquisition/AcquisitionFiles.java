package com.melg.trading.marketdata.acquisition;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

final class AcquisitionFiles {
  static final JsonMapper JSON =
      JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

  private AcquisitionFiles() {}

  static String digest(byte[] content) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }

  static boolean safeComponent(String value) {
    return value != null
        && value.matches("[A-Za-z0-9._|:-]+")
        && !value.equals(".")
        && !value.equals("..");
  }

  static boolean isDigest(String value) {
    return value != null && value.matches("[0-9a-f]{64}");
  }

  static void write(Path destination, byte[] content) throws IOException {
    rejectSymlinks(destination);
    Path parent = destination.getParent();
    createDirectories(parent);
    Path part = destination.resolveSibling(destination.getFileName() + ".part");
    try {
      try (var channel =
          FileChannel.open(
              part,
              Set.of(
                  StandardOpenOption.CREATE,
                  StandardOpenOption.TRUNCATE_EXISTING,
                  StandardOpenOption.WRITE,
                  java.nio.file.LinkOption.NOFOLLOW_LINKS),
              PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
        var bytes = ByteBuffer.wrap(content);
        while (bytes.hasRemaining()) channel.write(bytes);
        channel.force(true);
      }
      Files.move(
          part, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      force(parent);
    } catch (IOException e) {
      try {
        Files.deleteIfExists(part);
      } catch (IOException cleanup) {
        e.addSuppressed(cleanup);
      }
      throw e;
    }
  }

  static void createDirectories(Path path) throws IOException {
    rejectSymlinks(path);
    if (Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
    Path parent = path.getParent();
    if (parent != null) createDirectories(parent);
    Files.createDirectories(
        path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    if (parent != null) force(parent);
  }

  static byte[] read(Path path) throws IOException {
    rejectSymlinks(path);
    return Files.readAllBytes(path);
  }

  static void rejectSymlinks(Path path) throws IOException {
    for (Path component = path.toAbsolutePath();
        component != null;
        component = component.getParent()) {
      if (Files.isSymbolicLink(component))
        throw new IOException("Acquisition path contains a symbolic link");
    }
  }

  static void writeRecord(Path path, Object record) throws IOException {
    var payload = JSON.valueToTree(record);
    var file = JSON.createObjectNode();
    file.set("payload", payload);
    file.put("digest", digest(JSON.writeValueAsBytes(payload)));
    write(path, JSON.writeValueAsBytes(file));
  }

  static <T> Optional<T> readRecord(Path path, Class<T> type) throws IOException {
    try {
      var file = JSON.readTree(read(path));
      var payload = file.path("payload");
      if (!payload.isObject()
          || !digest(JSON.writeValueAsBytes(payload)).equals(file.path("digest").asText(""))) {
        throw RevisionEvidence.invalid();
      }
      return Optional.of(JSON.treeToValue(payload, type));
    } catch (NoSuchFileException e) {
      return Optional.empty();
    } catch (JacksonException | IllegalArgumentException | NullPointerException e) {
      throw RevisionEvidence.invalid();
    }
  }

  static void force(Path dir) throws IOException {
    try (var channel = FileChannel.open(dir, StandardOpenOption.READ)) {
      channel.force(true);
    }
  }
}
