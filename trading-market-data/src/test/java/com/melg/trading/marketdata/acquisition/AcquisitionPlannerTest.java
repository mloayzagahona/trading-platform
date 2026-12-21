package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.*;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AcquisitionPlannerTest {
  private static final Instant AS_OF = Instant.parse("2026-12-18T21:00:00Z");
  private static final Instant START = Instant.parse("2026-10-16T18:00:00Z");
  private static final Instant END = Instant.parse("2026-12-17T17:00:00Z");
  private static final Instant DEADLINE = AS_OF.plus(Duration.ofDays(1));
  private static final Duration WARMUP = Duration.ofHours(4);
  private static final List<String> ROOTS = List.of("NQ", "ES", "YM", "GC");
  private static final Clock CLOCK = Clock.fixed(AS_OF, ZoneOffset.UTC);
  private static final YamlExchangeCalendar CALENDAR =
      calendar(
          session("2025-11-07", "2025-11-06T18:00:00-05:00", "2025-11-07T17:00:00-05:00"),
          session("2026-08-16", "2026-08-15T18:00:00-04:00", "2026-08-16T17:00:00-04:00"),
          session("2026-10-16", "2026-10-16T18:00:00Z", "2026-10-17T17:00:00Z"),
          session("2026-12-16", "2026-12-16T18:00:00Z", "2026-12-17T17:00:00Z"),
          session("2026-01-07", "2026-01-07T18:00:00Z", "2026-01-08T17:00:00Z"),
          session("2026-03-09", "2026-03-09T13:30:00Z", "2026-03-09T20:00:00Z"));
  private final AcquisitionPlanner planner = planner((scope, now) -> {});
  private final FakeProvider provider = new FakeProvider();

  @Test
  void freezeComputesCommonWindowAndRecordsCoverages() {
    var plan = planner.freeze(AS_OF, WARMUP, provider);
    assertEquals(START, plan.windowStart());
    assertEquals(END, plan.windowEnd());
    assertEquals(new AccessScope.PlannedRange(START, END), plan.actualCoverage());
    assertEquals(Instant.parse("2026-12-18T12:45:00Z"), plan.requestedCoverage().endExclusive());
    assertEquals(WARMUP, plan.warmup());
    assertEquals("rights-ref-1", plan.rightsReference());
    assertEquals(4, plan.candidates().size());
    assertEquals(5, provider.calls.size());
    assertEquals(
        new HistoricalMarketDataProvider.DiscoveryQuery("synthetic", ROOTS, AS_OF, DEADLINE),
        provider.calls.getFirst());
    assertEquals(
        ROOTS,
        provider.calls.subList(1, 5).stream()
            .map(call -> {
              var query = assertInstanceOf(HistoricalMarketDataProvider.ScheduleQuery.class, call);
              assertEquals(DEADLINE, query.deadline());
              assertEquals(1, query.roots().size());
              return query.roots().getFirst();
            })
            .toList());
  }

  @Test
  void freezeRejectsEntitlementBeforeAnyProviderCall() {
    var gated =
        planner((scope, now) -> {
          assertEquals(AccessScope.Operation.ACQUIRE, scope.operation());
          assertNull(scope.datasetId());
          assertNotNull(scope.plannedRange());
          assertEquals(AS_OF, now);
          throw new DataAccessDeniedException(DataAccessDeniedException.Reason.UNCOVERED_SCOPE);
        });
    assertThrows(DataAccessDeniedException.class, () -> gated.freeze(AS_OF, WARMUP, provider));
    assertTrue(provider.calls.isEmpty());
  }

  @Test
  void freezeRechecksEntitlementBeforeEachPlanningRequest() {
    var observed = new ArrayList<AccessScope>();
    var gated =
        planner((scope, now) -> {
          observed.add(scope);
          if (observed.size() > 2) {
            throw new DataAccessDeniedException(DataAccessDeniedException.Reason.REVOKED);
          }
        });
    assertThrows(DataAccessDeniedException.class, () -> gated.freeze(AS_OF, WARMUP, provider));
    assertEquals(3, observed.size());
    assertEquals(1, provider.calls.size());
    assertEquals(1L, observed.stream().distinct().count());
  }

  @Test
  void freezeRechecksEntitlementBeforePlanningRetry() {
    var observed = new ArrayList<AccessScope>();
    provider.discoverAttempts = 2;
    var gated =
        planner((scope, now) -> {
          observed.add(scope);
          if (observed.size() > 2) {
            throw new DataAccessDeniedException(DataAccessDeniedException.Reason.REVOKED);
          }
        });
    assertThrows(DataAccessDeniedException.class, () -> gated.freeze(AS_OF, WARMUP, provider));
    assertEquals(3, observed.size());
    assertTrue(provider.calls.isEmpty());
    assertEquals(1L, observed.stream().distinct().count());
  }

  @Test
  void freezeRechecksEntitlementBeforePlanningContinuation() {
    var observed = new ArrayList<AccessScope>();
    provider.schedulePages = 2;
    var gated =
        planner((scope, now) -> {
          observed.add(scope);
          if (observed.size() > 3) {
            throw new DataAccessDeniedException(DataAccessDeniedException.Reason.REVOKED);
          }
        });
    assertThrows(DataAccessDeniedException.class, () -> gated.freeze(AS_OF, WARMUP, provider));
    assertEquals(4, observed.size());
    assertEquals(1, provider.calls.size());
    assertEquals(1L, observed.stream().distinct().count());
  }

  @Test
  void freezeExcludesSpreadsAndFailsOnMissingMetadata() {
    provider.contracts += ",{\"root\":\"NQ\",\"spread\":true}";
    assertEquals(4, planner.freeze(AS_OF, WARMUP, provider).candidates().size());
    provider.contracts = provider.contracts.replace("\"tickSize\":\"0.25\",", "");
    assertEquals(
        AcquisitionException.Category.MD_METADATA_UNKNOWN,
        assertThrows(AcquisitionException.class, () -> planner.freeze(AS_OF, WARMUP, provider))
            .category());
  }

  @Test
  void freezeCarriesCurrencyAndMultiplierIntoContractCandidates() {
    var plan = planner.freeze(AS_OF, WARMUP, provider);
    var expected =
        Map.of(
            "NQ", new BigDecimal("20"),
            "ES", new BigDecimal("50"),
            "YM", new BigDecimal("5"),
            "GC", new BigDecimal("100"));
    assertEquals(4, plan.candidates().size());
    for (var candidate : plan.candidates()) {
      assertEquals("USD", candidate.currency());
      assertEquals(expected.get(candidate.root()), candidate.multiplier());
    }
  }

  @Test
  void freezeRejectsMissingOrInvalidContractCurrencyAndMultiplier() {
    String valid = provider.contracts;
    List<String> invalidContracts =
        List.of(
            valid.replace("\"currency\":\"USD\",", ""),
            valid.replace("\"currency\":\"USD\"", "\"currency\":\"EUR\""),
            valid.replace("\"multiplier\":\"20\",", ""),
            valid.replace("\"multiplier\":\"20\"", "\"multiplier\":\"0\""),
            valid.replace("\"multiplier\":\"20\"", "\"multiplier\":\"-1\""),
            valid.replace("\"multiplier\":\"20\"", "\"multiplier\":\"bad\""));
    for (String contracts : invalidContracts) {
      provider.contracts = contracts;
      assertEquals(
          AcquisitionException.Category.MD_METADATA_UNKNOWN,
          assertThrows(AcquisitionException.class, () -> planner.freeze(AS_OF, WARMUP, provider))
              .category());
    }
  }

  @Test
  void freezeRejectsWhenRootContractsDoNotCoverWindow() {
    provider.contracts =
        provider.contracts.replaceAll(
            "(?s)(\"root\":\"NQ\".*?\"tradeDates\":)\\[[^]]*\\]",
            "$1[\"2026-10-16\",\"2026-11-15\"]");
    assertEquals(
        AcquisitionException.Category.MD_PLAN_INVALID,
        assertThrows(AcquisitionException.class, () -> planner.freeze(AS_OF, WARMUP, provider))
            .category());
  }

  @Test
  void freezeRejectsWhenProductHasNoDatedSessions() {
    provider.emptyForRoot = "ES";
    provider.sessions = daily(Instant.parse("2025-11-17T18:00:00Z"), 65);
    var asOf = Instant.parse("2026-01-22T05:00:00Z");
    assertEquals(
        AcquisitionException.Category.MD_SCHEDULE_UNKNOWN,
        assertThrows(AcquisitionException.class, () -> planner.freeze(asOf, WARMUP, provider))
            .category());
  }

  @Test
  void freezesWithIndependentProductScheduleIdentities() {
    assertEquals(4, planner.freeze(AS_OF, WARMUP, provider).candidates().size());
    assertEquals(END, planner.freeze(AS_OF, WARMUP, provider).windowEnd());
  }

  @Test
  void acceptsProductSpecificHolidaySession() {
    provider.skipRoot = "GC";
    provider.skipStart = START.plus(Duration.ofDays(20));
    var plan = planner.freeze(AS_OF, WARMUP, provider);
    assertEquals(START, plan.windowStart());
    assertEquals(END, plan.windowEnd());
    var gold =
        plan.candidates().stream().filter(c -> c.root().equals("GC")).findFirst().orElseThrow();
    assertEquals(plan.openSessions(), plan.sessionsFor(gold));
    assertTrue(
        plan.sessionsFor(gold).stream()
            .anyMatch(session -> session.tradingDate().equals(LocalDate.parse("2026-12-16"))));
  }

  @Test
  void freezeAcceptsEquivalentSplitSessionCoverage() {
    provider.splitStart = START.plus(Duration.ofDays(10));
    assertEquals(END, planner.freeze(AS_OF, WARMUP, provider).windowEnd());
  }

  @Test
  void freezeUsesDatedSessionBoundariesAcrossDst() {
    provider.sessions = new ArrayList<>(daily(Instant.parse("2026-01-07T18:00:00Z"), 57));
    provider.sessions.add(
        new Session(Instant.parse("2026-03-06T14:30:00Z"), Instant.parse("2026-03-06T21:00:00Z")));
    var close = Instant.parse("2026-03-09T20:00:00Z");
    provider.sessions.add(new Session(Instant.parse("2026-03-09T13:30:00Z"), close));
    assertEquals(
        close, planner.freeze(Instant.parse("2026-03-10T05:00:00Z"), WARMUP, provider).windowEnd());
  }

  @Test
  void freezeRecordsPlannedAttemptBudget() {
    long minutes =
        provider.sessions.stream()
            .filter(session -> !session.end().isAfter(END))
            .mapToLong(session -> Duration.between(session.start(), session.end()).toMinutes())
            .sum();
    var plan = planner.freeze(AS_OF, WARMUP, provider);
    assertEquals(5, plan.planningAttempts());
    assertTrue(
        plan.attemptBudget() > plan.planningAttempts() + 4 * (int) Math.ceil(minutes / 50_000.0));
  }

  @Test
  void freezeFingerprintIncludesRightsReference() {
    var first = planner((scope, now) -> {}, "rights-ref-1").freeze(AS_OF, WARMUP, provider);
    assertEquals("rights-ref-1", first.rightsReference());
    var second = planner((scope, now) -> {}, "rights-ref-2").freeze(AS_OF, WARMUP, provider);
    assertEquals("rights-ref-2", second.rightsReference());
    assertNotEquals(first.requestFingerprint(), second.requestFingerprint());
    assertNotEquals(first.planId(), second.planId());
  }

  private static AcquisitionPlanner planner(DataAccessGate gate) {
    return planner(gate, "rights-ref-1");
  }

  private static AcquisitionPlanner planner(DataAccessGate gate, String rightsReference) {
    return new AcquisitionPlanner(
        gate, CLOCK, DEADLINE, "synthetic", "acct-1", rightsReference, CALENDAR);
  }

  private static CalendarSession session(String tradingDay, String open, String close) {
    return new CalendarSession(
        LocalDate.parse(tradingDay),
        List.of(
            new TradingInterval(
                OffsetDateTime.parse(open).toInstant(), OffsetDateTime.parse(close).toInstant())));
  }

  private static YamlExchangeCalendar calendar(CalendarSession... sessions) {
    return new YamlExchangeCalendar(
        "CME", "test-calendar", ZoneId.of("America/New_York"), Set.of(), List.of(sessions));
  }

  private static List<Session> daily(Instant start, int days) {
    return IntStream.range(0, days)
        .mapToObj(i -> start.plus(Duration.ofDays(i)))
        .map(open -> new Session(open, open.plus(Duration.ofHours(23))))
        .toList();
  }

  private record Session(Instant start, Instant end) {
    String json() {
      return """
      {"tradingDate":"%s","start":"%s","end":"%s","status":"OPEN"}
      """
          .formatted(start.atOffset(ZoneOffset.UTC).toLocalDate(), start, end);
    }
  }

  private static final class FakeProvider implements HistoricalMarketDataProvider {
    final List<Object> calls = new ArrayList<>();
    List<Session> sessions = daily(START, 64);
    int discoverAttempts = 1;
    int schedulePages = 1;
    String emptyForRoot = "";
    String skipRoot = "";
    Instant skipStart;
    Instant splitStart;
    String contracts =
        ROOTS.stream()
            .map(root ->
                """
                {"root":"%1$s","venue":"CME","ticker":"%1$sZ6","contractId":"%1$s|CME|%1$sZ6",
                 "expiry":"2026-12-31","tickSize":"0.25","currency":"USD","multiplier":"%2$s",
                 "tradeDates":["2025-09-01","2026-12-31"],"spread":false}
                """
                    .formatted(root, multiplier(root)))
            .collect(Collectors.joining(","));

    private static String multiplier(String root) {
      return switch (root) {
        case "NQ" -> "20";
        case "ES" -> "50";
        case "YM" -> "5";
        case "GC" -> "100";
        default -> throw new IllegalArgumentException("Unexpected root: " + root);
      };
    }

    @Override
    public RawPage discover(DiscoveryQuery query, Runnable beforeAttempt) {
      runAttempts(beforeAttempt, discoverAttempts);
      return discover(query);
    }

    @Override
    public RawPage schedules(ScheduleQuery query, Runnable beforeAttempt) {
      runAttempts(beforeAttempt, schedulePages);
      return schedules(query);
    }

    @Override
    public RawPage discover(DiscoveryQuery query) {
      calls.add(query);
      return page("{\"contracts\":[" + contracts + "]}");
    }

    @Override
    public RawPage schedules(ScheduleQuery query) {
      calls.add(query);
      String root = query.roots().getFirst();
      String intervals =
          root.equals(emptyForRoot)
              ? ""
              : sessions.stream()
                  .filter(s -> !root.equals(skipRoot) || !s.start().equals(skipStart))
                  .flatMap(s -> {
                    if (!root.equals("ES") || !s.start().equals(splitStart)) {
                      return java.util.stream.Stream.of(s);
                    }
                    Instant split = s.start().plus(Duration.ofHours(12));
                    return java.util.stream.Stream.of(
                        new Session(s.start(), split), new Session(split, s.end()));
                  })
                  .map(Session::json)
                  .collect(Collectors.joining(","));
      return page(
          """
          {"version":"v-%s","hash":"%s","products":[{"root":"%s","sessions":[%s]}]}
          """
              .formatted(
                  root, root.equals("GC") ? "1".repeat(64) : "0".repeat(64), root, intervals));
    }

    @Override
    public RawPage fetch(MinuteQuery query) {
      calls.add(query);
      throw new AssertionError("freeze fetched minute data");
    }

    private static void runAttempts(Runnable beforeAttempt, int count) {
      for (int i = 0; i < count; i++) beforeAttempt.run();
    }

    private static RawPage page(String json) {
      return new RawPage(
          RawPage.Status.OK, json.getBytes(StandardCharsets.UTF_8), "test", null, null, null, null);
    }
  }
}
