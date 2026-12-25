package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.StrictEligibility;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Builds the common metadata contract for a verified CSV generation. */
final class CsvSnapshotMetadata {
  private CsvSnapshotMetadata() {}

  static SnapshotMetadata build(
      String profileId,
      DatasetId id,
      CanonicalCsvSnapshotRepository.Inputs inputs,
      CsvSnapshotManifest manifest,
      List<ReducedBucket> aggregates,
      List<ReducedBucket> m1,
      List<RollDecision> decisions,
      List<StrictEligibility> aggregateEligibility,
      CoverageAssessment m1Coverage) {
    List<SnapshotMetadata.CalendarInfo> calendars =
        inputs.calendars().stream()
            .map(calendar ->
                new SnapshotMetadata.CalendarInfo(
                    calendar.root(),
                    calendar.version(),
                    calendar.digest(),
                    calendar.zone().getId()))
            .toList();
    String calendarIdentity =
        inputs.calendars().stream()
            .sorted(Comparator.comparing(calendar -> calendar.root()))
            .map(calendar ->
                calendar.root()
                    + "|"
                    + calendar.version()
                    + "|"
                    + calendar.digest()
                    + "|"
                    + calendar.zone().getId())
            .reduce((left, right) -> left + "\n" + right)
            .orElse("");
    String calendarDigest =
        CsvSnapshotManifest.digest(calendarIdentity.getBytes(StandardCharsets.UTF_8));
    return new SnapshotMetadata(
        profileId,
        id,
        inputs.marketData().sourceIdentity(),
        inputs.marketData().schedule().version(),
        inputs.marketData().manifestHashes().get("schedule"),
        inputs.rights().reference(),
        inputs.rights().source(),
        inputs.rights().account(),
        // Rights validity windows were retired platform-wide (maintainer ruling 2026-12-24,
        // V009); the components stay as nullable capture-side provenance per S10.
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        calendarIdentity,
        calendarDigest,
        null,
        null,
        inputs.policy().digest(),
        null,
        null,
        manifest.m1LogicalDigest(),
        m1Coverage,
        inputs.marketData().contracts(),
        calendars,
        summaries(aggregates),
        summaries(m1),
        List.copyOf(decisions),
        List.copyOf(aggregateEligibility));
  }

  private static List<SnapshotMetadata.BucketSummary> summaries(List<ReducedBucket> buckets) {
    List<SnapshotMetadata.BucketSummary> out = new ArrayList<>();
    for (ReducedBucket bucket : buckets) {
      var definition = bucket.definition();
      out.add(
          new SnapshotMetadata.BucketSummary(
              definition.key(),
              definition.root(),
              definition.scheduledStart(),
              definition.scheduledEnd(),
              definition.actualEnd(),
              definition.tradingDate(),
              definition.weekMonday(),
              definition.partialRange(),
              definition.truncated(),
              bucket.bar().isPresent(),
              bucket.coverage(),
              bucket.quality()));
    }
    return out;
  }
}
