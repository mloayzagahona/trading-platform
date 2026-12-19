package com.melg.trading.core.marketdata;

import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Immutable pinned snapshot metadata: identities, evidence, summaries, rolls, and eligibility. */
public record SnapshotMetadata(
    String profileId,
    DatasetId datasetId,
    String sourceIdentity,
    String scheduleVersion,
    String scheduleHash,
    String rightsReference,
    String rightsSource,
    String rightsAccount,
    Instant rightsValidFrom,
    Instant rightsValidUntil,
    String contentDigest,
    String lineageKind,
    String planId,
    String planFingerprint,
    String archiveManifestDigest,
    String receiptId,
    String receiptDigest,
    String previousPlanId,
    String previousDatasetId,
    String previousLogicalDigest,
    String revisionId,
    String revisionDigest,
    String approvalStatus,
    String calendarIdentity,
    String calendarDigest,
    String mappingDigest,
    String parityDigest,
    String policyDigest,
    String rollAttestationDigest,
    String eligibilityDigest,
    String m1LogicalDigest,
    CoverageAssessment m1Coverage,
    List<ContractTick> contracts,
    List<CalendarInfo> calendars,
    List<BucketSummary> definitions,
    List<BucketSummary> m1Definitions,
    List<RollDecision> rollDecisions,
    List<StrictEligibility> eligibilityProjection) {
  public record CalendarInfo(String root, String version, String digest, String zone) {
    public CalendarInfo {
      Objects.requireNonNull(root, "root");
      Objects.requireNonNull(version, "version");
      Objects.requireNonNull(digest, "digest");
      Objects.requireNonNull(zone, "zone");
    }
  }

  public record BucketSummary(
      Key key,
      String root,
      Instant scheduledStart,
      Instant scheduledEnd,
      Instant actualEnd,
      LocalDate tradingDate,
      LocalDate weekMonday,
      boolean partialRange,
      boolean truncated,
      boolean hasCandle,
      CoverageAssessment coverage,
      Quality quality) {
    public BucketSummary {
      Objects.requireNonNull(key, "key");
      Objects.requireNonNull(root, "root");
      Objects.requireNonNull(scheduledStart, "scheduledStart");
      Objects.requireNonNull(scheduledEnd, "scheduledEnd");
      Objects.requireNonNull(actualEnd, "actualEnd");
      Objects.requireNonNull(tradingDate, "tradingDate");
      Objects.requireNonNull(weekMonday, "weekMonday");
      Objects.requireNonNull(coverage, "coverage");
      Objects.requireNonNull(quality, "quality");
    }
  }

  public SnapshotMetadata {
    Objects.requireNonNull(profileId, "profileId");
    Objects.requireNonNull(datasetId, "datasetId");
    contracts = List.copyOf(Objects.requireNonNull(contracts, "contracts"));
    calendars = List.copyOf(Objects.requireNonNull(calendars, "calendars"));
    definitions = List.copyOf(Objects.requireNonNull(definitions, "definitions"));
    m1Definitions = List.copyOf(Objects.requireNonNull(m1Definitions, "m1Definitions"));
    rollDecisions = List.copyOf(Objects.requireNonNull(rollDecisions, "rollDecisions"));
    eligibilityProjection =
        List.copyOf(Objects.requireNonNull(eligibilityProjection, "eligibilityProjection"));
  }
}
