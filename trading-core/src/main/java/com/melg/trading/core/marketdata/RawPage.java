package com.melg.trading.core.marketdata;

import java.time.Instant;

/**
 * One raw response page: exact body bytes plus independently validated page metadata. Bytes are
 * defensively copied in and out; {@code continuation} carries a validated shape before use and is
 * null when the range is exhausted.
 */
public record RawPage(
    Status status,
    byte[] body,
    String requestIdentity,
    String ticker,
    Instant returnedStart,
    Instant returnedEnd,
    String continuation) {

  /** Domain outcome of a validated provider response; HTTP status stays inside the adapter. */
  public enum Status {
    OK,
    CURSOR_EXPIRED
  }

  public RawPage {
    if (status == null) {
      throw new IllegalArgumentException("status must not be null");
    }
    if (body == null) {
      throw new IllegalArgumentException("body must not be null");
    }
    body = body.clone();
  }

  @Override
  public byte[] body() {
    return body.clone();
  }
}
