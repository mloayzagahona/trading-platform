package com.melg.trading.marketdata.acquisition;

public enum AcquisitionLifecycle {
  STAGED,
  DEADLINE,
  QUALITY_BLOCKED,
  AUTH_BLOCKED,
  FAILED,
  PENDING_REVIEW,
  /** An atomic published snapshot generation exists and is pointed at by its profile. */
  PUBLISHED
}
