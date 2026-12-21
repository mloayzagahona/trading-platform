package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.core.marketdata.SnapshotException;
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
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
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

class TimescaleSnapshotPublicationTest {
  private static final String WRITER = D4DatabaseFixture.WRITER;
  private static final String MIGRATOR = D4DatabaseFixture.MIGRATOR;
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final Instant START = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant END = START.plusSeconds(120);
  private static final Instant AS_OF = START.plusSeconds(3600);
  private static final Instant NOW = Instant.parse("2026-12-18T16:00:00Z");
  private static final String ROOT = "ES";
  private static final String CONTRACT = "ESM1";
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

  private record Prepared(
      DatasetId id, AcquisitionPlan plan, StagedDataset staged, PublicationEvidence evidence) {}

  private static CalendarDefinition calendar() {
    List<Day> days =
        List.of(
            new Day(
                LocalDate.parse("2026-12-18"), List.of(new PlannedRange(START, END)), List.of()));
    String digest = CalendarDefinition.computeDigest(ROOT, "2026.12", NEW_YORK, days);
    return new CalendarDefinition(ROOT, "2026.12", digest, NEW_YORK, days);
  }

  private static AcquisitionPlan plan(String planId, String fingerprint, String contract) {
    return new AcquisitionPlan(
        planId,
        AS_OF,
        START,
        END,
        Duration.ZERO,
        new PlannedRange(START, END),
        new PlannedRange(START, END),
        List.of(
            new ContractCandidate(
                ROOT,
                "CME",
                contract,
                TICKER,
                LocalDate.parse("2026-12-31"),
                new BigDecimal("0.25"),
                List.of(LocalDate.parse("2026-12-18")))),
        "2026.12",
        "a".repeat(64),
        10,
        fingerprint,
        SOURCE,
        ACCOUNT,
        List.of(new OpenSession(LocalDate.parse("2026-12-18"), new PlannedRange(START, END))),
        5,
        RIGHTS_REFERENCE);
  }

  private static final class StubProvider
      implements com.melg.trading.core.marketdata.MarketDataPageProvider {
    @Override
    public RawPage fetch(
        com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery query) {
      long minutes = Duration.between(query.start(), query.end()).toMinutes();
      String rows =
          IntStream.range(0, Math.toIntExact(minutes))
              .mapToObj(index -> {
                Instant minute = query.start().plusSeconds(index * 60L);
                return """
                {"t":%d,"o":"100.00","h":"100.25","l":"99.75","c":"100.00","v":5,"dv":"500","n":2,"bc":1}
                """
                    .formatted(minute.getEpochSecond() * 1_000_000_000L);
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

  private static SnapshotAccess accessFor(String id) {
    return new SnapshotAccess(
        datasetId -> new AccessScope(Operation.STORE, id, SOURCE, ACCOUNT, id, null),
        syntheticGate(),
        Clock.fixed(NOW, ZoneOffset.UTC));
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

  private Prepared prepared(Path acquisitionRoot, String suffix) throws Exception {
    AcquisitionPlan plan = plan("plan-" + suffix, "fp-" + suffix, CONTRACT);
    String idValue = UUID.randomUUID().toString();
    DatasetId id = new DatasetId(idValue);
    AcquisitionRunner runner =
        new AcquisitionRunner(
            (scope, at) -> {},
            new StubProvider(),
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
    CalendarDefinition calendar = calendar();
    String parity =
        new TimescaleAggregatePreparation(
                DATABASE.writerSource(),
                new DatabaseReadiness(DATABASE.writerSource(), WRITER),
                accessFor(idValue))
            .prepare(staged, List.of(calendar), Map.of(), END);
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                new Candidate(
                    ROOT,
                    CONTRACT,
                    LocalDate.parse("2026-12-18"),
                    new PlannedRange(START.minusSeconds(86400), END.plusSeconds(86400)),
                    NOW.plusSeconds(86400),
                    "approved-cutoff",
                    CutoffKind.OTHER_APPROVED)));
    String rollDigest =
        new TimescaleRollPreparation(
                DATABASE.writerSource(),
                new DatabaseReadiness(DATABASE.writerSource(), WRITER),
                accessFor(idValue))
            .prepare(staged, policy);
    String mappingDigest =
        singleString(
            "SELECT mapping_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + idValue
                + "'");
    String rollAttestationDigest =
        singleString(
            "SELECT roll_attestation_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + idValue
                + "'");
    String eligibilityDigest =
        singleString(
            "SELECT projection_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + idValue
                + "'");
    assertEquals(rollDigest, rollAttestationDigest);
    assertEquals(
        parity,
        singleString(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + idValue
                + "'"));
    D4LineageVerifier verifier = new D4LineageVerifier(acquisitionRoot);
    PublicationEvidence.Lineage lineage = verifier.verify(plan, staged);
    String calendarDigest =
        PublicationPayloads.calendarDigest(
            ROOT
                + "|"
                + calendar.version()
                + "|"
                + calendar.digest()
                + "|"
                + calendar.zone().getId());
    PublicationEvidence evidence =
        new PublicationEvidence(
            RIGHTS_REFERENCE,
            lineage,
            plan.scheduleVersion(),
            plan.scheduleHash(),
            calendarDigest,
            mappingDigest,
            parity,
            POLICY_DIGEST,
            rollAttestationDigest,
            eligibilityDigest);
    return new Prepared(id, plan, staged, evidence);
  }

  private Map<DatasetId, AcquisitionPlan> plans(Prepared... prepared) {
    Map<DatasetId, AcquisitionPlan> plans = new LinkedHashMap<>();
    for (Prepared item : prepared) {
      plans.put(item.id(), item.plan());
    }
    return plans;
  }

  private Function<String, Optional<PublicationEvidence.Rights>> rightsLookup() {
    PublicationEvidence.Rights rights =
        new PublicationEvidence.Rights(
            RIGHTS_REFERENCE,
            SOURCE,
            ACCOUNT,
            Instant.parse("2026-12-01T00:00:00Z"),
            Instant.parse("2027-12-31T00:00:00Z"));
    return reference -> reference.equals(RIGHTS_REFERENCE) ? Optional.of(rights) : Optional.empty();
  }

  private TimescaleSnapshotPublisher publisher(
      Path acquisitionRoot,
      Map<DatasetId, AcquisitionPlan> plans,
      Runnable beforeCommit,
      Runnable afterCommit,
      Runnable beforeInspection) {
    return publisher(
        DATABASE.writerSource(),
        acquisitionRoot,
        plans,
        beforeCommit,
        afterCommit,
        beforeInspection);
  }

  private TimescaleSnapshotPublisher publisher(
      DataSource source,
      Path acquisitionRoot,
      Map<DatasetId, AcquisitionPlan> plans,
      Runnable beforeCommit,
      Runnable afterCommit,
      Runnable beforeInspection) {
    return new TimescaleSnapshotPublisher(
        source,
        new DatabaseReadiness(DATABASE.writerSource(), WRITER),
        new SnapshotAccess(
            datasetId ->
                new AccessScope(
                    Operation.STORE, datasetId.value(), SOURCE, ACCOUNT, datasetId.value(), null),
            syntheticGate(),
            Clock.fixed(NOW, ZoneOffset.UTC)),
        plans::get,
        new D4LineageVerifier(acquisitionRoot),
        rightsLookup(),
        Clock.fixed(NOW, ZoneOffset.UTC),
        beforeCommit,
        afterCommit,
        beforeInspection);
  }

  private long count(String table, String id) throws SQLException {
    return DATABASE.queryLong(
        "SELECT count(*) FROM market_data." + table + " WHERE dataset_id = '" + id + "'");
  }

  private String state(String id) throws SQLException {
    return singleString(
        "SELECT state FROM market_data.dataset_generation WHERE dataset_id = '" + id + "'");
  }

  private String current(String profile) throws SQLException {
    try (Connection connection = DATABASE.connectAs(MIGRATOR);
        var statement = connection.createStatement();
        var rows =
            statement.executeQuery(
                "SELECT dataset_id::text FROM market_data.dataset_current WHERE profile_id = '"
                    + profile
                    + "'")) {
      return rows.next() ? rows.getString(1) : null;
    }
  }

  private static SnapshotException expectCategory(RuntimeException error, String category) {
    SnapshotException failure =
        org.junit.jupiter.api.Assertions.assertInstanceOf(SnapshotException.class, error);
    assertEquals(category, failure.category(), failure.getMessage());
    assertFalse(failure.getMessage().contains(SENTINEL), failure.getMessage());
    return failure;
  }

  @Test
  void publishIsAtomicAcrossConnectionsAndIdempotent() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-atomic");
    Prepared item = prepared(acquisitionRoot, "atomic");
    String profile = "profile-" + UUID.randomUUID();
    AtomicBoolean observedOldState = new AtomicBoolean();
    TimescaleSnapshotPublisher publisher =
        publisher(
            acquisitionRoot,
            plans(item),
            () -> {
              try {
                if (!observedOldState.get()) {
                  assertNull(current(profile));
                  assertEquals("STAGED", state(item.id().value()));
                  assertEquals(0, count("dataset_snapshot_evidence", item.id().value()));
                  observedOldState.set(true);
                }
              } catch (SQLException exception) {
                throw new AssertionError(exception);
              }
            },
            () -> {},
            () -> {});

    DatasetId committed = publisher.publish(profile, item.staged(), item.evidence());
    assertTrue(observedOldState.get(), "before-commit observer must see old committed state");
    assertEquals(item.id(), committed);
    assertEquals("PUBLISHED", state(item.id().value()));
    assertEquals(item.id().value(), current(profile));
    assertEquals(1, count("dataset_snapshot_evidence", item.id().value()));

    DatasetId retry = publisher.publish(profile, item.staged(), item.evidence());
    assertEquals(item.id(), retry);
    assertEquals(1, count("dataset_snapshot_evidence", item.id().value()));

    PublicationEvidence divergent =
        new PublicationEvidence(
            item.evidence().rightsReference(),
            item.evidence().lineage(),
            item.evidence().scheduleVersion(),
            item.evidence().scheduleHash(),
            item.evidence().calendarDigest(),
            item.evidence().mappingDigest(),
            "b".repeat(64),
            item.evidence().policyDigest(),
            item.evidence().rollAttestationDigest(),
            item.evidence().eligibilityDigest());
    SnapshotException conflict =
        assertThrows(
            SnapshotException.class, () -> publisher.publish(profile, item.staged(), divergent));
    expectCategory(conflict, "MD_PUBLICATION_CONFLICT");
    assertEquals(1, count("dataset_snapshot_evidence", item.id().value()));
  }

  @Test
  void publishSqlRejectsCalendarDigestThatDoesNotMatchStoredIdentity() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-calendar-digest");
    Prepared item = prepared(acquisitionRoot, "calendar-digest");
    String profile = "profile-" + UUID.randomUUID();
    CalendarDefinition calendar = calendar();
    String identity =
        ROOT + "|" + calendar.version() + "|" + calendar.digest() + "|" + calendar.zone().getId();
    PublicationEvidence original = item.evidence();
    PublicationEvidence tampered =
        new PublicationEvidence(
            original.rightsReference(),
            original.lineage(),
            original.scheduleVersion(),
            original.scheduleHash(),
            "0".repeat(64),
            original.mappingDigest(),
            original.parityDigest(),
            original.policyDigest(),
            original.rollAttestationDigest(),
            original.eligibilityDigest());
    PublicationEvidence.Rights rights =
        new PublicationEvidence.Rights(
            RIGHTS_REFERENCE,
            SOURCE,
            ACCOUNT,
            Instant.parse("2026-12-01T00:00:00Z"),
            Instant.parse("2027-12-31T00:00:00Z"));
    String body =
        PublicationPayloads.evidenceJson(
            profile, item.staged(), tampered, rights, identity, "d".repeat(64));
    try (Connection connection = DATABASE.connectAs(WRITER);
        PreparedStatement call =
            connection.prepareStatement(
                "SELECT market_data.publish_snapshot(?, ?::uuid, NULL, ?::jsonb)")) {
      call.setString(1, profile);
      call.setString(2, item.id().value());
      call.setString(3, body);
      SQLException failure = assertThrows(SQLException.class, call::execute);
      assertEquals("MD003", failure.getSQLState());
    }
    assertEquals("STAGED", state(item.id().value()));
    assertNull(current(profile));
    assertEquals(0, count("dataset_snapshot_evidence", item.id().value()));
  }

  @Test
  void staleRetryAfterSupersedeRejectsWithoutPointerRegression() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-stale-retry");
    Prepared first = prepared(acquisitionRoot, "stale-first");
    Prepared second = prepared(acquisitionRoot, "stale-second");
    String profile = "profile-" + UUID.randomUUID();
    TimescaleSnapshotPublisher publisher =
        publisher(acquisitionRoot, plans(first, second), () -> {}, () -> {}, () -> {});

    assertEquals(first.id(), publisher.publish(profile, first.staged(), first.evidence()));
    assertEquals(second.id(), publisher.publish(profile, second.staged(), second.evidence()));
    SnapshotException conflict =
        assertThrows(
            SnapshotException.class,
            () -> publisher.publish(profile, first.staged(), first.evidence()));
    expectCategory(conflict, "MD_PUBLICATION_CONFLICT");
    assertEquals(second.id().value(), current(profile));
    assertEquals(1, count("dataset_snapshot_evidence", first.id().value()));
    assertEquals(1, count("dataset_snapshot_evidence", second.id().value()));
  }

  @Test
  void resolvesKnownAndUnknownCommitOutcomes() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-outcomes");
    Prepared beforeCommit = prepared(acquisitionRoot, "before");
    String profileBefore = "profile-" + UUID.randomUUID();
    TimescaleSnapshotPublisher failingBefore =
        publisher(
            acquisitionRoot,
            plans(beforeCommit),
            () -> {
              throw new RuntimeException("injected before commit " + SENTINEL);
            },
            () -> {},
            () -> {});
    SnapshotException unlanded =
        assertThrows(
            SnapshotException.class,
            () ->
                failingBefore.publish(
                    profileBefore, beforeCommit.staged(), beforeCommit.evidence()));
    expectCategory(unlanded, "MD_SNAPSHOT_UNAVAILABLE");
    assertEquals("STAGED", state(beforeCommit.id().value()));
    assertNull(current(profileBefore));
    assertEquals(0, count("dataset_snapshot_evidence", beforeCommit.id().value()));

    Prepared afterCommit = prepared(acquisitionRoot, "after");
    String profileAfter = "profile-" + UUID.randomUUID();
    TimescaleSnapshotPublisher lostAck =
        publisher(
            acquisitionRoot,
            plans(afterCommit),
            () -> {},
            () -> {
              throw new RuntimeException("lost acknowledgement " + SENTINEL);
            },
            () -> {});
    DatasetId confirmed =
        lostAck.publish(profileAfter, afterCommit.staged(), afterCommit.evidence());
    assertEquals(afterCommit.id(), confirmed);
    assertEquals("PUBLISHED", state(afterCommit.id().value()));
    assertEquals(afterCommit.id().value(), current(profileAfter));
    assertEquals(1, count("dataset_snapshot_evidence", afterCommit.id().value()));

    Prepared inspection = prepared(acquisitionRoot, "inspection");
    String profileInspection = "profile-" + UUID.randomUUID();
    TimescaleSnapshotPublisher unreadable =
        publisher(
            acquisitionRoot,
            plans(inspection),
            () -> {},
            () -> {
              throw new RuntimeException("lost acknowledgement " + SENTINEL);
            },
            () -> {
              throw new RuntimeException("inspection unavailable " + SENTINEL);
            });
    SnapshotException unknown =
        assertThrows(
            SnapshotException.class,
            () ->
                unreadable.publish(profileInspection, inspection.staged(), inspection.evidence()));
    expectCategory(unknown, "MD_SNAPSHOT_UNAVAILABLE");
    assertEquals("PUBLISHED", state(inspection.id().value()));
  }

  @Test
  void landedThenSupersededDoesNotRegressPointer() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-supersede");
    Prepared first = prepared(acquisitionRoot, "first");
    Prepared second = prepared(acquisitionRoot, "second");
    String profile = "profile-" + UUID.randomUUID();
    TimescaleSnapshotPublisher successor =
        publisher(acquisitionRoot, plans(first, second), () -> {}, () -> {}, () -> {});
    TimescaleSnapshotPublisher original =
        publisher(
            acquisitionRoot,
            plans(first, second),
            () -> {},
            () -> {
              successor.publish(profile, second.staged(), second.evidence());
              throw new RuntimeException("lost acknowledgement " + SENTINEL);
            },
            () -> {});

    DatasetId landed = original.publish(profile, first.staged(), first.evidence());
    assertEquals(first.id(), landed);
    assertEquals(second.id().value(), current(profile));
    assertEquals("PUBLISHED", state(first.id().value()));
    assertEquals("PUBLISHED", state(second.id().value()));
    assertEquals(1, count("dataset_snapshot_evidence", first.id().value()));
    assertEquals(1, count("dataset_snapshot_evidence", second.id().value()));
  }

  @Test
  void resolvesDirectJdbcCommitFaultsBeforeAndAfterRealCommit() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-jdbc-faults");
    Prepared before = prepared(acquisitionRoot, "jdbc-before");
    String beforeProfile = "profile-" + UUID.randomUUID();
    CommitFaultDataSource beforeSource =
        new CommitFaultDataSource(DATABASE.writerSource(), CommitFaultMode.BEFORE);
    SnapshotException unlanded =
        assertThrows(
            SnapshotException.class,
            () ->
                publisher(
                        beforeSource, acquisitionRoot, plans(before), () -> {}, () -> {}, () -> {})
                    .publish(beforeProfile, before.staged(), before.evidence()));
    expectCategory(unlanded, "MD_SNAPSHOT_UNAVAILABLE");
    assertEquals("STAGED", state(before.id().value()));
    assertNull(current(beforeProfile));
    assertEquals(0, count("dataset_snapshot_evidence", before.id().value()));

    Prepared after = prepared(acquisitionRoot, "jdbc-after");
    String afterProfile = "profile-" + UUID.randomUUID();
    CommitFaultDataSource afterSource =
        new CommitFaultDataSource(DATABASE.writerSource(), CommitFaultMode.AFTER);
    DatasetId confirmed =
        publisher(afterSource, acquisitionRoot, plans(after), () -> {}, () -> {}, () -> {})
            .publish(afterProfile, after.staged(), after.evidence());
    assertEquals(after.id(), confirmed);
    assertEquals("PUBLISHED", state(after.id().value()));
    assertEquals(after.id().value(), current(afterProfile));
    assertEquals(1, count("dataset_snapshot_evidence", after.id().value()));
  }

  @Test
  void concurrentFirstPublicationsSerializeToOneWinnerAndOneConflict() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-race");
    Prepared first = prepared(acquisitionRoot, "race-first");
    Prepared second = prepared(acquisitionRoot, "race-second");
    String profile = "profile-" + UUID.randomUUID();
    BarrierDataSource barrier = new BarrierDataSource(DATABASE.writerSource(), 2);
    TimescaleSnapshotPublisher firstPublisher =
        publisher(barrier, acquisitionRoot, plans(first, second), () -> {}, () -> {}, () -> {});
    TimescaleSnapshotPublisher secondPublisher =
        publisher(barrier, acquisitionRoot, plans(first, second), () -> {}, () -> {}, () -> {});
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<DatasetId> firstResult =
          pool.submit(() -> firstPublisher.publish(profile, first.staged(), first.evidence()));
      Future<DatasetId> secondResult =
          pool.submit(() -> secondPublisher.publish(profile, second.staged(), second.evidence()));
      Prepared winner = null;
      DatasetId winnerId = null;
      Prepared loser = null;
      try {
        winnerId = firstResult.get(30, TimeUnit.SECONDS);
        winner = first;
        loser = second;
        ExecutionException conflict =
            assertThrows(ExecutionException.class, () -> secondResult.get(30, TimeUnit.SECONDS));
        SnapshotException conflictFailure =
            org.junit.jupiter.api.Assertions.assertInstanceOf(
                SnapshotException.class, conflict.getCause());
        expectCategory(conflictFailure, "MD_PUBLICATION_CONFLICT");
      } catch (ExecutionException firstFailed) {
        SnapshotException conflictFailure =
            org.junit.jupiter.api.Assertions.assertInstanceOf(
                SnapshotException.class, firstFailed.getCause());
        expectCategory(conflictFailure, "MD_PUBLICATION_CONFLICT");
        winnerId = secondResult.get(30, TimeUnit.SECONDS);
        winner = second;
        loser = first;
      }
      assertEquals(winner.id(), winnerId);
      assertEquals(winner.id().value(), current(profile));
      assertEquals("PUBLISHED", state(winner.id().value()));
      assertEquals("STAGED", state(loser.id().value()));
      assertEquals(1, count("dataset_snapshot_evidence", winner.id().value()));
      assertEquals(0, count("dataset_snapshot_evidence", loser.id().value()));
      assertEquals(
          1,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE profile_id = '"
                  + profile
                  + "'"));
    } finally {
      pool.shutdownNow();
    }
  }

  static Stream<Arguments> incompleteEvidenceCases() {
    return Stream.of(
        Arguments.of("blank profile", "blank-profile"),
        Arguments.of("unknown rights", "rights"),
        Arguments.of("lineage mismatch", "lineage"),
        Arguments.of("schedule version mismatch", "schedule-version"),
        Arguments.of("schedule hash mismatch", "schedule-hash"),
        Arguments.of("calendar mismatch", "calendar"),
        Arguments.of("mapping mismatch", "mapping"),
        Arguments.of("parity mismatch", "parity"),
        Arguments.of("policy mismatch", "policy"),
        Arguments.of("roll mismatch", "roll"),
        Arguments.of("eligibility mismatch", "eligibility"),
        Arguments.of("M1 mismatch", "m1"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("incompleteEvidenceCases")
  void rejectsIncompleteEvidenceWithoutMutation(String name, String mutation) throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-reject-" + UUID.randomUUID());
    Prepared current = prepared(acquisitionRoot, "current-" + UUID.randomUUID());
    Prepared candidate = prepared(acquisitionRoot, "candidate-" + UUID.randomUUID());
    String profile = "profile-" + UUID.randomUUID();
    TimescaleSnapshotPublisher publisher =
        publisher(acquisitionRoot, plans(current, candidate), () -> {}, () -> {}, () -> {});
    assertEquals(current.id(), publisher.publish(profile, current.staged(), current.evidence()));
    PublicationEvidence original = candidate.evidence();
    PublicationEvidence evidence = original;
    StagedDataset staged = candidate.staged();
    String targetProfile = profile;
    switch (mutation) {
      case "blank-profile" -> targetProfile = " ";
      case "rights" ->
          evidence =
              new PublicationEvidence(
                  "unknown-rights",
                  original.lineage(),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  original.calendarDigest(),
                  original.mappingDigest(),
                  original.parityDigest(),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
      case "lineage" ->
          evidence =
              new PublicationEvidence(
                  original.rightsReference(),
                  new PublicationEvidence.Lineage(
                      original.lineage().kind(),
                      "wrong-plan",
                      original.lineage().planFingerprint(),
                      original.lineage().archiveManifestDigest(),
                      original.lineage().receiptId(),
                      original.lineage().receiptDigest(),
                      original.lineage().datasetId(),
                      original.lineage().logicalDigest(),
                      null,
                      null,
                      null,
                      null,
                      null,
                      "DIRECT"),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  original.calendarDigest(),
                  original.mappingDigest(),
                  original.parityDigest(),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
      case "schedule-version" ->
          evidence =
              new PublicationEvidence(
                  original.rightsReference(),
                  original.lineage(),
                  "wrong-version",
                  original.scheduleHash(),
                  original.calendarDigest(),
                  original.mappingDigest(),
                  original.parityDigest(),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
      case "schedule-hash" ->
          evidence =
              new PublicationEvidence(
                  original.rightsReference(),
                  original.lineage(),
                  original.scheduleVersion(),
                  "wrong-hash",
                  original.calendarDigest(),
                  original.mappingDigest(),
                  original.parityDigest(),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
      case "calendar" ->
          evidence =
              new PublicationEvidence(
                  original.rightsReference(),
                  original.lineage(),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  "0".repeat(64),
                  original.mappingDigest(),
                  original.parityDigest(),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
      case "mapping" ->
          evidence =
              new PublicationEvidence(
                  original.rightsReference(),
                  original.lineage(),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  original.calendarDigest(),
                  "0".repeat(64),
                  original.parityDigest(),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
      case "parity" ->
          evidence =
              new PublicationEvidence(
                  original.rightsReference(),
                  original.lineage(),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  original.calendarDigest(),
                  original.mappingDigest(),
                  "0".repeat(64),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
      case "policy" ->
          evidence =
              new PublicationEvidence(
                  original.rightsReference(),
                  original.lineage(),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  original.calendarDigest(),
                  original.mappingDigest(),
                  original.parityDigest(),
                  "0".repeat(64),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
      case "roll" ->
          evidence =
              new PublicationEvidence(
                  original.rightsReference(),
                  original.lineage(),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  original.calendarDigest(),
                  original.mappingDigest(),
                  original.parityDigest(),
                  original.policyDigest(),
                  "0".repeat(64),
                  original.eligibilityDigest());
      case "eligibility" ->
          evidence =
              new PublicationEvidence(
                  original.rightsReference(),
                  original.lineage(),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  original.calendarDigest(),
                  original.mappingDigest(),
                  original.parityDigest(),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  "0".repeat(64));
      case "m1" ->
          staged = new StagedDataset(candidate.id(), "0".repeat(64), candidate.staged().coverage());
      default -> throw new AssertionError(mutation);
    }
    String finalProfile = targetProfile;
    PublicationEvidence finalEvidence = evidence;
    StagedDataset finalStaged = staged;
    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () -> publisher.publish(finalProfile, finalStaged, finalEvidence));
    expectCategory(
        failure, mutation.equals("blank-profile") ? "MD_PROFILE_INVALID" : "MD_SNAPSHOT_INVALID");
    assertEquals(current.id().value(), current(profile));
    assertEquals("STAGED", state(candidate.id().value()));
    assertEquals(0, count("dataset_snapshot_evidence", candidate.id().value()));
  }

  private enum CommitFaultMode {
    BEFORE,
    AFTER
  }

  private static final class CommitFaultDataSource implements DataSource {
    private final DataSource delegate;
    private final CommitFaultMode mode;

    CommitFaultDataSource(DataSource delegate, CommitFaultMode mode) {
      this.delegate = delegate;
      this.mode = mode;
    }

    @Override
    public Connection getConnection() throws SQLException {
      return proxy(delegate.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      return proxy(delegate.getConnection(username, password));
    }

    private Connection proxy(Connection real) {
      return (Connection)
          Proxy.newProxyInstance(
              getClass().getClassLoader(),
              new Class<?>[] {Connection.class},
              (proxy, method, args) -> {
                try {
                  if (method.getName().equals("commit")) {
                    if (mode == CommitFaultMode.BEFORE) {
                      throw new SQLException("injected JDBC commit failure " + SENTINEL);
                    }
                    method.invoke(real, args);
                    throw new SQLException("injected lost commit acknowledgement " + SENTINEL);
                  }
                  return method.invoke(real, args);
                } catch (InvocationTargetException exception) {
                  throw exception.getCause();
                }
              });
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

  private static final class BarrierDataSource implements DataSource {
    private final DataSource delegate;
    private final CountDownLatch arrived;

    BarrierDataSource(DataSource delegate, int parties) {
      this.delegate = delegate;
      this.arrived = new CountDownLatch(parties);
    }

    @Override
    public Connection getConnection() throws SQLException {
      return proxy(delegate.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      return proxy(delegate.getConnection(username, password));
    }

    private Connection proxy(Connection real) {
      return (Connection)
          Proxy.newProxyInstance(
              getClass().getClassLoader(),
              new Class<?>[] {Connection.class},
              (proxy, method, args) -> {
                try {
                  Object result = method.invoke(real, args);
                  if (method.getName().equals("prepareStatement")
                      && args != null
                      && args.length > 0
                      && args[0] instanceof String sql
                      && sql.contains("publish_snapshot")) {
                    return proxyStatement((PreparedStatement) result);
                  }
                  return result;
                } catch (InvocationTargetException exception) {
                  throw exception.getCause();
                }
              });
    }

    private PreparedStatement proxyStatement(PreparedStatement real) {
      return (PreparedStatement)
          Proxy.newProxyInstance(
              getClass().getClassLoader(),
              new Class<?>[] {PreparedStatement.class},
              (proxy, method, args) -> {
                try {
                  if (method.getName().equals("execute")) {
                    arrived.countDown();
                    if (!arrived.await(30, TimeUnit.SECONDS)) {
                      throw new SQLException("publication race barrier timed out");
                    }
                  }
                  return method.invoke(real, args);
                } catch (InvocationTargetException exception) {
                  throw exception.getCause();
                }
              });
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
