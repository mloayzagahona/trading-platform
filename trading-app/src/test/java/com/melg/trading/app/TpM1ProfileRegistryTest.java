package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.strategies.TtfmProfileConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.dataformat.yaml.YAMLMapper;

/** TP-M1 registry/effective-config resolution and T15 registry/unit behavior. */
class TpM1ProfileRegistryTest {
  private static final String PROFILE = TtfmProfileConfig.PROFILE_ID;
  @TempDir Path results;

  @Test
  void resolvesRestrictedProfileAndEmitsDeterministicHashedEffectiveConfig() throws Exception {
    Path first = Files.createDirectories(results.resolve("first"));
    Path second = Files.createDirectories(results.resolve("second"));
    runP4(first, "2");
    runP4(second, "2");

    Path file = first.resolve("run-0001").resolve(EffectiveConfig.FILE_NAME);
    assertTrue(Files.isRegularFile(file), "missing " + EffectiveConfig.FILE_NAME);
    byte[] content = Files.readAllBytes(file);
    assertEquals(
        -1, Files.mismatch(file, second.resolve("run-0001").resolve(EffectiveConfig.FILE_NAME)));
    String yaml = new String(content, StandardCharsets.UTF_8);
    Map<String, Object> parsed = parse(yaml);

    assertEquals(PROFILE, parsed.get("profile-id"));
    assertEquals(TtfmProfileConfig.SPEC_VERSION, parsed.get("specification-version"));
    assertEquals("MNQ-SYNTHETIC", parsed.get("contract-id"));
    assertEquals("0.25", parsed.get("tick-size"));
    assertEquals(2, parsed.get("quantity"));
    assertEquals(8, parsed.get("min-stop-ticks"));
    assertEquals(2, parsed.get("entry-offset-ticks"));
    assertEquals(0, parsed.get("stop-buffer-ticks"));
    assertEquals("2.0", parsed.get("target-r"));
    assertEquals("2.0", parsed.get("min-room-r"));
    assertEquals("0.25", parsed.get("max-wick-fraction"));
    assertEquals(2, parsed.get("max-wick-invalidations"));
    assertEquals(1, parsed.get("max-attempts-per-bias"));
    assertEquals("11:00", parsed.get("confirmation-cutoff"));
    assertEquals("14:00", parsed.get("entry-cutoff"));
    assertEquals(1, parsed.get("flatten-lead-minutes"));
    assertEquals("H4/M15", parsed.get("timeframe-pair"));
    assertEquals("FOUR_HOUR_CLOSURE", parsed.get("wick-confirmation"));
    assertEquals("OFF", parsed.get("smt-mode"));
    assertEquals("FIXED_4H_15M", parsed.get("selection-policy"));
    assertEquals("installed-native-defaults+forInstrument", parsed.get("resolution-source"));
    assertEquals(
        "contractId,tickSize,quantity=trading.backtesting.quantity",
        parsed.get("resolution-injection"));
    assertEquals("none", parsed.get("overlay-channel"));
    assertEquals(List.of(PROFILE), parsed.get("enabled-profile-ids"));
    assertEquals(List.of("2"), parsed.get("strategy-api-versions"));
    assertEquals(List.of("1"), parsed.get("provider-api-versions"));
    assertEquals(
        Map.of(PROFILE, TtfmProfileConfig.SPEC_VERSION), parsed.get("strategy-provider-versions"));
    @SuppressWarnings("unchecked")
    Map<String, Object> bindings = (Map<String, Object>) parsed.get("capability-bindings");
    assertNotNull(bindings);
    assertEquals("ttfm-detectors", bindings.get("ttfm.bias.v1"));
    assertEquals("ttfm-detectors", bindings.get("ttfm.objective.v1"));

    String hash = (String) parsed.get("effective-config-hash");
    assertTrue(hash.matches("[0-9a-f]{64}"), hash);
    String marker = "\neffective-config-hash: ";
    int markerIndex = yaml.lastIndexOf(marker);
    assertTrue(markerIndex > 0);
    String canonicalBody = yaml.substring(0, markerIndex);
    assertEquals(sha256(canonicalBody), hash);
  }

  @Test
  void disabledRestrictedProfileHasNoDisabledOutputsOrEffectiveConfigAcrossNewRuns()
      throws Exception {
    Path parent = Files.createDirectories(results.resolve("disabled"));
    String[] args =
        withoutRestrictedProfile(P4FixtureReplayTest.p4Args(parent, "2026-03-09T14:02:00Z"));
    for (int run = 1; run <= 2; run++) {
      try (var context = TradingApplication.application().run(args)) {
        assertTrue(context.isActive());
      }
      Path runDirectory = parent.resolve("run-000" + run);
      assertTrue(Files.isDirectory(runDirectory));
      assertFalse(Files.exists(runDirectory.resolve(EffectiveConfig.FILE_NAME)));
      assertEquals(1, Files.readAllLines(runDirectory.resolve("signals.csv")).size());
      assertEquals(1, Files.readAllLines(runDirectory.resolve("orders.csv")).size());
      assertEquals(1, Files.readAllLines(runDirectory.resolve("rejected-signals.csv")).size());
    }
  }

  private static void runP4(Path parent, String quantity) throws IOException {
    String[] args = P4FixtureReplayTest.p4Args(parent, "2026-03-09T14:02:00Z");
    for (int i = 0; i < args.length; i++) {
      if (args[i].equals("--trading.backtesting.quantity=1")) {
        args[i] = "--trading.backtesting.quantity=" + quantity;
      }
    }
    try (var context = TradingApplication.application().run(args)) {
      assertTrue(context.isActive());
    }
  }

  private static String[] withoutRestrictedProfile(String[] args) {
    var filtered = new java.util.ArrayList<String>();
    for (String arg : args) {
      if (!arg.startsWith("--trading.strategies.enabled-profile-ids=")) {
        filtered.add(arg);
      }
    }
    return filtered.toArray(String[]::new);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> parse(String yaml) {
    return YAMLMapper.builder().build().readValue(yaml, Map.class);
  }

  private static String sha256(String value) throws Exception {
    return HexFormat.of()
        .formatHex(
            MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
  }
}
