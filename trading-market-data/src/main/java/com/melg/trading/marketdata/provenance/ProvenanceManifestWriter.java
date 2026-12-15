package com.melg.trading.marketdata.provenance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes the run provenance manifest atomically: writes to a temporary file inside the results
 * directory, then moves it into place, so a failed write leaves neither a manifest nor a partial
 * artifact behind.
 */
public final class ProvenanceManifestWriter {
  static final String MANIFEST_FILE_NAME = "manifest.json";
  private static final String TEMP_FILE_PREFIX = ".provenance-manifest-";
  private static final String TEMP_FILE_SUFFIX = ".tmp";

  private final JsonMapper jsonMapper = JsonMapper.builder().build();

  /** Writes the manifest into the configured results directory, replacing any previous manifest. */
  public void write(ProvenanceManifest manifest, Path resultsDirectory) throws IOException {
    byte[] content =
        (jsonMapper.writeValueAsString(manifest) + "\n").getBytes(StandardCharsets.UTF_8);
    Path temporary = Files.createTempFile(resultsDirectory, TEMP_FILE_PREFIX, TEMP_FILE_SUFFIX);
    try {
      Files.write(temporary, content);
      Files.move(
          temporary, resultsDirectory.resolve(MANIFEST_FILE_NAME), StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      deleteQuietly(temporary);
      throw e;
    }
  }

  private static void deleteQuietly(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException cleanup) {
      // Best effort: the original failure remains the run's diagnostic.
    }
  }
}
