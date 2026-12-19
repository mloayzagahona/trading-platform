package com.melg.trading.core.marketdata;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Frozen causal roll policy with approved eligible outright candidates and cutoffs. */
public record RollPolicy(
    String version, String digest, int warmupSessions, List<Candidate> candidates) {
  public enum CutoffKind {
    FIRST_NOTICE_OR_DELIVERY,
    OTHER_APPROVED
  }

  public record Candidate(
      String root,
      String contractId,
      LocalDate expiry,
      PlannedRange listing,
      Instant approvedCutoff,
      String cutoffReference,
      CutoffKind cutoffKind) {
    public Candidate {
      Objects.requireNonNull(root, "root");
      Objects.requireNonNull(contractId, "contractId");
      Objects.requireNonNull(expiry, "expiry");
      Objects.requireNonNull(listing, "listing");
    }
  }

  public RollPolicy {
    Objects.requireNonNull(version, "version");
    Objects.requireNonNull(digest, "digest");
    candidates = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
  }
}
