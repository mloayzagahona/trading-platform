package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.PublicationEvidence;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ManifestRightsResolverTest {
  private static final PublicationEvidence.Rights REAL_WINDOW =
      new PublicationEvidence.Rights(
          "REF-A/2026-11-03",
          "massive",
          "account-a",
          Instant.parse("2026-11-03T00:00:00Z"),
          Instant.parse("2027-11-24T00:00:00Z"));

  private final ManifestRightsResolver resolver =
      new ManifestRightsResolver(Map.of("REF-A/2026-11-03", REAL_WINDOW));

  @Test
  void knownReferenceResolvesToRealWindow() {
    assertEquals(Optional.of(REAL_WINDOW), resolver.resolve("REF-A/2026-11-03"));
    assertTrue(
        resolver
            .resolve("REF-A/2026-11-03")
            .orElseThrow()
            .validUntil()
            .isBefore(Instant.parse("9999-12-31T23:59:59Z")));
  }

  @Test
  void unknownReferenceResolvesEmpty() {
    assertEquals(Optional.empty(), resolver.resolve("REF-UNKNOWN"));
  }

  @Test
  void nullReferenceResolvesEmpty() {
    assertEquals(Optional.empty(), resolver.resolve(null));
  }
}
