package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.marketdata.TpM1AcquisitionHost;
import com.melg.trading.core.BarSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class TradingApplicationTest {
  private static final String SOURCE_PROBE = "test-source-initialized";
  private static final String PROBE_CONFIGURATION =
      "--spring.main.sources=" + SourceProbe.class.getName();
  private static final String VALID_METADATA =
      """
      version: 2026-01
      instruments:
        - contractId: MNQ-SYNTHETIC
          root: MNQ
          exchange: NQ
          tickSize: 0.25
          pointValue: 2.00
          currency: USD
      """;
  private static final String VALID_CALENDAR =
      """
      id: XNYS
      version: 2026-01
      exchangeTimeZone: America/New_York
      closedDates:
        - 2026-01-19
      sessions:
        - tradingDay: 2026-01-15
          intervals:
            - open: 2026-01-15T09:30:00-05:00
              close: 2026-01-15T16:00:00-05:00
      """;
  private static final String VALID_CSV =
      """
      timestamp,open,high,low,close,volume
      2026-01-15T14:31:00Z,100.25,100.50,100.00,100.25,1000
      2026-01-15T14:32:00Z,100.25,100.75,100.00,100.50,2000
      2026-01-15T14:33:00Z,100.50,100.75,100.25,100.75,1500
      2026-01-15T14:34:00Z,100.75,101.00,100.50,100.75,1200
      2026-01-15T14:35:00Z,100.75,101.25,100.75,101.00,1800
      2026-01-15T14:36:00Z,101.00,101.25,100.75,101.25,900
      """;

  @TempDir Path logs;
  @TempDir Path fixtures;
  @TempDir Path results;

  @Test
  void startsAnActiveNonWebContext() {
    try (var context = TradingApplication.application().run(PROBE_CONFIGURATION)) {
      assertInstanceOf(AnnotationConfigApplicationContext.class, context);
      assertTrue(context.isActive());
      assertNotNull(context.getBean(TpM1AcquisitionHost.class));
    }
  }

  @Test
  void backtestModeAllowsSourceInitialization() throws Exception {
    CliProcess cli = CliProcess.run(logs, "--trading.mode=BACKTEST", PROBE_CONFIGURATION);

    assertEquals(0, cli.exitCode(), cli.output());
    assertTrue(cli.output().contains(SOURCE_PROBE), cli.output());
  }

  @ParameterizedTest
  @ValueSource(strings = {"LIVE", "PAPER", "UNRECOGNIZED", ""})
  void rejectsUnsupportedModesBeforeSourceInitialization(String mode) throws Exception {
    CliProcess cli = CliProcess.run(logs, "--trading.mode=" + mode, PROBE_CONFIGURATION);

    assertNotEquals(0, cli.exitCode(), cli.output());
    assertTrue(cli.output().contains("Unsupported trading mode: " + mode), cli.output());
    assertFalse(cli.output().contains(SOURCE_PROBE), cli.output());
    assertFalse(cli.output().contains("ReplayCompleted"), cli.output());
  }

  @Test
  void replaysConfiguredMarketDataWithoutOpeningProbeSource() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            marketDataArguments(
                "2026-01-15T14:30:00Z",
                "2026-01-15T14:35:00Z",
                write("bars.csv", VALID_CSV).toString(),
                write("instruments.yaml", VALID_METADATA).toString(),
                write("calendar.yaml", VALID_CALENDAR).toString(),
                "MNQ-SYNTHETIC",
                "1m",
                "2026-01",
                results.toString()));

    assertEquals(0, cli.exitCode(), cli.output());
    assertTrue(cli.output().contains("ReplayCompleted orders=0"), cli.output());
    assertTrue(cli.output().contains("Snapshot watermark="), cli.output());
    assertFalse(cli.output().contains(SOURCE_PROBE), cli.output());
  }

  @Test
  void publishesProvenanceManifestOnSuccess() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            marketDataArguments(
                "2026-01-15T14:30:00Z",
                "2026-01-15T14:35:00Z",
                write("bars.csv", VALID_CSV).toString(),
                write("instruments.yaml", VALID_METADATA).toString(),
                write("calendar.yaml", VALID_CALENDAR).toString(),
                "MNQ-SYNTHETIC",
                "1m",
                "2026-01",
                results.toString()));

    assertEquals(0, cli.exitCode(), cli.output());

    Path manifest = results.resolve("manifest.json");
    assertTrue(Files.isReadable(manifest), cli.output());
    JsonNode json = JsonMapper.builder().build().readTree(Files.readString(manifest));
    assertEquals(sha256(VALID_CSV), json.get("csvSha256").asString());
    assertEquals(sha256(VALID_METADATA), json.get("instrumentMetadataSha256").asString());
    assertEquals(sha256(VALID_CALENDAR), json.get("calendarSha256").asString());
    assertTrue(json.get("configurationSha256").asString().matches("[0-9a-f]{64}"));
    assertEquals("2026-01", json.get("calendarVersion").asString());
  }

  @Test
  void failedReplayPublishesNoManifestOrPartialArtifacts() throws Exception {
    String truncatedCsv =
        """
        timestamp,open,high,low,close,volume
        2026-01-15T14:31:00Z,100.25,100.50,100.00,100.25,1000
        2026-01-15T14:32:00Z,100.25,100.75,100.00,100.50,2000
        2026-01-15T14:33:00Z,100.50,100.75,100.25,100.75,1500
        """;
    Path csvFile = write("truncated-bars.csv", truncatedCsv);
    CliProcess cli =
        CliProcess.run(
            logs,
            marketDataArguments(
                "2026-01-15T14:30:00Z",
                "2026-01-15T14:36:00Z",
                csvFile.toString(),
                write("instruments.yaml", VALID_METADATA).toString(),
                write("calendar.yaml", VALID_CALENDAR).toString(),
                "MNQ-SYNTHETIC",
                "1m",
                "2026-01",
                results.toString()));

    assertNotEquals(0, cli.exitCode(), cli.output());
    assertTrue(cli.output().contains("Missing scheduled minute"), cli.output());
    assertTrue(cli.output().contains("file=" + csvFile), cli.output());
    assertFalse(cli.output().contains("ReplayCompleted"), cli.output());
    assertResultsEmpty(results);
  }

  @Test
  void rejectsResultsDirectoryThatIsNotADirectoryBeforeSourceInitialization() throws Exception {
    Path notADirectory = write("results-file", "x");

    CliProcess cli =
        CliProcess.run(
            logs,
            withProbe(
                marketDataArguments(
                    "2026-01-15T14:30:00Z",
                    "2026-01-15T14:35:00Z",
                    write("bars.csv", VALID_CSV).toString(),
                    write("instruments.yaml", VALID_METADATA).toString(),
                    write("calendar.yaml", VALID_CALENDAR).toString(),
                    "MNQ-SYNTHETIC",
                    "1m",
                    "2026-01",
                    notADirectory.toString())));

    assertStartupFailsWith(cli, "results directory is missing, not a directory, or not writable");
  }

  @Test
  void rejectsUnwritableResultsDirectoryBeforeSourceInitialization() throws Exception {
    Assumptions.assumeTrue(
        FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
        "POSIX permissions required");
    Path unwritable = Files.createDirectories(fixtures.resolve("results"));
    Files.setAttribute(
        unwritable, "posix:permissions", PosixFilePermissions.fromString("r--r--r--"));

    CliProcess cli =
        CliProcess.run(
            logs,
            withProbe(
                marketDataArguments(
                    "2026-01-15T14:30:00Z",
                    "2026-01-15T14:35:00Z",
                    write("bars.csv", VALID_CSV).toString(),
                    write("instruments.yaml", VALID_METADATA).toString(),
                    write("calendar.yaml", VALID_CALENDAR).toString(),
                    "MNQ-SYNTHETIC",
                    "1m",
                    "2026-01",
                    unwritable.toString())));

    assertStartupFailsWith(cli, "results directory is missing, not a directory, or not writable");
    Files.setAttribute(
        unwritable, "posix:permissions", PosixFilePermissions.fromString("rwxr-xr-x"));
    assertResultsEmpty(unwritable);
  }

  @Test
  void rejectsMissingStartBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs, PROBE_CONFIGURATION, marketDataArgument("end", "2026-01-15T14:35:00Z"));

    assertStartupFailsWith(cli, "property=trading.market-data.start");
  }

  @Test
  void rejectsStartWithoutOffsetBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs, PROBE_CONFIGURATION, marketDataArgument("start", "2026-01-15T14:30:00"));

    assertStartupFailsWith(cli, "property=trading.market-data.start");
  }

  @Test
  void rejectsStartNotMinuteAlignedBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs, PROBE_CONFIGURATION, marketDataArgument("start", "2026-01-15T14:30:30Z"));

    assertStartupFailsWith(cli, "property=trading.market-data.start");
  }

  @Test
  void rejectsStartNotBeforeEndBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            PROBE_CONFIGURATION,
            marketDataArgument("start", "2026-01-15T14:35:00Z"),
            marketDataArgument("end", "2026-01-15T14:35:00Z"));

    assertStartupFailsWith(cli, "property=trading.market-data.start");
  }

  @Test
  void rejectsUnreadableCsvBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            withProbe(
                marketDataArguments(
                    "2026-01-15T14:30:00Z",
                    "2026-01-15T14:35:00Z",
                    fixtures.resolve("absent.csv").toString(),
                    write("instruments.yaml", VALID_METADATA).toString(),
                    write("calendar.yaml", VALID_CALENDAR).toString(),
                    "MNQ-SYNTHETIC",
                    "1m",
                    "2026-01",
                    fixtures.resolve("results").toString())));

    assertStartupFailsWith(cli, "file is missing or unreadable");
  }

  @Test
  void rejectsUnknownContractBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            withProbe(
                marketDataArguments(
                    "2026-01-15T14:30:00Z",
                    "2026-01-15T14:35:00Z",
                    write("bars.csv", VALID_CSV).toString(),
                    write("instruments.yaml", VALID_METADATA).toString(),
                    write("calendar.yaml", VALID_CALENDAR).toString(),
                    "OTHER-CONTRACT",
                    "1m",
                    "2026-01",
                    fixtures.resolve("results").toString())));

    assertStartupFailsWith(cli, "Unknown contract id: OTHER-CONTRACT");
  }

  @Test
  void rejectsCalendarRevisionMismatchBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            withProbe(
                marketDataArguments(
                    "2026-01-15T14:30:00Z",
                    "2026-01-15T14:35:00Z",
                    write("bars.csv", VALID_CSV).toString(),
                    write("instruments.yaml", VALID_METADATA).toString(),
                    write("calendar.yaml", VALID_CALENDAR).toString(),
                    "MNQ-SYNTHETIC",
                    "1m",
                    "2026-99",
                    fixtures.resolve("results").toString())));

    assertStartupFailsWith(cli, "calendar revision mismatch");
  }

  @Test
  void rejectsEmptyTimeframesBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            withProbe(
                marketDataArguments(
                    "2026-01-15T14:30:00Z",
                    "2026-01-15T14:35:00Z",
                    write("bars.csv", VALID_CSV).toString(),
                    write("instruments.yaml", VALID_METADATA).toString(),
                    write("calendar.yaml", VALID_CALENDAR).toString(),
                    "MNQ-SYNTHETIC",
                    "",
                    "2026-01",
                    fixtures.resolve("results").toString())));

    assertStartupFailsWith(cli, "at least one timeframe");
  }

  @Test
  void rejectsUnknownRootFieldBeforeSourceInitialization() throws Exception {
    CliProcess cli = CliProcess.run(logs, "--trading.unknown-root-field=1", PROBE_CONFIGURATION);

    assertStartupFailsWith(cli, "property=trading.unknown-root-field");
  }

  @Test
  void rejectsUnknownMarketDataFieldBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(logs, PROBE_CONFIGURATION, marketDataArgument("timeframess", "1m"));

    assertStartupFailsWith(cli, "property=trading.market-data.timeframess");
  }

  @Test
  void rejectsUnknownStrategiesFieldBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs,
            "--trading.strategies.enabled-profile-idss=JADECAP_POC_H1_M5",
            PROBE_CONFIGURATION);

    assertStartupFailsWith(cli, "property=trading.strategies.enabled-profile-idss");
  }

  @Test
  void rejectsUnknownJadeCapFieldBeforeSourceInitialization() throws Exception {
    CliProcess cli =
        CliProcess.run(
            logs, "--trading.strategies.jadecap.unknown-jadecap-property=1", PROBE_CONFIGURATION);

    assertStartupFailsWith(cli, "property=trading.strategies.jadecap.unknown-jadecap-property");
  }

  private static void assertStartupFailsWith(CliProcess cli, String diagnostic) {
    assertNotEquals(0, cli.exitCode(), cli.output());
    assertTrue(cli.output().contains(diagnostic), cli.output());
    assertFalse(cli.output().contains(SOURCE_PROBE), cli.output());
    assertFalse(cli.output().contains("ReplayCompleted"), cli.output());
  }

  private static String marketDataArgument(String key, String value) {
    return "--trading.market-data." + key + "=" + value;
  }

  private static String[] marketDataArguments(
      String start,
      String end,
      String csvPath,
      String metadataPath,
      String calendarPath,
      String contractId,
      String timeframes,
      String calendarRevision,
      String resultsDirectory) {
    return new String[] {
      marketDataArgument("start", start),
      marketDataArgument("end", end),
      marketDataArgument("csv-path", csvPath),
      marketDataArgument("instrument-metadata-path", metadataPath),
      marketDataArgument("calendar-path", calendarPath),
      marketDataArgument("contract-id", contractId),
      marketDataArgument("timeframes", timeframes),
      marketDataArgument("calendar-revision", calendarRevision),
      marketDataArgument("results-directory", resultsDirectory),
    };
  }

  private static void assertResultsEmpty(Path directory) throws IOException {
    try (var files = Files.list(directory)) {
      assertTrue(files.findAny().isEmpty(), "failed run left partial artifacts in " + directory);
    }
  }

  private static String sha256(String content) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(content.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }

  private static String[] withProbe(String... arguments) {
    String[] withProbe = new String[arguments.length + 1];
    withProbe[0] = PROBE_CONFIGURATION;
    System.arraycopy(arguments, 0, withProbe, 1, arguments.length);
    return withProbe;
  }

  private Path write(String name, String content) throws IOException {
    return Files.writeString(fixtures.resolve(name), content);
  }

  @Configuration(proxyBeanMethods = false)
  static class SourceProbe {
    @Bean
    BarSource sourceProbe() {
      return () -> {
        System.out.println(SOURCE_PROBE);
        return Stream.empty();
      };
    }
  }
}
