package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.RawPage;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MassiveHistoricalProviderTest {
  private static final String PATH = "/futures/v1/aggs/NQZ6";
  private static final String CONTRACTS = "/futures/v1/contracts";
  private static final String SECRET = "secret-key-sentinel";
  private static final Instant START = Instant.parse("2026-12-15T18:00:00Z");
  private static final Instant END = START.plusSeconds(60);
  @TempDir Path dir;
  private final PacedRequestsTest.VirtualClock clock = new PacedRequestsTest.VirtualClock();
  private final AtomicLong monotonic = new AtomicLong();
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
  void resolvesHistoricalContractAsOfDate() {
    stub.responder =
        req -> {
          assertContractQuery(req.uri());
          return new StubMarketDataServer.Response(
              200,
              """
              {"request_id":"req-contract","status":"OK","results":[{
                "ticker":"MNQZ6","name":"MNQZ6 Future","product_code":"MNQ","group_code":"NQ",
                "trading_venue":"XCME","trade_tick_size":"0.25","settlement_tick_size":"0.25",
                "spread_tick_size":"0.01","first_trade_date":"2025-09-19",
                "last_trade_date":"2026-12-18","settlement_date":"2026-12-18",
                "active":true,"days_to_maturity":25,"max_order_quantity":1500,"min_order_quantity":1
              }]}
              """);
        };
    MassiveContract contract =
        provider.resolveContract(
            "MNQ", "MNQZ6", Instant.parse("2026-11-20T17:00:00Z"), deadline(600));
    assertEquals("MNQ", contract.productCode());
    assertEquals("MNQ", contract.root());
    assertEquals("NQ", contract.groupCode());
    assertEquals("MNQZ6", contract.ticker());
    assertEquals("XCME", contract.venue());
    assertEquals("MNQ|XCME|MNQZ6", contract.contractId());
    assertEquals(new BigDecimal("0.25"), contract.tickSize());
    assertEquals(new BigDecimal("2"), contract.multiplier());
    assertEquals("USD", contract.currency());
    assertEquals(LocalDate.parse("2025-09-19"), contract.firstTradeDate());
    assertEquals(LocalDate.parse("2026-12-18"), contract.lastTradeDate());
    assertEquals(LocalDate.parse("2026-12-18"), contract.settlementDate());
    assertEquals(LocalDate.parse("2026-11-20"), contract.asOfDate());
    assertTrue(contract.active());
    assertTrue(contract.tradeDates().contains(LocalDate.parse("2025-09-19")));
    assertTrue(contract.tradeDates().contains(LocalDate.parse("2026-12-18")));
    assertEquals(1, stub.requests.size());
  }

  @Test
  void contractLookupRejectsRootOnlyAndExpiredAsOfAndMissingMetadata() {
    assertMetadataUnknown(() ->
        provider.resolveContract("MNQ", " ", Instant.parse("2026-11-20T17:00:00Z"), deadline(600)));
    assertMetadataUnknown(() ->
        provider.resolveContract(
            "", "MNQZ6", Instant.parse("2026-11-20T17:00:00Z"), deadline(600)));
    stub.responder =
        req ->
            new StubMarketDataServer.Response(
                200,
                """
                {"request_id":"r","status":"OK","results":[{
                  "ticker":"MNQZ6","product_code":"MNQ","trading_venue":"XCME",
                  "trade_tick_size":"0.25","first_trade_date":"2025-09-19",
                  "last_trade_date":"2026-12-18","settlement_date":"2026-12-18","active":true
                }]}
                """);
    assertMetadataUnknown(() ->
        provider.resolveContract(
            "MNQ", "MNQZ6", Instant.parse("2026-12-21T17:00:00Z"), deadline(600)));
    stub.responder =
        req ->
            new StubMarketDataServer.Response(
                200,
                """
                {"request_id":"r","status":"OK","results":[{
                  "ticker":"MNQZ6","product_code":"MNQ","trading_venue":"XCME",
                  "first_trade_date":"2025-09-19","last_trade_date":"2026-12-18",
                  "settlement_date":"2026-12-18","active":true
                }]}
                """);
    assertMetadataUnknown(() ->
        provider.resolveContract(
            "MNQ", "MNQZ6", Instant.parse("2026-11-20T17:00:00Z"), deadline(600)));
    stub.responder =
        req ->
            new StubMarketDataServer.Response(
                200,
                "{\"request_id\":\"r\",\"status\":\"OK\",\"results\":[{\"ticker\":\"MNQZ6\"}]}");
    assertMetadataUnknown(() ->
        provider.resolveContract(
            "MNQ", "MNQZ6", Instant.parse("2026-11-20T17:00:00Z"), deadline(600)));
  }

  @Test
  void paginatesUntilContinuationExhausts() {
    String next = stub.origin() + PATH;
    stub.responder =
        req ->
            switch (stub.requests.size()) {
              case 1 -> page(next + "?cursor=2", 50_000);
              case 2 -> page(next + "?cursor=3", 1_000);
              default -> page(null, 1);
            };
    var first = provider.fetch(query(null, 600));
    assertEquals(next + "?cursor=2", first.continuation());
    var second = provider.fetch(query(first.continuation(), 600));
    assertEquals(next + "?cursor=3", second.continuation());
    assertNull(provider.fetch(query(second.continuation(), 600)).continuation());
    assertEquals(3, stub.requests.size());
    assertEquals("cursor=2", stub.requests.get(1).uri().getQuery());
    assertEquals("Bearer " + SECRET, stub.requests.getFirst().headers().getFirst("Authorization"));
  }

  @Test
  void fetchUsesMassiveQueryParametersAndSanitizesCredentialContinuation() {
    String next = stub.origin() + PATH + "?cursor=page2&apiKey=" + SECRET;
    stub.responder = req -> page(next, 1);
    RawPage first = provider.fetch(query(null, 600));
    String queryString = stub.requests.getFirst().uri().getQuery();
    assertTrue(queryString.contains("resolution=1min"));
    assertTrue(
        queryString.contains(
            "window_start.gte="
                + Math.addExact(
                    Math.multiplyExact(START.getEpochSecond(), 1_000_000_000L), START.getNano())));
    assertTrue(
        queryString.contains(
            "window_start.lt="
                + Math.addExact(
                    Math.multiplyExact(END.getEpochSecond(), 1_000_000_000L), END.getNano())));
    assertTrue(queryString.contains("sort=window_start.asc"));
    assertTrue(queryString.contains("limit=50000"));
    assertEquals(stub.origin() + PATH + "?cursor=page2", first.continuation());
    assertFalse(new String(first.body()).contains(SECRET));
    assertTrue(first.continuation().contains("cursor=page2"));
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
            stub.origin() + "/futures/v1/../../other",
            stub.origin() + PATH + "?cursor=" + SECRET)) {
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
        DateTimeFormatter.RFC_1123_DATE_TIME.format(start.plusSeconds(70).atOffset(ZoneOffset.UTC));
    stub.responder =
        req ->
            stub.requests.size() == 1
                ? new StubMarketDataServer.Response(503, "{}", "Retry-After", retryAt)
                : page(null, 0);
    var attempts = new AtomicInteger();
    assertEquals(
        RawPage.Status.OK, provider.fetch(query(null, 600), attempts::incrementAndGet).status());
    assertEquals(2, attempts.get());
    assertEquals(2, stub.requests.size());
    assertEquals(start.plusSeconds(70), clock.instant());
  }

  @Test
  void retryCannotStartWhenAttemptPermitIsDenied() {
    stub.responder = req -> new StubMarketDataServer.Response(500, "{}");
    var attempts = new AtomicInteger();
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
    var query = query(stub.origin() + PATH + "?cursor=2", 600);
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
        Arrays.stream(constructors)
            .anyMatch(c -> Arrays.equals(c.getParameterTypes(), new Class<?>[] {String.class})));
    assertTrue(
        Arrays.stream(constructors)
            .anyMatch(c ->
                Arrays.equals(c.getParameterTypes(), new Class<?>[] {String.class, Path.class})));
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

  private void assertMetadataUnknown(org.junit.jupiter.api.function.Executable action) {
    assertEquals(
        Category.MD_METADATA_UNKNOWN, assertThrows(AcquisitionException.class, action).category());
  }

  private void assertCategory(Category category, long seconds) {
    assertEquals(
        category,
        assertThrows(AcquisitionException.class, () -> provider.fetch(query(null, seconds)))
            .category());
  }

  private static void assertContractQuery(URI uri) {
    assertEquals(CONTRACTS, uri.getPath());
    String query = uri.getQuery();
    assertTrue(query.contains("product_code=MNQ"));
    assertTrue(query.contains("ticker=MNQZ6"));
    assertTrue(query.contains("date=2026-11-20"));
    assertTrue(query.contains("limit=1000"));
    assertTrue(query.contains("sort=ticker.asc"));
  }

  private Instant deadline(long seconds) {
    return clock.instant().plusSeconds(seconds);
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
    String results =
        rows == 0 ? "" : "{\"ticker\":\"NQZ6\"},".repeat(rows - 1) + "{\"ticker\":\"NQZ6\"}";
    return new StubMarketDataServer.Response(
        200,
        """
        {"request_id":"req","status":"OK","results":[%s],%s}
        """
            .formatted(
                results, cursor == null ? "\"next_url\":null" : "\"next_url\":\"" + cursor + "\""));
  }
}
