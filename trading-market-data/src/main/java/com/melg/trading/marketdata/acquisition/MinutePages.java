package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_RESPONSE_INVALID;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RawPage;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class MinutePages {
  private static final long NANOS_PER_SECOND = 1_000_000_000L;
  private static final JsonMapper JSON =
      JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

  record Page(
      Instant start,
      Instant end,
      String cursor,
      List<MinuteBar> rows,
      Map<String, LocalDate> vendorSessionEndDates) {
    Page {
      Objects.requireNonNull(start, "start");
      Objects.requireNonNull(end, "end");
      rows = List.copyOf(rows);
      vendorSessionEndDates = Map.copyOf(vendorSessionEndDates);
    }
  }

  private MinutePages() {}

  static Page verify(RawPage raw, MinuteQuery query, ContractCandidate candidate) {
    if (raw.status() != RawPage.Status.OK
        || !query.requestIdentity().equals(raw.requestIdentity())
        || !candidate.ticker().equals(raw.ticker())) throw invalid();
    Page page = parse(raw.body(), query, candidate);
    if (!page.start().equals(raw.returnedStart())
        || !page.end().equals(raw.returnedEnd())
        || !Objects.equals(page.cursor(), raw.continuation())
        || (page.cursor() != null && page.cursor().equals(query.cursor()))) throw invalid();
    return page;
  }

  static Page parse(byte[] bytes, MinuteQuery query, ContractCandidate candidate) {
    try {
      var json = JSON.readTree(bytes);
      if (!json.isObject()) throw invalid();
      if (json.has("error")) throw invalid();
      JsonNode status = json.path("status");
      if (!status.isMissingNode()
          && (!status.isString() || !status.asText().equalsIgnoreCase("OK"))) throw invalid();
      return json.has("results")
          ? parseMassive(json, query, candidate)
          : parseLegacy(json, query, candidate);
    } catch (JacksonException | DateTimeException | ArithmeticException | NumberFormatException e) {
      throw invalid();
    }
  }

  private static Page parseMassive(JsonNode json, MinuteQuery query, ContractCandidate candidate) {
    JsonNode results = json.path("results");
    if (!results.isArray() || results.size() > 50_000) throw invalid();
    String cursor = nextUrl(json);
    var parsed = new ArrayList<MinuteBar>(results.size());
    Map<String, LocalDate> labels = new TreeMap<>();
    Instant previous = null;
    for (JsonNode row : results) {
      if (!candidate.ticker().equals(row.path("ticker").asText(""))) throw invalid();
      Instant time = epochInstant(row.path("window_start"));
      LocalDate label = sessionEndDate(row.path("session_end_date"));
      Instant close = time.plusSeconds(60);
      if (time.isBefore(query.start()) || close.isAfter(query.end())) throw invalid();
      if (time.getNano() != 0 || Math.floorMod(time.getEpochSecond(), 60) != 0) throw invalid();
      if (previous != null && !time.isAfter(previous)) throw invalid();
      previous = time;
      long volume = longValue(row.path("volume"));
      if (volume < 0) throw invalid();
      JsonNode transactions = row.path("transactions");
      Long count =
          transactions.isNull() || transactions.isMissingNode() ? null : longValue(transactions);
      if (count != null && count < 0) throw invalid();
      var dollarVolume = row.path("dollar_volume");
      BigDecimal dollar =
          dollarVolume.isNull() || dollarVolume.isMissingNode() ? null : decimalToken(dollarVolume);
      if (dollar != null && dollar.signum() < 0) throw invalid();
      parsed.add(
          new MinuteBar(
              candidate.contractId(),
              Timeframe.MINUTE_1,
              time,
              close,
              decimalToken(row.path("open")),
              decimalToken(row.path("high")),
              decimalToken(row.path("low")),
              decimalToken(row.path("close")),
              volume,
              dollar,
              count,
              1,
              1,
              1,
              0,
              Quality.COMPLETE,
              query.source()));
      labels.put(candidate.contractId() + "@" + time, label);
    }
    return new Page(query.start(), query.end(), cursor, parsed, labels);
  }

  private static Page parseLegacy(JsonNode json, MinuteQuery query, ContractCandidate candidate) {
    var rows = json.path("rows");
    var cursor = json.path("cursor");
    if (!rows.isArray()
        || rows.size() > 50_000
        || (!cursor.isNull() && (!cursor.isString() || cursor.asText().isBlank()))
        || !candidate.ticker().equals(json.path("ticker").asText(""))) throw invalid();
    Instant start = Instant.parse(json.path("start").asText(""));
    Instant end = Instant.parse(json.path("end").asText(""));
    if (!start.isBefore(end) || start.isBefore(query.start()) || end.isAfter(query.end()))
      throw invalid();
    var parsed = new ArrayList<MinuteBar>(rows.size());
    Instant previous = start;
    for (JsonNode row : rows) {
      var ticker = row.path("ticker");
      if (!ticker.isMissingNode() && !candidate.ticker().equals(ticker.asText(""))) throw invalid();
      long nanos = number(row.path("t"));
      Instant time =
          Instant.ofEpochSecond(
              Math.floorDiv(nanos, NANOS_PER_SECOND), Math.floorMod(nanos, NANOS_PER_SECOND));
      Instant close = time.plusSeconds(60);
      if (time.isBefore(previous)
          || close.isAfter(end)
          || time.getNano() != 0
          || Math.floorMod(time.getEpochSecond(), 60) != 0) throw invalid();
      previous = time;
      long volume = number(row.path("v"));
      var trades = row.path("n");
      Long count = trades.isNull() ? null : number(trades);
      int bars = Math.toIntExact(number(row.path("bc")));
      if (volume < 0 || (count != null && count < 0) || bars <= 0) throw invalid();
      var dollarVolume = row.path("dv");
      parsed.add(
          new MinuteBar(
              candidate.contractId(),
              Timeframe.MINUTE_1,
              time,
              close,
              decimal(row.path("o")),
              decimal(row.path("h")),
              decimal(row.path("l")),
              decimal(row.path("c")),
              volume,
              dollarVolume.isNull() ? null : decimal(dollarVolume),
              count,
              bars,
              1,
              1,
              0,
              Quality.COMPLETE,
              query.source()));
    }
    return new Page(start, end, cursor.isNull() ? null : cursor.asText(), parsed, Map.of());
  }

  private static LocalDate sessionEndDate(JsonNode node) {
    if (!node.isString()) throw invalid();
    return LocalDate.parse(node.asText());
  }

  private static String nextUrl(JsonNode json) {
    JsonNode next = json.path("next_url");
    if (next.isMissingNode() || next.isNull()) return null;
    if (!next.isString() || next.asText().isBlank()) throw invalid();
    return next.asText();
  }

  private static Instant epochInstant(JsonNode node) {
    long nanos = longValue(node);
    return Instant.ofEpochSecond(
        Math.floorDiv(nanos, NANOS_PER_SECOND), Math.floorMod(nanos, NANOS_PER_SECOND));
  }

  private static long longValue(JsonNode node) {
    if (node.isIntegralNumber()) {
      if (!node.canConvertToLong()) throw invalid();
      return node.asLong();
    }
    if (node.isString() && node.asText().matches("-?[0-9]+")) {
      try {
        return Long.parseLong(node.asText());
      } catch (NumberFormatException e) {
        throw invalid();
      }
    }
    throw invalid();
  }

  private static BigDecimal decimalToken(JsonNode node) {
    if (node.isString()) {
      String text = node.asText();
      var value = new BigDecimal(text).stripTrailingZeros();
      if (Math.abs((long) value.scale()) > text.length()) throw invalid();
      return value.scale() < 0 ? value.setScale(0) : value;
    }
    if (node.isNumber()) {
      var value = node.decimalValue().stripTrailingZeros();
      return value.scale() < 0 ? value.setScale(0) : value;
    }
    throw invalid();
  }

  private static long number(JsonNode node) {
    if (!node.isIntegralNumber() || !node.canConvertToLong()) throw invalid();
    return node.asLong();
  }

  private static BigDecimal decimal(JsonNode node) {
    if (!node.isString()) throw invalid();
    String text = node.asText();
    var value = new BigDecimal(text).stripTrailingZeros();
    if (Math.abs((long) value.scale()) > text.length()) throw invalid();
    return value.scale() < 0 ? value.setScale(0) : value;
  }

  private static AcquisitionException invalid() {
    return new AcquisitionException(MD_RESPONSE_INVALID, "Minute page failed validation");
  }
}
