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
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Fault-injection pins for the task 2.7 TP-M1 publication path (SPEC-M1-PUB-001,
 * REQ-M1PUB-009/010/011, AC-M1PUB-007/008/009/011/012): the TP-M1 publication seam inherits the D4
 * durable-recovery machinery — an interrupted publish leaves the prior pinned generation readable
 * and unchanged with no partial generation visible; a re-run converges to exactly one PUBLISHED
 * generation; ambiguous commit outcomes resolve through {@link PublicationInspection} without
 * fabricating success (AF-M1PUB-03 / EX-MDP-04); a reader pinned across a pointer change never
 * switches datasets mid-run; and revocation during publication denies and stops with no pointer
 * movement (R11/R12/R13, T13/T14). Mirrors the staging harness of {@link TpM1CoverageTamperTest}
 * and the fault patterns of {@link TimescaleSnapshotPublicationTest}; every value is synthetic.
 */
class TpM1PublicationFaultInjectionTest {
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

  /**
   * R11/T13 (AC-M1PUB-007): an interruption between the publication statement and the commit leaves
   * the previously pinned generation readable and unchanged, exposes no partial generation or
   * evidence for the interrupted candidate, and keeps the prior {@code dataset_current} pointer
   * intact.
   */
  @Test
  void interruptedPublishLeavesPriorPointerIntactAndNoPartialGenerationVisible() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-interrupt");
    Prepared prior = prepared(acquisitionRoot, "interrupt-prior");
    Prepared candidate = prepared(acquisitionRoot, "interrupt-candidate");
    String profile = "tp-m1-fault-interrupted";
    TimescaleSnapshotPublisher clean =
        publisher(acquisitionRoot, plans(prior, candidate), () -> {}, () -> {}, () -> {});
    assertEquals(prior.id(), clean.publish(profile, prior.staged(), prior.evidence()));
    String priorDigest = contentDigest(prior.id().value());
    assertEquals(prior.id().value(), current(profile));

    TimescaleSnapshotPublisher interrupted =
        publisher(
            acquisitionRoot,
            plans(prior, candidate),
            () -> {
              throw new RuntimeException("injected interruption " + SENTINEL);
            },
            () -> {},
            () -> {});
    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () -> interrupted.publish(profile, candidate.staged(), candidate.evidence()));
    expectCategory(failure, "MD_SNAPSHOT_UNAVAILABLE");

    // The prior pinned generation stays readable and unchanged.
    assertEquals("PUBLISHED", state(prior.id().value()));
    assertEquals(priorDigest, contentDigest(prior.id().value()));
    assertEquals(1, count("dataset_snapshot_evidence", prior.id().value()));
    try (SnapshotHandle handle = repository(RevocationGate.NONE).openCurrent(profile)) {
      assertEquals(prior.id(), handle.id());
      assertEquals(prior.id(), handle.metadata().datasetId());
      assertFalse(handle.find(CONTRACT, MarketFrame.M1, START, END).toList().isEmpty());
    }
    // The interrupted publish leaves no partial generation or evidence visible.
    assertEquals("STAGED", state(candidate.id().value()));
    assertEquals(0, count("dataset_snapshot_evidence", candidate.id().value()));
    // The prior pointer is intact: still the prior generation, exactly one pointer row.
    assertEquals(prior.id().value(), current(profile));
    assertEquals(1, pointerCount(profile));
  }

  /**
   * AC-M1PUB-007/009 (AF-M1PUB-01/03): after an interrupted publish, a re-run converges to exactly
   * one PUBLISHED generation — no duplicate generation row, no duplicate evidence — whose stored
   * digest a matching re-publication resolves without conflict.
   */
  @Test
  void resumablePublishConvergesToOnePublishedGeneration() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-resume");
    Prepared item = prepared(acquisitionRoot, "resume");
    String profile = "tp-m1-fault-resume";
    AtomicBoolean interruptOnce = new AtomicBoolean(true);
    TimescaleSnapshotPublisher resumable =
        publisher(
            acquisitionRoot,
            plans(item),
            () -> {
              if (interruptOnce.compareAndSet(true, false)) {
                throw new RuntimeException("injected interruption " + SENTINEL);
              }
            },
            () -> {},
            () -> {});
    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () -> resumable.publish(profile, item.staged(), item.evidence()));
    expectCategory(failure, "MD_SNAPSHOT_UNAVAILABLE");
    assertEquals("STAGED", state(item.id().value()));
    assertEquals(0, count("dataset_snapshot_evidence", item.id().value()));
    assertNull(current(profile));

    DatasetId converged = resumable.publish(profile, item.staged(), item.evidence());
    assertEquals(item.id(), converged);
    assertEquals("PUBLISHED", state(item.id().value()));
    assertEquals(item.id().value(), current(profile));
    assertEquals(1, count("dataset_generation", item.id().value()));
    assertEquals(1, count("dataset_snapshot_evidence", item.id().value()));
    String convergedDigest = contentDigest(item.id().value());
    assertTrue(convergedDigest.matches("[0-9a-f]{64}"));

    // A matching re-publication resolves the committed generation without conflict and without
    // duplicating evidence — the digests are equal.
    assertEquals(item.id(), resumable.publish(profile, item.staged(), item.evidence()));
    assertEquals(convergedDigest, contentDigest(item.id().value()));
    assertEquals(1, count("dataset_snapshot_evidence", item.id().value()));
    assertEquals(1, pointerCount(profile));
  }

  /**
   * AC-M1PUB-008 (AF-M1PUB-03 / EX-MDP-04): an ambiguous commit outcome resolves through {@link
   * PublicationInspection} to a known state — the interrupted attempt is known-unlanded, the lost
   * acknowledgement is confirmed landed with the committed identity, and an unreadable inspection
   * rejects explicitly — never fabricating success.
   */
  @Test
  void unknownCommitOutcomeResolvesViaInspection() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-outcomes");

    // Known-unlanded: the fault fires before the commit, so nothing lands.
    Prepared unlanded = prepared(acquisitionRoot, "outcomes-unlanded");
    String unlandedProfile = "tp-m1-fault-outcomes-unlanded";
    TimescaleSnapshotPublisher failingBefore =
        publisher(
            acquisitionRoot,
            plans(unlanded),
            () -> {
              throw new RuntimeException("injected before commit " + SENTINEL);
            },
            () -> {},
            () -> {});
    SnapshotException unavailable =
        assertThrows(
            SnapshotException.class,
            () -> failingBefore.publish(unlandedProfile, unlanded.staged(), unlanded.evidence()));
    expectCategory(unavailable, "MD_SNAPSHOT_UNAVAILABLE");
    assertEquals("STAGED", state(unlanded.id().value()));
    assertNull(current(unlandedProfile));
    assertEquals(0, count("dataset_snapshot_evidence", unlanded.id().value()));

    // Known-landed: the commit really landed; only the acknowledgement was lost. Inspection
    // confirms the caller-computed digest against the stored state and returns the committed id.
    Prepared landed = prepared(acquisitionRoot, "outcomes-landed");
    String landedProfile = "tp-m1-fault-outcomes-landed";
    TimescaleSnapshotPublisher lostAck =
        publisher(
            acquisitionRoot,
            plans(landed),
            () -> {},
            () -> {
              throw new RuntimeException("lost acknowledgement " + SENTINEL);
            },
            () -> {});
    DatasetId confirmed = lostAck.publish(landedProfile, landed.staged(), landed.evidence());
    assertEquals(landed.id(), confirmed);
    assertEquals("PUBLISHED", state(landed.id().value()));
    assertEquals(landed.id().value(), current(landedProfile));
    assertEquals(1, count("dataset_snapshot_evidence", landed.id().value()));

    // Explicitly unknown: the commit landed but the inspection is unavailable, so the caller
    // receives a rejection — while the durable state honestly shows the landed generation.
    Prepared unknown = prepared(acquisitionRoot, "outcomes-unknown");
    String unknownProfile = "tp-m1-fault-outcomes-unknown";
    TimescaleSnapshotPublisher unreadable =
        publisher(
            acquisitionRoot,
            plans(unknown),
            () -> {},
            () -> {
              throw new RuntimeException("lost acknowledgement " + SENTINEL);
            },
            () -> {
              throw new RuntimeException("inspection unavailable " + SENTINEL);
            });
    SnapshotException ambiguous =
        assertThrows(
            SnapshotException.class,
            () -> unreadable.publish(unknownProfile, unknown.staged(), unknown.evidence()));
    expectCategory(ambiguous, "MD_SNAPSHOT_UNAVAILABLE");
    assertEquals("PUBLISHED", state(unknown.id().value()));
    assertEquals(1, count("dataset_snapshot_evidence", unknown.id().value()));
    assertEquals(unknown.id().value(), current(unknownProfile));
  }

  /**
   * R12/T14 (AC-M1PUB-011, seam-level): a reader pinned to a generation across a pointer change
   * sees the same authorized dataset identity and data — never a silent dataset switch — and a
   * revocation of the pinned generation aborts the run immediately instead of following the pointer
   * to the successor. Full enforcement is EP-M1PUB-02.
   */
  @Test
  void pointerChangeDuringRunNeverSwitchesDatasets() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-reader-pin");
    Prepared pinned = prepared(acquisitionRoot, "reader-pinned");
    Prepared successor = prepared(acquisitionRoot, "reader-successor");
    String profile = "tp-m1-fault-reader-pin";
    TimescaleSnapshotPublisher publisher =
        publisher(acquisitionRoot, plans(pinned, successor), () -> {}, () -> {}, () -> {});
    assertEquals(pinned.id(), publisher.publish(profile, pinned.staged(), pinned.evidence()));

    AtomicBoolean pinnedRevoked = new AtomicBoolean();
    RevocationGate revocations =
        datasetId -> {
          if (pinnedRevoked.get() && datasetId.equals(pinned.id())) {
            throw new DataAccessDeniedException(Reason.REVOKED);
          }
        };
    try (SnapshotHandle handle = repository(revocations).openCurrent(profile)) {
      assertEquals(pinned.id(), handle.id());
      List<SnapshotBar> before = handle.find(CONTRACT, MarketFrame.M1, START, END).toList();
      assertFalse(before.isEmpty());

      // The successor lands while the run is active: the pointer moves.
      assertEquals(
          successor.id(), publisher.publish(profile, successor.staged(), successor.evidence()));
      assertEquals(successor.id().value(), current(profile));

      // The active run keeps the pinned generation: same identity, same data, no switch.
      assertEquals(pinned.id(), handle.id());
      assertEquals(pinned.id(), handle.metadata().datasetId());
      assertEquals(before, handle.find(CONTRACT, MarketFrame.M1, START, END).toList());

      // Only a fresh run resolves the successor — the pointer moved, the old run did not follow.
      try (SnapshotHandle fresh = repository(revocations).openCurrent(profile)) {
        assertEquals(successor.id(), fresh.id());
        assertEquals(successor.id(), fresh.metadata().datasetId());
      }

      // Revoking the pinned generation aborts the run immediately — never switching to the
      // successor, which stays readable and does not move the pointer.
      pinnedRevoked.set(true);
      SnapshotException denied =
          assertThrows(
              SnapshotException.class,
              () -> handle.find(CONTRACT, MarketFrame.M1, START, END).toList());
      expectCategory(denied, "DATA_ACCESS_DENIED");
      assertThrows(SnapshotException.class, handle::metadata);
      try (SnapshotHandle unaffected = repository(revocations).openCurrent(profile)) {
        assertEquals(successor.id(), unaffected.id());
      }
      assertEquals(successor.id().value(), current(profile));
    }
  }

  /**
   * R13 (AC-M1PUB-012 / EX-M1PUB-07, seam-level): a revocation landing while a candidate's
   * publication is pending denies the publish before any mutation — the candidate stays STAGED with
   * zero evidence and the pointer does not move; a revocation after publication denies access to
   * the landed generation with the pointer still intact. Full enforcement is EP-M1PUB-02.
   */
  @Test
  void revocationDuringPublicationDeniesAndStops() throws Exception {
    Path acquisitionRoot = base.resolve("acquisition-revocation");
    Prepared pinned = prepared(acquisitionRoot, "revocation-pinned");
    Prepared candidate = prepared(acquisitionRoot, "revocation-candidate");
    String profile = "tp-m1-fault-revocation";
    Set<DatasetId> revoked = new HashSet<>();
    RevocationGate gate =
        datasetId -> {
          if (revoked.contains(datasetId)) {
            throw new DataAccessDeniedException(Reason.REVOKED);
          }
        };
    TimescaleSnapshotPublisher publisher =
        publisher(
            acquisitionRoot,
            plans(pinned, candidate),
            new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, now) -> Optional.empty(), gate),
            () -> {},
            () -> {},
            () -> {});
    assertEquals(pinned.id(), publisher.publish(profile, pinned.staged(), pinned.evidence()));
    String pinnedDigest = contentDigest(pinned.id().value());

    // The revocation lands while the candidate's publication is pending: denied before any
    // transaction, nothing published, pointer does not move.
    revoked.add(candidate.id());
    SnapshotException denied =
        assertThrows(
            SnapshotException.class,
            () -> publisher.publish(profile, candidate.staged(), candidate.evidence()));
    expectCategory(denied, "DATA_ACCESS_DENIED");
    assertEquals("STAGED", state(candidate.id().value()));
    assertEquals(0, count("dataset_snapshot_evidence", candidate.id().value()));
    assertEquals(pinned.id().value(), current(profile));

    // The revocation after publication denies access to the landed generation; the pointer and
    // the landed evidence still do not move.
    revoked.add(pinned.id());
    SnapshotException deniedAgain =
        assertThrows(
            SnapshotException.class,
            () -> publisher.publish(profile, pinned.staged(), pinned.evidence()));
    expectCategory(deniedAgain, "DATA_ACCESS_DENIED");
    assertEquals("PUBLISHED", state(pinned.id().value()));
    assertEquals(pinnedDigest, contentDigest(pinned.id().value()));
    assertEquals(1, count("dataset_snapshot_evidence", pinned.id().value()));
    assertEquals(pinned.id().value(), current(profile));
    assertEquals(1, pointerCount(profile));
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
      Path acquisitionRoot,
      Map<DatasetId, AcquisitionPlan> plans,
      Runnable beforeCommit,
      Runnable afterCommit,
      Runnable beforeInspection) {
    return publisher(
        acquisitionRoot, plans, syntheticGate(), beforeCommit, afterCommit, beforeInspection);
  }

  private TimescaleSnapshotPublisher publisher(
      Path acquisitionRoot,
      Map<DatasetId, AcquisitionPlan> plans,
      DataAccessGate gate,
      Runnable beforeCommit,
      Runnable afterCommit,
      Runnable beforeInspection) {
    return new TimescaleSnapshotPublisher(
        DATABASE.writerSource(),
        new DatabaseReadiness(DATABASE.writerSource(), WRITER),
        new SnapshotAccess(
            datasetId ->
                new AccessScope(
                    Operation.STORE, datasetId.value(), SOURCE, ACCOUNT, datasetId.value(), null),
            gate,
            Clock.fixed(NOW, ZoneOffset.UTC)),
        plans::get,
        new D4LineageVerifier(acquisitionRoot),
        rightsLookup(),
        Clock.fixed(NOW, ZoneOffset.UTC),
        beforeCommit,
        afterCommit,
        beforeInspection);
  }

  private SnapshotAccess readerAccess() {
    return new SnapshotAccess(
        id -> new AccessScope(Operation.REPLAY, id.value(), SOURCE, ACCOUNT, id.value(), null),
        profile ->
            new AccessScope(
                Operation.REPLAY,
                profile,
                SOURCE,
                ACCOUNT,
                null,
                new PlannedRange(START.minusSeconds(86400), END.plusSeconds(86400))),
        syntheticGate(),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private TimescaleSnapshotRepository repository(RevocationGate revocations) {
    return new TimescaleSnapshotRepository(DATABASE.readerSource(), readerAccess(), revocations);
  }

  private long count(String table, String id) throws SQLException {
    return DATABASE.queryLong(
        "SELECT count(*) FROM market_data." + table + " WHERE dataset_id = '" + id + "'");
  }

  private long pointerCount(String profile) throws SQLException {
    return DATABASE.queryLong(
        "SELECT count(*) FROM market_data.dataset_current WHERE profile_id = '" + profile + "'");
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

  private String contentDigest(String id) throws SQLException {
    return singleString(
        "SELECT content_digest FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
            + id
            + "'");
  }

  private static SnapshotException expectCategory(RuntimeException error, String category) {
    SnapshotException failure =
        org.junit.jupiter.api.Assertions.assertInstanceOf(SnapshotException.class, error);
    assertEquals(category, failure.category(), failure.getMessage());
    assertFalse(failure.getMessage().contains(SENTINEL), failure.getMessage());
    return failure;
  }
}
