package com.melg.trading.marketdata.dataset;

import java.util.Objects;

/** Typed failure with a safe diagnostic category (e.g. {@code M1_INPUT_INVALID}). */
public final class M1Exception extends RuntimeException {
  public enum Code {
    M1_INPUT_INVALID,
    M1_KEY_CONFLICT,
    M1_COVERAGE_UNRESOLVED,
    M1_ARTIFACT_INVALID
  }

  private final Code code;

  public M1Exception(Code code, String reason) {
    super(code + ": " + reason);
    this.code = Objects.requireNonNull(code, "code");
  }

  public Code code() {
    return code;
  }
}
