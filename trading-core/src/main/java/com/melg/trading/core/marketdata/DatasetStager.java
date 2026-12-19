package com.melg.trading.core.marketdata;

import java.nio.file.Path;

/**
 * Port for staging a canonical M1 artifact into a generation-keyed hypertable and reconciling it
 * against committed state. Both methods re-verify the artifact (manifest hashes, schema version,
 * logical digest, coverage classification) before any database side effect. {@code id} is
 * caller-supplied and one immutable generation.
 */
public interface DatasetStager {
  /**
   * Stages the artifact for {@code id}. On a fresh stage the rows, frozen metadata/evidence, the
   * matching attestation and the {@code STAGED} generation commit atomically; on an existing
   * verified stage the same artifact returns the stage unchanged.
   */
  StagingResult stage(DatasetId id, Path artifact);

  /**
   * Compares the artifact with authoritative committed state for {@code id}: verified {@code
   * STAGED} on identity match, a retryable absence when nothing is committed, terminal {@code
   * QUARANTINED} on proven mismatch/orphan, or a safe unavailable failure without state change.
   */
  StagingResult reconcile(DatasetId id, Path artifact);
}
