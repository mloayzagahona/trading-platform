package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.DiscoveryQuery;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.RawPage;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class MassiveHistoricalProviderTest {
  private static final String PATH = "/futures/v1/aggs/NQZ6";
  private static final String CONTRACTS = "/futures/v1/contracts";
  private static final String PRODUCTS = "/futures/v1/products";
  private static final String SECRET = "secret-key-sentinel";
  private static final JsonMapper JSON =
      JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
  private static final Instant START = Instant.parse("2026-12-15T18:00:00Z");
  private static final Instant END = START.plusSeconds(60);
  private static final Instant TP_AS_OF = Instant.parse("2026-11-20T17:00:00Z");
  private static final String VALID_CONTRACT =
      """
      {"request_id":"req-contract","status":"OK","results":[{
        "ticker":"MNQZ6","name":"MNQZ6 Future","product_code":"MNQ","group_code":"NQ",
        "trading_venue":"XCME","trade_tick_size":"0.25","settlement_tick_size":"0.25",
        "spread_tick_size":"0.01","first_trade_date":"2025-09-19",
        "last_trade_date":"2026-12-18","settlement_date":"2026-12-18",
        "active":true,"currency":"USD","multiplier":"2"
      }]}
      """;
  private static final String DISCOVER_CONTRACT =
      """
      {"request_id":"req-discover","status":"OK","results":[{
        "ticker":"NQZ6","product_code":"NQ","trading_venue":"XCME",
        "trade_tick_size":"0.25","first_trade_date":"2025-09-19",
        "last_trade_date":"2026-12-18","settlement_date":"2026-12-18",
        "active":true,"currency":"USD","multiplier":"20"
      }]}
      """;
  private static final String VALID_PRODUCT_ROW =
      """
      {"product_code":"MNQ","type":"single","trading_venue":"XCME",
       "trade_currency_code":"USD","unit_of_measure":"IPNT","unit_of_measure_qty":2}
      """;
  private static final String VALID_PRODUCT = productEnvelope(VALID_PRODUCT_ROW);
  @TempDir Path dir;
  private final PacedRequestsTest.VirtualClock clock = new PacedRequestsTest.VirtualClock();
  private final AtomicLong monotonic = new AtomicLong();
  private StubMarketDataServer stub;
  private PacedRequests paced;
  private MassiveHistoricalProvider provider;

  @BeforeEach
  void start() throws Exception {
    stub = new StubMarketDataServer();
    Files.writeString(dir.resolve("history.json"), "{\"startsMillis\":[]}");
    paced =
        new PacedRequests(
            dir,
            clock,
            millis -> {
              clock.advance(millis);
              monotonic.addAndGet(millis * 1_000_000L);
            },
            monotonic::get);
    provider = new MassiveHistoricalProvider(stub.origin(), SECRET, paced);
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
    assertEquals("MNQ|XCME|MNQZ6|2026-12-18", contract.contractId());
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
  void resolvesContractFromContinuedPage() {
    String next = stub.origin() + CONTRACTS + "?cursor=page2";
    String page1 =
        """
        {"request_id":"r","status":"OK","results":[{"ticker":"MNQZ5"}],"next_url":"%s"}
        """
            .formatted(next);
    stub.responder =
        req -> {
          if (stub.requests.size() == 1) {
            assertContractQuery(req.uri());
            return new StubMarketDataServer.Response(200, page1);
          }
          assertEquals(CONTRACTS, req.uri().getPath());
          assertEquals("cursor=page2", req.uri().getQuery());
          return new StubMarketDataServer.Response(200, VALID_CONTRACT);
        };
    var attempts = new AtomicInteger();
    MassiveContract contract =
        provider.resolveContract(
            "MNQ",
            "MNQZ6",
            Instant.parse("2026-11-20T17:00:00Z"),
            deadline(600),
            attempts::incrementAndGet);
    assertEquals("MNQZ6", contract.ticker());
    assertEquals(2, stub.requests.size());
    assertEquals(2, attempts.get());
  }

  @Test
  void contractLookupRejectsDuplicateContinuationCursor() {
    String cycle = stub.origin() + CONTRACTS + "?cursor=2";
    String body =
        VALID_CONTRACT.replace(
            "\"status\":\"OK\"", "\"status\":\"OK\",\"next_url\":\"" + cycle + "\"");
    stub.responder = req -> new StubMarketDataServer.Response(200, body);
    var error =
        assertThrows(
            AcquisitionException.class,
            () ->
                provider.resolveContract(
                    "MNQ", "MNQZ6", Instant.parse("2026-11-20T17:00:00Z"), deadline(600)));
    assertEquals(Category.MD_RESPONSE_INVALID, error.category());
    assertEquals(2, stub.requests.size());
  }

  @Test
  void contractContinuationWithMismatchedNonCursorParamIsRejectedBeforeRequest() {
    String next = stub.origin() + CONTRACTS + "?limit=1&cursor=page2";
    String body =
        VALID_CONTRACT.replace(
            "\"status\":\"OK\"", "\"status\":\"OK\",\"next_url\":\"" + next + "\"");
    stub.responder = req -> new StubMarketDataServer.Response(200, body);
    var error =
        assertThrows(
            AcquisitionException.class,
            () ->
                provider.resolveContract(
                    "MNQ", "MNQZ6", Instant.parse("2026-11-20T17:00:00Z"), deadline(600)));
    assertEquals(Category.MD_RESPONSE_INVALID, error.category());
    assertEquals(1, stub.requests.size());
  }

  @Test
  void contractLookupRejectsNonOkContinuedStatus() {
    String next = stub.origin() + CONTRACTS + "?cursor=page2";
    String page1 =
        """
        {"request_id":"r","status":"OK","results":[{"ticker":"MNQZ5"}],"next_url":"%s"}
        """
            .formatted(next);
    for (int status : List.of(400, 404, 410)) {
      stub.requests.clear();
      stub.responder =
          req ->
              stub.requests.size() == 1
                  ? new StubMarketDataServer.Response(200, page1)
                  : new StubMarketDataServer.Response(status, "{}");
      var error =
          assertThrows(
              AcquisitionException.class,
              () ->
                  provider.resolveContract(
                      "MNQ", "MNQZ6", Instant.parse("2026-11-20T17:00:00Z"), deadline(600)));
      assertEquals(Category.MD_RESPONSE_INVALID, error.category());
      assertEquals(2, stub.requests.size());
    }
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
  void redactedPageRetainsOriginalWireDigest() {
    String next = stub.origin() + PATH + "?cursor=page2&apiKey=" + SECRET;
    String raw =
        "{\"request_id\":\"req\",\"status\":\"OK\",\"results\":[{\"ticker\":\"NQZ6\"}],"
            + "\"next_url\":\""
            + next
            + "\"}";
    stub.responder = req -> new StubMarketDataServer.Response(200, raw);
    RawPage page = provider.fetch(query(null, 600));
    assertEquals(RawPage.ArchiveFormat.REDACTED_JSON_V1, page.archiveFormat());
    assertEquals(sha256(raw), page.originalResponseDigest());
    assertFalse(new String(page.body(), StandardCharsets.UTF_8).contains(SECRET));
    assertFalse(page.originalResponseDigest().contains(SECRET));
  }

  @Test
  void exactPageOmitsOriginalWireDigest() {
    String next = stub.origin() + PATH + "?cursor=page2";
    String raw =
        "{\"request_id\":\"req\",\"status\":\"OK\",\"results\":[{\"ticker\":\"NQZ6\"}],"
            + "\"next_url\":\""
            + next
            + "\"}";
    stub.responder = req -> new StubMarketDataServer.Response(200, raw);
    RawPage page = provider.fetch(query(null, 600));
    assertEquals(RawPage.ArchiveFormat.EXACT, page.archiveFormat());
    assertNull(page.originalResponseDigest());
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
  void continuationWithMismatchedNonCursorParamIsRejectedBeforeRequest() {
    String next = stub.origin() + PATH + "?limit=1&cursor=page2";
    stub.responder = req -> page(next, 1);
    assertCategory(Category.MD_RESPONSE_INVALID, 600);
    assertEquals(1, stub.requests.size());
  }

  @Test
  void continuationWithMatchingExplicitNonCursorParamIsAccepted() {
    String next = stub.origin() + PATH + "?limit=50000&cursor=page2";
    stub.responder = req -> stub.requests.size() == 1 ? page(next, 1) : page(null, 1);
    RawPage first = provider.fetch(query(null, 600));
    assertEquals(next, first.continuation());
    RawPage second = provider.fetch(query(first.continuation(), 600));
    assertNull(second.continuation());
    assertEquals(2, stub.requests.size());
    assertEquals("limit=50000&cursor=page2", stub.requests.get(1).uri().getQuery());
  }

  @Test
  void discoverRejectsDuplicateContinuationCursor() {
    String cycle = stub.origin() + CONTRACTS + "?cursor=2";
    String body =
        VALID_CONTRACT.replace(
            "\"status\":\"OK\"", "\"status\":\"OK\",\"next_url\":\"" + cycle + "\"");
    stub.responder = req -> new StubMarketDataServer.Response(200, body);
    var query =
        new DiscoveryQuery("synthetic", List.of("MNQ"), TP_AS_OF, clock.instant().plusSeconds(600));
    var error = assertThrows(AcquisitionException.class, () -> provider.discover(query));
    assertEquals(Category.MD_RESPONSE_INVALID, error.category());
    assertEquals(2, stub.requests.size());
  }

  @Test
  void discoverCanonicalContractIncludesCurrencyAndMultiplierForEachRoot() throws Exception {
    stub.responder =
        req -> {
          String root = queryParam(req.uri(), "product_code");
          return new StubMarketDataServer.Response(
              200,
              """
              {"request_id":"req-discover","status":"OK","results":[{
                "ticker":"%sZ6","product_code":"%s","trading_venue":"XCME",
                "trade_tick_size":"0.25","first_trade_date":"2025-09-19",
                "last_trade_date":"2026-12-18","settlement_date":"2026-12-18",
                "active":true
              }]}
              """
                  .formatted(root, root));
        };
    RawPage page =
        provider.discover(
            new DiscoveryQuery(
                "synthetic", List.of("NQ", "ES", "YM", "GC"), TP_AS_OF, deadline(600)));
    assertEquals(RawPage.Status.OK, page.status());
    JsonNode contracts = JSON.readTree(page.body()).path("contracts");
    assertEquals(4, contracts.size());
    var multipliers =
        Map.of(
            "NQ", "20",
            "ES", "50",
            "YM", "5",
            "GC", "100");
    var roots = new java.util.HashSet<String>();
    for (JsonNode contract : contracts) {
      String root = contract.path("root").asText();
      roots.add(root);
      assertEquals("USD", contract.path("currency").asText());
      assertEquals(multipliers.get(root), contract.path("multiplier").asText());
      assertFalse(contract.path("spread").asBoolean());
    }
    assertEquals(multipliers.keySet(), roots);
  }

  @Test
  void discoverRejectsContractsThatViolateCanonicalPolicy() {
    var query = new DiscoveryQuery("synthetic", List.of("NQ"), TP_AS_OF, deadline(600));
    List<String> invalid =
        List.of(
            DISCOVER_CONTRACT.replace("\"active\":true", "\"active\":false"),
            DISCOVER_CONTRACT.replace(
                "\"last_trade_date\":\"2026-12-18\"", "\"last_trade_date\":\"2026-10-18\""),
            DISCOVER_CONTRACT.replace("\"currency\":\"USD\"", "\"currency\":\"EUR\""),
            DISCOVER_CONTRACT.replace("\"multiplier\":\"20\"", "\"multiplier\":\"0\""),
            DISCOVER_CONTRACT.replace("\"multiplier\":\"20\"", "\"multiplier\":\"-1\""),
            DISCOVER_CONTRACT.replace("\"multiplier\":\"20\"", "\"multiplier\":\"bad\""),
            DISCOVER_CONTRACT.replace("\"product_code\":\"NQ\"", "\"product_code\":\"ES\""),
            DISCOVER_CONTRACT.replace(
                "\"first_trade_date\":\"2025-09-19\"", "\"first_trade_date\":\"2027-01-01\""));
    for (String body : invalid) {
      stub.responder = req -> new StubMarketDataServer.Response(200, body);
      assertMetadataUnknown(() -> provider.discover(query));
    }
  }

  @Test
  void discoverSkipsSpreadRowsAndKeepsOutrights() {
    stub.responder =
        req ->
            new StubMarketDataServer.Response(
                200,
                """
                {"request_id":"req-discover","status":"OK","results":[
                  {"ticker":"NQZ6","product_code":"NQ","trading_venue":"XCME",
                   "trade_tick_size":"0.25","first_trade_date":"2025-09-19",
                   "last_trade_date":"2026-12-18","settlement_date":"2026-12-18",
                   "active":true,"currency":"USD","multiplier":"20"},
                  {"ticker":"NQZ6-NQH7","product_code":"NQ","type":"spread",
                   "trading_venue":"XCME","trade_tick_size":"0.25",
                   "first_trade_date":"2025-09-19","last_trade_date":"2026-12-18",
                   "settlement_date":"2026-12-18","active":true}
                ]}
                """);
    RawPage page =
        provider.discover(new DiscoveryQuery("synthetic", List.of("NQ"), TP_AS_OF, deadline(600)));
    JsonNode contracts = JSON.readTree(page.body()).path("contracts");
    assertEquals(2, contracts.size());
    assertFalse(contracts.get(0).path("spread").asBoolean());
    assertEquals("NQZ6", contracts.get(0).path("ticker").asText());
    assertTrue(contracts.get(1).path("spread").asBoolean());
    assertEquals("NQ", contracts.get(1).path("root").asText());
  }

  @Test
  void discoverRejectsUnknownProductWithMissingMultiplier() {
    stub.responder =
        req ->
            new StubMarketDataServer.Response(
                200,
                DISCOVER_CONTRACT
                    .replace(
                        "\"ticker\":\"NQZ6\",\"product_code\":\"NQ\"",
                        "\"ticker\":\"CLZ6\",\"product_code\":\"CL\"")
                    .replace(",\"multiplier\":\"20\"", ""));
    var query = new DiscoveryQuery("synthetic", List.of("CL"), TP_AS_OF, deadline(600));
    assertMetadataUnknown(() -> provider.discover(query));
  }

  @Test
  void twoHundredErrorPayloadFailsThePage() {
    stub.responder = req -> new StubMarketDataServer.Response(200, "{\"error\":\"bad\"}");
    assertCategory(Category.MD_RESPONSE_INVALID, 600);
  }

  @Test
  void malformedJsonResponseIsInvalid() {
    stub.responder = req -> new StubMarketDataServer.Response(200, "{\"request_id\":");
    assertCategory(Category.MD_RESPONSE_INVALID, 600);
    assertEquals(1, stub.requests.size());
  }

  @Test
  void oversizedResponseBodyIsInvalid() {
    String body =
        "{\"request_id\":\"r\",\"status\":\"OK\",\"results\":[],\"pad\":\""
            + "x".repeat(64 * 1024 * 1024)
            + "\"}";
    stub.responder = req -> new StubMarketDataServer.Response(200, body);
    assertCategory(Category.MD_RESPONSE_INVALID, 600);
    assertEquals(1, stub.requests.size());
  }

  @Test
  void highPrecisionDollarVolumeSurvivesRedactionReserialization() {
    String next = stub.origin() + PATH + "?cursor=page2&apiKey=" + SECRET;
    stub.responder =
        req ->
            new StubMarketDataServer.Response(
                200,
                """
                {"request_id":"req","status":"OK","results":[{
                  "ticker":"NQZ6","window_start":1765821600000000000,
                  "open":"20000.00","high":"20003.00","low":"19999.00","close":"20001.00",
                  "volume":10,"transactions":null,"dollar_volume":123456789012.12345678
                }],"next_url":"%s"}
                """
                    .formatted(next));
    RawPage page = provider.fetch(query(null, 600));
    assertEquals(RawPage.ArchiveFormat.REDACTED_JSON_V1, page.archiveFormat());
    assertEquals(stub.origin() + PATH + "?cursor=page2", page.continuation());
    assertFalse(new String(page.body(), StandardCharsets.UTF_8).contains(SECRET));
    JsonNode body = JSON.readTree(page.body());
    assertEquals(
        new BigDecimal("123456789012.12345678"),
        body.path("results").get(0).path("dollar_volume").decimalValue());
    assertEquals(stub.origin() + PATH + "?cursor=page2", body.path("next_url").asText());
    assertEquals(1, stub.requests.size());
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
    for (int status : List.of(401, 403)) {
      int before = stub.requests.size();
      stub.responder = req -> new StubMarketDataServer.Response(status, "{}");
      assertThrows(DataAccessDeniedException.class, () -> provider.fetch(query(null, 600)));
      assertEquals(before + 1, stub.requests.size());
    }
  }

  @Test
  void transientReadTimeoutBeforeDeadlineRetriesWithShortIo() {
    var shortIo =
        new MassiveHistoricalProvider(stub.origin(), SECRET, paced, Duration.ofSeconds(1));
    stub.responder =
        req -> {
          if (stub.requests.size() == 1) {
            try {
              Thread.sleep(1_300);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
          return page(null, 0);
        };
    assertEquals(RawPage.Status.OK, shortIo.fetch(query(null, 600)).status());
    assertEquals(2, stub.requests.size());
  }

  @Test
  void deadlineLimitedReadTimeoutMapsToDeadlineWithoutRetry() {
    stub.responder =
        req -> {
          try {
            Thread.sleep(600);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          return page(null, 0);
        };
    var query =
        new MinuteQuery(
            "synthetic",
            "provider-contract-123",
            "NQZ6",
            START,
            END,
            null,
            clock.instant().plusMillis(250));
    assertEquals(
        Category.MD_DEADLINE,
        assertThrows(AcquisitionException.class, () -> provider.fetch(query)).category());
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

  @Test
  void resolveTpM1ContractValidatesProductAndReturnsContract() {
    respond(VALID_CONTRACT, VALID_PRODUCT);
    MassiveContract contract = resolveTpM1();
    assertEquals(2, stub.requests.size());
    StubMarketDataServer.Request contractRequest = stub.requests.get(0);
    assertEquals(CONTRACTS, contractRequest.uri().getPath());
    assertContractQuery(contractRequest.uri());
    StubMarketDataServer.Request productRequest = stub.requests.get(1);
    assertEquals(PRODUCTS, productRequest.uri().getPath());
    List<String> params = List.of(productRequest.uri().getQuery().split("&"));
    assertTrue(params.contains("product_code=MNQ"));
    assertTrue(params.contains("date=2026-11-20"));
    assertFalse(params.stream().anyMatch(p -> p.startsWith("limit=")));
    assertFalse(params.stream().anyMatch(p -> p.startsWith("sort=")));
    assertEquals("MNQ", contract.productCode());
    assertEquals("MNQZ6", contract.ticker());
    assertEquals("XCME", contract.venue());
    assertEquals(new BigDecimal("0.25"), contract.tickSize());
    assertEquals(new BigDecimal("2"), contract.multiplier());
    assertEquals("USD", contract.currency());
    assertEquals(LocalDate.parse("2025-09-19"), contract.firstTradeDate());
    assertEquals(LocalDate.parse("2026-12-18"), contract.lastTradeDate());
    assertEquals(LocalDate.parse("2026-12-18"), contract.settlementDate());
    assertEquals(LocalDate.parse("2026-11-20"), contract.asOfDate());
    assertEquals("MNQ|XCME|MNQZ6|2026-12-18", contract.contractId());
    assertTrue(contract.active());
  }

  @Test
  void resolveTpM1ContractRejectsInvalidContractResponses() {
    for (StubMarketDataServer.Response response :
        List.of(
            new StubMarketDataServer.Response(400, "{}"),
            new StubMarketDataServer.Response(
                200, VALID_CONTRACT.replace("\"status\":\"OK\"", "\"status\":\"ERROR\"")),
            new StubMarketDataServer.Response(200, "[]"),
            new StubMarketDataServer.Response(200, "{}"))) {
      stub.responder = req -> response;
      var error = assertThrows(AcquisitionException.class, () -> resolveTpM1());
      assertEquals(Category.MD_RESPONSE_INVALID, error.category());
    }
  }

  @Test
  void resolveTpM1ContractRejectsPaginatedProductMetadata() {
    String next = stub.origin() + PRODUCTS + "?cursor=2";
    String product =
        VALID_PRODUCT.replace(
            "\"status\":\"OK\"", "\"status\":\"OK\",\"next_url\":\"" + next + "\"");
    assertTpM1MetadataUnknown(VALID_CONTRACT, product);
  }

  @Test
  void resolveTpM1ContractRejectsInvalidProductResponses() {
    stub.responder =
        req ->
            new StubMarketDataServer.Response(
                req.uri().getPath().equals(CONTRACTS) ? 200 : 422,
                req.uri().getPath().equals(CONTRACTS) ? VALID_CONTRACT : "{}");
    var rawError = assertThrows(AcquisitionException.class, () -> resolveTpM1());
    assertEquals(Category.MD_RESPONSE_INVALID, rawError.category());
    assertTpM1Invalid(
        VALID_CONTRACT, VALID_PRODUCT.replace("\"status\":\"OK\"", "\"status\":\"ERROR\""));
    assertTpM1Invalid(VALID_CONTRACT, "{\"request_id\":\"r\",\"status\":\"OK\",\"results\":{}}");
    assertTpM1Invalid(
        VALID_CONTRACT, "{\"request_id\":\"r\",\"status\":\"OK\",\"results\":\"bad\"}");
  }

  @Test
  void resolveTpM1ContractRejectsMissingOrAmbiguousMnqProductRow() {
    assertTpM1MetadataUnknown(
        VALID_CONTRACT, VALID_PRODUCT.replace("\"type\":\"single\"", "\"type\":\"spread\""));
    assertTpM1MetadataUnknown(
        VALID_CONTRACT,
        VALID_PRODUCT.replace("\"product_code\":\"MNQ\"", "\"product_code\":\"NQ\""));
    assertTpM1MetadataUnknown(
        VALID_CONTRACT, productEnvelope(VALID_PRODUCT_ROW + "," + VALID_PRODUCT_ROW));
    assertTpM1MetadataUnknown(VALID_CONTRACT, productEnvelope(""));
  }

  @Test
  void resolveTpM1ContractRejectsProductMetadataMismatches() {
    List<String> products =
        List.of(
            VALID_PRODUCT.replace("\"trading_venue\":\"XCME\"", "\"trading_venue\":\"CME\""),
            VALID_PRODUCT.replace(
                "\"trade_currency_code\":\"USD\"", "\"trade_currency_code\":\"EUR\""),
            VALID_PRODUCT.replace("\"unit_of_measure\":\"IPNT\"", "\"unit_of_measure\":\"BUSHEL\""),
            VALID_PRODUCT.replace("\"unit_of_measure_qty\":2", "\"unit_of_measure_qty\":3"),
            VALID_PRODUCT.replace("\"unit_of_measure_qty\":2", "\"unit_of_measure_qty\":\"two\""),
            VALID_PRODUCT.replace("\"unit_of_measure_qty\":2", "\"unit_of_measure_qty\":0"),
            VALID_PRODUCT.replace("\"unit_of_measure_qty\":2", "\"unit_of_measure_qty\":-1"));
    for (String product : products) assertTpM1MetadataUnknown(VALID_CONTRACT, product);
  }

  @Test
  void resolveTpM1ContractRejectsContractMetadataMismatches() {
    List<String> contracts =
        List.of(
            VALID_CONTRACT.replace("\"trading_venue\":\"XCME\"", "\"trading_venue\":\"CME\""),
            VALID_CONTRACT.replace("\"currency\":\"USD\"", "\"currency\":\"usd\""),
            VALID_CONTRACT.replace("\"multiplier\":\"2\"", "\"multiplier\":\"3\""),
            VALID_CONTRACT.replace("\"trade_tick_size\":\"0.25\"", "\"trade_tick_size\":\"0.5\""),
            VALID_CONTRACT.replace(
                "\"first_trade_date\":\"2025-09-19\"", "\"first_trade_date\":\"2025-09-18\""),
            VALID_CONTRACT.replace(
                "\"last_trade_date\":\"2026-12-18\"", "\"last_trade_date\":\"2026-12-17\""),
            VALID_CONTRACT.replace(
                "\"settlement_date\":\"2026-12-18\"", "\"settlement_date\":\"2026-12-19\""));
    for (String contract : contracts) assertTpM1MetadataUnknown(contract, VALID_PRODUCT);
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

  private void respond(String contractBody, String productBody) {
    stub.responder =
        req ->
            new StubMarketDataServer.Response(
                200, req.uri().getPath().equals(CONTRACTS) ? contractBody : productBody);
  }

  private MassiveContract resolveTpM1() {
    return provider.resolveTpM1Contract(TP_AS_OF, deadline(600), () -> {});
  }

  private void assertTpM1MetadataUnknown(String contractBody, String productBody) {
    respond(contractBody, productBody);
    assertMetadataUnknown(this::resolveTpM1);
  }

  private void assertTpM1Invalid(String contractBody, String productBody) {
    respond(contractBody, productBody);
    assertEquals(
        Category.MD_RESPONSE_INVALID,
        assertThrows(AcquisitionException.class, this::resolveTpM1).category());
  }

  private static String productEnvelope(String rows) {
    return "{\"request_id\":\"req-product\",\"status\":\"OK\",\"results\":[" + rows + "]}";
  }

  private static String queryParam(URI uri, String name) {
    for (String pair : uri.getQuery().split("&")) {
      int separator = pair.indexOf('=');
      if (separator > 0 && pair.substring(0, separator).equals(name)) {
        return pair.substring(separator + 1);
      }
    }
    throw new AssertionError("Missing query parameter: " + name);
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

  private static String sha256(String text) {
    try {
      return java.util.HexFormat.of()
          .formatHex(
              java.security.MessageDigest.getInstance("SHA-256")
                  .digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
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
