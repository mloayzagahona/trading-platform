package com.melg.trading.backtesting.reporting;

import com.melg.trading.core.backtesting.BacktestConfiguration;
import com.melg.trading.core.backtesting.BacktestRequest;
import com.melg.trading.core.backtesting.InputIdentities;
import com.melg.trading.core.backtesting.InstrumentFacts;
import com.melg.trading.core.backtesting.RunProvenance;
import java.util.LinkedHashMap;
import java.util.Map;

/** Renders deterministic success and failed `run-manifest.json` documents. */
public final class ManifestRenderer {
  public static final String SCHEMA_VERSION = "1";
  public static final String COST_MODEL_VERSION = "TRADE_PRICE_PROXY_V1";
  public static final String POLICY_VERSION = "P4_POLICY_V1";

  private ManifestRenderer() {}

  public static String successJson(BacktestRequest request) {
    return JsonSupport.write(document(request, "COMPLETED", null));
  }

  public static String failedJson(BacktestRequest request, String diagnostic) {
    Map<String, Object> document =
        document(request, "FAILED", diagnostic == null ? "run failed" : diagnostic);
    return JsonSupport.write(document);
  }

  private static Map<String, Object> document(
      BacktestRequest request, String status, String diagnostic) {
    var doc = new LinkedHashMap<String, Object>();
    doc.put("schemaVersion", SCHEMA_VERSION);
    doc.put("status", status);
    if (diagnostic != null) {
      doc.put("diagnostic", diagnostic);
    }
    InputIdentities inputs = request.inputIdentities();
    doc.put("csvSha256", inputs.csvSha256());
    doc.put("instrumentMetadataSha256", inputs.instrumentMetadataSha256());
    doc.put("calendarSha256", inputs.calendarSha256());
    doc.put("calendarVersion", inputs.calendarVersion());
    doc.put("configurationSha256", CanonicalHasher.sha256(request.semanticConfiguration()));
    doc.put("semanticConfiguration", request.semanticConfiguration());
    InstrumentFacts instrument = request.instrument();
    doc.put("contractId", instrument.contractId());
    doc.put("root", instrument.root());
    doc.put("exchange", instrument.exchange());
    doc.put("tickSize", instrument.tickSize());
    doc.put("pointValue", instrument.pointValue());
    doc.put("currency", instrument.currency());
    BacktestConfiguration config = request.configuration();
    doc.put("initialCapital", config.initialCapital());
    doc.put("quantity", config.quantity());
    doc.put("feePerContractPerSide", config.feePerContractPerSide());
    doc.put("spreadTicks", config.spreadTicks());
    doc.put("slippageTicksPerMarketOrStopFill", config.slippageTicksPerMarketOrStopFill());
    doc.put("priceReference", config.priceReference());
    doc.put("ambiguousExitPolicy", config.ambiguousExitPolicy());
    doc.put("limitFillPolicy", config.limitFillPolicy());
    doc.put("endOfDataPolicy", config.endOfDataPolicy());
    doc.put("conflictPolicy", config.conflictPolicy());
    RunProvenance provenance = request.provenance();
    doc.put("enabledProfileIds", provenance.enabledProfileIds());
    doc.put("strategyApiVersions", provenance.strategyApiVersions());
    doc.put("providerApiVersions", provenance.providerApiVersions());
    doc.put("capabilityBindings", provenance.capabilityBindings());
    doc.put("softwareVersion", provenance.softwareVersion());
    doc.put("costModelVersion", COST_MODEL_VERSION);
    doc.put("policyVersion", POLICY_VERSION);
    if ("COMPLETED".equals(status)) {
      var schemas = new LinkedHashMap<String, Object>();
      schemas.put("run-manifest.json", SCHEMA_VERSION);
      schemas.put("signals.csv", SCHEMA_VERSION);
      schemas.put("rejected-signals.csv", SCHEMA_VERSION);
      schemas.put("orders.csv", SCHEMA_VERSION);
      schemas.put("fills.csv", SCHEMA_VERSION);
      schemas.put("trades.csv", SCHEMA_VERSION);
      schemas.put("equity-curve.csv", SCHEMA_VERSION);
      schemas.put("events.jsonl", SCHEMA_VERSION);
      schemas.put("backtest-results.json", SCHEMA_VERSION);
      doc.put("artifactSchemaVersions", schemas);
      var units = new LinkedHashMap<String, Object>();
      units.put("prices", instrument.currency() + " per " + instrument.root());
      units.put("money", instrument.currency());
      units.put("moneyScale", 2);
      units.put("ratioScale", 6);
      units.put("timestamps", "UTC Instant ISO-8601");
      doc.put("units", units);
    }
    return doc;
  }
}
