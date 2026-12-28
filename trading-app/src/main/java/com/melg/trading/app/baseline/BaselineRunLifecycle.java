package com.melg.trading.app.baseline;

import com.melg.trading.backtesting.warmup.WarmupReport;
import com.melg.trading.backtesting.warmup.WarmupRequest;
import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.BarSource;
import com.melg.trading.core.backtesting.BacktestEvaluationPort;
import com.melg.trading.core.backtesting.BacktestRequest;
import com.melg.trading.core.backtesting.BacktestResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Four-phase baseline lifecycle: VALIDATING → WARMING → REPLAYING → FINALIZING. Composes existing
 * building blocks (input validation, WarmupReadiness, BacktestingEngine) behind three Strategy
 * seams so tests can stub any phase without re-implementing it. The frozen-config record is emitted
 * by {@link BaselineExperiment} before this lifecycle begins and travels on the outcome, fixing its
 * hash before any replay or trade inspection (INV-TP15-001).
 */
public final class BaselineRunLifecycle {

  /** Warmup gate seam: production wiring uses WarmupReadiness::evaluate. */
  @FunctionalInterface
  public interface WarmupEvaluator {
    WarmupReport evaluate(WarmupRequest request);
  }

  /**
   * Replay seam: production wiring uses BacktestingEngine::execute (replay + metrics + publish).
   */
  @FunctionalInterface
  public interface ReplayExecutor {
    BacktestResult execute(
        BacktestRequest request,
        BarSource source,
        BarAggregation aggregation,
        BacktestEvaluationPort evaluationPort);
  }

  private final InputValidator validator;
  private final WarmupEvaluator warmup;
  private final ReplayExecutor replay;

  public BaselineRunLifecycle(
      InputValidator validator, WarmupEvaluator warmup, ReplayExecutor replay) {
    this.validator = Objects.requireNonNull(validator, "validator");
    this.warmup = Objects.requireNonNull(warmup, "warmup");
    this.replay = Objects.requireNonNull(replay, "replay");
  }

  /** Runs all four phases in order; never throws — failures and blocks become outcome states. */
  public BaselineOutcome run(BaselineRequest request) {
    Objects.requireNonNull(request, "request");
    List<String> invalid;
    try {
      invalid = validator.validate(request);
    } catch (RuntimeException failure) {
      return BaselineOutcome.failed(
          BaselinePhase.VALIDATING, request.frozenConfig(), diagnostic(failure));
    }
    if (!invalid.isEmpty()) {
      return BaselineOutcome.failed(
          BaselinePhase.VALIDATING, request.frozenConfig(), String.join("; ", invalid));
    }
    // BaselineExperiment emitted the frozen-config record before this lifecycle began; its hash
    // is fixed before any replay or trade inspection (INV-TP15-001). The record travels on every
    // outcome for audit.
    FrozenEvaluationConfig emitted = request.frozenConfig();
    WarmupReport report;
    try {
      report = warmup.evaluate(request.warmupRequest());
    } catch (RuntimeException failure) {
      return BaselineOutcome.failed(BaselinePhase.WARMING, emitted, diagnostic(failure));
    }
    if (report.status() != WarmupReport.Status.READY) {
      return BaselineOutcome.blocked(emitted, warmupDiagnostics(report));
    }
    try {
      BacktestResult result =
          replay.execute(
              request.backtestRequest(),
              request.barSource(),
              request.aggregation(),
              request.evaluationPort());
      return BaselineOutcome.completed(emitted, result);
    } catch (RuntimeException failure) {
      return BaselineOutcome.failed(BaselinePhase.REPLAYING, emitted, diagnostic(failure));
    }
  }

  /** Input validation seam: production wiring uses BaselineRunLifecycle::validateInputs. */
  @FunctionalInterface
  public interface InputValidator {
    List<String> validate(BaselineRequest request);
  }

  /**
   * Default validator: frozen-config identity is complete and well-formed, and the evaluation
   * window is coherent. Returns collected problems; an empty list means inputs are valid.
   */
  static List<String> validateInputs(BaselineRequest request) {
    List<String> problems = new ArrayList<>();
    FrozenEvaluationConfig frozen = request.frozenConfig();
    if (!frozen.evaluationStart().isBefore(frozen.evaluationEndExclusive())) {
      problems.add("evaluationStart must precede evaluationEndExclusive");
    }
    addIfBlank(problems, frozen.datasetPlanId(), "datasetPlanId");
    addIfBlank(problems, frozen.datasetId(), "datasetId");
    addIfBlank(problems, frozen.profileId(), "profileId");
    addIfBlank(problems, frozen.profileVersion(), "profileVersion");
    addIfBlank(problems, frozen.calendarDigest(), "calendarDigest");
    addIfBlank(problems, frozen.rightsReference(), "rightsReference");
    addIfBlank(problems, frozen.costModelIdentity(), "costModelIdentity");
    if (!frozen.calendarDigest().matches("[0-9a-f]{64}")) {
      problems.add("calendarDigest must be a lowercase SHA-256 hex digest");
    }
    return problems;
  }

  private static void addIfBlank(List<String> problems, String value, String name) {
    if (value == null || value.isBlank()) {
      problems.add(name + " must not be blank");
    }
  }

  private static String warmupDiagnostics(WarmupReport report) {
    String dependencies =
        report.dependencies().stream()
            .filter(dependency -> !dependency.ready())
            .map(dependency ->
                dependency.name()
                    + " verified="
                    + dependency.verifiedBars()
                    + " required="
                    + dependency.requiredBars()
                    + " ("
                    + dependency.reason()
                    + ")")
            .collect(Collectors.joining(", "));
    return "WARMUP_NOT_READY at evaluation boundary "
        + report.evaluationBoundary()
        + ": "
        + dependencies;
  }

  private static String diagnostic(RuntimeException failure) {
    String message = failure.getMessage();
    return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
  }
}
