package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.page;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.DiscoveryQuery;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.ScheduleQuery;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.Fixture;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AcquisitionCalendarBoundsTest {
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final Instant AS_OF = Instant.parse("2026-12-18T21:00:00Z");
  private static final List<String> ROOTS = List.of("NQ", "ES", "YM", "GC");

  @TempDir Path root;

  @Test
  void missingProviderSessionDoesNotEraseApprovedTradingTime() {
    List<CalendarSession> sessions = fallSessions();
    var missing = LocalDate.parse("2026-11-02");
    var calendar = new YamlExchangeCalendar("CME", "test-calendar", NEW_YORK, Set.of(), sessions);
    var provider =
        new ScheduleProvider(
            ROOTS.stream()
                .map(AcquisitionCalendarBoundsTest::contract)
                .collect(Collectors.joining(",")),
            sessionsJson(sessions.stream().filter(s -> !s.tradingDay().equals(missing)).toList()));
    var planner =
        new AcquisitionPlanner(
            (scope, now) -> {},
            Clock.fixed(AS_OF, ZoneOffset.UTC),
            AS_OF.plus(Duration.ofDays(1)),
            "synthetic",
            "acct-1",
            "rights-ref-1",
            calendar);

    AcquisitionPlan plan = planner.freeze(AS_OF, Duration.ZERO, provider);

    assertOpenSession(plan, "2026-11-02", "2026-11-01T23:00:00Z", "2026-11-02T22:00:00Z");
    assertEquals("test-calendar", plan.scheduleVersion());
  }

  @Test
  void approvedCalendarSupersedesProviderInteriorSessionsForEveryRoot() {
    List<CalendarSession> sessions = fallSessions();
    var calendar = new YamlExchangeCalendar("CME", "test-calendar", NEW_YORK, Set.of(), sessions);
    LocalDate missing = LocalDate.parse("2026-11-02");
    LocalDate extra = LocalDate.parse("2026-11-07");
    var providerSessions = new ArrayList<>(sessions);
    providerSessions.removeIf(session -> session.tradingDay().equals(missing));
    providerSessions.add(regularSession(extra));
    Map<String, String> sessionsByRoot =
        ROOTS.stream().collect(Collectors.toMap(root -> root, root -> sessionsJson(sessions)));
    sessionsByRoot.put("ES", sessionsJson(providerSessions));
    var provider =
        new ScheduleProvider(
            ROOTS.stream()
                .map(AcquisitionCalendarBoundsTest::contract)
                .collect(Collectors.joining(",")),
            sessionsByRoot);
    var planner =
        new AcquisitionPlanner(
            (scope, now) -> {},
            Clock.fixed(AS_OF, ZoneOffset.UTC),
            AS_OF.plus(Duration.ofDays(1)),
            "synthetic",
            "acct-1",
            "rights-ref-1",
            calendar);

    AcquisitionPlan plan = planner.freeze(AS_OF, Duration.ZERO, provider);

    List<OpenSession> approved = expectedSessions(sessions, plan.windowStart(), plan.windowEnd());
    assertEquals(approved, plan.openSessions());
    for (String root : ROOTS) {
      var candidate =
          plan.candidates().stream()
              .filter(item -> item.root().equals(root))
              .findFirst()
              .orElseThrow();
      assertEquals(approved, plan.productSessions().get(root));
      assertEquals(approved, plan.sessionsFor(candidate));
    }
    assertTrue(
        plan.openSessions().stream().anyMatch(session -> session.tradingDate().equals(missing)));
    assertTrue(
        plan.openSessions().stream().noneMatch(session -> session.tradingDate().equals(extra)));
  }

  @Test
  void plansDstEarlyCloseAndSplitHolidaySessionsWithoutMidnightClipping() {
    List<CalendarSession> sessions = fallSessions();
    YamlExchangeCalendar calendar =
        new YamlExchangeCalendar("CME", "test-calendar", NEW_YORK, Set.of(), sessions);
    var provider =
        new ScheduleProvider(
            ROOTS.stream().map(root -> contract(root)).collect(Collectors.joining(",")),
            sessionsJson(sessions));
    var planner =
        new AcquisitionPlanner(
            (scope, now) -> {},
            Clock.fixed(AS_OF, ZoneOffset.UTC),
            AS_OF.plus(Duration.ofDays(1)),
            "synthetic",
            "acct-1",
            "rights-ref-1",
            calendar);

    AcquisitionPlan plan = planner.freeze(AS_OF, Duration.ofHours(4), provider);

    assertEquals(Instant.parse("2026-10-11T22:00:00Z"), plan.windowStart());
    assertEquals(Instant.parse("2026-12-17T22:00:00Z"), plan.windowEnd());
    assertEquals(Instant.parse("2026-08-11T22:00:00Z"), plan.requestedCoverage().startInclusive());
    assertNotEquals(
        Instant.parse("2026-08-12T00:00:00Z"), plan.requestedCoverage().startInclusive());
    assertEquals(4, plan.candidates().size());
    assertOpenSession(plan, "2026-10-12", "2026-10-11T22:00:00Z", "2026-10-12T21:00:00Z");
    assertOpenSession(plan, "2026-10-30", "2026-10-29T22:00:00Z", "2026-10-30T21:00:00Z");
    assertOpenSession(plan, "2026-11-02", "2026-11-01T23:00:00Z", "2026-11-02T22:00:00Z");
    List<OpenSession> split =
        plan.openSessions().stream()
            .filter(session -> session.tradingDate().equals(LocalDate.parse("2026-11-27")))
            .toList();
    assertEquals(2, split.size());
    assertEquals(Instant.parse("2026-11-25T23:00:00Z"), split.get(0).range().startInclusive());
    assertEquals(Instant.parse("2026-11-26T18:00:00Z"), split.get(0).range().endExclusive());
    assertEquals(Instant.parse("2026-11-26T23:00:00Z"), split.get(1).range().startInclusive());
    assertEquals(Instant.parse("2026-11-27T18:15:00Z"), split.get(1).range().endExclusive());
    assertFalse(
        plan.openSessions().stream()
            .anyMatch(session ->
                session.range().startInclusive().equals(Instant.parse("2026-11-27T00:00:00Z"))
                    || session
                        .range()
                        .endExclusive()
                        .equals(Instant.parse("2026-11-28T00:00:00Z"))));

    var overnight = TradingDateBounds.resolve(calendar, List.of(LocalDate.parse("2026-10-12")));
    assertTrue(overnight.naiveMidnightPartial());
    assertEquals(Instant.parse("2026-10-12T00:00:00Z"), overnight.naiveUtcStart());
    assertNotEquals(overnight.naiveUtcStart(), overnight.startInclusive());
    var holiday = TradingDateBounds.resolve(calendar, List.of(LocalDate.parse("2026-11-27")));
    assertEquals(2, holiday.segments().size());
    assertEquals(Instant.parse("2026-11-25T23:00:00Z"), holiday.startInclusive());
    assertEquals(Instant.parse("2026-11-27T18:15:00Z"), holiday.endExclusive());
    assertTrue(holiday.naiveMidnightPartial());
    assertNotEquals(holiday.naiveUtcStart(), holiday.startInclusive());
  }

  @Test
  void runnerFetchesWholeOvernightSessionsForAdjacentContracts() throws Exception {
    Instant firstStart = Instant.parse("2026-11-01T23:00:00Z");
    Instant firstEnd = Instant.parse("2026-11-02T22:00:00Z");
    Instant secondStart = Instant.parse("2026-11-02T23:00:00Z");
    Instant secondEnd = Instant.parse("2026-11-03T22:00:00Z");
    var plan =
        plan(
            firstStart,
            secondEnd,
            List.of(
                candidate("ES-A", LocalDate.parse("2026-11-02")),
                candidate("ES-B", LocalDate.parse("2026-11-03"))),
            List.of(
                new OpenSession(
                    LocalDate.parse("2026-11-02"), new PlannedRange(firstStart, firstEnd)),
                new OpenSession(
                    LocalDate.parse("2026-11-03"), new PlannedRange(secondStart, secondEnd))));
    Fixture fixture = new Fixture(root);
    fixture.reply = query -> page(query, List.of(), null);

    CollectionOutcome outcome = fixture.collect(plan);

    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, outcome.state());
    Map<String, MinuteQuery> calls =
        fixture.calls.stream().collect(Collectors.toMap(MinuteQuery::contractId, query -> query));
    MinuteQuery first = calls.get("ES|CME|ES-A");
    MinuteQuery second = calls.get("ES|CME|ES-B");
    assertEquals(firstStart, first.start());
    assertEquals(firstEnd, first.end());
    assertEquals(secondStart, second.start());
    assertEquals(secondEnd, second.end());
    assertNotEquals(Instant.parse("2026-11-02T00:00:00Z"), first.start());
    assertNotEquals(Instant.parse("2026-11-03T00:00:00Z"), second.start());
  }

  @Test
  void runnerFetchesSplitEarlyCloseSessionWithoutMidnightClipping() throws Exception {
    Instant firstStart = Instant.parse("2026-11-25T23:00:00Z");
    Instant firstEnd = Instant.parse("2026-11-26T18:00:00Z");
    Instant secondStart = Instant.parse("2026-11-26T23:00:00Z");
    Instant secondEnd = Instant.parse("2026-11-27T18:15:00Z");
    LocalDate tradingDate = LocalDate.parse("2026-11-27");
    var plan =
        plan(
            firstStart,
            secondEnd,
            List.of(candidate("ES-H", tradingDate)),
            List.of(
                new OpenSession(tradingDate, new PlannedRange(firstStart, firstEnd)),
                new OpenSession(tradingDate, new PlannedRange(secondStart, secondEnd))));
    Fixture fixture = new Fixture(root);
    fixture.reply = query -> page(query, List.of(), null);

    CollectionOutcome outcome = fixture.collect(plan);

    assertEquals(AcquisitionLifecycle.QUALITY_BLOCKED, outcome.state());
    assertEquals(1, fixture.calls.size());
    MinuteQuery query = fixture.calls.getFirst();
    assertEquals(firstStart, query.start());
    assertEquals(secondEnd, query.end());
    assertNotEquals(Instant.parse("2026-11-27T00:00:00Z"), query.start());
    assertNotEquals(Instant.parse("2026-11-28T00:00:00Z"), query.end());
  }

  private static AcquisitionPlan plan(
      Instant start,
      Instant end,
      List<ContractCandidate> candidates,
      List<OpenSession> openSessions) {
    PlannedRange range = new PlannedRange(start, end);
    return new AcquisitionPlan(
        "plan-calendar",
        Instant.parse("2026-12-18T00:00:00Z"),
        start,
        end,
        Duration.ZERO,
        range,
        range,
        candidates,
        "test-version",
        "a".repeat(64),
        20,
        "fp-calendar",
        "synthetic",
        "acct",
        openSessions,
        5,
        "rights-ref-1");
  }

  private static ContractCandidate candidate(String suffix, LocalDate... dates) {
    return new ContractCandidate(
        "ES",
        "CME",
        "ES|CME|" + suffix,
        "ESZ6",
        LocalDate.parse("2026-12-31"),
        new BigDecimal("0.25"),
        List.of(dates));
  }

  private static void assertOpenSession(
      AcquisitionPlan plan, String tradingDate, String start, String end) {
    assertTrue(
        plan.openSessions().stream()
            .anyMatch(session ->
                session.tradingDate().equals(LocalDate.parse(tradingDate))
                    && session.range().startInclusive().equals(Instant.parse(start))
                    && session.range().endExclusive().equals(Instant.parse(end))),
        () -> "Missing open session " + tradingDate + " " + start + " " + end);
  }

  private static List<OpenSession> expectedSessions(
      List<CalendarSession> sessions, Instant windowStart, Instant windowEnd) {
    var expected = new ArrayList<OpenSession>();
    for (CalendarSession session : sessions) {
      for (TradingInterval interval : session.intervals()) {
        Instant start = interval.open().isBefore(windowStart) ? windowStart : interval.open();
        Instant end = interval.close().isAfter(windowEnd) ? windowEnd : interval.close();
        if (start.isBefore(end)) {
          expected.add(new OpenSession(session.tradingDay(), new PlannedRange(start, end)));
        }
      }
    }
    expected.sort(Comparator.comparing(session -> session.range().startInclusive()));
    return List.copyOf(expected);
  }

  private static List<CalendarSession> fallSessions() {
    var sessions = new ArrayList<CalendarSession>();
    sessions.add(regularSession(LocalDate.parse("2026-08-12")));
    LocalDate last = LocalDate.parse("2026-12-17");
    for (LocalDate date = LocalDate.parse("2026-10-12");
        !date.isAfter(last);
        date = date.plusDays(1)) {
      DayOfWeek day = date.getDayOfWeek();
      if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) continue;
      if (date.equals(LocalDate.parse("2026-11-26"))) continue;
      if (date.equals(LocalDate.parse("2026-11-27"))) {
        sessions.add(
            new CalendarSession(
                date,
                List.of(
                    new TradingInterval(
                        Instant.parse("2026-11-25T23:00:00Z"),
                        Instant.parse("2026-11-26T18:00:00Z")),
                    new TradingInterval(
                        Instant.parse("2026-11-26T23:00:00Z"),
                        Instant.parse("2026-11-27T18:15:00Z")))));
      } else {
        sessions.add(regularSession(date));
      }
    }
    return List.copyOf(sessions);
  }

  private static CalendarSession regularSession(LocalDate tradingDay) {
    Instant open = tradingDay.minusDays(1).atTime(18, 0).atZone(NEW_YORK).toInstant();
    Instant close = tradingDay.atTime(17, 0).atZone(NEW_YORK).toInstant();
    return new CalendarSession(tradingDay, List.of(new TradingInterval(open, close)));
  }

  private static String sessionsJson(List<CalendarSession> sessions) {
    return sessions.stream()
        .flatMap(session ->
            session.intervals().stream()
                .sorted(Comparator.comparing(TradingInterval::open))
                .map(interval ->
                    "{\"tradingDate\":\"%s\",\"start\":\"%s\",\"end\":\"%s\",\"status\":\"OPEN\"}"
                        .formatted(session.tradingDay(), interval.open(), interval.close())))
        .collect(Collectors.joining(","));
  }

  private static String contract(String root) {
    return """
    {"root":"%1$s","venue":"CME","ticker":"%1$sZ6","contractId":"%1$s|CME|%1$sZ6",
     "expiry":"2026-12-31","tickSize":"0.25","currency":"USD","multiplier":"%2$s",
     "tradeDates":["2026-10-12","2026-12-17"],"spread":false}
    """
        .formatted(root, multiplier(root));
  }

  private static String multiplier(String root) {
    return switch (root) {
      case "NQ" -> "20";
      case "ES" -> "50";
      case "YM" -> "5";
      case "GC" -> "100";
      default -> throw new IllegalArgumentException("Unexpected root: " + root);
    };
  }

  private static final class ScheduleProvider implements HistoricalMarketDataProvider {
    private final String contracts;
    private final Map<String, String> sessionsByRoot;

    ScheduleProvider(String contracts, String sessions) {
      this(contracts, ROOTS.stream().collect(Collectors.toMap(root -> root, root -> sessions)));
    }

    ScheduleProvider(String contracts, Map<String, String> sessionsByRoot) {
      this.contracts = contracts;
      this.sessionsByRoot = Map.copyOf(sessionsByRoot);
    }

    @Override
    public RawPage discover(DiscoveryQuery query) {
      return response("{\"contracts\":[" + contracts + "]}");
    }

    @Override
    public RawPage schedules(ScheduleQuery query) {
      String root = query.roots().getFirst();
      return response(
          """
          {"version":"v-%s","hash":"%s","products":[{"root":"%s","sessions":[%s]}]}
          """
              .formatted(
                  root,
                  root.equals("GC") ? "1".repeat(64) : "0".repeat(64),
                  root,
                  sessionsByRoot.get(root)));
    }

    @Override
    public RawPage fetch(MinuteQuery query) {
      throw new AssertionError("planner fetched minute data");
    }

    private static RawPage response(String json) {
      return new RawPage(
          RawPage.Status.OK, json.getBytes(StandardCharsets.UTF_8), "test", null, null, null, null);
    }
  }
}
