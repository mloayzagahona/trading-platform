package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

class LabelReconciliationTest {
  private static final String CONTRACT_ID = "MNQ|XCME|MNQZ6";
  private static final String PLAN_ID = "plan-quality";
  private static final String DIGEST = "d1".repeat(32);
  private static final Instant AS_OF = Instant.parse("2026-11-30T00:00:00Z");
  private static final String SOURCE = "massive";
  private static final String ACCOUNT = "acct-synthetic";
  private static final String RIGHTS = "rights-synthetic";
  private static final BigDecimal PRICE_OPEN = new BigDecimal("54321.1234");
  private static final BigDecimal PRICE_HIGH = new BigDecimal("54322.2345");
  private static final BigDecimal PRICE_LOW = new BigDecimal("54320.3456");
  private static final BigDecimal PRICE_CLOSE = new BigDecimal("54321.4567");
  private static final long VOLUME = 7_654_321L;
  private static final BigDecimal DOLLAR_VOLUME = new BigDecimal("87654321.7654");
  private static final long TRADE_COUNT = 8_765_432L;
  private static final ContractCandidate CANDIDATE =
      new ContractCandidate(
          "MNQ",
          "XCME",
          CONTRACT_ID,
          "MNQZ6",
          LocalDate.parse("2026-12-18"),
          new BigDecimal("0.25"),
          List.of(LocalDate.parse("2026-11-30")));

  @TempDir Path root;

  @Test
  void matchedSessionsAreReconciledWithoutDiscrepancies() {
    var first = session("2026-11-10", "2026-11-10T14:30:00Z", "2026-11-10T14:35:00Z");
    var second = session("2026-11-11", "2026-11-11T14:30:00Z", "2026-11-11T14:33:00Z");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addInterval(bars, labels, first, LocalDate.parse("2026-11-10"));
    addInterval(bars, labels, second, LocalDate.parse("2026-11-11"));

    var result = LabelReconciliation.reconcile(plan(List.of(first, second)), bars, labels);

    assertFalse(result.blocked());
    assertEquals(new LabelReconciliation.Summary(8, 2, 8, 0, 0, 0, 0), result.summary());
    assertEquals(List.of(), result.discrepancies());
    assertEquals(List.of(), result.unresolved());
    var evidence = result.sessions().getFirst();
    assertEquals(CONTRACT_ID, evidence.contractId());
    assertEquals(LocalDate.parse("2026-11-10"), evidence.tradingDay());
    assertEquals(
        List.of(
            new LabelReconciliation.Interval(
                Instant.parse("2026-11-10T14:30:00Z"), Instant.parse("2026-11-10T14:35:00Z"))),
        evidence.calendarIntervals());
    assertEquals(5L, evidence.expectedScheduledMinutes());
    assertEquals(5, evidence.observedBars());
    assertEquals(0, evidence.unlabeledBars());
    assertEquals(List.of(LocalDate.parse("2026-11-10")), evidence.vendorLabels());
    assertEquals(List.of(LocalDate.parse("2026-11-10")), evidence.utcDates());
    assertEquals(Instant.parse("2026-11-10T14:30:00Z"), evidence.firstBarStart());
    assertEquals(Instant.parse("2026-11-10T14:34:00Z"), evidence.lastBarStart());
    var secondEvidence = result.sessions().get(1);
    assertEquals(LocalDate.parse("2026-11-11"), secondEvidence.tradingDay());
    assertEquals(3, secondEvidence.observedBars());
  }

  @Test
  void thanksgiving2295GroupSpansThreeUtcDatesAndTwoIntervals() {
    var first = session("2026-11-27", "2026-11-25T23:00:00Z", "2026-11-26T18:00:00Z");
    var second = session("2026-11-27", "2026-11-26T23:00:00Z", "2026-11-27T18:15:00Z");
    var label = LocalDate.parse("2026-11-27");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addInterval(bars, labels, first, label);
    addInterval(bars, labels, second, label);

    var result = LabelReconciliation.reconcile(plan(List.of(first, second)), bars, labels);

    assertFalse(result.blocked());
    assertEquals(new LabelReconciliation.Summary(2295, 1, 2295, 0, 0, 0, 1), result.summary());
    assertEquals(List.of(), result.unresolved());
    var evidence = result.sessions().getFirst();
    assertEquals(
        List.of(
            new LabelReconciliation.Interval(
                Instant.parse("2026-11-25T23:00:00Z"), Instant.parse("2026-11-26T18:00:00Z")),
            new LabelReconciliation.Interval(
                Instant.parse("2026-11-26T23:00:00Z"), Instant.parse("2026-11-27T18:15:00Z"))),
        evidence.calendarIntervals());
    assertEquals(2295L, evidence.expectedScheduledMinutes());
    assertEquals(2295, evidence.observedBars());
    assertEquals(
        List.of(
            LocalDate.parse("2026-11-25"),
            LocalDate.parse("2026-11-26"),
            LocalDate.parse("2026-11-27")),
        evidence.utcDates());
    assertEquals(Instant.parse("2026-11-25T23:00:00Z"), evidence.firstBarStart());
    assertEquals(Instant.parse("2026-11-27T18:14:00Z"), evidence.lastBarStart());

    assertEquals(1, result.discrepancies().size());
    var discrepancy =
        assertInstanceOf(
            LabelReconciliation.VendorLabelSpansMultipleUtcDates.class,
            result.discrepancies().getFirst());
    assertEquals(
        LabelReconciliation.DiscrepancyType.VENDOR_LABEL_SPANS_MULTIPLE_UTC_DATES,
        discrepancy.type());
    assertEquals(CONTRACT_ID, discrepancy.contractId());
    assertEquals(label, discrepancy.vendorLabel());
    assertEquals(List.of(label), discrepancy.calendarTradingDays());
    assertEquals(2295, discrepancy.bars());
    assertEquals(
        List.of(
            LocalDate.parse("2026-11-25"),
            LocalDate.parse("2026-11-26"),
            LocalDate.parse("2026-11-27")),
        discrepancy.utcDates());
    assertEquals(Instant.parse("2026-11-25T23:00:00Z"), discrepancy.firstBarStart());
    assertEquals(Instant.parse("2026-11-27T18:14:00Z"), discrepancy.lastBarStart());
    assertEquals("CALENDAR_AUTHORITATIVE", discrepancy.disposition());
  }

  @Test
  void nov11AndNov12ShortGroupsRecordObservedShortfall() {
    var nov11 = session("2026-11-11", "2026-11-10T23:00:00Z", "2026-11-11T22:00:00Z");
    var nov12 = session("2026-11-12", "2026-11-11T23:00:00Z", "2026-11-12T22:00:00Z");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addBars(
        bars, labels, Instant.parse("2026-11-11T00:00:00Z"), 1260, LocalDate.parse("2026-11-11"));
    addBars(
        bars, labels, Instant.parse("2026-11-12T00:00:00Z"), 1320, LocalDate.parse("2026-11-12"));

    var result = LabelReconciliation.reconcile(plan(List.of(nov11, nov12)), bars, labels);

    assertFalse(result.blocked());
    assertEquals(new LabelReconciliation.Summary(2580, 2, 2580, 0, 0, 0, 2), result.summary());
    assertEquals(2, result.sessions().size());
    assertEquals(1380L, result.sessions().get(0).expectedScheduledMinutes());
    assertEquals(1260, result.sessions().get(0).observedBars());
    assertEquals(1320, result.sessions().get(1).observedBars());
    assertEquals(List.of(), result.unresolved());

    assertEquals(2, result.discrepancies().size());
    var first =
        assertInstanceOf(
            LabelReconciliation.ObservedBarsBelowScheduled.class, result.discrepancies().get(0));
    assertEquals(LabelReconciliation.DiscrepancyType.OBSERVED_BARS_BELOW_SCHEDULED, first.type());
    assertEquals(CONTRACT_ID, first.contractId());
    assertEquals(LocalDate.parse("2026-11-11"), first.calendarTradingDay());
    assertEquals(1380L, first.expectedScheduledMinutes());
    assertEquals(1260, first.observedBars());
    assertEquals(120L, first.missingMinutes());
    assertEquals("DEFERRED_TO_COVERAGE_CLASSIFICATION", first.disposition());
    var second =
        assertInstanceOf(
            LabelReconciliation.ObservedBarsBelowScheduled.class, result.discrepancies().get(1));
    assertEquals(LocalDate.parse("2026-11-12"), second.calendarTradingDay());
    assertEquals(1320, second.observedBars());
    assertEquals(60L, second.missingMinutes());
  }

  @Test
  void nov1DstSessionUsesOffsetCorrectUtcInterval() {
    var oct30 = session("2026-10-30", "2026-10-29T22:00:00Z", "2026-10-30T21:00:00Z");
    var nov2 = session("2026-11-02", "2026-11-01T23:00:00Z", "2026-11-02T22:00:00Z");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addInterval(bars, labels, nov2, LocalDate.parse("2026-11-02"));

    var result = LabelReconciliation.reconcile(plan(List.of(oct30, nov2)), bars, labels);

    assertFalse(result.blocked());
    assertEquals(List.of(), result.unresolved());
    assertEquals(1, result.sessions().size());
    var evidence = result.sessions().getFirst();
    assertEquals(LocalDate.parse("2026-11-02"), evidence.tradingDay());
    assertEquals(
        List.of(
            new LabelReconciliation.Interval(
                Instant.parse("2026-11-01T23:00:00Z"), Instant.parse("2026-11-02T22:00:00Z"))),
        evidence.calendarIntervals());
    assertEquals(1380L, evidence.expectedScheduledMinutes());
    assertEquals(1380, evidence.observedBars());
    assertEquals(
        List.of(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-02")), evidence.utcDates());
    assertEquals(1, result.discrepancies().size());
    var spans =
        assertInstanceOf(
            LabelReconciliation.VendorLabelSpansMultipleUtcDates.class,
            result.discrepancies().getFirst());
    assertEquals(LocalDate.parse("2026-11-02"), spans.vendorLabel());
  }

  @Test
  void nov27EarlyCloseThirteenFifteenEtMatchesCalendarInterval() {
    var nov27 = session("2026-11-27", "2026-11-26T23:00:00Z", "2026-11-27T18:15:00Z");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addInterval(bars, labels, nov27, LocalDate.parse("2026-11-27"));

    var result = LabelReconciliation.reconcile(plan(List.of(nov27)), bars, labels);

    assertFalse(result.blocked());
    assertEquals(new LabelReconciliation.Summary(1155, 1, 1155, 0, 0, 0, 1), result.summary());
    var evidence = result.sessions().getFirst();
    assertEquals(
        List.of(
            new LabelReconciliation.Interval(
                Instant.parse("2026-11-26T23:00:00Z"), Instant.parse("2026-11-27T18:15:00Z"))),
        evidence.calendarIntervals());
    assertEquals(1155L, evidence.expectedScheduledMinutes());
    assertEquals(1155, evidence.observedBars());
    assertEquals(
        List.of(LocalDate.parse("2026-11-26"), LocalDate.parse("2026-11-27")), evidence.utcDates());
    assertEquals(Instant.parse("2026-11-27T18:14:00Z"), evidence.lastBarStart());
    assertTrue(
        result.discrepancies().stream()
            .noneMatch(d -> d.type() == LabelReconciliation.DiscrepancyType.VENDOR_LABEL_MISMATCH));
  }

  @Test
  void vendorLabelMismatchIsPreservedAndResolvedByCalendar() {
    var day = LocalDate.parse("2026-11-10");
    var session = session("2026-11-10", "2026-11-10T14:30:00Z", "2026-11-10T14:33:00Z");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addInterval(bars, labels, session, LocalDate.parse("2026-11-09"));

    var result = LabelReconciliation.reconcile(plan(List.of(session)), bars, labels);

    assertFalse(result.blocked());
    assertEquals(new LabelReconciliation.Summary(3, 1, 0, 3, 0, 0, 1), result.summary());
    assertEquals(List.of(), result.unresolved());
    var evidence = result.sessions().getFirst();
    assertEquals(day, evidence.tradingDay());
    assertEquals(List.of(LocalDate.parse("2026-11-09")), evidence.vendorLabels());
    assertEquals(3, evidence.observedBars());

    var mismatch =
        assertInstanceOf(
            LabelReconciliation.VendorLabelMismatch.class, result.discrepancies().getFirst());
    assertEquals(LabelReconciliation.DiscrepancyType.VENDOR_LABEL_MISMATCH, mismatch.type());
    assertEquals(CONTRACT_ID, mismatch.contractId());
    assertEquals(day, mismatch.calendarTradingDay());
    assertEquals(LocalDate.parse("2026-11-09"), mismatch.vendorLabel());
    assertEquals(3, mismatch.bars());
    assertEquals(Instant.parse("2026-11-10T14:30:00Z"), mismatch.firstBarStart());
    assertEquals(Instant.parse("2026-11-10T14:32:00Z"), mismatch.lastBarStart());
    assertEquals("CALENDAR_AUTHORITATIVE", mismatch.disposition());
  }

  @Test
  void vendorLabelAcrossMultipleCalendarSessionsIsRecorded() {
    var first = session("2026-11-11", "2026-11-11T14:30:00Z", "2026-11-11T14:32:00Z");
    var second = session("2026-11-12", "2026-11-11T14:33:00Z", "2026-11-11T14:35:00Z");
    var sharedLabel = LocalDate.parse("2026-11-11");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addInterval(bars, labels, first, sharedLabel);
    addInterval(bars, labels, second, sharedLabel);

    var result = LabelReconciliation.reconcile(plan(List.of(first, second)), bars, labels);

    assertFalse(result.blocked());
    assertEquals(new LabelReconciliation.Summary(4, 2, 2, 2, 0, 0, 2), result.summary());
    var multiple =
        result.discrepancies().stream()
            .filter(d ->
                d.type()
                    == LabelReconciliation.DiscrepancyType.VENDOR_LABEL_MULTIPLE_CALENDAR_SESSIONS)
            .map(LabelReconciliation.VendorLabelMultipleCalendarSessions.class::cast)
            .findFirst()
            .orElseThrow();
    assertEquals(CONTRACT_ID, multiple.contractId());
    assertEquals(sharedLabel, multiple.vendorLabel());
    assertEquals(
        List.of(LocalDate.parse("2026-11-11"), LocalDate.parse("2026-11-12")),
        multiple.calendarTradingDays());
    assertEquals(4, multiple.bars());
    assertEquals(Instant.parse("2026-11-11T14:30:00Z"), multiple.firstBarStart());
    assertEquals(Instant.parse("2026-11-11T14:34:00Z"), multiple.lastBarStart());
    assertEquals("CALENDAR_AUTHORITATIVE", multiple.disposition());
    assertTrue(
        result.discrepancies().stream()
            .anyMatch(d -> d.type() == LabelReconciliation.DiscrepancyType.VENDOR_LABEL_MISMATCH));
  }

  @Test
  void barOutsideCalendarSessionsBlocksWithNoCalendarSession() {
    var session = session("2026-11-10", "2026-11-10T14:30:00Z", "2026-11-10T14:32:00Z");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addInterval(bars, labels, session, LocalDate.parse("2026-11-10"));
    addBars(bars, labels, Instant.parse("2026-11-10T15:00:00Z"), 1, LocalDate.parse("2026-11-10"));

    var result = LabelReconciliation.reconcile(plan(List.of(session)), bars, labels);

    assertTrue(result.blocked());
    assertEquals(new LabelReconciliation.Summary(3, 1, 2, 0, 0, 1, 0), result.summary());
    assertEquals(1, result.unresolved().size());
    var unresolved = result.unresolved().getFirst();
    assertEquals(LabelReconciliation.UnresolvedReason.NO_CALENDAR_SESSION, unresolved.reason());
    assertEquals(CONTRACT_ID, unresolved.contractId());
    assertEquals(Instant.parse("2026-11-10T15:00:00Z"), unresolved.barStart());
    assertEquals(LocalDate.parse("2026-11-10"), unresolved.vendorSessionEndDate());
    assertEquals(2, result.sessions().getFirst().observedBars());
  }

  @Test
  void openMapsAndCloseInGapIsUnresolved() {
    var session = session("2026-11-27", "2026-11-27T18:14:00Z", "2026-11-27T18:15:00Z");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addBars(bars, labels, Instant.parse("2026-11-27T18:14:00Z"), 1, LocalDate.parse("2026-11-27"));
    addBars(bars, labels, Instant.parse("2026-11-27T18:15:00Z"), 1, LocalDate.parse("2026-11-27"));

    var result = LabelReconciliation.reconcile(plan(List.of(session)), bars, labels);

    assertTrue(result.blocked());
    assertEquals(1, result.summary().matchedBars());
    assertEquals(1, result.summary().unresolvedBars());
    assertEquals(
        LabelReconciliation.UnresolvedReason.NO_CALENDAR_SESSION,
        result.unresolved().getFirst().reason());
  }

  @Test
  void barInMultipleCalendarSessionsBlocksWithMultipleCalendarSessions() {
    var range =
        new PlannedRange(
            Instant.parse("2026-11-11T14:30:00Z"), Instant.parse("2026-11-11T14:33:00Z"));
    var primarySessions = List.of(new OpenSession(LocalDate.parse("2026-11-10"), range));
    var alternateSessions = List.of(new OpenSession(LocalDate.parse("2026-11-11"), range));
    var alternate =
        new ContractCandidate(
            "MNQALT",
            "XCME",
            CONTRACT_ID,
            "MNQZ6",
            LocalDate.parse("2026-12-18"),
            new BigDecimal("0.25"),
            List.of(LocalDate.parse("2026-11-30")));
    var ambiguousPlan =
        plan(
            List.of(CANDIDATE, alternate),
            primarySessions,
            Map.of("MNQ", primarySessions, "MNQALT", alternateSessions));
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addBars(bars, labels, Instant.parse("2026-11-11T14:30:00Z"), 1, LocalDate.parse("2026-11-11"));

    var result = LabelReconciliation.reconcile(ambiguousPlan, bars, labels);

    assertTrue(result.blocked());
    assertEquals(new LabelReconciliation.Summary(1, 0, 0, 0, 0, 1, 0), result.summary());
    assertEquals(1, result.unresolved().size());
    var unresolved = result.unresolved().getFirst();
    assertEquals(
        LabelReconciliation.UnresolvedReason.MULTIPLE_CALENDAR_SESSIONS, unresolved.reason());
    assertEquals(CONTRACT_ID, unresolved.contractId());
    assertEquals(Instant.parse("2026-11-11T14:30:00Z"), unresolved.barStart());
    assertEquals(LocalDate.parse("2026-11-11"), unresolved.vendorSessionEndDate());
    assertEquals(List.of(), result.sessions());
  }

  @Test
  void legacyUnlabeledBarsAreCountedWithoutBlocking() {
    var session = session("2026-11-10", "2026-11-10T14:30:00Z", "2026-11-10T14:33:00Z");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addInterval(bars, labels, session, null);

    var result = LabelReconciliation.reconcile(plan(List.of(session)), bars, labels);

    assertFalse(result.blocked());
    assertEquals(new LabelReconciliation.Summary(3, 1, 0, 0, 3, 0, 0), result.summary());
    assertEquals(List.of(), result.discrepancies());
    assertEquals(List.of(), result.unresolved());
    var evidence = result.sessions().getFirst();
    assertEquals(3, evidence.observedBars());
    assertEquals(3, evidence.unlabeledBars());
    assertEquals(List.of(), evidence.vendorLabels());
  }

  @Test
  void dataQualityJsonIsDeterministicAndPriceFree() throws IOException {
    var sessionA = session("2026-11-10", "2026-11-10T14:30:00Z", "2026-11-10T14:32:00Z");
    var sessionB = session("2026-11-11", "2026-11-10T14:33:00Z", "2026-11-10T14:36:00Z");
    var sessionC = session("2026-11-12", "2026-11-10T14:37:00Z", "2026-11-10T14:38:00Z");
    var bars = new TreeMap<String, MinuteBar>();
    var labels = new TreeMap<String, LocalDate>();
    addInterval(bars, labels, sessionA, LocalDate.parse("2026-11-09"));
    addBars(bars, labels, Instant.parse("2026-11-10T14:33:00Z"), 2, LocalDate.parse("2026-11-11"));
    addBars(bars, labels, Instant.parse("2026-11-10T14:37:00Z"), 1, null);
    var plan = plan(List.of(sessionA, sessionB, sessionC));
    var id = new DatasetId("dataset-synthetic");
    var result = LabelReconciliation.reconcile(plan, bars, labels);

    var firstRoot = root.resolve("one");
    Path path = DataQualityReport.write(firstRoot, plan, id, result);
    var expectedPath =
        firstRoot
            .resolve("quality")
            .resolve(PLAN_ID)
            .resolve("dataset-synthetic")
            .resolve("data-quality.json");
    assertEquals(expectedPath, path);
    assertTrue(Files.exists(path));
    assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(path)));
    byte[] firstBytes = Files.readAllBytes(path);

    var secondRoot = root.resolve("two");
    Path secondPath = DataQualityReport.write(secondRoot, plan, id, result);
    assertArrayEquals(firstBytes, Files.readAllBytes(secondPath));

    String json = new String(firstBytes, StandardCharsets.UTF_8);
    JsonNode envelope = AcquisitionFiles.JSON.readTree(firstBytes);
    assertEquals(1, envelope.path("schemaVersion").asInt());
    assertEquals(PLAN_ID, envelope.path("planId").asText());
    assertEquals("dataset-synthetic", envelope.path("datasetId").asText());
    assertEquals(SOURCE, envelope.path("source").asText());
    assertEquals(ACCOUNT, envelope.path("account").asText());
    assertEquals(RIGHTS, envelope.path("rightsReference").asText());
    assertEquals("CME-MNQ-2026-12-21", envelope.path("calendarVersion").asText());
    assertEquals(DIGEST, envelope.path("calendarDigest").asText());
    assertEquals("RECONCILED", envelope.path("status").asText());

    assertEquals(
        List.of(
            "account",
            "calendarDigest",
            "calendarVersion",
            "contracts",
            "datasetId",
            "discrepancies",
            "planId",
            "rightsReference",
            "schemaVersion",
            "sessions",
            "source",
            "status",
            "summary",
            "unresolved"),
        envelope.propertyNames().stream().toList());
    assertTrue(isSorted(envelope.propertyNames().stream().toList()));

    assertEquals(1, envelope.path("contracts").size());
    var contract = envelope.path("contracts").get(0);
    assertEquals("MNQ", contract.path("root").asText());
    assertEquals(CONTRACT_ID, contract.path("contractId").asText());
    assertEquals("MNQZ6", contract.path("ticker").asText());

    var summary = envelope.path("summary");
    assertEquals(5, summary.path("bars").asInt());
    assertEquals(3, summary.path("sessions").asInt());
    assertEquals(2, summary.path("matchedBars").asInt());
    assertEquals(2, summary.path("mismatchedBars").asInt());
    assertEquals(1, summary.path("unlabeledBars").asInt());
    assertEquals(0, summary.path("unresolvedBars").asInt());
    assertEquals(2, summary.path("discrepancies").asInt());
    assertTrue(isSorted(summary.propertyNames().stream().toList()));

    var sessions = envelope.path("sessions");
    assertEquals(3, sessions.size());
    assertEquals(
        List.of("2026-11-10", "2026-11-11", "2026-11-12"), fieldValues(sessions, "tradingDay"));
    var session10 = sessions.get(0);
    assertTrue(isSorted(session10.propertyNames().stream().toList()));
    assertEquals(
        "2026-11-10T14:30:00Z", session10.path("calendarIntervals").get(0).path("open").asText());
    assertEquals(
        "2026-11-10T14:32:00Z", session10.path("calendarIntervals").get(0).path("close").asText());
    assertEquals(2, session10.path("expectedScheduledMinutes").asInt());
    assertEquals(2, session10.path("observedBars").asInt());
    assertEquals(0, session10.path("unlabeledBars").asInt());
    assertEquals(List.of("2026-11-09"), stringList(session10.path("vendorLabels")));
    assertEquals(List.of("2026-11-10"), stringList(session10.path("utcDates")));
    assertEquals("2026-11-10T14:30:00Z", session10.path("firstBarStart").asText());
    assertEquals("2026-11-10T14:31:00Z", session10.path("lastBarStart").asText());
    var session11 = sessions.get(1);
    assertEquals(3, session11.path("expectedScheduledMinutes").asInt());
    assertEquals(2, session11.path("observedBars").asInt());
    var session12 = sessions.get(2);
    assertEquals(1, session12.path("unlabeledBars").asInt());
    assertEquals(List.of(), stringList(session12.path("vendorLabels")));

    var discrepancies = envelope.path("discrepancies");
    assertEquals(2, discrepancies.size());
    var shortfall = discrepancies.get(0);
    assertEquals("OBSERVED_BARS_BELOW_SCHEDULED", shortfall.path("type").asText());
    assertEquals(CONTRACT_ID, shortfall.path("contractId").asText());
    assertEquals("2026-11-11", shortfall.path("calendarTradingDay").asText());
    assertEquals(3, shortfall.path("expectedScheduledMinutes").asInt());
    assertEquals(2, shortfall.path("observedBars").asInt());
    assertEquals(1, shortfall.path("missingMinutes").asInt());
    assertEquals("DEFERRED_TO_COVERAGE_CLASSIFICATION", shortfall.path("disposition").asText());
    assertFalse(shortfall.has("vendorLabel"));
    assertFalse(shortfall.has("firstBarStart"));
    assertTrue(isSorted(shortfall.propertyNames().stream().toList()));
    var mismatch = discrepancies.get(1);
    assertEquals("VENDOR_LABEL_MISMATCH", mismatch.path("type").asText());
    assertEquals("2026-11-10", mismatch.path("calendarTradingDay").asText());
    assertEquals("2026-11-09", mismatch.path("vendorLabel").asText());
    assertEquals(2, mismatch.path("bars").asInt());
    assertEquals("2026-11-10T14:30:00Z", mismatch.path("firstBarStart").asText());
    assertEquals("2026-11-10T14:31:00Z", mismatch.path("lastBarStart").asText());
    assertEquals("CALENDAR_AUTHORITATIVE", mismatch.path("disposition").asText());
    assertFalse(mismatch.has("expectedScheduledMinutes"));
    assertFalse(mismatch.has("utcDates"));
    assertEquals(List.of(), stringList(envelope.path("unresolved")));

    assertFalse(json.contains(PRICE_OPEN.toPlainString()));
    assertFalse(json.contains(PRICE_HIGH.toPlainString()));
    assertFalse(json.contains(PRICE_LOW.toPlainString()));
    assertFalse(json.contains(PRICE_CLOSE.toPlainString()));
    assertFalse(json.contains(Long.toString(VOLUME)));
    assertFalse(json.contains(DOLLAR_VOLUME.toPlainString()));
    assertFalse(json.contains(Long.toString(TRADE_COUNT)));
    assertFalse(json.contains("\"high\":"));
    assertFalse(json.contains("\"low\":"));
    assertFalse(json.contains("\"volume\":"));
    assertFalse(json.contains("\"dollarVolume\":"));
    assertFalse(json.contains("\"tradeCount\":"));
    assertFalse(json.contains("http://"));
    assertFalse(json.contains("https://"));
    assertFalse(json.contains("MASSIVE_API_KEY"));

    var outsidePlan = plan(List.of(sessionA));
    var unresolvedBars = new TreeMap<String, MinuteBar>();
    var unresolvedLabels = new TreeMap<String, LocalDate>();
    addBars(
        unresolvedBars,
        unresolvedLabels,
        Instant.parse("2026-11-10T16:00:00Z"),
        1,
        LocalDate.parse("2026-11-10"));
    addBars(unresolvedBars, unresolvedLabels, Instant.parse("2026-11-10T16:01:00Z"), 1, null);
    var blockedResult =
        LabelReconciliation.reconcile(outsidePlan, unresolvedBars, unresolvedLabels);
    assertTrue(blockedResult.blocked());
    var blockedRoot = root.resolve("blocked");
    Path blockedPath = DataQualityReport.write(blockedRoot, outsidePlan, id, blockedResult);
    assertEquals(
        blockedRoot
            .resolve("quality")
            .resolve(PLAN_ID)
            .resolve("dataset-synthetic")
            .resolve("data-quality.json"),
        blockedPath);
    JsonNode blocked = AcquisitionFiles.JSON.readTree(Files.readAllBytes(blockedPath));
    assertEquals("BLOCKED", blocked.path("status").asText());
    assertEquals(2, blocked.path("summary").path("unresolvedBars").asInt());
    assertEquals(0, blocked.path("summary").path("sessions").asInt());
    var unresolved = blocked.path("unresolved");
    assertEquals(2, unresolved.size());
    var labeled = unresolved.get(0);
    assertEquals("NO_CALENDAR_SESSION", labeled.path("reason").asText());
    assertEquals(CONTRACT_ID, labeled.path("contractId").asText());
    assertEquals("2026-11-10T16:00:00Z", labeled.path("barStart").asText());
    assertEquals("2026-11-10", labeled.path("vendorSessionEndDate").asText());
    var unlabeled = unresolved.get(1);
    assertEquals("NO_CALENDAR_SESSION", unlabeled.path("reason").asText());
    assertEquals("2026-11-10T16:01:00Z", unlabeled.path("barStart").asText());
    assertFalse(unlabeled.has("vendorSessionEndDate"));
  }

  private static AcquisitionPlan plan(List<OpenSession> sessions) {
    return plan(List.of(CANDIDATE), sessions, Map.of());
  }

  private static AcquisitionPlan plan(
      List<ContractCandidate> candidates,
      List<OpenSession> openSessions,
      Map<String, List<OpenSession>> productSessions) {
    var all = new ArrayList<OpenSession>(openSessions);
    productSessions.values().forEach(all::addAll);
    Instant windowStart =
        all.stream()
            .map(session -> session.range().startInclusive())
            .min(Comparator.naturalOrder())
            .orElseThrow();
    Instant windowEnd =
        all.stream()
            .map(session -> session.range().endExclusive())
            .max(Comparator.naturalOrder())
            .orElseThrow();
    var coverage = new PlannedRange(windowStart, windowEnd);
    return new AcquisitionPlan(
        PLAN_ID,
        AS_OF,
        windowStart,
        windowEnd,
        Duration.ZERO,
        coverage,
        coverage,
        candidates,
        "CME-MNQ-2026-12-21",
        DIGEST,
        30,
        "fp-quality",
        SOURCE,
        ACCOUNT,
        openSessions,
        5,
        productSessions,
        RIGHTS);
  }

  private static OpenSession session(String tradingDay, String open, String close) {
    return new OpenSession(
        LocalDate.parse(tradingDay), new PlannedRange(Instant.parse(open), Instant.parse(close)));
  }

  private static void addInterval(
      Map<String, MinuteBar> bars,
      Map<String, LocalDate> labels,
      OpenSession session,
      LocalDate label) {
    var range = session.range();
    int minutes =
        Math.toIntExact(Duration.between(range.startInclusive(), range.endExclusive()).toMinutes());
    addBars(bars, labels, range.startInclusive(), minutes, label);
  }

  private static void addBars(
      Map<String, MinuteBar> bars,
      Map<String, LocalDate> labels,
      Instant start,
      int count,
      LocalDate label) {
    for (int index = 0; index < count; index++) {
      Instant barStart = start.plusSeconds(60L * index);
      MinuteBar bar =
          new MinuteBar(
              CONTRACT_ID,
              Timeframe.MINUTE_1,
              barStart,
              barStart.plusSeconds(60),
              PRICE_OPEN,
              PRICE_HIGH,
              PRICE_LOW,
              PRICE_CLOSE,
              VOLUME,
              DOLLAR_VOLUME,
              TRADE_COUNT,
              1,
              1,
              1,
              0,
              Quality.COMPLETE,
              SOURCE);
      String key = CONTRACT_ID + "@" + barStart;
      bars.put(key, bar);
      if (label != null) labels.put(key, label);
    }
  }

  private static List<String> stringList(JsonNode node) {
    var values = new ArrayList<String>();
    for (JsonNode value : node) values.add(value.asText());
    return values;
  }

  private static List<String> fieldValues(JsonNode node, String field) {
    var values = new ArrayList<String>();
    for (JsonNode value : node) values.add(value.path(field).asText());
    return values;
  }

  private static boolean isSorted(List<String> values) {
    var sorted = new ArrayList<>(values);
    Collections.sort(sorted);
    return sorted.equals(values);
  }
}
