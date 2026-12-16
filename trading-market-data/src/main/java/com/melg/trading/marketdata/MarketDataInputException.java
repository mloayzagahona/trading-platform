package com.melg.trading.marketdata;

import java.util.Objects;

/**
 * Signals a required market-data input that cannot be read or fails validation. Carries the
 * applicable file or configuration property, optional row, and reason for the CLI diagnostic.
 */
public final class MarketDataInputException extends RuntimeException {
  private final String file;
  private final Integer row;
  private final String property;

  public MarketDataInputException(String file, Integer row, String reason) {
    this(file, row, null, reason);
  }

  private MarketDataInputException(String file, Integer row, String property, String reason) {
    super(diagnostic(file, row, property, reason));
    this.file = file;
    this.row = row;
    this.property = property;
  }

  /** Creates a structured diagnostic for an invalid configuration property. */
  public static MarketDataInputException forProperty(String property, String reason) {
    return new MarketDataInputException(null, null, property, reason);
  }

  /** Returns the file this failure identifies, or {@code null} for a configuration failure. */
  public String file() {
    return file;
  }

  /** Returns the failing row, or null when the failure is not row-specific. */
  public Integer row() {
    return row;
  }

  /** Returns the invalid configuration property, or {@code null} for file failures. */
  public String property() {
    return property;
  }

  /** Renders the single structured diagnostic: file, row where applicable, reason. */
  public String diagnostic() {
    return getMessage();
  }

  private static String diagnostic(String file, Integer row, String property, String reason) {
    Objects.requireNonNull(reason, "reason");
    StringBuilder diagnostic = new StringBuilder();
    if (file != null) {
      diagnostic.append("file=").append(file);
    }
    if (property != null) {
      if (!diagnostic.isEmpty()) {
        diagnostic.append(' ');
      }
      diagnostic.append("property=").append(property);
    }
    if (row != null) {
      if (!diagnostic.isEmpty()) {
        diagnostic.append(' ');
      }
      diagnostic.append(" row=").append(row);
    }
    if (!diagnostic.isEmpty()) {
      diagnostic.append(' ');
    }
    return diagnostic.append("reason=").append(reason).toString();
  }
}
