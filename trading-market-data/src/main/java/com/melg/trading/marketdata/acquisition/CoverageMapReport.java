package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_PLAN_INVALID;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.marketdata.dataset.MinuteCoverage.SessionCoverage;
import com.melg.trading.marketdata.dataset.MinuteCoverage.UnknownRange;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Writes deterministic, price-free coverage classification evidence for one dataset. */
final class CoverageMapReport {
  private CoverageMapReport() {}

  static Path write(
      Path root,
      AcquisitionPlan plan,
      DatasetId id,
      CoverageAssessment totals,
      List<SessionCoverage> sessions,
      String canonicalDigest)
      throws IOException {
    if (!AcquisitionFiles.safeComponent(plan.planId())
        || !AcquisitionFiles.safeComponent(id.value())) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Unsafe plan or dataset identity");
    }
    Path path =
        root.resolve("quality")
            .resolve(plan.planId())
            .resolve(id.value())
            .resolve("coverage-map.json");
    byte[] bytes =
        AcquisitionFiles.JSON.writeValueAsBytes(
            envelope(plan, id, totals, sessions, canonicalDigest));
    AcquisitionFiles.write(path, bytes);
    return path;
  }

  private static Map<String, Object> envelope(
      AcquisitionPlan plan,
      DatasetId id,
      CoverageAssessment totals,
      List<SessionCoverage> sessions,
      String canonicalDigest) {
    var envelope = new TreeMap<String, Object>();
    envelope.put("schemaVersion", 1);
    envelope.put("datasetId", id.value());
    envelope.put("planId", plan.planId());
    envelope.put("scheduleVersion", plan.scheduleVersion());
    envelope.put("scheduleHash", plan.scheduleHash());
    envelope.put("canonicalDigest", canonicalDigest);
    envelope.put("totals", totals(totals));
    envelope.put("sessions", sessions(sessions));
    return envelope;
  }

  /** Counter names mirror the stager's frozen coverage payload so operators see one vocabulary. */
  private static Map<String, Object> totals(CoverageAssessment totals) {
    var fields = new TreeMap<String, Object>();
    fields.put("expected", totals.expectedTradingMinutes());
    fields.put("observed", totals.observedMinutes());
    fields.put("verifiedNoTrade", totals.verifiedNoTradeMinutes());
    fields.put("scheduledClosure", totals.scheduledClosureMinutes());
    fields.put("unknown", totals.unknownMinutes());
    fields.put("documentedHalt", totals.documentedHaltMinutes());
    return fields;
  }

  private static List<Map<String, Object>> sessions(List<SessionCoverage> sessions) {
    var ordered =
        sessions.stream()
            .sorted(
                Comparator.comparing(SessionCoverage::tradingDay)
                    .thenComparing(SessionCoverage::contractId))
            .toList();
    var entries = new ArrayList<Map<String, Object>>();
    for (SessionCoverage session : ordered) {
      var fields = new TreeMap<String, Object>();
      fields.put("tradingDay", session.tradingDay().toString());
      fields.put("contractId", session.contractId());
      fields.put("expectedMinutes", session.expectedMinutes());
      fields.put("observedMinutes", session.observedMinutes());
      fields.put("scheduledClosureMinutes", session.scheduledClosureMinutes());
      fields.put("documentedHaltMinutes", session.documentedHaltMinutes());
      fields.put("verifiedNoTradeMinutes", session.verifiedNoTradeMinutes());
      fields.put("unknownGapMinutes", session.unknownGapMinutes());
      fields.put("unknownRanges", unknownRanges(session.unknownRanges()));
      entries.add(fields);
    }
    return entries;
  }

  private static List<Map<String, Object>> unknownRanges(List<UnknownRange> ranges) {
    var entries = new ArrayList<Map<String, Object>>();
    for (UnknownRange range : ranges) {
      var fields = new TreeMap<String, Object>();
      fields.put("startInclusive", range.startInclusive().toString());
      fields.put("endExclusive", range.endExclusive().toString());
      entries.add(fields);
    }
    return entries;
  }
}
