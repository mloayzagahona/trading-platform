package com.melg.trading.marketdata.aggregation;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.strategy.TradingSessionCalendar.SessionWindow;
import com.melg.trading.marketdata.calendar.CalendarSession;
import java.util.List;
import java.util.Map;

/** Read-only projection of the P3 session bucket grid, not the D4 dataset bucket definitions. */
public final class SessionBarSchedule {
  private SessionBarSchedule() {}

  /** Returns complete M15, H1, and H4 windows for the supplied validated calendar sessions. */
  public static Map<Timeframe, List<SessionWindow>> completeIntraday(
      List<CalendarSession> sessions) {
    return Map.of(
        Timeframe.MINUTE_15,
            BucketGrid.forSessions(sessions, Timeframe.MINUTE_15).completeWindows(),
        Timeframe.HOUR_1, BucketGrid.forSessions(sessions, Timeframe.HOUR_1).completeWindows(),
        Timeframe.HOUR_4, BucketGrid.forSessions(sessions, Timeframe.HOUR_4).completeWindows());
  }
}
