package com.melg.trading.app.marketdata;

import com.melg.trading.app.marketdata.ResearchRunTrace.RightsScope;
import com.melg.trading.app.marketdata.ResearchRunTrace.RunIdentity;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class ResearchTraceAssembly {
  private ResearchTraceAssembly() {}

  static ResearchRunTrace assemble(
      ResearchReplayRunner.Request request,
      SnapshotMetadata metadata,
      ResearchReplayObservation observation) {
    return new ResearchRunTrace(
        identity(request, metadata),
        observation.events(),
        finalizedEmptyBuckets(metadata, request.range()));
  }

  private static RunIdentity identity(
      ResearchReplayRunner.Request request, SnapshotMetadata metadata) {
    List<SnapshotMetadata.CalendarInfo> calendars =
        metadata.calendars().stream()
            .sorted(Comparator.comparing(SnapshotMetadata.CalendarInfo::root))
            .toList();
    RightsScope rights =
        new RightsScope(
            metadata.rightsReference(),
            metadata.rightsSource(),
            metadata.rightsAccount(),
            metadata.rightsValidFrom(),
            metadata.rightsValidUntil());
    return new RunIdentity(
        request.range(),
        request.warmupFrom(),
        request.rules(),
        metadata.sourceIdentity(),
        rights,
        calendars,
        metadata.policyDigest(),
        ResearchReplayRunner.NUMERIC_POLICY);
  }

  private static List<SnapshotMetadata.BucketSummary> finalizedEmptyBuckets(
      SnapshotMetadata metadata, ReplayRange range) {
    List<SnapshotMetadata.BucketSummary> empty = new ArrayList<>();
    for (SnapshotMetadata.BucketSummary summary : metadata.definitions()) {
      if (!summary.hasCandle()
          && summary.actualEnd().isAfter(range.start())
          && !summary.actualEnd().isAfter(range.end())) {
        empty.add(summary);
      }
    }
    for (SnapshotMetadata.BucketSummary summary : metadata.m1Definitions()) {
      if (!summary.hasCandle()
          && summary.actualEnd().isAfter(range.start())
          && !summary.actualEnd().isAfter(range.end())) {
        empty.add(summary);
      }
    }
    empty.sort(
        Comparator.comparing((SnapshotMetadata.BucketSummary item) -> item.key().contractId())
            .thenComparingInt(item -> item.key().frame().ordinal())
            .thenComparing(item -> item.key().start()));
    return List.copyOf(empty);
  }
}
