package com.melg.trading.app.marketdata;

import static com.melg.trading.app.marketdata.D5SyntheticSnapshots.ACCOUNT;
import static com.melg.trading.app.marketdata.D5SyntheticSnapshots.END;
import static com.melg.trading.app.marketdata.D5SyntheticSnapshots.ES_Z;
import static com.melg.trading.app.marketdata.D5SyntheticSnapshots.NOW;
import static com.melg.trading.app.marketdata.D5SyntheticSnapshots.SOURCE;
import static com.melg.trading.app.marketdata.D5SyntheticSnapshots.START;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.replay.ResearchAnalysis.Rule;
import com.melg.trading.app.marketdata.ResearchReplayRunner.Explicit;
import com.melg.trading.app.marketdata.ResearchReplayRunner.Inspector;
import com.melg.trading.app.marketdata.ResearchReplayRunner.Request;
import com.melg.trading.app.marketdata.ResearchReplayRunner.Store;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RevocationScope;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class RevocationAccessTest {
  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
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
  void suspensionStopsBufferedReplayAndNewReads() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "revocable-replay");
    var coordinator =
        new RevocationCoordinator(CLOCK, (scope, effectiveAt) -> {}, (scope, now) -> {});
    var access = access(fixture, coordinator);
    var database = new TimescaleSnapshotRepository(DATABASE.readerSource(), access, coordinator);
    var csvCalls = new AtomicInteger();
    var host =
        new ResearchHostComposition(
            root,
            access,
            id -> {
              csvCalls.incrementAndGet();
              return fixture.inputs();
            },
            () -> database,
            (store, id) -> fixture.coverage(),
            coordinator);
    var callbacks = new AtomicInteger();
    var authorization = authorization(fixture.dbId());
    var request =
        new Request(
            Store.TIMESCALEDB,
            new Explicit(fixture.dbId()),
            new ReplayRange(START.plusSeconds(60), END),
            START,
            Map.of());
    assertTrue(host.runner().run(request, inspect(() -> {})).trace().events().size() > 1);
    try (var pinned = database.open(fixture.dbId());
        var stream = pinned.find(ES_Z, MarketFrame.M1, START, END)) {
      var rows = stream.iterator();
      assertTrue(rows.hasNext());
      rows.next();
      assertDenied(() ->
          host.runner()
              .run(
                  request,
                  inspect(() -> {
                    callbacks.incrementAndGet();
                    coordinator.suspend(authorization, NOW);
                  })));
      assertEquals(1, callbacks.get());
      assertEquals(0, csvCalls.get());
      assertDenied(rows::hasNext);
      assertDenied(pinned::metadata);
      assertDenied(() -> pinned.find(ES_Z, MarketFrame.M1, START, END));
      assertDenied(() -> database.open(fixture.dbId()));
      assertDenied(() -> database.openCurrent(fixture.profile()));
    }
  }

  @Test
  void suspensionInvalidatesOpenCsvRangeAndMetadata() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "revocable-csv");
    var coordinator =
        new RevocationCoordinator(CLOCK, (scope, effectiveAt) -> {}, (scope, now) -> {});
    var access = access(fixture, coordinator);
    var csv =
        new CanonicalCsvSnapshotRepository(
            root,
            access::requireProfile,
            id -> {
              access.requireDataset(Operation.REPLAY, id);
              return fixture.inputs();
            },
            coordinator);
    try (var pinned = csv.open(fixture.csvId());
        var stream = pinned.find(ES_Z, MarketFrame.M1, START, END)) {
      coordinator.suspend(authorization(fixture.csvId()), NOW);
      assertDenied(stream::count);
      assertDenied(pinned::metadata);
      assertDenied(() -> pinned.find(ES_Z, MarketFrame.M1, START, END));
      assertDenied(() -> csv.openCurrent(fixture.profile()));
    }
  }

  @Test
  void csvHostCompositionReplaysCsvAndDeniesAfterSuspension() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "revocable-csv-host");
    var coordinator =
        new RevocationCoordinator(CLOCK, (scope, effectiveAt) -> {}, (scope, now) -> {});
    var access = access(fixture, coordinator);
    var database = new TimescaleSnapshotRepository(DATABASE.readerSource(), access, coordinator);
    var csvCalls = new AtomicInteger();
    var host =
        new ResearchHostComposition(
            root,
            access,
            id -> {
              csvCalls.incrementAndGet();
              return fixture.inputs();
            },
            () -> database,
            (store, id) -> fixture.coverage(),
            coordinator);
    var request =
        new Request(
            Store.CSV,
            new Explicit(fixture.csvId()),
            new ReplayRange(START.plusSeconds(60), END),
            START,
            Map.of());
    assertTrue(host.runner().run(request, inspect(() -> {})).trace().events().size() > 1);
    assertEquals(1, csvCalls.get());
    coordinator.suspend(authorization(fixture.csvId()), NOW);
    assertDenied(() -> host.runner().run(request, inspect(() -> {})));
    assertEquals(1, csvCalls.get());
  }

  @Test
  void suspensionDuringSnapshotStopsBeforeStrictDelivery() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "revocable-strict");
    var coordinator =
        new RevocationCoordinator(CLOCK, (scope, effectiveAt) -> {}, (scope, now) -> {});
    var access = access(fixture, coordinator);
    var database = new TimescaleSnapshotRepository(DATABASE.readerSource(), access, coordinator);
    var host =
        new ResearchHostComposition(
            root,
            access,
            id -> fixture.inputs(),
            () -> database,
            (store, id) -> fixture.coverage(),
            coordinator);
    var strictCalls = new AtomicInteger();
    var snapshotCallbacks = new AtomicInteger();
    var request =
        new Request(
            Store.TIMESCALEDB,
            new Explicit(fixture.dbId()),
            new ReplayRange(START.plusSeconds(60), END),
            START,
            Map.of(MarketFrame.M1, new Rule(1, 1)));
    assertDenied(() ->
        host.runner()
            .run(
                request,
                new Inspector() {
                  @Override
                  public void onRoll(RollDecision roll) {}

                  @Override
                  public void onSnapshot(ResearchSnapshot group) {
                    snapshotCallbacks.incrementAndGet();
                    coordinator.suspend(authorization(fixture.dbId()), NOW);
                  }

                  @Override
                  public void onStrict(Instant asOf) {
                    strictCalls.incrementAndGet();
                  }
                }));
    assertTrue(snapshotCallbacks.get() > 0);
    assertEquals(0, strictCalls.get());
  }

  @Test
  void durableRevocationDeniesFreshHostReplayAndReads() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "durable-revocation");
    var databaseAccess = new DatabaseRevocationAccess(DATABASE.writerSource());
    databaseAccess.suspend(new RevocationScope(fixture.dbId()), Instant.EPOCH);
    var coordinator =
        new RevocationCoordinator(
            CLOCK, (scope, effectiveAt) -> {}, (scope, now) -> {}, databaseAccess);
    var access = access(fixture, coordinator);
    var database = new TimescaleSnapshotRepository(DATABASE.readerSource(), access, coordinator);
    var host =
        new ResearchHostComposition(
            root,
            access,
            id -> fixture.inputs(),
            () -> database,
            (store, id) -> fixture.coverage(),
            coordinator);
    var request =
        new Request(
            Store.TIMESCALEDB,
            new Explicit(fixture.dbId()),
            new ReplayRange(START.plusSeconds(60), END),
            START,
            Map.of());
    assertDenied(() -> host.runner().run(request, inspect(() -> {})));
    assertDenied(() -> database.open(fixture.dbId()));
  }

  private static AccessScope authorization(DatasetId id) {
    return new AccessScope(Operation.REPLAY, "replay", SOURCE, ACCOUNT, id.value(), null);
  }

  private static SnapshotAccess access(D5SyntheticSnapshots fixture, RevocationCoordinator gate) {
    return new SnapshotAccess(
        id ->
            new AccessScope(
                Operation.REPLAY,
                "credential-sentinel /private/path-sentinel row-value-sentinel",
                SOURCE,
                ACCOUNT,
                id.value(),
                null),
        profile ->
            new AccessScope(Operation.REPLAY, profile, SOURCE, ACCOUNT, null, fixture.coverage()),
        new EntitlementGate(
            scope -> Origin.SYNTHETIC,
            (scope, now) -> {
              throw new AssertionError("unexpected evidence lookup");
            },
            gate),
        CLOCK);
  }

  private static Inspector inspect(Runnable callback) {
    return new Inspector() {
      @Override
      public void onRoll(RollDecision decision) {
        callback.run();
      }

      @Override
      public void onSnapshot(ResearchSnapshot group) {
        callback.run();
      }
    };
  }

  private static void assertDenied(Executable operation) {
    var denied = assertThrows(SnapshotException.class, operation);
    assertEquals("DATA_ACCESS_DENIED", denied.category());
    assertFalse(denied.getMessage().contains("sentinel"));
    assertNull(denied.getCause());
  }
}
