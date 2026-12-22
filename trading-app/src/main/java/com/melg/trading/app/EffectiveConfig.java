package com.melg.trading.app;

import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.strategies.EnabledStrategy;
import com.melg.trading.strategies.StrategyPlan;
import com.melg.trading.strategies.TtfmProfileConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Resolves the restricted TTFM profile's effective configuration and renders its hashed YAML
 * artifact. Resolution is installed native defaults plus {@code forInstrument} injection of
 * instrument contract/tick and backtesting quantity; no overlay settings channel exists.
 */
final class EffectiveConfig {
  static final String FILE_NAME = "effective-config.yaml";
  private static final String SCHEMA_VERSION = "1";

  private final TtfmProfileConfig profile;
  private final StrategyPlan plan;
  private final String canonicalText;

  private EffectiveConfig(TtfmProfileConfig profile, StrategyPlan plan) {
    this.profile = profile;
    this.plan = plan;
    this.canonicalText = render(profile, plan);
  }

  static Optional<EffectiveConfig> resolve(
      StrategyPlan plan, InstrumentFacts instrumentFacts, BacktestConfiguration backtest) {
    boolean enabled =
        plan.strategies().stream()
            .anyMatch(
                strategy -> strategy.descriptor().profileId().equals(TtfmProfileConfig.PROFILE_ID));
    // Without a backtest configuration the profile is not evaluated through the backtest engine,
    // so there is no resolved instrument identity to publish.
    if (!enabled || backtest == null) {
      return Optional.empty();
    }
    return Optional.of(
        new EffectiveConfig(InstalledProviders.ttfmProfileConfig(instrumentFacts, backtest), plan));
  }

  String canonicalText() {
    return canonicalText;
  }

  String sha256() {
    return hash(canonicalText);
  }

  String yaml() {
    return canonicalText + "\n" + "effective-config-hash: " + sha256() + "\n";
  }

  void write(Path directory) throws IOException {
    Path temporary = Files.createTempFile(directory, ".effective-config-", ".tmp");
    try {
      Files.writeString(temporary, yaml(), StandardCharsets.UTF_8);
      Files.move(
          temporary,
          directory.resolve(FILE_NAME),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      try {
        Files.deleteIfExists(temporary);
      } catch (IOException cleanup) {
        e.addSuppressed(cleanup);
      }
      throw e;
    }
  }

  private static String render(TtfmProfileConfig profile, StrategyPlan plan) {
    var lines = new ArrayList<String>();
    lines.add("schema-version: " + SCHEMA_VERSION);
    lines.add("profile-id: " + quote(profile.profileId()));
    lines.add("specification-version: " + quote(TtfmProfileConfig.SPEC_VERSION));
    lines.add("contract-id: " + quote(profile.contractId()));
    lines.add("tick-size: " + quote(profile.tickSize().toPlainString()));
    lines.add("quantity: " + profile.quantity());
    lines.add("min-stop-ticks: " + profile.minStopTicks());
    lines.add("entry-offset-ticks: " + profile.entryOffsetTicks());
    lines.add("stop-buffer-ticks: " + profile.stopBufferTicks());
    lines.add("target-r: " + quote(profile.targetR().toPlainString()));
    lines.add("min-room-r: " + quote(profile.minRoomR().toPlainString()));
    lines.add("max-wick-fraction: " + quote(profile.maxWickFraction().toPlainString()));
    lines.add("max-wick-invalidations: " + profile.maxWickInvalidations());
    lines.add("max-attempts-per-bias: " + profile.maxAttemptsPerBias());
    lines.add("confirmation-cutoff: " + quote(profile.confirmationCutoff().toString()));
    lines.add("entry-cutoff: " + quote(profile.entryCutoff().toString()));
    lines.add("flatten-lead-minutes: " + profile.flattenLeadMinutes());
    lines.add("timeframe-pair: " + quote(profile.timeframePair()));
    lines.add("wick-confirmation: " + quote(profile.wickConfirmation()));
    lines.add("smt-mode: " + quote(profile.smtMode()));
    lines.add("selection-policy: " + quote(profile.selectionPolicy()));
    lines.add("resolution-source: " + quote("installed-native-defaults+forInstrument"));
    lines.add(
        "resolution-injection: "
            + quote("contractId,tickSize,quantity=trading.backtesting.quantity"));
    lines.add("overlay-channel: " + quote("none"));
    lines.add("enabled-profile-ids:");
    for (EnabledStrategy strategy : plan.strategies()) {
      lines.add("  - " + quote(strategy.descriptor().profileId()));
    }
    lines.add("strategy-api-versions:");
    for (String version : plan.strategyApiVersions()) {
      lines.add("  - " + quote(version));
    }
    lines.add("provider-api-versions:");
    for (String version : plan.providerApiVersions()) {
      lines.add("  - " + quote(version));
    }
    lines.add("strategy-provider-versions:");
    for (EnabledStrategy strategy : plan.strategies()) {
      lines.add(
          "  "
              + quote(strategy.descriptor().profileId())
              + ": "
              + quote(strategy.descriptor().providerVersion()));
    }
    lines.add("capability-bindings:");
    for (var entry : new TreeMap<>(plan.capabilityBindings()).entrySet()) {
      lines.add("  " + quote(entry.getKey()) + ": " + quote(entry.getValue()));
    }
    return String.join("\n", lines);
  }

  private static String quote(String value) {
    return "'" + value.replace("'", "''") + "'";
  }

  private static String hash(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }
}
