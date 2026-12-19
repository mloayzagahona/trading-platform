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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

final class MinutePages {
  private static final long NANOS_PER_SECOND = 1_000_000_000L;

  record Page(Instant start, Instant end, String cursor, List<MinuteBar> rows) {}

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
      var json = AcquisitionFiles.JSON.readTree(bytes);
      var rows = json.path("rows");
      var cursor = json.path("cursor");
      if (!rows.isArray()
          || rows.size() > 50_000
          || json.has("error")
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
        if (!ticker.isMissingNode() && !candidate.ticker().equals(ticker.asText("")))
          throw invalid();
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
      return new Page(start, end, cursor.isNull() ? null : cursor.asText(), parsed);
    } catch (JacksonException | DateTimeException | ArithmeticException | NumberFormatException e) {
      throw invalid();
    }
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
