package com.melg.trading.marketdata.instruments;

import java.util.Map;
import java.util.Objects;

/** The validated instrument metadata document, keyed by contract id. */
public record InstrumentMetadataSet(String version, Map<String, InstrumentMetadata> byContractId) {
  public InstrumentMetadataSet {
    Objects.requireNonNull(version, "version");
    Objects.requireNonNull(byContractId, "byContractId");
    byContractId = Map.copyOf(byContractId);
    if (byContractId.isEmpty()) {
      throw new IllegalArgumentException("Instrument metadata set must not be empty");
    }
  }

  /** Returns the metadata for the configured contract, rejecting unknown contract ids. */
  public InstrumentMetadata requireContract(String contractId) {
    InstrumentMetadata metadata = byContractId.get(contractId);
    if (metadata == null) {
      throw new IllegalArgumentException("Unknown contract id: " + contractId);
    }
    return metadata;
  }
}
