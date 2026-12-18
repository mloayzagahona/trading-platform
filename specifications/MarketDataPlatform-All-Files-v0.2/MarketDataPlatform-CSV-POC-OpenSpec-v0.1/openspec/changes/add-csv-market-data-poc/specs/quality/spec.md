# Data quality and performance

## ADDED Requirements

### Requirement: MD-011 Bar validation
When normalizing M1, the validator SHALL enforce timestamp alignment, contract identity, session membership, tick-grid OHLC, valid range, nonnegative integral volume and transaction count, and preserve exact dollar volume when supplied.

#### Scenario: MD-011-P
- **GIVEN** a valid tick-aligned minute
- **WHEN** parsed
- **THEN** values and original source lineage are preserved

#### Scenario: MD-011-N
- **GIVEN** high below close, wrong tick or overflow
- **WHEN** parsed
- **THEN** quarantine and block affected coverage

### Requirement: MD-012 Gap treatment
The validator SHALL classify missing minutes using dated sessions, contract activity and provider evidence; unexplained eligible-minute gaps SHALL remain unresolved and block the strict replay profile.

#### Scenario: MD-012-P
- **GIVEN** a scheduled break or verified no-trade period
- **WHEN** validating
- **THEN** record classification without fabricating candles

#### Scenario: MD-012-N
- **GIVEN** an absent open-market minute with no proof
- **WHEN** validating
- **THEN** mark UNKNOWN and block affected replay

### Requirement: MD-023 Measured acquisition target
When running the authorized cold two-month benchmark for four roots, the system SHALL measure elapsed wall time from discovery through verified canonical and aggregate publication; success requires under 600 seconds and no unresolved gaps.

#### Scenario: MD-023-P
- **GIVEN** complete permitted data and run duration 540 seconds
- **WHEN** benchmark completes
- **THEN** report PASS with request count and row coverage

#### Scenario: MD-023-N
- **GIVEN** 600 seconds or incomplete coverage
- **WHEN** deadline is reached
- **THEN** report target missed and checkpoint; never truncate or bypass limits
