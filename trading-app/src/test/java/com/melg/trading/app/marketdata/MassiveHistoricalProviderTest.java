package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.RawPage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MassiveHistoricalProviderTest {
  private static final String PATH = "/futures/v1/aggs/NQZ6";
  private static final String SECRET = "secret-key-sentinel";
  private static final Instant START = Instant.parse("2026-12-15T18:00:00Z");
  private static final Instant END = START.plusSeconds(60);
  @TempDir Path dir;
  private final PacedRequestsTest.VirtualClock clock = new PacedRequestsTest.VirtualClock();
  private final java.util.concurrent.atomic.AtomicLong monotonic =
      new java.util.concurrent.atomic.AtomicLong();
  private StubMarketDataServer stub;
  private MassiveHistoricalProvider provider;

  @BeforeEach
  void start() throws Exception {
    stub = new StubMarketDataServer();
    Files.writeString(dir.resolve("history.json"), "{\"startsMillis\":[]}");
    provider =
        new MassiveHistoricalProvider(
            stub.origin(),
            SECRET,
            new PacedRequests(
                dir,
                clock,
                millis -> {
                  clock.advance(millis);
                  monotonic.addAndGet(millis * 1_000_000L);
                },
                monotonic::get));
  }

  @AfterEach
  void stop() {
    if (stub != null) stub.close();
  }

  @Test
  void paginatesUntilContinuationExhausts() {
    String next = stub.origin() + PATH;
    stub.responder =
        req ->
            switch (stub.requests.size()) {
              case 1 -> page(next + "?page=2", 50_000);
              case 2 -> page(next + "?page=3", 1_000);
              default -> page(null, 1);
            };
    var first = provider.fetch(query(null, 600));
    assertEquals(next + "?page=2", first.continuation());
    var second = provider.fetch(query(first.continuation(), 600));
    assertEquals(next + "?page=3", second.continuation());
    assertNull(provider.fetch(query(second.continuation(), 600)).continuation());
    assertEquals(3, stub.requests.size());
    assertEquals("page=2", stub.requests.get(1).uri().getQuery());
    assertEquals("Bearer " + SECRET, stub.requests.getFirst().headers().getFirst("Authorization"));
  }

  @Test
  void foreignContinuationAbortsRequest() {
    for (String cursor :
        List.of(
            "https://evil.example" + PATH,
            stub.origin().replace("//", "//user@") + PATH,
            stub.origin().replace("http:", "https:") + PATH,
            stub.origin() + "/other",
            stub.origin() + "/futures/v1/aggs/ESZ6",
            stub.origin() + "/futures/v1/aggs/NQZ6/extra",
            stub.origin() + "/futures/v1/../../other")) {
      stub.responder = req -> page(cursor, 0);
      int before = stub.requests.size();
      assertCategory(Category.MD_RESPONSE_INVALID, 600);
      assertEquals(before + 1, stub.requests.size());
    }
  }

  @Test
  void continuationFromForeignOriginIsRejected() {
    stub.responder = req -> page("http://127.0.0.1:1" + PATH, 0);
    assertCategory(Category.MD_RESPONSE_INVALID, 600);
    assertEquals(1, stub.requests.size());
  }

  @Test
  void twoHundredErrorPayloadFailsThePage() {
    stub.responder = req -> new StubMarketDataServer.Response(200, "{\"error\":\"bad\"}");
    assertCategory(Category.MD_RESPONSE_INVALID, 600);
  }

  @Test
  void retryAfterSeventySecondsIsHonoredWithinBudget() {
    stub.responder = req -> stub.requests.size() == 1 ? retry() : page(null, 0);
    var start = clock.instant();
    assertEquals(RawPage.Status.OK, provider.fetch(query(null, 600)).status());
    assertEquals(start.plusSeconds(70), clock.instant());
    assertEquals(2, stub.requests.size());
  }

  @Test
  void httpDateRetryConsumesTwoAttemptPermits() {
    var start = clock.instant();
    String retryAt =
        java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(
            start.plusSeconds(70).atOffset(java.time.ZoneOffset.UTC));
    stub.responder =
        req ->
            stub.requests.size() == 1
                ? new StubMarketDataServer.Response(503, "{}", "Retry-After", retryAt)
                : page(null, 0);
    var attempts = new java.util.concurrent.atomic.AtomicInteger();
    assertEquals(
        RawPage.Status.OK, provider.fetch(query(null, 600), attempts::incrementAndGet).status());
    assertEquals(2, attempts.get());
    assertEquals(2, stub.requests.size());
    assertEquals(start.plusSeconds(70), clock.instant());
  }

  @Test
  void retryCannotStartWhenAttemptPermitIsDenied() {
    stub.responder = req -> new StubMarketDataServer.Response(500, "{}");
    var attempts = new java.util.concurrent.atomic.AtomicInteger();
    var result =
        assertThrows(
            AcquisitionException.class,
            () ->
                provider.fetch(
                    query(null, 600),
                    () -> {
                      if (attempts.incrementAndGet() > 1) {
                        throw new AcquisitionException(Category.MD_BUDGET_DENIED, "No permit");
                      }
                    }));
    assertEquals(Category.MD_BUDGET_DENIED, result.category());
    assertEquals(1, stub.requests.size());
  }

  @Test
  void expiredCursorPreservesItsSafeStatusForBoundedRequery() {
    stub.responder = req -> new StubMarketDataServer.Response(410, "expired: " + SECRET);
    var query = query(stub.origin() + PATH + "?page=2", 600);
    var failed = provider.fetch(query);
    assertEquals(RawPage.Status.CURSOR_EXPIRED, failed.status());
    assertEquals(query.requestIdentity(), failed.requestIdentity());
    assertArrayEquals(new byte[0], failed.body());
  }

  @Test
  void retryAfterBeyondDeadlineDoesNotRetry() {
    stub.responder = req -> retry();
    assertCategory(Category.MD_DEADLINE, 30);
    assertEquals(1, stub.requests.size());
  }

  @Test
  void entitlementDenialStopsWithoutRetry() {
    stub.responder = req -> new StubMarketDataServer.Response(403, "{}");
    assertThrows(DataAccessDeniedException.class, () -> provider.fetch(query(null, 600)));
    assertEquals(1, stub.requests.size());
  }

  @Test
  void redirectIsNotFollowed() {
    stub.responder =
        req ->
            new StubMarketDataServer.Response(302, "{}", "Location", stub.origin() + "/elsewhere");
    assertCategory(Category.MD_RESPONSE_INVALID, 600);
    assertEquals(1, stub.requests.size());
  }

  @Test
  void productionConstructorExposesNoOriginOverride() {
    var constructors = MassiveHistoricalProvider.class.getConstructors();
    assertEquals(2, constructors.length);
    assertTrue(
        java.util.Arrays.stream(constructors)
            .anyMatch(c ->
                java.util.Arrays.equals(c.getParameterTypes(), new Class<?>[] {String.class})));
    assertTrue(
        java.util.Arrays.stream(constructors)
            .anyMatch(c ->
                java.util.Arrays.equals(
                    c.getParameterTypes(),
                    new Class<?>[] {String.class, java.nio.file.Path.class})));
  }

  @Test
  void credentialsNeverLeakIntoDiagnosticsOrHistory() throws Exception {
    stub.responder =
        req -> new StubMarketDataServer.Response(400, req.headers().getFirst("Authorization"));
    var error = assertThrows(AcquisitionException.class, () -> provider.fetch(query(null, 600)));
    assertFalse(error.toString().contains(SECRET));
    try (var files = Files.list(dir)) {
      for (Path file : files.toList()) assertFalse(Files.readString(file).contains(SECRET));
    }
  }

  private void assertCategory(Category category, long seconds) {
    assertEquals(
        category,
        assertThrows(AcquisitionException.class, () -> provider.fetch(query(null, seconds)))
            .category());
  }

  private MinuteQuery query(String cursor, long seconds) {
    return new MinuteQuery(
        "synthetic",
        "provider-contract-123",
        "NQZ6",
        START,
        END,
        cursor,
        clock.instant().plusSeconds(seconds));
  }

  private static StubMarketDataServer.Response retry() {
    return new StubMarketDataServer.Response(429, "{}", "Retry-After", "70");
  }

  private static StubMarketDataServer.Response page(String cursor, int rows) {
    return new StubMarketDataServer.Response(
        200,
        """
        {"ticker":"NQZ6","start":"%s","end":"%s","cursor":%s,"rows":[%s]}
        """
            .formatted(
                START,
                END,
                cursor == null ? "null" : '"' + cursor + '"',
                rows == 0 ? "" : "{},".repeat(rows - 1) + "{}"));
  }
}
