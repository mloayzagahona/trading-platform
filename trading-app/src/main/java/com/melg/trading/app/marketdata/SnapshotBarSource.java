package com.melg.trading.app.marketdata;

import com.melg.trading.core.BarSource;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** Read-only {@link BarSource} adapter over one pinned published snapshot dataset. */
public final class SnapshotBarSource implements BarSource {
  private final SnapshotRepository repository;
  private final DatasetId datasetId;
  private final String contractId;
  private final Instant fromInclusive;
  private final Instant toExclusive;

  public SnapshotBarSource(
      SnapshotRepository repository,
      DatasetId datasetId,
      String contractId,
      Instant fromInclusive,
      Instant toExclusive) {
    this.repository = Objects.requireNonNull(repository, "repository");
    this.datasetId = Objects.requireNonNull(datasetId, "datasetId");
    this.contractId = Objects.requireNonNull(contractId, "contractId");
    this.fromInclusive = Objects.requireNonNull(fromInclusive, "fromInclusive");
    this.toExclusive = Objects.requireNonNull(toExclusive, "toExclusive");
    if (contractId.isBlank() || !fromInclusive.isBefore(toExclusive)) {
      throw new IllegalArgumentException("snapshot bar source requires a contract and range");
    }
  }

  @Override
  public Stream<CandleBar> open() {
    List<CandleBar> bars = new ArrayList<>();
    try (SnapshotHandle handle = repository.open(datasetId);
        Stream<SnapshotBar> stream =
            handle.find(contractId, MarketFrame.M1, fromInclusive, toExclusive)) {
      List<SnapshotBar> ordered = stream.sorted(Comparator.comparing(SnapshotBar::start)).toList();
      long sequence = 0;
      for (SnapshotBar bar : ordered) {
        bars.add(toCandleBar(bar, ++sequence));
      }
    }
    return bars.stream();
  }

  private CandleBar toCandleBar(SnapshotBar bar, long sequence) {
    Instant end = bar.start().plusSeconds(60);
    if (bar.frame() != MarketFrame.M1
        || !bar.contractId().equals(contractId)
        || bar.availability().isBefore(end)) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "M1 snapshot bar is invalid");
    }
    if (bar.quality() == Quality.INVALID || bar.quality() == Quality.UNKNOWN_GAP) {
      throw new SnapshotException("MD_SNAPSHOT_INVALID", "M1 snapshot bar is not replayable");
    }
    boolean truncated =
        bar.quality() == Quality.TRUNCATED || bar.quality() == Quality.PARTIAL_RANGE;
    return new CandleBar(
        contractId,
        Timeframe.MINUTE_1,
        bar.start(),
        end,
        bar.availability(),
        sequence,
        bar.open(),
        bar.high(),
        bar.low(),
        bar.close(),
        bar.volume(),
        truncated);
  }
}
