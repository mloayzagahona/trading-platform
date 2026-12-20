package com.melg.trading.app.marketdata;

import com.melg.trading.analysis.replay.ResearchAnalysis;
import com.melg.trading.analysis.replay.ResearchAnalysis.Rule;
import com.melg.trading.analysis.replay.ResearchAnalysis.Value;
import com.melg.trading.app.marketdata.ResearchRunTrace.Event;
import com.melg.trading.app.marketdata.ResearchRunTrace.Group;
import com.melg.trading.app.marketdata.ResearchRunTrace.RightsScope;
import com.melg.trading.app.marketdata.ResearchRunTrace.Roll;
import com.melg.trading.app.marketdata.ResearchRunTrace.RunIdentity;
import com.melg.trading.app.marketdata.ResearchRunTrace.Strict;
import com.melg.trading.backtesting.PinnedSnapshotReplay;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.ResearchReplaySink;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
        ResearchAnalysis analysis = new ResearchAnalysis(request.rules());
        List<Event> events = new ArrayList<>();
        List<Value> values = new ArrayList<>();
        ResearchReplaySink sink =
            new ResearchReplaySink() {
              @Override
              public void onRoll(RollDecision roll) {
                events.add(new Roll(roll));
                inspector.onRoll(roll);
              }

              @Override
              public void onReset(RootSeed seed) {
                analysis.reset(seed);
              }

              @Override
              public void onSnapshot(ResearchSnapshot group) {
                events.add(new Group(group));
                inspector.onSnapshot(group);
              }

              @Override
              public void onStrict(Instant asOf, List<StrictInput> inputs) {
                events.add(new Strict(asOf, inputs));
                values.addAll(analysis.accept(asOf, inputs));
              }
            };
        Map<MarketFrame, Integer> warmupCounts =
            request.rules().entrySet().stream()
                .collect(
                    Collectors.toUnmodifiableMap(
                        Map.Entry::getKey, entry -> entry.getValue().warmupBars()));
        replay.replay(handle, request.range(), request.warmupFrom(), warmupCounts, coverage, sink);
        SnapshotMetadata metadata = handle.metadata();
        if (metadata.m1LogicalDigest() == null || metadata.m1LogicalDigest().isBlank()) {
          throw new SnapshotException("MD_SNAPSHOT_INVALID", "M1 logical digest is missing");
        }
        ResearchRunTrace trace =
            new ResearchRunTrace(
                identity(request, metadata),
                events,
                finalizedEmptyBuckets(metadata, request.range()));
        return new ResearchReplayResult(metadata.m1LogicalDigest(), trace, values);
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

  private static RunIdentity identity(Request request, SnapshotMetadata metadata) {
    List<SnapshotMetadata.CalendarInfo> calendars =
        metadata.calendars().stream()
            .sorted(Comparator.comparing(SnapshotMetadata.CalendarInfo::root))
            .toList();
    RightsScope rights =
        new RightsScope(
            metadata.rightsReference(),
            metadata.rightsSource(),
            metadata.rightsAccount(),
            metadata.rightsValidFrom(),
            metadata.rightsValidUntil());
    return new RunIdentity(
        request.range(),
        request.warmupFrom(),
        request.rules(),
        metadata.sourceIdentity(),
        rights,
        calendars,
        metadata.policyDigest(),
        NUMERIC_POLICY);
  }

  private static List<SnapshotMetadata.BucketSummary> finalizedEmptyBuckets(
      SnapshotMetadata metadata, ReplayRange range) {
    List<SnapshotMetadata.BucketSummary> empty = new ArrayList<>();
    for (SnapshotMetadata.BucketSummary summary : metadata.definitions()) {
      if (!summary.hasCandle()
          && summary.actualEnd().isAfter(range.start())
          && !summary.actualEnd().isAfter(range.end())) {
        empty.add(summary);
      }
    }
    for (SnapshotMetadata.BucketSummary summary : metadata.m1Definitions()) {
      if (!summary.hasCandle()
          && summary.actualEnd().isAfter(range.start())
          && !summary.actualEnd().isAfter(range.end())) {
        empty.add(summary);
      }
    }
    empty.sort(
        Comparator.comparing((SnapshotMetadata.BucketSummary item) -> item.key().contractId())
            .thenComparingInt(item -> item.key().frame().ordinal())
            .thenComparing(item -> item.key().start()));
    return List.copyOf(empty);
  }
}
