package com.melg.trading.app.marketdata;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class PacingHistory {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private PacingHistory() {}

  static ArrayList<Long> load(Path dir) {
    try {
      Path history = dir.resolve("history.json");
      rejectSymlinks(history);
      var record = JSON.readTree(Files.readAllBytes(history));
      if (record.path("inFlight").asBoolean(false)) return null;
      var values = record.path("startsMillis");
      if (!values.isArray()) return null;
      var starts = new ArrayList<Long>();
      for (JsonNode node : values) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) return null;
        long start = node.asLong();
        if (start < 0
            || start > Long.MAX_VALUE - 60_000
            || (!starts.isEmpty() && start < starts.getLast())) return null;
        starts.add(start);
      }
      return starts;
    } catch (IOException | JacksonException e) {
      return null;
    }
  }

  static void save(Path dir, List<Long> starts) throws IOException {
    save(dir, starts, false);
  }

  static void save(Path dir, List<Long> starts, boolean inFlight) throws IOException {
    Path part = dir.resolve("history.json.part");
    Path history = dir.resolve("history.json");
    rejectSymlinks(part);
    rejectSymlinks(history);
    var bytes =
        ByteBuffer.wrap(
            JSON.writeValueAsBytes(Map.of("startsMillis", starts, "inFlight", inFlight)));
    try (var channel =
        FileChannel.open(
            part,
            Set.of(
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS),
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
      while (bytes.hasRemaining()) channel.write(bytes);
      channel.force(true);
    }
    Files.move(part, history, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    try (var directory = FileChannel.open(dir, StandardOpenOption.READ)) {
      directory.force(true);
    }
  }

  static void rejectSymlinks(Path path) throws IOException {
    for (Path component = path.toAbsolutePath();
        component != null;
        component = component.getParent()) {
      if (Files.isSymbolicLink(component))
        throw new IOException("Pacing path contains a symbolic link");
    }
  }
}
