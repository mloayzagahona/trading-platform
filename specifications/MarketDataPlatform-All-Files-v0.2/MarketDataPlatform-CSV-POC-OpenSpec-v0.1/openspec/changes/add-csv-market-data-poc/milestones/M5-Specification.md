# M5 — Session aggregation: EARS technical specification

Status: Proposed. Depends on earlier milestones (except independent synthetic fixture setup). No implementation.

## Scope
Build calendar and seven timeframes; prove DST, break and week behavior.

## Requirements and acceptance

### MD-013 Session calendar
When assigning a session, the system SHALL use versioned product-specific exchange intervals and breaks, validate provider trading date, and represent timezone conversion using IANA America/New_York and exchange UTC instants.

- MD-013-P: GIVEN a session spanning the DST transition weekend; WHEN aligned; THEN actual UTC schedule determines its local boundaries
- MD-013-N: GIVEN unknown session event or missing holiday schedule; WHEN aggregating; THEN reject the affected interval rather than assume a regular day

### MD-014 Intraday bars
When a completed bucket is built, the aggregator SHALL generate M5, M15, M30, H1 and H4 directly from one contract’s M1 rows using explicit alignment, scheduled bounds and OHLCV reduction.

- MD-014-P: GIVEN five valid M1 rows; WHEN generating M5; THEN first open, max high, min low, final close and summed volume match fixture
- MD-014-N: GIVEN a bucket crossing a break or session boundary; WHEN aggregating; THEN honor clipping and quality flags, not merge distinct sessions

### MD-015 Daily and weekly bars
When all scheduled intervals of a trading day or trading week have elapsed and coverage is resolved, the aggregator SHALL form D1 by exchange session date and W1 by Monday-based trading-date week, separately per contract.

- MD-015-P: GIVEN Sunday evening trades assigned to Monday and a Friday early close; WHEN generating W1; THEN include Monday through Friday sessions with actual final close
- MD-015-N: GIVEN an incomplete final week or a range beginning mid-week; WHEN publishing; THEN mark partial and exclude from eligible strategy inputs

### MD-016 Completeness and optional fields
While a bucket is unclosed, boundary-partial or contains unresolved gaps, the system SHALL withhold it from the strict strategy profile; unknown optional sums SHALL stay null rather than silently treat missing as zero.

- MD-016-P: GIVEN a closed 5m bucket with one unknown dollar volume; WHEN reduced; THEN OHLCV is preserved and dollar volume is null
- MD-016-N: GIVEN a partial 4H bucket at session closing; WHEN queried for strict signals; THEN return no eligible full-duration pattern bar

## Exit gate
All listed acceptance scenarios pass; store logs and hashes without provider payloads or secrets. Do not mark complete until evidence is reviewed. See master §9 for unresolved dependencies.
