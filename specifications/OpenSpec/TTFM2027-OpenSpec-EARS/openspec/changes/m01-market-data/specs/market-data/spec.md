# M1 — Market Data

Status: proposed, not implemented. Dependencies: M0. Source: TTFM 2027 v0.7 §3–4, §5.1. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M01-R01
When a completed bar is received, the market-data service SHALL validate OHLC, contract identity, interval and availability timestamp.

#### Scenario: M01-R01 acceptance
- **WHEN** a low exceeds the high
- **THEN** the bar is rejected

### Requirement: M01-R02
When replay time precedes availableAt, the service SHALL withhold the bar.

#### Scenario: M01-R02 acceptance
- **WHEN** a bar closes at 10:00 but arrives at 10:01
- **THEN** it is invisible at 10:00:30

### Requirement: M01-R03
The aggregator SHALL construct 5m, 15m, 1H, 4H and daily bars from 1m data using exchange-session boundaries.

#### Scenario: M01-R03 acceptance
- **WHEN** a session opens at 18:00 ET
- **THEN** aggregation is anchored to the session

### Requirement: M01-R04
If a bar is missing, duplicated inconsistently or truncated, the service SHALL flag its quality and exclude ineligible pattern bars.

#### Scenario: M01-R04 acceptance
- **WHEN** a required minute is missing
- **THEN** the resulting incomplete bar cannot form a pattern

### Requirement: M01-R05
The calendar SHALL account for DST, holidays, maintenance and actual session close.

#### Scenario: M01-R05 acceptance
- **WHEN** a DST transition or early close occurs
- **THEN** intervals follow the supplied exchange calendar
