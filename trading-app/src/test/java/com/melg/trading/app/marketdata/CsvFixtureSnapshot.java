package com.melg.trading.app.marketdata;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.MarketDataPageProvider;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.AcquisitionRunner;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.D4LineageVerifier;
import com.melg.trading.marketdata.acquisition.RawPageArchive;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.csv.CsvBarReader;
import com.melg.trading.marketdata.csv.CsvBarRow;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.instruments.InstrumentMetadata;
import com.melg.trading.marketdata.instruments.InstrumentMetadataLoader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Publishes a local synthetic CSV fixture through the real D4 pipeline for parity tests. */
public final class CsvFixtureSnapshot implements AutoCloseable {
  private static final String SOURCE = "synthetic-source";
  private static final String ACCOUNT = "synthetic-account";
  private static final String RIGHTS_REFERENCE = "synthetic-rights-reference";
  private static final String POLICY_DIGEST = "c".repeat(64);

  private final D4DatabaseFixture database = new D4DatabaseFixture();

  public void start() throws SQLException {
    database.start();
  }

  public void stop() {
    database.stop();
  }

  @Override
  public void close() {
    stop();
  }

  public record Published(String profile, DatasetId datasetId, SnapshotRepository repository) {}

  public Published publish(
      Path fixtureDirectory, Path acquisitionRoot, String profile, String contractId)
      throws Exception {
    Path barsFile = fixtureDirectory.resolve("bars.csv");
    Path calendarFile = fixtureDirectory.resolve("calendar.yaml");
    InstrumentMetadata instrument =
        InstrumentMetadataLoader.load(fixtureDirectory.resolve("instruments.yaml"))
            .requireContract(contractId);
    YamlExchangeCalendar yaml = CalendarLoader.load(calendarFile);
    List<CsvBarRow> rows = CsvBarReader.readAll(barsFile, instrument.tickSize());
    List<CalendarSession> sessions = yaml.sessions();
    Instant start =
        sessions.stream()
            .flatMap(session -> session.intervals().stream())
            .map(TradingInterval::open)
            .min(Instant::compareTo)
            .orElseThrow();
    Instant end =
        sessions.stream()
            .flatMap(session -> session.intervals().stream())
            .map(TradingInterval::close)
            .max(Instant::compareTo)
            .orElseThrow();
    Instant now = end.plusSeconds(3600);
    PlannedRange coverage = new PlannedRange(start, end);
    List<OpenSession> openSessions =
        sessions.stream()
            .map(session -> {
              Instant open =
                  session.intervals().stream()
                      .map(TradingInterval::open)
                      .min(Instant::compareTo)
                      .orElseThrow();
              Instant close =
                  session.intervals().stream()
                      .map(TradingInterval::close)
                      .max(Instant::compareTo)
                      .orElseThrow();
              return new OpenSession(session.tradingDay(), new PlannedRange(open, close));
            })
            .toList();
    LocalDate expiry =
        instrument.expiry() != null ? instrument.expiry() : LocalDate.parse("2027-03-19");
    BigDecimal multiplier =
        instrument.multiplier() != null ? instrument.multiplier() : instrument.pointValue();
    DatasetId datasetId = new DatasetId(UUID.randomUUID().toString());
    Files.createDirectories(acquisitionRoot);
    AcquisitionPlan plan =
        new AcquisitionPlan(
            "plan-" + datasetId.value(),
            now,
            start,
            end,
            Duration.ZERO,
            coverage,
            coverage,
            List.of(
                new ContractCandidate(
                    instrument.root(),
                    instrument.exchange(),
                    contractId,
                    contractId,
                    expiry,
                    instrument.tickSize(),
                    sessions.stream().map(CalendarSession::tradingDay).toList(),
                    instrument.currency(),
                    multiplier)),
            yaml.version(),
            "a".repeat(64),
            10,
            "fixture-" + datasetId.value(),
            SOURCE,
            ACCOUNT,
            openSessions,
            5,
            RIGHTS_REFERENCE);
    CalendarDefinition calendar = calendar(instrument.root(), yaml);
    AcquisitionRunner runner =
        new AcquisitionRunner(
            (scope, at) -> {},
            new FixtureProvider(rows),
            new RawPageArchive(acquisitionRoot),
            new AcquisitionCheckpoint(acquisitionRoot),
            frozen ->
                new TimescaleM1Stager(
                    frozen,
                    database.writerSource(),
                    syntheticGate(),
                    new DatabaseReadiness(database.writerSource(), D4DatabaseFixture.WRITER)),
            acquisitionRoot,
            now.plusSeconds(3600),
            Clock.fixed(now, ZoneOffset.UTC));
    CollectionOutcome outcome = runner.collect(plan, datasetId);
    if (outcome.state() != AcquisitionLifecycle.STAGED) {
      throw new IllegalStateException("fixture staging failed: " + outcome);
    }
    StagedDataset staged = outcome.staging().staged();
    SnapshotAccess access =
        new SnapshotAccess(
            id ->
                id.equals(datasetId)
                    ? new AccessScope(
                        Operation.STORE, id.value(), SOURCE, ACCOUNT, id.value(), null)
                    : null,
            syntheticGate(),
            Clock.fixed(now, ZoneOffset.UTC));
    String parity =
        new TimescaleAggregatePreparation(
                database.writerSource(),
                new DatabaseReadiness(database.writerSource(), D4DatabaseFixture.WRITER),
                access)
            .prepare(staged, List.of(calendar), Map.of(), end);
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                new Candidate(
                    instrument.root(),
                    contractId,
                    expiry,
                    new PlannedRange(start.minusSeconds(86400), end.plusSeconds(86400)),
                    now.plusSeconds(86400),
                    "approved-cutoff",
                    CutoffKind.OTHER_APPROVED)));
    String rollDigest =
        new TimescaleRollPreparation(
                database.writerSource(),
                new DatabaseReadiness(database.writerSource(), D4DatabaseFixture.WRITER),
                access)
            .prepare(staged, policy);
    String mappingDigest =
        singleString(
            "SELECT mapping_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + datasetId.value()
                + "'");
    String eligibilityDigest =
        singleString(
            "SELECT projection_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + datasetId.value()
                + "'");
    String calendarIdentity =
        calendar.root()
            + "|"
            + calendar.version()
            + "|"
            + calendar.digest()
            + "|"
            + calendar.zone().getId();
    PublicationEvidence.Rights rights =
        new PublicationEvidence.Rights(
            RIGHTS_REFERENCE,
            SOURCE,
            ACCOUNT,
            start.minusSeconds(86400),
            end.plusSeconds(31536000));
    PublicationEvidence evidence =
        new PublicationEvidence(
            RIGHTS_REFERENCE,
            new D4LineageVerifier(acquisitionRoot).verify(plan, staged),
            plan.scheduleVersion(),
            plan.scheduleHash(),
            PublicationPayloads.calendarDigest(calendarIdentity),
            mappingDigest,
            parity,
            POLICY_DIGEST,
            rollDigest,
            eligibilityDigest);
    TimescaleSnapshotPublisher publisher =
        new TimescaleSnapshotPublisher(
            database.writerSource(),
            new DatabaseReadiness(database.writerSource(), D4DatabaseFixture.WRITER),
            access,
            Map.of(datasetId, plan)::get,
            new D4LineageVerifier(acquisitionRoot),
            reference ->
                reference.equals(RIGHTS_REFERENCE) ? Optional.of(rights) : Optional.empty(),
            Clock.fixed(now, ZoneOffset.UTC));
    if (!datasetId.equals(publisher.publish(profile, staged, evidence))) {
      throw new IllegalStateException("fixture publication failed");
    }
    SnapshotAccess replayAccess =
        new SnapshotAccess(
            id ->
                id.equals(datasetId)
                    ? new AccessScope(
                        Operation.REPLAY, id.value(), SOURCE, ACCOUNT, id.value(), null)
                    : null,
            profileId ->
                profileId.equals(profile)
                    ? new AccessScope(Operation.REPLAY, profile, SOURCE, ACCOUNT, null, coverage)
                    : null,
            syntheticGate(),
            Clock.fixed(now, ZoneOffset.UTC));
    return new Published(
        profile, datasetId, new TimescaleSnapshotRepository(database.readerSource(), replayAccess));
  }

  private static CalendarDefinition calendar(String root, YamlExchangeCalendar yaml) {
    List<Day> days =
        yaml.sessions().stream()
            .map(session ->
                new Day(
                    session.tradingDay(),
                    session.intervals().stream()
                        .map(interval -> new PlannedRange(interval.open(), interval.close()))
                        .toList(),
                    List.of()))
            .toList();
    String digest =
        CalendarDefinition.computeDigest(root, yaml.version(), yaml.exchangeTimeZone(), days);
    return new CalendarDefinition(root, yaml.version(), digest, yaml.exchangeTimeZone(), days);
  }

  private static EntitlementGate syntheticGate() {
    return new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, now) -> Optional.empty());
  }

  private String singleString(String sql) throws SQLException {
    try (Connection connection = database.migratorSource().getConnection();
        Statement statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      if (!rows.next()) {
        throw new IllegalStateException("expected row");
      }
      return rows.getString(1);
    }
  }

  private static final class FixtureProvider implements MarketDataPageProvider {
    private final List<CsvBarRow> rows;

    private FixtureProvider(List<CsvBarRow> rows) {
      this.rows = rows;
    }

    @Override
    public RawPage fetch(MinuteQuery query) {
      StringBuilder json = new StringBuilder();
      boolean first = true;
      for (CsvBarRow row : rows) {
        Instant minute = row.barEndUtc().minusSeconds(60);
        if (minute.isBefore(query.start()) || row.barEndUtc().isAfter(query.end())) {
          continue;
        }
        if (!first) {
          json.append(',');
        }
        first = false;
        json.append("{\"t\":")
            .append(minute.getEpochSecond() * 1_000_000_000L)
            .append(",\"o\":\"")
            .append(row.open().toPlainString())
            .append("\",\"h\":\"")
            .append(row.high().toPlainString())
            .append("\",\"l\":\"")
            .append(row.low().toPlainString())
            .append("\",\"c\":\"")
            .append(row.close().toPlainString())
            .append("\",\"v\":")
            .append(row.volume())
            .append(",\"dv\":null,\"n\":null,\"bc\":1}");
      }
      String body =
          "{\"ticker\":\"%s\",\"start\":\"%s\",\"end\":\"%s\",\"cursor\":null,\"rows\":[%s]}"
              .formatted(query.ticker(), query.start(), query.end(), json);
      return new RawPage(
          RawPage.Status.OK,
          body.getBytes(StandardCharsets.UTF_8),
          query.requestIdentity(),
          query.ticker(),
          query.start(),
          query.end(),
          null);
    }
  }
}
