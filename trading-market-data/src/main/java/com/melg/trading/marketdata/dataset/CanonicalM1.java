package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Canonical M1 artifact writer/reader: fixed v0.1 21-column layout, monthly UTC partitions, SHA-256
 * logical digest.
 */
public final class CanonicalM1 {
  public static final String SCHEMA_VERSION = "0.1";
  public static final String MANIFEST_NAME = "manifest.json";
  static final String[] HEADER = {
    "root", "venue", "contract_id", "ticker", "timeframe", "bar_start", "bar_end", "session_date",
    "open", "high", "low", "close", "volume", "dollar_volume", "trade_count", "source_bar_count",
    "expected_trading_minutes", "observed_minutes", "verified_no_trade_minutes", "quality", "source"
  };
  private static final DateTimeFormatter INSTANT_FMT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx");

  static final JsonMapper JSON =
      JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

  private CanonicalM1() {}

  /**
   * Validates, normalizes and writes a canonical M1 artifact at {@code artifact} (the caller's
   * generation directory, e.g. {@code <parent>/snapshots/<generation>}). Returns the canonical
   * logical digest. Reuses an already-verified artifact on retry; refuses a tampered one.
   */
  public static String write(
      Path artifact, java.util.stream.Stream<MinuteBar> bars, MarketDataMetadata metadata) {
    Objects.requireNonNull(artifact, "artifact");
    Objects.requireNonNull(bars, "bars");
    Objects.requireNonNull(metadata, "metadata");
    if (Files.isDirectory(artifact)) {
      if (verifiedSnapshot(artifact, metadata)) {
        return storedDigest(artifact);
      }
      throw new M1Exception(
          M1Exception.Code.M1_ARTIFACT_INVALID, "artifact exists but is not valid");
    }

    List<MinuteBar> normalized = collapseAndSort(validateAndNormalize(bars.toList(), metadata));
    CoverageAssessment coverage = MinuteCoverage.assess(metadata, normalized.stream());
    if (coverage.unknownMinutes() > 0) {
      throw new M1Exception(
          M1Exception.Code.M1_COVERAGE_UNRESOLVED,
          "unknown eligible minutes: " + coverage.unknownMinutes());
    }

    Path tmpDir;
    try {
      Path parent =
          artifact.getParent() == null ? Path.of(".").toAbsolutePath() : artifact.getParent();
      Files.createDirectories(parent);
      tmpDir = Files.createTempDirectory(parent, artifact.getFileName() + ".tmp-");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    try {
      List<Map<String, Object>> fileRecords = new ArrayList<>();
      // group rows by contract + UTC month
      Map<ContractMonth, List<MinuteBar>> partitions = new LinkedHashMap<>();
      for (MinuteBar bar : normalized) {
        java.time.ZonedDateTime zdt = bar.barStart().atZone(ZoneOffset.UTC);
        ContractMonth key = new ContractMonth(bar.contractId(), zdt.getYear(), zdt.getMonthValue());
        partitions.computeIfAbsent(key, k -> new ArrayList<>()).add(bar);
      }
      for (Map.Entry<ContractMonth, List<MinuteBar>> entry : partitions.entrySet()) {
        ContractMonth key = entry.getKey();
        MarketDataMetadata.ContractTick tick =
            metadata.contracts().stream()
                .filter(c -> c.contractId().equals(key.contractId()))
                .findFirst()
                .orElseThrow();
        String month = String.format("%04d-%02d", key.year(), key.month());
        String relative =
            "canonical/" + tick.root() + "/" + key.contractId() + "/1m/" + month + ".csv";
        List<String> lines = new ArrayList<>();
        lines.add(String.join(",", HEADER));
        for (MinuteBar bar : entry.getValue()) {
          lines.add(csvLine(bar, tick));
        }
        byte[] bytes = (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8);
        Path partitionPath = tmpDir.resolve(relative);
        Files.createDirectories(partitionPath.getParent());
        writeFileDurable(partitionPath, bytes);
        fileRecords.add(
            Map.of(
                "path",
                relative,
                "sha256",
                hex(sha256(bytes)),
                "bytes",
                (long) bytes.length,
                "rows",
                (long) entry.getValue().size()));
      }
      fileRecords.sort(Comparator.comparing(r -> (String) r.get("path")));

      String metadataDigest = metadataDigest(metadata);
      Map<String, Object> coverageJson = new LinkedHashMap<>();
      coverageJson.put("expected", coverage.expectedTradingMinutes());
      coverageJson.put("observed", coverage.observedMinutes());
      coverageJson.put("verifiedNoTrade", coverage.verifiedNoTradeMinutes());
      coverageJson.put("scheduledClosure", coverage.scheduledClosureMinutes());
      coverageJson.put("unknown", coverage.unknownMinutes());
      String digest = logicalDigest(normalized, coverage, metadataDigest);

      Map<String, Object> manifest = new LinkedHashMap<>();
      manifest.put("schemaVersion", SCHEMA_VERSION);
      manifest.put("rights_reference", metadata.rights().reference());
      manifest.put("rights_source", metadata.rights().source());
      manifest.put("rights_account", metadata.rights().account());
      manifest.put("logicalDigest", digest);
      manifest.put("metadataDigest", metadataDigest);
      manifest.put("calendarVersion", metadata.schedule().version());
      manifest.put("calendarDigest", metadata.manifestHashes().get("schedule"));
      if (metadata.gapFill() != null) {
        manifest.put("gap_fill", gapFillLineage(metadata.gapFill()));
      }
      manifest.put("coverage", coverageJson);
      manifest.put("files", fileRecords);
      writeFileDurable(tmpDir.resolve(MANIFEST_NAME), JSON.writeValueAsBytes(manifest));

      fsyncDir(tmpDir);
      Path target = artifact;
      if (target.getParent() == null) {
        throw new M1Exception(
            M1Exception.Code.M1_INPUT_INVALID,
            "artifact path must name a file or directory, not root");
      }
      Files.createDirectories(target.getParent());
      fsyncDir(target.getParent());
      Files.move(tmpDir, target, StandardCopyOption.ATOMIC_MOVE);
      fsyncDir(target.getParent());
      return digest;
    } catch (IOException e) {
      deleteQuietly(tmpDir);
      throw new UncheckedIOException(e);
    } catch (RuntimeException e) {
      deleteQuietly(tmpDir);
      throw e;
    }
  }

  private record ContractMonth(String contractId, int year, int month) {}

  /* ---------- open ---------- */

  /**
   * Verifies the artifact at {@code artifact} against {@code metadata} (manifest file hashes,
   * schema version, logical digest, metadata/evidence identity) and returns a materialized, ordered
   * stream. Any failure throws {@code M1_ARTIFACT_INVALID} before any row is emitted.
   */
  public static java.util.stream.Stream<MinuteBar> open(
      Path artifact, MarketDataMetadata metadata) {
    Objects.requireNonNull(artifact, "artifact");
    Objects.requireNonNull(metadata, "metadata");
    Path manifestPath = artifact.resolve(MANIFEST_NAME);
    try {
      requireNoSymlinks(artifact, artifact);
      requireNoSymlinks(artifact, manifestPath);
      if (!Files.isDirectory(artifact) || !Files.isRegularFile(manifestPath)) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "missing artifact or manifest");
      }
      Map<String, Object> manifest = JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
      if (!SCHEMA_VERSION.equals(manifest.get("schemaVersion"))) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "unsupported schema version");
      }
      verifyRights(manifest, metadata.rights());
      verifyGapFill(manifest, metadata.gapFill());
      String metadataDigest = (String) manifest.get("metadataDigest");
      if (!metadataDigest(metadata).equals(metadataDigest)) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "metadata identity mismatch");
      }
      String calendarVersion = (String) manifest.get("calendarVersion");
      if (!Objects.equals(calendarVersion, metadata.schedule().version())) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "calendar version mismatch");
      }
      String calendarDigest = (String) manifest.get("calendarDigest");
      if (!Objects.equals(calendarDigest, metadata.manifestHashes().get("schedule"))) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "calendar digest mismatch");
      }
      List<Map<String, Object>> files = castFileList(manifest.get("files"));
      files.sort(Comparator.comparing(f -> (String) f.get("path")));
      List<MinuteBar> rows = new ArrayList<>();
      for (Map<String, Object> f : files) {
        String relative = (String) f.get("path");
        if (relative == null || relative.startsWith("/") || relative.contains("..")) {
          throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "path escape in manifest");
        }
        Path partition = artifact.resolve(relative).normalize();
        if (!partition.startsWith(artifact.normalize()) || !Files.isRegularFile(partition)) {
          throw new M1Exception(
              M1Exception.Code.M1_ARTIFACT_INVALID, "missing partition " + relative);
        }
        requireNoSymlinks(artifact, partition);
        byte[] bytes = Files.readAllBytes(partition);
        String expectedHash = (String) f.get("sha256");
        Object expectedBytes = f.get("bytes");
        Object expectedRows = f.get("rows");
        if (expectedHash == null || !expectedHash.equals(hex(sha256(bytes)))) {
          throw new M1Exception(
              M1Exception.Code.M1_ARTIFACT_INVALID, "partition hash mismatch " + relative);
        }
        if (expectedBytes == null || !(bytes.length == ((Number) expectedBytes).longValue())) {
          throw new M1Exception(
              M1Exception.Code.M1_ARTIFACT_INVALID, "partition size mismatch " + relative);
        }
        String content = new String(bytes, StandardCharsets.UTF_8);
        String[] rawLines = content.split("\r?\n");
        List<String> lines = new ArrayList<>(List.of(rawLines));
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
          lines.remove(lines.size() - 1);
        }
        if (lines.isEmpty() || !String.join(",", HEADER).equals(lines.get(0))) {
          throw new M1Exception(
              M1Exception.Code.M1_ARTIFACT_INVALID, "header mismatch in " + relative);
        }
        String[] pathParts = relative.split("/");
        String contractId = pathParts.length >= 3 ? pathParts[2] : null;
        MarketDataMetadata.ContractTick tick =
            metadata.contracts().stream()
                .filter(c -> c.contractId().equals(contractId))
                .findFirst()
                .orElseThrow(() ->
                    new M1Exception(
                        M1Exception.Code.M1_ARTIFACT_INVALID,
                        "unknown contract for partition " + relative));
        List<MinuteBar> parsed = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
          if (lines.get(i).isEmpty()) continue;
          parsed.add(parseRow(lines.get(i), tick));
        }
        if (expectedRows == null || parsed.size() != ((Number) expectedRows).longValue()) {
          throw new M1Exception(
              M1Exception.Code.M1_ARTIFACT_INVALID, "row count mismatch " + relative);
        }
        rows.addAll(parsed);
      }
      rows.sort(rowComparator());
      CoverageAssessment coverage = MinuteCoverage.assess(metadata, rows.stream());
      String stored = (String) manifest.get("logicalDigest");
      String computed = logicalDigest(rows, coverage, metadataDigest(metadata));
      if (!computed.equals(stored)) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "logical digest mismatch");
      }
      return rows.stream();
    } catch (M1Exception e) {
      throw e;
    } catch (IOException | RuntimeException e) {
      throw new M1Exception(
          M1Exception.Code.M1_ARTIFACT_INVALID, "artifact unreadable: " + e.getMessage());
    }
  }

  /* ---------- internals ---------- */

  private static void verifyRights(Map<String, Object> manifest, MarketDataMetadata.Rights rights) {
    requireManifestRight(manifest, "rights_reference", rights.reference());
    requireManifestRight(manifest, "rights_source", rights.source());
    requireManifestRight(manifest, "rights_account", rights.account());
  }

  private static void requireManifestRight(
      Map<String, Object> manifest, String field, String expected) {
    Object value = manifest.get(field);
    if (!(value instanceof String text) || text.isBlank() || !text.equals(expected)) {
      throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "manifest rights mismatch");
    }
  }

  private static void verifyGapFill(
      Map<String, Object> manifest, MarketDataMetadata.GapFill gapFill) {
    Object stored = manifest.get("gap_fill");
    if (gapFill == null) {
      if (stored != null) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "unexpected gap-fill lineage");
      }
      return;
    }
    if (!(stored instanceof Map<?, ?>)) {
      throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "gap-fill lineage missing");
    }
    try {
      if (!JSON.writeValueAsString(stored)
          .equals(JSON.writeValueAsString(gapFillLineage(gapFill)))) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "gap-fill lineage mismatch");
      }
    } catch (RuntimeException e) {
      if (e instanceof M1Exception m1) {
        throw m1;
      }
      throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "gap-fill lineage unreadable");
    }
  }

  public static Map<String, Object> gapFillLineage(MarketDataMetadata.GapFill gapFill) {
    Map<String, Object> block = new LinkedHashMap<>();
    block.put("usage", gapFill.usage());
    block.put("provider", gapFill.provider());
    block.put("dataset", gapFill.dataset());
    block.put("schema", gapFill.schema());
    block.put("symbol", gapFill.symbol());
    block.put("instrument_id", gapFill.instrumentId());
    block.put("snapshot_metadata_sha256", gapFill.snapshotMetadataSha256());
    block.put("bars_csv_sha256", gapFill.barsCsvSha256());
    block.put("bars_csv_row_count", gapFill.barsCsvRowCount());
    Map<String, String> raw = new LinkedHashMap<>(gapFill.rawFileSha256());
    raw =
        new LinkedHashMap<>(
            raw.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .collect(
                    Collectors.toMap(
                        Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new)));
    block.put("raw_file_sha256", raw);
    block.put(
        "covered_ranges",
        gapFill.coveredRanges().stream()
            .map(range -> {
              Map<String, Object> entry = new LinkedHashMap<>();
              entry.put("start", range.start().toString());
              entry.put("end", range.end().toString());
              return entry;
            })
            .toList());
    block.put("filled_bar_count", gapFill.filledBarCount());
    block.put("original_role", gapFill.originalRole());
    block.put("rights_label", gapFill.rightsLabel());
    return block;
  }

  static void requireNoSymlinks(Path root, Path target) {
    Path absoluteRoot = root.toAbsolutePath().normalize();
    Path absoluteTarget = target.toAbsolutePath().normalize();
    if (!absoluteTarget.startsWith(absoluteRoot)) {
      throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "path escapes artifact");
    }
    if (Files.isSymbolicLink(absoluteRoot)) {
      throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "symbolic link in artifact");
    }
    Path cursor = absoluteRoot;
    for (Path component : absoluteRoot.relativize(absoluteTarget)) {
      cursor = cursor.resolve(component);
      if (Files.isSymbolicLink(cursor)) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "symbolic link in artifact");
      }
    }
  }

  private static boolean verifiedSnapshot(Path artifact, MarketDataMetadata metadata) {
    try {
      open(artifact, metadata).close();
      return true;
    } catch (M1Exception e) {
      return false;
    }
  }

  private static String storedDigest(Path artifact) {
    try {
      Map<String, Object> manifest =
          JSON.readValue(Files.readAllBytes(artifact.resolve(MANIFEST_NAME)), Map.class);
      return (String) manifest.get("logicalDigest");
    } catch (Exception e) {
      throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "manifest unreadable");
    }
  }

  private static List<MinuteBar> validateAndNormalize(
      List<MinuteBar> bars, MarketDataMetadata metadata) {
    Map<String, MarketDataMetadata.ContractTick> ticks =
        metadata.contracts().stream()
            .collect(
                Collectors.toMap(
                    MarketDataMetadata.ContractTick::contractId,
                    c -> c,
                    (a, b) -> {
                      throw new M1Exception(
                          M1Exception.Code.M1_INPUT_INVALID,
                          "duplicate contract " + a.contractId());
                    }));
    Map<String, List<MarketDataMetadata.CoverageWindow>> windowsByContract = new HashMap<>();
    for (MarketDataMetadata.CoverageWindow window : metadata.windows()) {
      windowsByContract.computeIfAbsent(window.contractId(), k -> new ArrayList<>()).add(window);
    }
    rejectOverlappingWindows(windowsByContract);
    validateMetadataShape(metadata, ticks);
    List<MinuteBar> out = new ArrayList<>();
    for (MinuteBar bar : bars) {
      if (bar == null) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "null bar");
      }
      if (bar.timeframe() != Timeframe.MINUTE_1) {
        throw new M1Exception(
            M1Exception.Code.M1_INPUT_INVALID, "unsupported timeframe " + bar.timeframe());
      }
      if (bar.barStart().getEpochSecond() % 60 != 0) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "barStart not minute-aligned");
      }
      if (!bar.barEnd().equals(bar.barStart().plusSeconds(60))) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "barEnd must be barStart + 60s");
      }
      MarketDataMetadata.ContractTick tick = ticks.get(bar.contractId());
      if (tick == null) {
        throw new M1Exception(
            M1Exception.Code.M1_INPUT_INVALID, "unknown contract " + bar.contractId());
      }
      if (bar.barStart().isBefore(metadata.schedule().start())
          || !bar.barStart().isBefore(metadata.schedule().end())) {
        throw new M1Exception(
            M1Exception.Code.M1_INPUT_INVALID,
            "barStart outside declared schedule " + metadata.schedule().version());
      }
      validatePrices(bar, tick);
      if (bar.volume() < 0) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "volume must be nonnegative");
      }
      if (bar.sourceBarCount() < 0
          || bar.expectedTradingMinutes() < 0
          || bar.observedMinutes() < 0
          || bar.verifiedNoTradeMinutes() < 0) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "counts must be nonnegative");
      }
      if (bar.observedMinutes() > bar.expectedTradingMinutes()) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "observed exceeds expected");
      }
      if (bar.dollarVolume() != null && bar.dollarVolume().signum() < 0) {
        throw new M1Exception(
            M1Exception.Code.M1_INPUT_INVALID, "dollarVolume must be nonnegative");
      }
      if (bar.tradeCount() != null && bar.tradeCount() < 0) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "tradeCount must be nonnegative");
      }
      List<MarketDataMetadata.CoverageWindow> contractWindows =
          windowsByContract.get(bar.contractId());
      boolean inDeclaredWindow =
          contractWindows != null
              && contractWindows.stream()
                  .anyMatch(
                      w -> !bar.barStart().isBefore(w.start()) && bar.barStart().isBefore(w.end()));
      if (!inDeclaredWindow) {
        throw new M1Exception(
            M1Exception.Code.M1_INPUT_INVALID, "barStart outside declared window");
      }
      if (bar.source().contains("\n") || bar.source().contains("\r")) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "source contains newline");
      }
      out.add(normalizeBar(bar));
    }
    return out;
  }

  private static void rejectOverlappingWindows(
      Map<String, List<MarketDataMetadata.CoverageWindow>> windowsByContract) {
    for (var entry : windowsByContract.entrySet()) {
      List<MarketDataMetadata.CoverageWindow> contractWindows = new ArrayList<>(entry.getValue());
      contractWindows.sort(Comparator.comparing(MarketDataMetadata.CoverageWindow::start));
      for (int i = 1; i < contractWindows.size(); i++) {
        MarketDataMetadata.CoverageWindow previous = contractWindows.get(i - 1);
        MarketDataMetadata.CoverageWindow current = contractWindows.get(i);
        if (current.start().isBefore(previous.end())) {
          throw new M1Exception(
              M1Exception.Code.M1_INPUT_INVALID,
              "overlapping windows for contract " + entry.getKey());
        }
      }
    }
  }

  private static void validateMetadataShape(
      MarketDataMetadata metadata, Map<String, MarketDataMetadata.ContractTick> ticks) {
    for (MarketDataMetadata.ContractTick tick : metadata.contracts()) {
      rejectUnsafe("root", tick.root());
      rejectUnsafe("venue", tick.venue());
      rejectUnsafe("ticker", tick.ticker());
      rejectUnsafe("contractId", tick.contractId());
    }
    for (MarketDataMetadata.CoverageWindow window : metadata.windows()) {
      rejectUnsafe("window contractId", window.contractId());
      if (!ticks.containsKey(window.contractId())) {
        throw new M1Exception(
            M1Exception.Code.M1_INPUT_INVALID,
            "window contract not declared: " + window.contractId());
      }
    }
    for (MarketDataMetadata.NoTradeEvidence evidence : metadata.noTradeEvidence()) {
      rejectUnsafe("evidence contractId", evidence.contractId());
      if (!ticks.containsKey(evidence.contractId())) {
        throw new M1Exception(
            M1Exception.Code.M1_INPUT_INVALID,
            "evidence contract not declared: " + evidence.contractId());
      }
    }
  }

  private static void rejectUnsafe(String field, String value) {
    if (value == null
        || value.isBlank()
        || value.contains("/")
        || value.contains("\\")
        || value.contains("..")
        || value.indexOf('\u0000') >= 0
        || value.codePoints().anyMatch(cp -> Character.isISOControl(cp))) {
      throw new M1Exception(
          M1Exception.Code.M1_INPUT_INVALID,
          "unsafe "
              + field
              + ": "
              + (value == null ? "null" : value.replaceAll("[\\u0000-\\u001f]", "?")));
    }
  }

  private static void validatePrices(MinuteBar bar, MarketDataMetadata.ContractTick tick) {
    for (BigDecimal p : List.of(bar.open(), bar.high(), bar.low(), bar.close())) {
      if (p.signum() <= 0) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "prices must be positive");
      }
      if (p.remainder(tick.tickSize()).signum() != 0) {
        throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "price off tick grid");
      }
    }
    if (bar.high().compareTo(bar.open()) < 0 || bar.high().compareTo(bar.close()) < 0) {
      throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "high must cover open and close");
    }
    if (bar.high().compareTo(bar.low()) < 0) {
      throw new M1Exception(M1Exception.Code.M1_INPUT_INVALID, "high must be >= low");
    }
    if (bar.low().compareTo(bar.open()) > 0 || bar.low().compareTo(bar.close()) > 0) {
      throw new M1Exception(
          M1Exception.Code.M1_INPUT_INVALID, "low must not exceed open and close");
    }
  }

  private static MinuteBar normalizeBar(MinuteBar bar) {
    return new MinuteBar(
        bar.contractId(),
        bar.timeframe(),
        bar.barStart(),
        bar.barEnd(),
        canon(bar.open()),
        canon(bar.high()),
        canon(bar.low()),
        canon(bar.close()),
        bar.volume(),
        bar.dollarVolume() == null ? null : canon(bar.dollarVolume()),
        bar.tradeCount(),
        bar.sourceBarCount(),
        bar.expectedTradingMinutes(),
        bar.observedMinutes(),
        bar.verifiedNoTradeMinutes(),
        bar.quality(),
        bar.source());
  }

  private static BigDecimal canon(BigDecimal d) {
    if (d == null) return null;
    BigDecimal n = d.stripTrailingZeros();
    return n.signum() == 0 ? BigDecimal.ZERO : n;
  }

  private static List<MinuteBar> collapseAndSort(List<MinuteBar> bars) {
    Map<String, List<MinuteBar>> byKey = new LinkedHashMap<>();
    for (MinuteBar bar : bars) {
      byKey.computeIfAbsent(key(bar), k -> new ArrayList<>()).add(bar);
    }
    List<MinuteBar> out = new ArrayList<>();
    byKey.entrySet().stream()
        .sorted(Map.Entry.comparingByKey())
        .forEach(entry -> {
          List<MinuteBar> atKey = entry.getValue();
          MinuteBar first = atKey.get(0);
          if (!atKey.stream().allMatch(b -> equal(first, b))) {
            throw new M1Exception(
                M1Exception.Code.M1_KEY_CONFLICT, "conflicting rows at key " + entry.getKey());
          }
          out.add(first);
        });
    out.sort(rowComparator());
    return out;
  }

  private static String key(MinuteBar b) {
    return b.contractId() + "|" + b.timeframe().label() + "|" + b.barStart().getEpochSecond();
  }

  private static boolean equal(MinuteBar a, MinuteBar b) {
    return a.contractId().equals(b.contractId())
        && a.timeframe() == b.timeframe()
        && a.barStart().equals(b.barStart())
        && a.barEnd().equals(b.barEnd())
        && canon(a.open()).compareTo(canon(b.open())) == 0
        && canon(a.high()).compareTo(canon(b.high())) == 0
        && canon(a.low()).compareTo(canon(b.low())) == 0
        && canon(a.close()).compareTo(canon(b.close())) == 0
        && a.volume() == b.volume()
        && (a.dollarVolume() == null
            ? b.dollarVolume() == null
            : canon(a.dollarVolume()).compareTo(canon(b.dollarVolume())) == 0)
        && (a.tradeCount() == null ? b.tradeCount() == null : a.tradeCount().equals(b.tradeCount()))
        && a.sourceBarCount() == b.sourceBarCount()
        && a.expectedTradingMinutes() == b.expectedTradingMinutes()
        && a.observedMinutes() == b.observedMinutes()
        && a.verifiedNoTradeMinutes() == b.verifiedNoTradeMinutes()
        && a.quality() == b.quality()
        && a.source().equals(b.source());
  }

  private static Comparator<MinuteBar> rowComparator() {
    return Comparator.<MinuteBar, String>comparing(MinuteBar::contractId)
        .thenComparing(b -> b.timeframe().label())
        .thenComparing(b -> b.barStart().getEpochSecond());
  }

  public static String metadataDigest(MarketDataMetadata metadata) {
    return hex(sha256(canonicalMetadataString(metadata).getBytes(StandardCharsets.UTF_8)));
  }

  static String canonicalMetadataString(MarketDataMetadata metadata) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("sourceIdentity", metadata.sourceIdentity());
    m.put("rightsReference", metadata.rights().reference());
    m.put("rightsSource", metadata.rights().source());
    m.put("rightsAccount", metadata.rights().account());
    m.put(
        "contracts",
        metadata.contracts().stream()
            .map(c -> {
              Map<String, Object> e = new LinkedHashMap<>();
              e.put("root", c.root());
              e.put("venue", c.venue());
              e.put("ticker", c.ticker());
              e.put("contractId", c.contractId());
              e.put("tickSize", canon(c.tickSize()).toPlainString());
              return e;
            })
            .sorted(
                Comparator.<Map<String, Object>, String>comparing(
                    x -> (String) x.get("contractId")))
            .toList());
    m.put(
        "windows",
        metadata.windows().stream()
            .map(w -> {
              Map<String, Object> e = new LinkedHashMap<>();
              e.put("contractId", w.contractId());
              e.put("start", w.start().toString());
              e.put("end", w.end().toString());
              return e;
            })
            .sorted(
                Comparator.<Map<String, Object>, String>comparing(
                    x -> (String) x.get("contractId")))
            .toList());
    Map<String, Object> schedule = new LinkedHashMap<>();
    schedule.put("version", metadata.schedule().version());
    schedule.put("start", metadata.schedule().start().toString());
    schedule.put("end", metadata.schedule().end().toString());
    m.put("schedule", schedule);
    m.put(
        "noTradeEvidence",
        metadata.noTradeEvidence().stream()
            .map(e -> {
              Map<String, Object> ev = new LinkedHashMap<>();
              ev.put("contractId", e.contractId());
              ev.put("minuteStart", e.minuteStart().toString());
              ev.put("kind", e.kind().name());
              ev.put("reason", e.reason());
              return ev;
            })
            .sorted(
                Comparator.<Map<String, Object>, String>comparing(x -> (String) x.get("contractId"))
                    .thenComparing(
                        Comparator.<Map<String, Object>, String>comparing(
                            x -> (String) x.get("minuteStart"))))
            .toList());
    Map<String, String> hashes = new LinkedHashMap<>(metadata.manifestHashes());
    hashes =
        new LinkedHashMap<>(
            hashes.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .collect(
                    Collectors.toMap(
                        Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new)));
    m.put("manifestHashes", hashes);
    if (metadata.gapFill() != null) {
      m.put("gapFill", gapFillLineage(metadata.gapFill()));
    }
    try {
      return JSON.writeValueAsString(m);
    } catch (RuntimeException e) {
      throw new IllegalStateException(e);
    }
  }

  public static String logicalDigest(
      List<MinuteBar> rows, CoverageAssessment coverage, String metadataDigest) {
    StringBuilder sb = new StringBuilder("canonical-m1/v0.1\n");
    for (MinuteBar bar : rows) {
      sb.append(rowDigestLine(bar)).append('\n');
    }
    sb.append("coverage:")
        .append(coverage.expectedTradingMinutes())
        .append(',')
        .append(coverage.observedMinutes())
        .append(',')
        .append(coverage.verifiedNoTradeMinutes())
        .append(',')
        .append(coverage.scheduledClosureMinutes())
        .append(',')
        .append(coverage.unknownMinutes())
        .append('\n');
    sb.append("metadataDigest:").append(metadataDigest).append('\n');
    return hex(sha256(sb.toString().getBytes(StandardCharsets.UTF_8)));
  }

  private static String rowDigestLine(MinuteBar bar) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("contract_id", bar.contractId());
    row.put("timeframe", bar.timeframe().label());
    row.put("bar_start", bar.barStart().toString());
    row.put("bar_end", bar.barEnd().toString());
    row.put("open", canon(bar.open()).toPlainString());
    row.put("high", canon(bar.high()).toPlainString());
    row.put("low", canon(bar.low()).toPlainString());
    row.put("close", canon(bar.close()).toPlainString());
    row.put("volume", bar.volume());
    row.put(
        "dollar_volume",
        bar.dollarVolume() == null ? null : canon(bar.dollarVolume()).toPlainString());
    row.put("trade_count", bar.tradeCount());
    row.put("source_bar_count", bar.sourceBarCount());
    row.put("expected_trading_minutes", bar.expectedTradingMinutes());
    row.put("observed_minutes", bar.observedMinutes());
    row.put("verified_no_trade_minutes", bar.verifiedNoTradeMinutes());
    row.put("quality", bar.quality().name());
    row.put("source", bar.source());
    try {
      return JSON.writeValueAsString(row);
    } catch (RuntimeException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String csvLine(MinuteBar bar, MarketDataMetadata.ContractTick tick) {
    String sessionDate = bar.barStart().atZone(ZoneOffset.UTC).toLocalDate().toString();
    String[] cells = {
      tick.root(),
      tick.venue(),
      bar.contractId(),
      tick.ticker(),
      bar.timeframe().label(),
      INSTANT_FMT.format(bar.barStart().atZone(ZoneOffset.UTC)),
      INSTANT_FMT.format(bar.barEnd().atZone(ZoneOffset.UTC)),
      sessionDate,
      canon(bar.open()).toPlainString(),
      canon(bar.high()).toPlainString(),
      canon(bar.low()).toPlainString(),
      canon(bar.close()).toPlainString(),
      Long.toString(bar.volume()),
      bar.dollarVolume() == null ? "" : canon(bar.dollarVolume()).toPlainString(),
      bar.tradeCount() == null ? "" : bar.tradeCount().toString(),
      Integer.toString(bar.sourceBarCount()),
      Integer.toString(bar.expectedTradingMinutes()),
      Integer.toString(bar.observedMinutes()),
      Integer.toString(bar.verifiedNoTradeMinutes()),
      bar.quality().name(),
      bar.source()
    };
    String[] escaped = new String[cells.length];
    for (int i = 0; i < cells.length; i++) escaped[i] = escapeCsv(cells[i]);
    return String.join(",", escaped);
  }

  private static String escapeCsv(String field) {
    if (field.contains(",")
        || field.contains("\"")
        || field.contains("\n")
        || field.contains("\r")) {
      return "\"" + field.replace("\"", "\"\"") + "\"";
    }
    return field;
  }

  private static MinuteBar parseRow(String line, MarketDataMetadata.ContractTick tick) {
    String[] cells = splitCsv(line);
    if (cells.length != HEADER.length) {
      throw new M1Exception(
          M1Exception.Code.M1_ARTIFACT_INVALID, "wrong column count " + cells.length);
    }
    Map<String, String> map = new LinkedHashMap<>();
    for (int i = 0; i < HEADER.length; i++) map.put(HEADER[i], cells[i]);
    try {
      if (!map.get("contract_id").equals(tick.contractId())) {
        throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "contract mismatch");
      }
      return new MinuteBar(
          map.get("contract_id"),
          Timeframe.fromLabel(map.get("timeframe")),
          OffsetDateTime.parse(map.get("bar_start"), INSTANT_FMT).toInstant(),
          OffsetDateTime.parse(map.get("bar_end"), INSTANT_FMT).toInstant(),
          new BigDecimal(map.get("open")),
          new BigDecimal(map.get("high")),
          new BigDecimal(map.get("low")),
          new BigDecimal(map.get("close")),
          Long.parseLong(map.get("volume")),
          map.get("dollar_volume").isEmpty() ? null : new BigDecimal(map.get("dollar_volume")),
          map.get("trade_count").isEmpty() ? null : Long.parseLong(map.get("trade_count")),
          Integer.parseInt(map.get("source_bar_count")),
          Integer.parseInt(map.get("expected_trading_minutes")),
          Integer.parseInt(map.get("observed_minutes")),
          Integer.parseInt(map.get("verified_no_trade_minutes")),
          Quality.valueOf(map.get("quality")),
          map.get("source"));
    } catch (M1Exception e) {
      throw e;
    } catch (Exception e) {
      throw new M1Exception(
          M1Exception.Code.M1_ARTIFACT_INVALID, "row unreadable: " + e.getMessage());
    }
  }

  private static String[] splitCsv(String line) {
    List<String> cells = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    boolean quoted = false;
    int i = 0;
    while (i < line.length()) {
      char c = line.charAt(i);
      if (quoted) {
        if (c == '"') {
          if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
            cur.append('"');
            i += 2;
            continue;
          }
          quoted = false;
          i++;
          continue;
        }
        cur.append(c);
        i++;
        continue;
      }
      if (c == '"' && cur.length() == 0) {
        quoted = true;
        i++;
        continue;
      }
      if (c == ',') {
        cells.add(cur.toString());
        cur = new StringBuilder();
        i++;
        continue;
      }
      cur.append(c);
      i++;
    }
    cells.add(cur.toString());
    return cells.toArray(new String[0]);
  }

  private static void writeFileDurable(Path path, byte[] bytes) {
    try {
      Files.createDirectories(path.getParent());
      try (java.nio.channels.FileChannel channel =
          java.nio.channels.FileChannel.open(
              path,
              StandardOpenOption.CREATE,
              StandardOpenOption.WRITE,
              StandardOpenOption.TRUNCATE_EXISTING)) {
        channel.write(java.nio.ByteBuffer.wrap(bytes));
        channel.force(true);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void fsyncDir(Path dir) {
    try (java.nio.channels.FileChannel channel =
        java.nio.channels.FileChannel.open(dir, StandardOpenOption.READ)) {
      channel.force(true);
    } catch (IOException | UnsupportedOperationException ignored) {
      // filesystem without directory fsync support; proceed
    }
  }

  private static void deleteQuietly(Path dir) {
    try (var walk = Files.walk(dir)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(p -> {
            try {
              Files.deleteIfExists(p);
            } catch (IOException ignored) {
            }
          });
    } catch (IOException ignored) {
    }
  }

  private static List<Map<String, Object>> castFileList(Object files) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (files instanceof List<?> raw) {
      for (Object o : raw) {
        if (o instanceof Map<?, ?> m) {
          Map<String, Object> copy = new LinkedHashMap<>();
          for (Map.Entry<?, ?> e : m.entrySet()) copy.put(String.valueOf(e.getKey()), e.getValue());
          out.add(copy);
        }
      }
    }
    return out;
  }

  static byte[] sha256(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String hex(byte[] bytes) {
    StringBuilder sb = new StringBuilder();
    for (byte b : bytes) sb.append(String.format("%02x", b));
    return sb.toString();
  }
}
