# M9 — Entry Risk Objective

Status: proposed, not implemented. Dependencies: M8. Source: TTFM 2027 v0.7 §4, §5.4–5.6, §11. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M09-R01
When continuation qualifies, the entry service SHALL calculate a buy stop at confirmation high plus two ticks or sell stop at low minus two ticks.

#### Scenario: M09-R01 acceptance
- **WHEN** MNQ long confirmation high is 21500
- **THEN** entry trigger is 21500.50

### Requirement: M09-R02
The risk evaluator SHALL use the protected swing with zero baseline buffer and reject stop distances below eight ticks.

#### Scenario: M09-R02 acceptance
- **WHEN** risk distance is seven ticks
- **THEN** the candidate is rejected without widening

### Requirement: M09-R03
The objective tracker SHALL select the nearest known unconsumed directional previous-session level or confirmed HTF swing within the configured horizon.

#### Scenario: M09-R03 acceptance
- **WHEN** the nearest level has already been touched
- **THEN** it is excluded

### Requirement: M09-R04
When arming and filling, the evaluator SHALL require positive directional risk and objective room at least 2R.

#### Scenario: M09-R04 acceptance
- **WHEN** a gap fill leaves only 1.5R room
- **THEN** the fill is recorded and exit requested

### Requirement: M09-R05
The order SHALL expire at the earliest applicable HTF end, entry cutoff or session close; the baseline target SHALL be 2R from actual fill.

#### Scenario: M09-R05 acceptance
- **WHEN** the entry cutoff arrives with an unfilled order
- **THEN** cancellation is requested
