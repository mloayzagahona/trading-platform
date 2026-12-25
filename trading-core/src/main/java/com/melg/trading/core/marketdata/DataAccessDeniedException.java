package com.melg.trading.core.marketdata;

/** Denial safe to display without leaking request or evidence contents. */
public final class DataAccessDeniedException extends RuntimeException {
  public enum Reason {
    INVALID_REQUEST("request scope is incomplete or ambiguous"),
    UNVERIFIED_ORIGIN("input origin could not be verified"),
    UNCOVERED_SCOPE("the available evidence does not cover the requested scope"),
    REVOKED("dataset access is suspended"),
    NOT_EFFECTIVE("dataset revocation is not yet effective");

    private final String description;

    Reason(String description) {
      this.description = description;
    }
  }

  public DataAccessDeniedException(Reason reason) {
    super("DATA_ACCESS_DENIED: " + reason.description);
  }
}
