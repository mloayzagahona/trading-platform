package com.melg.trading.core.marketdata;

import java.time.Instant;

/**
 * One response page: archival body bytes plus independently validated page metadata. Bytes are
 * defensively copied in and out; {@code continuation} carries a validated shape before use and is
 * null when the range is exhausted. {@code originalResponseDigest} is the SHA-256 digest of the
 * wire bytes before sanitization rewrote the body, present only when {@code archiveFormat} is
 * {@code REDACTED_JSON_V1} so lineage can attest the untampered original without retaining it.
 */
public record RawPage(
    Status status,
    byte[] body,
    String requestIdentity,
    String ticker,
    Instant returnedStart,
    Instant returnedEnd,
    String continuation,
    ArchiveFormat archiveFormat,
    String originalResponseDigest) {

  public enum ArchiveFormat {
    EXACT,
    REDACTED_JSON_V1
  }

  public RawPage(
      Status status,
      byte[] body,
      String requestIdentity,
      String ticker,
      Instant returnedStart,
      Instant returnedEnd,
      String continuation,
      ArchiveFormat archiveFormat) {
    this(
        status,
        body,
        requestIdentity,
        ticker,
        returnedStart,
        returnedEnd,
        continuation,
        archiveFormat,
        null);
  }

  public RawPage(
      Status status,
      byte[] body,
      String requestIdentity,
      String ticker,
      Instant returnedStart,
      Instant returnedEnd,
      String continuation) {
    this(
        status,
        body,
        requestIdentity,
        ticker,
        returnedStart,
        returnedEnd,
        continuation,
        ArchiveFormat.EXACT);
  }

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
    java.util.Objects.requireNonNull(archiveFormat, "archiveFormat");
    body = body.clone();
  }

  @Override
  public byte[] body() {
    return body.clone();
  }
}
