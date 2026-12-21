package com.melg.trading.strategies;

import com.melg.trading.core.BarClosed;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.strategy.ExecutionReport;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.core.strategy.TtfmCapabilities;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class TtfmStrategyTestSupport {
  static final Instant BIAS_AVAILABLE = Instant.parse("2026-03-08T17:00:00Z");
  static final Instant SESSION_START = Instant.parse("2026-03-09T00:00:00Z");
  static final Instant SESSION_END = Instant.parse("2026-03-09T17:00:00Z");
  static final Instant WARM = Instant.parse("2026-03-09T00:01:00Z");
  static final Instant CISD_AVAILABLE = Instant.parse("2026-03-09T09:45:00Z");
  static final Instant DECISION = Instant.parse("2026-03-09T10:00:00Z");
  static final Instant EXPIRY = Instant.parse("2026-03-09T14:00:00Z");
  static final String BIAS_ID = "bias:long:2026-03-08T17:00:00Z";
  static final String WICK_ID = "wick:gen-1";
  static final String WICK_GEN = "gen-1";
  static final String CONTEXT_ID = "context:long:1";
  static final String CISD_ID = "cisd:long:2026-03-09T09:45:00Z";
  static final String ALIGNMENT_ID = "alignment:long:2026-03-09T10:00:00Z";

  private TtfmStrategyTestSupport() {}

  static TtfmStrategyInstance instance() {
    return instance(SESSION_END, DECISION);
  }

  static TtfmStrategyInstance instance(Instant sessionEnd, Instant decision) {
    return instance(TtfmProfileConfig.defaults(TtfmProfileConfig.PROFILE_ID), sessionEnd);
  }

  static TtfmStrategyInstance instance(TtfmProfileConfig config, Instant sessionEnd) {
    return new TtfmStrategyInstance(config, singleSessionCalendar(sessionEnd));
  }

  static TradingSessionCalendar singleSessionCalendar(Instant sessionEnd) {
    var window = new TradingSessionCalendar.SessionWindow(SESSION_START, sessionEnd);
    return new TradingSessionCalendar() {
      @Override
      public ZoneId zone() {
        return ZoneId.of("UTC");
      }

      @Override
      public Optional<SessionWindow> sessionFor(Instant instant) {
        return !instant.isBefore(window.start()) && instant.isBefore(window.end())
            ? Optional.of(window)
            : Optional.empty();
      }

      @Override
      public Optional<SessionWindow> nextSessionAfter(Instant instant) {
        return window.start().isAfter(instant) ? Optional.of(window) : Optional.empty();
      }
    };
  }

  static EvidenceResult bias(Instant watermark) {
    return new EvidenceResult(
        TtfmCapabilities.BIAS,
        watermark,
        BIAS_AVAILABLE,
        BIAS_ID,
        "DAILY_BIAS",
        "LONG",
        List.of(),
        null,
        null,
        SESSION_END,
        Map.of(
            "eq", "100.00",
            "range", "10.00",
            "targetSessionStart", SESSION_START.toString(),
            "targetSessionEnd", SESSION_END.toString(),
            "biasType", "C2"));
  }

  static EvidenceResult wick(Instant watermark) {
    return wick(watermark, DECISION);
  }

  static EvidenceResult wick(Instant watermark, Instant availableAt) {
    return new EvidenceResult(
        TtfmCapabilities.WICK,
        watermark,
        availableAt,
        WICK_ID,
        "WICK_CONFIRMATION",
        "LONG",
        List.of(),
        BIAS_ID,
        WICK_GEN,
        SESSION_END,
        Map.of("extreme", "98.00", "biasId", BIAS_ID));
  }

  static EvidenceResult context(Instant watermark) {
    return new EvidenceResult(
        TtfmCapabilities.CONTEXT,
        watermark,
        CISD_AVAILABLE,
        CONTEXT_ID,
        "PROTECTED_SWING",
        "LONG",
        List.of(),
        "pivot",
        null,
        SESSION_END,
        Map.of(
            "contextId", CONTEXT_ID,
            "contextType", "SWEEP",
            "protectedExtreme", "100.00"));
  }

  static EvidenceResult cisd(Instant watermark, String confirmationHigh, String protectedExtreme) {
    return cisd(watermark, "cisd:long:2026-03-09T09:45:00Z", confirmationHigh, protectedExtreme);
  }

  static EvidenceResult cisd(
      Instant watermark, String evidenceId, String confirmationHigh, String protectedExtreme) {
    var attrs = new LinkedHashMap<String, String>();
    attrs.put("level", "100.00");
    attrs.put("confirmationHigh", confirmationHigh);
    attrs.put("confirmationLow", "99.00");
    attrs.put("protectedExtreme", protectedExtreme);
    attrs.put("contextId", CONTEXT_ID);
    return new EvidenceResult(
        TtfmCapabilities.CISD,
        watermark,
        CISD_AVAILABLE,
        evidenceId,
        "M15_CISD",
        "LONG",
        List.of(),
        CONTEXT_ID,
        null,
        SESSION_END,
        attrs);
  }

  static EvidenceResult alignment(Instant watermark, String windowEnd) {
    return alignment(watermark, ALIGNMENT_ID, CISD_ID, windowEnd);
  }

  static EvidenceResult alignment(
      Instant watermark, String evidenceId, String cisdId, String windowEnd) {
    return new EvidenceResult(
        TtfmCapabilities.ALIGNMENT,
        watermark,
        DECISION,
        evidenceId,
        "H4_ALIGNMENT",
        "LONG",
        List.of(),
        cisdId,
        WICK_GEN,
        Instant.parse(windowEnd),
        Map.of(
            "windowEnd", windowEnd,
            "h4End", DECISION.toString(),
            "cisdId", cisdId,
            "contextId", CONTEXT_ID));
  }

  static EvidenceResult objective(Instant watermark, String price) {
    return new EvidenceResult(
        TtfmCapabilities.OBJECTIVE,
        watermark,
        BIAS_AVAILABLE,
        "objective:prev-high",
        "OBJECTIVE",
        "LONG",
        List.of(),
        null,
        null,
        SESSION_END,
        Map.of("price", price, "kind", "PREVIOUS_SESSION"));
  }

  static StrategyInput decisionInput(
      Instant watermark,
      String confirmationHigh,
      String protectedExtreme,
      String objectivePrice,
      String windowEnd) {
    return decisionInput(
        watermark,
        List.of(
            bias(watermark),
            wick(watermark),
            context(watermark),
            cisd(watermark, confirmationHigh, protectedExtreme),
            alignment(watermark, windowEnd),
            objective(watermark, objectivePrice)),
        List.of());
  }

  static ExecutionReport report(
      String reportId,
      String intentId,
      com.melg.trading.core.strategy.ExecutionReportType type,
      String price,
      String reason,
      Instant at) {
    return new ExecutionReport(
        reportId,
        intentId,
        "MNQ-SYNTHETIC",
        type,
        price == null ? null : new BigDecimal(price),
        "FULL_FILL".equals(type.name()) ? 1 : 0,
        reason,
        at);
  }

  static EvidenceResult biasWithId(
      Instant watermark, String id, Instant sessionStart, Instant sessionEnd) {
    return new EvidenceResult(
        TtfmCapabilities.BIAS,
        watermark,
        BIAS_AVAILABLE,
        id,
        "DAILY_BIAS",
        "LONG",
        List.of(),
        null,
        null,
        sessionEnd,
        Map.of(
            "eq", "100.00",
            "range", "10.00",
            "targetSessionStart", sessionStart.toString(),
            "targetSessionEnd", sessionEnd.toString(),
            "biasType", "C2"));
  }

  static EvidenceResult contextWithId(Instant watermark, String contextId) {
    return new EvidenceResult(
        TtfmCapabilities.CONTEXT,
        watermark,
        CISD_AVAILABLE,
        contextId,
        "PROTECTED_SWING",
        "LONG",
        List.of(),
        "pivot",
        null,
        SESSION_END,
        Map.of("contextId", contextId, "contextType", "SWEEP", "protectedExtreme", "100.00"));
  }

  static EvidenceResult cisdWithId(
      Instant watermark,
      String cisdId,
      String contextId,
      String confirmationHigh,
      String protectedExtreme) {
    return new EvidenceResult(
        TtfmCapabilities.CISD,
        watermark,
        CISD_AVAILABLE,
        cisdId,
        "M15_CISD",
        "LONG",
        List.of(),
        contextId,
        null,
        SESSION_END,
        Map.of(
            "level", "100.00",
            "confirmationHigh", confirmationHigh,
            "confirmationLow", "99.00",
            "protectedExtreme", protectedExtreme,
            "contextId", contextId));
  }

  static StrategyInput decisionInput(
      Instant watermark, List<EvidenceResult> evidence, List<ExecutionReport> reports) {
    return input(watermark, evidence, reports, "101.00");
  }

  static StrategyInput input(
      Instant watermark,
      List<EvidenceResult> evidence,
      List<ExecutionReport> reports,
      String m1High) {
    return input(watermark, evidence, reports, m1High, false);
  }

  static StrategyInput input(
      Instant watermark,
      List<EvidenceResult> evidence,
      List<ExecutionReport> reports,
      String m1High,
      boolean warmup) {
    var end = watermark;
    var start = watermark.minusSeconds(60);
    var m1 =
        new CandleBar(
            "MNQ-SYNTHETIC",
            Timeframe.MINUTE_1,
            start,
            end,
            end,
            0,
            new BigDecimal("101.00"),
            new BigDecimal(m1High),
            new BigDecimal("99.00"),
            new BigDecimal("101.00"),
            1,
            false);
    var snapshot = new MarketSnapshot(end, List.of(new BarClosed(m1)), end);
    return new StrategyInput(snapshot, List.of(), evidence, reports, warmup);
  }

  static StrategyInput biasOnlyInput(Instant watermark, EvidenceResult evidence) {
    return input(watermark, List.of(evidence), List.of(), "101.00");
  }

  static List<EvidenceResult> standardEvidence(Instant watermark) {
    return List.of(
        bias(watermark),
        wick(watermark),
        context(watermark),
        cisd(watermark, "101.50", "100.00"),
        alignment(watermark, EXPIRY.toString()),
        objective(watermark, "106.00"));
  }
}
