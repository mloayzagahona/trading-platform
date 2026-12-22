package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_PLAN_INVALID;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.DatasetId;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Writes deterministic, price-free label-reconciliation evidence for one dataset. */
final class DataQualityReport {
  private DataQualityReport() {}

  static Path write(
      Path root, AcquisitionPlan plan, DatasetId id, LabelReconciliation.Result result)
      throws IOException {
    if (!AcquisitionFiles.safeComponent(plan.planId())
        || !AcquisitionFiles.safeComponent(id.value())) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Unsafe plan or dataset identity");
    }
    Path path =
        root.resolve("quality")
            .resolve(plan.planId())
            .resolve(id.value())
            .resolve("data-quality.json");
    byte[] bytes = AcquisitionFiles.JSON.writeValueAsBytes(envelope(plan, id, result));
    AcquisitionFiles.write(path, bytes);
    return path;
  }

  private static Map<String, Object> envelope(
      AcquisitionPlan plan, DatasetId id, LabelReconciliation.Result result) {
    var envelope = new TreeMap<String, Object>();
    envelope.put("schemaVersion", 1);
    envelope.put("planId", plan.planId());
    envelope.put("datasetId", id.value());
    envelope.put("source", plan.source());
    envelope.put("account", plan.account());
    envelope.put("rightsReference", plan.rightsReference());
    envelope.put("contracts", contracts(plan));
    envelope.put("calendarVersion", plan.scheduleVersion());
    envelope.put("calendarDigest", plan.scheduleHash());
    envelope.put("status", result.blocked() ? "BLOCKED" : "RECONCILED");
    envelope.put("summary", summary(result.summary()));
    envelope.put("sessions", sessions(result.sessions()));
    envelope.put("discrepancies", discrepancies(result.discrepancies()));
    envelope.put("unresolved", unresolved(result.unresolved()));
    return envelope;
  }

  private static List<Map<String, Object>> contracts(AcquisitionPlan plan) {
    var entries = new ArrayList<Map<String, Object>>();
    var ordered =
        plan.candidates().stream()
            .sorted(
                Comparator.comparing(ContractCandidate::contractId)
                    .thenComparing(ContractCandidate::root)
                    .thenComparing(ContractCandidate::ticker))
            .toList();
    for (ContractCandidate candidate : ordered) {
      var contract = new TreeMap<String, Object>();
      contract.put("root", candidate.root());
      contract.put("contractId", candidate.contractId());
      contract.put("ticker", candidate.ticker());
      entries.add(contract);
    }
    return entries;
  }

  private static Map<String, Object> summary(LabelReconciliation.Summary summary) {
    var fields = new TreeMap<String, Object>();
    fields.put("bars", summary.bars());
    fields.put("sessions", summary.sessions());
    fields.put("matchedBars", summary.matchedBars());
    fields.put("mismatchedBars", summary.mismatchedBars());
    fields.put("unlabeledBars", summary.unlabeledBars());
    fields.put("unresolvedBars", summary.unresolvedBars());
    fields.put("discrepancies", summary.discrepancies());
    return fields;
  }

  private static List<Map<String, Object>> sessions(
      List<LabelReconciliation.SessionEvidence> evidence) {
    var entries = new ArrayList<Map<String, Object>>();
    for (LabelReconciliation.SessionEvidence session : evidence) {
      var fields = new TreeMap<String, Object>();
      fields.put("contractId", session.contractId());
      fields.put("tradingDay", session.tradingDay().toString());
      fields.put("calendarIntervals", intervals(session.calendarIntervals()));
      fields.put("expectedScheduledMinutes", session.expectedScheduledMinutes());
      fields.put("observedBars", session.observedBars());
      fields.put("unlabeledBars", session.unlabeledBars());
      fields.put("vendorLabels", dates(session.vendorLabels()));
      fields.put("utcDates", dates(session.utcDates()));
      fields.put("firstBarStart", session.firstBarStart().toString());
      fields.put("lastBarStart", session.lastBarStart().toString());
      entries.add(fields);
    }
    return entries;
  }

  private static List<Map<String, Object>> intervals(List<LabelReconciliation.Interval> intervals) {
    var entries = new ArrayList<Map<String, Object>>();
    for (LabelReconciliation.Interval interval : intervals) {
      var fields = new TreeMap<String, Object>();
      fields.put("open", interval.open().toString());
      fields.put("close", interval.close().toString());
      entries.add(fields);
    }
    return entries;
  }

  private static List<String> dates(List<LocalDate> dates) {
    return dates.stream().map(LocalDate::toString).toList();
  }

  private static List<Map<String, Object>> discrepancies(
      List<LabelReconciliation.Discrepancy> discrepancies) {
    var entries = new ArrayList<Map<String, Object>>();
    for (LabelReconciliation.Discrepancy discrepancy : discrepancies) {
      var fields = new TreeMap<String, Object>();
      fields.put("type", discrepancy.type().name());
      fields.put("contractId", discrepancy.contractId());
      fields.put("disposition", discrepancy.disposition());
      switch (discrepancy) {
        case LabelReconciliation.VendorLabelMismatch mismatch -> {
          fields.put("calendarTradingDay", mismatch.calendarTradingDay().toString());
          fields.put("vendorLabel", mismatch.vendorLabel().toString());
          fields.put("bars", mismatch.bars());
          fields.put("firstBarStart", mismatch.firstBarStart().toString());
          fields.put("lastBarStart", mismatch.lastBarStart().toString());
        }
        case LabelReconciliation.VendorLabelSpansMultipleUtcDates spans -> {
          fields.put("vendorLabel", spans.vendorLabel().toString());
          fields.put("calendarTradingDays", dates(spans.calendarTradingDays()));
          fields.put("bars", spans.bars());
          fields.put("utcDates", dates(spans.utcDates()));
          fields.put("firstBarStart", spans.firstBarStart().toString());
          fields.put("lastBarStart", spans.lastBarStart().toString());
        }
        case LabelReconciliation.VendorLabelMultipleCalendarSessions multiple -> {
          fields.put("vendorLabel", multiple.vendorLabel().toString());
          fields.put("calendarTradingDays", dates(multiple.calendarTradingDays()));
          fields.put("bars", multiple.bars());
          fields.put("firstBarStart", multiple.firstBarStart().toString());
          fields.put("lastBarStart", multiple.lastBarStart().toString());
        }
        case LabelReconciliation.ObservedBarsBelowScheduled shortfall -> {
          fields.put("calendarTradingDay", shortfall.calendarTradingDay().toString());
          fields.put("expectedScheduledMinutes", shortfall.expectedScheduledMinutes());
          fields.put("observedBars", shortfall.observedBars());
          fields.put("missingMinutes", shortfall.missingMinutes());
        }
      }
      entries.add(fields);
    }
    return entries;
  }

  private static List<Map<String, Object>> unresolved(
      List<LabelReconciliation.Unresolved> unresolved) {
    var entries = new ArrayList<Map<String, Object>>();
    for (LabelReconciliation.Unresolved entry : unresolved) {
      var fields = new TreeMap<String, Object>();
      fields.put("reason", entry.reason().name());
      fields.put("contractId", entry.contractId());
      fields.put("barStart", entry.barStart().toString());
      if (entry.vendorSessionEndDate() != null) {
        fields.put("vendorSessionEndDate", entry.vendorSessionEndDate().toString());
      }
      entries.add(fields);
    }
    return entries;
  }
}
