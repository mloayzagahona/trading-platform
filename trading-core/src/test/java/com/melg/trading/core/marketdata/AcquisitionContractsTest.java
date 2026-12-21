package com.melg.trading.core.marketdata;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.DiscoveryQuery;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class AcquisitionContractsTest {

  private static final Instant AS_OF = Instant.parse("2026-12-18T21:00:00Z");
  private static final Instant WINDOW_START = Instant.parse("2026-10-16T18:00:00Z");
  private static final Instant WINDOW_END = Instant.parse("2026-12-17T17:00:00Z");
  private static final Instant DEADLINE = Instant.parse("2026-12-19T00:00:00Z");
  private static final PlannedRange COVERAGE = new PlannedRange(WINDOW_START, WINDOW_END);

  @Test
  void validPlanAndRawPageConstruct() {
    AcquisitionPlan plan = plan("plan-1", WINDOW_START, WINDOW_END, Duration.ofHours(4));
    assertEquals("plan-1", plan.planId());
    assertEquals(WINDOW_START, plan.windowStart());
    assertEquals(WINDOW_END, plan.windowEnd());
    assertEquals(Duration.ofHours(4), plan.warmup());
    assertEquals(1, plan.candidates().size());

    RawPage page =
        new RawPage(RawPage.Status.OK, new byte[] {1, 2, 3}, "req-1", null, null, null, null);
    assertEquals(RawPage.Status.OK, page.status());
    assertArrayEquals(new byte[] {1, 2, 3}, page.body());
    assertNull(page.continuation());
  }

  @Test
  void planRejectsInvalidWindowsAndEmptyCandidates() {
    assertThrows(
        IllegalArgumentException.class,
        () -> plan("plan-1", WINDOW_START, WINDOW_START, Duration.ofHours(4)));
    assertThrows(
        IllegalArgumentException.class,
        () -> plan(" ", WINDOW_START, WINDOW_END, Duration.ofHours(4)));
    assertThrows(
        IllegalArgumentException.class,
        () -> plan("plan-1", WINDOW_END, WINDOW_END, Duration.ofSeconds(-1)));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new AcquisitionPlan(
                "plan-1",
                AS_OF,
                WINDOW_START,
                WINDOW_END,
                Duration.ofHours(4),
                COVERAGE,
                COVERAGE,
                List.of(),
                "2026.12-d1",
                "schedule-hash",
                9,
                "request-fingerprint",
                "synthetic",
                "acct-1",
                List.of(new OpenSession(LocalDate.parse("2026-03-20"), COVERAGE)),
                5,
                "rights-ref-1"));
  }

  @Test
  void planRejectsNullWarmupCoverageOrCandidates() {
    List<ContractCandidate> candidates = List.of(candidate());
    assertThrows(
        IllegalArgumentException.class, () -> planWith(null, COVERAGE, COVERAGE, candidates));
    assertThrows(
        IllegalArgumentException.class,
        () -> planWith(Duration.ofHours(4), null, COVERAGE, candidates));
    assertThrows(
        IllegalArgumentException.class,
        () -> planWith(Duration.ofHours(4), COVERAGE, null, candidates));
    assertThrows(
        IllegalArgumentException.class,
        () -> planWith(Duration.ofHours(4), COVERAGE, COVERAGE, null));
  }

  @Test
  void planAndRightsRejectBlankValues() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new AcquisitionPlan(
                "plan-1",
                AS_OF,
                WINDOW_START,
                WINDOW_END,
                Duration.ofHours(4),
                COVERAGE,
                COVERAGE,
                List.of(candidate()),
                "2026.12-d1",
                "schedule-hash",
                9,
                "request-fingerprint",
                "synthetic",
                "acct-1",
                List.of(new OpenSession(LocalDate.parse("2026-03-20"), COVERAGE)),
                5,
                " "));
    assertThrows(
        IllegalArgumentException.class, () -> new MarketDataMetadata.Rights(" ", "s", "a"));
    assertThrows(
        IllegalArgumentException.class, () -> new MarketDataMetadata.Rights("r", " ", "a"));
    assertThrows(
        IllegalArgumentException.class, () -> new MarketDataMetadata.Rights("r", "s", " "));
  }

  @Test
  void rawPageRejectsNullBody() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new RawPage(RawPage.Status.OK, null, "req-1", null, null, null, null));
  }

  @Test
  void rawPageDefendsItsBytes() {
    byte[] source = {1, 2, 3};
    RawPage page = new RawPage(RawPage.Status.OK, source, "req-1", null, null, null, null);
    source[0] = 9;
    assertEquals(1, page.body()[0]);
    page.body()[1] = 9;
    assertEquals(2, page.body()[1]);
  }

  @Test
  void queryRecordsRequireSourceDeadlineAndOrder() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new MinuteQuery("", "NQ", "NQZ6", WINDOW_START, WINDOW_END, null, DEADLINE));
    assertThrows(
        IllegalArgumentException.class,
        () -> new MinuteQuery("synthetic", "NQ", "NQZ6", WINDOW_END, WINDOW_START, null, DEADLINE));
    assertThrows(
        IllegalArgumentException.class,
        () -> new DiscoveryQuery("synthetic", List.of("NQ"), AS_OF, null));
  }

  @Test
  void exceptionCarriesAcceptedCategory() {
    AcquisitionException exception =
        new AcquisitionException(Category.MD_DEADLINE, "no more attempts");
    assertEquals("MD_DEADLINE: no more attempts", exception.getMessage());
    assertEquals(Category.MD_DEADLINE, exception.category());
  }

  private static AcquisitionPlan plan(
      String planId, Instant windowStart, Instant windowEnd, Duration warmup) {
    return new AcquisitionPlan(
        planId,
        AS_OF,
        windowStart,
        windowEnd,
        warmup,
        COVERAGE,
        COVERAGE,
        List.of(candidate()),
        "2026.12-d1",
        "schedule-hash",
        9,
        "request-fingerprint",
        "synthetic",
        "acct-1",
        List.of(new OpenSession(LocalDate.parse("2026-03-20"), COVERAGE)),
        5,
        "rights-ref-1");
  }

  private static AcquisitionPlan planWith(
      Duration warmup,
      PlannedRange requestedCoverage,
      PlannedRange actualCoverage,
      List<ContractCandidate> candidates) {
    return new AcquisitionPlan(
        "plan-1",
        AS_OF,
        WINDOW_START,
        WINDOW_END,
        warmup,
        requestedCoverage,
        actualCoverage,
        candidates,
        "2026.12-d1",
        "schedule-hash",
        9,
        "request-fingerprint",
        "synthetic",
        "acct-1",
        List.of(new OpenSession(LocalDate.parse("2026-03-20"), COVERAGE)),
        5,
        "rights-ref-1");
  }

  private static ContractCandidate candidate() {
    LocalDate expiry = LocalDate.parse("2026-03-20");
    return new ContractCandidate(
        "NQ", "CME", "NQ|CME|NQH6", "NQH6", expiry, new BigDecimal("0.25"), List.of(expiry));
  }
}
