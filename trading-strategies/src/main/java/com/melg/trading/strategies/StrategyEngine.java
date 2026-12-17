package com.melg.trading.strategies;

import com.melg.trading.core.strategy.ArbitrationCandidate;
import com.melg.trading.core.strategy.ProfileEvaluation;
import com.melg.trading.core.strategy.ProtectiveRequest;
import com.melg.trading.core.strategy.StrategyArbiter;
import com.melg.trading.core.strategy.StrategyEvaluationBatch;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.StrategyInstance;
import com.melg.trading.core.strategy.StrategyOutcome;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Per-run strategy evaluation engine: fresh instances, ordered evaluation, batch arbitration. */
public final class StrategyEngine {
  private final List<ActiveProfile> profiles;
  private final StrategyArbiter arbiter;

  public StrategyEngine(StrategyPlan plan, StrategyArbiter arbiter) {
    Objects.requireNonNull(plan, "plan");
    this.arbiter = Objects.requireNonNull(arbiter, "arbiter");
    this.profiles =
        plan.strategies().stream()
            .map(enabled ->
                new ActiveProfile(
                    enabled.descriptor().profileId(), enabled, enabled.factory().createInstance()))
            .toList();
  }

  public StrategyEvaluationBatch evaluate(StrategyInput input, Set<String> exposedContracts) {
    Objects.requireNonNull(input, "input");
    Objects.requireNonNull(exposedContracts, "exposedContracts");
    var evaluations = new ArrayList<ProfileEvaluation>();
    var candidates = new ArrayList<ArbitrationCandidate>();
    var protective = new ArrayList<ProtectiveRequest>();
    for (ActiveProfile profile : profiles) {
      StrategyOutcome outcome;
      try {
        outcome = Objects.requireNonNull(profile.instance().onSnapshot(input), "strategy outcome");
      } catch (RuntimeException failure) {
        throw new IllegalStateException(
            "strategy profile="
                + profile.profileId()
                + " watermark="
                + input.snapshot().watermark(),
            failure);
      }
      evaluations.add(new ProfileEvaluation(profile.profileId(), outcome));
      for (var intent : outcome.intents()) {
        candidates.add(
            new ArbitrationCandidate(
                profile.profileId(), profile.enabled().descriptor().priority(), intent));
      }
      protective.addAll(outcome.protectiveRequests());
    }
    var arbitration =
        arbiter.arbitrate(
            new com.melg.trading.core.strategy.ArbitrationRequest(
                input.snapshot().watermark(), candidates, exposedContracts));
    return new StrategyEvaluationBatch(
        input.snapshot().watermark(), evaluations, arbitration, protective);
  }

  private record ActiveProfile(
      String profileId, EnabledStrategy enabled, StrategyInstance instance) {
    private ActiveProfile {
      Objects.requireNonNull(profileId, "profileId");
      Objects.requireNonNull(enabled, "enabled");
      Objects.requireNonNull(instance, "instance");
    }
  }
}
