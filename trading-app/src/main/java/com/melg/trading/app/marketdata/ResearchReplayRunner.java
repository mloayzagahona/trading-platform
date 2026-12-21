package com.melg.trading.app.marketdata;

import com.melg.trading.analysis.replay.ResearchAnalysis;
import com.melg.trading.analysis.replay.ResearchAnalysis.Rule;
import com.melg.trading.backtesting.PinnedSnapshotReplay;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Explicit research composition that owns the selected pin and closes it after one run. */
public final class ResearchReplayRunner {
  public static final String NUMERIC_POLICY = "DECIMAL(34,HALF_EVEN)";

  public enum Store {
    CSV,
    TIMESCALEDB
  }

  public sealed interface Pin permits Current, Explicit {}

  public record Current(String profileId) implements Pin {
    public Current {
      if (profileId == null || profileId.isBlank()) {
        throw new IllegalArgumentException("profile is required");
      }
    }
  }

  public record Explicit(DatasetId datasetId) implements Pin {
    public Explicit {
      Objects.requireNonNull(datasetId, "datasetId");
    }
  }

  public record Request(
      Store store, Pin pin, ReplayRange range, Instant warmupFrom, Map<MarketFrame, Rule> rules) {
    public Request {
      Objects.requireNonNull(store, "store");
      Objects.requireNonNull(pin, "pin");
      Objects.requireNonNull(range, "range");
      Objects.requireNonNull(warmupFrom, "warmupFrom");
      rules = Map.copyOf(Objects.requireNonNull(rules, "rules"));
    }
  }

  public interface Inspector {
    void onRoll(RollDecision roll);

    void onSnapshot(ResearchSnapshot group);

    default void onReset(RootSeed seed) {}

    default void onStrict(Instant asOf) {}
  }

  private final Map<Store, Supplier<SnapshotRepository>> stores;
  private final BiFunction<Store, DatasetId, PlannedRange> trustedCoverage;
  private final PinnedSnapshotReplay replay;

  public ResearchReplayRunner(
      Map<Store, Supplier<SnapshotRepository>> stores,
      BiFunction<Store, DatasetId, PlannedRange> trustedCoverage,
      PinnedSnapshotReplay replay) {
    this.stores = Map.copyOf(Objects.requireNonNull(stores, "stores"));
    this.trustedCoverage = Objects.requireNonNull(trustedCoverage, "trustedCoverage");
    this.replay = Objects.requireNonNull(replay, "replay");
  }

  public ResearchReplayResult run(Request request, Inspector inspector) {
    Objects.requireNonNull(request, "request");
    Objects.requireNonNull(inspector, "inspector");
    try {
      Supplier<SnapshotRepository> supplier = stores.get(request.store());
      if (supplier == null) {
        throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "selected store is unavailable");
      }
      SnapshotRepository repository = supplier.get();
      if (repository == null) {
        throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "selected store is unavailable");
      }
      try (SnapshotHandle handle = open(repository, request.pin())) {
        PlannedRange coverage = trustedCoverage.apply(request.store(), handle.id());
        if (coverage == null) {
          throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY dataset authorization denied");
        }
        ResearchReplayObservation observation =
            new ResearchReplayObservation(new ResearchAnalysis(request.rules()), inspector);
        Map<MarketFrame, Integer> warmupCounts =
            request.rules().entrySet().stream()
                .collect(
                    Collectors.toUnmodifiableMap(
                        Map.Entry::getKey, entry -> entry.getValue().warmupBars()));
        replay.replay(
            handle, request.range(), request.warmupFrom(), warmupCounts, coverage, observation);
        SnapshotMetadata metadata = handle.metadata();
        if (metadata.m1LogicalDigest() == null || metadata.m1LogicalDigest().isBlank()) {
          throw new SnapshotException("MD_SNAPSHOT_INVALID", "M1 logical digest is missing");
        }
        ResearchRunTrace trace = ResearchTraceAssembly.assemble(request, metadata, observation);
        return new ResearchReplayResult(metadata.m1LogicalDigest(), trace, observation.values());
      }
    } catch (SnapshotException exception) {
      throw exception;
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "REPLAY authorization denied");
    } catch (RuntimeException exception) {
      throw new SnapshotException("MD_SNAPSHOT_UNAVAILABLE", "research replay failed");
    }
  }

  private static SnapshotHandle open(SnapshotRepository repository, Pin pin) {
    if (pin instanceof Current current) {
      return repository.openCurrent(current.profileId());
    }
    if (pin instanceof Explicit explicit) {
      return repository.open(explicit.datasetId());
    }
    throw new IllegalArgumentException("unsupported pin");
  }
}
