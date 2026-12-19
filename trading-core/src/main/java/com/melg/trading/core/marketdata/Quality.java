package com.melg.trading.core.marketdata;

/** Per-bar quality classification for canonical M1 bars. */
public enum Quality {
  COMPLETE,
  TRUNCATED,
  PARTIAL_RANGE,
  UNKNOWN_GAP,
  INVALID
}
