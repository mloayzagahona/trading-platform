# M4 — Data quality: EARS technical specification

Status: Proposed. Depends on earlier milestones (except independent synthetic fixture setup). No implementation.

## Scope
Validate ticks, sessions, gaps, conflicts, and coverage with blocking assessment.

## Requirements and acceptance

### MD-011 Bar validation
When normalizing M1, the validator SHALL enforce timestamp alignment, contract identity, session membership, tick-grid OHLC, valid range, nonnegative integral volume and transaction count, and preserve exact dollar volume when supplied.

- MD-011-P: GIVEN a valid tick-aligned minute; WHEN parsed; THEN values and original source lineage are preserved
- MD-011-N: GIVEN high below close, wrong tick or overflow; WHEN parsed; THEN quarantine and block affected coverage

### MD-012 Gap treatment
The validator SHALL classify missing minutes using dated sessions, contract activity and provider evidence; unexplained eligible-minute gaps SHALL remain unresolved and block the strict replay profile.

- MD-012-P: GIVEN a scheduled break or verified no-trade period; WHEN validating; THEN record classification without fabricating candles
- MD-012-N: GIVEN an absent open-market minute with no proof; WHEN validating; THEN mark UNKNOWN and block affected replay

## Exit gate
All listed acceptance scenarios pass; store logs and hashes without provider payloads or secrets. Do not mark complete until evidence is reviewed. See master §9 for unresolved dependencies.
