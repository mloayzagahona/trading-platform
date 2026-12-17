# M11 — Backtesting Execution

Status: proposed, not implemented. Dependencies: M10. Source: TTFM 2027 v0.7 §5.4–6, §11. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M11-R01
When a resting stop is armed, replay SHALL permit fills only from subsequent eligible market events, never the signal candle retrospectively.

#### Scenario: M11-R01 acceptance
- **WHEN** the signal candle already crossed the trigger
- **THEN** no historical fill is fabricated

### Requirement: M11-R02
If a subsequent bar gaps beyond a stop trigger, replay SHALL use the adverse executable open plus configured slippage.

#### Scenario: M11-R02 acceptance
- **WHEN** a long buy stop gaps upward
- **THEN** fill is not assumed at the better trigger

### Requirement: M11-R03
If stop and target are both touched and event order is unknown, replay SHALL resolve stop first.

#### Scenario: M11-R03 acceptance
- **WHEN** a bar spans both exit prices
- **THEN** the stop exit is recorded

### Requirement: M11-R04
When the calendar flatten deadline arrives, replay SHALL request exit while preserving protection until fill.

#### Scenario: M11-R04 acceptance
- **WHEN** the session ends early
- **THEN** flatten uses actual close minus one minute

### Requirement: M11-R05
The replay engine SHALL produce identical ordered events for identical data and configuration.

#### Scenario: M11-R05 acceptance
- **WHEN** the same run is repeated
- **THEN** event IDs and results match
