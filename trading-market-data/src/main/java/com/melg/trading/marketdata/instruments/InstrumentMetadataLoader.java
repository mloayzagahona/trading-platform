package com.melg.trading.marketdata.instruments;

import com.melg.trading.marketdata.MarketDataInputException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import tools.jackson.dataformat.yaml.YAMLMapper;

/** Loads and validates versioned instrument metadata from YAML. */
public final class InstrumentMetadataLoader {
  // Jackson 3 defaults to ignoring unknown properties; the documents demand strictness.
  private static final YAMLMapper MAPPER =
      YAMLMapper.builder()
          .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .build();

  private InstrumentMetadataLoader() {}

  /**
   * Reads the metadata file, rejecting unreadable files, missing versions, empty or duplicate
   * contract entries, and invalid entries.
   */
  public static InstrumentMetadataSet load(Path file) {
    Objects.requireNonNull(file, "file");
    if (!Files.isReadable(file)) {
      throw new MarketDataInputException(file.toString(), null, "file is missing or unreadable");
    }
    MetadataDocument document;
    try {
      document = MAPPER.readValue(file.toFile(), MetadataDocument.class);
    } catch (RuntimeException e) {
      throw new MarketDataInputException(file.toString(), null, describe(e));
    }
    if (document == null || document.version() == null || document.version().isBlank()) {
      throw new MarketDataInputException(
          file.toString(), null, "instrument metadata requires version");
    }
    if (document.instruments() == null || document.instruments().isEmpty()) {
      throw new MarketDataInputException(
          file.toString(), null, "instrument metadata requires at least one instrument entry");
    }
    Map<String, InstrumentMetadata> byContractId = new LinkedHashMap<>();
    for (InstrumentMetadata entry : document.instruments()) {
      if (byContractId.putIfAbsent(entry.contractId(), entry) != null) {
        throw new MarketDataInputException(
            file.toString(), null, "Duplicate contract id: " + entry.contractId());
      }
    }
    return new InstrumentMetadataSet(document.version(), Map.copyOf(byContractId));
  }

  private static String describe(RuntimeException e) {
    String message = e.getMessage();
    return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
  }
}
