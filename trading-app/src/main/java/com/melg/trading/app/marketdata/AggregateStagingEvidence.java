package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import java.time.Instant;
import java.util.List;

/** Validates frozen M1 staging evidence and closed-through scope before preparation. */
final class AggregateStagingEvidence {
  private AggregateStagingEvidence() {}

  static void requireValidated(
      StagedDataset staged,
      ControlledM1StageSql.Evidence evidence,
      MarketDataMetadata metadata,
      CoverageAssessment coverage,
      List<MinuteBar> rows) {
    if (evidence.metadataCount() != 1
        || evidence.attestationCount() != 1
        || evidence.attestationRowCount() == null
        || evidence.attestationRowCount() != rows.size()
        || evidence.rowCount() != rows.size()
        || evidence.metadataLogicalDigest() == null
        || !evidence.metadataLogicalDigest().equals(evidence.attestationLogicalDigest())
        || !evidence.metadataLogicalDigest().equals(staged.digest())) {
      throw AggregatePreparationErrors.invalid("frozen M1 evidence mismatch");
    }
    CoverageAssessment attestationCoverage;
    try {
      attestationCoverage = AggregatePayloads.coverageFromJson(evidence.attestationCoverage());
    } catch (RuntimeException exception) {
      throw AggregatePreparationErrors.invalid("frozen M1 coverage is invalid");
    }
    if (!coverage.equals(attestationCoverage) || !coverage.equals(staged.coverage())) {
      throw AggregatePreparationErrors.invalid("frozen M1 coverage mismatch");
    }
    String recomputed =
        CanonicalM1.logicalDigest(rows, coverage, CanonicalM1.metadataDigest(metadata));
    if (!recomputed.equals(staged.digest())) {
      throw AggregatePreparationErrors.invalid("frozen M1 digest mismatch");
    }
  }

  static void requireClosedThrough(MarketDataMetadata metadata, Instant closedThrough) {
    Instant coverageEnd =
        metadata.windows().stream()
            .map(window -> window.end())
            .max(Instant::compareTo)
            .orElse(closedThrough);
    if (closedThrough.isBefore(coverageEnd) || closedThrough.isAfter(metadata.schedule().end())) {
      throw AggregatePreparationErrors.invalid("closed through is outside frozen generation scope");
    }
  }
}
