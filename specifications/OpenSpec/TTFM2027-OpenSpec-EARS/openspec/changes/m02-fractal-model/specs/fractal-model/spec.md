# M2 — Fractal Model

Status: proposed, not implemented. Dependencies: M1. Source: TTFM 2027 v0.7 §4. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M02-R01
When two eligible consecutive candles close, the detector SHALL identify bullish C2 iff L2<L1 and C2>L1, and bearish C2 iff H2>H1 and C2<H1.

#### Scenario: M02-R01 acceptance
- **WHEN** C1 low is 100 and C2 low is 99 with close 101
- **THEN** bullish C2 is emitted unless conflicting

### Requirement: M02-R02
When three eligible candles close, the detector SHALL identify bullish C3 iff C2<L1 and C3>max(O2,C2), and bearish C3 iff C2>H1 and C3<min(O2,C2).

#### Scenario: M02-R02 acceptance
- **WHEN** C1 low 100, C2 open 101 close 99, C3 close 102
- **THEN** bullish C3 is emitted unless precedence changes it

### Requirement: M02-R03
If both directions qualify, the detector SHALL reject the formation; if same-direction C2 and C3 qualify, it SHALL prefer C2.

#### Scenario: M02-R03 acceptance
- **WHEN** opposite directions qualify
- **THEN** no formation is emitted

### Requirement: M02-R04
The detector SHALL reject equality at strict boundaries and unavailable or nonconsecutive inputs.

#### Scenario: M02-R04 acceptance
- **WHEN** C2 closes exactly at C1 low
- **THEN** no bullish C2 is emitted

### Requirement: M02-R05
The detector SHALL expose immutable evidence IDs and availability without assigning daily bias.

#### Scenario: M02-R05 acceptance
- **WHEN** a valid formation is detected
- **THEN** its evidence is returned without an order
