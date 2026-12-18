package com.melg.trading.app;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** The {@code trading.strategies} configuration surface: enabled profile IDs only. */
@ConfigurationProperties(StrategyProperties.PREFIX)
record StrategyProperties(@DefaultValue("") List<String> enabledProfileIds) {
  static final String PREFIX = "trading.strategies";

  /** The enabled-profile list plus the nested jadecap namespace. */
  static final List<String> KNOWN_KEYS = List.of("enabled-profile-ids", "jadecap");

  StrategyProperties {
    enabledProfileIds =
        enabledProfileIds == null
            ? List.of()
            : enabledProfileIds.stream()
                .filter(value -> value != null && !value.isBlank())
                .toList();
  }

  static StrategyProperties empty() {
    return new StrategyProperties(List.of());
  }
}
