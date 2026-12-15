package com.melg.trading.marketdata.instruments;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** One entry of the instrument metadata document. */
@JsonIgnoreProperties(ignoreUnknown = false)
record MetadataDocument(String version, List<InstrumentMetadata> instruments) {}
