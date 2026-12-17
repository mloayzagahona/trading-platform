# M4 — Cisd

Status: proposed, not implemented. Dependencies: M3. Source: TTFM 2027 v0.7 §4, §9. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M04-R01
When an opposing candle run is identified, the detector SHALL use its first open as the CISD level and the first strict directional close through it as confirmation.

#### Scenario: M04-R01 acceptance
- **WHEN** a bullish confirmation closes exactly at the first open
- **THEN** no confirmation occurs

### Requirement: M04-R02
The detector SHALL allow doji continuation and at most one qualifying interleaving candle under an approved quantitative policy.

#### Scenario: M04-R02 acceptance
- **WHEN** the small-interleaving threshold has not been approved
- **THEN** research configuration is rejected rather than guessed

### Requirement: M04-R03
When CISD confirms, the detector SHALL record run boundaries, context, confirmation time and availableAt.

#### Scenario: M04-R03 acceptance
- **WHEN** the run starts before the parent HTF interval
- **THEN** the event retains its actual start and confirmation interval
