package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import java.time.Instant;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.stream.Stream;

/** Immutable in-memory snapshot handle produced from a verified CSV generation. */
final class CsvSnapshotHandle implements SnapshotHandle {
  private final DatasetId id;
  private final SnapshotMetadata metadata;
  private final Map<String, Map<MarketFrame, NavigableMap<Instant, SnapshotBar>>> bars;
  private final RevocationGate revocations;
  private volatile boolean closed;

  CsvSnapshotHandle(
      DatasetId id,
      SnapshotMetadata metadata,
      Map<String, Map<MarketFrame, NavigableMap<Instant, SnapshotBar>>> bars,
      RevocationGate revocations) {
    this.revocations = revocations;
    this.id = Objects.requireNonNull(id, "id");
    this.metadata = Objects.requireNonNull(metadata, "metadata");
    this.bars = Objects.requireNonNull(bars, "bars");
  }

  @Override
  public DatasetId id() {
    return id;
  }

  @Override
  public SnapshotMetadata metadata() {
    revocations.requireReadable(id);
    return metadata;
  }

  @Override
  public Stream<SnapshotBar> find(
      String contractId, MarketFrame frame, Instant startInclusive, Instant endExclusive) {
    if (closed) {
      throw new SnapshotException("MD_RANGE_INVALID", "snapshot handle is closed");
    }
    if (contractId == null
        || contractId.isBlank()
        || frame == null
        || startInclusive == null
        || endExclusive == null
        || !startInclusive.isBefore(endExclusive)) {
      throw new SnapshotException("MD_RANGE_INVALID", "snapshot range is invalid");
    }
    revocations.requireReadable(id);
    if (metadata.contracts().stream()
        .noneMatch(contract -> contract.contractId().equals(contractId))) {
      throw new SnapshotException("MD_RANGE_INVALID", "contract is not in this snapshot");
    }
    Map<MarketFrame, NavigableMap<Instant, SnapshotBar>> contractBars = bars.get(contractId);
    if (contractBars == null) {
      return Stream.empty();
    }
    NavigableMap<Instant, SnapshotBar> frameBars = contractBars.get(frame);
    if (frameBars == null) {
      return Stream.empty();
    }
    Stream<SnapshotBar> range =
        frameBars.subMap(startInclusive, true, endExclusive, false).values().stream();
    return revocations == RevocationGate.NONE
        ? range
        : range.filter(bar -> {
          revocations.requireReadable(id);
          return true;
        });
  }

  @Override
  public void close() {
    closed = true;
  }
}
