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
    Rights rights,
    GapFill gapFill) {

  public MarketDataMetadata(
      String sourceIdentity,
      List<ContractTick> contracts,
      List<CoverageWindow> windows,
      ScheduleVersion schedule,
      List<NoTradeEvidence> noTradeEvidence,
      Map<String, String> manifestHashes,
      Rights rights) {
    this(
        sourceIdentity,
        contracts,
        windows,
        schedule,
        noTradeEvidence,
        manifestHashes,
        rights,
        null);
  }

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

  /** Returns a copy with explicit gap-fill lineage attached. */
  public MarketDataMetadata withGapFill(GapFill gapFill) {
    return new MarketDataMetadata(
        sourceIdentity,
        contracts,
        windows,
        schedule,
        noTradeEvidence,
        manifestHashes,
        rights,
        gapFill);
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

  /** Explicit POC gap-fill lineage kept separate from the primary source rights. */
  public record GapFill(
      String usage,
      String provider,
      String dataset,
      String schema,
      String symbol,
      String instrumentId,
      String snapshotMetadataSha256,
      String barsCsvSha256,
      int barsCsvRowCount,
      Map<String, String> rawFileSha256,
      List<CoveredRange> coveredRanges,
      int filledBarCount,
      String originalRole,
      String rightsLabel) {
    public record CoveredRange(Instant start, Instant end) {
      public CoveredRange {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (!start.isBefore(end)) {
          throw new IllegalArgumentException("covered range start must be before end");
        }
        if (Math.floorMod(start.getEpochSecond(), 60) != 0
            || Math.floorMod(end.getEpochSecond(), 60) != 0
            || start.getNano() != 0
            || end.getNano() != 0) {
          throw new IllegalArgumentException("covered range bounds must align to minutes");
        }
      }
    }

    public GapFill {
      requireText(usage, "usage");
      requireText(provider, "provider");
      requireText(dataset, "dataset");
      requireText(schema, "schema");
      requireText(symbol, "symbol");
      requireText(instrumentId, "instrumentId");
      requireDigest(snapshotMetadataSha256, "snapshotMetadataSha256");
      requireDigest(barsCsvSha256, "barsCsvSha256");
      if (barsCsvRowCount < 0 || filledBarCount <= 0 || filledBarCount > barsCsvRowCount) {
        throw new IllegalArgumentException("invalid gap-fill bar counts");
      }
      rawFileSha256 =
          Collections.unmodifiableMap(
              new LinkedHashMap<>(Objects.requireNonNull(rawFileSha256, "rawFileSha256")));
      rawFileSha256.forEach((path, digest) -> {
        requireText(path, "raw file path");
        requireDigest(digest, "raw file digest");
      });
      coveredRanges = List.copyOf(Objects.requireNonNull(coveredRanges, "coveredRanges"));
      if (coveredRanges.isEmpty()) {
        throw new IllegalArgumentException("coveredRanges must not be empty");
      }
      requireText(originalRole, "originalRole");
      requireText(rightsLabel, "rightsLabel");
    }

    private static void requireText(String value, String name) {
      Objects.requireNonNull(value, name);
      if (value.isBlank()) {
        throw new IllegalArgumentException(name + " must not be blank");
      }
    }

    private static void requireDigest(String value, String name) {
      Objects.requireNonNull(value, name);
      if (!value.matches("[0-9a-f]{64}")) {
        throw new IllegalArgumentException(name + " must be a lowercase SHA-256 digest");
      }
    }
  }

  /** Affirmative closure / no-trade evidence for a single declared minute. */
  public record NoTradeEvidence(String contractId, Instant minuteStart, Kind kind, String reason) {
    public enum Kind {
      NO_TRADE,
      SCHEDULED_CLOSURE,
      DOCUMENTED_HALT
    }

    public NoTradeEvidence {
      Objects.requireNonNull(contractId, "contractId");
      Objects.requireNonNull(minuteStart, "minuteStart");
      Objects.requireNonNull(kind, "kind");
      Objects.requireNonNull(reason, "reason");
    }
  }
}
