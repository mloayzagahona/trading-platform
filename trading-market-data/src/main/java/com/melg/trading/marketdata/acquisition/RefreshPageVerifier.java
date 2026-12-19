package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.marketdata.acquisition.AcquisitionFiles.JSON;

import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint.RangeProgress;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.RangeStatus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Verifies refresh fetch page chains and frozen candidate ranges. */
final class RefreshPageVerifier {
  private RefreshPageVerifier() {}

  static String verify(
      Path acquisitionRoot,
      AcquisitionPlan plan,
      String refreshFingerprint,
      String refreshId,
      Checkpoint checkpoint)
      throws IOException {
    if (checkpoint.ranges().isEmpty()) {
      throw LineageFiles.invalid("refresh checkpoint has no durable ranges");
    }
    Map<String, ContractCandidate> candidates = new HashMap<>();
    for (ContractCandidate candidate : plan.candidates()) {
      candidates.put(candidate.contractId(), candidate);
    }
    RawPageArchive archive = new RawPageArchive(acquisitionRoot);
    StringBuilder manifest = new StringBuilder();
    manifest.append("d4-archive/v1\n").append(refreshId).append('\n').append(refreshFingerprint);
    List<Map.Entry<String, RangeProgress>> ranges =
        checkpoint.ranges().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
    for (Map.Entry<String, RangeProgress> entry : ranges) {
      RangeProgress range = entry.getValue();
      if (range.status() != RangeStatus.COMPLETE || range.nextPageOrdinal() <= 0) {
        throw LineageFiles.invalid("refresh checkpoint range is incomplete");
      }
      String rangeKey = entry.getKey();
      String contractId = rangeKey.replaceFirst("-r\\d+$", "");
      ContractCandidate candidate = candidates.get(contractId);
      if (candidate == null) {
        throw LineageFiles.invalid("refresh range does not match a frozen candidate");
      }
      String previousCursor = null;
      String lastDigest = null;
      for (int ordinal = 0; ordinal < range.nextPageOrdinal(); ordinal++) {
        String pageId =
            rangeKey
                + (range.requeryEpoch() == 0 ? "" : "-q" + range.requeryEpoch())
                + "-"
                + ordinal;
        RawPageArchive.Provenance provenance =
            archive
                .provenance(refreshFingerprint, pageId)
                .orElseThrow(() -> LineageFiles.invalid("missing refresh page provenance"));
        if (!provenance.planId().equals(refreshId)
            || !provenance.requestFingerprint().equals(refreshFingerprint)
            || !provenance.pageId().equals(pageId)
            || provenance.requestIdentity() == null
            || provenance.requestIdentity().isBlank()) {
          throw LineageFiles.invalid("refresh page provenance does not match the fetch checkpoint");
        }
        byte[] bytes = archive.loadVerified(provenance.responseDigest());
        var json = JSON.readTree(bytes);
        Instant pageStart = Instant.parse(json.path("start").asText(""));
        Instant pageEnd = Instant.parse(json.path("end").asText(""));
        MinuteQuery query =
            new MinuteQuery(
                plan.source(),
                candidate.contractId(),
                candidate.ticker(),
                pageStart,
                pageEnd,
                previousCursor,
                plan.asOf().plusSeconds(86_400));
        if (!query.requestIdentity().equals(provenance.requestIdentity())) {
          throw LineageFiles.invalid(
              "refresh page request identity does not match the cursor chain");
        }
        MinutePages.Page page = MinutePages.parse(bytes, query, candidate);
        if (previousCursor != null && previousCursor.equals(page.cursor())) {
          throw LineageFiles.invalid("refresh page cursor does not advance");
        }
        boolean lastPage = ordinal == range.nextPageOrdinal() - 1;
        if (lastPage && !Objects.equals(page.cursor(), range.cursor())) {
          throw LineageFiles.invalid(
              "refresh checkpoint final cursor does not match the page chain");
        }
        if (!lastPage && page.cursor() == null) {
          throw LineageFiles.invalid("refresh checkpoint ends before its final page");
        }
        previousCursor = page.cursor();
        lastDigest = provenance.responseDigest();
        manifest.append('\n').append(pageId).append('|').append(lastDigest);
      }
      if (!Objects.equals(lastDigest, range.lastDurablePageDigest())) {
        throw LineageFiles.invalid("refresh checkpoint does not match archived page digests");
      }
    }
    return AcquisitionFiles.digest(manifest.toString().getBytes(StandardCharsets.UTF_8));
  }
}
