package com.melg.trading.app.marketdata;

import com.melg.trading.analysis.replay.ResearchAnalysis.Value;
import java.util.List;
import java.util.Objects;

/** Completed logical replay result used for independent adapter parity checks. */
public record ResearchReplayResult(
    String m1LogicalDigest, ResearchRunTrace trace, List<Value> values) {
  public ResearchReplayResult {
    Objects.requireNonNull(m1LogicalDigest, "m1LogicalDigest");
    Objects.requireNonNull(trace, "trace");
    values = List.copyOf(Objects.requireNonNull(values, "values"));
  }
}
