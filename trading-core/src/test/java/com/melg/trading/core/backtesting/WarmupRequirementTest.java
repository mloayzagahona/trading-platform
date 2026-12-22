package com.melg.trading.core.backtesting;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class WarmupRequirementTest {
  @ParameterizedTest
  @EmptySource
  @ValueSource(strings = " ")
  void rejectsBlankProfileIdentity(String blank) {
    assertThrows(
        IllegalArgumentException.class, () -> new WarmupRequirement(blank, "1", 1, 1, 1, 1, 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WarmupRequirement("PROFILE", blank, 1, 1, 1, 1, 1));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1})
  void rejectsNonPositiveHistoryCounts(int invalid) {
    assertThrows(
        IllegalArgumentException.class,
        () -> new WarmupRequirement("PROFILE", "1", invalid, 1, 1, 1, 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WarmupRequirement("PROFILE", "1", 1, invalid, 1, 1, 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WarmupRequirement("PROFILE", "1", 1, 1, invalid, 1, 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WarmupRequirement("PROFILE", "1", 1, 1, 1, invalid, 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WarmupRequirement("PROFILE", "1", 1, 1, 1, 1, invalid));
  }
}
