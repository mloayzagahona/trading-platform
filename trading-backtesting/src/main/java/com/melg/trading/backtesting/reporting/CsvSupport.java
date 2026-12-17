package com.melg.trading.backtesting.reporting;

import java.util.List;

/** Deterministic UTF-8 CSV rendering with explicit headers and escaping. */
public final class CsvSupport {
  private CsvSupport() {}

  public static byte[] render(List<String> headers, List<List<String>> rows) {
    var out = new StringBuilder();
    appendRow(out, headers);
    for (List<String> row : rows) {
      if (row.size() != headers.size()) {
        throw new IllegalArgumentException("CSV row width does not match header width");
      }
      appendRow(out, row);
    }
    return out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
  }

  private static void appendRow(StringBuilder out, List<String> fields) {
    for (int i = 0; i < fields.size(); i++) {
      if (i > 0) {
        out.append(',');
      }
      out.append(escape(fields.get(i)));
    }
    out.append('\n');
  }

  private static String escape(String value) {
    if (value == null) {
      return "";
    }
    if (value.indexOf(',') < 0
        && value.indexOf('"') < 0
        && value.indexOf('\n') < 0
        && value.indexOf('\r') < 0) {
      return value;
    }
    return "\"" + value.replace("\"", "\"\"") + "\"";
  }
}
