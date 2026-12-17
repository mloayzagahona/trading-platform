# jadecap-analysis Specification

## Purpose

Defines causal outside-bar, rolling-extreme location, and frozen equilibrium evidence for the restricted JadeCap strategy profile.

## Requirements

### Requirement: Strict completed-H1 outside closure

The analysis provider SHALL evaluate two adjacent completed H1 bars, with the later bar as the setup, using strict outside-sweep and opposite-close predicates.

#### Scenario: Bullish outside closure requires strict sweep and close

- **GIVEN** adjacent completed H1 bars B1 and B2 where `L2 < L1` and `C2 > H1`
- **WHEN** the outside-bar provider evaluates B2 at its availability
- **THEN** it emits bullish evidence identifying B1, B2, range, confirmation instant, and availability

#### Scenario: Bearish outside closure requires strict sweep and close

- **GIVEN** adjacent completed H1 bars B1 and B2 where `H2 > H1` and `C2 < L1`
- **WHEN** the outside-bar provider evaluates B2 at its availability
- **THEN** it emits bearish evidence identifying B1, B2, range, confirmation instant, and availability

#### Scenario: Equality does not form an outside closure

- **GIVEN** a candidate pair where either the sweep extreme or opposite-extreme close equals the corresponding B1 boundary
- **WHEN** the outside-bar provider evaluates B2
- **THEN** it emits no outside-closure match

#### Scenario: Invalid or non-adjacent bars do not form a closure

- **GIVEN** malformed OHLC, a zero-range setup, an incomplete bar, a missing expected active-time H1 interval, or non-adjacent bars
- **WHEN** the provider evaluates the candidate
- **THEN** it emits no match and records the applicable data-readiness or invalid-input outcome without bridging the sequence

### Requirement: Causal configurable rolling-extreme location

The location provider SHALL compare a setup against exactly the configurable `N` immediately preceding completed H1 bars, excluding the setup bar. `N` SHALL be in the range 1 through 120, with a default of 12.

#### Scenario: Bullish location qualifies at or below the prior-window minimum

- **GIVEN** a valid bullish outside setup and a complete prior window of N bars
- **WHEN** the setup low is less than or equal to the minimum low in that window
- **THEN** the provider emits bullish location evidence with the window's source identities and effective N

#### Scenario: Bearish location qualifies at or above the prior-window maximum

- **GIVEN** a valid bearish outside setup and a complete prior window of N bars
- **WHEN** the setup high is greater than or equal to the maximum high in that window
- **THEN** the provider emits bearish location evidence with the window's source identities and effective N

#### Scenario: Location equality qualifies independently of strict closure

- **GIVEN** a setup whose low equals the prior-window minimum, or whose high equals the prior-window maximum
- **WHEN** the location provider evaluates the setup
- **THEN** location qualifies at equality, while outside-closure qualification remains governed by its separate strict predicates

#### Scenario: Incomplete or invalid lookback rejects location

- **GIVEN** fewer than N valid preceding bars, an invalid reference bar, an unavailable reference level, or a missing expected active-time bar
- **WHEN** the location provider evaluates a setup
- **THEN** it rejects the setup's location instead of shortening or bridging the window

### Requirement: Frozen outside-range equilibrium

When an outside closure qualifies, the analysis result SHALL expose its immutable range and midpoint equilibrium using only information available by setup confirmation.

#### Scenario: Freeze equilibrium at setup availability

- **GIVEN** a qualifying outside bar B2 with high H2 and low L2
- **WHEN** its analysis evidence is published
- **THEN** it records `EQ = (H2 + L2) / 2`, the B2 identity, and causal availability, and later bars cannot change those values

#### Scenario: Future bars do not alter prior evidence

- **GIVEN** identical snapshots through setup watermark W in two runs, with later bars differing after W
- **WHEN** the analysis results through W are compared
- **THEN** outside-bar, location, and EQ evidence through W is identical
