package com.melg.trading.backtesting.reporting;

import com.melg.trading.core.backtesting.BacktestMetrics;
import com.melg.trading.core.backtesting.OpenPosition;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Composes the complete deterministic P4 success suite and canonical result hash. */
public final class ReportRenderer {
  private ReportRenderer() {}

  public static String canonicalHash(ReportData data) {
    var parts = new ArrayList<CanonicalHasher.NamedBytes>();
    parts.add(named("run-manifest.json", ManifestRenderer.successJson(data.request())));
    parts.add(named("signals.csv", CsvReportRenderer.signals(data.signals())));
    parts.add(
        named("rejected-signals.csv", CsvReportRenderer.rejectedSignals(data.rejectedSignals())));
    parts.add(named("orders.csv", CsvReportRenderer.orders(data.orders())));
    parts.add(named("fills.csv", CsvReportRenderer.fills(data.fills())));
    parts.add(named("trades.csv", CsvReportRenderer.trades(data.trades())));
    parts.add(named("equity-curve.csv", CsvReportRenderer.equityCurve(data.equityCurve())));
    parts.add(named("events.jsonl", EventRenderer.jsonLines(data.events())));
    parts.add(named("resolved-summary.json", resultsSummaryJson(data)));
    return CanonicalHasher.hashArtifacts(parts);
  }

  public static Map<String, byte[]> successArtifacts(ReportData data, String canonicalHash) {
    var artifacts = new LinkedHashMap<String, byte[]>();
    artifacts.put(
        "run-manifest.json",
        ManifestRenderer.successJson(data.request()).getBytes(StandardCharsets.UTF_8));
    artifacts.put("signals.csv", CsvReportRenderer.signals(data.signals()));
    artifacts.put(
        "rejected-signals.csv", CsvReportRenderer.rejectedSignals(data.rejectedSignals()));
    artifacts.put("orders.csv", CsvReportRenderer.orders(data.orders()));
    artifacts.put("fills.csv", CsvReportRenderer.fills(data.fills()));
    artifacts.put("trades.csv", CsvReportRenderer.trades(data.trades()));
    artifacts.put("equity-curve.csv", CsvReportRenderer.equityCurve(data.equityCurve()));
    artifacts.put("events.jsonl", EventRenderer.jsonLines(data.events()));
    artifacts.put(
        "backtest-results.json", resultsJson(data, canonicalHash).getBytes(StandardCharsets.UTF_8));
    return artifacts;
  }

  public static String resultsSummaryJson(ReportData data) {
    return JsonSupport.write(summaryDocument(data));
  }

  public static String resultsJson(ReportData data, String canonicalHash) {
    var doc = summaryDocument(data);
    doc.put("canonicalHash", canonicalHash);
    return JsonSupport.write(doc);
  }

  private static LinkedHashMap<String, Object> summaryDocument(ReportData data) {
    BacktestMetrics metrics = data.metrics();
    var doc = new LinkedHashMap<String, Object>();
    doc.put("schemaVersion", ManifestRenderer.SCHEMA_VERSION);
    doc.put("closedTradeCount", metrics.closedTradeCount());
    doc.put("grossPnl", metrics.grossPnl());
    doc.put("netPnl", metrics.netPnl());
    doc.put("winRate", metrics.winRate());
    doc.put("winRateNullReason", metrics.winRateNullReason());
    doc.put("profitFactor", metrics.profitFactor());
    doc.put("profitFactorNullReason", metrics.profitFactorNullReason());
    doc.put("netExpectancyR", metrics.netExpectancyR());
    doc.put("netExpectancyNullReason", metrics.netExpectancyNullReason());
    doc.put("maxDrawdown", metrics.maxDrawdown());
    doc.put("maxDrawdownPercent", metrics.maxDrawdownPercent());
    doc.put("fees", metrics.fees());
    doc.put("spreadCost", metrics.spreadCost());
    doc.put("slippageCost", metrics.slippageCost());
    doc.put("finalCash", metrics.finalCash());
    doc.put("finalEquity", metrics.finalEquity());
    doc.put("openPosition", openPositionDocument(metrics.openPosition()));
    doc.put("signalCount", data.signals().size());
    doc.put("rejectedSignalCount", data.rejectedSignals().size());
    doc.put("orderCount", data.orders().size());
    doc.put("fillCount", data.fills().size());
    doc.put("tradeCount", data.trades().size());
    var units = new LinkedHashMap<String, Object>();
    units.put("money", data.request().instrument().currency());
    units.put("moneyScale", 2);
    units.put("ratioScale", 6);
    units.put("timestamps", "UTC Instant ISO-8601");
    doc.put("units", units);
    return doc;
  }

  private static Object openPositionDocument(OpenPosition position) {
    if (position == null) {
      return null;
    }
    var doc = new LinkedHashMap<String, Object>();
    doc.put("intentId", position.intentId());
    doc.put("riskDecisionId", position.riskDecisionId());
    doc.put("profileId", position.profileId());
    doc.put("contractId", position.contractId());
    doc.put("direction", position.direction().name());
    doc.put("quantity", position.quantity());
    doc.put("entryWatermarkUtc", position.entryWatermark().toString());
    doc.put("entryPrice", position.entryPrice());
    doc.put("plannedRisk", position.plannedRisk());
    doc.put("stopPrice", position.stopPrice());
    doc.put("targetPrice", position.targetPrice());
    doc.put("markWatermarkUtc", position.markWatermark().toString());
    doc.put("markPrice", position.markPrice());
    doc.put("unrealizedGrossPnl", position.unrealizedGrossPnl());
    doc.put("entryCostsPaid", position.entryCostsPaid());
    doc.put("entryOrderId", position.entryOrderId());
    doc.put("entryFillId", position.entryFillId());
    doc.put("evidenceIds", position.evidenceIds());
    return doc;
  }

  private static CanonicalHasher.NamedBytes named(String name, String content) {
    return new CanonicalHasher.NamedBytes(name, content.getBytes(StandardCharsets.UTF_8));
  }

  private static CanonicalHasher.NamedBytes named(String name, byte[] content) {
    return new CanonicalHasher.NamedBytes(name, content);
  }
}
