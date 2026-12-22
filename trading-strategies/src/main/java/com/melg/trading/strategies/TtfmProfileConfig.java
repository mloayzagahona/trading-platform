package com.melg.trading.strategies;

import com.melg.trading.core.backtesting.WarmupRequirement;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.Map;
import java.util.Set;

/** Validated immutable configuration for the restricted TTFM_2027_POC_FIXED_H4_M15 profile. */
public record TtfmProfileConfig(
    String profileId,
    String contractId,
    BigDecimal tickSize,
    int quantity,
    int minStopTicks,
    int entryOffsetTicks,
    int stopBufferTicks,
    BigDecimal targetR,
    BigDecimal minRoomR,
    BigDecimal maxWickFraction,
    int maxWickInvalidations,
    int maxAttemptsPerBias,
    LocalTime confirmationCutoff,
    LocalTime entryCutoff,
    int flattenLeadMinutes,
    String timeframePair,
    String wickConfirmation,
    String smtMode,
    String selectionPolicy) {
  public static final String PROFILE_ID = "TTFM_2027_POC_FIXED_H4_M15";
  public static final String DEFAULT_CONTRACT_ID = "MNQ-SYNTHETIC";
  public static final String SPEC_VERSION = "0.7";
  public static final String REQUIRED_PAIR = "H4/M15";
  public static final String REQUIRED_WICK_CONFIRMATION = "FOUR_HOUR_CLOSURE";
  public static final String REQUIRED_SMT_MODE = "OFF";
  public static final String REQUIRED_SELECTION = "FIXED_4H_15M";

  private static final int DAILY_BIAS_POI_BARS = 25;
  private static final int M15_CONTEXT_BARS = 22;
  private static final int H4_WICK_ALIGNMENT_BARS = 5;
  private static final int H4_OBJECTIVE_BARS = 20;
  private static final int H1_INVALIDATION_BARS = 1;

  private static final Set<String> SUPPORTED_SETTINGS =
      Set.of(
          "target-r",
          "entry-offset-ticks",
          "min-stop-ticks",
          "stop-buffer-ticks",
          "min-room-r",
          "max-wick-fraction",
          "max-wick-invalidations",
          "max-attempts-per-bias",
          "confirmation-cutoff",
          "entry-cutoff",
          "flatten-lead-minutes",
          "timeframe-pair",
          "wick-confirmation",
          "smt-mode",
          "selection-policy");

  public TtfmProfileConfig {
    if (!PROFILE_ID.equals(profileId)) {
      throw new IllegalArgumentException("unsupported profile: " + profileId);
    }
    if (contractId == null || contractId.isBlank()) {
      throw new IllegalArgumentException("contractId must not be blank");
    }
    if (tickSize == null || tickSize.signum() <= 0) {
      throw new IllegalArgumentException("tickSize must be positive");
    }
    if (quantity <= 0) {
      throw new IllegalArgumentException("quantity must be positive");
    }
    if (minStopTicks <= 0 || entryOffsetTicks < 0 || stopBufferTicks < 0) {
      throw new IllegalArgumentException("tick counts must be non-negative with positive minimum");
    }
    if (targetR == null || targetR.signum() <= 0 || minRoomR == null || minRoomR.signum() <= 0) {
      throw new IllegalArgumentException("target ratios must be positive");
    }
    if (maxWickFraction == null
        || maxWickFraction.signum() < 0
        || maxWickFraction.compareTo(BigDecimal.ONE) > 0) {
      throw new IllegalArgumentException("maxWickFraction must be within [0,1]");
    }
    if (maxWickInvalidations < 0 || maxAttemptsPerBias < 1 || maxAttemptsPerBias > 2) {
      throw new IllegalArgumentException("invalid invalidation or attempt limits");
    }
    if (confirmationCutoff == null
        || entryCutoff == null
        || !confirmationCutoff.isBefore(entryCutoff)) {
      throw new IllegalArgumentException("cutoff times must be ordered");
    }
    if (flattenLeadMinutes <= 0) {
      throw new IllegalArgumentException("flattenLeadMinutes must be positive");
    }
    if (!REQUIRED_PAIR.equals(timeframePair)) {
      throw new IllegalArgumentException("unsupported timeframe pair: " + timeframePair);
    }
    if (!REQUIRED_WICK_CONFIRMATION.equals(wickConfirmation)) {
      throw new IllegalArgumentException("unsupported wick confirmation: " + wickConfirmation);
    }
    if (!REQUIRED_SMT_MODE.equals(smtMode)) {
      throw new IllegalArgumentException("unsupported SMT mode: " + smtMode);
    }
    if (!REQUIRED_SELECTION.equals(selectionPolicy)) {
      throw new IllegalArgumentException("unsupported selection policy: " + selectionPolicy);
    }
  }

  public static TtfmProfileConfig defaults(String profileId) {
    return new TtfmProfileConfig(
        profileId,
        DEFAULT_CONTRACT_ID,
        new BigDecimal("0.25"),
        1,
        8,
        2,
        0,
        new BigDecimal("2.0"),
        new BigDecimal("2.0"),
        new BigDecimal("0.25"),
        2,
        1,
        LocalTime.of(11, 0),
        LocalTime.of(14, 0),
        1,
        REQUIRED_PAIR,
        REQUIRED_WICK_CONFIRMATION,
        REQUIRED_SMT_MODE,
        REQUIRED_SELECTION);
  }

  /**
   * Returns structural history minima, not a guarantee of qualifying setup evidence. The D1 count
   * covers 20 prior positions, two left neighbors, and three formation bars. The M15 count covers
   * 20 center positions and two left neighbors; right-side confirmation uses bars inside that
   * horizon.
   */
  public WarmupRequirement warmupRequirement() {
    return new WarmupRequirement(
        PROFILE_ID,
        SPEC_VERSION,
        DAILY_BIAS_POI_BARS,
        M15_CONTEXT_BARS,
        H4_WICK_ALIGNMENT_BARS,
        H4_OBJECTIVE_BARS,
        H1_INVALIDATION_BARS);
  }

  /** Builds effective profile execution identity from validated instrument and backtest facts. */
  public static TtfmProfileConfig forInstrument(
      String profileId, String contractId, BigDecimal tickSize, int quantity) {
    TtfmProfileConfig base = defaults(profileId);
    return new TtfmProfileConfig(
        base.profileId(),
        contractId,
        tickSize,
        quantity,
        base.minStopTicks(),
        base.entryOffsetTicks(),
        base.stopBufferTicks(),
        base.targetR(),
        base.minRoomR(),
        base.maxWickFraction(),
        base.maxWickInvalidations(),
        base.maxAttemptsPerBias(),
        base.confirmationCutoff(),
        base.entryCutoff(),
        base.flattenLeadMinutes(),
        base.timeframePair(),
        base.wickConfirmation(),
        base.smtMode(),
        base.selectionPolicy());
  }

  /** Parses supported overrides and rejects unknown or unsupported settings. */
  public static TtfmProfileConfig from(String profileId, Map<String, String> settings) {
    var base = defaults(profileId);
    if (settings == null) {
      return base;
    }
    for (String key : settings.keySet()) {
      if (!SUPPORTED_SETTINGS.contains(key)) {
        throw new IllegalArgumentException("unsupported profile setting: " + key);
      }
    }
    return new TtfmProfileConfig(
        profileId,
        base.contractId(),
        base.tickSize(),
        base.quantity(),
        intSetting(settings, "min-stop-ticks", base.minStopTicks()),
        intSetting(settings, "entry-offset-ticks", base.entryOffsetTicks()),
        intSetting(settings, "stop-buffer-ticks", base.stopBufferTicks()),
        decimalSetting(settings, "target-r", base.targetR()),
        decimalSetting(settings, "min-room-r", base.minRoomR()),
        decimalSetting(settings, "max-wick-fraction", base.maxWickFraction()),
        intSetting(settings, "max-wick-invalidations", base.maxWickInvalidations()),
        intSetting(settings, "max-attempts-per-bias", base.maxAttemptsPerBias()),
        timeSetting(settings, "confirmation-cutoff", base.confirmationCutoff()),
        timeSetting(settings, "entry-cutoff", base.entryCutoff()),
        intSetting(settings, "flatten-lead-minutes", base.flattenLeadMinutes()),
        settings.getOrDefault("timeframe-pair", base.timeframePair()),
        settings.getOrDefault("wick-confirmation", base.wickConfirmation()),
        settings.getOrDefault("smt-mode", base.smtMode()),
        settings.getOrDefault("selection-policy", base.selectionPolicy()));
  }

  private static int intSetting(Map<String, String> settings, String key, int defaultValue) {
    String value = settings.get(key);
    return value == null ? defaultValue : Integer.parseInt(value);
  }

  private static BigDecimal decimalSetting(
      Map<String, String> settings, String key, BigDecimal defaultValue) {
    String value = settings.get(key);
    return value == null ? defaultValue : new BigDecimal(value);
  }

  private static LocalTime timeSetting(
      Map<String, String> settings, String key, LocalTime defaultValue) {
    String value = settings.get(key);
    return value == null ? defaultValue : LocalTime.parse(value);
  }
}
