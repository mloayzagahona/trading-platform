package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.ScheduleQuery;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.marketdata.acquisition.AcquisitionPlanner;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class MassiveSchedulesTest {
  private static final String SCHEDULES = "/futures/v1/schedules";
  private static final String CONTRACTS = "/futures/v1/contracts";
  private static final String SECRET = "secret-key-sentinel";
  private static final Instant START = Instant.parse("2026-09-01T05:00:00Z");
  private static final Instant END = Instant.parse("2026-12-31T05:00:00Z");
  private static final JsonMapper JSON = JsonMapper.builder().build();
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
  void mapsRealShapedMnqEventsAndCollapsesDuplicates() throws Exception {
    String[] split = {
      row("MNQ", "2026-11-27", "pre_open", "2026-11-25T22:45:00Z"),
      row("MNQ", "2026-11-27", "open", "2026-11-25T23:00:00Z"),
      row("MNQ", "2026-11-27", "pre_open", "2026-11-26T18:00:00Z"),
      row("MNQ", "2026-11-27", "open", "2026-11-26T23:00:00Z"),
      row("MNQ", "2026-11-27", "close", "2026-11-27T18:15:00Z")
    };
    String[] single = {
      row("MNQ", "2026-12-24", "pre_open", "2026-12-23T22:45:00Z"),
      row("MNQ", "2026-12-24", "open", "2026-12-23T23:00:00Z"),
      row("MNQ", "2026-12-24", "close", "2026-12-24T18:15:00Z")
    };
    stub.responder =
        req -> {
          var rows = new ArrayList<String>();
          for (String row : split) {
            rows.add(row);
            rows.add(row);
          }
          for (String row : single) {
            rows.add(row);
            rows.add(row);
          }
          return response(rows.toArray(String[]::new));
        };
    RawPage page = provider.schedules(query(List.of("MNQ")));
    assertEquals(RawPage.Status.OK, page.status());
    assertNull(page.continuation());
    String raw = new String(page.body(), StandardCharsets.UTF_8);
    assertFalse(raw.contains("req-id"));
    assertFalse(raw.contains(SECRET));
    JsonNode body = JSON.readTree(page.body());
    String version = body.path("version").asText();
    String hash = body.path("hash").asText();
    assertFalse(version.isBlank());
    assertTrue(hash.matches("[0-9a-f]{64}"));
    assertEquals("massive-schedules-" + hash.substring(0, 16), version);
    JsonNode products = body.path("products");
    assertEquals(1, products.size());
    assertEquals("MNQ", products.get(0).path("root").asText());
    JsonNode sessions = products.get(0).path("sessions");
    assertEquals(3, sessions.size());
    assertSession(sessions.get(0), "2026-11-27", "2026-11-25T23:00:00Z", "2026-11-26T18:00:00Z");
    assertSession(sessions.get(1), "2026-11-27", "2026-11-26T23:00:00Z", "2026-11-27T18:15:00Z");
    assertSession(sessions.get(2), "2026-12-24", "2026-12-23T23:00:00Z", "2026-12-24T18:15:00Z");

    stub.responder =
        req ->
            response(
                row("MNQ", "2026-12-24", "close", "2026-12-24T18:15:00Z"),
                row("MNQ", "2026-12-24", "open", "2026-12-23T23:00:00Z"),
                row("MNQ", "2026-12-24", "pre_open", "2026-12-23T22:45:00Z"),
                row("MNQ", "2026-11-27", "close", "2026-11-27T18:15:00Z"),
                row("MNQ", "2026-11-27", "open", "2026-11-26T23:00:00Z"),
                row("MNQ", "2026-11-27", "pre_open", "2026-11-26T18:00:00Z"),
                row("MNQ", "2026-11-27", "open", "2026-11-25T23:00:00Z"),
                row("MNQ", "2026-11-27", "pre_open", "2026-11-25T22:45:00Z"));
    RawPage unique = provider.schedules(query(List.of("MNQ")));
    assertArrayEquals(page.body(), unique.body());
  }

  @Test
  void queriesEachRootSeparatelyWithExpectedScheduleParameters() throws Exception {
    stub.responder =
        req -> {
          String root = queryParams(req.uri(), "product_code").getFirst();
          assertEquals(SCHEDULES, req.uri().getPath());
          assertEquals(List.of("1000"), queryParams(req.uri(), "limit"));
          assertEquals(List.of("session_end_date.asc"), queryParams(req.uri(), "sort"));
          assertEquals(List.of("2026-09-01"), queryParams(req.uri(), "session_end_date.gte"));
          assertEquals(List.of("2026-12-31"), queryParams(req.uri(), "session_end_date.lte"));
          assertEquals("Bearer " + SECRET, req.headers().getFirst("Authorization"));
          return response(
              row(root, "2026-11-27", "pre_open", "2026-11-25T22:45:00Z"),
              row(root, "2026-11-27", "open", "2026-11-25T23:00:00Z"),
              row(root, "2026-11-27", "pre_open", "2026-11-26T18:00:00Z"),
              row(root, "2026-11-27", "open", "2026-11-26T23:00:00Z"),
              row(root, "2026-11-27", "close", "2026-11-27T18:15:00Z"));
        };
    RawPage page = provider.schedules(query(List.of("NQ", "ES")));
    assertEquals(2, stub.requests.size());
    assertEquals(List.of("NQ"), queryParams(stub.requests.get(0).uri(), "product_code"));
    assertEquals(List.of("ES"), queryParams(stub.requests.get(1).uri(), "product_code"));
    JsonNode products = JSON.readTree(page.body()).path("products");
    assertEquals(2, products.size());
    assertEquals("ES", products.get(0).path("root").asText());
    assertEquals("NQ", products.get(1).path("root").asText());
    for (JsonNode product : products) assertEquals(2, product.path("sessions").size());
  }

  @Test
  void followsValidatedNextUrlAcrossPagesAndCallsBeforeAttemptPerRequest() throws Exception {
    String next = stub.origin() + SCHEDULES + "?cursor=page2&apiKey=" + SECRET;
    stub.responder =
        req ->
            stub.requests.size() == 1
                ? responseWithNext(
                    next,
                    row("MNQ", "2026-11-27", "pre_open", "2026-11-25T22:45:00Z"),
                    row("MNQ", "2026-11-27", "open", "2026-11-25T23:00:00Z"))
                : response(
                    row("MNQ", "2026-11-27", "pre_open", "2026-11-26T18:00:00Z"),
                    row("MNQ", "2026-11-27", "open", "2026-11-26T23:00:00Z"),
                    row("MNQ", "2026-11-27", "close", "2026-11-27T18:15:00Z"));
    var attempts = new AtomicInteger();
    RawPage page = provider.schedules(query(List.of("MNQ")), attempts::incrementAndGet);
    assertEquals(2, stub.requests.size());
    assertEquals(2, attempts.get());
    assertEquals("cursor=page2", stub.requests.get(1).uri().getQuery());
    assertEquals("Bearer " + SECRET, stub.requests.get(1).headers().getFirst("Authorization"));
    assertNull(page.continuation());
    assertFalse(new String(page.body(), StandardCharsets.UTF_8).contains(SECRET));
    JsonNode sessions = JSON.readTree(page.body()).path("products").get(0).path("sessions");
    assertEquals(2, sessions.size());
    assertSession(sessions.get(0), "2026-11-27", "2026-11-25T23:00:00Z", "2026-11-26T18:00:00Z");
    assertSession(sessions.get(1), "2026-11-27", "2026-11-26T23:00:00Z", "2026-11-27T18:15:00Z");
  }

  @Test
  void rejectsCursorCyclesAndForeignContinuations() {
    String cycle = stub.origin() + SCHEDULES + "?cursor=2";
    stub.responder =
        req ->
            responseWithNext(cycle, row("MNQ", "2026-09-08", "pre_open", "2026-09-06T22:45:00Z"));
    assertCategory(Category.MD_RESPONSE_INVALID);
    assertEquals(2, stub.requests.size());
    int before = stub.requests.size();
    for (String next :
        List.of(
            "https://evil.example" + SCHEDULES + "?cursor=2",
            stub.origin() + "/futures/v1/aggs/NQZ6?cursor=2",
            stub.origin() + SCHEDULES + "?cursor=" + SECRET)) {
      stub.responder =
          req ->
              responseWithNext(next, row("MNQ", "2026-09-08", "pre_open", "2026-09-06T22:45:00Z"));
      assertCategory(Category.MD_RESPONSE_INVALID);
      int after = stub.requests.size();
      assertEquals(before + 1, after);
      before = after;
    }
  }

  @Test
  void rejectsUnknownEventsAndMalformedScheduleStructure() {
    List<List<String>> cases =
        List.of(
            List.of(
                row("MNQ", "2026-09-08", "pre_open", "2026-09-06T22:45:00Z"),
                row("MNQ", "2026-09-08", "open", "2026-09-06T23:00:00Z"),
                row("MNQ", "2026-09-08", "settlement", "2026-09-08T21:00:00Z")),
            List.of(
                row("MNQ", "2026-09-08", "pre_open", "2026-09-06T22:45:00Z"),
                row("MNQ", "2026-09-08", "open", "2026-09-06T23:00:00Z")),
            List.of(
                row("MNQ", "2026-09-08", "pre_open", "2026-09-06T22:45:00Z"),
                row("MNQ", "2026-09-08", "open", "2026-09-06T23:00:00Z"),
                row("MNQ", "2026-09-08", "open", "2026-09-07T23:00:00Z"),
                row("MNQ", "2026-09-08", "close", "2026-09-08T21:00:00Z")),
            List.of(
                row("MNQ", "2026-09-08", "open", "2026-09-06T23:00:00Z"),
                row("MNQ", "2026-09-08", "close", "2026-09-08T21:00:00Z")),
            List.of(
                row("MNQ", "2026-09-08", "pre_open", "2026-09-06T22:45:00Z"),
                row("MNQ", "2026-09-08", "open", "2026-09-06T23:00:00Z"),
                row("MNQ", "2026-09-08", "close", "2026-09-06T23:00:00Z")),
            List.of(
                row("MNQ", "2026-99-99", "pre_open", "2026-09-06T22:45:00Z"),
                row("MNQ", "2026-99-99", "open", "2026-09-06T23:00:00Z"),
                row("MNQ", "2026-99-99", "close", "2026-09-08T21:00:00Z")),
            List.of(
                row("MNQ", "2026-09-08", "pre_open", "not-a-timestamp"),
                row("MNQ", "2026-09-08", "open", "2026-09-06T23:00:00Z"),
                row("MNQ", "2026-09-08", "close", "2026-09-08T21:00:00Z")),
            List.of(
                row("ES", "2026-09-08", "pre_open", "2026-09-06T22:45:00Z"),
                row("ES", "2026-09-08", "open", "2026-09-06T23:00:00Z"),
                row("ES", "2026-09-08", "close", "2026-09-08T21:00:00Z")),
            List.of(
                row("MNQ", "2026-09-01", "pre_open", "2026-09-01T10:00:00Z"),
                row("MNQ", "2026-09-01", "open", "2026-09-01T10:05:00Z"),
                row("MNQ", "2026-09-01", "close", "2026-09-01T20:00:00Z"),
                row("MNQ", "2026-09-02", "pre_open", "2026-09-01T18:55:00Z"),
                row("MNQ", "2026-09-02", "open", "2026-09-01T19:00:00Z"),
                row("MNQ", "2026-09-02", "close", "2026-09-02T19:00:00Z")));
    int index = 0;
    for (List<String> rows : cases) {
      int caseIndex = index++;
      stub.responder = req -> response(rows.toArray(String[]::new));
      var error =
          assertThrows(
              AcquisitionException.class,
              () -> provider.schedules(query(List.of("MNQ"))),
              "case " + caseIndex + ": " + rows);
      assertEquals(Category.MD_SCHEDULE_UNKNOWN, error.category(), "case " + caseIndex);
    }
    stub.responder =
        req -> new StubMarketDataServer.Response(200, "{\"status\":\"OK\",\"results\":[42]}");
    assertCategory(Category.MD_SCHEDULE_UNKNOWN);
  }

  @Test
  void rejectsInvalidEnvelopeShape() {
    for (String body :
        List.of(
            "{\"status\":\"ERROR\",\"results\":[]}",
            "{\"status\":\"OK\"}",
            "{\"status\":\"OK\",\"results\":\"bad\"}",
            "not-json")) {
      stub.responder = req -> new StubMarketDataServer.Response(200, body);
      assertCategory(Category.MD_RESPONSE_INVALID);
    }
  }

  @Test
  void canonicalScheduleIsAcceptedByAcquisitionPlanner() {
    stub.responder =
        req -> {
          String root = queryParams(req.uri(), "product_code").getFirst();
          if (req.uri().getPath().equals(CONTRACTS)) {
            return new StubMarketDataServer.Response(
                200,
                """
                {"status":"OK","results":[{
                  "ticker":"%sZ6","product_code":"%s","trading_venue":"XCME",
                  "trade_tick_size":"0.25","first_trade_date":"2025-09-19",
                  "last_trade_date":"2026-12-18","settlement_date":"2026-12-18",
                  "active":true
                }]}
                """
                    .formatted(root, root));
          }
          return response(dailyRows(root).toArray(String[]::new));
        };
    Instant asOf = Instant.parse("2026-12-18T21:00:00Z");
    var planner =
        new AcquisitionPlanner(
            (scope, now) -> {},
            Clock.fixed(asOf, ZoneOffset.UTC),
            asOf.plus(Duration.ofDays(1)),
            "synthetic",
            "acct-1",
            "rights-ref-1",
            plannerCalendar());
    var plan = planner.freeze(asOf, Duration.ofHours(4), provider);
    assertEquals(4, plan.candidates().size());
    assertEquals(Instant.parse("2026-10-11T18:00:00Z"), plan.windowStart());
    assertEquals(Instant.parse("2026-12-17T17:00:00Z"), plan.windowEnd());
    assertEquals(Instant.parse("2026-08-11T22:00:00Z"), plan.requestedCoverage().startInclusive());
  }

  private static YamlExchangeCalendar plannerCalendar() {
    return new YamlExchangeCalendar(
        "CME",
        "test-calendar",
        ZoneId.of("America/New_York"),
        Set.of(),
        List.of(
            calendarSession(
                "2026-08-12",
                Instant.parse("2026-08-11T22:00:00Z"),
                Instant.parse("2026-08-12T21:00:00Z")),
            calendarSession(
                "2026-10-12",
                Instant.parse("2026-10-11T18:00:00Z"),
                Instant.parse("2026-10-12T17:00:00Z")),
            calendarSession(
                "2026-12-17",
                Instant.parse("2026-12-16T18:00:00Z"),
                Instant.parse("2026-12-17T17:00:00Z"))));
  }

  private static CalendarSession calendarSession(String tradingDay, Instant start, Instant end) {
    return new CalendarSession(
        LocalDate.parse(tradingDay), List.of(new TradingInterval(start, end)));
  }

  private void assertCategory(Category category) {
    var error =
        assertThrows(AcquisitionException.class, () -> provider.schedules(query(List.of("MNQ"))));
    assertEquals(category, error.category());
  }

  private ScheduleQuery query(List<String> roots) {
    return new ScheduleQuery("synthetic", roots, START, END, clock.instant().plusSeconds(600));
  }

  private static void assertSession(
      JsonNode session, String tradingDate, String start, String end) {
    assertEquals(tradingDate, session.path("tradingDate").asText());
    assertEquals(start, session.path("start").asText());
    assertEquals(end, session.path("end").asText());
    assertEquals("OPEN", session.path("status").asText());
  }

  private static String row(String root, String date, String event, String timestamp) {
    return """
    {"event":"%s","product_code":"%s","product_name":"Micro E-mini Nasdaq-100",
     "session_end_date":"%s","timestamp":"%s","trading_venue":"XCME"}
    """
        .formatted(event, root, date, timestamp);
  }

  private static List<String> dailyRows(String root) {
    var rows = new ArrayList<String>();
    LocalDate first = LocalDate.parse("2026-10-12");
    LocalDate last = LocalDate.parse("2026-12-18");
    for (LocalDate date = first; !date.isAfter(last); date = date.plusDays(1)) {
      Instant open =
          date.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().plus(Duration.ofHours(18));
      Instant close = date.atStartOfDay(ZoneOffset.UTC).toInstant().plus(Duration.ofHours(17));
      rows.add(
          row(root, date.toString(), "pre_open", open.minus(Duration.ofMinutes(15)).toString()));
      rows.add(row(root, date.toString(), "open", open.toString()));
      rows.add(row(root, date.toString(), "close", close.toString()));
    }
    return rows;
  }

  private static StubMarketDataServer.Response response(String... rows) {
    return new StubMarketDataServer.Response(
        200,
        "{\"request_id\":\"req-id\",\"status\":\"OK\",\"results\":["
            + String.join(",", rows)
            + "]}");
  }

  private static StubMarketDataServer.Response responseWithNext(String nextUrl, String... rows) {
    return new StubMarketDataServer.Response(
        200,
        "{\"request_id\":\"req-id\",\"status\":\"OK\",\"results\":["
            + String.join(",", rows)
            + "],\"next_url\":\""
            + nextUrl
            + "\"}");
  }

  private static List<String> queryParams(URI uri, String name) {
    var values = new ArrayList<String>();
    for (String part : uri.getRawQuery().split("&")) {
      int split = part.indexOf('=');
      if (split > 0 && part.substring(0, split).equals(name)) {
        values.add(URLDecoder.decode(part.substring(split + 1), StandardCharsets.UTF_8));
      }
    }
    return values;
  }
}
