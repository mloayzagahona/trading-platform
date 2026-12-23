package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.replay.ResearchAnalysis.Rule;
import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.backtesting.PinnedSnapshotReplay;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.AcquisitionRunner;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.D4LineageVerifier;
import com.melg.trading.marketdata.acquisition.RawPageArchive;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class TimescaleSnapshotRepositoryTest {
  private static final String WRITER = D4DatabaseFixture.WRITER;
  private static final String READER = D4DatabaseFixture.READER;
  private static final String MIGRATOR = D4DatabaseFixture.MIGRATOR;
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final Instant START = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant END = START.plusSeconds(120);
  private static final Instant AS_OF = START.plusSeconds(3600);
  private static final Instant NOW = Instant.parse("2026-12-18T16:00:00Z");
  private static final String ROOT = "ES";
  private static final String CONTRACT = "ESM1";
  private static final String OTHER_CONTRACT = "ESZ1";
  private static final String OTHER_TICKER = "ESZ7";
  private static final String TICKER = "ESZ6";
  private static final String SOURCE = "synthetic-source";
  private static final String ACCOUNT = "synthetic-account";
  private static final String RIGHTS_REFERENCE = "synthetic-rights-reference";
  private static final String POLICY_DIGEST = "c".repeat(64);
  private static final String SENTINEL = "credential-sentinel-secret-url-row-value";

  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();
  @TempDir Path base;
  private static TimeZone previousTimeZone;

  @BeforeAll
  static void provision() throws SQLException {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE.start();
  }

  @AfterAll
  static void stop() {
    DATABASE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  /* ---------------- publication fixture ---------------- */

  private record Published(DatasetId id, StagedDataset staged, AcquisitionPlan plan) {}

  private static final class Provider
      implements com.melg.trading.core.marketdata.MarketDataPageProvider {
    private final boolean zeroRows;

    Provider(boolean zeroRows) {
      this.zeroRows = zeroRows;
    }

    @Override
    public RawPage fetch(
        com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery query) {
      long minutes = Duration.between(query.start(), query.end()).toMinutes();
      String rows;
      if (zeroRows) {
        rows = "";
      } else {
        rows =
            IntStream.range(0, Math.toIntExact(minutes))
                .mapToObj(index -> {
                  Instant minute = query.start().plusSeconds(index * 60L);
                  String open = index == 0 ? "100.0000000000000001" : "101";
                  String high = index == 0 ? "101" : "102";
                  String low = index == 0 ? "99" : "100";
                  String close = index == 0 ? "100.5" : "101.5";
                  String dv = index == 0 ? "null" : "\"12.34\"";
                  String count = index == 0 ? "null" : "3";
                  return """
                  {"t":%d,"o":"%s","h":"%s","l":"%s","c":"%s","v":%d,"dv":%s,"n":%s,"bc":1}
                  """
                      .formatted(
                          minute.getEpochSecond() * 1_000_000_000L,
                          open,
                          high,
                          low,
                          close,
                          index == 0 ? 5 : 7,
                          dv,
                          count);
                })
                .collect(Collectors.joining(","));
      }
      String body =
          """
          {"ticker":"%s","start":"%s","end":"%s","cursor":null,"rows":[%s]}
          """
              .formatted(query.ticker(), query.start(), query.end(), rows);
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

  private static final class RollProvider
      implements com.melg.trading.core.marketdata.MarketDataPageProvider {
    @Override
    public RawPage fetch(
        com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery query) {
      long minutes = Duration.between(query.start(), query.end()).toMinutes();
      String rows =
          IntStream.range(0, Math.toIntExact(minutes))
              .mapToObj(index -> {
                Instant minute = query.start().plusSeconds(index * 60L);
                boolean first = minute.equals(START);
                long volume =
                    query.contractId().equals(CONTRACT) ? (first ? 10 : 2) : (first ? 1 : 9);
                return """
                {"t":%d,"o":"100.00","h":"101.00","l":"99.00","c":"100.50","v":%d,"dv":null,"n":null,"bc":1}
                """
                    .formatted(minute.getEpochSecond() * 1_000_000_000L, volume);
              })
              .collect(Collectors.joining(","));
      String body =
          """
          {"ticker":"%s","start":"%s","end":"%s","cursor":null,"rows":[%s]}
          """
              .formatted(query.ticker(), query.start(), query.end(), rows);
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

  private static EntitlementGate syntheticGate() {
    return new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, now) -> Optional.empty());
  }

  private static SnapshotAccess datasetAccess(String datasetId) {
    return new SnapshotAccess(
        id -> new AccessScope(Operation.STORE, id.value(), SOURCE, ACCOUNT, datasetId, null),
        syntheticGate(),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private static AcquisitionPlan plan(
      String planId, String fingerprint, Instant start, Instant end, List<LocalDate> tradeDates) {
    return new AcquisitionPlan(
        planId,
        AS_OF,
        start,
        end,
        Duration.ZERO,
        new PlannedRange(start, end),
        new PlannedRange(start, end),
        List.of(
            new ContractCandidate(
                ROOT,
                "CME",
                CONTRACT,
                TICKER,
                LocalDate.parse("2027-01-31"),
                new BigDecimal("0.0000000000000001"),
                tradeDates)),
        "2026.12",
        "a".repeat(64),
        10,
        fingerprint,
        SOURCE,
        ACCOUNT,
        List.of(new OpenSession(tradeDates.getFirst(), new PlannedRange(start, end))),
        5,
        RIGHTS_REFERENCE);
  }

  private static CalendarDefinition calendar(Instant start, Instant end, LocalDate tradingDate) {
    List<Day> days =
        List.of(new Day(tradingDate, List.of(new PlannedRange(start, end)), List.of()));
    String digest = CalendarDefinition.computeDigest(ROOT, "2026.12", NEW_YORK, days);
    return new CalendarDefinition(ROOT, "2026.12", digest, NEW_YORK, days);
  }

  private static PublicationEvidence.Rights rights() {
    return new PublicationEvidence.Rights(
        RIGHTS_REFERENCE,
        SOURCE,
        ACCOUNT,
        Instant.parse("2026-12-01T00:00:00Z"),
        Instant.parse("2027-12-31T00:00:00Z"));
  }

  private Published publish(
      Path acquisitionRoot,
      String profile,
      String suffix,
      Instant start,
      Instant end,
      LocalDate tradingDate,
      List<LocalDate> tradeDates,
      boolean zeroRows)
      throws Exception {
    if (zeroRows) {
      Files.createDirectories(acquisitionRoot);
      Files.writeString(
          acquisitionRoot.resolve("no-trade-evidence.json"),
          """
          [{"contractId":"%s","start":"%s","end":"%s","reason":"proven no trade"}]
          """
              .formatted(CONTRACT, start, end));
    }
    AcquisitionPlan plan = plan("plan-" + suffix, "fp-" + suffix, start, end, tradeDates);
    DatasetId id = new DatasetId(UUID.randomUUID().toString());
    AcquisitionRunner runner =
        new AcquisitionRunner(
            (scope, at) -> {},
            new Provider(zeroRows),
            new RawPageArchive(acquisitionRoot),
            new AcquisitionCheckpoint(acquisitionRoot),
            metadata ->
                new TimescaleM1Stager(
                    metadata,
                    DATABASE.writerSource(),
                    syntheticGate(),
                    new DatabaseReadiness(DATABASE.writerSource(), WRITER)),
            acquisitionRoot,
            NOW.plusSeconds(3600),
            Clock.fixed(NOW, ZoneOffset.UTC));
    CollectionOutcome outcome = runner.collect(plan, id);
    assertEquals(AcquisitionLifecycle.STAGED, outcome.state(), () -> String.valueOf(outcome));
    StagedDataset staged = outcome.staging().staged();
    CalendarDefinition calendar = calendar(start, end, tradingDate);
    String parity =
        new TimescaleAggregatePreparation(
                DATABASE.writerSource(),
                new DatabaseReadiness(DATABASE.writerSource(), WRITER),
                datasetAccess(id.value()))
            .prepare(staged, List.of(calendar), Map.of(), end);
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                new Candidate(
                    ROOT,
                    CONTRACT,
                    tradingDate.plusDays(30),
                    new PlannedRange(start.minusSeconds(86400), end.plusSeconds(86400)),
                    NOW.plusSeconds(86400),
                    "approved-cutoff",
                    CutoffKind.OTHER_APPROVED)));
    String rollDigest =
        new TimescaleRollPreparation(
                DATABASE.writerSource(),
                new DatabaseReadiness(DATABASE.writerSource(), WRITER),
                datasetAccess(id.value()))
            .prepare(staged, policy);
    assertEquals(
        parity,
        singleString(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + id.value()
                + "'"));
    assertEquals(
        rollDigest,
        singleString(
            "SELECT roll_attestation_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + id.value()
                + "'"));
    return publishPrepared(acquisitionRoot, profile, id, staged, plan, calendar);
  }

  private Published publishPrepared(
      Path acquisitionRoot,
      String profile,
      DatasetId id,
      StagedDataset staged,
      AcquisitionPlan plan,
      CalendarDefinition calendar)
      throws Exception {
    String mappingDigest =
        singleString(
            "SELECT mapping_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + id.value()
                + "'");
    String parityDigest =
        singleString(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + id.value()
                + "'");
    String rollDigest =
        singleString(
            "SELECT roll_attestation_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + id.value()
                + "'");
    String eligibilityDigest =
        singleString(
            "SELECT projection_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + id.value()
                + "'");
    PublicationEvidence evidence =
        new PublicationEvidence(
            RIGHTS_REFERENCE,
            new D4LineageVerifier(acquisitionRoot).verify(plan, staged),
            plan.scheduleVersion(),
            plan.scheduleHash(),
            PublicationPayloads.calendarDigest(
                ROOT
                    + "|"
                    + calendar.version()
                    + "|"
                    + calendar.digest()
                    + "|"
                    + calendar.zone().getId()),
            mappingDigest,
            parityDigest,
            POLICY_DIGEST,
            rollDigest,
            eligibilityDigest);
    Map<DatasetId, AcquisitionPlan> plans = Map.of(id, plan);
    FunctionRightsLookup lookup = new FunctionRightsLookup();
    TimescaleSnapshotPublisher publisher =
        new TimescaleSnapshotPublisher(
            DATABASE.writerSource(),
            new DatabaseReadiness(DATABASE.writerSource(), WRITER),
            new SnapshotAccess(
                datasetId ->
                    new AccessScope(
                        Operation.STORE,
                        datasetId.value(),
                        SOURCE,
                        ACCOUNT,
                        datasetId.value(),
                        null),
                syntheticGate(),
                Clock.fixed(NOW, ZoneOffset.UTC)),
            plans::get,
            new D4LineageVerifier(acquisitionRoot),
            lookup::find,
            Clock.fixed(NOW, ZoneOffset.UTC));
    assertEquals(id, publisher.publish(profile, staged, evidence));
    return new Published(id, staged, plan);
  }

  private static CalendarDefinition rollCalendar() {
    List<Day> days =
        List.of(
            new Day(
                LocalDate.parse("2026-12-17"),
                List.of(new PlannedRange(START, START.plusSeconds(60))),
                List.of()),
            new Day(
                LocalDate.parse("2026-12-18"),
                List.of(new PlannedRange(START.plusSeconds(60), END)),
                List.of()));
    String digest = CalendarDefinition.computeDigest(ROOT, "2026.12", NEW_YORK, days);
    return new CalendarDefinition(ROOT, "2026.12", digest, NEW_YORK, days);
  }

  private static AcquisitionPlan rollPlan(
      String planId, String fingerprint, List<LocalDate> tradeDates) {
    List<ContractCandidate> candidates =
        List.of(
            new ContractCandidate(
                ROOT,
                "CME",
                CONTRACT,
                TICKER,
                LocalDate.parse("2027-01-31"),
                new BigDecimal("0.25"),
                tradeDates),
            new ContractCandidate(
                ROOT,
                "CME",
                OTHER_CONTRACT,
                OTHER_TICKER,
                LocalDate.parse("2027-01-31"),
                new BigDecimal("0.25"),
                tradeDates));
    return new AcquisitionPlan(
        planId,
        AS_OF,
        START,
        END,
        Duration.ZERO,
        new PlannedRange(START, END),
        new PlannedRange(START, END),
        candidates,
        "2026.12",
        "a".repeat(64),
        10,
        fingerprint,
        SOURCE,
        ACCOUNT,
        List.of(new OpenSession(tradeDates.getFirst(), new PlannedRange(START, END))),
        5,
        RIGHTS_REFERENCE);
  }

  private static RollPolicy rollPolicy(boolean missingCutoff) {
    PlannedRange listing = new PlannedRange(START.minusSeconds(86400), END.plusSeconds(86400));
    Instant cutoff = missingCutoff ? null : NOW.plusSeconds(86400);
    return new RollPolicy(
        "roll-v1",
        POLICY_DIGEST,
        1,
        List.of(
            new Candidate(
                ROOT,
                CONTRACT,
                LocalDate.parse("2027-01-31"),
                listing,
                cutoff,
                "approved-cutoff",
                CutoffKind.OTHER_APPROVED),
            new Candidate(
                ROOT,
                OTHER_CONTRACT,
                LocalDate.parse("2027-01-31"),
                listing,
                cutoff,
                "approved-cutoff",
                CutoffKind.OTHER_APPROVED)));
  }

  private Published publishRoll(
      Path acquisitionRoot, String profile, String suffix, boolean missingCutoff) throws Exception {
    AcquisitionPlan plan =
        rollPlan(
            "plan-" + suffix,
            "fp-" + suffix,
            List.of(LocalDate.parse("2026-12-17"), LocalDate.parse("2026-12-18")));
    DatasetId id = new DatasetId(UUID.randomUUID().toString());
    AcquisitionRunner runner =
        new AcquisitionRunner(
            (scope, at) -> {},
            new RollProvider(),
            new RawPageArchive(acquisitionRoot),
            new AcquisitionCheckpoint(acquisitionRoot),
            metadata ->
                new TimescaleM1Stager(
                    metadata,
                    DATABASE.writerSource(),
                    syntheticGate(),
                    new DatabaseReadiness(DATABASE.writerSource(), WRITER)),
            acquisitionRoot,
            NOW.plusSeconds(3600),
            Clock.fixed(NOW, ZoneOffset.UTC));
    CollectionOutcome outcome = runner.collect(plan, id);
    assertEquals(AcquisitionLifecycle.STAGED, outcome.state(), () -> String.valueOf(outcome));
    StagedDataset staged = outcome.staging().staged();
    CalendarDefinition calendar = rollCalendar();
    String parity =
        new TimescaleAggregatePreparation(
                DATABASE.writerSource(),
                new DatabaseReadiness(DATABASE.writerSource(), WRITER),
                datasetAccess(id.value()))
            .prepare(staged, List.of(calendar), Map.of(), END);
    String rollDigest =
        new TimescaleRollPreparation(
                DATABASE.writerSource(),
                new DatabaseReadiness(DATABASE.writerSource(), WRITER),
                datasetAccess(id.value()))
            .prepare(staged, rollPolicy(missingCutoff));
    assertEquals(
        parity,
        singleString(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + id.value()
                + "'"));
    assertEquals(
        rollDigest,
        singleString(
            "SELECT roll_attestation_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + id.value()
                + "'"));
    return publishPrepared(acquisitionRoot, profile, id, staged, plan, calendar);
  }

  private static final class FunctionRightsLookup {
    Optional<PublicationEvidence.Rights> find(String reference) {
      return reference.equals(RIGHTS_REFERENCE) ? Optional.of(rights()) : Optional.empty();
    }
  }

  private static String singleString(String sql) throws SQLException {
    try (Connection connection = DATABASE.connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      if (!rows.next()) {
        throw new IllegalStateException("expected row");
      }
      return rows.getString(1);
    }
  }

  private SnapshotAccess readerAccess(
      java.util.function.Function<String, AccessScope> profileResolver, EntitlementGate gate) {
    return new SnapshotAccess(
        id -> new AccessScope(Operation.REPLAY, id.value(), SOURCE, ACCOUNT, id.value(), null),
        profileResolver,
        gate,
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private SnapshotAccess readerAccess() {
    return readerAccess(
        profile ->
            new AccessScope(
                Operation.REPLAY,
                profile,
                SOURCE,
                ACCOUNT,
                null,
                new PlannedRange(START.minusSeconds(86400), END.plusSeconds(86400))),
        syntheticGate());
  }

  private TimescaleSnapshotRepository repository(DataSource source, SnapshotAccess access) {
    return new TimescaleSnapshotRepository(source, access);
  }

  private TimescaleSnapshotRepository repository() {
    return repository(DATABASE.readerSource(), readerAccess());
  }

  private static SnapshotException expectCategory(RuntimeException error, String category) {
    SnapshotException failure =
        org.junit.jupiter.api.Assertions.assertInstanceOf(SnapshotException.class, error);
    assertEquals(category, failure.category(), failure.getMessage());
    assertFalse(failure.getMessage().contains(SENTINEL), failure.getMessage());
    return failure;
  }

  private Published published(
      Path root, String profile, String suffix, Instant start, Instant end, LocalDate date) {
    try {
      return publish(root, profile, suffix, start, end, date, List.of(date), false);
    } catch (Exception exception) {
      throw new AssertionError(exception);
    }
  }

  /* ---------------- tests ---------------- */

  @Test
  void pinsOldWhileFreshOpenSeesWholeNew() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-pin");
    String profile = "profile-" + UUID.randomUUID();
    Published old =
        published(acquisitionRoot, profile, "old", START, END, LocalDate.parse("2026-12-18"));
    try (SnapshotHandle pinned = repository().openCurrent(profile)) {
      assertEquals(old.id(), pinned.id());
      SnapshotMetadata pinnedMetadata = pinned.metadata();
      Published fresh =
          published(
              acquisitionRoot,
              profile,
              "fresh",
              START.plusSeconds(60),
              END.plusSeconds(60),
              LocalDate.parse("2026-12-18"));
      try (SnapshotHandle current = repository().openCurrent(profile);
          SnapshotHandle older = repository().open(old.id())) {
        assertEquals(fresh.id(), current.id());
        assertEquals(old.id(), older.id());
        assertEquals(fresh.id(), current.metadata().datasetId());
        assertEquals(old.id(), older.metadata().datasetId());
      }
      assertEquals(old.id(), pinned.id());
      assertEquals(pinnedMetadata, pinned.metadata());
      assertEquals(old.id().value(), pinned.metadata().datasetId().value());
    }
  }

  @Test
  void rangesUseStartAndExposeAllEightFrames() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-ranges");
    String profile = "profile-" + UUID.randomUUID();
    Published published =
        published(acquisitionRoot, profile, "ranges", START, END, LocalDate.parse("2026-12-18"));
    try (SnapshotHandle handle = repository().openCurrent(profile)) {
      SnapshotMetadata metadata = handle.metadata();
      assertEquals(profile, metadata.profileId());
      assertEquals(published.id(), metadata.datasetId());
      assertEquals(SOURCE, metadata.sourceIdentity());
      assertEquals(1, metadata.contracts().size());
      assertEquals(1, metadata.calendars().size());
      assertFalse(metadata.definitions().isEmpty());
      assertFalse(metadata.m1Definitions().isEmpty());
      assertEquals(SOURCE, metadata.rightsSource());
      assertEquals(ACCOUNT, metadata.rightsAccount());
      assertNotNull(metadata.rightsValidFrom());
      assertNotNull(metadata.rightsValidUntil());
      assertNotNull(metadata.contentDigest());
      assertEquals("DIRECT", metadata.lineageKind());
      assertNotNull(metadata.planId());
      assertNotNull(metadata.planFingerprint());
      assertNotNull(metadata.archiveManifestDigest());
      assertNotNull(metadata.receiptId());
      assertNotNull(metadata.receiptDigest());
      assertEquals("plan-ranges", metadata.planId());
      assertEquals("fp-ranges", metadata.planFingerprint());
      assertEquals("2026.12", metadata.scheduleVersion());
      assertEquals("a".repeat(64), metadata.scheduleHash());
      assertEquals(RIGHTS_REFERENCE, metadata.rightsReference());
      assertEquals(Instant.parse("2026-12-01T00:00:00Z"), metadata.rightsValidFrom());
      assertEquals(Instant.parse("2027-12-31T00:00:00Z"), metadata.rightsValidUntil());
      assertEquals(POLICY_DIGEST, metadata.policyDigest());
      assertEquals(published.staged().digest(), metadata.m1LogicalDigest());
      assertTrue(metadata.contentDigest().matches("[0-9a-f]{64}"));
      assertEquals(
          "ES|2026.12|" + metadata.calendars().getFirst().digest() + "|America/New_York",
          metadata.calendarIdentity());
      assertEquals(
          PublicationPayloads.calendarDigest(metadata.calendarIdentity()),
          metadata.calendarDigest());
      assertEquals(new CoverageAssessment(2, 2, 0, 0, 0, 0L), metadata.m1Coverage());
      assertTrue(metadata.rollDecisions().isEmpty());
      BucketSummary m5Summary =
          metadata.definitions().stream()
              .filter(summary -> summary.key().frame() == MarketFrame.M5)
              .findFirst()
              .orElseThrow();
      assertEquals(new BucketMapping.Key(CONTRACT, MarketFrame.M5, START), m5Summary.key());
      assertEquals(ROOT, m5Summary.root());
      assertEquals(START, m5Summary.scheduledStart());
      assertEquals(END, m5Summary.scheduledEnd());
      assertEquals(END, m5Summary.actualEnd());
      assertEquals(LocalDate.parse("2026-12-18"), m5Summary.tradingDate());
      assertEquals(LocalDate.parse("2026-12-14"), m5Summary.weekMonday());
      assertFalse(m5Summary.partialRange());
      assertTrue(m5Summary.truncated());
      assertTrue(m5Summary.hasCandle());
      assertEquals(new CoverageAssessment(2, 2, 0, 0, 0, 0L), m5Summary.coverage());
      assertEquals(Quality.TRUNCATED, m5Summary.quality());
      BucketSummary m1Summary =
          metadata.m1Definitions().stream()
              .filter(summary -> summary.key().start().equals(START))
              .findFirst()
              .orElseThrow();
      assertEquals(new BucketMapping.Key(CONTRACT, MarketFrame.M1, START), m1Summary.key());
      assertEquals(START, m1Summary.scheduledStart());
      assertEquals(START.plusSeconds(60), m1Summary.scheduledEnd());
      assertEquals(START.plusSeconds(60), m1Summary.actualEnd());
      assertFalse(m1Summary.partialRange());
      assertFalse(m1Summary.truncated());
      assertTrue(m1Summary.hasCandle());
      assertEquals(new CoverageAssessment(1, 1, 0, 0, 0, 0L), m1Summary.coverage());
      assertEquals(Quality.COMPLETE, m1Summary.quality());
      var noRoll =
          metadata.eligibilityProjection().stream()
              .filter(item ->
                  item.bucket().frame() == MarketFrame.D1 && item.bucket().start().equals(START))
              .findFirst()
              .orElseThrow();
      assertFalse(noRoll.eligible());
      assertEquals("NO_ROLL_DECISION", noRoll.reason());
      assertNull(noRoll.decisionReference());

      for (MarketFrame frame :
          List.of(
              MarketFrame.M1,
              MarketFrame.M5,
              MarketFrame.M15,
              MarketFrame.M30,
              MarketFrame.H1,
              MarketFrame.H4,
              MarketFrame.D1,
              MarketFrame.W1)) {
        List<SnapshotBar> bars = handle.find(CONTRACT, frame, START, END).toList();
        assertFalse(bars.isEmpty(), () -> "missing frame " + frame);
        for (int index = 1; index < bars.size(); index++) {
          assertTrue(bars.get(index).start().isAfter(bars.get(index - 1).start()));
        }
        SnapshotBar first = bars.getFirst();
        assertEquals(CONTRACT, first.contractId());
        assertEquals(frame, first.frame());
        assertTrue(!first.start().isBefore(START) && first.start().isBefore(END));
      }

      List<SnapshotBar> m1 = handle.find(CONTRACT, MarketFrame.M1, START, END).toList();
      assertEquals(2, m1.size());
      SnapshotBar m1First = m1.getFirst();
      assertEquals(new BigDecimal("100.0000000000000001"), m1First.open());
      assertNull(m1First.dollarVolume());
      assertNull(m1First.tradeCount());
      assertEquals(START.plusSeconds(60), m1First.availability());
      assertEquals(Quality.COMPLETE, m1First.quality());
      assertFalse(m1First.eligibility().eligible());
      assertEquals("NO_ROLL_DECISION", m1First.eligibility().reason());

      List<SnapshotBar> m5 = handle.find(CONTRACT, MarketFrame.M5, START, END).toList();
      assertEquals(1, m5.size());
      SnapshotBar bar = m5.getFirst();
      assertEquals(new BigDecimal("100.0000000000000001"), bar.open());
      assertEquals(0, new BigDecimal("102").compareTo(bar.high()));
      assertEquals(0, new BigDecimal("99").compareTo(bar.low()));
      assertEquals(0, new BigDecimal("101.5").compareTo(bar.close()));
      assertEquals(12L, bar.volume());
      assertNull(bar.dollarVolume());
      assertNull(bar.tradeCount());
      assertEquals(Quality.TRUNCATED, bar.quality());
      assertFalse(bar.eligibility().eligible());
      assertEquals("BUCKET_TRUNCATED", bar.eligibility().reason());

      assertEquals(
          1, handle.find(CONTRACT, MarketFrame.M1, START, START.plusSeconds(60)).toList().size());
      assertEquals(
          1, handle.find(CONTRACT, MarketFrame.M1, START.plusSeconds(60), END).toList().size());
      assertTrue(
          handle.find(CONTRACT, MarketFrame.M1, END, END.plusSeconds(60)).toList().isEmpty());
    }
  }

  @Test
  void readerExposesRollAwareEligibilityForActiveInactiveAndUnavailableM1AndAggregates()
      throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-roll-reader");
    String activeProfile = "profile-" + UUID.randomUUID();
    publishRoll(acquisitionRoot, activeProfile, "roll-active", false);
    String decisionReference = "ES@" + START.plusSeconds(60) + "@" + CONTRACT;
    try (SnapshotHandle handle = repository().openCurrent(activeProfile)) {
      SnapshotMetadata metadata = handle.metadata();
      assertEquals(2, metadata.contracts().size());
      assertEquals(new CoverageAssessment(4, 4, 0, 0, 0, 0L), metadata.m1Coverage());
      assertEquals(1, metadata.rollDecisions().size());
      RollDecision decision = metadata.rollDecisions().getFirst();
      assertEquals(ROOT, decision.root());
      assertNull(decision.priorContractId());
      assertEquals(CONTRACT, decision.selectedContractId());
      assertEquals(START.plusSeconds(60), decision.decisionTime());
      assertEquals(START.plusSeconds(60), decision.effectiveTime());
      assertNull(decision.priorVolume());
      assertEquals(10L, decision.selectedVolume());
      assertEquals("WARMUP_SELECTED", decision.reason());
      assertEquals(List.of("D1:ES:" + CONTRACT + ":2026-12-17"), decision.evidenceReferences());
      assertEquals(POLICY_DIGEST, decision.policyDigest());
      assertEquals(decisionReference, decision.reference());

      var activeProjection =
          metadata.eligibilityProjection().stream()
              .filter(item ->
                  item.bucket()
                      .equals(
                          new BucketMapping.Key(CONTRACT, MarketFrame.D1, START.plusSeconds(60))))
              .findFirst()
              .orElseThrow();
      assertTrue(activeProjection.eligible());
      assertEquals("ACTIVE_CONTRACT", activeProjection.reason());
      assertEquals(decisionReference, activeProjection.decisionReference());
      var inactiveProjection =
          metadata.eligibilityProjection().stream()
              .filter(item ->
                  item.bucket()
                      .equals(
                          new BucketMapping.Key(
                              OTHER_CONTRACT, MarketFrame.D1, START.plusSeconds(60))))
              .findFirst()
              .orElseThrow();
      assertFalse(inactiveProjection.eligible());
      assertEquals("INACTIVE_CONTRACT", inactiveProjection.reason());
      assertEquals(decisionReference, inactiveProjection.decisionReference());

      List<SnapshotBar> activeM1 = handle.find(CONTRACT, MarketFrame.M1, START, END).toList();
      assertEquals(2, activeM1.size());
      assertFalse(activeM1.getFirst().eligibility().eligible());
      assertEquals("NO_ROLL_DECISION", activeM1.getFirst().eligibility().reason());
      assertNull(activeM1.getFirst().eligibility().decisionReference());
      SnapshotBar activeM1Bar = activeM1.get(1);
      assertTrue(activeM1Bar.eligibility().eligible());
      assertEquals("ACTIVE_CONTRACT", activeM1Bar.eligibility().reason());
      assertEquals(decisionReference, activeM1Bar.eligibility().decisionReference());

      List<SnapshotBar> inactiveM1 =
          handle.find(OTHER_CONTRACT, MarketFrame.M1, START, END).toList();
      assertEquals(2, inactiveM1.size());
      SnapshotBar inactiveM1Bar = inactiveM1.get(1);
      assertFalse(inactiveM1Bar.eligibility().eligible());
      assertEquals("INACTIVE_CONTRACT", inactiveM1Bar.eligibility().reason());
      assertEquals(decisionReference, inactiveM1Bar.eligibility().decisionReference());

      SnapshotBar activeD1 =
          handle.find(CONTRACT, MarketFrame.D1, START, END).toList().stream()
              .filter(bar -> bar.start().equals(START.plusSeconds(60)))
              .findFirst()
              .orElseThrow();
      assertTrue(activeD1.eligibility().eligible());
      assertEquals("ACTIVE_CONTRACT", activeD1.eligibility().reason());
      assertEquals(decisionReference, activeD1.eligibility().decisionReference());
      SnapshotBar inactiveD1 =
          handle.find(OTHER_CONTRACT, MarketFrame.D1, START, END).toList().stream()
              .filter(bar -> bar.start().equals(START.plusSeconds(60)))
              .findFirst()
              .orElseThrow();
      assertFalse(inactiveD1.eligibility().eligible());
      assertEquals("INACTIVE_CONTRACT", inactiveD1.eligibility().reason());
      assertEquals(decisionReference, inactiveD1.eligibility().decisionReference());
    }

    String unavailableProfile = "profile-" + UUID.randomUUID();
    publishRoll(acquisitionRoot, unavailableProfile, "roll-unavailable", true);
    String unavailableReference = "ES@" + START.plusSeconds(60) + "@UNAVAILABLE";
    try (SnapshotHandle handle = repository().openCurrent(unavailableProfile)) {
      RollDecision decision = handle.metadata().rollDecisions().getFirst();
      assertTrue(decision.unavailable());
      assertNull(decision.selectedContractId());
      assertEquals("MISSING_CUTOFF", decision.reason());
      assertEquals(unavailableReference, decision.reference());

      SnapshotBar m1 = handle.find(CONTRACT, MarketFrame.M1, START, END).toList().get(1);
      assertFalse(m1.eligibility().eligible());
      assertEquals("ROLL_UNAVAILABLE", m1.eligibility().reason());
      assertEquals(unavailableReference, m1.eligibility().decisionReference());
      SnapshotBar d1 =
          handle.find(CONTRACT, MarketFrame.D1, START, END).toList().stream()
              .filter(bar -> bar.start().equals(START.plusSeconds(60)))
              .findFirst()
              .orElseThrow();
      assertFalse(d1.eligibility().eligible());
      assertEquals("ROLL_UNAVAILABLE", d1.eligibility().reason());
      assertEquals(unavailableReference, d1.eligibility().decisionReference());
    }
  }

  @Test
  void projectsSundayEveningM1ToMondayAndAvailabilityFromBarEnd() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-sunday");
    String profile = "profile-" + UUID.randomUUID();
    Instant sunday = Instant.parse("2026-12-13T23:00:00Z");
    Instant end = sunday.plusSeconds(60);
    LocalDate monday = LocalDate.parse("2026-12-14");
    publish(
        acquisitionRoot,
        profile,
        "sunday",
        sunday,
        end,
        monday,
        List.of(LocalDate.parse("2026-12-13"), monday),
        false);
    try (SnapshotHandle handle = repository().openCurrent(profile)) {
      SnapshotBar bar = handle.find(CONTRACT, MarketFrame.M1, sunday, end).toList().getFirst();
      assertEquals(monday, bar.tradingDate());
      assertEquals(monday, bar.weekMonday());
      assertEquals(sunday.plusSeconds(60), bar.availability());
    }
  }

  @Test
  void metadataExposesEmptyBucketsWithoutInventedPrices() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-zero");
    String profile = "profile-" + UUID.randomUUID();
    publish(
        acquisitionRoot,
        profile,
        "zero",
        START,
        END,
        LocalDate.parse("2026-12-18"),
        List.of(LocalDate.parse("2026-12-18")),
        true);
    try (SnapshotHandle handle = repository().openCurrent(profile)) {
      SnapshotMetadata metadata = handle.metadata();
      assertTrue(metadata.definitions().stream().anyMatch(definition -> !definition.hasCandle()));
      assertTrue(handle.find(CONTRACT, MarketFrame.M5, START, END).toList().isEmpty());
      assertTrue(handle.find(CONTRACT, MarketFrame.D1, START, END).toList().isEmpty());
    }
  }

  static Stream<Arguments> nonPublishedCases() {
    return Stream.of(
        Arguments.of("blank profile", "blank"),
        Arguments.of("unknown profile", "unknown-profile"),
        Arguments.of("missing dataset", "missing"),
        Arguments.of("staged dataset", "staged"),
        Arguments.of("quarantined dataset", "quarantined"),
        Arguments.of("corrupt dataset", "corrupt"),
        Arguments.of("corrupt calendar digest", "corrupt-calendar-digest"),
        Arguments.of("denied profile", "denied-profile"),
        Arguments.of("denied resolved pin", "denied-pin"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("nonPublishedCases")
  void neverReadsUnauthorizedOrNonPublishedDataset(String name, String mode) throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-reject-" + mode);
    String profile = "profile-" + UUID.randomUUID();
    Published published =
        published(
            acquisitionRoot, profile, "reject-" + mode, START, END, LocalDate.parse("2026-12-18"));
    AtomicInteger connections = new AtomicInteger();
    DataSource counting = new CountingDataSource(DATABASE.readerSource(), connections);
    switch (mode) {
      case "blank" -> {
        SnapshotException failure =
            assertThrows(
                SnapshotException.class,
                () -> repository(counting, readerAccess()).openCurrent(" "));
        expectCategory(failure, "MD_PROFILE_INVALID");
        assertEquals(0, connections.get());
      }
      case "unknown-profile" -> {
        String unknown = "unknown-" + UUID.randomUUID();
        SnapshotAccess access =
            readerAccess(
                target ->
                    new AccessScope(
                        Operation.REPLAY,
                        target,
                        SOURCE,
                        ACCOUNT,
                        null,
                        new PlannedRange(START, END)),
                syntheticGate());
        SnapshotException failure =
            assertThrows(
                SnapshotException.class, () -> repository(counting, access).openCurrent(unknown));
        expectCategory(failure, "MD_PROFILE_INVALID");
      }
      case "missing" -> {
        SnapshotException failure =
            assertThrows(
                SnapshotException.class,
                () -> repository().open(new DatasetId(UUID.randomUUID().toString())));
        expectCategory(failure, "MD_SNAPSHOT_UNAVAILABLE");
      }
      case "staged" -> {
        DatasetId stagedId = new DatasetId(UUID.randomUUID().toString());
        AcquisitionPlan plan =
            plan(
                "plan-staged-" + UUID.randomUUID(),
                "fp-staged-" + UUID.randomUUID(),
                START,
                END,
                List.of(LocalDate.parse("2026-12-18")));
        AcquisitionRunner runner =
            new AcquisitionRunner(
                (scope, at) -> {},
                new Provider(false),
                new RawPageArchive(acquisitionRoot),
                new AcquisitionCheckpoint(acquisitionRoot),
                metadata ->
                    new TimescaleM1Stager(
                        metadata,
                        DATABASE.writerSource(),
                        syntheticGate(),
                        new DatabaseReadiness(DATABASE.writerSource(), WRITER)),
                acquisitionRoot,
                NOW.plusSeconds(3600),
                Clock.fixed(NOW, ZoneOffset.UTC));
        assertEquals(AcquisitionLifecycle.STAGED, runner.collect(plan, stagedId).state());
        SnapshotException failure =
            assertThrows(SnapshotException.class, () -> repository().open(stagedId));
        expectCategory(failure, "MD_SNAPSHOT_UNAVAILABLE");
      }
      case "quarantined" -> {
        String id = UUID.randomUUID().toString();
        DATABASE.execute(
            "INSERT INTO market_data.dataset_generation (dataset_id, state) VALUES ('"
                + id
                + "', 'QUARANTINED')");
        SnapshotException failure =
            assertThrows(SnapshotException.class, () -> repository().open(new DatasetId(id)));
        expectCategory(failure, "MD_SNAPSHOT_UNAVAILABLE");
      }
      case "corrupt" -> {
        DATABASE.execute(
            "UPDATE market_data.aggregate_attestation SET mapping_digest = 'corrupt' WHERE dataset_id = '"
                + published.id().value()
                + "'");
        SnapshotException failure =
            assertThrows(SnapshotException.class, () -> repository().open(published.id()));
        expectCategory(failure, "MD_SNAPSHOT_CORRUPT");
      }
      case "corrupt-calendar-digest" -> {
        DATABASE.execute(
            "UPDATE market_data.dataset_snapshot_evidence SET calendar_digest = 'corrupt' WHERE dataset_id = '"
                + published.id().value()
                + "'");
        SnapshotException failure =
            assertThrows(SnapshotException.class, () -> repository().open(published.id()));
        expectCategory(failure, "MD_SNAPSHOT_CORRUPT");
      }
      case "denied-profile" -> {
        EntitlementGate denied =
            new EntitlementGate(scope -> Origin.UNKNOWN, (scope, now) -> Optional.empty());
        SnapshotAccess deniedAccess =
            readerAccess(
                target ->
                    new AccessScope(
                        Operation.REPLAY,
                        target,
                        SOURCE,
                        ACCOUNT,
                        null,
                        new PlannedRange(START, END)),
                denied);
        SnapshotException failure =
            assertThrows(
                SnapshotException.class,
                () -> repository(counting, deniedAccess).openCurrent(profile));
        expectCategory(failure, "DATA_ACCESS_DENIED");
        assertEquals(0, connections.get());
      }
      case "denied-pin" -> {
        EntitlementGate selective =
            new EntitlementGate(
                scope -> scope.datasetId() == null ? Origin.SYNTHETIC : Origin.UNKNOWN,
                (scope, now) -> Optional.empty());
        SnapshotAccess access =
            readerAccess(
                target ->
                    new AccessScope(
                        Operation.REPLAY,
                        target,
                        SOURCE,
                        ACCOUNT,
                        null,
                        new PlannedRange(START.minusSeconds(3600), END.plusSeconds(3600))),
                selective);
        SnapshotException failure =
            assertThrows(
                SnapshotException.class, () -> repository(counting, access).openCurrent(profile));
        expectCategory(failure, "DATA_ACCESS_DENIED");
        assertEquals(
            1, connections.get(), "pointer lookup occurs before dataset authorization denial");
      }
      default -> throw new AssertionError(mode);
    }
  }

  @Test
  void writerPreparationAgainstPublishedIdCannotChangeRowsOrAttestations() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-published-writer");
    String profile = "profile-" + UUID.randomUUID();
    Published published =
        published(
            acquisitionRoot,
            profile,
            "published-writer",
            START,
            END,
            LocalDate.parse("2026-12-18"));
    String before = materialization(published.id().value());
    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                new TimescaleAggregatePreparation(
                        DATABASE.writerSource(),
                        new DatabaseReadiness(DATABASE.writerSource(), WRITER),
                        datasetAccess(published.id().value()))
                    .prepare(
                        published.staged(),
                        List.of(calendar(START, END, LocalDate.parse("2026-12-18"))),
                        Map.of(),
                        END));
    expectCategory(failure, "MD_AGGREGATE_INVALID");
    assertEquals(before, materialization(published.id().value()));
  }

  private static String materialization(String id) throws SQLException {
    String rows =
        singleString(
            """
            SELECT COALESCE(
                string_agg(
                    contract_id || '|' || frame || '|' || bar_start || '|' || open || '|'
                        || close || '|' || volume,
                    ';' ORDER BY contract_id, frame, bar_start),
                '')
            FROM market_data.candle_aggregate
            WHERE dataset_id = '%s'
            """
                .formatted(id));
    String aggregate =
        singleString(
            "SELECT mapping_digest || '|' || parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + id
                + "'");
    String roll =
        singleString(
            "SELECT roll_attestation_digest || '|' || projection_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + id
                + "'");
    return rows + "||" + aggregate + "||" + roll;
  }

  @Test
  void barsQuerySetupFailureClosesConnectionAndSanitizesError() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-bars-setup");
    String profile = "profile-" + UUID.randomUUID();
    publish(
        acquisitionRoot,
        profile,
        "bars-setup",
        START,
        END,
        LocalDate.parse("2026-12-18"),
        List.of(LocalDate.parse("2026-12-18")),
        false);
    for (BarsFailureMode mode :
        List.of(
            BarsFailureMode.PREPARE_SQL,
            BarsFailureMode.PREPARE_RUNTIME,
            BarsFailureMode.EXECUTE_SQL,
            BarsFailureMode.EXECUTE_RUNTIME)) {
      FaultyDataSource faulty = new FaultyDataSource(DATABASE.readerSource());
      try (SnapshotHandle handle = repository(faulty, readerAccess()).openCurrent(profile)) {
        faulty.failBars(mode);
        SnapshotException failure =
            assertThrows(
                SnapshotException.class,
                () -> handle.find(CONTRACT, MarketFrame.M1, START, END),
                () -> "mode " + mode);
        expectCategory(failure, "MD_SNAPSHOT_UNAVAILABLE");
        assertTrue(faulty.barsConnectionClosed, "connection must close on " + mode);
        assertEquals(0, faulty.openConnections.get(), "no connection may remain open on " + mode);
        if (mode == BarsFailureMode.EXECUTE_SQL || mode == BarsFailureMode.EXECUTE_RUNTIME) {
          assertTrue(faulty.barsStatementClosed, "statement must close on " + mode);
        }
      }
    }
  }

  @Test
  void concurrentFindAndCloseLeavesNoOpenConnections() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-concurrent-close");
    String profile = "profile-" + UUID.randomUUID();
    Published published =
        published(
            acquisitionRoot,
            profile,
            "concurrent-close",
            START,
            END,
            LocalDate.parse("2026-12-18"));
    FaultyDataSource faulty = new FaultyDataSource(DATABASE.readerSource());
    SnapshotMetadata metadata;
    try (SnapshotHandle seed =
        repository(DATABASE.readerSource(), readerAccess()).openCurrent(profile)) {
      metadata = seed.metadata();
    }
    ExecutorService pool = Executors.newFixedThreadPool(4);
    try {
      for (int iteration = 0; iteration < 40; iteration++) {
        CountDownLatch start = new CountDownLatch(1);
        TimescaleSnapshotHandle handle =
            new TimescaleSnapshotHandle(faulty, published.id(), metadata, RevocationGate.NONE);
        List<Future<Object>> futures =
            IntStream.range(0, 4)
                .mapToObj(unused ->
                    pool.submit(() -> {
                      start.await();
                      for (int attempt = 0; attempt < 3; attempt++) {
                        try {
                          assertTrue(
                              handle.find(CONTRACT, MarketFrame.M1, START, END).toList().size()
                                  <= 2);
                        } catch (SnapshotException expected) {
                          // closing concurrently may reject or interrupt the range read
                        }
                      }
                      return null;
                    }))
                .toList();
        start.countDown();
        handle.close();
        for (Future<Object> future : futures) {
          future.get(30, TimeUnit.SECONDS);
        }
        assertEquals(0, faulty.openConnections.get(), "no connection may remain open after close");
      }
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void cursorFailureClosesAndThrowsInsteadOfEndingStream() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-cursor");
    String profile = "profile-" + UUID.randomUUID();
    publish(
        acquisitionRoot,
        profile,
        "cursor",
        START,
        END,
        LocalDate.parse("2026-12-18"),
        List.of(LocalDate.parse("2026-12-18")),
        false);
    FaultyDataSource faulty = new FaultyDataSource(DATABASE.readerSource());
    faulty.injectFailure();
    try (SnapshotHandle handle = repository(faulty, readerAccess()).openCurrent(profile)) {
      Stream<SnapshotBar> stream = handle.find(CONTRACT, MarketFrame.M1, START, END);
      var iterator = stream.iterator();
      assertNotNull(iterator.next());
      SnapshotException failure = assertThrows(SnapshotException.class, iterator::next);
      expectCategory(failure, "MD_SNAPSHOT_UNAVAILABLE");
      assertTrue(faulty.barsConnectionClosed, "connection must close on cursor failure");
      assertTrue(faulty.barsStatementClosed, "statement must close on cursor failure");
      assertTrue(faulty.barsResultSetClosed, "result set must close on cursor failure");
    }
  }

  @Test
  void jdbcTraversalFaultFailsResearchRunAndClosesPin() throws Exception {
    D5SyntheticSnapshots fixture =
        D5SyntheticSnapshots.create(DATABASE, base.resolve("csv"), "profile-" + UUID.randomUUID());
    SnapshotMetadata metadata;
    try (SnapshotHandle original = fixture.dbRepository().open(fixture.dbId())) {
      metadata = original.metadata();
    }
    FaultyDataSource faulty = new FaultyDataSource(DATABASE.readerSource());
    faulty.injectFailure();
    TimescaleSnapshotHandle pin =
        new TimescaleSnapshotHandle(faulty, fixture.dbId(), metadata, RevocationGate.NONE);
    SnapshotRepository selected =
        new SnapshotRepository() {
          @Override
          public SnapshotHandle openCurrent(String profileId) {
            throw new AssertionError("explicit run must not resolve current");
          }

          @Override
          public SnapshotHandle open(DatasetId id) {
            assertEquals(fixture.dbId(), id);
            return pin;
          }
        };
    ResearchReplayRunner runner =
        new ResearchReplayRunner(
            Map.of(ResearchReplayRunner.Store.TIMESCALEDB, () -> selected),
            (store, id) -> fixture.coverage(),
            new PinnedSnapshotReplay());
    var request =
        new ResearchReplayRunner.Request(
            ResearchReplayRunner.Store.TIMESCALEDB,
            new ResearchReplayRunner.Explicit(fixture.dbId()),
            new ReplayRange(D5SyntheticSnapshots.START, D5SyntheticSnapshots.END),
            D5SyntheticSnapshots.SESSION_START,
            Map.of(MarketFrame.M1, new Rule(0, 1)));
    AtomicInteger delivered = new AtomicInteger();
    ResearchReplayRunner.Inspector inspector =
        new ResearchReplayRunner.Inspector() {
          @Override
          public void onRoll(RollDecision roll) {}

          @Override
          public void onSnapshot(ResearchSnapshot group) {
            delivered.incrementAndGet();
          }
        };

    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> runner.run(request, inspector));

    assertEquals("MD_SNAPSHOT_UNAVAILABLE", failure.category());
    assertEquals(0, delivered.get());
    assertTrue(faulty.barsConnectionClosed);
    assertTrue(faulty.barsStatementClosed);
    assertTrue(faulty.barsResultSetClosed);
    assertEquals(0, faulty.openConnections.get());
    assertEquals(
        "MD_RANGE_INVALID",
        assertThrows(
                SnapshotException.class,
                () ->
                    pin.find(
                        D5SyntheticSnapshots.ES_U,
                        MarketFrame.M1,
                        D5SyntheticSnapshots.SESSION_START,
                        D5SyntheticSnapshots.END))
            .category());
  }

  @Test
  void releasesResourcesOnExhaustionEarlyCloseHandleCloseAndValidatesRange() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-resources");
    String profile = "profile-" + UUID.randomUUID();
    publish(
        acquisitionRoot,
        profile,
        "resources",
        START,
        END,
        LocalDate.parse("2026-12-18"),
        List.of(LocalDate.parse("2026-12-18")),
        false);
    FaultyDataSource exhaustionSource = new FaultyDataSource(DATABASE.readerSource());
    try (SnapshotHandle handle =
        repository(exhaustionSource, readerAccess()).openCurrent(profile)) {
      assertEquals(2, handle.find(CONTRACT, MarketFrame.M1, START, END).toList().size());
      assertTrue(exhaustionSource.barsConnectionClosed);
      assertTrue(exhaustionSource.barsStatementClosed);
      assertTrue(exhaustionSource.barsResultSetClosed);
    }
    FaultyDataSource earlyCloseSource = new FaultyDataSource(DATABASE.readerSource());
    try (SnapshotHandle handle =
        repository(earlyCloseSource, readerAccess()).openCurrent(profile)) {
      Stream<SnapshotBar> stream = handle.find(CONTRACT, MarketFrame.M1, START, END);
      assertNotNull(stream.iterator().next());
      stream.close();
      assertTrue(earlyCloseSource.barsConnectionClosed);
      assertTrue(earlyCloseSource.barsStatementClosed);
      assertTrue(earlyCloseSource.barsResultSetClosed);
    }
    FaultyDataSource handleCloseSource = new FaultyDataSource(DATABASE.readerSource());
    SnapshotHandle handle = repository(handleCloseSource, readerAccess()).openCurrent(profile);
    Stream<SnapshotBar> stream = handle.find(CONTRACT, MarketFrame.M1, START, END);
    assertNotNull(stream.iterator().next());
    handle.close();
    assertTrue(handleCloseSource.barsConnectionClosed);
    assertTrue(handleCloseSource.barsStatementClosed);
    assertTrue(handleCloseSource.barsResultSetClosed);
    assertThrows(SnapshotException.class, () -> handle.find(CONTRACT, MarketFrame.M1, START, END));

    try (SnapshotHandle valid = repository().openCurrent(profile)) {
      expectCategory(
          assertThrows(
              SnapshotException.class, () -> valid.find(CONTRACT, MarketFrame.M1, END, START)),
          "MD_RANGE_INVALID");
      expectCategory(
          assertThrows(
              SnapshotException.class, () -> valid.find(CONTRACT, MarketFrame.M1, null, END)),
          "MD_RANGE_INVALID");
      expectCategory(
          assertThrows(SnapshotException.class, () -> valid.find(CONTRACT, null, START, END)),
          "MD_RANGE_INVALID");
      expectCategory(
          assertThrows(
              SnapshotException.class, () -> valid.find("UNKNOWN", MarketFrame.M1, START, END)),
          "MD_RANGE_INVALID");
      assertTrue(valid.find(CONTRACT, MarketFrame.M1, END, END.plusSeconds(60)).toList().isEmpty());
    }
  }

  /* ---------------- helpers ---------------- */

  private static final class CountingDataSource implements DataSource {
    private final DataSource delegate;
    private final AtomicInteger connections;

    CountingDataSource(DataSource delegate, AtomicInteger connections) {
      this.delegate = delegate;
      this.connections = connections;
    }

    @Override
    public Connection getConnection() throws SQLException {
      connections.incrementAndGet();
      return delegate.getConnection();
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      connections.incrementAndGet();
      return delegate.getConnection(username, password);
    }

    @Override
    public PrintWriter getLogWriter() {
      return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {}

    @Override
    public void setLoginTimeout(int seconds) {}

    @Override
    public int getLoginTimeout() {
      return 0;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
      return false;
    }
  }

  private enum BarsFailureMode {
    NONE,
    PREPARE_SQL,
    PREPARE_RUNTIME,
    EXECUTE_SQL,
    EXECUTE_RUNTIME
  }

  private static final class FaultyDataSource implements DataSource {
    private final DataSource delegate;
    volatile boolean barsConnectionClosed;
    volatile boolean barsStatementClosed;
    volatile boolean barsResultSetClosed;
    final AtomicInteger openConnections = new AtomicInteger();
    private volatile boolean injectFailure;
    private volatile BarsFailureMode barsFailureMode = BarsFailureMode.NONE;

    FaultyDataSource(DataSource delegate) {
      this.delegate = delegate;
    }

    void injectFailure() {
      injectFailure = true;
    }

    void failBars(BarsFailureMode mode) {
      barsFailureMode = mode;
    }

    @Override
    public Connection getConnection() throws SQLException {
      Connection real = delegate.getConnection();
      openConnections.incrementAndGet();
      return proxyConnection(real, false);
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      Connection real = delegate.getConnection(username, password);
      openConnections.incrementAndGet();
      return proxyConnection(real, false);
    }

    private Connection proxyConnection(Connection real, boolean bars) {
      boolean[] isBars = {bars};
      boolean[] connectionClosed = {false};
      return (Connection)
          Proxy.newProxyInstance(
              getClass().getClassLoader(),
              new Class<?>[] {Connection.class},
              (proxy, method, args) -> {
                try {
                  if (method.getName().equals("prepareStatement")) {
                    boolean targetBars =
                        args != null
                            && args.length > 0
                            && args[0] instanceof String sql
                            && sql.contains("snapshot_bars");
                    if (targetBars) {
                      isBars[0] = true;
                      barsConnectionClosed = false;
                      barsStatementClosed = false;
                      barsResultSetClosed = false;
                      if (barsFailureMode == BarsFailureMode.PREPARE_SQL) {
                        throw new SQLException("injected prepare failure " + SENTINEL);
                      }
                      if (barsFailureMode == BarsFailureMode.PREPARE_RUNTIME) {
                        throw new IllegalStateException("injected prepare failure " + SENTINEL);
                      }
                    }
                    PreparedStatement statement = (PreparedStatement) invoke(method, real, args);
                    return proxyStatement(
                        statement, isBars[0], args[0] instanceof String sql ? sql : "");
                  }
                  if (method.getName().equals("close")) {
                    if (isBars[0]) {
                      barsConnectionClosed = true;
                    }
                    if (!connectionClosed[0]) {
                      connectionClosed[0] = true;
                      openConnections.decrementAndGet();
                    }
                  }
                  return invoke(method, real, args);
                } catch (InvocationTargetException exception) {
                  throw exception.getCause();
                }
              });
    }

    private PreparedStatement proxyStatement(PreparedStatement real, boolean bars, String sql) {
      return (PreparedStatement)
          Proxy.newProxyInstance(
              getClass().getClassLoader(),
              new Class<?>[] {PreparedStatement.class},
              (proxy, method, args) -> {
                try {
                  if (method.getName().equals("executeQuery")) {
                    if (bars && barsFailureMode == BarsFailureMode.EXECUTE_SQL) {
                      throw new SQLException("injected execute failure " + SENTINEL);
                    }
                    if (bars && barsFailureMode == BarsFailureMode.EXECUTE_RUNTIME) {
                      throw new IllegalStateException("injected execute failure " + SENTINEL);
                    }
                    ResultSet rs = (ResultSet) invoke(method, real, args);
                    return proxyResultSet(rs, bars && sql.contains("snapshot_bars"));
                  }
                  if (method.getName().equals("close") && bars) {
                    barsStatementClosed = true;
                  }
                  return invoke(method, real, args);
                } catch (InvocationTargetException exception) {
                  throw exception.getCause();
                }
              });
    }

    private ResultSet proxyResultSet(ResultSet real, boolean bars) {
      AtomicInteger rows = new AtomicInteger();
      return (ResultSet)
          Proxy.newProxyInstance(
              getClass().getClassLoader(),
              new Class<?>[] {ResultSet.class},
              (proxy, method, args) -> {
                try {
                  if (bars && injectFailure && method.getName().equals("next")) {
                    int index = rows.getAndIncrement();
                    if (index == 1) {
                      throw new SQLException("injected result set failure " + SENTINEL);
                    }
                  }
                  if (method.getName().equals("close") && bars) {
                    barsResultSetClosed = true;
                  }
                  return invoke(method, real, args);
                } catch (InvocationTargetException exception) {
                  throw exception.getCause();
                }
              });
    }

    private static Object invoke(java.lang.reflect.Method method, Object target, Object[] args)
        throws Throwable {
      return method.invoke(target, args);
    }

    @Override
    public PrintWriter getLogWriter() {
      return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {}

    @Override
    public void setLoginTimeout(int seconds) {}

    @Override
    public int getLoginTimeout() {
      return 0;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
      return false;
    }
  }
}
