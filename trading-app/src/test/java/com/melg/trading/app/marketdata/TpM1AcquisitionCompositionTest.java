package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.app.TpM1AcquisitionConfiguration;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.DatasetStager;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementLookup;
import com.melg.trading.marketdata.governance.InputOriginVerifier;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeEvidence.LocationResult;
import com.melg.trading.marketdata.governance.PurgeEvidence.Outcome;
import com.melg.trading.marketdata.governance.PurgeInventory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class TpM1AcquisitionCompositionTest {
  private static final String SECRET = "secret-key-sentinel";
  private static final String URL_SENTINEL = "https://sentinel.invalid/path?token=" + SECRET;
  private static final String PATH_SENTINEL = "sentinel-path";
  private static final String DB_PASSWORD = "db-password-sentinel";
  private static final Instant START = Instant.parse("2026-11-20T14:00:00Z");
  private static final Instant END = START.plusSeconds(180);
  private static final String DATASET_ID = "aaaa0000-0000-0000-0000-000000000001";
  private static final String OTHER_DATASET_ID = "bbbb0000-0000-0000-0000-000000000002";
  private static final DatasetId DATASET = new DatasetId(DATASET_ID);
  private static final String ACCOUNT = "acct-1";
  private static final String SOURCE = "massive";
  private static final String RIGHTS_REFERENCE = "rights-ref-1";
  private static final LocalDate TRADING_DAY = LocalDate.parse("2026-11-20");
  private static final Map<String, Object> WRITER_PROPERTIES =
      Map.of("trading.profile", "timescaledb", "trading.database.role", "market_data_writer");
  private static final AtomicInteger FIXTURE_IDS = new AtomicInteger();
  private static final String CALENDAR_YAML =
      """
      id: CME
      version: fixture
      exchangeTimeZone: America/New_York
      sessions:
        - tradingDay: 2026-11-20
          intervals:
            - open: 2026-11-20T09:00:00-05:00
              close: 2026-11-20T09:03:00-05:00
      """;

  @TempDir Path dir;

  @Test
  void nullAndIncompleteCompositionsFailClosed() {
    var f = new Fixture();
    var request = f.request();
    var purge = f.purge();
    f.assertNoSideEffects(
        new TpM1AcquisitionHost(null, null).collect(request, purge),
        AcquisitionLifecycle.AUTH_BLOCKED,
        "DATA_ACCESS_DENIED");
    for (int nullIndex = 0; nullIndex < 9; nullIndex++) {
      var composition = incomplete(f.composition(), nullIndex);
      f.assertNoSideEffects(
          new TpM1AcquisitionHost(composition, null).collect(request, purge),
          AcquisitionLifecycle.AUTH_BLOCKED,
          "DATA_ACCESS_DENIED");
    }
  }

  @Test
  void missingOrBlankCredentialsFailClosed() {
    for (String name : List.of("MASSIVE_API_KEY", "MARKET_DATA_DB_PASSWORD")) {
      for (String value : Arrays.asList(null, "", "   ")) {
        var f = new Fixture();
        f.env.put(name, value);
        f.assertDenied();
      }
    }
  }

  @Test
  void revocationNoneFailsClosed() {
    var f = new Fixture();
    f.revocationGate = RevocationGate.NONE;
    f.assertDenied();
  }

  @Test
  void pocPolicySkipsGovernanceAndAllowsNullCollaboratorsAndPurge() throws Exception {
    try (var stub = new StubMarketDataServer()) {
      var f = new Fixture();
      respondWithSuccess(stub);
      f.useStubProvider(stub);
      var stager = new Stager();
      f.stagerFactory =
          (metadata, gate, clock) -> {
            f.stagerCalls.incrementAndGet();
            return stager.withGate(gate, clock);
          };
      var composition =
          new TpM1AcquisitionComposition(
              f.root,
              f.pacing,
              null,
              null,
              null,
              f.stagerFactory,
              f.clock,
              f.providerFactory,
              f.env::get,
              TpM1AcquisitionPolicy.POC_UNLICENSED);
      var outcome = new TpM1AcquisitionHost(composition, null).collect(f.request(), null);
      // Unit hosts are composed without an aggregate generator: the task 2.5 parity seam must
      // fail closed rather than let an un-aggregated STAGED outcome escape silently.
      assertEquals(
          AcquisitionLifecycle.FAILED,
          outcome.state(),
          () -> outcome.category() + " " + outcome.reason());
      assertEquals("AGGREGATE_PARITY_INVALID", outcome.category());
      assertNull(outcome.aggregateParityDigest());
      assertEquals(1, f.providerCalls.get());
      assertEquals(1, f.stagerCalls.get());
      assertEquals(RIGHTS_REFERENCE, stager.rightsReference);
      assertEquals(SOURCE, stager.rightsSource);
      assertEquals(ACCOUNT, stager.rightsAccount);
      assertSame(f.clock, stager.clock);
      f.assertSanitized(outcome);
    }
  }

  @Test
  void pocGapFillSnapshotMergesAndStagesManifest() throws Exception {
    try (var stub = new StubMarketDataServer()) {
      var f = new Fixture();
      respondWithMissingMiddleMinute(stub);
      f.useStubProvider(stub);
      var stager = new Stager();
      f.stagerFactory =
          (metadata, gate, clock) -> {
            f.stagerCalls.incrementAndGet();
            return stager.withGate(gate, clock);
          };
      Path snapshot = dir.resolve("poc-snapshot");
      writeSyntheticSnapshot(snapshot, START.plusSeconds(60));
      var base = f.request();
      var request =
          new TpM1Acquisition.Request(
              base.datasetId(),
              base.account(),
              base.calendarFile(),
              base.calendarDigest(),
              base.tradingDates(),
              base.metadataAsOf(),
              base.deadline(),
              base.maxAttempts(),
              base.rightsReference(),
              snapshot);
      var composition =
          new TpM1AcquisitionComposition(
              f.root,
              f.pacing,
              null,
              null,
              null,
              f.stagerFactory,
              f.clock,
              f.providerFactory,
              f.env::get,
              TpM1AcquisitionPolicy.POC_UNLICENSED);
      var outcome = new TpM1AcquisitionHost(composition, null).collect(request, null);
      // Unit hosts are composed without an aggregate generator: the task 2.5 parity seam must
      // fail closed rather than let an un-aggregated STAGED outcome escape silently.
      assertEquals(
          AcquisitionLifecycle.FAILED,
          outcome.state(),
          () -> outcome.category() + " " + outcome.reason());
      assertEquals("AGGREGATE_PARITY_INVALID", outcome.category());
      assertNull(outcome.aggregateParityDigest());
      assertEquals(1, f.stagerCalls.get());
      assertEquals(RIGHTS_REFERENCE, stager.rightsReference);
      assertEquals(SOURCE, stager.rightsSource);
      assertEquals(ACCOUNT, stager.rightsAccount);
      Path manifest;
      try (var walk = Files.walk(f.root.resolve("artifacts"))) {
        manifest =
            walk.filter(path -> path.getFileName().toString().equals("manifest.json"))
                .findFirst()
                .orElseThrow();
      }
      JsonNode json = JsonMapper.builder().build().readTree(Files.readString(manifest));
      assertEquals(RIGHTS_REFERENCE, json.path("rights_reference").asText());
      assertEquals(SOURCE, json.path("rights_source").asText());
      assertEquals("POC_UNLICENSED_GAP_FILL", json.path("gap_fill").path("usage").asText());
      assertTrue(Files.isRegularFile(f.root.resolve("gap-fill/snapshot/bars.csv")));
      f.assertSanitized(outcome);
    }
  }

  @Test
  void strictPolicyRejectsGapFillSnapshotBeforeSideEffects() {
    var f = new Fixture();
    var base = f.request();
    var request =
        new TpM1Acquisition.Request(
            base.datasetId(),
            base.account(),
            base.calendarFile(),
            base.calendarDigest(),
            base.tradingDates(),
            base.metadataAsOf(),
            base.deadline(),
            base.maxAttempts(),
            base.rightsReference(),
            dir.resolve("snapshot"));
    f.assertInvalid(request);
  }

  @Test
  void activeRevocationFailsClosed() {
    var f = new Fixture();
    f.revocationGate =
        id -> {
          throw new DataAccessDeniedException(Reason.REVOKED);
        };
    f.assertDenied();
  }

  @Test
  void invalidPurgeAndCalendarFailBeforeRevocationLookup() {
    var f = new Fixture();
    var revocationCalls = new AtomicInteger();
    f.revocationGate = id -> revocationCalls.incrementAndGet();

    var missingCalendar =
        f.request(
            DATASET,
            ACCOUNT,
            f.base.resolve(PATH_SENTINEL + "-before-revocation.yaml"),
            f.calendarDigest,
            List.of(TRADING_DAY),
            START,
            f.deadline());
    f.assertNoSideEffects(
        f.collect(missingCalendar, f.purge()), AcquisitionLifecycle.FAILED, "MD_PLAN_INVALID");
    assertEquals(0, revocationCalls.get());

    var futurePurge = f.purge(DATASET, f.clock.instant().plusSeconds(1));
    f.assertNoSideEffects(
        f.collect(f.request(), futurePurge),
        AcquisitionLifecycle.AUTH_BLOCKED,
        "DATA_ACCESS_DENIED");
    assertEquals(0, revocationCalls.get());
  }

  @Test
  void invalidRequestInputsFailClosedBeforeSideEffects() {
    var f = new Fixture();
    f.assertInvalid(
        f.request(
            DATASET,
            "  ",
            f.calendarFile,
            f.calendarDigest,
            List.of(TRADING_DAY),
            START,
            f.deadline()));
    f.assertInvalid(
        f.request(
            new DatasetId("not-a-uuid"),
            ACCOUNT,
            f.calendarFile,
            f.calendarDigest,
            List.of(TRADING_DAY),
            START,
            f.deadline()));
    f.assertInvalid(
        f.request(
            new DatasetId("1-1-1-1-1"),
            ACCOUNT,
            f.calendarFile,
            f.calendarDigest,
            List.of(TRADING_DAY),
            START,
            f.deadline()));
    f.assertInvalid(
        f.request(
            DATASET,
            ACCOUNT,
            Path.of(" "),
            f.calendarDigest,
            List.of(TRADING_DAY),
            START,
            f.deadline()));
    f.assertInvalid(
        f.request(DATASET, ACCOUNT, f.calendarFile, "", List.of(TRADING_DAY), START, f.deadline()));
    f.assertInvalid(
        f.request(
            DATASET,
            ACCOUNT,
            f.calendarFile,
            "0".repeat(64),
            List.of(TRADING_DAY),
            START,
            f.deadline()));
    f.assertInvalid(
        f.request(
            DATASET,
            ACCOUNT,
            dir.resolve(PATH_SENTINEL + "-missing.yaml"),
            f.calendarDigest,
            List.of(TRADING_DAY),
            START,
            f.deadline()));
    Path malformed = dir.resolve(PATH_SENTINEL + "-malformed.yaml");
    writeFile(malformed, "not: [valid");
    f.assertInvalid(
        f.request(
            DATASET,
            ACCOUNT,
            malformed,
            digest(malformed),
            List.of(TRADING_DAY),
            START,
            f.deadline()));
    f.assertInvalid(
        f.request(
            DATASET, ACCOUNT, f.calendarFile, f.calendarDigest, List.of(), START, f.deadline()));
    f.assertInvalid(
        f.request(
            DATASET,
            ACCOUNT,
            f.calendarFile,
            f.calendarDigest,
            List.of(TRADING_DAY),
            f.clock.instant().plusSeconds(1),
            f.deadline()));
    f.assertInvalid(
        f.request(
            DATASET,
            ACCOUNT,
            f.calendarFile,
            f.calendarDigest,
            List.of(TRADING_DAY),
            START,
            f.clock.instant().minusSeconds(1)));
    f.assertInvalid(
        f.request(
            DATASET,
            ACCOUNT,
            f.calendarFile,
            f.calendarDigest,
            List.of(TRADING_DAY),
            START,
            f.clock.instant()));
    f.assertInvalid(null);
  }

  @Test
  void futureTradingDatesFailClosed() {
    var f = new Fixture();
    Path calendar = f.base.resolve("future-calendar.yaml");
    writeFile(
        calendar,
        """
        id: CME
        version: fixture
        exchangeTimeZone: America/New_York
        sessions:
          - tradingDay: 2026-12-21
            intervals:
              - open: 2026-12-21T09:00:00-05:00
                close: 2026-12-21T09:03:00-05:00
        """);
    f.assertInvalid(
        f.request(
            DATASET,
            ACCOUNT,
            calendar,
            digest(calendar),
            List.of(LocalDate.parse("2026-12-21")),
            START,
            f.deadline()));
  }

  @Test
  void acquisitionExceptionPreservesSafeCategory() {
    var f = new Fixture();
    var outcome =
        f.collect(
            f.request(
                DATASET,
                ACCOUNT,
                f.calendarFile,
                f.calendarDigest,
                List.of(LocalDate.parse("2026-11-23")),
                START,
                f.deadline()),
            f.purge());
    f.assertNoSideEffects(outcome, AcquisitionLifecycle.FAILED, "MD_SCHEDULE_UNKNOWN");
  }

  @Test
  void invalidRootsFailClosedBeforeSideEffects() throws Exception {
    var rootFile = new Fixture();
    Files.writeString(rootFile.root, "not a directory");
    var rootOutcome = rootFile.collect(rootFile.request(), rootFile.purge());
    assertEquals(AcquisitionLifecycle.FAILED, rootOutcome.state());
    assertEquals("MD_PLAN_INVALID", rootOutcome.category());
    assertEquals(0, rootFile.providerCalls.get());
    assertEquals(0, rootFile.stagerCalls.get());
    assertEquals("not a directory", Files.readString(rootFile.root));
    rootFile.assertSanitized(rootOutcome);

    var pacingFile = new Fixture();
    Files.writeString(pacingFile.pacing, "not a directory");
    pacingFile.assertInvalid(pacingFile.request());
    assertEquals("not a directory", Files.readString(pacingFile.pacing));

    var rootLink = new Fixture();
    Path rootTarget = Files.createDirectory(dir.resolve("root-target"));
    Files.createSymbolicLink(rootLink.root, rootTarget);
    var rootLinkOutcome = rootLink.collect(rootLink.request(), rootLink.purge());
    assertEquals(AcquisitionLifecycle.FAILED, rootLinkOutcome.state());
    assertEquals("MD_PLAN_INVALID", rootLinkOutcome.category());
    assertEquals(0, rootLink.providerCalls.get());
    rootLink.assertSanitized(rootLinkOutcome);
    try (var entries = Files.list(rootTarget)) {
      assertFalse(entries.findAny().isPresent());
    }

    var pacingLink = new Fixture();
    Path pacingTarget = Files.createDirectory(dir.resolve("pacing-target"));
    Files.createSymbolicLink(pacingLink.pacing, pacingTarget);
    var pacingLinkOutcome = pacingLink.collect(pacingLink.request(), pacingLink.purge());
    assertEquals(AcquisitionLifecycle.FAILED, pacingLinkOutcome.state());
    assertEquals("MD_PLAN_INVALID", pacingLinkOutcome.category());
    assertEquals(0, pacingLink.providerCalls.get());
    pacingLink.assertSanitized(pacingLinkOutcome);
    try (var entries = Files.list(pacingTarget)) {
      assertFalse(entries.findAny().isPresent());
    }

    Path parentTarget = Files.createDirectory(dir.resolve("parent-target"));
    Path parentLink = Files.createSymbolicLink(dir.resolve("parent-link"), parentTarget);

    var rootSymlinkParent = new Fixture();
    rootSymlinkParent.root = parentLink.resolve("acquisition");
    rootSymlinkParent.assertInvalid(rootSymlinkParent.request());
    try (var entries = Files.list(parentTarget)) {
      assertFalse(entries.findAny().isPresent());
    }

    var pacingSymlinkParent = new Fixture();
    pacingSymlinkParent.pacing = parentLink.resolve("pacing");
    pacingSymlinkParent.assertInvalid(pacingSymlinkParent.request());
    try (var entries = Files.list(parentTarget)) {
      assertFalse(entries.findAny().isPresent());
    }

    Path fileParent = Files.writeString(dir.resolve("file-parent"), "not a directory");

    var rootFileParent = new Fixture();
    rootFileParent.root = fileParent.resolve("acquisition");
    rootFileParent.assertInvalid(rootFileParent.request());
    assertEquals("not a directory", Files.readString(fileParent));

    var pacingFileParent = new Fixture();
    pacingFileParent.pacing = fileParent.resolve("pacing");
    pacingFileParent.assertInvalid(pacingFileParent.request());
    assertEquals("not a directory", Files.readString(fileParent));

    var blankRoot = new Fixture();
    blankRoot.root = Path.of(" ");
    blankRoot.assertInvalid(blankRoot.request());

    var blankPacing = new Fixture();
    blankPacing.pacing = Path.of(" ");
    blankPacing.assertInvalid(blankPacing.request());
  }

  @Test
  void unknownOriginFailsClosed() {
    var f = new Fixture();
    f.originVerifier = scope -> Origin.UNKNOWN;
    f.assertDenied();
  }

  @Test
  void entitlementEvidenceFailuresFailClosed() {
    var missing = new Fixture();
    missing.entitlementLookup = (scope, now) -> Optional.empty();
    missing.assertDenied();

    var expired = new Fixture();
    expired.entitlementLookup =
        (scope, now) ->
            Optional.of(
                expired.evidence(
                    ACCOUNT,
                    SOURCE,
                    Set.of(Operation.ACQUIRE, Operation.STORE),
                    Set.of(DATASET_ID),
                    new PlannedRange(START, END),
                    expired.clock.instant(),
                    true));
    expired.assertDenied();

    var wrongRange = new Fixture();
    wrongRange.entitlementLookup =
        (scope, now) ->
            Optional.of(
                wrongRange.evidence(
                    ACCOUNT,
                    SOURCE,
                    Set.of(Operation.ACQUIRE, Operation.STORE),
                    Set.of(DATASET_ID),
                    new PlannedRange(START, START.plusSeconds(60)),
                    wrongRange.expiresAt,
                    true));
    wrongRange.assertDenied();

    var wrongDataset = new Fixture();
    wrongDataset.entitlementLookup =
        (scope, now) ->
            Optional.of(
                scope.operation() == Operation.ACQUIRE && scope.datasetId() != null
                    ? wrongDataset.evidence(
                        ACCOUNT,
                        SOURCE,
                        Set.of(Operation.ACQUIRE, Operation.STORE),
                        Set.of(OTHER_DATASET_ID),
                        new PlannedRange(START, END),
                        wrongDataset.expiresAt,
                        true)
                    : wrongDataset.evidence());
    wrongDataset.assertDenied();

    var unverifiedRetention = new Fixture();
    unverifiedRetention.entitlementLookup =
        (scope, now) ->
            Optional.of(
                unverifiedRetention.evidence(
                    ACCOUNT,
                    SOURCE,
                    Set.of(Operation.ACQUIRE, Operation.STORE),
                    Set.of(DATASET_ID),
                    new PlannedRange(START, END),
                    unverifiedRetention.expiresAt,
                    false));
    unverifiedRetention.assertDenied();
  }

  @Test
  void purgeEvidenceFailuresFailClosed() {
    var missing = new Fixture();
    missing.assertDenied(missing.request(), null);

    var future = new Fixture();
    future.assertDenied(
        future.request(), future.purge(DATASET, future.clock.instant().plusSeconds(60)));

    var wrongDataset = new Fixture();
    wrongDataset.assertDenied(
        wrongDataset.request(),
        wrongDataset.purge(new DatasetId(OTHER_DATASET_ID), wrongDataset.clock.instant()));

    var incomplete = new Fixture();
    var locations = incomplete.purge().locations();
    incomplete.assertDenied(
        incomplete.request(),
        new PurgeEvidence(
            DATASET, incomplete.clock.instant(), locations.subList(0, locations.size() - 1)));

    var failedLocation = new Fixture();
    var failedLocations =
        failedLocation.purge().locations().stream()
            .map(location ->
                new LocationResult(
                    location.locationId(),
                    location.kind(),
                    Outcome.FAILED,
                    PurgeEvidence.ACTION_FAILED))
            .toList();
    failedLocation.assertDenied(
        failedLocation.request(),
        new PurgeEvidence(DATASET, failedLocation.clock.instant(), failedLocations));
  }

  @Test
  void revocationBetweenProviderRequestsStopsImmediately() throws Exception {
    try (var stub = new StubMarketDataServer()) {
      var f = new Fixture();
      respondWithSuccess(stub);
      f.useStubProvider(stub);
      f.revocationGate =
          id -> {
            if (!stub.requests.isEmpty()) {
              throw new DataAccessDeniedException(Reason.REVOKED);
            }
          };
      var outcome = f.collect(f.request(), f.purge());
      assertEquals(AcquisitionLifecycle.AUTH_BLOCKED, outcome.state());
      assertEquals("DATA_ACCESS_DENIED", outcome.category());
      assertEquals(1, stub.requests.size());
      assertEquals("/futures/v1/contracts", stub.requests.getFirst().uri().getPath());
      assertEquals(1, f.providerCalls.get());
      assertEquals(0, f.stagerCalls.get());
      assertFalse(Files.exists(f.root));
      f.assertSanitized(outcome);
    }
  }

  @Test
  void failedContinuationAfterRevocationReportsDenied() throws Exception {
    try (var stub = new StubMarketDataServer()) {
      var f = new Fixture();
      respondWithSuccess(stub);
      var respond = stub.responder;
      stub.responder =
          request ->
              stub.requests.size() == 4
                  ? new StubMarketDataServer.Response(422, "{}")
                  : respond.apply(request);
      f.useStubProvider(stub);
      f.revocationGate =
          id -> {
            if (stub.requests.size() >= 4) throw new DataAccessDeniedException(Reason.REVOKED);
          };

      var outcome = f.collect(f.request(), f.purge());

      assertEquals(AcquisitionLifecycle.AUTH_BLOCKED, outcome.state());
      assertEquals(4, stub.requests.size());
      assertEquals(0, f.stagerCalls.get());
    }
  }

  @Test
  void acquireOnlyEntitlementDoesNotConstructProvider() {
    var f = new Fixture();
    f.entitlementLookup =
        (scope, now) ->
            Optional.of(
                f.evidence(
                    ACCOUNT,
                    SOURCE,
                    Set.of(Operation.ACQUIRE),
                    Set.of(DATASET_ID),
                    new PlannedRange(START, END),
                    f.expiresAt,
                    true));
    f.assertDenied();
  }

  @Test
  void validCompositionRunsAcquisitionAndPreservesRightsManifest() throws Exception {
    try (var stub = new StubMarketDataServer()) {
      var f = new Fixture();
      respondWithSuccess(stub);
      f.useStubProvider(stub);
      f.originVerifier =
          scope ->
              scope.operation() == Operation.STORE && !DATASET_ID.equals(scope.inputReference())
                  ? Origin.UNKNOWN
                  : Origin.LICENSED;
      var stager = new Stager();
      f.stagerFactory =
          (metadata, gate, clock) -> {
            f.stagerCalls.incrementAndGet();
            return stager.withGate(gate, clock);
          };
      var outcome = f.collect(f.request(), f.purge());
      // Fixture hosts carry no aggregate generator: the task 2.5 parity seam fails closed here
      // instead of letting an un-aggregated STAGED outcome escape silently.
      assertEquals(
          AcquisitionLifecycle.FAILED,
          outcome.state(),
          () -> outcome.category() + " " + outcome.reason());
      assertEquals("AGGREGATE_PARITY_INVALID", outcome.category());
      assertNull(outcome.aggregateParityDigest());
      assertEquals(1, f.providerCalls.get());
      assertEquals(1, f.stagerCalls.get());
      assertEquals(SECRET, f.providerKey);
      assertEquals(f.pacing, f.providerPacingDirectory);
      assertEquals(RIGHTS_REFERENCE, stager.rightsReference);
      assertEquals(SOURCE, stager.rightsSource);
      assertEquals(ACCOUNT, stager.rightsAccount);
      assertSame(f.clock, stager.clock);
      assertExpectedStubRequests(stub);
      f.assertSanitized(outcome);
      try (var files = Files.walk(f.root)) {
        List<Path> paths = files.filter(Files::isRegularFile).toList();
        assertFalse(paths.isEmpty());
        for (Path path : paths) {
          String content = Files.readString(path);
          assertFalse(content.contains(SECRET), path.toString());
          assertFalse(content.contains(URL_SENTINEL), path.toString());
        }
      }
    }
  }

  @Test
  void springContextExposesPassiveHostAndStagesOnlyOnExplicitInvocation() throws Exception {
    try (var stub = new StubMarketDataServer()) {
      var f = new Fixture();
      respondWithSuccess(stub);
      f.useStubProvider(stub);
      var stager = new Stager();
      f.stagerFactory =
          (metadata, gate, clock) -> {
            f.stagerCalls.incrementAndGet();
            return stager.withGate(gate, clock);
          };
      try (var context = springContext(WRITER_PROPERTIES, f.composition())) {
        var host = context.getBean(TpM1AcquisitionHost.class);
        assertNotNull(host);
        assertEquals(0, f.providerCalls.get());
        assertEquals(0, f.stagerCalls.get());
        assertTrue(stub.requests.isEmpty());
        assertFalse(Files.exists(f.root));

        var outcome = host.collect(f.request(), f.purge());
        // The Spring-wired writer context finds no SnapshotAccess collaborator in this unit test,
        // so the host carries a null generator: the parity seam must fail closed on STAGED output.
        assertEquals(
            AcquisitionLifecycle.FAILED,
            outcome.state(),
            () -> outcome.category() + " " + outcome.reason());
        assertEquals("AGGREGATE_PARITY_INVALID", outcome.category());
        assertNull(outcome.aggregateParityDigest());
        assertEquals(1, f.providerCalls.get());
        assertEquals(1, f.stagerCalls.get());
        assertEquals(SECRET, f.providerKey);
        assertEquals(f.pacing, f.providerPacingDirectory);
        assertEquals(RIGHTS_REFERENCE, stager.rightsReference);
        assertEquals(SOURCE, stager.rightsSource);
        assertEquals(ACCOUNT, stager.rightsAccount);
        assertEquals(DATASET, outcome.datasetId());
        assertSame(f.clock, stager.clock);
        assertExpectedStubRequests(stub);
        f.assertSanitized(outcome);

        List<Path> files;
        try (var walk = Files.walk(f.base)) {
          files = walk.filter(Files::isRegularFile).toList();
        }
        assertFalse(files.isEmpty());
        Path manifest = null;
        for (Path path : files) {
          String content = Files.readString(path);
          assertFalse(content.contains(SECRET), path.toString());
          assertFalse(content.contains(URL_SENTINEL), path.toString());
          assertFalse(content.contains("PUBLISHED"), path.toString());
          assertFalse(content.contains("dataset_current"), path.toString());
          if ("manifest.json".equals(path.getFileName().toString())) manifest = path;
        }
        assertNotNull(manifest);
        JsonNode json = JsonMapper.builder().build().readTree(Files.readString(manifest));
        assertEquals(RIGHTS_REFERENCE, json.path("rights_reference").asText());
        assertEquals(SOURCE, json.path("rights_source").asText());
        assertEquals(ACCOUNT, json.path("rights_account").asText());
        assertFalse(Files.exists(f.root.resolve("dataset_current")));
        assertFalse(Files.exists(f.root.resolve("current")));
      }
    }
  }

  @Test
  void springWriterContextLoadsValidRightsManifestAndStarts() throws Exception {
    Path manifest = dir.resolve("rights-valid.yaml");
    Files.writeString(
        manifest,
        """
        rights:
          - reference: "rights-ref-1"
            source: "massive"
            account: "acct-1"
            validFrom: "2020-01-01T00:00:00Z"
            validUntil: "2126-12-31T00:00:00Z"
        """);
    var f = new Fixture();
    var properties = new HashMap<>(WRITER_PROPERTIES);
    properties.put(TpM1AcquisitionConfiguration.RIGHTS_MANIFEST_PROPERTY, manifest.toString());

    try (var context = writerContextWithSnapshotAccess(properties, f.composition())) {
      assertTrue(context.isActive());
      assertNotNull(context.getBean(TpM1AcquisitionHost.class));
    }
  }

  @Test
  void springWriterContextFailsLoudlyOnMalformedRightsManifest() throws Exception {
    String sentinel = "manifest-account-sentinel";
    Path manifest = dir.resolve("rights-malformed.yaml");
    Files.writeString(manifest, "rights:\n  - account: \"" + sentinel + "\"\n");
    var f = new Fixture();
    var properties = new HashMap<>(WRITER_PROPERTIES);
    properties.put(TpM1AcquisitionConfiguration.RIGHTS_MANIFEST_PROPERTY, manifest.toString());

    RuntimeException failure =
        assertThrows(
            RuntimeException.class,
            () -> writerContextWithSnapshotAccess(properties, f.composition()));
    String messages = failureMessages(failure);
    assertTrue(messages.contains("Rights manifest could not be loaded"), messages);
    assertTrue(messages.contains("rights entry requires reference"), messages);
    assertFalse(messages.contains(sentinel), messages);
  }

  @Test
  void springContextWithoutCompositionFailsClosed() {
    var f = new Fixture();
    try (var context = springContext(WRITER_PROPERTIES, null)) {
      assertFailClosedHost(context, f);
    }
  }

  @Test
  void springContextWithIncompleteCompositionFailsClosed() {
    var f = new Fixture();
    try (var context = springContext(WRITER_PROPERTIES, incomplete(f.composition(), 3))) {
      assertFailClosedHost(context, f);
    }
  }

  @Test
  void offlineAndReaderRoleContextsWithoutWriterCollaboratorsFailClosed() {
    List<Map<String, Object>> contexts =
        List.of(
            Map.of("trading.profile", "offline"),
            Map.of("trading.profile", "timescaledb", "trading.database.role", "market_data_reader"),
            Map.of(
                "trading.profile",
                "timescaledb",
                "trading.database.role",
                "market_data_writer",
                "test.writerCollaboratorsMissing",
                true));
    for (Map<String, Object> properties : contexts) {
      var f = new Fixture();
      try (var context = springContext(properties, f.composition())) {
        assertFailClosedHost(context, f);
      }
    }
  }

  @Test
  void expiredDeadlineAtEndOfPreflightDoesNotConstructProvider() {
    var f = new Fixture();
    var request = f.request();
    f.entitlementLookup =
        (scope, now) -> {
          if (scope.operation() == Operation.ACQUIRE) f.clock.advance(600_000);
          return Optional.of(f.evidence());
        };
    var result = f.collect(request, f.purge());
    f.assertNoSideEffects(result, AcquisitionLifecycle.DEADLINE, "MD_DEADLINE");
  }

  @Test
  void stagingDenialAndAdapterFailureAreSanitized() throws Exception {
    for (String category : List.of("DATA_ACCESS_DENIED", PATH_SENTINEL)) {
      try (var stub = new StubMarketDataServer()) {
        var f = new Fixture();
        respondWithSuccess(stub);
        f.useStubProvider(stub);
        f.stagerFactory =
            (metadata, gate, clock) ->
                new DatasetStager() {
                  @Override
                  public StagingResult stage(DatasetId id, Path artifact) {
                    return StagingResult.rejected(category, URL_SENTINEL);
                  }

                  @Override
                  public StagingResult reconcile(DatasetId id, Path artifact) {
                    throw new AssertionError();
                  }
                };
        var outcome = f.collect(f.request(), f.purge());
        boolean denied = "DATA_ACCESS_DENIED".equals(category);
        assertEquals(
            denied ? AcquisitionLifecycle.AUTH_BLOCKED : AcquisitionLifecycle.FAILED,
            outcome.state());
        assertEquals(denied ? "DATA_ACCESS_DENIED" : "M1_UNAVAILABLE", outcome.category());
        f.assertSanitized(outcome);
      }
    }
  }

  @Test
  void springContextWithAmbiguousCompositionFailsClosed() {
    var f = new Fixture();
    var context = new AnnotationConfigApplicationContext();
    context
        .getEnvironment()
        .getPropertySources()
        .addFirst(new MapPropertySource("test", WRITER_PROPERTIES));
    context.register(TpM1AcquisitionConfiguration.class);
    registerWriterCollaborators(context);
    context.getBeanFactory().registerSingleton("firstComposition", f.composition());
    context.getBeanFactory().registerSingleton("secondComposition", f.composition());
    context.refresh();
    try (context) {
      assertFailClosedHost(context, f);
    }
  }

  @Test
  void stagerUncheckedIoFailureIsSanitized() throws Exception {
    try (var stub = new StubMarketDataServer()) {
      var f = new Fixture();
      respondWithSuccess(stub);
      f.useStubProvider(stub);
      String detail = "path=" + PATH_SENTINEL + " url=" + URL_SENTINEL + " secret=" + SECRET;
      f.stagerFactory =
          (metadata, gate, clock) -> {
            f.stagerCalls.incrementAndGet();
            return new DatasetStager() {
              @Override
              public StagingResult stage(DatasetId id, Path artifact) {
                throw new UncheckedIOException(new IOException(detail));
              }

              @Override
              public StagingResult reconcile(DatasetId id, Path artifact) {
                throw new AssertionError();
              }
            };
          };
      var outcome = f.collect(f.request(), f.purge());
      assertEquals(AcquisitionLifecycle.FAILED, outcome.state());
      assertEquals("MD_ARCHIVE_INVALID", outcome.category());
      assertEquals(1, f.providerCalls.get());
      assertEquals(1, f.stagerCalls.get());
      f.assertSanitized(outcome);
    }
  }

  @Test
  void propagatedPathBearingIoFailureIsSanitizedAsArchiveInvalid() throws Exception {
    try (var stub = new StubMarketDataServer()) {
      var f = new Fixture();
      f.root = dir.resolve(PATH_SENTINEL + "-root");
      Files.createDirectories(f.root.resolve("collection.lock"));
      respondWithSuccess(stub);
      f.useStubProvider(stub);
      var outcome = f.collect(f.request(), f.purge());
      assertEquals(AcquisitionLifecycle.FAILED, outcome.state());
      assertEquals("MD_ARCHIVE_INVALID", outcome.category());
      f.assertSanitized(outcome);
    }
  }

  @Test
  void outerMarketDataInputExceptionIsSanitizedAsPlanInvalid() {
    var f = new Fixture();
    f.revocationGate =
        id -> {
          throw new MarketDataInputException(
              PATH_SENTINEL + "-file", 1, "bad " + URL_SENTINEL + " " + SECRET);
        };
    var outcome = f.collect(f.request(), f.purge());
    f.assertNoSideEffects(outcome, AcquisitionLifecycle.FAILED, "MD_PLAN_INVALID");
    assertEquals("Market data input rejected", outcome.reason());
  }

  @Test
  void genericRuntimeExceptionPropagatesUntranslated() {
    var f = new Fixture();
    f.revocationGate =
        id -> {
          throw new IllegalStateException(
              "path=" + PATH_SENTINEL + " " + URL_SENTINEL + " " + SECRET);
        };
    assertThrows(IllegalStateException.class, () -> f.collect(f.request(), f.purge()));
  }

  @Test
  void nullProviderIsSanitizedAsPlanInvalid() {
    var f = new Fixture();
    f.providerFactory =
        (apiKey, pacingDirectory) -> {
          f.providerCalls.incrementAndGet();
          return null;
        };
    var outcome = f.collect(f.request(), f.purge());
    assertEquals(AcquisitionLifecycle.FAILED, outcome.state());
    assertEquals("MD_PLAN_INVALID", outcome.category());
    assertEquals("Acquisition provider unavailable", outcome.reason());
    assertEquals(1, f.providerCalls.get());
    assertEquals(0, f.stagerCalls.get());
    assertFalse(Files.exists(f.root));
    f.assertSanitized(outcome);
  }

  @Test
  void productionConstructorUsesEnvironmentAndFixedProviderFactory() throws IOException {
    var f = new Fixture();
    var composition =
        new TpM1AcquisitionComposition(
            f.root,
            f.pacing,
            f.originVerifier,
            f.entitlementLookup,
            f.revocationGate,
            f.stagerFactory,
            f.clock);
    assertEquals(f.root, composition.acquisitionRoot());
    assertEquals(f.pacing, composition.pacingDirectory());
    assertNotNull(composition.providerFactory());
    assertNotNull(composition.environment());
    assertNull(composition.environment().get("TRADING_PLATFORM_SENTINEL_MISSING_ENV"));
    // The host clock has time left; the system clock would reject this historical deadline.
    Files.createFile(f.pacing);
    var provider = composition.providerFactory().create(SECRET, f.pacing);
    assertThrows(
        UncheckedIOException.class,
        () -> provider.resolveTpM1Contract(START, f.deadline(), () -> {}));
  }

  @Test
  void requestConstructorPreservesExistingExceptions() {
    Path calendar = dir.resolve("calendar.yaml");
    List<LocalDate> dates = List.of(TRADING_DAY);
    assertThrows(
        NullPointerException.class,
        () ->
            new TpM1Acquisition.Request(
                null, ACCOUNT, calendar, "digest", dates, START, END, 3, RIGHTS_REFERENCE));
    assertThrows(
        NullPointerException.class,
        () ->
            new TpM1Acquisition.Request(
                DATASET, null, calendar, "digest", dates, START, END, 3, RIGHTS_REFERENCE));
    assertThrows(
        NullPointerException.class,
        () ->
            new TpM1Acquisition.Request(
                DATASET, ACCOUNT, null, "digest", dates, START, END, 3, RIGHTS_REFERENCE));
    assertThrows(
        NullPointerException.class,
        () ->
            new TpM1Acquisition.Request(
                DATASET, ACCOUNT, calendar, null, dates, START, END, 3, RIGHTS_REFERENCE));
    assertThrows(
        NullPointerException.class,
        () ->
            new TpM1Acquisition.Request(
                DATASET, ACCOUNT, calendar, "digest", null, START, END, 3, RIGHTS_REFERENCE));
    assertThrows(
        NullPointerException.class,
        () ->
            new TpM1Acquisition.Request(
                DATASET, ACCOUNT, calendar, "digest", dates, null, END, 3, RIGHTS_REFERENCE));
    assertThrows(
        NullPointerException.class,
        () ->
            new TpM1Acquisition.Request(
                DATASET, ACCOUNT, calendar, "digest", dates, START, null, 3, RIGHTS_REFERENCE));
    assertThrows(
        NullPointerException.class,
        () ->
            new TpM1Acquisition.Request(
                DATASET, ACCOUNT, calendar, "digest", dates, START, END, 3, null));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TpM1Acquisition.Request(
                DATASET, ACCOUNT, calendar, "digest", dates, START, END, 2, RIGHTS_REFERENCE));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TpM1Acquisition.Request(
                DATASET, ACCOUNT, calendar, "digest", dates, START, END, 3, "  "));
  }

  private static AnnotationConfigApplicationContext springContext(
      Map<String, Object> properties, TpM1AcquisitionComposition composition) {
    var context = new AnnotationConfigApplicationContext();
    if (!properties.isEmpty()) {
      context
          .getEnvironment()
          .getPropertySources()
          .addFirst(new MapPropertySource("test", properties));
    }
    context.register(TpM1AcquisitionConfiguration.class);
    if ("timescaledb".equals(properties.get("trading.profile"))
        && !properties.containsKey("test.writerCollaboratorsMissing")) {
      registerWriterCollaborators(context);
    }
    if (composition != null) {
      context.getBeanFactory().registerSingleton("acquisitionComposition", composition);
    }
    context.refresh();
    return context;
  }

  private static void registerWriterCollaborators(AnnotationConfigApplicationContext context) {
    var database = new PGSimpleDataSource();
    context.registerBean(DataSource.class, () -> database);
    context.registerBean(
        DatabaseReadiness.class, () -> new DatabaseReadiness(database, "market_data_writer"));
  }

  private static AnnotationConfigApplicationContext writerContextWithSnapshotAccess(
      Map<String, Object> properties, TpM1AcquisitionComposition composition) {
    var context = new AnnotationConfigApplicationContext();
    context
        .getEnvironment()
        .getPropertySources()
        .addFirst(new MapPropertySource("test", properties));
    context.register(TpM1AcquisitionConfiguration.class);
    registerWriterCollaborators(context);
    context.registerBean(
        SnapshotAccess.class,
        () ->
            new SnapshotAccess(
                id ->
                    new AccessScope(Operation.STORE, id.value(), SOURCE, ACCOUNT, id.value(), null),
                (scope, decision) -> {},
                Clock.systemUTC()));
    context.getBeanFactory().registerSingleton("acquisitionComposition", composition);
    context.refresh();
    return context;
  }

  private static String failureMessages(Throwable failure) {
    StringBuilder messages = new StringBuilder();
    for (Throwable current = failure; current != null; current = current.getCause()) {
      messages
          .append(current.getClass().getSimpleName())
          .append(": ")
          .append(current.getMessage())
          .append('\n');
    }
    return messages.toString();
  }

  private static void assertFailClosedHost(AnnotationConfigApplicationContext context, Fixture f) {
    var host = context.getBean(TpM1AcquisitionHost.class);
    assertNotNull(host);
    var outcome = host.collect(f.request(), f.purge());
    f.assertNoSideEffects(outcome, AcquisitionLifecycle.AUTH_BLOCKED, "DATA_ACCESS_DENIED");
  }

  private static TpM1AcquisitionComposition incomplete(
      TpM1AcquisitionComposition base, int nullIndex) {
    return new TpM1AcquisitionComposition(
        nullIndex == 0 ? null : base.acquisitionRoot(),
        nullIndex == 1 ? null : base.pacingDirectory(),
        nullIndex == 2 ? null : base.originVerifier(),
        nullIndex == 3 ? null : base.entitlementLookup(),
        nullIndex == 4 ? null : base.revocationGate(),
        nullIndex == 5 ? null : base.stagerFactory(),
        nullIndex == 6 ? null : base.clock(),
        nullIndex == 7 ? null : base.providerFactory(),
        nullIndex == 8 ? null : base.environment());
  }

  private final class Fixture {
    final PacedRequestsTest.VirtualClock clock = new PacedRequestsTest.VirtualClock();
    final Instant expiresAt = clock.instant().plusSeconds(3_000_000);
    final AtomicInteger providerCalls = new AtomicInteger();
    final AtomicInteger stagerCalls = new AtomicInteger();
    final AtomicLong monotonic = new AtomicLong();
    final Map<String, String> env = new HashMap<>();
    final Path base = dir.resolve("case-" + FIXTURE_IDS.incrementAndGet());
    Path root = base.resolve("acquisition");
    Path pacing = base.resolve("pacing");
    Path calendarFile = base.resolve("calendar.yaml");
    String calendarDigest;
    String providerKey;
    Path providerPacingDirectory;
    InputOriginVerifier originVerifier = scope -> Origin.LICENSED;
    EntitlementLookup entitlementLookup = (scope, now) -> Optional.of(evidence());
    RevocationGate revocationGate = id -> {};
    TpM1AcquisitionComposition.ProviderFactory providerFactory =
        (apiKey, pacingDirectory) -> {
          providerCalls.incrementAndGet();
          throw new AssertionError("provider must not be constructed");
        };
    TpM1AcquisitionComposition.StagerFactory stagerFactory =
        (metadata, gate, clock) -> {
          stagerCalls.incrementAndGet();
          throw new AssertionError("stager must not be constructed");
        };
    TpM1AcquisitionComposition.Environment environment = env::get;

    Fixture() {
      env.put("MASSIVE_API_KEY", SECRET);
      env.put("MARKET_DATA_DB_PASSWORD", DB_PASSWORD);
      try {
        Files.createDirectories(base);
        Files.writeString(calendarFile, CALENDAR_YAML);
        calendarDigest = digest(calendarFile);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    TpM1AcquisitionComposition composition() {
      return new TpM1AcquisitionComposition(
          root,
          pacing,
          originVerifier,
          entitlementLookup,
          revocationGate,
          stagerFactory,
          clock,
          providerFactory,
          environment);
    }

    EntitlementEvidence evidence() {
      return evidence(
          ACCOUNT,
          SOURCE,
          Set.of(Operation.ACQUIRE, Operation.STORE),
          Set.of(DATASET_ID),
          new PlannedRange(START, END),
          expiresAt,
          true);
    }

    EntitlementEvidence evidence(
        String account,
        String source,
        Set<Operation> operations,
        Set<String> datasetIds,
        PlannedRange plannedRange,
        Instant expiresAt,
        boolean retentionControlsVerified) {
      return new EntitlementEvidence(
          "synthetic-test-approval",
          account,
          source,
          operations,
          datasetIds,
          plannedRange,
          START,
          expiresAt,
          retentionControlsVerified);
    }

    TpM1Acquisition.Request request() {
      return request(
          DATASET, ACCOUNT, calendarFile, calendarDigest, List.of(TRADING_DAY), START, deadline());
    }

    TpM1Acquisition.Request request(
        DatasetId dataset,
        String account,
        Path calendar,
        String digest,
        List<LocalDate> dates,
        Instant metadataAsOf,
        Instant deadline) {
      return new TpM1Acquisition.Request(
          dataset, account, calendar, digest, dates, metadataAsOf, deadline, 8, RIGHTS_REFERENCE);
    }

    Instant deadline() {
      return clock.instant().plusSeconds(600);
    }

    PurgeEvidence purge() {
      return purge(DATASET, clock.instant());
    }

    PurgeEvidence purge(DatasetId dataset, Instant recordedAt) {
      return new PurgeEvidence(
          dataset,
          recordedAt,
          Arrays.stream(PurgeInventory.Kind.values())
              .map(kind -> new LocationResult(kind.name(), kind, Outcome.REMOVED, null))
              .toList());
    }

    CollectionOutcome collect(TpM1Acquisition.Request request, PurgeEvidence purge) {
      return new TpM1AcquisitionHost(composition(), null).collect(request, purge);
    }

    void assertDenied() {
      assertDenied(request(), purge());
    }

    void assertDenied(TpM1Acquisition.Request request, PurgeEvidence purge) {
      assertNoSideEffects(
          collect(request, purge), AcquisitionLifecycle.AUTH_BLOCKED, "DATA_ACCESS_DENIED");
    }

    void assertInvalid(TpM1Acquisition.Request request) {
      assertNoSideEffects(
          collect(request, purge()), AcquisitionLifecycle.FAILED, "MD_PLAN_INVALID");
    }

    void assertNoSideEffects(
        CollectionOutcome outcome, AcquisitionLifecycle state, String category) {
      assertEquals(state, outcome.state());
      assertEquals(category, outcome.category());
      assertEquals(0, providerCalls.get());
      assertEquals(0, stagerCalls.get());
      assertFalse(Files.exists(root), () -> "acquisition root created: " + root);
      assertSanitized(outcome);
    }

    void assertSanitized(CollectionOutcome outcome) {
      String text = String.valueOf(outcome);
      assertFalse(text.contains(SECRET), text);
      assertFalse(text.contains(URL_SENTINEL), text);
      assertFalse(text.contains(PATH_SENTINEL), text);
      assertFalse(text.contains(DB_PASSWORD), text);
      assertFalse(text.contains(dir.toString()), text);
    }

    void useStubProvider(StubMarketDataServer stub) {
      providerFactory =
          (apiKey, pacingDirectory) -> {
            providerCalls.incrementAndGet();
            providerKey = apiKey;
            providerPacingDirectory = pacingDirectory;
            return new MassiveHistoricalProvider(
                stub.origin(),
                apiKey,
                new PacedRequests(
                    pacingDirectory,
                    clock,
                    millis -> {
                      clock.advance(millis);
                      monotonic.addAndGet(millis * 1_000_000L);
                    },
                    monotonic::get));
          };
    }
  }

  private static final class Stager implements DatasetStager {
    private String rightsReference;
    private String rightsSource;
    private String rightsAccount;
    private DataAccessGate gate;
    private Clock clock;

    Stager withGate(DataAccessGate gate, Clock clock) {
      this.gate = gate;
      this.clock = clock;
      return this;
    }

    @Override
    public StagingResult stage(DatasetId id, Path artifact) {
      try {
        JsonNode manifest =
            JsonMapper.builder()
                .build()
                .readTree(Files.readAllBytes(artifact.resolve("manifest.json")));
        rightsReference = requiredText(manifest, "rights_reference");
        rightsSource = requiredText(manifest, "rights_source");
        rightsAccount = requiredText(manifest, "rights_account");
        gate.require(
            new AccessScope(
                Operation.STORE, id.value(), rightsSource, rightsAccount, id.value(), null),
            clock.instant());
        return StagingResult.staged(
            new StagedDataset(
                id,
                manifest.path("logicalDigest").asText(),
                new CoverageAssessment(3, 3, 0, 0, 0, 0L)));
      } catch (Exception e) {
        throw new AssertionError(e);
      }
    }

    private static String requiredText(JsonNode manifest, String field) {
      var value = manifest.path(field);
      if (!value.isTextual() || value.asText().isBlank()) {
        throw new AssertionError("missing canonical manifest field " + field);
      }
      return value.asText();
    }

    @Override
    public StagingResult reconcile(DatasetId id, Path artifact) {
      throw new AssertionError();
    }
  }

  private static void respondWithMissingMiddleMinute(StubMarketDataServer stub) {
    long firstPage = nanos(START);
    long secondPage = nanos(START.plusSeconds(120));
    stub.responder =
        request ->
            switch (stub.requests.size()) {
              case 1 ->
                  response(
                      """
                      {"status":"OK","results":[{"ticker":"MNQZ6","product_code":"MNQ",
                      "trading_venue":"XCME","trade_tick_size":0.25,"first_trade_date":"2025-09-19",
                      "last_trade_date":"2026-12-18","settlement_date":"2026-12-18","active":true}]}
                      """);
              case 2 ->
                  response(
                      """
                      {"status":"OK","results":[{"product_code":"MNQ","type":"single",
                      "trading_venue":"XCME","trade_currency_code":"USD",
                      "unit_of_measure":"IPNT","unit_of_measure_qty":2.0}]}
                      """);
              case 3 ->
                  response(
                      """
                      {"request_id":"r1","status":"OK","results":[%s],
                       "next_url":"%s%s?cursor=2&apiKey=%s"}
                      """
                          .formatted(
                              bar(firstPage, "20000.00", 10),
                              stub.origin(),
                              "/futures/v1/aggs/MNQZ6",
                              SECRET));
              default ->
                  response(
                      """
                      {"request_id":"r2","status":"OK","results":[%s]}
                      """
                          .formatted(bar(secondPage, "20002.00", 12)));
            };
  }

  private static void writeSyntheticSnapshot(Path directory, Instant minute) throws Exception {
    Files.createDirectories(directory.resolve("raw"));
    byte[] raw = "synthetic-raw-dbn".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    Files.write(directory.resolve("raw/window-1.dbn"), raw);
    long nanos =
        Math.addExact(
            Math.multiplyExact(minute.getEpochSecond(), 1_000_000_000L), minute.getNano());
    long rawPrice = 20_000_000_000_000L;
    String bars =
        "window,instrument_id,ts_event_ns,ts_event_utc,open_raw,high_raw,low_raw,close_raw,volume,publisher_id,rtype,ts_out,ts_index\n"
            + "window-1,42005282,%d,%s,%d,%d,%d,%d,11,1,OHLCV_1M,18446744073709551615,%d\n"
                .formatted(
                    nanos,
                    minute,
                    rawPrice,
                    rawPrice + 1_000_000_000L,
                    rawPrice - 1_000_000_000L,
                    rawPrice,
                    nanos);
    Files.writeString(directory.resolve("bars.csv"), bars, java.nio.charset.StandardCharsets.UTF_8);
    String metadata =
        """
        {"provider":"databento","role":"independent_comparison_snapshot_not_fill_or_repair",
         "dataset":"GLBX.MDP3","schema":"ohlcv-1m","raw_symbol":"MNQZ6",
         "confirmed_instrument_id":42005282,
         "bars_csv":{"file":"bars.csv","row_count":1,"sha256":"%s"},
         "files":{"raw/window-1.dbn":"%s"}}
        """
            .formatted(
                digest(directory.resolve("bars.csv")),
                digest(directory.resolve("raw/window-1.dbn")));
    Files.writeString(directory.resolve("metadata.json"), metadata);
  }

  private static void assertExpectedStubRequests(StubMarketDataServer stub) {
    assertEquals(4, stub.requests.size());
    assertEquals("/futures/v1/contracts", stub.requests.get(0).uri().getPath());
    assertEquals("/futures/v1/products", stub.requests.get(1).uri().getPath());
    assertEquals("/futures/v1/aggs/MNQZ6", stub.requests.get(2).uri().getPath());
    assertEquals("/futures/v1/aggs/MNQZ6", stub.requests.get(3).uri().getPath());
    assertTrue(stub.requests.get(2).uri().getQuery().contains("resolution=1min"));
    assertEquals("cursor=2", stub.requests.get(3).uri().getQuery());
  }

  private static void respondWithSuccess(StubMarketDataServer stub) {
    long firstPage = nanos(START);
    long secondPage = nanos(START.plusSeconds(120));
    stub.responder =
        request ->
            switch (stub.requests.size()) {
              case 1 ->
                  response(
                      """
                      {"status":"OK","results":[{"ticker":"MNQZ6","product_code":"MNQ",
                      "trading_venue":"XCME","trade_tick_size":0.25,"first_trade_date":"2025-09-19",
                      "last_trade_date":"2026-12-18","settlement_date":"2026-12-18","active":true}]}
                      """);
              case 2 ->
                  response(
                      """
                      {"status":"OK","results":[{"product_code":"MNQ","type":"single",
                      "trading_venue":"XCME","trade_currency_code":"USD",
                      "unit_of_measure":"IPNT","unit_of_measure_qty":2.0}]}
                      """);
              case 3 ->
                  response(
                      """
                      {"request_id":"r1","status":"OK","results":[%s,%s],
                       "next_url":"%s%s?cursor=2&apiKey=%s"}
                      """
                          .formatted(
                              bar(firstPage, "20000.00", 10),
                              bar(nanos(START.plusSeconds(60)), "20001.00", 11),
                              stub.origin(),
                              "/futures/v1/aggs/MNQZ6",
                              SECRET));
              default ->
                  response(
                      """
                      {"request_id":"r2","status":"OK","results":[%s]}
                      """
                          .formatted(bar(secondPage, "20002.00", 12)));
            };
  }

  private static StubMarketDataServer.Response response(String body) {
    return new StubMarketDataServer.Response(200, body);
  }

  private static String bar(long windowStart, String close, long volume) {
    return """
    {"ticker":"MNQZ6","window_start":%d,"session_end_date":"2026-11-20",
     "open":"20000.00","high":"20003.00","low":"19999.00","close":"%s",
     "volume":%d,"transactions":null,"dollar_volume":123456789012.12345678}
    """
        .formatted(windowStart, close, volume);
  }

  private static long nanos(Instant instant) {
    return Math.addExact(
        Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano());
  }

  private static String digest(Path file) {
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  private static void writeFile(Path path, String content) {
    try {
      Files.writeString(path, content);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
