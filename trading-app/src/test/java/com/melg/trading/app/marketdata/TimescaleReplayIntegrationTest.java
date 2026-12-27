package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.TimescaleReplayTestBridge;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotRepository;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.springframework.boot.SpringApplication;
import org.springframework.core.NestedExceptionUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ResourceLock(Resources.SYSTEM_OUT)
@Tag("db")
class TimescaleReplayIntegrationTest {
  private static final Path FIXTURE =
      Path.of("..", "data", "synthetic", "p4-replay").toAbsolutePath().normalize();
  private static final String CONTRACT = "MNQ-SYNTHETIC";
  private static final String CALENDAR_REVISION = "MNQ-P4-SYNTHETIC-v1";
  private static final String PROFILE = "tp-m1";
  private static final String ENABLED_PROFILE = "TTFM_2027_POC_FIXED_H4_M15";
  private static final String START = "2026-02-01T23:00:00Z";
  private static final String END = "2026-03-09T14:02:00Z";
  private static final Instant END_INSTANT = Instant.parse(END);

  private static final CsvFixtureSnapshot DATABASE = new CsvFixtureSnapshot();
  private static TimeZone previousTimeZone;
  private static CsvFixtureSnapshot.Published shared;
  private static String sharedContentDigest;
  private static String sharedM1LogicalDigest;

  @TempDir static Path root;

  @BeforeAll
  static void start() throws Exception {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE.start();
    shared = DATABASE.publish(FIXTURE, root.resolve("acquisition-shared"), PROFILE, CONTRACT);
    try (SnapshotHandle handle = shared.repository().open(shared.datasetId())) {
      sharedContentDigest = handle.metadata().contentDigest();
      sharedM1LogicalDigest = handle.metadata().m1LogicalDigest();
    }
  }

  @AfterAll
  static void stop() {
    DATABASE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  @Test
  void pinnedDbReplayRunsEndToEndWithArtifactsAndHashedEffectiveConfig() throws Exception {
    Path results = Files.createDirectories(root.resolve("results-e2e"));

    String output =
        run(
            application(DATABASE.database().readerSource()),
            dbReplayArgs(results, shared, END, List.of()));

    assertTrue(output.contains("DatabaseReady profile=timescaledb"), output);
    assertTrue(output.contains("ReplayCompleted orders=4"), output);
    assertTrue(output.contains("RunDirectory="), output);
    Path runDir = results.resolve("run-0001");
    for (String artifact :
        List.of(
            "run-manifest.json",
            "events.jsonl",
            "signals.csv",
            "rejected-signals.csv",
            "orders.csv",
            "fills.csv",
            "trades.csv",
            "equity-curve.csv",
            "backtest-results.json",
            "effective-config.yaml")) {
      assertTrue(Files.isRegularFile(runDir.resolve(artifact)), artifact);
    }
    assertHashedEffectiveConfig(runDir.resolve("effective-config.yaml"));

    JsonMapper mapper = JsonMapper.builder().build();
    JsonNode manifest = mapper.readTree(Files.readString(runDir.resolve("run-manifest.json")));
    assertEquals("COMPLETED", manifest.get("status").asString());
    assertEquals(CONTRACT, manifest.get("contractId").asString());
    assertEquals(CALENDAR_REVISION, manifest.get("calendarVersion").asString());
    assertEquals(
        sha256(FIXTURE.resolve("instruments.yaml")),
        manifest.get("instrumentMetadataSha256").asString());
    assertEquals(
        sha256(FIXTURE.resolve("calendar.yaml")), manifest.get("calendarSha256").asString());
    assertEquals(sharedM1LogicalDigest, manifest.get("csvSha256").asString());
    String semantic = manifest.get("semanticConfiguration").asString();
    assertTrue(semantic.contains("datasetId=" + shared.datasetId().value()), semantic);
    assertTrue(semantic.contains("profileId=" + PROFILE), semantic);
    assertTrue(semantic.contains("snapshot.contentDigest=" + sharedContentDigest), semantic);
    assertTrue(semantic.contains("snapshot.m1LogicalDigest=" + sharedM1LogicalDigest), semantic);
    assertTrue(containsText(manifest.get("enabledProfileIds"), ENABLED_PROFILE));
  }

  @Test
  void dbReplayMatchesCsvTraceAndCompleteWatermarkOrder() throws Exception {
    Path csvResults = Files.createDirectories(root.resolve("parity-csv"));
    Path dbResults = Files.createDirectories(root.resolve("parity-db"));

    run(
        application(DATABASE.database().readerSource()),
        TimescaleReplayTestBridge.p4Args(csvResults, END));
    run(
        application(DATABASE.database().readerSource()),
        dbReplayArgs(dbResults, shared, END, List.of()));

    Path csvRun = csvResults.resolve("run-0001");
    Path dbRun = dbResults.resolve("run-0001");
    String csvEvents = Files.readString(csvRun.resolve("events.jsonl"));
    String dbEvents = Files.readString(dbRun.resolve("events.jsonl"));
    assertFalse(dbEvents.isBlank());
    assertEquals(csvEvents, dbEvents);
    assertJsonEquivalent(
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(csvRun.resolve("backtest-results.json"))),
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(dbRun.resolve("backtest-results.json"))));
    assertFinalWatermarkEventOrder(dbRun, END_INSTANT);

    Path csvDisabledResults = Files.createDirectories(root.resolve("disabled-csv"));
    Path dbDisabledResults = Files.createDirectories(root.resolve("disabled-db"));
    run(
        application(DATABASE.database().readerSource()),
        withoutStrategy(TimescaleReplayTestBridge.p4Args(csvDisabledResults, END)));
    run(
        application(DATABASE.database().readerSource()),
        withoutStrategy(dbReplayArgs(dbDisabledResults, shared, END, List.of())));
    Path csvDisabledRun = csvDisabledResults.resolve("run-0001");
    Path dbDisabledRun = dbDisabledResults.resolve("run-0001");
    String csvDisabledEvents = Files.readString(csvDisabledRun.resolve("events.jsonl"));
    String dbDisabledEvents = Files.readString(dbDisabledRun.resolve("events.jsonl"));
    assertEquals(csvDisabledEvents, dbDisabledEvents);
    assertFalse(dbDisabledEvents.contains("STRATEGY_DECISION"));
    assertEquals(1, Files.readAllLines(dbDisabledRun.resolve("orders.csv")).size());
  }

  @Test
  void warmupBoundaryOnDbPathBlocksOrdersAndLedgerBeforeBoundary() throws Exception {
    Path results = Files.createDirectories(root.resolve("results-warmup"));
    Instant boundary = Instant.parse("2026-03-09T14:00:00Z");
    String[] args =
        dbReplayArgs(
            results, shared, END, List.of("--trading.backtesting.evaluation-start=" + boundary));

    run(application(DATABASE.database().readerSource()), args);

    Path runDir = results.resolve("run-0001");
    JsonMapper mapper = JsonMapper.builder().build();
    List<String> events = Files.readAllLines(runDir.resolve("events.jsonl"));
    assertFalse(events.isEmpty());
    boolean armedAtBoundary = false;
    for (String line : events) {
      JsonNode event = mapper.readTree(line);
      Instant watermark = Instant.parse(event.get("watermarkUtc").asString());
      assertFalse(watermark.isBefore(boundary), line);
      if (watermark.equals(boundary)
          && event.get("type").asString().equals("STRATEGY_DECISION")
          && event.get("detail").asString().contains("ENTRY_ARMED")) {
        armedAtBoundary = true;
      }
    }
    assertTrue(armedAtBoundary, events.toString());

    List<String> signals = Files.readAllLines(runDir.resolve("signals.csv"));
    assertEquals(2, signals.size());
    assertEquals(boundary.toString(), csvValue(runDir.resolve("signals.csv"), 0, "watermark_utc"));
    assertTrue(signals.get(1).contains("21500.00"), signals.get(1));
    assertTrue(signals.get(1).contains("21498.00"), signals.get(1));
    assertTrue(signals.get(1).contains("21504.00"), signals.get(1));

    Path equity = runDir.resolve("equity-curve.csv");
    int equityRows = Files.readAllLines(equity).size() - 1;
    assertTrue(equityRows >= 1);
    assertEquals(boundary.toString(), csvValue(equity, 0, "watermark_utc"));
    for (int row = 0; row < equityRows; row++) {
      assertFalse(Instant.parse(csvValue(equity, row, "watermark_utc")).isBefore(boundary));
    }
    Path orders = runDir.resolve("orders.csv");
    for (int row = 0; row < Files.readAllLines(orders).size() - 1; row++) {
      assertFalse(Instant.parse(csvValue(orders, row, "submitted_at_utc")).isBefore(boundary));
    }
    Path fills = runDir.resolve("fills.csv");
    for (int row = 0; row < Files.readAllLines(fills).size() - 1; row++) {
      assertFalse(Instant.parse(csvValue(fills, row, "watermark_utc")).isBefore(boundary));
    }
    Path trades = runDir.resolve("trades.csv");
    for (int row = 0; row < Files.readAllLines(trades).size() - 1; row++) {
      assertFalse(Instant.parse(csvValue(trades, row, "entry_watermark_utc")).isBefore(boundary));
    }

    JsonNode resultsJson =
        mapper.readTree(Files.readString(runDir.resolve("backtest-results.json")));
    assertEquals(1, resultsJson.get("signalCount").asInt());
    assertEquals(1, resultsJson.get("closedTradeCount").asInt());
    assertDecimal(resultsJson.get("netPnl"), "-4.30");
  }

  @Test
  void pointerMoveDoesNotSwitchPinnedDataset() throws Exception {
    String pinProfile = "tp-m1-pin";
    CsvFixtureSnapshot.Published pinnedA =
        DATABASE.publish(FIXTURE, root.resolve("pin-acquisition-a"), pinProfile, CONTRACT);
    String digestA;
    try (SnapshotHandle handle = pinnedA.repository().open(pinnedA.datasetId())) {
      digestA = handle.metadata().contentDigest();
    }
    PinnedMovingRepository repository =
        new PinnedMovingRepository(
            pinnedA, root.resolve("pin-acquisition-b"), pinProfile, CONTRACT);
    Path results = Files.createDirectories(root.resolve("results-pin"));

    String output =
        run(
            TimescaleReplayTestBridge.applicationWithDataSourceAndRepository(
                () -> DATABASE.database().readerSource(), () -> repository),
            dbReplayArgs(results, pinnedA, END, List.of()));

    assertTrue(output.contains("ReplayCompleted"), output);
    CsvFixtureSnapshot.Published publishedB = repository.publishedSecond();
    assertNotNull(publishedB);
    assertNotEquals(pinnedA.datasetId(), publishedB.datasetId());
    try (SnapshotHandle current = publishedB.repository().openCurrent(pinProfile)) {
      assertEquals(publishedB.datasetId(), current.id());
    }
    assertTrue(repository.openCalls.get() >= 2, "openCalls=" + repository.openCalls.get());

    JsonNode manifest =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(results.resolve("run-0001/run-manifest.json")));
    assertEquals("COMPLETED", manifest.get("status").asString());
    String semantic = manifest.get("semanticConfiguration").asString();
    assertTrue(semantic.contains("datasetId=" + pinnedA.datasetId().value()), semantic);
    assertFalse(semantic.contains(publishedB.datasetId().value()), semantic);
    assertTrue(semantic.contains("snapshot.contentDigest=" + digestA), semantic);
  }

  @Test
  void revokedDatasetAbortsPinnedReplayWithSanitizedFailure() throws Exception {
    String revocationProfile = "tp-m1-revoked";
    CsvFixtureSnapshot.Published published =
        DATABASE.publish(FIXTURE, root.resolve("revoked-acquisition"), revocationProfile, CONTRACT);
    String id = published.datasetId().value();
    DATABASE
        .database()
        .executeWithConnection(
            D4DatabaseFixture.WRITER,
            "SELECT market_data.revoke_access('" + id + "'::uuid, now())");
    Path results = Files.createDirectories(root.resolve("results-revoked"));
    RuntimeException failure;
    String output;
    try {
      Failure captured =
          runExpectingFailure(
              application(DATABASE.database().readerSource()),
              dbReplayArgs(results, published, END, List.of()));
      failure = captured.failure();
      output = captured.output();
    } finally {
      DATABASE
          .database()
          .executeWithConnection(
              D4DatabaseFixture.WRITER,
              "SELECT market_data.restore_reader_access('" + id + "'::uuid)");
    }

    String diagnostic =
        String.valueOf(NestedExceptionUtils.getMostSpecificCause(failure).getMessage());
    assertTrue(diagnostic.contains("DATA_ACCESS_DENIED"), diagnostic);
    assertFalse(output.contains("ReplayCompleted"), output);
    assertFalse(output.contains("RunDirectory="), output);
    assertSanitized(failure);
    Path runDir = results.resolve("run-0001");
    assertFalse(Files.exists(runDir.resolve("backtest-results.json")));
    if (Files.exists(runDir.resolve("run-manifest.json"))) {
      JsonNode manifest =
          JsonMapper.builder()
              .build()
              .readTree(Files.readString(runDir.resolve("run-manifest.json")));
      assertNotEquals("COMPLETED", manifest.get("status").asString());
    }
  }

  private static SpringApplication application(javax.sql.DataSource source) {
    return TimescaleReplayTestBridge.applicationWithDataSource(() -> source);
  }

  private static String[] dbReplayArgs(
      Path resultsDirectory,
      CsvFixtureSnapshot.Published published,
      String end,
      List<String> extra) {
    List<String> args = new ArrayList<>();
    args.add("--trading.profile=timescaledb");
    args.add("--trading.database.host=127.0.0.1");
    args.add("--trading.database.port=5432");
    args.add("--trading.database.name=market_data");
    args.add("--trading.database.role=market_data_reader");
    args.add("--trading.replay.dataset-id=" + published.datasetId().value());
    args.add("--trading.replay.profile-id=" + published.profile());
    args.add("--trading.replay.contract-id=" + CONTRACT);
    args.add("--trading.replay.start=" + START);
    args.add("--trading.replay.end=" + end);
    args.add("--trading.replay.timeframes=1m,15m,1h,4h,1d");
    args.add("--trading.replay.results-directory=" + resultsDirectory);
    args.add("--trading.replay.instrument-metadata-path=" + FIXTURE.resolve("instruments.yaml"));
    args.add("--trading.replay.calendar-path=" + FIXTURE.resolve("calendar.yaml"));
    args.add("--trading.replay.calendar-revision=" + CALENDAR_REVISION);
    args.add("--trading.replay.source=synthetic-source");
    args.add("--trading.replay.account=synthetic-account");
    for (String arg : TimescaleReplayTestBridge.p4Args(resultsDirectory, end)) {
      if (!arg.startsWith("--trading.market-data.")) {
        args.add(arg);
      }
    }
    args.addAll(extra);
    return args.toArray(String[]::new);
  }

  private static String[] withoutStrategy(String[] args) {
    return Arrays.stream(args)
        .filter(arg -> !arg.startsWith("--trading.strategies.enabled-profile-ids="))
        .toArray(String[]::new);
  }

  private static String run(SpringApplication application, String[] args) {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    PrintStream original = System.out;
    try (PrintStream captured = new PrintStream(output, true, StandardCharsets.UTF_8)) {
      System.setOut(captured);
      try (var context = application.run(args)) {
        assertTrue(context.isActive());
      }
    } finally {
      System.setOut(original);
    }
    return output.toString(StandardCharsets.UTF_8);
  }

  private static Failure runExpectingFailure(SpringApplication application, String[] args) {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    PrintStream original = System.out;
    try (PrintStream captured = new PrintStream(output, true, StandardCharsets.UTF_8)) {
      System.setOut(captured);
      try (var ignored = application.run(args)) {
        throw new AssertionError("startup unexpectedly succeeded");
      } catch (RuntimeException failure) {
        return new Failure(failure, output.toString(StandardCharsets.UTF_8));
      }
    } finally {
      System.setOut(original);
    }
  }

  private static void assertHashedEffectiveConfig(Path file) throws Exception {
    String text = Files.readString(file);
    String marker = "effective-config-hash: ";
    int index = text.lastIndexOf(marker);
    assertTrue(index > 0, text);
    String hash = text.substring(index + marker.length()).strip();
    assertTrue(hash.matches("[0-9a-f]{64}"), hash);
    assertEquals(hash, sha256(text.substring(0, index - 1)));
  }

  private static String sha256(String value) throws Exception {
    return HexFormat.of()
        .formatHex(
            MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
  }

  private static String sha256(Path file) throws Exception {
    return HexFormat.of()
        .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
  }

  private static void assertSanitized(Throwable failure) {
    StringBuilder messages = new StringBuilder();
    for (Throwable current = failure; current != null; current = current.getCause()) {
      messages.append(current.getMessage()).append('\n');
    }
    String all = messages.toString();
    assertFalse(all.contains(D4DatabaseFixture.PASSWORD));
    assertFalse(all.contains("jdbc:postgresql"));
    assertFalse(all.contains("SELECT "));
    assertFalse(all.contains("revoke_access"));
  }

  private static void assertFinalWatermarkEventOrder(Path runDirectory, Instant end)
      throws Exception {
    JsonMapper mapper = JsonMapper.builder().build();
    List<JsonNode> finalWatermarkEvents =
        Files.readAllLines(runDirectory.resolve("events.jsonl")).stream()
            .map(line -> mapper.readTree(line))
            .filter(event -> event.get("watermarkUtc").asString().equals(end.toString()))
            .toList();
    int exitFill = firstIndexOf(finalWatermarkEvents, "EXIT_FILLED", "MANAGEMENT_EXIT");
    int feedback = firstIndexOf(finalWatermarkEvents, "EXECUTION_FEEDBACK", "FLAT_CONFIRMED");
    int decision = firstIndexOf(finalWatermarkEvents, "STRATEGY_DECISION", "EXIT_PENDING->DONE");
    assertTrue(exitFill >= 0, finalWatermarkEvents.toString());
    assertTrue(feedback >= 0, finalWatermarkEvents.toString());
    assertTrue(decision >= 0, finalWatermarkEvents.toString());
    assertTrue(exitFill < feedback, finalWatermarkEvents.toString());
    assertTrue(feedback < decision, finalWatermarkEvents.toString());
    assertTrue(
        finalWatermarkEvents.get(decision).get("detail").asString().contains("FLAT_CONFIRMED"),
        finalWatermarkEvents.toString());
  }

  private static int firstIndexOf(List<JsonNode> events, String type, String detailPart) {
    for (int index = 0; index < events.size(); index++) {
      JsonNode event = events.get(index);
      if (event.get("type").asString().equals(type)
          && event.get("detail").asString().contains(detailPart)) {
        return index;
      }
    }
    return -1;
  }

  private static void assertJsonEquivalent(JsonNode expected, JsonNode actual) {
    assertEquals(expected.isObject(), actual.isObject());
    if (expected.isObject()) {
      for (String field : expected.propertyNames()) {
        if (field.equals("canonicalHash")) {
          continue;
        }
        assertTrue(actual.has(field), field);
        assertJsonEquivalent(expected.get(field), actual.get(field));
      }
      assertEquals(expected.propertyNames().size(), actual.propertyNames().size());
      return;
    }
    assertEquals(expected.isArray(), actual.isArray());
    if (expected.isArray()) {
      assertEquals(expected.size(), actual.size());
      for (int index = 0; index < expected.size(); index++) {
        assertJsonEquivalent(expected.get(index), actual.get(index));
      }
      return;
    }
    if (expected.isNumber() && actual.isNumber()) {
      assertEquals(0, expected.decimalValue().compareTo(actual.decimalValue()));
      return;
    }
    assertEquals(expected, actual);
  }

  private static boolean containsText(JsonNode array, String expected) {
    for (JsonNode value : array) {
      if (value.asString().equals(expected)) {
        return true;
      }
    }
    return false;
  }

  private static String csvValue(Path file, int rowIndex, String column) throws Exception {
    List<String> lines = Files.readAllLines(file);
    String[] header = lines.getFirst().split(",");
    int columnIndex = -1;
    for (int i = 0; i < header.length; i++) {
      if (header[i].equals(column)) {
        columnIndex = i;
      }
    }
    assertTrue(columnIndex >= 0, column);
    return lines.get(rowIndex + 1).split(",")[columnIndex];
  }

  private static void assertDecimal(JsonNode node, String expected) {
    assertEquals(0, new BigDecimal(node.asString()).compareTo(new BigDecimal(expected)));
  }

  private record Failure(RuntimeException failure, String output) {}

  private static final class PinnedMovingRepository implements SnapshotRepository {
    private final CsvFixtureSnapshot.Published pinned;
    private final Path secondAcquisitionRoot;
    private final String profile;
    private final String contract;
    private final AtomicBoolean moved = new AtomicBoolean();
    private final AtomicInteger openCalls = new AtomicInteger();
    private final AtomicReference<CsvFixtureSnapshot.Published> publishedSecond =
        new AtomicReference<>();

    private PinnedMovingRepository(
        CsvFixtureSnapshot.Published pinned,
        Path secondAcquisitionRoot,
        String profile,
        String contract) {
      this.pinned = pinned;
      this.secondAcquisitionRoot = secondAcquisitionRoot;
      this.profile = profile;
      this.contract = contract;
    }

    @Override
    public SnapshotHandle openCurrent(String profileId) {
      throw new AssertionError("must not call openCurrent");
    }

    @Override
    public SnapshotHandle open(DatasetId id) {
      assertEquals(pinned.datasetId(), id);
      openCalls.incrementAndGet();
      if (moved.compareAndSet(false, true)) {
        try {
          publishedSecond.set(DATABASE.publish(FIXTURE, secondAcquisitionRoot, profile, contract));
        } catch (Exception exception) {
          throw new IllegalStateException("second publication failed", exception);
        }
      }
      return pinned.repository().open(id);
    }

    CsvFixtureSnapshot.Published publishedSecond() {
      return publishedSecond.get();
    }
  }
}
