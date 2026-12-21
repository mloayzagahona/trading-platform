package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.DatasetStager;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.AcquisitionRunner;
import com.melg.trading.marketdata.acquisition.RawPageArchive;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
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
  private static final DatasetId DATASET = new DatasetId("dataset-1");
  private static final String PATH = "/futures/v1/aggs/MNQZ6";
  @TempDir Path dir;
  private final PacedRequestsTest.VirtualClock clock = new PacedRequestsTest.VirtualClock();
  private final AtomicLong monotonic = new AtomicLong();
  private StubMarketDataServer stub;

  @BeforeEach
  void start() throws Exception {
    stub = new StubMarketDataServer();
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
    Instant deadline = clock.instant().plusSeconds(3600);
    var plan =
        new AcquisitionPlan(
            "plan-mnq",
            deadline,
            START,
            END,
            Duration.ZERO,
            new PlannedRange(START, END),
            new PlannedRange(START, END),
            List.of(
                new ContractCandidate(
                    "MNQ",
                    "XCME",
                    "MNQ|XCME|MNQZ6",
                    "MNQZ6",
                    LocalDate.parse("2026-12-18"),
                    new BigDecimal("0.25"),
                    List.of(LocalDate.parse("2025-09-19"), LocalDate.parse("2026-12-18")))),
            "2026-11",
            "a".repeat(64),
            10,
            "fp-1",
            "massive",
            "acct-1",
            List.of(new OpenSession(LocalDate.parse("2026-11-20"), new PlannedRange(START, END))),
            5);
    var runner =
        new AcquisitionRunner(
            (scope, at) -> {},
            provider,
            new RawPageArchive(dir.resolve("acquisition")),
            new AcquisitionCheckpoint(dir.resolve("acquisition")),
            metadata -> new Stager(),
            dir.resolve("acquisition"),
            deadline,
            Clock.fixed(clock.instant(), ZoneOffset.UTC));
    var outcome = runner.collect(plan, DATASET);
    assertEquals(
        AcquisitionLifecycle.STAGED, outcome.state(), outcome.category() + outcome.reason());
    assertEquals(2, stub.requests.size());
    String secondQuery = stub.requests.get(1).uri().getQuery();
    assertEquals("cursor=2", secondQuery);
    assertFalse(stub.requests.getFirst().uri().getQuery().contains(SECRET));
    assertTrue(stub.requests.getFirst().uri().getQuery().contains("resolution=1min"));
    assertTrue(stub.requests.getFirst().uri().getQuery().contains("window_start.gte="));
    assertTrue(stub.requests.getFirst().uri().getQuery().contains("window_start.lt="));
    try (var files = Files.walk(dir.resolve("acquisition"))) {
      List<Path> paths = files.filter(Files::isRegularFile).toList();
      assertFalse(paths.isEmpty());
      for (Path path : paths) {
        assertFalse(Files.readString(path).contains(SECRET), path.toString());
      }
    }
  }

  private static StubMarketDataServer.Response response(String body) {
    return new StubMarketDataServer.Response(200, body);
  }

  private static String bar(long windowStart, String close, long volume) {
    return """
    {"ticker":"MNQZ6","window_start":%d,"session_end_date":"2026-11-20",
     "open":"20000.00","high":"20003.00","low":"19999.00","close":"%s",
     "volume":%d,"transactions":null,"dollar_volume":null}
    """
        .formatted(windowStart, close, volume);
  }

  private static long nanos(Instant instant) {
    return Math.addExact(
        Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano());
  }

  private static final class Stager implements DatasetStager {
    @Override
    public StagingResult stage(DatasetId id, Path artifact) {
      try {
        var manifest =
            JsonMapper.builder()
                .build()
                .readTree(Files.readAllBytes(artifact.resolve("manifest.json")));
        return StagingResult.staged(
            new StagedDataset(
                id,
                manifest.path("logicalDigest").asText(),
                new CoverageAssessment(3, 3, 0, 0, 0)));
      } catch (Exception e) {
        throw new AssertionError(e);
      }
    }

    @Override
    public StagingResult reconcile(DatasetId id, Path artifact) {
      throw new AssertionError();
    }
  }
}
