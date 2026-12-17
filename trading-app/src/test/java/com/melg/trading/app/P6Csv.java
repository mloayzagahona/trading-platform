package com.melg.trading.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal quote-aware CSV reader for parsed P6 artifact assertions. */
final class P6Csv {
  private P6Csv() {}

  static List<Row> read(Path file) throws IOException {
    List<String> lines = Files.readAllLines(file);
    if (lines.isEmpty()) {
      return List.of();
    }
    List<String> headers = parseLine(lines.getFirst());
    var rows = new ArrayList<Row>();
    for (int index = 1; index < lines.size(); index++) {
      List<String> values = parseLine(lines.get(index));
      if (values.size() != headers.size()) {
        throw new AssertionError(
            "CSV width mismatch in " + file + " line " + (index + 1) + ": " + values);
      }
      var valuesByHeader = new LinkedHashMap<String, String>();
      for (int column = 0; column < headers.size(); column++) {
        valuesByHeader.put(headers.get(column), values.get(column));
      }
      rows.add(new Row(Map.copyOf(valuesByHeader)));
    }
    return List.copyOf(rows);
  }

  private static List<String> parseLine(String line) {
    var fields = new ArrayList<String>();
    var field = new StringBuilder();
    boolean quoted = false;
    for (int index = 0; index < line.length(); index++) {
      char character = line.charAt(index);
      if (quoted) {
        if (character == '"') {
          if (index + 1 < line.length() && line.charAt(index + 1) == '"') {
            field.append('"');
            index++;
          } else {
            quoted = false;
          }
        } else {
          field.append(character);
        }
      } else if (character == '"') {
        quoted = true;
      } else if (character == ',') {
        fields.add(field.toString());
        field.setLength(0);
      } else {
        field.append(character);
      }
    }
    if (quoted) {
      throw new AssertionError("Unterminated quoted field: " + line);
    }
    fields.add(field.toString());
    return List.copyOf(fields);
  }

  record Row(Map<String, String> values) {
    String get(String column) {
      if (!values.containsKey(column)) {
        throw new AssertionError("Unknown CSV column: " + column + " in " + values.keySet());
      }
      return values.get(column);
    }

    List<String> list(String column) {
      String value = get(column);
      return value == null || value.isBlank() ? List.of() : List.of(value.split("\\|"));
    }
  }
}
