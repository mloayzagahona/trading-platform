# M8 — Timeframe Alignment

Status: proposed, not implemented. Dependencies: M7. Source: TTFM 2027 v0.7 §5.3. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M08-R01
While monitoring overnight, the selector SHALL prefer 4H/15m; during New York it SHALL prefer 1H/5m unless escalation is latched or execution is active.

#### Scenario: M08-R01 acceptance
- **WHEN** NY starts with no order and no latch
- **THEN** hourly profile is selected

### Requirement: M08-R02
When directional HTF C2/C3 and associated LTF CISD qualify at FVG or EQ context, the alignment service SHALL require a valid protected swing and causal availability.

#### Scenario: M08-R02 acceptance
- **WHEN** the CISD predates HTF close
- **THEN** entry cannot arm before all evidence is available

### Requirement: M08-R03
When three completed 5m bars after hourly monitoring begins fail to yield eligible continuation, or hourly alignment is structurally rejected, the selector SHALL evaluate 4H/15m with fresh 15m continuation after selection.

#### Scenario: M08-R03 acceptance
- **WHEN** the fallback threshold is reached
- **THEN** larger profile is latched for the wick generation

### Requirement: M08-R04
If an order is active, the selector SHALL await cancellation acknowledgement before switching; a fill SHALL take precedence.

#### Scenario: M08-R04 acceptance
- **WHEN** a fill arrives during cancellation
- **THEN** the position is managed instead of switching
