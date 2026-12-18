# Historical acquisition

## ADDED Requirements

### Requirement: MD-001 Scope and window
The collector SHALL freeze a UTC half-open interval spanning at least two calendar months ending at the latest fully eligible common session close (Basic recency plus safety lag), for NQ, ES, YM and GC.

#### Scenario: MD-001-P
- **GIVEN** a frozen eligible end and four products
- **WHEN** planning a cold run
- **THEN** all four have the same requested two-month interval plus configured warmup

#### Scenario: MD-001-N
- **GIVEN** a request within the recency embargo
- **WHEN** planning
- **THEN** reject it or explicitly move the end and record the actual interval

### Requirement: MD-003 Shared request budget
The collector SHALL pace every futures HTTP attempt at least 15 seconds apart globally, including discovery, schedules, pages and retries; no more than four attempts in any rolling 60-second window.

#### Scenario: MD-003-P
- **GIVEN** concurrent logical jobs
- **WHEN** 8 attempts are scheduled
- **THEN** starts are globally paced and never exceed four in any rolling half-open 60-second window

#### Scenario: MD-003-N
- **GIVEN** a fifth attempt inside the window or another writer
- **WHEN** requested
- **THEN** wait or reject the second process without issuing the request

### Requirement: MD-004 Contract discovery
When building a download plan, the collector SHALL resolve dated outright contracts and effective metadata for each root, enumerate coverage across the interval, exclude spreads and retain expiry and tick size; unresolved coverage SHALL block publication.

#### Scenario: MD-004-P
- **GIVEN** December and March equity contracts plus a spread
- **WHEN** resolving the window
- **THEN** both required outrights and their trade dates are represented

#### Scenario: MD-004-N
- **GIVEN** missing expiry or unrecognized contract identity
- **WHEN** validating discovery
- **THEN** fail the plan instead of guessing ticker or maturity

### Requirement: MD-005 Pagination and response validation
When fetching an authorized contract range, the collector SHALL request 1-minute bars with stable ascending time order, page size at most 50000, follow validated continuation URLs to exhaustion and verify response status and returned range.

#### Scenario: MD-005-P
- **GIVEN** two pages and last page without a cursor
- **WHEN** fetching
- **THEN** archive both and mark range exhausted

#### Scenario: MD-005-N
- **GIVEN** a repeated cursor, off-host redirect, unexpected status or malformed page
- **WHEN** fetched
- **THEN** abort the range without committing completion

### Requirement: MD-006 Retry and bounded execution
If a transient failure occurs, the collector SHALL honor Retry-After or bounded backoff with jitter, re-acquire the global permit, and checkpoint on deadline; entitlement or authentication errors SHALL stop without paid fallback.

#### Scenario: MD-006-P
- **GIVEN** 429 with Retry-After 70 seconds
- **WHEN** retrying
- **THEN** wait at least 70 seconds and obey the shared limiter

#### Scenario: MD-006-N
- **GIVEN** 403 or exhausted retry budget
- **WHEN** error occurs
- **THEN** persist incomplete state and exit nonzero

### Requirement: MD-025 Incremental refresh
When a subsequent update runs, the collector SHALL re-fetch a configurable overlapping eligible range, detect corrections, and publish a new verified generation without changing pinned snapshots.

#### Scenario: MD-025-P
- **GIVEN** a rerun with an identical last session
- **WHEN** refreshed
- **THEN** no duplicate logical bars and no change in content hash

#### Scenario: MD-025-N
- **GIVEN** corrected historical OHLC
- **WHEN** refreshed
- **THEN** record revision evidence, require approval and rebuild impacted aggregates
