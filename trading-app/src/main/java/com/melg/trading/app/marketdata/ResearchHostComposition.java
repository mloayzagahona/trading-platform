package com.melg.trading.app.marketdata;

import com.melg.trading.app.marketdata.ResearchReplayRunner.Store;
import com.melg.trading.backtesting.PinnedSnapshotReplay;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository.Inputs;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/** Binds explicit research stores; the host owns one writer per profile. */
public final class ResearchHostComposition {
  private final ResearchReplayRunner runner;

  public ResearchHostComposition(
      Path csvRoot,
      SnapshotAccess access,
      Function<DatasetId, Inputs> csvInputs,
      Supplier<SnapshotRepository> databaseStore,
      BiFunction<Store, DatasetId, PlannedRange> trustedCoverage,
      RevocationGate revocations) {
    Objects.requireNonNull(csvInputs, "csvInputs");
    var csv =
        new CanonicalCsvSnapshotRepository(
            csvRoot,
            access::requireProfile,
            id -> {
              access.requireDataset(Operation.REPLAY, id);
              revocations.requireReadable(id);
              return csvInputs.apply(id);
            },
            revocations);
    runner =
        new ResearchReplayRunner(
            Map.of(Store.CSV, () -> csv, Store.TIMESCALEDB, databaseStore),
            trustedCoverage,
            new PinnedSnapshotReplay(revocations));
  }

  public ResearchReplayRunner runner() {
    return runner;
  }
}
