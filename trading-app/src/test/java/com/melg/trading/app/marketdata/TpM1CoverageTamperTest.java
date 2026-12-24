package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.CoverageAssessment;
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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Dedicated `m1_coverage` tamper pin for the F4 fold-in (SPEC-M1-PUB-001 REQ-M1PUB-016,
 * AC-M1PUB-013): every one of the six coverage components is individually tamper-evident — V006
 * `publish_snapshot` jsonb equality (stored-vs-evidence) rejects with MD003, mapped to
 * MD_SNAPSHOT_INVALID, with zero mutation. Harness mirrors TimescaleSnapshotPublicationTest.
 */
class TpM1CoverageTamperTest {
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

  @ParameterizedTest
  @ValueSource(
      strings = {
        "expected",
        "observed",
        "verifiedNoTrade",
        "scheduledClosure",
        "unknown",
        "documentedHalt"
      })
  void singleComponentCoverageTamperIsRejectedWithoutMutation(String component) throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-tamper-" + component);
    Prepared item = prepared(acquisitionRoot, "tamper-" + component);
    String profile = "profile-" + UUID.randomUUID();
    StagedDataset perturbed =
        new StagedDataset(
            item.staged().id(),
            item.staged().digest(),
            perturb(item.staged().coverage(), component));
    TimescaleSnapshotPublisher publisher = publisher(acquisitionRoot, plans(item));

    SnapshotException failure =
        assertThrows(
            SnapshotException.class, () -> publisher.publish(profile, perturbed, item.evidence()));
    expectCategory(failure, "MD_SNAPSHOT_INVALID");
    assertEquals("STAGED", state(item.id().value()));
    assertNull(current(profile));
    assertEquals(0, count("dataset_snapshot_evidence", item.id().value()));
  }

  /** Perturbs exactly one coverage component by one minute; the other five stay identical. */
  private static CoverageAssessment perturb(CoverageAssessment c, String component) {
    return switch (component) {
      case "expected" ->
          new CoverageAssessment(
              c.expectedTradingMinutes() + 1,
              c.observedMinutes(),
              c.verifiedNoTradeMinutes(),
              c.scheduledClosureMinutes(),
              c.unknownMinutes(),
              c.documentedHaltMinutes());
      case "observed" ->
          new CoverageAssessment(
              c.expectedTradingMinutes(),
              c.observedMinutes() + 1,
              c.verifiedNoTradeMinutes(),
              c.scheduledClosureMinutes(),
              c.unknownMinutes(),
              c.documentedHaltMinutes());
      case "verifiedNoTrade" ->
          new CoverageAssessment(
              c.expectedTradingMinutes(),
              c.observedMinutes(),
              c.verifiedNoTradeMinutes() + 1,
              c.scheduledClosureMinutes(),
              c.unknownMinutes(),
              c.documentedHaltMinutes());
      case "scheduledClosure" ->
          new CoverageAssessment(
              c.expectedTradingMinutes(),
              c.observedMinutes(),
              c.verifiedNoTradeMinutes(),
              c.scheduledClosureMinutes() + 1,
              c.unknownMinutes(),
              c.documentedHaltMinutes());
      case "unknown" ->
          new CoverageAssessment(
              c.expectedTradingMinutes(),
              c.observedMinutes(),
              c.verifiedNoTradeMinutes(),
              c.scheduledClosureMinutes(),
              c.unknownMinutes() + 1,
              c.documentedHaltMinutes());
      case "documentedHalt" ->
          new CoverageAssessment(
              c.expectedTradingMinutes(),
              c.observedMinutes(),
              c.verifiedNoTradeMinutes(),
              c.scheduledClosureMinutes(),
              c.unknownMinutes(),
              c.documentedHaltMinutes() + 1);
      default -> throw new IllegalArgumentException("unknown component: " + component);
    };
  }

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

  private String singleString(String sql) throws SQLException {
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
            rollDigest,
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
      Path acquisitionRoot, Map<DatasetId, AcquisitionPlan> plans) {
    return new TimescaleSnapshotPublisher(
        DATABASE.writerSource(),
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
        Clock.fixed(NOW, ZoneOffset.UTC));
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
}
