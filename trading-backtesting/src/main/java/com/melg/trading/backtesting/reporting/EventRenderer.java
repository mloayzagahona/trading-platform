package com.melg.trading.backtesting.reporting;

import com.melg.trading.core.backtesting.JournalEvent;
import java.util.LinkedHashMap;
import java.util.List;

/** Renders ordered logical journal events as deterministic JSON Lines. */
public final class EventRenderer {
  private EventRenderer() {}

  public static byte[] jsonLines(List<JournalEvent> events) {
    var out = new StringBuilder();
    for (JournalEvent event : events) {
      out.append(JsonSupport.write(eventDocument(event))).append('\n');
    }
    return out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
  }

  private static LinkedHashMap<String, Object> eventDocument(JournalEvent event) {
    var doc = new LinkedHashMap<String, Object>();
    doc.put("schemaVersion", ManifestRenderer.SCHEMA_VERSION);
    doc.put("sequence", event.sequence());
    doc.put("watermarkUtc", event.watermark().toString());
    doc.put("phase", event.phase());
    doc.put("type", event.type());
    putIfPresent(doc, "profileId", event.profileId());
    putIfPresent(doc, "contractId", event.contractId());
    putIfPresent(doc, "intentId", event.intentId());
    putIfPresent(doc, "orderId", event.orderId());
    putIfPresent(doc, "detail", event.detail());
    return doc;
  }

  private static void putIfPresent(LinkedHashMap<String, Object> doc, String key, String value) {
    if (value != null) {
      doc.put(key, value);
    }
  }
}
