package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Kind;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Status;
import com.melg.trading.app.marketdata.ColdBenchmarkRunner.ExecutionOutcome;
import com.melg.trading.app.marketdata.ColdBenchmarkRunner.Request;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.PublicationEvidence.Rights;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.AcquisitionPlanner;
import com.melg.trading.marketdata.acquisition.AcquisitionRunner;
import com.melg.trading.marketdata.acquisition.D4LineageVerifier;
import com.melg.trading.marketdata.acquisition.RawPageArchive;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ColdBenchmarkPipelineTest {
  private static final String PROFILE = "cold-drill";
  private static final String SOURCE = "local-stub";
  private static final String ACCOUNT = "synthetic-account";
  private static final String APPROVAL = "synthetic-approval";
  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();
  private static TimeZone previousTimeZone;
  @TempDir Path root;

  @BeforeAll
  static void start() throws Exception {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE.start();
  }

  @AfterAll
  static void stop() {
    DATABASE.stop();
    TimeZone.setDefault(previousTimeZone);
  }

  @Test
  void stubDiscoveryThroughConfirmedPublication() throws Exception {
    var time = new ColdSyntheticProvider.Time();
    var provider = new ColdSyntheticProvider(root.resolve("pacing"), time);
    var calls = new AtomicInteger();
    var gate = new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, at) -> Optional.empty());
    var scope =
        new AccessScope(
            AccessScope.Operation.ACQUIRE,
            PROFILE,
            SOURCE,
            ACCOUNT,
            null,
            new AccessScope.PlannedRange(
                ColdSyntheticProvider.range(ColdSyntheticProvider.FIRST).startInclusive(),
                ColdSyntheticProvider.END));
    var result =
        new ColdBenchmarkRunner(
                time,
                time::nanoTime,
                gate,
                gate,
                (authorization, attemptStarts) -> false,
                (authorization, dataset) -> confirmedCommit(dataset))
            .run(
                new Request(
                    Kind.SYNTHETIC,
                    scope,
                    deadline -> {
                      calls.incrementAndGet();
                      return assertDoesNotThrow(() -> execute(provider, time, deadline));
                    }));
    assertEquals(1, calls.get());
    assertEquals(Status.PASSED, result.status(), result::toString);
    assertEquals(32, result.coverage().size());
    assertEquals(9, result.attempts());
    assertEquals("committed", result.checkpointDisposition());
    assertFalse(result.licensedAccepted());
    try (var reader = DATABASE.readerSource().getConnection()) {
      assertEquals(
          result.committedDatasetId(),
          new ControlledSnapshotSql().currentSnapshotId(reader, PROFILE));
    }
  }

  private ExecutionOutcome execute(ColdSyntheticProvider provider, Clock clock, Instant deadline) {
    var gate = new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, at) -> Optional.empty());
    var plan =
        new AcquisitionPlanner(
                gate, clock, deadline, SOURCE, ACCOUNT, "rights-ref-1", plannerCalendar())
            .freeze(ColdSyntheticProvider.AS_OF, Duration.ofDays(4), provider);
    var id = new DatasetId(UUID.randomUUID().toString());
    var writer = DATABASE.writerSource();
    var readiness = new DatabaseReadiness(writer, D4DatabaseFixture.WRITER);
    var ingest =
        new AcquisitionRunner(
            gate,
            provider,
            new RawPageArchive(root),
            new AcquisitionCheckpoint(root),
            frozen -> new TimescaleM1Stager(frozen, writer, gate, readiness),
            root,
            deadline,
            clock);
    var access =
        new SnapshotAccess(
            dataset ->
                new AccessScope(
                    AccessScope.Operation.STORE,
                    dataset.value(),
                    SOURCE,
                    ACCOUNT,
                    dataset.value(),
                    null),
            gate,
            clock);
    try {
      var collected = ingest.collect(plan, id);
      assertEquals(AcquisitionLifecycle.STAGED, collected.state(), collected::toString);
      var committed = publish(plan, collected.staging().staged(), access, readiness, clock);
      try (var reader = DATABASE.readerSource().getConnection();
          var evidence = DATABASE.migratorSource().getConnection()) {
        assertEquals(
            committed.value(), new ControlledSnapshotSql().currentSnapshotId(reader, PROFILE));
        var attempts = provider.attempts();
        Instant from = ColdSyntheticProvider.range(ColdSyntheticProvider.FIRST).startInclusive();
        return new ExecutionOutcome(
            attempts,
            ColdCoverageEvidence.read(evidence, committed, from),
            committed.value(),
            "committed");
      }
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    } catch (SQLException exception) {
      throw new AssertionError(exception);
    }
  }

  private static YamlExchangeCalendar plannerCalendar() {
    return new YamlExchangeCalendar(
        "CME",
        "cold-calendar",
        ColdSyntheticProvider.NY,
        Set.of(),
        List.of(
            calendarSession(ColdSyntheticProvider.WARMUP),
            calendarSession(ColdSyntheticProvider.WARMUP.minusMonths(2)),
            calendarSession(ColdSyntheticProvider.FIRST),
            calendarSession(ColdSyntheticProvider.FIRST.plusWeeks(5)),
            calendarSession(ColdSyntheticProvider.LAST)));
  }

  private static CalendarSession calendarSession(LocalDate tradingDay) {
    var range = ColdSyntheticProvider.range(tradingDay);
    return new CalendarSession(
        tradingDay, List.of(new TradingInterval(range.startInclusive(), range.endExclusive())));
  }

  private DatasetId publish(
      AcquisitionPlan plan,
      StagedDataset staged,
      SnapshotAccess access,
      DatabaseReadiness readiness,
      Clock clock)
      throws SQLException {
    var writer = DATABASE.writerSource();
    var calendars = ColdSyntheticProvider.calendars();
    var id = staged.id();
    var policy =
        new RollPolicy(
            "cold-roll",
            "b".repeat(64),
            1,
            plan.candidates().stream()
                .map(candidate ->
                    new Candidate(
                        candidate.root(),
                        candidate.contractId(),
                        candidate.expiry(),
                        plan.actualCoverage(),
                        ColdSyntheticProvider.END.plus(Duration.ofDays(10)),
                        "synthetic-cutoff",
                        candidate.root().equals("GC")
                            ? CutoffKind.FIRST_NOTICE_OR_DELIVERY
                            : CutoffKind.OTHER_APPROVED))
                .toList());
    String parity =
        new TimescaleAggregatePreparation(writer, readiness, access)
            .prepare(staged, calendars, Map.of(), plan.windowEnd());
    String roll = new TimescaleRollPreparation(writer, readiness, access).prepare(staged, policy);
    String calendar =
        calendars.stream()
            .sorted(Comparator.comparing(CalendarDefinition::root))
            .map(item ->
                item.root() + "|" + item.version() + "|" + item.digest() + "|" + item.zone())
            .collect(Collectors.joining("\n"));
    var lineage = new D4LineageVerifier(root);
    try (var connection = writer.getConnection()) {
      var aggregate =
          new ControlledAggregateSql().attestation(connection, id.value()).orElseThrow();
      var projection = new ControlledRollSql().attestation(connection, id.value()).orElseThrow();
      var evidence =
          new PublicationEvidence(
              APPROVAL,
              lineage.verify(plan, staged),
              plan.scheduleVersion(),
              plan.scheduleHash(),
              PublicationPayloads.calendarDigest(calendar),
              aggregate.mappingDigest(),
              parity,
              policy.digest(),
              roll,
              projection.projectionDigest());
      var rights =
          new Rights(
              APPROVAL, SOURCE, ACCOUNT, plan.windowStart(), Instant.parse("2027-12-31T00:00:00Z"));
      return new TimescaleSnapshotPublisher(
              writer,
              readiness,
              access,
              dataset -> plan,
              lineage,
              reference -> Optional.of(rights),
              clock)
          .publish(PROFILE, staged, evidence);
    }
  }

  private static boolean confirmedCommit(DatasetId dataset) {
    try (var reader = DATABASE.readerSource().getConnection()) {
      return dataset.value().equals(new ControlledSnapshotSql().currentSnapshotId(reader, PROFILE));
    } catch (SQLException exception) {
      return false;
    }
  }
}
