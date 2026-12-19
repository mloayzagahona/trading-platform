package com.melg.trading.app;

import org.flywaydb.core.api.logging.Log;
import org.flywaydb.core.api.logging.LogCreator;

/** Flyway loads its logging adapter by class name; the caller emits sanitized diagnostics. */
public final class SanitizedReadinessLog implements LogCreator, Log {
  @Override
  public Log createLogger(Class<?> owner) {
    return this;
  }

  @Override
  public void debug(String message) {}

  @Override
  public void info(String message) {}

  @Override
  public void warn(String message) {}

  @Override
  public void error(String message) {}

  @Override
  public void error(String message, Exception exception) {}

  @Override
  public void notice(String message) {}
}
