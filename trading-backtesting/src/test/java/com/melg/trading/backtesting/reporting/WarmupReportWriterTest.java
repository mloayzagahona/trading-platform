package com.melg.trading.backtesting.reporting;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.backtesting.warmup.WarmupReport;
import com.melg.trading.backtesting.warmup.WarmupReport.Dependency;
import com.melg.trading.backtesting.warmup.WarmupReport.Status;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class WarmupReportWriterTest {
  private static final String DIGEST = "0".repeat(64);
  private static final LocalDate REQUESTED = LocalDate.parse("2026-10-01");
  private static final LocalDate EVALUATION = LocalDate.parse("2026-11-02");
  private static final Instant BOUNDARY = Instant.parse("2026-11-01T23:00:00Z");
  private static final List<String> LIMITATIONS =
      List.of(
          "READINESS_COUNTS_DO_NOT_REPLAY_DETECTOR_STATE",
          "M1_COVERAGE_REQUIRES_OBSERVED_BARS_NOT_NO_TRADE_CLASSIFICATION",
          "H4_OBJECTIVE_HORIZON_IS_DECLARED_MINIMUM",
          "OLDER_FVG_STATE_NOT_VERIFIED",
          "POI_FALLBACK_STATE_NOT_VERIFIED",
          "OLDER_H4_OBJECTIVE_STATE_NOT_VERIFIED",
          "WARMUP_EXTENDED_ON_SAME_CONTRACT_ONLY");

  @TempDir Path temp;

  @Test
  void warmupLogIsDeterministicAndRecordsLimitations() throws IOException {
    WarmupReport report = extendedReport();
    Path directory = temp.resolve("nested/one");
    Path output = WarmupReportWriter.write(directory, report);

    assertEquals(directory.resolve("warmup-readiness.json"), output);
    assertEquals(
        """
        {"schemaVersion":1,"contractId":"SYNTHETIC","profileId":"ttfm","profileVersion":"0.7",\
        "calendarVersion":"synthetic-v1","calendarDigest":"%s",\
        "requestedWarmupStart":"2026-10-01","selectedWarmupStart":"2026-09-28",\
        "selectedWarmupOpen":"2026-09-27T22:00:00Z",\
        "selectedWarmupOpenNewYork":"2026-09-27T18:00:00-04:00",\
        "evaluationStartDate":"2026-11-02","evaluationBoundary":"2026-11-01T23:00:00Z",\
        "evaluationBoundaryNewYork":"2026-11-01T18:00:00-05:00",\
        "status":"READY","extendedSessions":3,"dependencies":[\
        {"name":"M1_SESSION_COVERAGE","timeframe":"1m","requiredBars":34500,\
        "scheduledBars":34500,"verifiedBars":34500,"ready":true,"reason":"OK"},\
        {"name":"H4_OBJECTIVE","timeframe":"4h","requiredBars":20,\
        "scheduledBars":125,"verifiedBars":20,"ready":true,"reason":"OK"}],\
        "limitations":["READINESS_COUNTS_DO_NOT_REPLAY_DETECTOR_STATE",\
        "M1_COVERAGE_REQUIRES_OBSERVED_BARS_NOT_NO_TRADE_CLASSIFICATION",\
        "H4_OBJECTIVE_HORIZON_IS_DECLARED_MINIMUM","OLDER_FVG_STATE_NOT_VERIFIED",\
        "POI_FALLBACK_STATE_NOT_VERIFIED","OLDER_H4_OBJECTIVE_STATE_NOT_VERIFIED",\
        "WARMUP_EXTENDED_ON_SAME_CONTRACT_ONLY"]}
        """
            .formatted(DIGEST)
            .stripTrailing(),
        Files.readString(output));
    byte[] bytes = Files.readAllBytes(output);
    assertArrayEquals(
        bytes, Files.readAllBytes(WarmupReportWriter.write(temp.resolve("two"), report)));

    Files.writeString(output, "old report");
    assertEquals(output, WarmupReportWriter.write(directory, report));
    assertArrayEquals(bytes, Files.readAllBytes(output));
    try (var files = Files.list(directory)) {
      assertEquals(List.of(output), files.toList());
    }
  }

  @Test
  void publishesNotReadyWithNullWhenNoWarmupSessionIsSelected() throws IOException {
    var report =
        new WarmupReport(
            "SYNTHETIC",
            "ttfm",
            "0.7",
            "synthetic-v1",
            DIGEST,
            REQUESTED,
            REQUESTED,
            Optional.empty(),
            EVALUATION,
            BOUNDARY,
            Status.NOT_READY,
            0,
            List.of(new Dependency("DAILY_BIAS_POI", "1d", 25, 0, 0, false, "INSUFFICIENT_DAILY")),
            List.of("INSUFFICIENT_CALENDAR_HISTORY"));
    String output = Files.readString(WarmupReportWriter.write(temp, report));

    assertEquals(
        """
        {"schemaVersion":1,"contractId":"SYNTHETIC","profileId":"ttfm","profileVersion":"0.7",\
        "calendarVersion":"synthetic-v1","calendarDigest":"%s",\
        "requestedWarmupStart":"2026-10-01","selectedWarmupStart":"2026-10-01",\
        "selectedWarmupOpen":null,"selectedWarmupOpenNewYork":null,\
        "evaluationStartDate":"2026-11-02","evaluationBoundary":"2026-11-01T23:00:00Z",\
        "evaluationBoundaryNewYork":"2026-11-01T18:00:00-05:00",\
        "status":"NOT_READY","extendedSessions":0,"dependencies":[\
        {"name":"DAILY_BIAS_POI","timeframe":"1d","requiredBars":25,\
        "scheduledBars":0,"verifiedBars":0,"ready":false,"reason":"INSUFFICIENT_DAILY"}],\
        "limitations":["INSUFFICIENT_CALENDAR_HISTORY"]}
        """
            .formatted(DIGEST)
            .stripTrailing(),
        output);
  }

  @Test
  void refusesANonDirectoryWithoutReplacingIt() throws IOException {
    Path file = Files.writeString(temp.resolve("not-a-directory"), "keep me");

    assertThrows(IOException.class, () -> WarmupReportWriter.write(file, extendedReport()));
    assertEquals("keep me", Files.readString(file));
  }

  private static WarmupReport extendedReport() {
    return new WarmupReport(
        "SYNTHETIC",
        "ttfm",
        "0.7",
        "synthetic-v1",
        DIGEST,
        REQUESTED,
        LocalDate.parse("2026-09-28"),
        Optional.of(Instant.parse("2026-09-27T22:00:00Z")),
        EVALUATION,
        BOUNDARY,
        Status.READY,
        3,
        List.of(
            new Dependency("M1_SESSION_COVERAGE", "1m", 34500, 34500, 34500, true, "OK"),
            new Dependency("H4_OBJECTIVE", "4h", 20, 125, 20, true, "OK")),
        LIMITATIONS);
  }
}
