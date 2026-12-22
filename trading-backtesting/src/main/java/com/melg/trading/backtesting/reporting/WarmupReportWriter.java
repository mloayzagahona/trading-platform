package com.melg.trading.backtesting.reporting;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import com.melg.trading.backtesting.warmup.WarmupReport;
import com.melg.trading.backtesting.warmup.WarmupReport.Dependency;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/** Writes one deterministic warmup-readiness log for either status. */
public final class WarmupReportWriter {
  private static final String FILE_NAME = "warmup-readiness.json";
  private static final DateTimeFormatter NEW_YORK =
      DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.of("America/New_York"));

  private WarmupReportWriter() {}

  public static Path write(Path directory, WarmupReport report) throws IOException {
    String json = JsonSupport.write(document(report));
    Files.createDirectories(directory);
    Path target = directory.resolve(FILE_NAME);
    Path temporary = Files.createTempFile(directory, "." + FILE_NAME + "-", ".tmp");
    try {
      Files.writeString(temporary, json, UTF_8);
      try {
        Files.move(temporary, target, ATOMIC_MOVE, REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temporary, target, REPLACE_EXISTING);
      }
      return target;
    } catch (IOException | RuntimeException failure) {
      try {
        Files.deleteIfExists(temporary);
      } catch (IOException cleanup) {
        failure.addSuppressed(cleanup);
      }
      throw failure;
    }
  }

  private static Map<String, Object> document(WarmupReport report) {
    var document = new LinkedHashMap<String, Object>();
    document.put("schemaVersion", 1);
    document.put("contractId", report.contractId());
    document.put("profileId", report.profileId());
    document.put("profileVersion", report.profileVersion());
    document.put("calendarVersion", report.calendarVersion());
    document.put("calendarDigest", report.calendarDigest());
    document.put("requestedWarmupStart", report.initialWarmupStart().toString());
    document.put("selectedWarmupStart", report.selectedWarmupStart().toString());
    document.put(
        "selectedWarmupOpen", report.selectedWarmupOpen().map(Object::toString).orElse(null));
    document.put(
        "selectedWarmupOpenNewYork",
        report.selectedWarmupOpen().map(NEW_YORK::format).orElse(null));
    document.put("evaluationStartDate", report.evaluationStartDate().toString());
    document.put("evaluationBoundary", report.evaluationBoundary().toString());
    document.put("evaluationBoundaryNewYork", NEW_YORK.format(report.evaluationBoundary()));
    document.put("status", report.status().name());
    document.put("extendedSessions", report.extendedSessions());
    document.put(
        "dependencies",
        report.dependencies().stream().map(WarmupReportWriter::dependency).toList());
    document.put("limitations", report.limitations());
    return document;
  }

  private static Map<String, Object> dependency(Dependency dependency) {
    var document = new LinkedHashMap<String, Object>();
    document.put("name", dependency.name());
    document.put("timeframe", dependency.timeframe());
    document.put("requiredBars", dependency.requiredBars());
    document.put("scheduledBars", dependency.scheduledBars());
    document.put("verifiedBars", dependency.verifiedBars());
    document.put("ready", dependency.ready());
    document.put("reason", dependency.reason());
    return document;
  }
}
