package com.melg.trading.app.baseline;

import com.melg.trading.backtesting.reporting.JsonSupport;
import com.melg.trading.strategies.TtfmProfileConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Orchestrates one frozen-November baseline experiment. It selects E05/E08, persists the
 * frozen-config artifact before any evaluation trade is inspected (D09 / INV-TP15-001), drives the
 * four-phase lifecycle, and returns the honest disposition (R27): zero-trade runs complete,
 * failures carry diagnostics, and the frozen config stays available for audit. Strategy enablement
 * is carried by the request's run provenance / strategy plan (E05 enables the restricted
 * TTFM/POC_BASE profile; E08 disables all strategies); {@link #enabledProfileIds} declares the
 * expected enablement for the selected experiment.
 */
public final class BaselineExperiment {
  private final BaselineRunLifecycle lifecycle;

  public BaselineExperiment(BaselineRunLifecycle lifecycle) {
    this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
  }

  /** Strategy-enablement wiring: the profile IDs enabled for the selected experiment. */
  public List<String> enabledProfileIds(BaselineExperimentId experimentId) {
    Objects.requireNonNull(experimentId, "experimentId");
    return switch (experimentId) {
      case E05 -> List.of(TtfmProfileConfig.PROFILE_ID);
      case E08 -> List.of();
    };
  }

  /**
   * Runs the selected experiment: persists frozen-config.json into the results parent before the
   * lifecycle begins (the frozen config is fixed before any evaluation trade is inspected), then
   * drives the lifecycle and returns its honest outcome.
   */
  public BaselineOutcome run(BaselineExperimentId experimentId, BaselineRequest request) {
    Objects.requireNonNull(experimentId, "experimentId");
    Objects.requireNonNull(request, "request");
    try {
      emitFrozenConfig(request.frozenConfig(), request.backtestRequest().resultsParent());
    } catch (IOException e) {
      return BaselineOutcome.failed(
          BaselinePhase.VALIDATING,
          request.frozenConfig(),
          "frozen-config artifact could not be persisted before any evaluation trade was "
              + "inspected (D09): "
              + e);
    }
    return lifecycle.run(request);
  }

  private static void emitFrozenConfig(FrozenEvaluationConfig config, Path resultsParent)
      throws IOException {
    Files.createDirectories(resultsParent);
    Files.writeString(resultsParent.resolve("frozen-config.json"), frozenConfigJson(config));
  }

  private static String frozenConfigJson(FrozenEvaluationConfig config) {
    var document = new LinkedHashMap<String, Object>();
    document.put("schemaVersion", "1");
    document.put("evaluationStart", config.evaluationStart().toString());
    document.put("evaluationEndExclusive", config.evaluationEndExclusive().toString());
    document.put("datasetPlanId", config.datasetPlanId());
    document.put("datasetId", config.datasetId());
    document.put("profileId", config.profileId());
    document.put("profileVersion", config.profileVersion());
    document.put("calendarDigest", config.calendarDigest());
    document.put("rightsReference", config.rightsReference());
    document.put("costModelIdentity", config.costModelIdentity());
    document.put("freezeHash", config.freezeHash());
    document.put("frozenAt", config.frozenAt().toString());
    return JsonSupport.write(document);
  }
}
