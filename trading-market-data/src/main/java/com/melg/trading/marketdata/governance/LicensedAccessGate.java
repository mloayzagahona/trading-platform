package com.melg.trading.marketdata.governance;

import com.melg.trading.core.marketdata.AccessScope;
import java.time.Instant;

/**
 * Authorizes only requests whose input origin is verified and whose dataset access is not revoked.
 */
@FunctionalInterface
public interface LicensedAccessGate {
  void requireLicensed(AccessScope scope, Instant now);
}
