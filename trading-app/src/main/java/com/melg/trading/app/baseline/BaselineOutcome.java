package com.melg.trading.app.baseline;

import com.melg.trading.core.backtesting.BacktestResult;
import java.util.Objects;

/** Terminal result of a baseline run: disposition, terminal phase, frozen config, diagnostics. */
public record BaselineOutcome(
    Disposition disposition,
    BaselinePhase terminalPhase,
    FrozenEvaluationConfig frozenConfig,
    BacktestResult result,
    String diagnostics) {

  /** Run outcome class: completed replay, failed replay, or warmup-gated block. */
  public enum Disposition {
    COMPLETED,
    FAILED,
    BLOCKED
  }

  public BaselineOutcome {
    Objects.requireNonNull(disposition, "disposition");
    Objects.requireNonNull(terminalPhase, "terminalPhase");
    Objects.requireNonNull(frozenConfig, "frozenConfig");
    switch (disposition) {
      case COMPLETED -> {
        Objects.requireNonNull(result, "result");
        if (terminalPhase != BaselinePhase.FINALIZING) {
          throw new IllegalArgumentException("COMPLETED outcome must terminate at FINALIZING");
        }
        if (diagnostics != null && !diagnostics.isBlank()) {
          throw new IllegalArgumentException("COMPLETED outcome carries no diagnostics");
        }
      }
      case BLOCKED -> {
        if (result != null) {
          throw new IllegalArgumentException("BLOCKED outcome carries no BacktestResult");
        }
        if (terminalPhase != BaselinePhase.WARMING) {
          throw new IllegalArgumentException("BLOCKED outcome must terminate at WARMING");
        }
        requireDiagnostics(diagnostics);
      }
      case FAILED -> {
        if (result != null) {
          throw new IllegalArgumentException("FAILED outcome carries no BacktestResult");
        }
        if (terminalPhase == BaselinePhase.FINALIZING) {
          throw new IllegalArgumentException("FAILED outcome cannot terminate at FINALIZING");
        }
        requireDiagnostics(diagnostics);
      }
    }
  }

  static BaselineOutcome completed(FrozenEvaluationConfig frozenConfig, BacktestResult result) {
    return new BaselineOutcome(
        Disposition.COMPLETED, BaselinePhase.FINALIZING, frozenConfig, result, null);
  }

  static BaselineOutcome blocked(FrozenEvaluationConfig frozenConfig, String diagnostics) {
    return new BaselineOutcome(
        Disposition.BLOCKED, BaselinePhase.WARMING, frozenConfig, null, diagnostics);
  }

  static BaselineOutcome failed(
      BaselinePhase terminalPhase, FrozenEvaluationConfig frozenConfig, String diagnostics) {
    return new BaselineOutcome(Disposition.FAILED, terminalPhase, frozenConfig, null, diagnostics);
  }

  private static void requireDiagnostics(String diagnostics) {
    Objects.requireNonNull(diagnostics, "diagnostics");
    if (diagnostics.isBlank()) {
      throw new IllegalArgumentException("diagnostics must not be blank");
    }
  }
}
