package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.DatasetStager;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeInventory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class MassiveAcquisitionStubTest {
  private static final String SECRET = "secret-key-sentinel";
  private static final Instant START = Instant.parse("2026-11-20T14:00:00Z");
  private static final Instant END = START.plusSeconds(180);
  private static final DatasetId DATASET = new DatasetId("aaaa0000-0000-0000-0000-000000000001");
  private static final String PATH = "/futures/v1/aggs/MNQZ6";
  private static final String RIGHTS_REFERENCE = "rights-ref-1";
  @TempDir Path dir;
  private final PacedRequestsTest.VirtualClock clock = new PacedRequestsTest.VirtualClock();
  private final AtomicLong monotonic = new AtomicLong();
  private StubMarketDataServer stub;
  private Stager stager;

  @BeforeEach
  void start() throws Exception {
    stub = new StubMarketDataServer();
    stager = new Stager();
    Files.writeString(dir.resolve("history.json"), "{\"startsMillis\":[]}");
  }

  @AfterEach
  void stop() {
    if (stub != null) stub.close();
  }

  @Test
  void fetchesActualMassivePagesThroughArchiveCheckpointAndCanonicalStaging() throws Exception {
    long firstPage = nanos(START);
    long secondPage = nanos(START.plusSeconds(120));
    stub.responder =
        req ->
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
                              PATH,
                              SECRET));
              default ->
                  response(
                      """
                      {"request_id":"r2","status":"OK","results":[%s]}
                      """
                          .formatted(bar(secondPage, "20002.00", 12)));
            };
    var outcome = acquisition(Origin.LICENSED).collect(request(), purge());
    assertEquals(
        AcquisitionLifecycle.STAGED, outcome.state(), outcome.category() + outcome.reason());
    assertEquals(RIGHTS_REFERENCE, stager.rightsReference);
    assertEquals("massive", stager.rightsSource);
    assertEquals("acct-1", stager.rightsAccount);
    assertEquals(4, stub.requests.size());
    assertEquals("/futures/v1/contracts", stub.requests.getFirst().uri().getPath());
    assertEquals("/futures/v1/products", stub.requests.get(1).uri().getPath());
    String secondQuery = stub.requests.get(3).uri().getQuery();
    assertEquals("cursor=2", secondQuery);
    String firstQuery = stub.requests.get(2).uri().getQuery();
    assertFalse(firstQuery.contains(SECRET));
    assertTrue(firstQuery.contains("resolution=1min"));
    assertTrue(firstQuery.contains("window_start.gte=" + nanos(START)));
    assertTrue(firstQuery.contains("window_start.lt=" + nanos(END)));
    try (var files = Files.walk(dir.resolve("acquisition"))) {
      List<Path> paths = files.filter(Files::isRegularFile).toList();
      assertFalse(paths.isEmpty());
      for (Path path : paths) {
        assertFalse(Files.readString(path).contains(SECRET), path.toString());
      }
      assertTrue(
          paths.stream()
              .filter(path -> path.getParent().getFileName().toString().length() == 64)
              .anyMatch(MassiveAcquisitionStubTest::redactedArchive));
    }
  }

  @Test
  void syntheticOriginCannotStartLicensedCollection() throws Exception {
    assertEquals(
        AcquisitionLifecycle.AUTH_BLOCKED,
        acquisition(Origin.SYNTHETIC).collect(request(), purge()).state());
    assertTrue(stub.requests.isEmpty());
    assertFalse(Files.exists(dir.resolve("acquisition")));
  }

  @Test
  void directUseRejectsInvalidRequestInputs() throws Exception {
    var base = request();
    var blankAccount =
        new TpM1Acquisition.Request(
            base.datasetId(),
            "  ",
            base.calendarFile(),
            base.calendarDigest(),
            base.tradingDates(),
            base.metadataAsOf(),
            base.deadline(),
            base.maxAttempts(),
            base.rightsReference());
    var outcome = acquisition(Origin.LICENSED).collect(blankAccount, purge());
    assertEquals(AcquisitionLifecycle.FAILED, outcome.state());
    assertEquals("MD_PLAN_INVALID", outcome.category());
    var nonUuidDataset =
        new TpM1Acquisition.Request(
            new DatasetId("dataset-1"),
            base.account(),
            base.calendarFile(),
            base.calendarDigest(),
            base.tradingDates(),
            base.metadataAsOf(),
            base.deadline(),
            base.maxAttempts(),
            base.rightsReference());
    var second = acquisition(Origin.LICENSED).collect(nonUuidDataset, purge());
    assertEquals(AcquisitionLifecycle.FAILED, second.state());
    assertEquals("MD_PLAN_INVALID", second.category());
    assertTrue(stub.requests.isEmpty());
  }

  @Test
  void pinnedCalendarReloadFailureFailsClosedAsPlanInvalid() throws Exception {
    Path calendar = dir.resolve("calendar.yaml");
    Files.writeString(
        calendar,
        """
        id: CME
        version: fixture
        exchangeTimeZone: America/New_York
        sessions:
          - tradingDay: 2026-11-20
            intervals:
              - open: 2026-11-20T09:00:00-05:00
                close: 2026-11-20T09:03:00-05:00
        """);
    var request =
        new TpM1Acquisition.Request(
            DATASET,
            "acct-1",
            calendar,
            "0".repeat(64),
            List.of(LocalDate.parse("2026-11-20")),
            START,
            clock.instant().plusSeconds(600),
            8,
            RIGHTS_REFERENCE);
    var outcome = acquisition(Origin.LICENSED).collect(request, purge());
    assertEquals(AcquisitionLifecycle.FAILED, outcome.state());
    assertEquals("MD_PLAN_INVALID", outcome.category());
    assertEquals("Pinned calendar rejected", outcome.reason());
    assertTrue(stub.requests.isEmpty());
  }

  private TpM1Acquisition acquisition(Origin origin) {
    var provider =
        new MassiveHistoricalProvider(
            stub.origin(),
            SECRET,
            new PacedRequests(
                dir.resolve("budget"),
                clock,
                millis -> {
                  clock.advance(millis);
                  monotonic.addAndGet(millis * 1_000_000L);
                },
                monotonic::get));
    var entitlement =
        new EntitlementGate(
            scope -> origin,
            (scope, now) ->
                Optional.of(
                    new EntitlementEvidence(
                        "synthetic-test-approval",
                        "acct-1",
                        "massive",
                        Set.of(Operation.ACQUIRE, Operation.STORE),
                        Set.of(DATASET.value()),
                        new PlannedRange(START, END),
                        START,
                        START.plusSeconds(3_000_000),
                        true)));
    return new TpM1Acquisition(
        provider, entitlement, metadata -> stager, dir.resolve("acquisition"), clock);
  }

  private TpM1Acquisition.Request request() throws Exception {
    Path calendar = dir.resolve("calendar.yaml");
    Files.writeString(
        calendar,
        """
        id: CME
        version: fixture
        exchangeTimeZone: America/New_York
        sessions:
          - tradingDay: 2026-11-20
            intervals:
              - open: 2026-11-20T09:00:00-05:00
                close: 2026-11-20T09:03:00-05:00
        """);
    String digest =
        HexFormat.of()
            .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(calendar)));
    return new TpM1Acquisition.Request(
        DATASET,
        "acct-1",
        calendar,
        digest,
        List.of(LocalDate.parse("2026-11-20")),
        START,
        clock.instant().plusSeconds(600),
        8,
        RIGHTS_REFERENCE);
  }

  private PurgeEvidence purge() {
    return new PurgeEvidence(
        DATASET,
        clock.instant(),
        java.util.Arrays.stream(PurgeInventory.Kind.values())
            .map(kind ->
                new PurgeEvidence.LocationResult(
                    kind.name(), kind, PurgeEvidence.Outcome.REMOVED, null))
            .toList());
  }

  private static boolean redactedArchive(Path path) {
    try {
      return Files.readString(path).contains("REDACTED_JSON_V1");
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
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

  private static final class Stager implements DatasetStager {
    private String rightsReference;
    private String rightsSource;
    private String rightsAccount;

    @Override
    public StagingResult stage(DatasetId id, Path artifact) {
      try {
        var manifest =
            JsonMapper.builder()
                .build()
                .readTree(Files.readAllBytes(artifact.resolve("manifest.json")));
        rightsReference = requiredText(manifest, "rights_reference");
        rightsSource = requiredText(manifest, "rights_source");
        rightsAccount = requiredText(manifest, "rights_account");
        return StagingResult.staged(
            new StagedDataset(
                id,
                manifest.path("logicalDigest").asText(),
                new CoverageAssessment(3, 3, 0, 0, 0, 0L)));
      } catch (Exception e) {
        throw new AssertionError(e);
      }
    }

    private static String requiredText(tools.jackson.databind.JsonNode manifest, String field) {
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
}
