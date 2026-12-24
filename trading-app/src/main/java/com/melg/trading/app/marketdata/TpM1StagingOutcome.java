package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import java.util.Set;

final class TpM1StagingOutcome {
  private static final Set<String> SAFE_CATEGORIES =
      Set.of(
          "DB_INCOMPATIBLE",
          "DB_ROLE",
          "DB_SCHEMA",
          "DB_TIMEZONE",
          "DB_UNREACHABLE",
          "M1_ARTIFACT_INVALID",
          "M1_COVERAGE_UNRESOLVED",
          "M1_INPUT_INVALID",
          "M1_KEY_CONFLICT",
          "M1_MISMATCH",
          "M1_QUARANTINED",
          "M1_UNAVAILABLE");

  private TpM1StagingOutcome() {}

  static CollectionOutcome sanitized(CollectionOutcome outcome) {
    StagingResult staging = outcome.staging();
    if (staging == null) return outcome;
    if (staging.status() == StagingResult.Status.STAGED) {
      return new CollectionOutcome(
          outcome.state(),
          null,
          null,
          outcome.datasetId(),
          outcome.canonicalDigest(),
          StagingResult.staged(staging.staged()),
          null,
          null);
    }

    String category = outcome.category();
    if (category == null || !SAFE_CATEGORIES.contains(category)) category = "M1_UNAVAILABLE";
    String reason =
        switch (staging.status()) {
          case RETRYABLE -> "Staging can be retried";
          case QUARANTINED -> "Staging quarantined";
          case REJECTED -> "Staging rejected";
          case UNAVAILABLE -> "Staging unavailable";
          case STAGED -> throw new IllegalStateException("Expected a staging failure");
        };
    var safe =
        new StagingResult(
            staging.status(), null, staging.category() == null ? null : category, reason);
    return new CollectionOutcome(outcome.state(), category, reason, null, null, safe, null, null);
  }
}
