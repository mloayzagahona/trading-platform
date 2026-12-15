package com.melg.trading.marketdata;

import java.util.Objects;

/**
 * Signals a required market-data input that cannot be read or fails validation. Carries exactly the
 * facts the CLI diagnostic needs: the file, the row where applicable, and the reason.
 */
public final class MarketDataInputException extends RuntimeException {
  private final String file;
  private final Integer row;

  public MarketDataInputException(String file, Integer row, String reason) {
    super(diagnostic(file, row, reason));
    this.file = Objects.requireNonNull(file, "file");
    this.row = row;
  }

  /** Returns the file this failure identifies. */
  public String file() {
    return file;
  }

  /** Returns the failing row, or null when the failure is not row-specific. */
  public Integer row() {
    return row;
  }

  /** Renders the single structured diagnostic: file, row where applicable, reason. */
  public String diagnostic() {
    return getMessage();
  }

  private static String diagnostic(String file, Integer row, String reason) {
    Objects.requireNonNull(reason, "reason");
    StringBuilder diagnostic = new StringBuilder("file=").append(file);
    if (row != null) {
      diagnostic.append(" row=").append(row);
    }
    return diagnostic.append(" reason=").append(reason).toString();
  }
}
