package com.melg.trading.backtesting;

/** Failure of a P4 backtest run with a single diagnostic message and optional cause. */
public final class BacktestingException extends RuntimeException {
  public BacktestingException(String message, Throwable cause) {
    super(message, cause);
  }

  public BacktestingException(String message) {
    super(message);
  }
}
