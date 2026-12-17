package com.melg.trading.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Exports the existing bullish P5 JadeCap known-answer case as portable CLI input files. */
final class P6FixtureExporter {
  static final Path INSTRUMENT_METADATA =
      Path.of("../data/synthetic/p4-replay/instruments.yaml").toAbsolutePath().normalize();
  static final String METADATA_FILE = "instruments.yaml";
  static final String DIGEST_FILE = "digests.sha256";

  private P6FixtureExporter() {}

  static Export export(Path directory) throws IOException {
    Files.createDirectories(directory);
    var rows = P5ReplayFixture.qualified();
    rows.put(P5ReplayFixture.SETUP + 2, "100,101,99.75,100");
    rows.put(P5ReplayFixture.SETUP + 3, "100,101,97,100");
    P5ReplayFixture replay =
        P5ReplayFixture.write(directory, P5ReplayFixture.SETUP + 8, false, rows);
    Path metadata = directory.resolve(METADATA_FILE);
    Files.copy(INSTRUMENT_METADATA, metadata, StandardCopyOption.REPLACE_EXISTING);
    Path digests = directory.resolve(DIGEST_FILE);
    Files.writeString(digests, digestLines(directory), StandardCharsets.UTF_8);
    return new Export(replay, metadata, digests, directory.resolve("bars.csv"));
  }

  static Map<String, byte[]> readExport(Path directory) throws IOException {
    var files = new LinkedHashMap<String, byte[]>();
    for (String name : new String[] {"bars.csv", "calendar.yaml", METADATA_FILE, DIGEST_FILE}) {
      files.put(name, Files.readAllBytes(directory.resolve(name)));
    }
    return files;
  }

  private static String digestLines(Path directory) throws IOException {
    var lines = new StringBuilder();
    for (String name : new String[] {"bars.csv", "calendar.yaml", METADATA_FILE}) {
      lines.append(sha256(directory.resolve(name))).append("  ").append(name).append('\n');
    }
    return lines.toString();
  }

  private static String sha256(Path file) throws IOException {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(Files.readAllBytes(file)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }

  record Export(P5ReplayFixture replay, Path metadata, Path digests, Path bars) {}
}
