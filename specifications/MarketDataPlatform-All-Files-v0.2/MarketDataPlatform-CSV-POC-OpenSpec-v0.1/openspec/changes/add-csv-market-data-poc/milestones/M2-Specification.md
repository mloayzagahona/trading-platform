# M2 — REST planning and discovery: EARS technical specification

Status: Proposed. Depends on earlier milestones (except independent synthetic fixture setup). No implementation.

## Scope
Implement request limiter, dated contract discovery, shared budget and typed errors.

## Requirements and acceptance

### MD-001 Scope and window
The collector SHALL freeze a UTC half-open interval spanning at least two calendar months ending at the latest fully eligible common session close (Basic recency plus safety lag), for NQ, ES, YM and GC.

- MD-001-P: GIVEN a frozen eligible end and four products; WHEN planning a cold run; THEN all four have the same requested two-month interval plus configured warmup
- MD-001-N: GIVEN a request within the recency embargo; WHEN planning; THEN reject it or explicitly move the end and record the actual interval

### MD-003 Shared request budget
The collector SHALL pace every futures HTTP attempt at least 15 seconds apart globally, including discovery, schedules, pages and retries; no more than four attempts in any rolling 60-second window.

- MD-003-P: GIVEN concurrent logical jobs; WHEN 8 attempts are scheduled; THEN starts are globally paced and never exceed four in any rolling half-open 60-second window
- MD-003-N: GIVEN a fifth attempt inside the window or another writer; WHEN requested; THEN wait or reject the second process without issuing the request

### MD-004 Contract discovery
When building a download plan, the collector SHALL resolve dated outright contracts and effective metadata for each root, enumerate coverage across the interval, exclude spreads and retain expiry and tick size; unresolved coverage SHALL block publication.

- MD-004-P: GIVEN December and March equity contracts plus a spread; WHEN resolving the window; THEN both required outrights and their trade dates are represented
- MD-004-N: GIVEN missing expiry or unrecognized contract identity; WHEN validating discovery; THEN fail the plan instead of guessing ticker or maturity

### MD-006 Retry and bounded execution
If a transient failure occurs, the collector SHALL honor Retry-After or bounded backoff with jitter, re-acquire the global permit, and checkpoint on deadline; entitlement or authentication errors SHALL stop without paid fallback.

- MD-006-P: GIVEN 429 with Retry-After 70 seconds; WHEN retrying; THEN wait at least 70 seconds and obey the shared limiter
- MD-006-N: GIVEN 403 or exhausted retry budget; WHEN error occurs; THEN persist incomplete state and exit nonzero

## Exit gate
All listed acceptance scenarios pass; store logs and hashes without provider payloads or secrets. Do not mark complete until evidence is reviewed. See master §9 for unresolved dependencies.
