package com.melg.trading.app.baseline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Pins the frozen-config record: deterministic identity hash, wall-clock exclusion, rights label.
 */
class FrozenEvaluationConfigTest {

  private static final Instant EVALUATION_START = Instant.parse("2026-11-01T00:00:00Z");
  private static final Instant EVALUATION_END_EXCLUSIVE = Instant.parse("2026-12-01T00:00:00Z");
  private static final String DATASET_PLAN_ID = "plan-6da1037099049b72";
  private static final String DATASET_ID = "21662925-dca5-4ce8-b615-ae94bebad7b4";
  private static final String PROFILE_ID = "TTFM_2027_POC_FIXED_H4_M15";
  private static final String PROFILE_VERSION = "v0.7";
  private static final String CALENDAR_DIGEST =
      "d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860";
  private static final String RIGHTS_REFERENCE = "MASSIVE-TOS-2026-11-24/2026-11-03";
  private static final String COST_MODEL_IDENTITY = "TRADE_PRICE_PROXY_V1";
  private static final Pattern LOWER_HEX_64 = Pattern.compile("[0-9a-f]{64}");

  @Test
  void freezeProducesDeterministicHashBeforeInspection() {
    var first = freeze();
    var second = freeze();

    assertEquals(first.freezeHash(), second.freezeHash());
    assertTrue(LOWER_HEX_64.matcher(first.freezeHash()).matches());
  }

  @Test
  void hashExcludesWallClockAndOutputPath() {
    var earlyFreeze =
        new FrozenEvaluationConfig(
            EVALUATION_START,
            EVALUATION_END_EXCLUSIVE,
            DATASET_PLAN_ID,
            DATASET_ID,
            PROFILE_ID,
            PROFILE_VERSION,
            CALENDAR_DIGEST,
            RIGHTS_REFERENCE,
            COST_MODEL_IDENTITY,
            Instant.parse("2026-11-01T00:00:00Z"));
    var lateFreeze =
        new FrozenEvaluationConfig(
            EVALUATION_START,
            EVALUATION_END_EXCLUSIVE,
            DATASET_PLAN_ID,
            DATASET_ID,
            PROFILE_ID,
            PROFILE_VERSION,
            CALENDAR_DIGEST,
            RIGHTS_REFERENCE,
            COST_MODEL_IDENTITY,
            Instant.parse("2026-12-25T18:30:00Z"));

    assertEquals(earlyFreeze.freezeHash(), lateFreeze.freezeHash());
  }

  @Test
  void rightsReferencePresentInRecord() {
    assertEquals(RIGHTS_REFERENCE, freeze().rightsReference());
  }

  private static FrozenEvaluationConfig freeze() {
    return FrozenEvaluationConfig.freeze(
        EVALUATION_START,
        EVALUATION_END_EXCLUSIVE,
        DATASET_PLAN_ID,
        DATASET_ID,
        PROFILE_ID,
        PROFILE_VERSION,
        CALENDAR_DIGEST,
        RIGHTS_REFERENCE,
        COST_MODEL_IDENTITY);
  }
}
