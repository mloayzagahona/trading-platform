package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class CausalRollSelectorTest {
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final String ROOT = "ES";
  private static final String A = "ESM1";
  private static final String B = "ESZ1";
  private static final String C = "ESH2";
  private static final Instant FUTURE_CUTOFF = Instant.parse("2027-06-01T00:00:00Z");
  private static final String POLICY_DIGEST = "a".repeat(64);

  private static CalendarDefinition calendar(String root, List<String> dates) {
    List<Day> days = new ArrayList<>();
    for (String date : dates) {
      LocalDate tradingDate = LocalDate.parse(date);
      Instant open = tradingDate.atTime(14, 30).atZone(NEW_YORK).toInstant();
      Instant close = open.plusSeconds(3600);
      days.add(new Day(tradingDate, List.of(new PlannedRange(open, close)), List.of()));
    }
    String digest = CalendarDefinition.computeDigest(root, "2026.12", NEW_YORK, days);
    return new CalendarDefinition(root, "2026.12", digest, NEW_YORK, days);
  }

  private static Instant open(String date) {
    return LocalDate.parse(date).atTime(14, 30).atZone(NEW_YORK).toInstant();
  }

  private static Instant close(String date) {
    return open(date).plusSeconds(3600);
  }

  private static PlannedRange listing() {
    return new PlannedRange(
        Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2027-06-01T00:00:00Z"));
  }

  private static Candidate candidate(String id, String expiry, Instant cutoff) {
    return new Candidate(
        ROOT,
        id,
        LocalDate.parse(expiry),
        listing(),
        cutoff,
        "approved-cutoff-" + id,
        CutoffKind.OTHER_APPROVED);
  }

  private static Candidate candidate(String id, String expiry, Instant cutoff, CutoffKind kind) {
    return new Candidate(
        ROOT, id, LocalDate.parse(expiry), listing(), cutoff, "approved-cutoff-" + id, kind);
  }

  private static String rootOf(String contract) {
    return contract.startsWith("GC") ? "GC" : ROOT;
  }

  private static ReducedBucket daily(String contract, String date, long volume, Quality quality) {
    Instant start = open(date);
    Instant end = close(date);
    LocalDate tradingDate = LocalDate.parse(date);
    Key key = new Key(contract, MarketFrame.D1, start);
    Definition definition =
        new Definition(
            key, rootOf(contract), start, end, end, tradingDate, tradingDate, false, false);
    BucketBar bar =
        new BucketBar(
            key,
            end,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            volume,
            null,
            null);
    return new ReducedBucket(
        definition, new CoverageAssessment(1, 1, 0, 0, 0, 0L), quality, Optional.of(bar));
  }

  private static ReducedBucket noTradeDaily(String contract, String date) {
    Instant start = open(date);
    Instant end = close(date);
    LocalDate tradingDate = LocalDate.parse(date);
    Key key = new Key(contract, MarketFrame.D1, start);
    Definition definition =
        new Definition(
            key, rootOf(contract), start, end, end, tradingDate, tradingDate, false, false);
    return new ReducedBucket(
        definition, new CoverageAssessment(1, 0, 1, 0, 0, 0L), Quality.COMPLETE, Optional.empty());
  }

  private static List<RollDecision> select(
      RollPolicy policy,
      CalendarDefinition calendar,
      List<ReducedBucket> daily,
      Instant closedThrough) {
    return CausalRollSelector.select(policy, List.of(calendar), daily, closedThrough);
  }

  @Test
  void selectsUsingPreviousCompletedSessionOnly() {
    CalendarDefinition calendar =
        calendar(
            ROOT, List.of("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17", "2026-12-18"));
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                candidate(A, "2026-12-18", FUTURE_CUTOFF),
                candidate(B, "2026-12-19", FUTURE_CUTOFF)));
    List<ReducedBucket> daily =
        List.of(
            daily(A, "2026-12-14", 10, Quality.COMPLETE),
            daily(B, "2026-12-14", 8, Quality.COMPLETE),
            daily(A, "2026-12-15", 10, Quality.COMPLETE),
            daily(B, "2026-12-15", 10, Quality.COMPLETE),
            daily(A, "2026-12-16", 10, Quality.COMPLETE),
            daily(B, "2026-12-16", 11, Quality.COMPLETE),
            daily(A, "2026-12-17", 10, Quality.COMPLETE),
            daily(B, "2026-12-17", 11, Quality.COMPLETE));

    List<RollDecision> decisions = select(policy, calendar, daily, close("2026-12-18"));

    assertEquals(4, decisions.size());
    RollDecision initial = decisions.get(0);
    assertEquals(open("2026-12-15"), initial.effectiveTime());
    assertEquals(A, initial.selectedContractId());
    assertEquals(10L, initial.selectedVolume());

    RollDecision tie = decisions.get(1);
    assertEquals(open("2026-12-16"), tie.effectiveTime());
    assertEquals(A, tie.selectedContractId());
    assertEquals("INCUMBENT_STAYS", tie.reason());

    RollDecision switched = decisions.get(2);
    assertEquals(open("2026-12-17"), switched.effectiveTime());
    assertEquals(B, switched.selectedContractId());
    assertEquals(A, switched.priorContractId());
    assertEquals("VOLUME_SWITCH", switched.reason());
    assertEquals(11L, switched.selectedVolume());

    List<ReducedBucket> futureChanged = new ArrayList<>(daily);
    futureChanged.removeIf(bucket ->
        bucket.definition().key().contractId().equals(B)
            && bucket.definition().tradingDate().equals(LocalDate.parse("2026-12-17")));
    futureChanged.add(daily(B, "2026-12-17", 999, Quality.COMPLETE));
    List<RollDecision> changed = select(policy, calendar, futureChanged, close("2026-12-18"));
    for (int index = 0; index < 3; index++) {
      assertEquals(decisions.get(index), changed.get(index));
    }
  }

  @Test
  void doesNotRequireHistoryFromUnlistedFutureCandidate() {
    CalendarDefinition calendar = calendar(ROOT, List.of("2026-12-14", "2026-12-15"));
    Candidate future =
        new Candidate(
            ROOT,
            "ESU7",
            LocalDate.parse("2027-06-18"),
            new PlannedRange(
                Instant.parse("2027-01-15T00:00:00Z"), Instant.parse("2027-12-01T00:00:00Z")),
            FUTURE_CUTOFF,
            "approved-future",
            CutoffKind.OTHER_APPROVED);
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(candidate(A, "2026-12-18", FUTURE_CUTOFF), future));
    List<RollDecision> decisions =
        select(
            policy,
            calendar,
            List.of(daily(A, "2026-12-14", 10, Quality.COMPLETE)),
            close("2026-12-15"));
    assertEquals(1, decisions.size());
    assertEquals(A, decisions.getFirst().selectedContractId());
    assertEquals("WARMUP_SELECTED", decisions.getFirst().reason());
    assertFalse(decisions.getFirst().unavailable());
  }

  @Test
  void eligibleCandidateWithoutHistoryEmitsUnavailableDecision() {
    CalendarDefinition calendar = calendar(ROOT, List.of("2026-12-14", "2026-12-15"));
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                candidate(A, "2026-12-18", FUTURE_CUTOFF),
                candidate(B, "2026-12-19", FUTURE_CUTOFF)));
    List<RollDecision> decisions =
        select(
            policy,
            calendar,
            List.of(daily(A, "2026-12-14", 10, Quality.COMPLETE)),
            close("2026-12-15"));
    assertEquals(1, decisions.size());
    assertTrue(decisions.getFirst().unavailable());
    assertEquals("MISSING_HISTORY", decisions.getFirst().reason());
    assertNull(decisions.getFirst().selectedContractId());
  }

  @Test
  void missingIncumbentHistoryEmitsUnavailableInsteadOfForcedRoll() {
    CalendarDefinition calendar = calendar(ROOT, List.of("2026-12-14", "2026-12-15", "2026-12-16"));
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                candidate(A, "2026-12-18", FUTURE_CUTOFF),
                candidate(B, "2026-12-19", FUTURE_CUTOFF)));
    List<ReducedBucket> daily =
        List.of(
            daily(A, "2026-12-14", 10, Quality.COMPLETE),
            daily(B, "2026-12-14", 1, Quality.COMPLETE),
            daily(B, "2026-12-15", 5, Quality.COMPLETE));
    List<RollDecision> decisions = select(policy, calendar, daily, close("2026-12-16"));
    assertEquals(2, decisions.size());
    assertEquals(A, decisions.get(0).selectedContractId());
    RollDecision unavailable = decisions.get(1);
    assertTrue(unavailable.unavailable());
    assertEquals(open("2026-12-16"), unavailable.effectiveTime());
    assertEquals(A, unavailable.priorContractId());
    assertNull(unavailable.priorVolume());
    assertEquals("MISSING_HISTORY", unavailable.reason());
  }

  @Test
  void noSafeSuccessorPreservesIncumbentVolume() {
    CalendarDefinition calendar =
        calendar(ROOT, List.of("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17"));
    RollPolicy policy =
        new RollPolicy(
            "roll-v1", POLICY_DIGEST, 1, List.of(candidate(A, "2026-12-17", open("2026-12-17"))));
    List<ReducedBucket> daily =
        List.of(
            daily(A, "2026-12-14", 10, Quality.COMPLETE),
            daily(A, "2026-12-15", 10, Quality.COMPLETE));
    List<RollDecision> decisions = select(policy, calendar, daily, close("2026-12-17"));
    assertEquals(A, decisions.getFirst().selectedContractId());
    RollDecision unavailable = decisions.get(1);
    assertTrue(unavailable.unavailable());
    assertEquals(open("2026-12-16"), unavailable.effectiveTime());
    assertEquals(A, unavailable.priorContractId());
    assertEquals(10L, unavailable.priorVolume());
    assertEquals("NO_SAFE_SUCCESSOR", unavailable.reason());
  }

  @Test
  void completeNoTradeSessionIsZeroVolumeNotMissing() {
    CalendarDefinition calendar = calendar(ROOT, List.of("2026-12-14", "2026-12-15"));
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                candidate(A, "2026-12-18", FUTURE_CUTOFF),
                candidate(B, "2026-12-19", FUTURE_CUTOFF)));
    List<ReducedBucket> daily =
        List.of(noTradeDaily(A, "2026-12-14"), daily(B, "2026-12-14", 1, Quality.COMPLETE));
    List<RollDecision> decisions = select(policy, calendar, daily, close("2026-12-15"));
    assertEquals(1, decisions.size());
    assertEquals(B, decisions.getFirst().selectedContractId());
    assertFalse(decisions.getFirst().unavailable());
  }

  @Test
  void mandatoryRollRejectsUnsafeSuccessor() {
    CalendarDefinition calendar =
        calendar(ROOT, List.of("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17"));
    Instant cutoff = open("2026-12-17");
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                candidate(A, "2026-12-17", cutoff),
                candidate(B, "2026-12-18", open("2026-12-17")),
                candidate(C, "2026-12-19", FUTURE_CUTOFF)));
    List<ReducedBucket> daily =
        List.of(
            daily(A, "2026-12-14", 10, Quality.COMPLETE),
            daily(B, "2026-12-14", 1, Quality.COMPLETE),
            daily(C, "2026-12-14", 1, Quality.COMPLETE),
            daily(A, "2026-12-15", 10, Quality.COMPLETE),
            daily(B, "2026-12-15", 99, Quality.COMPLETE),
            daily(C, "2026-12-15", 5, Quality.COMPLETE));

    List<ReducedBucket> withThird = new ArrayList<>(daily);
    withThird.add(daily(A, "2026-12-16", 10, Quality.COMPLETE));
    withThird.add(daily(B, "2026-12-16", 99, Quality.COMPLETE));
    withThird.add(daily(C, "2026-12-16", 5, Quality.COMPLETE));
    List<RollDecision> decisions = select(policy, calendar, withThird, close("2026-12-17"));
    assertEquals(3, decisions.size());
    assertEquals(A, decisions.get(0).selectedContractId());
    RollDecision mandatory = decisions.get(1);
    assertEquals(open("2026-12-16"), mandatory.effectiveTime());
    assertEquals(C, mandatory.selectedContractId(), "unsafe higher-volume successor rejected");
    assertEquals(A, mandatory.priorContractId());
    assertEquals(10L, mandatory.priorVolume());
    assertEquals("MANDATORY_SWITCH", mandatory.reason());
  }

  @Test
  void mandatorySwitchOccursBeforeOrAtBoundaryEvenWithLowerVolume() {
    for (Instant cutoff : List.of(open("2026-12-17"), open("2026-12-17").minusSeconds(1))) {
      CalendarDefinition calendar =
          calendar(ROOT, List.of("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17"));
      RollPolicy policy =
          new RollPolicy(
              "roll-v1",
              POLICY_DIGEST,
              1,
              List.of(
                  candidate(A, "2026-12-17", cutoff), candidate(B, "2026-12-18", FUTURE_CUTOFF)));
      List<ReducedBucket> daily =
          List.of(
              daily(A, "2026-12-14", 10, Quality.COMPLETE),
              daily(B, "2026-12-14", 1, Quality.COMPLETE),
              daily(A, "2026-12-15", 10, Quality.COMPLETE),
              daily(B, "2026-12-15", 1, Quality.COMPLETE));
      List<ReducedBucket> withThird = new ArrayList<>(daily);
      withThird.add(daily(A, "2026-12-16", 10, Quality.COMPLETE));
      withThird.add(daily(B, "2026-12-16", 1, Quality.COMPLETE));
      List<RollDecision> decisions = select(policy, calendar, withThird, close("2026-12-17"));
      RollDecision mandatory =
          decisions.stream()
              .filter(decision -> decision.reason().equals("MANDATORY_SWITCH"))
              .findFirst()
              .orElseThrow();
      assertEquals(open("2026-12-16"), mandatory.effectiveTime());
      assertEquals(B, mandatory.selectedContractId());
      assertEquals("MANDATORY_SWITCH", mandatory.reason());
    }
  }

  @Test
  void successorTieBreaksByExpiryThenStableContractId() {
    CalendarDefinition calendar = calendar(ROOT, List.of("2026-12-14", "2026-12-15"));
    RollPolicy expiryTie =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                candidate(A, "2026-12-20", FUTURE_CUTOFF),
                candidate(B, "2026-12-18", FUTURE_CUTOFF),
                candidate(C, "2026-12-19", FUTURE_CUTOFF)));
    List<ReducedBucket> daily =
        List.of(
            daily(A, "2026-12-14", 1, Quality.COMPLETE),
            daily(B, "2026-12-14", 5, Quality.COMPLETE),
            daily(C, "2026-12-14", 5, Quality.COMPLETE));
    RollDecision selected = select(expiryTie, calendar, daily, close("2026-12-15")).getFirst();
    assertEquals(B, selected.selectedContractId(), "expiry then stable ID order");

    RollPolicy idTie =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                candidate("ESZ2", "2026-12-18", FUTURE_CUTOFF),
                candidate("ESZ1", "2026-12-18", FUTURE_CUTOFF)));
    List<ReducedBucket> idDaily =
        List.of(
            daily("ESZ2", "2026-12-14", 5, Quality.COMPLETE),
            daily("ESZ1", "2026-12-14", 5, Quality.COMPLETE));
    RollDecision idSelected = select(idTie, calendar, idDaily, close("2026-12-15")).getFirst();
    assertEquals("ESZ1", idSelected.selectedContractId());
  }

  @Test
  void rejectsBackwardRollToEarlierExpiry() {
    CalendarDefinition calendar =
        calendar(ROOT, List.of("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17"));
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                candidate(A, "2026-12-20", open("2026-12-17")),
                candidate(B, "2026-12-18", FUTURE_CUTOFF),
                candidate(C, "2026-12-21", FUTURE_CUTOFF)));
    List<ReducedBucket> daily =
        List.of(
            daily(A, "2026-12-14", 10, Quality.COMPLETE),
            daily(B, "2026-12-14", 1, Quality.COMPLETE),
            daily(C, "2026-12-14", 1, Quality.COMPLETE),
            daily(A, "2026-12-15", 10, Quality.COMPLETE),
            daily(B, "2026-12-15", 99, Quality.COMPLETE),
            daily(C, "2026-12-15", 5, Quality.COMPLETE),
            daily(A, "2026-12-16", 10, Quality.COMPLETE),
            daily(B, "2026-12-16", 99, Quality.COMPLETE),
            daily(C, "2026-12-16", 5, Quality.COMPLETE));
    List<RollDecision> decisions = select(policy, calendar, daily, close("2026-12-17"));
    RollDecision mandatory =
        decisions.stream()
            .filter(decision -> decision.reason().equals("MANDATORY_SWITCH"))
            .findFirst()
            .orElseThrow();
    assertEquals(C, mandatory.selectedContractId(), "earlier expiry is a backward roll");
  }

  @Test
  void retainsLastSelectedExpiryAcrossUnavailableInterval() {
    CalendarDefinition calendar =
        calendar(ROOT, List.of("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17"));
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                candidate(A, "2026-12-20", open("2026-12-16").plusSeconds(60)),
                candidate(B, "2026-12-18", FUTURE_CUTOFF)));
    List<ReducedBucket> daily =
        List.of(
            daily(A, "2026-12-14", 10, Quality.COMPLETE),
            daily(B, "2026-12-14", 1, Quality.COMPLETE),
            daily(A, "2026-12-15", 10, Quality.COMPLETE),
            daily(B, "2026-12-15", 1, Quality.COMPLETE),
            daily(A, "2026-12-16", 10, Quality.COMPLETE),
            daily(B, "2026-12-16", 1, Quality.COMPLETE));
    List<RollDecision> decisions = select(policy, calendar, daily, close("2026-12-17"));
    assertEquals(3, decisions.size());
    assertEquals(A, decisions.get(0).selectedContractId());
    for (int index = 1; index < 3; index++) {
      RollDecision unavailable = decisions.get(index);
      assertTrue(unavailable.unavailable());
      assertEquals("NO_SAFE_SUCCESSOR", unavailable.reason());
      assertNull(unavailable.selectedContractId());
    }
  }

  static Stream<Arguments> unavailableCases() {
    CalendarDefinition twoSessions = calendar(ROOT, List.of("2026-12-14", "2026-12-15"));
    CalendarDefinition threeSessions =
        calendar(ROOT, List.of("2026-12-14", "2026-12-15", "2026-12-16"));
    CalendarDefinition fourSessions =
        calendar(ROOT, List.of("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17"));
    return Stream.of(
        Arguments.of(
            "missing warmup",
            twoSessions,
            new RollPolicy(
                "roll-v1", POLICY_DIGEST, 2, List.of(candidate(A, "2026-12-18", FUTURE_CUTOFF))),
            List.of(daily(A, "2026-12-14", 10, Quality.COMPLETE)),
            "MISSING_WARMUP",
            open("2026-12-15")),
        Arguments.of(
            "missing history",
            threeSessions,
            new RollPolicy(
                "roll-v1", POLICY_DIGEST, 1, List.of(candidate(A, "2026-12-18", FUTURE_CUTOFF))),
            List.of(),
            "MISSING_HISTORY",
            open("2026-12-15")),
        Arguments.of(
            "missing GC cutoff",
            calendar("GC", List.of("2026-12-14", "2026-12-15")),
            new RollPolicy(
                "roll-v1",
                POLICY_DIGEST,
                1,
                List.of(
                    new Candidate(
                        "GC",
                        "GCZ1",
                        LocalDate.parse("2026-12-18"),
                        listing(),
                        null,
                        "missing",
                        CutoffKind.FIRST_NOTICE_OR_DELIVERY))),
            List.of(daily("GCZ1", "2026-12-14", 10, Quality.COMPLETE)),
            "MISSING_CUTOFF",
            open("2026-12-15")),
        Arguments.of(
            "wrong-kind GC cutoff",
            calendar("GC", List.of("2026-12-14", "2026-12-15")),
            new RollPolicy(
                "roll-v1",
                POLICY_DIGEST,
                1,
                List.of(
                    new Candidate(
                        "GC",
                        "GCZ1",
                        LocalDate.parse("2026-12-18"),
                        listing(),
                        FUTURE_CUTOFF,
                        "approved",
                        CutoffKind.OTHER_APPROVED))),
            List.of(daily("GCZ1", "2026-12-14", 10, Quality.COMPLETE)),
            "MISSING_CUTOFF",
            open("2026-12-15")),
        Arguments.of(
            "no safe successor",
            fourSessions,
            new RollPolicy(
                "roll-v1",
                POLICY_DIGEST,
                1,
                List.of(candidate(A, "2026-12-17", open("2026-12-17")))),
            List.of(
                daily(A, "2026-12-14", 10, Quality.COMPLETE),
                daily(A, "2026-12-15", 10, Quality.COMPLETE)),
            "NO_SAFE_SUCCESSOR",
            open("2026-12-16")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("unavailableCases")
  void emitsUnavailableDecisionWithReasonEffectiveTimeAndPolicyDigest(
      String name,
      CalendarDefinition calendar,
      RollPolicy policy,
      List<ReducedBucket> daily,
      String expectedReason,
      Instant expectedEffectiveTime) {
    List<RollDecision> decisions = select(policy, calendar, daily, close("2026-12-17"));
    RollDecision unavailable =
        decisions.stream()
            .filter(RollDecision::unavailable)
            .filter(decision -> decision.reason().equals(expectedReason))
            .findFirst()
            .orElseThrow(() ->
                new AssertionError(
                    "expected unavailable "
                        + expectedReason
                        + " in "
                        + decisions.stream().map(RollDecision::reason).toList()));
    assertEquals(expectedEffectiveTime, unavailable.effectiveTime());
    assertEquals(POLICY_DIGEST, unavailable.policyDigest());
    assertNull(unavailable.selectedContractId());
    assertTrue(unavailable.evidenceReferences() != null);
    assertNotNull(unavailable.decisionTime());
  }
}
