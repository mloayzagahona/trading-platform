package com.melg.trading.marketdata.instruments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InstrumentMetadataLoaderTest {
  private static final String VALID =
      """
      version: 2026-01
      instruments:
        - contractId: MNQ-SYNTHETIC
          root: MNQ
          exchange: NQ
          tickSize: 0.25
          pointValue: 2.00
          currency: USD
      """;

  @TempDir Path dir;

  @Test
  void loadsValidMetadata() throws IOException {
    InstrumentMetadataSet set = InstrumentMetadataLoader.load(write(VALID));

    assertEquals("2026-01", set.version());
    InstrumentMetadata metadata = set.requireContract("MNQ-SYNTHETIC");
    assertEquals("MNQ", metadata.root());
    assertEquals("NQ", metadata.exchange());
    assertEquals(new BigDecimal("0.25"), metadata.tickSize());
    assertEquals(new BigDecimal("2.00"), metadata.pointValue());
    assertEquals("USD", metadata.currency());
  }

  @Test
  void rejectsMissingFile() {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> InstrumentMetadataLoader.load(dir.resolve("absent.yaml")));

    assertTrue(failure.diagnostic().contains("file is missing or unreadable"));
    assertEquals(dir.resolve("absent.yaml").toString(), failure.file());
  }

  @Test
  void rejectsMissingVersion() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                InstrumentMetadataLoader.load(
                    write(
                        """
                        instruments:
                          - contractId: MNQ-SYNTHETIC
                            root: MNQ
                            exchange: NQ
                            tickSize: 0.25
                            pointValue: 2.00
                            currency: USD
                        """)));

    assertTrue(failure.diagnostic().contains("requires version"));
  }

  @Test
  void rejectsEmptyInstruments() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> InstrumentMetadataLoader.load(write("version: 2026-01\ninstruments: []\n")));

    assertTrue(failure.diagnostic().contains("at least one instrument entry"));
  }

  @Test
  void rejectsDuplicateContractIds() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () ->
                InstrumentMetadataLoader.load(
                    write(
                        """
                        version: 2026-01
                        instruments:
                          - contractId: MNQ-SYNTHETIC
                            root: MNQ
                            exchange: NQ
                            tickSize: 0.25
                            pointValue: 2.00
                            currency: USD
                          - contractId: MNQ-SYNTHETIC
                            root: M2K
                            exchange: NQ
                            tickSize: 0.25
                            pointValue: 0.50
                            currency: USD
                        """)));

    assertTrue(failure.diagnostic().contains("Duplicate contract id"));
  }

  @Test
  void rejectsEntryMissingContractId() throws IOException {
    assertInvalidEntry(
        """
        version: 2026-01
        instruments:
          - root: MNQ
            exchange: NQ
            tickSize: 0.25
            pointValue: 2.00
            currency: USD
        """,
        "contractId");
  }

  @Test
  void rejectsEntryWithNonPositiveTickSize() throws IOException {
    assertInvalidEntry(
        """
        version: 2026-01
        instruments:
          - contractId: MNQ-SYNTHETIC
            root: MNQ
            exchange: NQ
            tickSize: 0
            pointValue: 2.00
            currency: USD
        """,
        "tickSize");
  }

  @Test
  void rejectsEntryWithNeitherPointValueNorMultiplier() throws IOException {
    assertInvalidEntry(
        """
        version: 2026-01
        instruments:
          - contractId: MNQ-SYNTHETIC
            root: MNQ
            exchange: NQ
            tickSize: 0.25
            currency: USD
        """,
        "pointValue or multiplier");
  }

  @Test
  void acceptsEntryCarryingMultiplierInsteadOfPointValue() throws IOException {
    InstrumentMetadataSet set =
        InstrumentMetadataLoader.load(
            write(
                """
                version: 2026-01
                instruments:
                  - contractId: MNQ-SYNTHETIC
                    root: MNQ
                    exchange: NQ
                    tickSize: 0.25
                    multiplier: 2.00
                    currency: USD
                """));

    assertEquals(new BigDecimal("2.00"), set.requireContract("MNQ-SYNTHETIC").multiplier());
  }

  @Test
  void rejectsUnknownProperties() throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> InstrumentMetadataLoader.load(write(VALID + "unexpected: value\n")));

    assertTrue(failure.diagnostic().contains("Unrecognized property"));
  }

  @Test
  void rejectsUnknownContractId() throws IOException {
    InstrumentMetadataSet set = InstrumentMetadataLoader.load(write(VALID));

    IllegalArgumentException failure =
        assertThrows(IllegalArgumentException.class, () -> set.requireContract("UNKNOWN"));

    assertTrue(failure.getMessage().contains("Unknown contract id"));
  }

  private void assertInvalidEntry(String yaml, String expectedReasonFragment) throws IOException {
    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class, () -> InstrumentMetadataLoader.load(write(yaml)));

    assertTrue(
        failure.diagnostic().contains(expectedReasonFragment),
        "expected diagnostic to contain '"
            + expectedReasonFragment
            + "' but was: "
            + failure.diagnostic());
  }

  private Path write(String content) throws IOException {
    Path file = dir.resolve("instruments.yaml");
    Files.writeString(file, content);
    return file;
  }
}
