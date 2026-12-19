package com.melg.trading.core.marketdata;

import java.time.Instant;

/**
 * One raw response page: exact body bytes plus independently validated page metadata. Bytes are
 * defensively copied in and out; {@code continuation} carries a validated shape before use and is
 * null when the range is exhausted.
 */
public record RawPage(
    int status,
    byte[] body,
    String requestIdentity,
    String ticker,
    Instant returnedStart,
    Instant returnedEnd,
    String continuation) {

  public RawPage {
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
