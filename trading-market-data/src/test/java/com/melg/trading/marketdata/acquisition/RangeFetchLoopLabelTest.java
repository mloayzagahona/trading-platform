package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.core.marketdata.MarketDataPageProvider;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint.RangeProgress;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.RangeStatus;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.RetryState;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RangeFetchLoopLabelTest {
  private static final Instant START = Instant.parse("2026-12-15T18:00:00Z");
  private static final Instant END = START.plusSeconds(180);
  private static final Instant DEADLINE = END.plusSeconds(3600);
  private static final ContractCandidate CANDIDATE =
      new ContractCandidate(
          "MNQ",
          "CME",
          "MNQ|CME|MNQZ6",
          "MNQZ6",
          LocalDate.parse("2026-12-31"),
          new BigDecimal("0.25"),
          List.of(LocalDate.parse("2026-12-15")));
  private static final AcquisitionPlan PLAN =
      new AcquisitionPlan(
          "plan-labels",
          DEADLINE,
          START,
          END,
          Duration.ZERO,
          new PlannedRange(START, END),
          new PlannedRange(START, END),
          List.of(CANDIDATE),
          "schedule-1",
          "a".repeat(64),
          30,
          "fp-labels",
          "synthetic",
          "acct",
          List.of(new OpenSession(LocalDate.parse("2026-12-15"), new PlannedRange(START, END))),
          5,
          "rights-ref-1");

  @TempDir Path root;

  @Test
  void fetchCarriesVendorLabelsKeyedByContractAndBarStart() throws IOException {
    MarketDataPageProvider provider =
        q ->
            massivePage(
                q,
                null,
                massiveRow(START, "2026-12-15"),
                massiveRow(START.plusSeconds(60), "2026-12-16"));

    RangeFetchLoop loop = loop(provider);
    var bars = loop.fetch();

    assertEquals(2, bars.size());
    Map<String, LocalDate> labels = loop.vendorLabels();
    assertEquals(
        Map.of(
            "MNQ|CME|MNQZ6@" + START, LocalDate.parse("2026-12-15"),
            "MNQ|CME|MNQZ6@" + START.plusSeconds(60), LocalDate.parse("2026-12-16")),
        labels);
    assertThrows(
        UnsupportedOperationException.class,
        () -> labels.put("key", LocalDate.parse("2026-12-15")));
  }

  @Test
  void archiveReplayCarriesVendorLabels() throws IOException {
    MarketDataPageProvider provider =
        q ->
            q.cursor() == null
                ? massivePage(q, "A", massiveRow(START, "2026-12-15"))
                : massivePage(q, null, massiveRow(START.plusSeconds(60), "2026-12-15"));
    RangeFetchLoop first = loop(provider);
    first.fetch();
    first.complete();

    RangeFetchLoop replayed =
        loop(q -> {
          throw new AssertionError("archive replay must not call the provider");
        });
    var bars = replayed.replayComplete();

    assertEquals(2, bars.size());
    assertEquals(
        Map.of(
            "MNQ|CME|MNQZ6@" + START, LocalDate.parse("2026-12-15"),
            "MNQ|CME|MNQZ6@" + START.plusSeconds(60), LocalDate.parse("2026-12-15")),
        replayed.vendorLabels());
  }

  @Test
  void archiveReplayRejectsMassivePageWithoutVendorLabel() throws IOException {
    // The fetch path validates pages before archiving them, so a pre-change archive
    // holding a label-less Massive row is produced by writing the archive state directly.
    MinuteQuery query =
        new MinuteQuery(
            PLAN.source(), CANDIDATE.contractId(), CANDIDATE.ticker(), START, END, null, DEADLINE);
    String contractId = CANDIDATE.contractId();
    RawPage unlabeled = unlabeledMassivePage(query);
    String digest =
        new RawPageArchive(root)
            .store(
                PLAN.planId(),
                PLAN.requestFingerprint(),
                contractId + "-0",
                unlabeled.requestIdentity(),
                unlabeled,
                END);
    new AcquisitionCheckpoint(root)
        .save(
            new Checkpoint(
                PLAN.planId(),
                PLAN.requestFingerprint(),
                PLAN.actualCoverage(),
                List.of(contractId),
                Map.of(
                    contractId,
                    new RangeProgress(
                        null, 1, digest, contractId + "@" + START, RangeStatus.COMPLETE, 0)),
                0,
                DEADLINE,
                RetryState.NONE));

    RangeFetchLoop replayed =
        loop(q -> {
          throw new AssertionError("archive replay must not call the provider");
        });
    var error = assertThrows(AcquisitionException.class, replayed::replayComplete);
    assertEquals(AcquisitionException.Category.MD_RESPONSE_INVALID, error.category());
  }

  @Test
  void conflictingVendorLabelForSameBarKeyRejects() throws IOException {
    MarketDataPageProvider provider =
        q ->
            q.cursor() == null
                ? massivePage(q, "A", massiveRow(START, "2026-12-15"))
                : massivePage(
                    q,
                    null,
                    massiveRow(START, "2026-12-16"),
                    massiveRow(START.plusSeconds(60), "2026-12-15"));

    RangeFetchLoop loop = loop(provider);
    var error = assertThrows(AcquisitionException.class, loop::fetch);
    assertEquals(AcquisitionException.Category.MD_RESPONSE_INVALID, error.category());
  }

  @Test
  void identicalDuplicateVendorLabelPasses() throws IOException {
    MarketDataPageProvider provider =
        q ->
            q.cursor() == null
                ? massivePage(q, "A", massiveRow(START, "2026-12-15"))
                : massivePage(
                    q,
                    null,
                    massiveRow(START, "2026-12-15"),
                    massiveRow(START.plusSeconds(60), "2026-12-15"));

    RangeFetchLoop loop = loop(provider);
    var bars = loop.fetch();

    assertEquals(2, bars.size());
    assertEquals(
        Map.of(
            "MNQ|CME|MNQZ6@" + START, LocalDate.parse("2026-12-15"),
            "MNQ|CME|MNQZ6@" + START.plusSeconds(60), LocalDate.parse("2026-12-15")),
        loop.vendorLabels());
  }

  @Test
  void legacyRowsPageRecordsNoVendorLabels() throws IOException {
    RangeFetchLoop loop = loop(RangeFetchLoopLabelTest::legacyPage);
    var bars = loop.fetch();

    assertEquals(1, bars.size());
    assertEquals(Map.of(), loop.vendorLabels());
  }

  private RangeFetchLoop loop(MarketDataPageProvider provider) throws IOException {
    return new RangeFetchLoop(
        provider,
        new RawPageArchive(root),
        new AcquisitionCheckpoint(root),
        PLAN,
        DEADLINE,
        Clock.fixed(END, ZoneOffset.UTC));
  }

  private static String massiveRow(Instant start, String label) {
    return """
    {"ticker":"MNQZ6","window_start":%d,"session_end_date":"%s",
     "open":"100","high":"100","low":"100","close":"100","volume":1,
     "transactions":null,"dollar_volume":null}
    """
        .formatted(nanos(start), label);
  }

  private static RawPage massivePage(MinuteQuery query, String nextUrl, String... rows) {
    String body =
        """
        {"request_id":"req","status":"OK","results":[%s],"next_url":%s}
        """
            .formatted(String.join(",", rows), nextUrl == null ? "null" : '"' + nextUrl + '"');
    return new RawPage(
        RawPage.Status.OK,
        body.getBytes(StandardCharsets.UTF_8),
        query.requestIdentity(),
        query.ticker(),
        query.start(),
        query.end(),
        nextUrl);
  }

  private static RawPage unlabeledMassivePage(MinuteQuery query) {
    String body =
        """
        {"request_id":"req","status":"OK","results":[
          {"ticker":"MNQZ6","window_start":%d,
           "open":"100","high":"100","low":"100","close":"100","volume":1,
           "transactions":null,"dollar_volume":null}
        ],"next_url":null}
        """
            .formatted(nanos(START));
    return new RawPage(
        RawPage.Status.OK,
        body.getBytes(StandardCharsets.UTF_8),
        query.requestIdentity(),
        query.ticker(),
        query.start(),
        query.end(),
        null);
  }

  private static RawPage legacyPage(MinuteQuery query) {
    String body =
        """
        {"ticker":"MNQZ6","start":"%s","end":"%s","cursor":null,"rows":[
          {"t":%d,"o":"100","h":"100","l":"100","c":"100","v":1,"dv":"100","n":null,"bc":1}
        ]}
        """
            .formatted(query.start(), query.end(), nanos(START));
    return new RawPage(
        RawPage.Status.OK,
        body.getBytes(StandardCharsets.UTF_8),
        query.requestIdentity(),
        query.ticker(),
        query.start(),
        query.end(),
        null);
  }

  private static long nanos(Instant instant) {
    return Math.addExact(
        Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano());
  }
}
