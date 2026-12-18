package com.melg.trading.marketdata.governance;

import com.melg.trading.core.marketdata.AccessScope;
import java.time.Instant;
import java.util.Optional;

/** Reads only entitlement metadata; callers must not open the protected source to locate it. */
@FunctionalInterface
public interface EntitlementLookup {
  Optional<EntitlementEvidence> find(AccessScope scope, Instant now);
}
