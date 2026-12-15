package com.melg.trading.core;

import java.time.Instant;

/**
 * Versioned exchange calendar backing replay: it distinguishes scheduled active trading from
 * scheduled closures so replay can tell expected bars apart from gaps.
 */
public interface ExchangeCalendar {
  /** Returns the calendar identifier. */
  String id();

  /** Returns the calendar revision recorded in run provenance. */
  String version();

  /** Returns true when this calendar schedules active trading at the given minute. */
  boolean isTradingMinute(Instant minute);
}
