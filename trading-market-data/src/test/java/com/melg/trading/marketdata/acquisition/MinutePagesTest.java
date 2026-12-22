package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RawPage;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MinutePagesTest {
  private static final Instant START = Instant.parse("2026-11-20T14:00:00Z");
  private static final String TICKER = "MNQZ6";
  private static final ContractCandidate CANDIDATE =
      new ContractCandidate(
          "MNQ",
          "XCME",
          "MNQ|XCME|MNQZ6",
          TICKER,
          LocalDate.parse("2026-12-18"),
          new BigDecimal("0.25"),
          List.of(LocalDate.parse("2025-09-19"), LocalDate.parse("2026-12-18")));

  @Test
  void normalizesActualMassiveShapeWithNanosecondsDecimalsAndNullOptionals() {
    MinuteQuery query = query(null);
    long nanos = nanos(START);
    RawPage raw =
        raw(
            """
            {"request_id":"req","status":"OK","results":[{
              "ticker":"MNQZ6","window_start":%d,"session_end_date":"2026-11-20",
              "open":"20000.25","high":20001.50,"low":19999.75,"close":20000.75,
              "volume":12,"transactions":null,"dollar_volume":null
            }],"next_url":null}
            """
                .formatted(nanos),
            query,
            null);
    MinutePages.Page page = MinutePages.verify(raw, query, CANDIDATE);
    assertEquals(query.start(), page.start());
    assertEquals(query.end(), page.end());
    assertNull(page.cursor());
    assertEquals(1, page.rows().size());
    var bar = page.rows().getFirst();
    assertEquals("MNQ|XCME|MNQZ6", bar.contractId());
    assertEquals(Timeframe.MINUTE_1, bar.timeframe());
    assertEquals(START, bar.barStart());
    assertEquals(START.plusSeconds(60), bar.barEnd());
    assertEquals(new BigDecimal("20000.25"), bar.open());
    assertEquals(new BigDecimal("20001.5"), bar.high());
    assertEquals(new BigDecimal("19999.75"), bar.low());
    assertEquals(new BigDecimal("20000.75"), bar.close());
    assertEquals(12, bar.volume());
    assertNull(bar.dollarVolume());
    assertNull(bar.tradeCount());
    assertEquals(1, bar.sourceBarCount());
    assertEquals(1, bar.expectedTradingMinutes());
    assertEquals(1, bar.observedMinutes());
    assertEquals(0, bar.verifiedNoTradeMinutes());
    assertEquals(Quality.COMPLETE, bar.quality());
    assertEquals("synthetic", bar.source());
  }

  @Test
  void normalizesOptionalDecimalsAndTransactionsWhenPresent() {
    MinuteQuery query = query(null);
    RawPage raw =
        raw(
            """
            {"request_id":"req","status":"OK","results":[{
              "ticker":"MNQZ6","window_start":"%d","session_end_date":"2026-11-20",
              "open":20000.25,"high":20001.50,"low":19999.75,"close":20000.75,
              "volume":12,"transactions":3,"dollar_volume":"240003.00"
            }]}
            """
                .formatted(nanos(START)),
            query,
            null);
    var bar = MinutePages.verify(raw, query, CANDIDATE).rows().getFirst();
    assertEquals(new BigDecimal("240003"), bar.dollarVolume());
    assertEquals(3L, bar.tradeCount());
  }

  @Test
  void exposesVendorSessionEndDatesKeyedByContractAndBarStart() {
    MinuteQuery query = query(null);
    RawPage raw =
        raw(
            """
            {"request_id":"req","status":"OK","results":[{
              "ticker":"MNQZ6","window_start":%d,"session_end_date":"2026-11-20",
              "open":"20000.25","high":20001.50,"low":19999.75,"close":20000.75,
              "volume":12,"transactions":null,"dollar_volume":null
            },{
              "ticker":"MNQZ6","window_start":%d,"session_end_date":"2026-11-21",
              "open":"20000.25","high":20001.50,"low":19999.75,"close":20000.75,
              "volume":12,"transactions":null,"dollar_volume":null
            }],"next_url":null}
            """
                .formatted(nanos(START), nanos(START.plusSeconds(60))),
            query,
            null);
    MinutePages.Page page = MinutePages.verify(raw, query, CANDIDATE);
    assertEquals(
        Map.of(
            "MNQ|XCME|MNQZ6@" + START, LocalDate.parse("2026-11-20"),
            "MNQ|XCME|MNQZ6@" + START.plusSeconds(60), LocalDate.parse("2026-11-21")),
        page.vendorSessionEndDates());
  }

  @Test
  void rejectsMassiveRowsWithMissingOrMalformedSessionEndDate() {
    long nanos = nanos(START);
    for (String labelField :
        List.of(
            "",
            ",\"session_end_date\":\"\"",
            ",\"session_end_date\":\"  \"",
            ",\"session_end_date\":20261120",
            ",\"session_end_date\":null",
            ",\"session_end_date\":\"2026-11-31\"")) {
      MinuteQuery query = query(null);
      RawPage raw =
          raw(
              """
              {"request_id":"req","status":"OK","results":[{
                "ticker":"MNQZ6","window_start":%d%s,
                "open":"1","high":"1","low":"1","close":"1","volume":1
              }]}
              """
                  .formatted(nanos, labelField),
              query,
              null);
      assertEquals(
          AcquisitionException.Category.MD_RESPONSE_INVALID,
          assertThrows(AcquisitionException.class, () -> MinutePages.verify(raw, query, CANDIDATE))
              .category(),
          labelField);
    }
  }

  @Test
  void legacyRowsPageYieldsEmptyVendorSessionEndDates() {
    MinuteQuery query = query(null);
    String body =
        """
        {"ticker":"MNQZ6","start":"%s","end":"%s","cursor":null,"rows":[
          {"t":%d,"o":"100","h":"100","l":"100","c":"100","v":1,"dv":"100","n":null,"bc":1}
        ]}
        """
            .formatted(START, START.plusSeconds(60), nanos(START));
    MinutePages.Page page =
        MinutePages.parse(body.getBytes(StandardCharsets.UTF_8), query, CANDIDATE);
    assertEquals(1, page.rows().size());
    assertEquals(Map.of(), page.vendorSessionEndDates());
  }

  @Test
  void rejectsActualShapeWithWrongTickerOrOutsideWindow() {
    MinuteQuery query = query(null);
    RawPage wrongTicker =
        raw(
            """
            {"request_id":"req","status":"OK","results":[{
              "ticker":"ESZ6","window_start":%d,"session_end_date":"2026-11-20",
              "open":"1","high":"1","low":"1","close":"1","volume":1
            }]}
            """
                .formatted(nanos(START)),
            query,
            null);
    assertEquals(
        AcquisitionException.Category.MD_RESPONSE_INVALID,
        assertThrows(
                AcquisitionException.class, () -> MinutePages.verify(wrongTicker, query, CANDIDATE))
            .category());
    RawPage outOfWindow =
        raw(
            """
            {"request_id":"req","status":"OK","results":[{
              "ticker":"MNQZ6","window_start":%d,"session_end_date":"2026-11-20",
              "open":"1","high":"1","low":"1","close":"1","volume":1
            }]}
            """
                .formatted(nanos(START.plusSeconds(300))),
            query,
            null);
    assertEquals(
        AcquisitionException.Category.MD_RESPONSE_INVALID,
        assertThrows(
                AcquisitionException.class, () -> MinutePages.verify(outOfWindow, query, CANDIDATE))
            .category());
  }

  private static MinuteQuery query(String cursor) {
    return new MinuteQuery(
        "synthetic",
        "MNQ|XCME|MNQZ6",
        TICKER,
        START,
        START.plusSeconds(300),
        cursor,
        START.plusSeconds(3600));
  }

  private static RawPage raw(String body, MinuteQuery query, String cursor) {
    return new RawPage(
        RawPage.Status.OK,
        body.getBytes(StandardCharsets.UTF_8),
        query.requestIdentity(),
        TICKER,
        query.start(),
        query.end(),
        cursor);
  }

  private static long nanos(Instant instant) {
    return Math.addExact(
        Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano());
  }
}
