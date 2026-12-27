package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.MarketDataInputException;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.NestedExceptionUtils;

@ResourceLock(Resources.SYSTEM_OUT)
class TimescaleReplayConfigurationTest {
  private static final Path FIXTURE = Path.of("..", "data", "synthetic", "valid-session");
  private static final String DATASET_ID = "11111111-1111-1111-1111-111111111111";
  private static final String PROFILE = "tp-m1";
  private static final String CONTRACT = "MNQ-SYNTHETIC";
  private static final String START = "2026-01-15T14:30:00Z";
  private static final String END = "2026-01-15T14:32:00Z";
  private static final List<String> TIMEFRAMES = List.of("1m", "15m", "1h", "4h", "1d");
  private static final String RESULTS = "results";
  private static final String INSTRUMENTS = "data/synthetic/valid-session/instruments.yaml";
  private static final String CALENDAR = "data/synthetic/valid-session/calendar.yaml";
  private static final String CALENDAR_REVISION = "2026-01";
  private static final String SOURCE = "synthetic-source";
  private static final String ACCOUNT = "synthetic-account";

  @TempDir Path logs;

  @Test
  void acceptsCompletePinnedReplayConfiguration() {
    TimescaleReplayProperties properties = valid();

    assertEquals(UUID.fromString(DATASET_ID), properties.datasetUuid());
    assertEquals(Instant.parse(START), properties.startInstant());
    assertEquals(Instant.parse(END), properties.endInstant());
    assertEquals(
        List.of(
            Timeframe.MINUTE_1,
            Timeframe.MINUTE_15,
            Timeframe.HOUR_1,
            Timeframe.HOUR_4,
            Timeframe.DAY_1),
        properties.timeframeValues());
    assertEquals(Path.of(RESULTS), properties.resultsPath());
    assertEquals(Path.of(INSTRUMENTS), properties.instrumentMetadataFile());
    assertEquals(Path.of(CALENDAR), properties.calendarFile());

    String expected =
        String.join(
            "\n",
            "profileId=" + PROFILE,
            "datasetId=" + DATASET_ID,
            "contractId=" + CONTRACT,
            "source=" + SOURCE,
            "account=" + ACCOUNT,
            "start=" + START,
            "end=" + END,
            "timeframes=" + String.join(",", TIMEFRAMES),
            "calendarRevision=" + CALENDAR_REVISION);
    assertEquals(expected, properties.semanticConfiguration());
    assertEquals(expected, valid().semanticConfiguration());
    assertFalse(properties.semanticConfiguration().contains(RESULTS));
    assertFalse(properties.semanticConfiguration().contains(INSTRUMENTS));
  }

  @ParameterizedTest
  @MethodSource("invalidDatasetIds")
  void rejectsBlankOrNonUuidDatasetId(String datasetId) {
    Builder builder = new Builder();
    builder.datasetId = datasetId;

    MarketDataInputException failure = assertThrows(MarketDataInputException.class, builder::build);

    assertTrue(failure.getMessage().contains("trading.replay.dataset-id"), failure::getMessage);
  }

  @ParameterizedTest
  @MethodSource("requiredFields")
  void rejectsMissingRequiredFields(String field, String property) {
    for (String value : Arrays.asList(null, "", "   ")) {
      Builder builder = new Builder();
      builder.set(field, value);

      MarketDataInputException failure =
          assertThrows(MarketDataInputException.class, builder::build);

      assertTrue(failure.getMessage().contains(property), failure::getMessage);
    }
  }

  @Test
  void rejectsNonMinuteAlignedOrInvertedRange() {
    Builder offsetless = new Builder();
    offsetless.start = "2026-01-15T14:30:00";
    assertRangeFailure(offsetless::build, "trading.replay.start", "offset-bearing");

    Builder nonMinute = new Builder();
    nonMinute.start = "2026-01-15T14:30:15Z";
    assertRangeFailure(nonMinute::build, "trading.replay.start", "minute-aligned");

    Builder subSecond = new Builder();
    subSecond.start = "2026-01-15T14:30:00.500Z";
    assertRangeFailure(subSecond::build, "trading.replay.start", "minute-aligned");

    Builder equal = new Builder();
    equal.end = START;
    assertRangeFailure(equal::build, "trading.replay.start", "must precede");

    Builder inverted = new Builder();
    inverted.end = "2026-01-15T14:29:00Z";
    assertRangeFailure(inverted::build, "trading.replay.start", "must precede");
  }

  @Test
  void rejectsEmptyOrUnsupportedTimeframes() {
    Builder empty = new Builder();
    empty.timeframes = List.of();
    assertRangeFailure(empty::build, "trading.replay.timeframes", "at least one timeframe");

    Builder unsupported = new Builder();
    unsupported.timeframes = List.of("30m");
    assertRangeFailure(unsupported::build, "trading.replay.timeframes", "Unsupported timeframe");
  }

  @Test
  void replayWithoutPinnedDatasetIdFailsBeforeOpeningDatabase() {
    List<String> args = completeReplayArgs(logs);
    args.removeIf(arg -> arg.startsWith("--trading.replay.dataset-id="));

    assertRejected(args, "trading.replay.dataset-id");
  }

  @Test
  void replayWithWriterRoleIsRejectedBeforeSnapshotOpen() {
    List<String> args = completeReplayArgs(logs);
    args.removeIf(arg -> arg.startsWith("--trading.database.role="));
    args.add("--trading.database.role=market_data_writer");

    assertRejected(args, "market_data_reader");
  }

  @Test
  void replayWithoutBacktestingIsRejected() {
    List<String> args = completeReplayArgs(logs);
    args.removeIf(arg -> arg.startsWith("--trading.backtesting."));

    assertRejected(args, "trading.backtesting");
  }

  @Test
  void replayWithCalendarRevisionMismatchIsRejected() {
    List<String> args = completeReplayArgs(logs);
    args.removeIf(arg -> arg.startsWith("--trading.replay.calendar-revision="));
    args.add("--trading.replay.calendar-revision=2026-99");

    assertRejected(args, "trading.replay.calendar-revision");
  }

  @Test
  void replayWithUnknownContractIdIsRejected() {
    List<String> args = completeReplayArgs(logs);
    args.removeIf(arg -> arg.startsWith("--trading.replay.contract-id="));
    args.add("--trading.replay.contract-id=UNKNOWN-SYNTHETIC");

    assertRejected(args, "Unknown contract id: UNKNOWN-SYNTHETIC");
  }

  @Test
  void replayWithUnusableResultsDirectoryIsRejected() {
    List<String> args = completeReplayArgs(logs);
    args.removeIf(arg -> arg.startsWith("--trading.replay.results-directory="));
    args.add("--trading.replay.results-directory=" + logs.resolve("missing-results"));

    assertRejected(args, "trading.replay.results-directory");
  }

  @Test
  void marketDataSettingsUnderTimescaledbRemainRejected() {
    List<String> args = databaseArgs();
    args.add("--trading.market-data.csv-path=must-not-be-opened.csv");

    StartupResult result = assertRejected(args, "trading.profile");
    assertFalse(result.output().contains("must-not-be-opened.csv"), result.output());
  }

  @Test
  void backtestingWithoutReplayRemainsRejected() {
    List<String> args = databaseArgs();
    args.add("--trading.backtesting.initial-equity=1");

    assertRejected(args, "trading.profile");
  }

  @Test
  void unknownReplayPropertyIsRejected() {
    List<String> args = completeReplayArgs(logs);
    args.add("--trading.replay.surprise=1");

    assertRejected(args, "trading.replay.surprise");
  }

  private static void assertRangeFailure(
      java.util.function.Supplier<TimescaleReplayProperties> build,
      String property,
      String reason) {
    MarketDataInputException failure = assertThrows(MarketDataInputException.class, build::get);
    assertTrue(failure.getMessage().contains(property), failure::getMessage);
    assertTrue(failure.getMessage().contains(reason), failure::getMessage);
  }

  private StartupResult assertRejected(List<String> args, String expectedMessage) {
    DatabaseProbe probe = new DatabaseProbe();
    StartupResult result = runStartup(probe, args);
    String message =
        String.valueOf(NestedExceptionUtils.getMostSpecificCause(result.failure()).getMessage());
    assertTrue(message.contains(expectedMessage), message);
    assertEquals(0, probe.creations);
    assertFalse(result.output().contains("DatabaseReady"), result.output());
    assertFalse(result.output().contains("ReplayCompleted"), result.output());
    assertFalse(result.output().contains("Snapshot watermark"), result.output());
    return result;
  }

  private static StartupResult runStartup(DatabaseProbe probe, List<String> args) {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    PrintStream original = System.out;
    try (PrintStream captured = new PrintStream(output, true, StandardCharsets.UTF_8)) {
      System.setOut(captured);
      try (var ignored = applicationWith(probe).run(args.toArray(String[]::new))) {
        throw new AssertionError("startup unexpectedly succeeded");
      } catch (RuntimeException failure) {
        return new StartupResult(failure, output.toString(StandardCharsets.UTF_8));
      }
    } finally {
      System.setOut(original);
    }
  }

  private static SpringApplication applicationWith(DatabaseProbe probe) {
    SpringApplication application = TradingApplication.application();
    application.addInitializers((GenericApplicationContext context) ->
        context.registerBean(
            "databaseProbe",
            DatabaseDataSourceFactory.class,
            () -> probe,
            definition -> definition.setPrimary(true)));
    return application;
  }

  private static List<String> completeReplayArgs(Path resultsDirectory) {
    List<String> args = databaseArgs();
    args.add("--trading.replay.dataset-id=" + DATASET_ID);
    args.add("--trading.replay.profile-id=" + PROFILE);
    args.add("--trading.replay.contract-id=" + CONTRACT);
    args.add("--trading.replay.start=" + START);
    args.add("--trading.replay.end=" + END);
    args.add("--trading.replay.timeframes=" + String.join(",", TIMEFRAMES));
    args.add("--trading.replay.results-directory=" + resultsDirectory);
    args.add("--trading.replay.instrument-metadata-path=" + FIXTURE.resolve("instruments.yaml"));
    args.add("--trading.replay.calendar-path=" + FIXTURE.resolve("calendar.yaml"));
    args.add("--trading.replay.calendar-revision=" + CALENDAR_REVISION);
    args.add("--trading.replay.source=" + SOURCE);
    args.add("--trading.replay.account=" + ACCOUNT);
    args.add("--trading.strategies.enabled-profile-ids=TTFM_2027_POC_FIXED_H4_M15");
    args.addAll(backtestingArgs());
    return args;
  }

  private static List<String> databaseArgs() {
    List<String> args = new ArrayList<>();
    args.add("--trading.profile=timescaledb");
    args.add("--trading.database.host=127.0.0.1");
    args.add("--trading.database.port=5432");
    args.add("--trading.database.name=market_data");
    args.add("--trading.database.role=market_data_reader");
    return args;
  }

  private static List<String> backtestingArgs() {
    return new ArrayList<>(
        List.of(
            "--trading.backtesting.initial-capital=10000.00",
            "--trading.backtesting.quantity=1",
            "--trading.backtesting.max-positions-per-instrument=1",
            "--trading.backtesting.max-pending-entries-per-instrument=1",
            "--trading.backtesting.fee-per-contract-per-side=0.40",
            "--trading.backtesting.slippage-ticks-per-market-or-stop-fill=1",
            "--trading.backtesting.spread-ticks=1",
            "--trading.backtesting.price-reference=TRADE_PRICE_PROXY",
            "--trading.backtesting.ambiguous-exit-policy=STOP_FIRST",
            "--trading.backtesting.limit-fill-policy=STRICT_TRADE_THROUGH",
            "--trading.backtesting.end-of-data-policy=MARK_OPEN_AND_FLAG",
            "--trading.backtesting.conflict-policy=REJECT_OPPOSING"));
  }

  private record StartupResult(RuntimeException failure, String output) {}

  private static final class DatabaseProbe implements DatabaseDataSourceFactory {
    private int creations;

    @Override
    public DataSource create(DatabaseProfileProperties properties) {
      creations++;
      return new PGSimpleDataSource() {
        @Override
        public Connection getConnection() throws SQLException {
          return getConnection(null, null);
        }

        @Override
        public Connection getConnection(String user, String password) throws SQLException {
          throw new SQLException("synthetic connection probe");
        }
      };
    }
  }

  private static TimescaleReplayProperties valid() {
    return new Builder().build();
  }

  private static Stream<Arguments> invalidDatasetIds() {
    return Stream.of(null, "", "   ", "not-a-uuid", "11111111111111111111111111111111")
        .map(Arguments::of);
  }

  private static Stream<Arguments> requiredFields() {
    return Stream.of(
        Arguments.of("profileId", "trading.replay.profile-id"),
        Arguments.of("contractId", "trading.replay.contract-id"),
        Arguments.of("resultsDirectory", "trading.replay.results-directory"),
        Arguments.of("instrumentMetadataPath", "trading.replay.instrument-metadata-path"),
        Arguments.of("calendarPath", "trading.replay.calendar-path"),
        Arguments.of("calendarRevision", "trading.replay.calendar-revision"),
        Arguments.of("source", "trading.replay.source"),
        Arguments.of("account", "trading.replay.account"));
  }

  private static final class Builder {
    String datasetId = DATASET_ID;
    String profileId = PROFILE;
    String contractId = CONTRACT;
    String start = START;
    String end = END;
    List<String> timeframes = TIMEFRAMES;
    String resultsDirectory = RESULTS;
    String instrumentMetadataPath = INSTRUMENTS;
    String calendarPath = CALENDAR;
    String calendarRevision = CALENDAR_REVISION;
    String source = SOURCE;
    String account = ACCOUNT;

    void set(String field, String value) {
      switch (field) {
        case "profileId" -> profileId = value;
        case "contractId" -> contractId = value;
        case "resultsDirectory" -> resultsDirectory = value;
        case "instrumentMetadataPath" -> instrumentMetadataPath = value;
        case "calendarPath" -> calendarPath = value;
        case "calendarRevision" -> calendarRevision = value;
        case "source" -> source = value;
        case "account" -> account = value;
        default -> throw new IllegalArgumentException(field);
      }
    }

    TimescaleReplayProperties build() {
      return new TimescaleReplayProperties(
          datasetId,
          profileId,
          contractId,
          start,
          end,
          timeframes,
          resultsDirectory,
          instrumentMetadataPath,
          calendarPath,
          calendarRevision,
          source,
          account);
    }
  }
}
