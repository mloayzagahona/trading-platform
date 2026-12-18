# M3 — Historical collection and resume: EARS technical specification

Status: Proposed. Depends on earlier milestones (except independent synthetic fixture setup). No implementation.

## Scope
Archive all pages, validate cursor, checkpoint and resume; incremental overlap.

## Requirements and acceptance

### MD-005 Pagination and response validation
When fetching an authorized contract range, the collector SHALL request 1-minute bars with stable ascending time order, page size at most 50000, follow validated continuation URLs to exhaustion and verify response status and returned range.

- MD-005-P: GIVEN two pages and last page without a cursor; WHEN fetching; THEN archive both and mark range exhausted
- MD-005-N: GIVEN a repeated cursor, off-host redirect, unexpected status or malformed page; WHEN fetched; THEN abort the range without committing completion

### MD-008 Crash-safe resumability
If acquisition is interrupted, the collector SHALL resume from the last durably committed page or restart the affected range with idempotent normalization; expired cursors SHALL trigger bounded requery.

- MD-008-P: GIVEN a crash after raw commit but before cursor checkpoint; WHEN resumed; THEN replay safely without duplicate canonical keys
- MD-008-N: GIVEN a cursor expired or checkpoint hash mismatches; WHEN resumed; THEN requery verified range or stop for repair; never skip it

### MD-025 Incremental refresh
When a subsequent update runs, the collector SHALL re-fetch a configurable overlapping eligible range, detect corrections, and publish a new verified generation without changing pinned snapshots.

- MD-025-P: GIVEN a rerun with an identical last session; WHEN refreshed; THEN no duplicate logical bars and no change in content hash
- MD-025-N: GIVEN corrected historical OHLC; WHEN refreshed; THEN record revision evidence, require approval and rebuild impacted aggregates

## Exit gate
All listed acceptance scenarios pass; store logs and hashes without provider payloads or secrets. Do not mark complete until evidence is reviewed. See master §9 for unresolved dependencies.
