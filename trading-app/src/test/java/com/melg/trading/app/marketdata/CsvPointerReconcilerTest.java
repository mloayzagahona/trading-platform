package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.PublicationEvidence.Rights;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository;
import com.melg.trading.marketdata.dataset.DerivativeCsvPointer;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class CsvPointerReconcilerTest {
  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static TimeZone previousTimeZone;

  @TempDir Path base;

  @BeforeAll
  static void startDatabase() throws Exception {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE.start();
  }

  @AfterAll
  static void stopDatabase() {
    DATABASE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  @Test
  void committedEvidencePublishesOnlyTheDerivative() throws Exception {
    String profile = profile();
    D5SyntheticSnapshots fixture =
        D5SyntheticSnapshots.create(DATABASE, base.resolve("csv"), profile);
    Files.deleteIfExists(pointerPath(fixture));
    AtomicInteger storeChecks = new AtomicInteger();
    SnapshotRepository db = dbRepository(fixture, Set.of(fixture.dbId()));
    CanonicalCsvSnapshotRepository csv = fixture.csvAdapter();
    CsvPointerReconciler reconciler =
        new CsvPointerReconciler(
            db,
            csv,
            new DerivativeCsvPointer(fixture.csvRoot()),
            (profileId, target) -> {
              storeChecks.incrementAndGet();
              assertEquals(profile, profileId);
              assertEquals(fixture.csvId(), target);
            });

    assertEquals(
        CsvPointerReconciler.Outcome.UPDATED,
        reconciler.reconcile(profile, fixture.dbId(), fixture.dbContentDigest(), fixture.csvId()));
    assertEquals(fixture.csvId(), currentCsvId(fixture));
    assertEquals(fixture.dbId(), currentDbId(db, profile));
    assertEquals(
        CsvPointerReconciler.Outcome.ALREADY_CURRENT,
        reconciler.reconcile(profile, fixture.dbId(), fixture.dbContentDigest(), fixture.csvId()));
    assertEquals(2, storeChecks.get());
    assertTrue(Files.isRegularFile(pointerPath(fixture)));
  }

  @Test
  void staleRetryKeepsNewerBinding() throws Exception {
    String profile = profile();
    Path root = base.resolve("csv");
    D5SyntheticSnapshots fixtureA = D5SyntheticSnapshots.create(DATABASE, root, profile);
    Files.deleteIfExists(pointerPath(fixtureA));
    SnapshotRepository db = dbRepository(fixtureA, Set.of(fixtureA.dbId()));
    CsvPointerReconciler reconcilerA =
        reconciler(db, fixtureA.csvAdapter(), fixtureA.csvRoot(), (profileId, target) -> {});
    assertEquals(
        CsvPointerReconciler.Outcome.UPDATED,
        reconcilerA.reconcile(
            profile, fixtureA.dbId(), fixtureA.dbContentDigest(), fixtureA.csvId()));
    assertEquals(fixtureA.csvId(), currentCsvId(fixtureA));

    D5SyntheticSnapshots fixtureB = D5SyntheticSnapshots.create(DATABASE, root, profile);
    Files.deleteIfExists(pointerPath(fixtureB));
    SnapshotRepository dbBoth = dbRepository(fixtureA, Set.of(fixtureA.dbId(), fixtureB.dbId()));
    CsvPointerReconciler reconcilerB =
        reconciler(dbBoth, fixtureB.csvAdapter(), fixtureB.csvRoot(), (profileId, target) -> {});
    assertEquals(
        CsvPointerReconciler.Outcome.UPDATED,
        reconcilerB.reconcile(
            profile, fixtureB.dbId(), fixtureB.dbContentDigest(), fixtureB.csvId()));
    assertEquals(fixtureB.csvId(), currentCsvId(fixtureB));
    assertEquals(fixtureB.dbId(), currentDbId(dbBoth, profile));

    CsvPointerReconciler retryA =
        reconciler(dbBoth, fixtureA.csvAdapter(), fixtureA.csvRoot(), (profileId, target) -> {});
    SnapshotException conflict =
        assertThrows(
            SnapshotException.class,
            () ->
                retryA.reconcile(
                    profile, fixtureA.dbId(), fixtureA.dbContentDigest(), fixtureA.csvId()));

    assertEquals("MD_PUBLICATION_CONFLICT", conflict.category());
    assertEquals(fixtureB.csvId(), currentCsvId(fixtureB));
    assertEquals(fixtureB.dbId(), currentDbId(dbBoth, profile));
  }

  @Test
  void overlappingReconcilersDoNotPublishOlderBinding() throws Exception {
    String profile = profile();
    Path root = base.resolve("csv");
    D5SyntheticSnapshots fixtureA = D5SyntheticSnapshots.create(DATABASE, root, profile);
    Files.deleteIfExists(pointerPath(fixtureA));
    CountDownLatch aAtStore = new CountDownLatch(1);
    CountDownLatch releaseA = new CountDownLatch(1);
    CsvPointerReconciler reconcilerA =
        reconciler(
            dbRepository(fixtureA, Set.of(fixtureA.dbId())),
            fixtureA.csvAdapter(),
            root,
            (profileId, target) -> {
              aAtStore.countDown();
              try {
                if (!releaseA.await(20, TimeUnit.SECONDS)) {
                  throw new AssertionError("writer A was not released");
                }
              } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError(exception);
              }
            });
    try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
      var writeA =
          workers.submit(() ->
              reconcilerA.reconcile(
                  profile, fixtureA.dbId(), fixtureA.dbContentDigest(), fixtureA.csvId()));
      assertTrue(aAtStore.await(20, TimeUnit.SECONDS));

      D5SyntheticSnapshots fixtureB = D5SyntheticSnapshots.create(DATABASE, root, profile);
      Files.deleteIfExists(pointerPath(fixtureB));
      CountDownLatch bStarted = new CountDownLatch(1);
      CountDownLatch bFinished = new CountDownLatch(1);
      CsvPointerReconciler reconcilerB =
          reconciler(
              dbRepository(fixtureA, Set.of(fixtureA.dbId(), fixtureB.dbId())),
              fixtureB.csvAdapter(),
              root,
              (profileId, target) -> {});
      var writeB =
          workers.submit(() -> {
            bStarted.countDown();
            try {
              return reconcilerB.reconcile(
                  profile, fixtureB.dbId(), fixtureB.dbContentDigest(), fixtureB.csvId());
            } finally {
              bFinished.countDown();
            }
          });
      boolean bCompletedBeforeA;
      try {
        assertTrue(bStarted.await(20, TimeUnit.SECONDS));
        bCompletedBeforeA = bFinished.await(2, TimeUnit.SECONDS);
      } finally {
        releaseA.countDown();
      }
      assertEquals(CsvPointerReconciler.Outcome.UPDATED, writeA.get(20, TimeUnit.SECONDS));
      assertEquals(CsvPointerReconciler.Outcome.UPDATED, writeB.get(20, TimeUnit.SECONDS));
      assertFalse(bCompletedBeforeA);
      assertEquals(fixtureB.csvId(), currentCsvId(fixtureB));
    }
  }

  @Test
  void replayOnlyCannotPublish() throws Exception {
    String profile = profile();
    Path root = base.resolve("csv");
    D5SyntheticSnapshots fixtureA = D5SyntheticSnapshots.create(DATABASE, root, profile);
    Files.deleteIfExists(pointerPath(fixtureA));
    SnapshotRepository dbBoth = dbRepository(fixtureA, Set.of(fixtureA.dbId()));
    CsvPointerReconciler reconcilerA =
        reconciler(dbBoth, fixtureA.csvAdapter(), fixtureA.csvRoot(), (p, t) -> {});
    reconcilerA.reconcile(profile, fixtureA.dbId(), fixtureA.dbContentDigest(), fixtureA.csvId());
    D5SyntheticSnapshots fixtureB = D5SyntheticSnapshots.create(DATABASE, root, profile);
    dbBoth = dbRepository(fixtureA, Set.of(fixtureA.dbId(), fixtureB.dbId()));
    new DerivativeCsvPointer(root).replace(profile, fixtureA.csvId(), fixtureA.csvManifestDigest());
    byte[] pointerBefore = Files.readAllBytes(pointerPath(fixtureA));
    AtomicInteger storeChecks = new AtomicInteger();
    CsvPointerReconciler reconcilerB =
        new CsvPointerReconciler(
            dbBoth,
            fixtureB.csvAdapter(),
            new DerivativeCsvPointer(root),
            (profileId, target) -> {
              storeChecks.incrementAndGet();
              throw new DataAccessDeniedException(Reason.UNCOVERED_SCOPE);
            });

    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                reconcilerB.reconcile(
                    profile, fixtureB.dbId(), fixtureB.dbContentDigest(), fixtureB.csvId()));

    assertEquals("DATA_ACCESS_DENIED", failure.category());
    assertEquals(1, storeChecks.get());
    assertArrayEquals(pointerBefore, Files.readAllBytes(pointerPath(fixtureA)));
    assertEquals(fixtureA.csvId(), currentCsvId(fixtureA));
    assertEquals(fixtureB.dbId(), currentDbId(dbBoth, profile));
  }

  @Test
  void deniedReadsAndWritesLeavePointerAndDatabaseUnchanged() throws Exception {
    String profile = profile();
    D5SyntheticSnapshots fixture =
        D5SyntheticSnapshots.create(DATABASE, base.resolve("csv"), profile);
    Files.deleteIfExists(pointerPath(fixture));
    SnapshotRepository db = dbRepository(fixture, Set.of(fixture.dbId()));
    SnapshotRepository dbAll = dbRepository(fixture, Set.of(fixture.dbId()));

    AtomicInteger profileDenials = new AtomicInteger();
    AtomicInteger datasetDenials = new AtomicInteger();
    SnapshotRepository deniedProfileDb =
        deniedDbRepository(fixture, profileDenials, datasetDenials, false, true);
    assertDeniedBeforePointer(
        new CsvPointerReconciler(
            deniedProfileDb,
            fixture.csvAdapter(),
            new DerivativeCsvPointer(fixture.csvRoot()),
            (profileId, target) -> {}),
        profile,
        fixture,
        pointerPath(fixture));
    assertEquals(1, profileDenials.get());
    assertEquals(0, datasetDenials.get());
    assertEquals(fixture.dbId(), currentDbId(dbAll, profile));

    profileDenials.set(0);
    datasetDenials.set(0);
    SnapshotRepository deniedDatasetDb =
        deniedDbRepository(fixture, profileDenials, datasetDenials, true, false);
    assertDeniedBeforePointer(
        new CsvPointerReconciler(
            deniedDatasetDb,
            fixture.csvAdapter(),
            new DerivativeCsvPointer(fixture.csvRoot()),
            (profileId, target) -> {}),
        profile,
        fixture,
        pointerPath(fixture));
    assertEquals(1, profileDenials.get());
    assertEquals(1, datasetDenials.get());
    assertEquals(fixture.dbId(), currentDbId(dbAll, profile));

    AtomicInteger csvChecks = new AtomicInteger();
    CanonicalCsvSnapshotRepository deniedCsv =
        new CanonicalCsvSnapshotRepository(
            fixture.csvRoot(),
            ignored -> {},
            id -> {
              csvChecks.incrementAndGet();
              throw new DataAccessDeniedException(Reason.UNCOVERED_SCOPE);
            });
    assertDeniedBeforePointer(
        new CsvPointerReconciler(
            db, deniedCsv, new DerivativeCsvPointer(fixture.csvRoot()), (profileId, target) -> {}),
        profile,
        fixture,
        pointerPath(fixture));
    assertEquals(1, csvChecks.get());
    assertEquals(fixture.dbId(), currentDbId(dbAll, profile));

    AtomicInteger storeChecks = new AtomicInteger();
    assertDeniedBeforePointer(
        new CsvPointerReconciler(
            db,
            fixture.csvAdapter(),
            new DerivativeCsvPointer(fixture.csvRoot()),
            (profileId, target) -> {
              storeChecks.incrementAndGet();
              throw new DataAccessDeniedException(Reason.UNCOVERED_SCOPE);
            }),
        profile,
        fixture,
        pointerPath(fixture));
    assertEquals(1, storeChecks.get());
    assertFalse(Files.exists(pointerPath(fixture)));
    assertEquals(fixture.dbId(), currentDbId(dbAll, profile));
  }

  @Test
  void missingCommitOrMismatchedBindingNeverWrites() throws Exception {
    String profile = profile();
    D5SyntheticSnapshots fixture =
        D5SyntheticSnapshots.create(DATABASE, base.resolve("csv"), profile);
    Files.deleteIfExists(pointerPath(fixture));
    SnapshotRepository db = dbRepository(fixture, Set.of(fixture.dbId()));
    DerivativeCsvPointer pointer = new DerivativeCsvPointer(fixture.csvRoot());
    CsvPointerReconciler baseReconciler =
        new CsvPointerReconciler(db, fixture.csvAdapter(), pointer, (p, t) -> {});

    DatasetId missingDb = new DatasetId(UUID.randomUUID().toString());
    expectNoWrite(
        () ->
            baseReconciler.reconcile(
                profile, missingDb, fixture.dbContentDigest(), fixture.csvId()),
        fixture,
        pointerPath(fixture));
    expectNoWrite(
        () -> baseReconciler.reconcile(profile, fixture.dbId(), "wrong-evidence", fixture.csvId()),
        fixture,
        pointerPath(fixture));

    List<MinuteBar> variantRows = new ArrayList<>(fixture.rows());
    MinuteBar first = variantRows.getFirst();
    variantRows.set(
        0,
        new MinuteBar(
            first.contractId(),
            first.timeframe(),
            first.barStart(),
            first.barEnd(),
            first.open(),
            first.high(),
            first.low(),
            first.close(),
            first.volume() + 1,
            first.dollarVolume(),
            first.tradeCount(),
            first.sourceBarCount(),
            first.expectedTradingMinutes(),
            first.observedMinutes(),
            first.verifiedNoTradeMinutes(),
            first.quality(),
            first.source()));
    DatasetId changedM1 = fixture.addCsvTarget(variantRows);
    CanonicalCsvSnapshotRepository changedM1Csv =
        customCsvRepository(fixture, changedM1, fixture.inputs());
    expectNoWrite(
        () ->
            new CsvPointerReconciler(db, changedM1Csv, pointer, (p, t) -> {})
                .reconcile(profile, fixture.dbId(), fixture.dbContentDigest(), changedM1),
        fixture,
        pointerPath(fixture));

    Path manifestPath =
        fixture
            .csvRoot()
            .resolve("snapshots")
            .resolve(fixture.csvId().value())
            .resolve("snapshot.json");
    byte[] original = Files.readAllBytes(manifestPath);
    try {
      rewriteManifest(manifestPath, Map.of("policyDigest", "d".repeat(64)));
      RollPolicy policy = fixture.policy();
      CanonicalCsvSnapshotRepository.Inputs policyInputs =
          new CanonicalCsvSnapshotRepository.Inputs(
              fixture.profile(),
              fixture.metadata(),
              fixture.calendars(),
              new RollPolicy(
                  policy.version(), "d".repeat(64), policy.warmupSessions(), policy.candidates()),
              fixture.closedThrough(),
              fixture.coverage(),
              fixture.rights());
      expectNoWrite(
          () ->
              new CsvPointerReconciler(
                      db,
                      customCsvRepository(fixture, fixture.csvId(), policyInputs),
                      pointer,
                      (p, t) -> {})
                  .reconcile(profile, fixture.dbId(), fixture.dbContentDigest(), fixture.csvId()),
          fixture,
          pointerPath(fixture));
      Files.write(manifestPath, original);

      CalendarDefinition originalCalendar = fixture.calendars().getFirst();
      CalendarDefinition changedCalendar =
          new CalendarDefinition(
              originalCalendar.root(),
              originalCalendar.version() + "-changed",
              CalendarDefinition.computeDigest(
                  originalCalendar.root(),
                  originalCalendar.version() + "-changed",
                  originalCalendar.zone(),
                  originalCalendar.days()),
              originalCalendar.zone(),
              originalCalendar.days());
      Map<String, Object> calendarOverride = new LinkedHashMap<>();
      calendarOverride.put(changedCalendar.root(), changedCalendar.digest());
      rewriteManifest(manifestPath, Map.of("calendars", calendarOverride));
      List<CalendarDefinition> calendars = new ArrayList<>();
      for (CalendarDefinition calendar : fixture.calendars()) {
        calendars.add(calendar.root().equals(originalCalendar.root()) ? changedCalendar : calendar);
      }
      CanonicalCsvSnapshotRepository.Inputs calendarInputs =
          new CanonicalCsvSnapshotRepository.Inputs(
              fixture.profile(),
              fixture.metadata(),
              calendars,
              fixture.policy(),
              fixture.closedThrough(),
              fixture.coverage(),
              fixture.rights());
      expectNoWrite(
          () ->
              new CsvPointerReconciler(
                      db,
                      customCsvRepository(fixture, fixture.csvId(), calendarInputs),
                      pointer,
                      (p, t) -> {})
                  .reconcile(profile, fixture.dbId(), fixture.dbContentDigest(), fixture.csvId()),
          fixture,
          pointerPath(fixture));
      Files.write(manifestPath, original);

      rewriteManifest(manifestPath, Map.of("rightsReference", "other-rights"));
      Rights rights = fixture.rights();
      Rights changedRights =
          new Rights(
              "other-rights",
              rights.source(),
              rights.account(),
              rights.validFrom(),
              rights.validUntil());
      CanonicalCsvSnapshotRepository.Inputs rightsInputs =
          new CanonicalCsvSnapshotRepository.Inputs(
              fixture.profile(),
              fixture.metadata(),
              fixture.calendars(),
              fixture.policy(),
              fixture.closedThrough(),
              fixture.coverage(),
              changedRights);
      expectNoWrite(
          () ->
              new CsvPointerReconciler(
                      db,
                      customCsvRepository(fixture, fixture.csvId(), rightsInputs),
                      pointer,
                      (p, t) -> {})
                  .reconcile(profile, fixture.dbId(), fixture.dbContentDigest(), fixture.csvId()),
          fixture,
          pointerPath(fixture));
    } finally {
      Files.write(manifestPath, original);
    }
    assertFalse(Files.exists(pointerPath(fixture)));
    assertDoesNotThrowVerifiedTarget(fixture);
  }

  private static void assertDoesNotThrowVerifiedTarget(D5SyntheticSnapshots fixture) {
    try (var ignored = fixture.csvAdapter().openVerified(fixture.csvId())) {
      // Restored manifest remains a valid target after no-write checks.
    }
  }

  private static void assertDeniedBeforePointer(
      CsvPointerReconciler reconciler,
      String profile,
      D5SyntheticSnapshots fixture,
      Path pointerPath) {
    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () ->
                reconciler.reconcile(
                    profile, fixture.dbId(), fixture.dbContentDigest(), fixture.csvId()));
    assertEquals("DATA_ACCESS_DENIED", failure.category());
    assertFalse(Files.exists(pointerPath));
  }

  private static void expectNoWrite(
      Supplier<CsvPointerReconciler.Outcome> action,
      D5SyntheticSnapshots fixture,
      Path pointerPath) {
    SnapshotException failure = assertThrows(SnapshotException.class, action::get);
    assertEquals("MD_PUBLICATION_CONFLICT", failure.category());
    assertFalse(Files.exists(pointerPath));
  }

  private static String profile() {
    return "reconcile-" + UUID.randomUUID();
  }

  private static Path pointerPath(D5SyntheticSnapshots fixture) {
    return fixture.csvRoot().resolve("profiles").resolve(fixture.profile()).resolve("current.json");
  }

  private static DatasetId currentCsvId(D5SyntheticSnapshots fixture) throws Exception {
    Map<?, ?> pointer = JSON.readValue(Files.readAllBytes(pointerPath(fixture)), Map.class);
    return new DatasetId(String.valueOf(pointer.get("datasetId")));
  }

  private static DatasetId currentDbId(SnapshotRepository db, String profile) {
    try (SnapshotHandle handle = db.openCurrent(profile)) {
      return handle.id();
    }
  }

  private static CsvPointerReconciler reconciler(
      SnapshotRepository db,
      CanonicalCsvSnapshotRepository csv,
      Path root,
      CsvPointerReconciler.StoreAuthorization authorization) {
    return new CsvPointerReconciler(db, csv, new DerivativeCsvPointer(root), authorization);
  }

  private static SnapshotRepository dbRepository(
      D5SyntheticSnapshots fixture, Set<DatasetId> allowed) {
    SnapshotAccess access =
        new SnapshotAccess(
            id ->
                allowed.contains(id)
                    ? new AccessScope(
                        Operation.REPLAY,
                        id.value(),
                        D5SyntheticSnapshots.SOURCE,
                        D5SyntheticSnapshots.ACCOUNT,
                        id.value(),
                        null)
                    : null,
            profileId ->
                profileId.equals(fixture.profile())
                    ? new AccessScope(
                        Operation.REPLAY,
                        profileId,
                        D5SyntheticSnapshots.SOURCE,
                        D5SyntheticSnapshots.ACCOUNT,
                        null,
                        fixture.coverage())
                    : null,
            syntheticGate(),
            Clock.fixed(D5SyntheticSnapshots.NOW, ZoneOffset.UTC));
    return new TimescaleSnapshotRepository(fixture.database().readerSource(), access);
  }

  private static SnapshotRepository deniedDbRepository(
      D5SyntheticSnapshots fixture,
      AtomicInteger profileDenials,
      AtomicInteger datasetDenials,
      boolean allowProfile,
      boolean allowDataset) {
    SnapshotAccess access =
        new SnapshotAccess(
            id -> {
              datasetDenials.incrementAndGet();
              return allowDataset
                  ? new AccessScope(
                      Operation.REPLAY,
                      id.value(),
                      D5SyntheticSnapshots.SOURCE,
                      D5SyntheticSnapshots.ACCOUNT,
                      id.value(),
                      null)
                  : null;
            },
            profileId -> {
              profileDenials.incrementAndGet();
              return allowProfile && profileId.equals(fixture.profile())
                  ? new AccessScope(
                      Operation.REPLAY,
                      profileId,
                      D5SyntheticSnapshots.SOURCE,
                      D5SyntheticSnapshots.ACCOUNT,
                      null,
                      fixture.coverage())
                  : null;
            },
            syntheticGate(),
            Clock.fixed(D5SyntheticSnapshots.NOW, ZoneOffset.UTC));
    return new TimescaleSnapshotRepository(fixture.database().readerSource(), access);
  }

  private static CanonicalCsvSnapshotRepository customCsvRepository(
      D5SyntheticSnapshots fixture,
      DatasetId allowedId,
      CanonicalCsvSnapshotRepository.Inputs inputs) {
    return new CanonicalCsvSnapshotRepository(
        fixture.csvRoot(),
        ignored -> {},
        id -> {
          if (!id.equals(allowedId)) {
            throw new SnapshotException("DATA_ACCESS_DENIED", "CSV target is not authorized");
          }
          return inputs;
        });
  }

  private static EntitlementGate syntheticGate() {
    return new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, now) -> Optional.empty());
  }

  @SuppressWarnings("unchecked")
  private static void rewriteManifest(Path manifestPath, Map<String, Object> overrides)
      throws Exception {
    Map<String, Object> manifest;
    manifest = JSON.readValue(Files.readAllBytes(manifestPath), Map.class);
    for (Map.Entry<String, Object> entry : overrides.entrySet()) {
      if (entry.getKey().equals("calendars")) {
        Map<String, Object> calendars =
            new LinkedHashMap<>((Map<String, Object>) manifest.get("calendars"));
        calendars.putAll((Map<String, Object>) entry.getValue());
        manifest.put("calendars", calendars);
      } else {
        manifest.put(entry.getKey(), entry.getValue());
      }
    }
    Files.write(manifestPath, JSON.writeValueAsBytes(manifest));
  }
}
