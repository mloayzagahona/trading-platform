package com.melg.trading.app.marketdata;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class PacingHistory {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private PacingHistory() {}

  static ArrayList<Long> load(Path dir) {
    try {
      var values =
          JSON.readTree(Files.readAllBytes(dir.resolve("history.json"))).path("startsMillis");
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
    Path part = dir.resolve("history.json.part");
    var bytes = ByteBuffer.wrap(JSON.writeValueAsBytes(Map.of("startsMillis", starts)));
    try (var channel =
        FileChannel.open(
            part,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE)) {
      while (bytes.hasRemaining()) channel.write(bytes);
      channel.force(true);
    }
    Files.move(
        part,
        dir.resolve("history.json"),
        StandardCopyOption.ATOMIC_MOVE,
        StandardCopyOption.REPLACE_EXISTING);
    try (var directory = FileChannel.open(dir, StandardOpenOption.READ)) {
      directory.force(true);
    }
  }
}
