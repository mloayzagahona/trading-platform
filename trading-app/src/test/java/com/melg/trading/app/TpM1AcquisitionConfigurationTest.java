package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class TpM1AcquisitionConfigurationTest {
  private static final String PROPERTY = TpM1AcquisitionConfiguration.RIGHTS_MANIFEST_PROPERTY;
  private static final String VALID_MANIFEST =
      """
      rights:
        - reference: "REF-A/2026-11-03"
          source: "massive"
          account: "account-a"
          validFrom: "2026-11-03T00:00:00Z"
          validUntil: "2027-11-24T00:00:00Z"
      """;

  @TempDir Path dir;

  @Test
  void unsetManifestFailsClosed() {
    Function<String, Optional<PublicationEvidence.Rights>> resolver =
        TpM1AcquisitionConfiguration.rightsResolver(environment(Map.of()));

    assertEquals(Optional.empty(), resolver.apply("REF-A/2026-11-03"));
  }

  @Test
  void blankManifestFailsClosed() {
    Function<String, Optional<PublicationEvidence.Rights>> resolver =
        TpM1AcquisitionConfiguration.rightsResolver(environment(Map.of(PROPERTY, "   ")));

    assertEquals(Optional.empty(), resolver.apply("REF-A/2026-11-03"));
  }

  @Test
  void validManifestResolvesRights() throws IOException {
    Path manifest = dir.resolve("rights.yaml");
    Files.writeString(manifest, VALID_MANIFEST);

    Function<String, Optional<PublicationEvidence.Rights>> resolver =
        TpM1AcquisitionConfiguration.rightsResolver(
            environment(Map.of(PROPERTY, manifest.toString())));

    assertEquals(
        Optional.of(
            new PublicationEvidence.Rights(
                "REF-A/2026-11-03",
                "massive",
                "account-a",
                Instant.parse("2026-11-03T00:00:00Z"),
                Instant.parse("2027-11-24T00:00:00Z"))),
        resolver.apply("REF-A/2026-11-03"));
  }

  @Test
  void missingManifestFailsLoudlyWithSanitizedCause() {
    Path missing = dir.resolve("absent.yaml");

    IllegalStateException failure =
        assertThrows(
            IllegalStateException.class,
            () ->
                TpM1AcquisitionConfiguration.rightsResolver(
                    environment(Map.of(PROPERTY, missing.toString()))));

    assertEquals("Rights manifest could not be loaded", failure.getMessage());
    MarketDataInputException cause =
        assertInstanceOf(MarketDataInputException.class, failure.getCause());
    assertTrue(cause.diagnostic().contains("file is missing or unreadable"), cause.diagnostic());
  }

  @Test
  void malformedManifestFailsLoudlyWithoutExposingSentinels() throws IOException {
    String sentinelAccount = "account-sentinel-value";
    String rawValue = "raw-malformed-sentinel";
    Path manifest = dir.resolve("malformed.yaml");
    Files.writeString(
        manifest,
        """
        rights:
          - reference: "REF-A"
            source: "massive"
            account: "%s"
            validFrom: "%s"
            validUntil: "2027-11-24T00:00:00Z"
        """
            .formatted(sentinelAccount, rawValue));

    IllegalStateException failure =
        assertThrows(
            IllegalStateException.class,
            () ->
                TpM1AcquisitionConfiguration.rightsResolver(
                    environment(Map.of(PROPERTY, manifest.toString()))));

    assertEquals("Rights manifest could not be loaded", failure.getMessage());
    assertFalse(failure.getMessage().contains(sentinelAccount), failure.getMessage());
    assertFalse(failure.getMessage().contains(rawValue), failure.getMessage());
    MarketDataInputException cause =
        assertInstanceOf(MarketDataInputException.class, failure.getCause());
    assertFalse(cause.diagnostic().contains(sentinelAccount), cause.diagnostic());
    assertFalse(cause.diagnostic().contains(rawValue), cause.diagnostic());
    assertTrue(cause.diagnostic().contains("invalid validFrom"), cause.diagnostic());
  }

  private static StandardEnvironment environment(Map<String, Object> properties) {
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources().addLast(new MapPropertySource("test", properties));
    return environment;
  }
}
