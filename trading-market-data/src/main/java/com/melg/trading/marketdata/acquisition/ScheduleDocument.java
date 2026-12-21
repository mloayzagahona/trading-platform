package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_SCHEDULE_UNKNOWN;
import static com.melg.trading.marketdata.acquisition.AcquisitionPlanner.array;
import static com.melg.trading.marketdata.acquisition.AcquisitionPlanner.text;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.TradingInterval;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;

/** Parsed canonical product schedule preserving each interval's explicit trading date. */
final class ScheduleDocument {
  record Schedule(String root, String version, String hash, List<CalendarSession> sessions) {
    List<PlannedRange> intervals() {
      var intervals = new ArrayList<PlannedRange>();
      for (CalendarSession session : sessions) {
        for (TradingInterval interval : session.intervals()) {
          intervals.add(new PlannedRange(interval.open(), interval.close()));
        }
      }
      return List.copyOf(intervals);
    }

    LocalDate tradingDateOpening(Instant open) {
      for (CalendarSession session : sessions) {
        for (TradingInterval interval : session.intervals()) {
          if (interval.open().equals(open)) return session.tradingDay();
        }
      }
      throw unknown("No dated session opens at frozen window start");
    }

    LocalDate tradingDateClosing(Instant close) {
      for (CalendarSession session : sessions) {
        for (TradingInterval interval : session.intervals()) {
          if (interval.close().equals(close)) return session.tradingDay();
        }
      }
      throw unknown("No dated session closes at frozen window end");
    }
  }

  record Window(PlannedRange range, LocalDate startTradingDate, LocalDate endTradingDate) {}

  private ScheduleDocument() {}

  static Schedule parse(String root, JsonNode response) {
    for (JsonNode product : array(response, "products", MD_SCHEDULE_UNKNOWN)) {
      if (!root.equals(text(product, "root", MD_SCHEDULE_UNKNOWN))) {
        continue;
      }
      var byDate = new TreeMap<LocalDate, List<TradingInterval>>();
      for (JsonNode session : array(product, "sessions", MD_SCHEDULE_UNKNOWN)) {
        try {
          if (!"OPEN".equals(text(session, "status", MD_SCHEDULE_UNKNOWN))) {
            throw unknown("Unknown session status");
          }
          LocalDate date = LocalDate.parse(text(session, "tradingDate", MD_SCHEDULE_UNKNOWN));
          byDate
              .computeIfAbsent(date, ignored -> new ArrayList<>())
              .add(
                  new TradingInterval(
                      Instant.parse(text(session, "start", MD_SCHEDULE_UNKNOWN)),
                      Instant.parse(text(session, "end", MD_SCHEDULE_UNKNOWN))));
        } catch (DateTimeException | IllegalArgumentException e) {
          throw unknown("Invalid session interval");
        }
      }
      var sessions = new ArrayList<CalendarSession>();
      try {
        for (Map.Entry<LocalDate, List<TradingInterval>> entry : byDate.entrySet()) {
          sessions.add(new CalendarSession(entry.getKey(), entry.getValue()));
        }
      } catch (IllegalArgumentException e) {
        throw unknown("Invalid session interval");
      }
      TradingDateBounds.span(
          sessions.stream()
              .flatMap(day -> day.intervals().stream())
              .map(interval -> new PlannedRange(interval.open(), interval.close()))
              .toList());
      return new Schedule(
          root,
          text(response, "version", MD_SCHEDULE_UNKNOWN),
          text(response, "hash", MD_SCHEDULE_UNKNOWN),
          List.copyOf(sessions));
    }
    throw unknown("Product schedule missing");
  }

  private static AcquisitionException unknown(String reason) {
    return new AcquisitionException(MD_SCHEDULE_UNKNOWN, reason);
  }
}
