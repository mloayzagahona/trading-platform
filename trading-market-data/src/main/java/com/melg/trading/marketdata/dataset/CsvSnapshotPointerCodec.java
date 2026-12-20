package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.SnapshotException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;

final class CsvSnapshotPointerCodec {
  private CsvSnapshotPointerCodec() {}

  static Pointer read(Path root, String profileId) {
    Path pointerPath = root.resolve("profiles").resolve(profileId).resolve("current.json");
    try {
      CanonicalM1.requireNoSymlinks(root, pointerPath);
    } catch (M1Exception exception) {
      throw new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot generation is corrupt");
    }
    if (!Files.isRegularFile(pointerPath)) {
      throw new SnapshotException("MD_PROFILE_INVALID", "profile has no current snapshot");
    }
    try {
      Pointer pointer = parse(Files.readAllBytes(pointerPath));
      if (!safeComponent(pointer.datasetId().value())) {
        throw new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot pointer is corrupt");
      }
      return pointer;
    } catch (IOException exception) {
      throw new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot pointer is unreadable");
    }
  }

  static Pointer parse(byte[] bytes) {
    try {
      JsonNode root = CanonicalM1.JSON.readTree(bytes);
      if (root == null
          || !root.isObject()
          || schemaVersion(root) != CsvSnapshotManifest.SCHEMA_VERSION) {
        throw corrupt();
      }
      return new Pointer(new DatasetId(text(root, "datasetId")), text(root, "manifestDigest"));
    } catch (SnapshotException exception) {
      throw exception;
    } catch (RuntimeException exception) {
      throw corrupt();
    }
  }

  static byte[] bytes(DatasetId datasetId, String manifestDigest) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("schemaVersion", CsvSnapshotManifest.SCHEMA_VERSION);
    payload.put("datasetId", datasetId.value());
    payload.put("manifestDigest", manifestDigest);
    return CanonicalM1.JSON.writeValueAsBytes(payload);
  }

  record Pointer(DatasetId datasetId, String manifestDigest) {
    Pointer {
      if (datasetId == null || datasetId.value() == null || datasetId.value().isBlank()) {
        throw corrupt();
      }
      if (manifestDigest == null || manifestDigest.isBlank()) {
        throw corrupt();
      }
    }
  }

  private static int schemaVersion(JsonNode root) {
    JsonNode version = root.get("schemaVersion");
    if (version == null || !version.isIntegralNumber() || !version.canConvertToInt()) {
      throw corrupt();
    }
    return version.asInt();
  }

  private static String text(JsonNode root, String field) {
    JsonNode value = root.get(field);
    if (value == null || !value.isString() || value.asText().isBlank()) {
      throw corrupt();
    }
    return value.asText();
  }

  private static SnapshotException corrupt() {
    return new SnapshotException("MD_SNAPSHOT_CORRUPT", "snapshot pointer is corrupt");
  }

  static boolean safeComponent(String value) {
    return value != null
        && !value.isBlank()
        && !value.equals(".")
        && !value.equals("..")
        && value.indexOf('/') < 0
        && value.indexOf('\\') < 0
        && value.indexOf('\0') < 0;
  }
}
