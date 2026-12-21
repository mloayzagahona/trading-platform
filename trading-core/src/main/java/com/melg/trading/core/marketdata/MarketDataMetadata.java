package com.melg.trading.core.marketdata;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Frozen source identity, per-contract tick sizes, declared half-open windows, a versioned schedule
 * and affirmative closure/no-trade evidence for a canonical M1 artifact.
 */
public record MarketDataMetadata(
    String sourceIdentity,
    List<ContractTick> contracts,
    List<CoverageWindow> windows,
    ScheduleVersion schedule,
    List<NoTradeEvidence> noTradeEvidence,
    Map<String, String> manifestHashes,
    Rights rights) {

  public MarketDataMetadata {
    Objects.requireNonNull(sourceIdentity, "sourceIdentity");
    if (sourceIdentity.isBlank()) {
      throw new IllegalArgumentException("sourceIdentity must not be blank");
    }
    Objects.requireNonNull(schedule, "schedule");
    Objects.requireNonNull(rights, "rights");
    contracts =
        Collections.unmodifiableList(
            new ArrayList<>(Objects.requireNonNull(contracts, "contracts")));
    windows =
        Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(windows, "windows")));
    noTradeEvidence =
        Collections.unmodifiableList(
            new ArrayList<>(Objects.requireNonNull(noTradeEvidence, "noTradeEvidence")));
    manifestHashes =
        Collections.unmodifiableMap(
            new LinkedHashMap<>(Objects.requireNonNull(manifestHashes, "manifestHashes")));
  }

  /** Per-contract tick size for the canonical M1 layout. */
  public record ContractTick(
      String root, String venue, String ticker, String contractId, BigDecimal tickSize) {
    public ContractTick {
      Objects.requireNonNull(root, "root");
      Objects.requireNonNull(venue, "venue");
      Objects.requireNonNull(ticker, "ticker");
      Objects.requireNonNull(contractId, "contractId");
      Objects.requireNonNull(tickSize, "tickSize");
      if (tickSize.signum() <= 0) {
        throw new IllegalArgumentException("tickSize must be positive");
      }
    }
  }

  /** Declared half-open {@code [start, end)} UTC window for a contract. */
  public record CoverageWindow(String contractId, Instant start, Instant end) {
    public CoverageWindow {
      Objects.requireNonNull(contractId, "contractId");
      Objects.requireNonNull(start, "start");
      Objects.requireNonNull(end, "end");
      if (!start.isBefore(end)) {
        throw new IllegalArgumentException("window start must be before end");
      }
    }
  }

  /** Versioned trading schedule identity. */
  public record ScheduleVersion(String version, Instant start, Instant end) {
    public ScheduleVersion {
      Objects.requireNonNull(version, "version");
      Objects.requireNonNull(start, "start");
      Objects.requireNonNull(end, "end");
      if (!start.isBefore(end)) {
        throw new IllegalArgumentException("schedule start must be before end");
      }
    }
  }

  /** Rights identity recorded in dataset manifests. */
  public record Rights(String reference, String source, String account) {
    public Rights {
      Objects.requireNonNull(reference, "reference");
      Objects.requireNonNull(source, "source");
      Objects.requireNonNull(account, "account");
      if (reference.isBlank()) {
        throw new IllegalArgumentException("rights reference must not be blank");
      }
      if (source.isBlank()) {
        throw new IllegalArgumentException("rights source must not be blank");
      }
      if (account.isBlank()) {
        throw new IllegalArgumentException("rights account must not be blank");
      }
    }
  }

  /** Affirmative closure / no-trade evidence for a single declared minute. */
  public record NoTradeEvidence(String contractId, Instant minuteStart, Kind kind, String reason) {
    public enum Kind {
      NO_TRADE,
      SCHEDULED_CLOSURE
    }

    public NoTradeEvidence {
      Objects.requireNonNull(contractId, "contractId");
      Objects.requireNonNull(minuteStart, "minuteStart");
      Objects.requireNonNull(kind, "kind");
      Objects.requireNonNull(reason, "reason");
    }
  }
}
