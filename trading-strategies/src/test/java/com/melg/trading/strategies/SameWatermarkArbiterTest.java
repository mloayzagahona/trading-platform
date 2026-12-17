package com.melg.trading.strategies;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.strategy.ArbitrationCandidate;
import com.melg.trading.core.strategy.ArbitrationRequest;
import com.melg.trading.core.strategy.ArbitrationStatus;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SameWatermarkArbiterTest {
  private static final Instant TIME = Instant.parse("2026-03-09T14:00:00Z");

  @Test
  void rejectsOpposingEligibleEntriesAsABatch() {
    var longCandidate = candidate("long-profile", 1, "L", Direction.LONG);
    var shortCandidate = candidate("short-profile", 0, "S", Direction.SHORT);
    var result =
        new SameWatermarkArbiter()
            .arbitrate(
                new ArbitrationRequest(TIME, List.of(longCandidate, shortCandidate), Set.of()));
    assertEquals(2, result.decisions().size());
    assertTrue(
        result.decisions().stream()
            .allMatch(d -> d.status() == ArbitrationStatus.REJECTED_OPPOSING_BATCH));
    assertTrue(result.selected().isEmpty());
  }

  @Test
  void selectsWinnerByPriorityThenStrategyIdThenSignalIdDeterministically() {
    var p = candidate("profile-b", 1, "sig-2", Direction.LONG);
    var q = candidate("profile-a", 1, "sig-3", Direction.LONG);
    var r = candidate("profile-a", 1, "sig-1", Direction.LONG);
    var s = candidate("priority-first", 0, "sig-9", Direction.LONG);
    var request = new ArbitrationRequest(TIME, List.of(p, q, r, s), Set.of());
    var result = new SameWatermarkArbiter().arbitrate(request);
    assertEquals(1, result.selected().size());
    assertEquals("sig-9", result.selected().getFirst().intentId());
    var reversed =
        new SameWatermarkArbiter()
            .arbitrate(new ArbitrationRequest(TIME, List.of(s, r, q, p), Set.of()));
    assertEquals(result, reversed);
  }

  @Test
  void tieBreaksAtEqualPriorityByProfileThenSignalId() {
    var p = candidate("profile-b", 1, "sig-1", Direction.LONG);
    var q = candidate("profile-a", 1, "sig-2", Direction.LONG);
    var r = candidate("profile-a", 1, "sig-1", Direction.LONG);
    var result =
        new SameWatermarkArbiter()
            .arbitrate(new ArbitrationRequest(TIME, List.of(p, q, r), Set.of()));
    assertEquals("profile-a", result.selected().getFirst().profileId());
    assertEquals("sig-1", result.selected().getFirst().intentId());
    assertEquals(
        2,
        result.decisions().stream()
            .filter(d -> d.status() == ArbitrationStatus.REJECTED_PRIORITY)
            .count());
  }

  @Test
  void exposureBlocksAllCandidatesForOccupiedContract() {
    var a = candidate("p1", 1, "i1", Direction.LONG);
    var b = candidate("p2", 2, "i2", Direction.SHORT);
    var result =
        new SameWatermarkArbiter()
            .arbitrate(new ArbitrationRequest(TIME, List.of(a, b), Set.of("MNQ")));
    assertTrue(
        result.decisions().stream()
            .allMatch(d -> d.status() == ArbitrationStatus.REJECTED_EXPOSURE));
    assertTrue(result.selected().isEmpty());
  }

  @Test
  void emptyBatchYieldsEmptyResult() {
    var result =
        new SameWatermarkArbiter().arbitrate(new ArbitrationRequest(TIME, List.of(), Set.of()));
    assertTrue(result.decisions().isEmpty());
  }

  private static ArbitrationCandidate candidate(
      String profile, int priority, String intentId, Direction direction) {
    BigDecimal entry = new BigDecimal("21500.00");
    BigDecimal stop =
        direction == Direction.LONG ? new BigDecimal("21498.00") : new BigDecimal("21502.00");
    BigDecimal target =
        direction == Direction.LONG ? new BigDecimal("21504.00") : new BigDecimal("21496.00");
    var intent =
        new TradeIntent(
            intentId,
            profile,
            "MNQ",
            direction,
            "RESTING_STOP",
            entry,
            stop,
            target,
            1,
            TIME,
            TIME.plusSeconds(3600),
            "setup-" + intentId,
            List.of());
    return new ArbitrationCandidate(profile, priority, intent);
  }
}
