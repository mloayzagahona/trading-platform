package com.melg.trading.marketdata.acquisition;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Parses and validates the verified Databento OHLCV one-minute CSV export. */
final class DatabentoBarsCsv {
  private static final String PRICE_SCALE = "9";
  private static final List<String> HEADER =
      List.of(
          "window",
          "instrument_id",
          "ts_event_ns",
          "ts_event_utc",
          "open_raw",
          "high_raw",
          "low_raw",
          "close_raw",
          "volume",
          "publisher_id",
          "rtype",
          "ts_out",
          "ts_index");

  record Row(
      String window,
      long instrumentId,
      Instant minute,
      BigDecimal open,
      BigDecimal high,
      BigDecimal low,
      BigDecimal close,
      long volume) {
    MinuteBar toBar(ContractCandidate candidate) {
      return new MinuteBar(
          candidate.contractId(),
          Timeframe.MINUTE_1,
          minute,
          minute.plusSeconds(60),
          open,
          high,
          low,
          close,
          volume,
          null,
          null,
          1,
          1,
          1,
          0,
          Quality.COMPLETE,
          DatabentoGapFill.SOURCE);
    }
  }

  private DatabentoBarsCsv() {}

  static List<Row> parse(byte[] bytes, int declaredRows, long instrumentId) {
    String content = new String(bytes, StandardCharsets.UTF_8);
    String[] lines = content.split("\r?\n", -1);
    if (lines.length == 0 || !String.join(",", HEADER).equals(lines[0])) {
      throw DatabentoGapFill.invalid("Gap-fill bars header mismatch");
    }
    int end = lines.length;
    if (end > 1 && lines[end - 1].isEmpty()) end--;
    if (end - 1 != declaredRows) {
      throw DatabentoGapFill.invalid("Gap-fill bars row count mismatch");
    }
    List<Row> rows = new ArrayList<>(declaredRows);
    Set<String> seen = new HashSet<>();
    Instant previous = null;
    for (int i = 1; i < end; i++) {
      if (lines[i].isEmpty()) throw DatabentoGapFill.invalid("Blank gap-fill bars row");
      String[] fields = lines[i].split(",", -1);
      if (fields.length != HEADER.size()) {
        throw DatabentoGapFill.invalid("Invalid gap-fill bars row width");
      }
      if (fields[0].isBlank()) throw DatabentoGapFill.invalid("Missing gap-fill window");
      long rowInstrument = parseLong(fields[1], "instrument_id");
      if (rowInstrument != instrumentId) {
        throw DatabentoGapFill.invalid("Gap-fill instrument id mismatch");
      }
      long nanos = parseLong(fields[2], "ts_event_ns");
      Instant time =
          Instant.ofEpochSecond(
              Math.floorDiv(nanos, 1_000_000_000L), Math.floorMod(nanos, 1_000_000_000L));
      if (time.getNano() != 0 || Math.floorMod(time.getEpochSecond(), 60) != 0) {
        throw DatabentoGapFill.invalid("Gap-fill timestamp is not minute aligned");
      }
      Instant utc = Instant.parse(fields[3]);
      if (!time.equals(utc)) {
        throw DatabentoGapFill.invalid("Gap-fill timestamp columns disagree");
      }
      if (!seen.add(time.toString())) {
        throw DatabentoGapFill.invalid("Duplicate gap-fill minute");
      }
      if (previous != null && !time.isAfter(previous)) {
        throw DatabentoGapFill.invalid("Gap-fill rows are not strictly ordered");
      }
      previous = time;
      if (!"OHLCV_1M".equals(fields[10])) {
        throw DatabentoGapFill.invalid("Unexpected gap-fill record type");
      }
      BigDecimal open = price(fields[4]);
      BigDecimal high = price(fields[5]);
      BigDecimal low = price(fields[6]);
      BigDecimal close = price(fields[7]);
      if (high.compareTo(open) < 0
          || high.compareTo(close) < 0
          || high.compareTo(low) < 0
          || low.compareTo(open) > 0
          || low.compareTo(close) > 0) {
        throw DatabentoGapFill.invalid("Gap-fill OHLC ordering is invalid");
      }
      long volume = parseLong(fields[8], "volume");
      if (volume < 0) throw DatabentoGapFill.invalid("Gap-fill volume must be nonnegative");
      rows.add(new Row(fields[0], rowInstrument, time, open, high, low, close, volume));
    }
    return rows;
  }

  private static BigDecimal price(String raw) {
    long value = parseLong(raw, "price");
    if (value <= 0) throw DatabentoGapFill.invalid("Gap-fill price must be positive");
    return BigDecimal.valueOf(value, Integer.parseInt(PRICE_SCALE));
  }

  private static long parseLong(String text, String field) {
    try {
      return Long.parseLong(text);
    } catch (NumberFormatException e) {
      throw DatabentoGapFill.invalid("Invalid gap-fill " + field);
    }
  }
}
