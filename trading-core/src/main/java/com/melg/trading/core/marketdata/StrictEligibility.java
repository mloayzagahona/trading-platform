package com.melg.trading.core.marketdata;

import com.melg.trading.core.marketdata.BucketMapping.Key;
import java.util.Objects;

/** Derived roll-aware strict eligibility for one mapped bucket. */
public record StrictEligibility(
    Key bucket, String root, boolean eligible, String reason, String decisionReference) {
  public StrictEligibility {
    Objects.requireNonNull(bucket, "bucket");
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(reason, "reason");
  }
}
