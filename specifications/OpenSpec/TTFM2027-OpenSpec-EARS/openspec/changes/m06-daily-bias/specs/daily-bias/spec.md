# M6 — Daily Bias

Status: proposed, not implemented. Dependencies: M3,M5. Source: TTFM 2027 v0.7 §4, §5.1. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M06-R01
When a daily C2 or C3 closes at a qualifying pre-existing daily POI, the bias service SHALL create a directional bias for the next eligible session.

#### Scenario: M06-R01 acceptance
- **WHEN** a valid C2 has no POI
- **THEN** no bias is created

### Requirement: M06-R02
The POI resolver SHALL search the previous 20 completed daily bars excluding formation bars, using directional swing or FVG and restricted opposing-candle fallback.

#### Scenario: M06-R02 acceptance
- **WHEN** a fallback body was visited before formation
- **THEN** the fallback is rejected

### Requirement: M06-R03
The bias service SHALL persist formation IDs, EQ, range, availability and expiry; daily bias CISD SHALL be optional and off by default.

#### Scenario: M06-R03 acceptance
- **WHEN** a valid bias is created without hourly CISD
- **THEN** the baseline accepts it

### Requirement: M06-R04
When a closed hourly candle strictly breaches EQ against bias, the service SHALL invalidate the bias.

#### Scenario: M06-R04 acceptance
- **WHEN** a long hourly close equals EQ
- **THEN** bias remains valid
