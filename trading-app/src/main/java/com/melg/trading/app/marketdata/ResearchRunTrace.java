package com.melg.trading.app.marketdata;

import com.melg.trading.analysis.replay.ResearchAnalysis.Rule;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import com.melg.trading.core.marketdata.SnapshotMetadata.CalendarInfo;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Frozen logical identity, ordered semantic events, and finalized empty coverage for a run. */
public record ResearchRunTrace(
    RunIdentity identity, List<Event> events, List<BucketSummary> finalizedEmptyBuckets) {
  public ResearchRunTrace {
    Objects.requireNonNull(identity, "identity");
    events = List.copyOf(Objects.requireNonNull(events, "events"));
    finalizedEmptyBuckets =
        List.copyOf(Objects.requireNonNull(finalizedEmptyBuckets, "finalizedEmptyBuckets"));
  }

  public record RunIdentity(
      ReplayRange range,
      Instant warmupFrom,
      Map<MarketFrame, Rule> rules,
      String sourceIdentity,
      RightsScope rights,
      List<CalendarInfo> calendars,
      String rollPolicyDigest,
      String numericPolicy) {
    public RunIdentity {
      Objects.requireNonNull(range, "range");
      Objects.requireNonNull(warmupFrom, "warmupFrom");
      rules = Map.copyOf(Objects.requireNonNull(rules, "rules"));
      calendars = List.copyOf(Objects.requireNonNull(calendars, "calendars"));
      Objects.requireNonNull(rights, "rights");
      Objects.requireNonNull(numericPolicy, "numericPolicy");
    }
  }

  public record RightsScope(
      String reference, String source, String account, Instant validFrom, Instant validUntil) {}

  public sealed interface Event permits Roll, Group, Strict {}

  public record Roll(RollDecision roll) implements Event {
    public Roll {
      Objects.requireNonNull(roll, "roll");
    }
  }

  public record Group(ResearchSnapshot group) implements Event {
    public Group {
      Objects.requireNonNull(group, "group");
    }
  }

  public record Strict(Instant asOf, List<StrictInput> inputs) implements Event {
    public Strict {
      Objects.requireNonNull(asOf, "asOf");
      inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs"));
    }
  }
}
