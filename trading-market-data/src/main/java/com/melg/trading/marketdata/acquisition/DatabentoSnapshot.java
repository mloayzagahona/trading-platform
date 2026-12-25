package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_ARCHIVE_INVALID;

import com.melg.trading.core.marketdata.AcquisitionException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** Validates the verified Databento snapshot metadata and its immutable file hashes. */
final class DatabentoSnapshot {
  static final String PROVIDER = "databento";
  static final String DATASET = "GLBX.MDP3";
  static final String SCHEMA = "ohlcv-1m";
  private static final String BARS_FILE = "bars.csv";
  private static final String METADATA_FILE = "metadata.json";

  record Snapshot(
      String provider,
      String dataset,
      String schema,
      String symbol,
      String instrumentId,
      String originalRole,
      String metadataSha256,
      String barsCsvSha256,
      int barCount,
      Map<String, String> rawFileHashes,
      List<DatabentoBarsCsv.Row> rows,
      byte[] metadataBytes,
      byte[] barsCsvBytes,
      Map<String, byte[]> rawFileBytes) {
    Snapshot {
      rawFileHashes = Map.copyOf(rawFileHashes);
      rows = List.copyOf(rows);
      metadataBytes = Arrays.copyOf(metadataBytes, metadataBytes.length);
      barsCsvBytes = Arrays.copyOf(barsCsvBytes, barsCsvBytes.length);
      Map<String, byte[]> copied = new HashMap<>();
      rawFileBytes.forEach((path, bytes) -> copied.put(path, Arrays.copyOf(bytes, bytes.length)));
      rawFileBytes = Map.copyOf(copied);
    }

    void copyTo(Path acquisitionRoot) throws IOException {
      Path destination = evidenceDirectory(acquisitionRoot);
      for (var entry : new TreeMap<>(rawFileBytes).entrySet()) {
        writeOnce(destination.resolve(entry.getKey()), entry.getValue());
      }
      writeOnce(destination.resolve(BARS_FILE), barsCsvBytes);
      writeOnce(destination.resolve(METADATA_FILE), metadataBytes);
    }

    private static void writeOnce(Path target, byte[] bytes) throws IOException {
      if (Files.exists(target)) {
        if (!Arrays.equals(AcquisitionFiles.read(target), bytes)) {
          throw new AcquisitionException(
              MD_ARCHIVE_INVALID, "Existing gap-fill snapshot evidence differs");
        }
        return;
      }
      AcquisitionFiles.write(target, bytes);
    }
  }

  private DatabentoSnapshot() {}

  /** The directory {@link Snapshot#copyTo} persists verified evidence under an acquisition root. */
  static Path evidenceDirectory(Path acquisitionRoot) {
    return acquisitionRoot.resolve("gap-fill").resolve("snapshot");
  }

  static Snapshot read(Path snapshotDirectory) throws IOException {
    if (snapshotDirectory == null) {
      throw DatabentoGapFill.invalid("Missing gap-fill snapshot directory");
    }
    Path directory = snapshotDirectory.toAbsolutePath().normalize();
    AcquisitionFiles.rejectSymlinks(directory);
    if (!Files.isDirectory(directory)) {
      throw DatabentoGapFill.invalid("Gap-fill snapshot directory is missing");
    }
    byte[] metadataBytes = AcquisitionFiles.read(directory.resolve(METADATA_FILE));
    try {
      JsonNode metadata = AcquisitionFiles.JSON.readTree(metadataBytes);
      if (!metadata.isObject()) {
        throw DatabentoGapFill.invalid("Invalid snapshot metadata");
      }
      String provider = text(metadata, "provider");
      String dataset = text(metadata, "dataset");
      String schema = text(metadata, "schema");
      String symbol = text(metadata, "raw_symbol");
      String role = text(metadata, "role");
      if (!PROVIDER.equals(provider) || !DATASET.equals(dataset) || !SCHEMA.equals(schema)) {
        throw DatabentoGapFill.invalid("Unsupported gap-fill snapshot provider or schema");
      }
      long instrumentId = integer(metadata, "confirmed_instrument_id");
      JsonNode bars = metadata.path("bars_csv");
      if (!bars.isObject()
          || !BARS_FILE.equals(bars.path("file").asText(""))
          || !bars.path("sha256").isString()
          || !isDigest(bars.path("sha256").asText(""))) {
        throw DatabentoGapFill.invalid("Invalid gap-fill bars metadata");
      }
      JsonNode rowCount = bars.path("row_count");
      if (!rowCount.isIntegralNumber() || !rowCount.canConvertToInt() || rowCount.asInt() <= 0) {
        throw DatabentoGapFill.invalid("Gap-fill snapshot must contain rows");
      }
      int declaredRows = rowCount.asInt();
      byte[] barsBytes = AcquisitionFiles.read(directory.resolve(BARS_FILE));
      String barsSha = AcquisitionFiles.digest(barsBytes);
      if (!barsSha.equals(bars.path("sha256").asText(""))) {
        throw DatabentoGapFill.invalid("Gap-fill bars hash mismatch");
      }
      Map<String, String> rawHashes = new TreeMap<>();
      Map<String, byte[]> rawBytes = new HashMap<>();
      JsonNode files = metadata.path("files");
      if (!files.isObject() || files.isEmpty()) {
        throw DatabentoGapFill.invalid("Gap-fill raw file metadata is missing");
      }
      for (var entry : files.properties()) {
        String relative = entry.getKey();
        requireRelativePath(relative);
        String digest = entry.getValue().asText("");
        if (!isDigest(digest)) throw DatabentoGapFill.invalid("Invalid gap-fill raw file digest");
        Path rawPath = directory.resolve(relative).normalize();
        if (!rawPath.startsWith(directory)) {
          throw DatabentoGapFill.invalid("Gap-fill raw path escape");
        }
        byte[] bytes = AcquisitionFiles.read(rawPath);
        if (!AcquisitionFiles.digest(bytes).equals(digest)) {
          throw DatabentoGapFill.invalid("Gap-fill raw file hash mismatch");
        }
        rawHashes.put(relative, digest);
        rawBytes.put(relative, bytes);
      }
      List<DatabentoBarsCsv.Row> rows =
          DatabentoBarsCsv.parse(barsBytes, declaredRows, instrumentId);
      return new Snapshot(
          provider,
          dataset,
          schema,
          symbol,
          Long.toString(instrumentId),
          role,
          AcquisitionFiles.digest(metadataBytes),
          barsSha,
          rows.size(),
          rawHashes,
          rows,
          metadataBytes,
          barsBytes,
          rawBytes);
    } catch (AcquisitionException e) {
      throw e;
    } catch (JacksonException
        | DateTimeException
        | ArithmeticException
        | IllegalArgumentException e) {
      throw DatabentoGapFill.invalid("Invalid gap-fill snapshot metadata");
    }
  }

  private static String text(JsonNode object, String field) {
    JsonNode node = object.path(field);
    if (!node.isString() || node.asText().isBlank()) {
      throw DatabentoGapFill.invalid("Missing gap-fill metadata field " + field);
    }
    return node.asText();
  }

  private static long integer(JsonNode object, String field) {
    JsonNode node = object.path(field);
    if (!node.isIntegralNumber() || !node.canConvertToLong()) {
      throw DatabentoGapFill.invalid("Invalid gap-fill metadata field " + field);
    }
    return node.asLong();
  }

  private static boolean isDigest(String value) {
    return value.matches("[0-9a-f]{64}");
  }

  private static void requireRelativePath(String relative) {
    if (relative.isBlank() || relative.startsWith("/") || relative.contains("..")) {
      throw DatabentoGapFill.invalid("Unsafe gap-fill raw file path");
    }
    for (String part : relative.split("/")) {
      if (!AcquisitionFiles.safeComponent(part)) {
        throw DatabentoGapFill.invalid("Unsafe gap-fill raw file path");
      }
    }
  }
}
