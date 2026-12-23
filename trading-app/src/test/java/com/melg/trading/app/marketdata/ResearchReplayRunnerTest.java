package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.replay.ResearchAnalysis.Rule;
import com.melg.trading.backtesting.PinnedSnapshotReplay;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.core.marketdata.StrictEligibility;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

class ResearchReplayRunnerTest {
  private static final String PROFILE = "profile";
  private static final Instant T1430 = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant T1431 = Instant.parse("2026-12-18T14:31:00Z");
  private static final Instant T1436 = Instant.parse("2026-12-18T14:36:00Z");
  private static final DatasetId CSV_ID = new DatasetId("csv");
  private static final DatasetId DB_ID = new DatasetId("db");

  private static SnapshotMetadata metadata() {
    Key key = new Key("ESZ6", MarketFrame.M1, T1430);
    BucketSummary summary =
        new BucketSummary(
            key,
            "ES",
            T1430,
            T1431,
            T1431,
            LocalDate.parse("2026-12-18"),
            LocalDate.parse("2026-12-14"),
            false,
            false,
            true,
            new CoverageAssessment(1, 1, 0, 0, 0, 0L),
            Quality.COMPLETE);
    return new SnapshotMetadata(
        PROFILE,
        CSV_ID,
        "source",
        "2026.12",
        null,
        "rights",
        "source",
        "account",
        Instant.parse("2026-12-01T00:00:00Z"),
        Instant.parse("2027-01-01T00:00:00Z"),
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        "digest",
        new CoverageAssessment(1, 1, 0, 0, 0, 0L),
        List.of(),
        List.of(),
        List.of(),
        List.of(summary),
        List.of(),
        List.of());
  }

  private static SnapshotBar bar() {
    Key key = new Key("ESZ6", MarketFrame.M1, T1430);
    BucketBar bucket =
        new BucketBar(
            key,
            T1431,
            new BigDecimal("100"),
            new BigDecimal("101"),
            new BigDecimal("99"),
            new BigDecimal("100"),
            1,
            null,
            null);
    return new SnapshotBar(
        bucket,
        LocalDate.parse("2026-12-18"),
        LocalDate.parse("2026-12-14"),
        new CoverageAssessment(1, 1, 0, 0, 0, 0L),
        Quality.COMPLETE,
        new StrictEligibility(key, "ES", true, "ACTIVE_CONTRACT", "ref"));
  }

  private static final class FaultHandle implements SnapshotHandle {
    final DatasetId id;
    final SnapshotMetadata metadata;
    final boolean failTraversal;
    final AtomicInteger finds = new AtomicInteger();
    boolean closed;
    boolean streamClosed;

    FaultHandle(DatasetId id, boolean failTraversal) {
      this.id = id;
      this.metadata = ResearchReplayRunnerTest.metadata();
      this.failTraversal = failTraversal;
    }

    @Override
    public DatasetId id() {
      return id;
    }

    @Override
    public SnapshotMetadata metadata() {
      return metadata;
    }

    @Override
    public Stream<SnapshotBar> find(
        String contractId, MarketFrame frame, Instant startInclusive, Instant endExclusive) {
      finds.incrementAndGet();
      if (!failTraversal) {
        return Stream.of(bar());
      }
      return Stream.<SnapshotBar>of(bar())
          .onClose(() -> streamClosed = true)
          .map(value -> {
            throw new IllegalStateException("traversal failed");
          });
    }

    @Override
    public void close() {
      closed = true;
    }
  }

  private static SnapshotRepository repository(DatasetId id, FaultHandle handle) {
    return new SnapshotRepository() {
      @Override
      public SnapshotHandle openCurrent(String profileId) {
        return handle;
      }

      @Override
      public SnapshotHandle open(DatasetId ignored) {
        assertEquals(id, ignored);
        return handle;
      }
    };
  }

  private static ResearchReplayRunner.Request request(ResearchReplayRunner.Store store) {
    return new ResearchReplayRunner.Request(
        store,
        new ResearchReplayRunner.Explicit(store == ResearchReplayRunner.Store.CSV ? CSV_ID : DB_ID),
        new ReplayRange(T1430, T1436),
        T1430,
        Map.of(MarketFrame.M1, new Rule(0, 1)));
  }

  private static final class RecordingInspector implements ResearchReplayRunner.Inspector {
    @Override
    public void onRoll(RollDecision roll) {}

    @Override
    public void onSnapshot(ResearchSnapshot group) {}
  }

  @Test
  void deniedWarmupDoesNotReadRows() {
    FaultHandle handle = new FaultHandle(CSV_ID, false);
    ResearchReplayRunner runner =
        new ResearchReplayRunner(
            Map.of(ResearchReplayRunner.Store.CSV, () -> repository(CSV_ID, handle)),
            (store, id) -> new PlannedRange(T1431, T1436),
            new PinnedSnapshotReplay());

    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () -> runner.run(request(ResearchReplayRunner.Store.CSV), new RecordingInspector()));

    assertEquals("DATA_ACCESS_DENIED", failure.category());
    assertEquals(0, handle.finds.get());
    assertTrue(handle.closed);
  }

  @Test
  void expiredGrantAtExclusiveBoundaryDeniesBeforeDatabaseRead() {
    Instant expiresAt = T1436.plusSeconds(1);
    AtomicInteger connections = new AtomicInteger();
    PGSimpleDataSource source =
        new PGSimpleDataSource() {
          @Override
          public Connection getConnection() throws SQLException {
            connections.incrementAndGet();
            throw new SQLException("protected connection must not be opened");
          }
        };
    EntitlementEvidence evidence =
        new EntitlementEvidence(
            "approval",
            "synthetic-account",
            "synthetic-source",
            Set.of(AccessScope.Operation.REPLAY),
            Set.of(DB_ID.value()),
            null,
            T1430.minusSeconds(60),
            expiresAt,
            true);
    SnapshotAccess access =
        new SnapshotAccess(
            id ->
                new AccessScope(
                    AccessScope.Operation.REPLAY,
                    id.value(),
                    "synthetic-source",
                    "synthetic-account",
                    id.value(),
                    null),
            new EntitlementGate(ignored -> Origin.LICENSED, (scope, now) -> Optional.of(evidence)),
            Clock.fixed(expiresAt, ZoneOffset.UTC));
    ResearchReplayRunner runner =
        new ResearchReplayRunner(
            Map.of(
                ResearchReplayRunner.Store.TIMESCALEDB,
                () -> new TimescaleSnapshotRepository(source, access)),
            (store, id) -> new PlannedRange(T1430, T1436),
            new PinnedSnapshotReplay());

    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                runner.run(
                    request(ResearchReplayRunner.Store.TIMESCALEDB), new RecordingInspector()));

    assertEquals("DATA_ACCESS_DENIED", failure.category());
    assertEquals(0, connections.get());
  }

  @Test
  void traversalFaultClosesRun() {
    FaultHandle handle = new FaultHandle(CSV_ID, true);
    ResearchReplayRunner runner =
        new ResearchReplayRunner(
            Map.of(ResearchReplayRunner.Store.CSV, () -> repository(CSV_ID, handle)),
            (store, id) -> new PlannedRange(T1430, T1436),
            new PinnedSnapshotReplay());

    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () -> runner.run(request(ResearchReplayRunner.Store.CSV), new RecordingInspector()));

    assertEquals("MD_SNAPSHOT_UNAVAILABLE", failure.category());
    assertEquals(1, handle.finds.get());
    assertTrue(handle.streamClosed);
    assertTrue(handle.closed);
  }

  @Test
  void chosenStoreNeverFallsBack() {
    AtomicInteger dbCalls = new AtomicInteger();
    ResearchReplayRunner csvRunner =
        new ResearchReplayRunner(
            Map.of(
                ResearchReplayRunner.Store.CSV,
                () -> {
                  throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "csv failed");
                },
                ResearchReplayRunner.Store.TIMESCALEDB,
                () -> {
                  dbCalls.incrementAndGet();
                  throw new AssertionError("DB store must not be opened");
                }),
            (store, id) -> new PlannedRange(T1430, T1436),
            new PinnedSnapshotReplay());
    assertThrows(
        SnapshotException.class,
        () -> csvRunner.run(request(ResearchReplayRunner.Store.CSV), new RecordingInspector()));
    assertEquals(0, dbCalls.get());

    AtomicInteger csvCalls = new AtomicInteger();
    ResearchReplayRunner dbRunner =
        new ResearchReplayRunner(
            Map.of(
                ResearchReplayRunner.Store.CSV,
                () -> {
                  csvCalls.incrementAndGet();
                  throw new AssertionError("CSV store must not be opened");
                },
                ResearchReplayRunner.Store.TIMESCALEDB,
                () -> {
                  throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "db failed");
                }),
            (store, id) -> new PlannedRange(T1430, T1436),
            new PinnedSnapshotReplay());
    assertThrows(
        SnapshotException.class,
        () ->
            dbRunner.run(
                request(ResearchReplayRunner.Store.TIMESCALEDB), new RecordingInspector()));
    assertEquals(0, csvCalls.get());
  }

  @Test
  void requestKeepsFrozenRuleMap() {
    Map<MarketFrame, Rule> rules = new HashMap<>();
    rules.put(MarketFrame.M1, new Rule(0, 1));
    ResearchReplayRunner.Request request =
        new ResearchReplayRunner.Request(
            ResearchReplayRunner.Store.CSV,
            new ResearchReplayRunner.Current(PROFILE),
            new ReplayRange(T1430, T1436),
            T1430,
            rules);
    assertFalse(request.rules().isEmpty());
    assertEquals(1, request.rules().size());
    assertThrows(UnsupportedOperationException.class, () -> request.rules().clear());
  }
}
