package com.melg.trading.strategies;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TtfmProfileConfigTest {
  @Test
  void defaultsMatchRestrictedProfile() {
    var config = TtfmProfileConfig.defaults(TtfmProfileConfig.PROFILE_ID);
    assertEquals(TtfmProfileConfig.PROFILE_ID, config.profileId());
    assertEquals(TtfmProfileConfig.DEFAULT_CONTRACT_ID, config.contractId());
    assertEquals(new BigDecimal("0.25"), config.tickSize());
    assertEquals(1, config.quantity());
    assertEquals(8, config.minStopTicks());
    assertEquals(2, config.entryOffsetTicks());
    assertEquals(0, config.stopBufferTicks());
    assertEquals(new BigDecimal("2.0"), config.targetR());
    assertEquals(new BigDecimal("2.0"), config.minRoomR());
    assertEquals(new BigDecimal("0.25"), config.maxWickFraction());
    assertEquals(2, config.maxWickInvalidations());
    assertEquals(1, config.maxAttemptsPerBias());
    assertEquals(LocalTime.of(11, 0), config.confirmationCutoff());
    assertEquals(LocalTime.of(14, 0), config.entryCutoff());
    assertEquals(1, config.flattenLeadMinutes());
    assertEquals(TtfmProfileConfig.REQUIRED_PAIR, config.timeframePair());
    assertEquals("FOUR_HOUR_CLOSURE", config.wickConfirmation());
    assertEquals("OFF", config.smtMode());
    assertEquals("FIXED_4H_15M", config.selectionPolicy());
  }

  @Test
  void warmupRequirementRecordsNativeLookbacks() {
    var requirement = TtfmProfileConfig.defaults(TtfmProfileConfig.PROFILE_ID).warmupRequirement();
    assertEquals(TtfmProfileConfig.PROFILE_ID, requirement.profileId());
    assertEquals(TtfmProfileConfig.SPEC_VERSION, requirement.profileVersion());
    assertEquals(25, requirement.dailyBiasPoiBars());
    assertEquals(22, requirement.m15ContextBars());
    assertEquals(5, requirement.h4WickAlignmentBars());
    assertEquals(20, requirement.h4ObjectiveBars());
    assertEquals(1, requirement.h1InvalidationBars());
  }

  @Test
  void buildsEffectiveExecutionIdentityFromConfiguredInstrumentAndQuantity() {
    var config =
        TtfmProfileConfig.forInstrument(
            TtfmProfileConfig.PROFILE_ID, "CUSTOM-CONTRACT", new BigDecimal("0.05"), 2);
    assertEquals("CUSTOM-CONTRACT", config.contractId());
    assertEquals(new BigDecimal("0.05"), config.tickSize());
    assertEquals(2, config.quantity());
    assertEquals(8, config.minStopTicks());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            TtfmProfileConfig.forInstrument(
                TtfmProfileConfig.PROFILE_ID, " ", new BigDecimal("0.05"), 2));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            TtfmProfileConfig.forInstrument(
                TtfmProfileConfig.PROFILE_ID, "CUSTOM-CONTRACT", new BigDecimal("0.05"), 0));
  }

  @Test
  void parsesSupportedOverridesAndRejectsUnsupportedSettings() {
    var config =
        TtfmProfileConfig.from(
            TtfmProfileConfig.PROFILE_ID,
            Map.ofEntries(
                Map.entry("min-stop-ticks", "9"),
                Map.entry("entry-offset-ticks", "3"),
                Map.entry("stop-buffer-ticks", "1"),
                Map.entry("target-r", "2.5"),
                Map.entry("min-room-r", "2.5"),
                Map.entry("max-wick-fraction", "0.2"),
                Map.entry("max-wick-invalidations", "1"),
                Map.entry("max-attempts-per-bias", "2"),
                Map.entry("confirmation-cutoff", "10:30"),
                Map.entry("entry-cutoff", "13:30"),
                Map.entry("flatten-lead-minutes", "2")));
    assertEquals(9, config.minStopTicks());
    assertEquals(3, config.entryOffsetTicks());
    assertEquals(1, config.stopBufferTicks());
    assertEquals(new BigDecimal("2.5"), config.targetR());
    assertEquals(new BigDecimal("2.5"), config.minRoomR());
    assertEquals(new BigDecimal("0.2"), config.maxWickFraction());
    assertEquals(1, config.maxWickInvalidations());
    assertEquals(2, config.maxAttemptsPerBias());
    assertEquals(LocalTime.of(10, 30), config.confirmationCutoff());
    assertEquals(LocalTime.of(13, 30), config.entryCutoff());
    assertEquals(2, config.flattenLeadMinutes());

    assertThrows(
        IllegalArgumentException.class,
        () -> TtfmProfileConfig.from(TtfmProfileConfig.PROFILE_ID, Map.of("unknown", "x")));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            TtfmProfileConfig.from(
                TtfmProfileConfig.PROFILE_ID, Map.of("wick-confirmation", "EITHER")));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            TtfmProfileConfig.from(
                TtfmProfileConfig.PROFILE_ID, Map.of("timeframe-pair", "H1/M5")));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            TtfmProfileConfig.from(
                TtfmProfileConfig.PROFILE_ID, Map.of("smt-mode", "CONTEXT_ONLY")));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            TtfmProfileConfig.from(
                TtfmProfileConfig.PROFILE_ID,
                Map.of("selection-policy", "SESSION_PREFERRED_WITH_UPWARD_FALLBACK")));
  }

  @Test
  void rejectsInvalidProfileAndValues() {
    assertThrows(IllegalArgumentException.class, () -> TtfmProfileConfig.defaults("OTHER"));
    assertThrows(
        IllegalArgumentException.class,
        () -> TtfmProfileConfig.from(TtfmProfileConfig.PROFILE_ID, Map.of("target-r", "-1")));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            TtfmProfileConfig.from(
                TtfmProfileConfig.PROFILE_ID,
                Map.of("confirmation-cutoff", "15:00", "entry-cutoff", "14:00")));
    assertTrue(
        TtfmProfileConfig.from(TtfmProfileConfig.PROFILE_ID, Map.of("max-attempts-per-bias", "2"))
                .maxAttemptsPerBias()
            == 2);
  }
}
