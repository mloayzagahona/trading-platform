package com.melg.trading.marketdata.governance;

import com.melg.trading.core.marketdata.AccessScope;
import java.time.Instant;

/** Authorizes only requests backed by verified licensed rights and retention evidence. */
@FunctionalInterface
public interface LicensedAccessGate {
  void requireLicensed(AccessScope scope, Instant now);
}
