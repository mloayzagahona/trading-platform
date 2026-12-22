package com.melg.trading.app.marketdata;

import com.melg.trading.backtesting.reporting.WarmupReportWriter;
import com.melg.trading.backtesting.warmup.WarmupReadiness;
import com.melg.trading.backtesting.warmup.WarmupRequest;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.backtesting.WarmupRequirement;
import com.melg.trading.core.backtesting.WarmupSession;
import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import com.melg.trading.marketdata.aggregation.SessionBarSchedule;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.strategies.TtfmProfileConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Offline TTFM warmup preflight for caller-validated history on the P3 session grid. */
public final class TpM1WarmupPreflight {
  private static final WarmupRequirement REQUIREMENT =
      TtfmProfileConfig.defaults(TtfmProfileConfig.PROFILE_ID).warmupRequirement();

  private TpM1WarmupPreflight() {}

  /**
   * Supplies authorized calendar bounds and validated history for one contract. Empty history
   * writes a calendar-only plan with {@code NOT_READY}.
   */
  public record Request(
      Path calendarFile,
      String calendarDigest,
      String contractId,
      LocalDate earliestAuthorizedDate,
      LocalDate requestedWarmupStart,
      LocalDate requestedEvaluationStart,
      List<CandleBar> history,
      Path outputDirectory) {
    public Request {
      Objects.requireNonNull(calendarFile, "calendarFile");
      Objects.requireNonNull(outputDirectory, "outputDirectory");
      calendarDigest =
          Objects.requireNonNull(calendarDigest, "calendarDigest").strip().toLowerCase(Locale.ROOT);
      if (!calendarDigest.matches("[0-9a-f]{64}")) {
        throw new IllegalArgumentException("calendarDigest must be a SHA-256 digest");
      }
      contractId = Objects.requireNonNull(contractId, "contractId").strip();
      if (contractId.isEmpty()) {
        throw new IllegalArgumentException("contractId must not be blank");
      }
      Objects.requireNonNull(earliestAuthorizedDate, "earliestAuthorizedDate");
      if (!Objects.requireNonNull(requestedWarmupStart, "requestedWarmupStart")
          .isBefore(Objects.requireNonNull(requestedEvaluationStart, "requestedEvaluationStart"))) {
        throw new IllegalArgumentException(
            "requestedWarmupStart must precede requestedEvaluationStart");
      }
      history = List.copyOf(history);
    }
  }

  /** Resolves the first evaluation trading session and writes the readiness log without replay. */
  public static Path write(Request request) throws IOException {
    var calendar = CalendarLoader.loadPinned(request.calendarFile(), request.calendarDigest());
    LocalDate evaluationDate =
        calendar.sessions().stream()
            .map(CalendarSession::tradingDay)
            .filter(day -> !day.isBefore(request.requestedEvaluationStart()))
            .min(Comparator.naturalOrder())
            .orElseThrow(() ->
                new IllegalArgumentException(
                    "Pinned calendar has no session on or after "
                        + request.requestedEvaluationStart()));
    if (request.earliestAuthorizedDate().isAfter(evaluationDate)) {
      throw new IllegalArgumentException(
          "earliestAuthorizedDate must not follow the evaluation session");
    }
    List<CalendarSession> offered =
        calendar.sessions().stream()
            .filter(session ->
                !session.tradingDay().isBefore(request.earliestAuthorizedDate())
                    && !session.tradingDay().isAfter(evaluationDate))
            .toList();
    var readinessRequest =
        new WarmupRequest(
            request.contractId(),
            calendar.version(),
            request.calendarDigest(),
            request.requestedWarmupStart(),
            evaluationDate,
            REQUIREMENT,
            offered.stream().map(TpM1WarmupPreflight::warmupSession).toList(),
            SessionBarSchedule.completeIntraday(offered),
            request.history());
    return WarmupReportWriter.write(
        request.outputDirectory(), new WarmupReadiness().evaluate(readinessRequest));
  }

  private static WarmupSession warmupSession(CalendarSession session) {
    return new WarmupSession(
        session.tradingDay(),
        session.intervals().stream()
            .map(interval -> new SessionWindow(interval.open(), interval.close()))
            .toList());
  }
}
