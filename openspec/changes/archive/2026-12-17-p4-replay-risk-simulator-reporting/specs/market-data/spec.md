# Spec Delta

## MODIFIED Requirements

### Requirement: P1-R08 Run provenance manifest

When a replay without bound `trading.backtesting` succeeds, the platform SHALL publish a minimal path-inclusive `manifest.json` with SHA-256 identities for the CSV, instrument metadata, calendar, and effective validated configuration, plus the calendar version; when strategies or providers are composed, it SHALL also record enabled profile IDs, strategy and provider API versions, and resolved capability bindings.

#### Scenario: Publish the manifest on success

- **GIVEN** a replay configured from a CSV, instrument metadata, and calendar that all pass validation without bound `trading.backtesting`
- **WHEN** the replay completes successfully
- **THEN** `manifest.json` records the SHA-256 identity of each input, the SHA-256 identity of the effective validated configuration, and the calendar version

#### Scenario: Manifest records strategy and provider identities

- **GIVEN** a successful non-P4 replay with enabled strategy profiles and registered analysis providers
- **WHEN** the legacy manifest is published
- **THEN** it records the enabled profile IDs, strategy and provider API versions, and the resolved capability bindings in addition to the input and configuration SHA-256 identities

#### Scenario: P4 backtest run publishes no legacy manifest

- **GIVEN** a replay with bound `trading.backtesting`
- **WHEN** the run completes successfully or fails after allocating a run directory
- **THEN** no legacy `manifest.json` is written and the backtesting-owned run manifest and artifact suite govern publication instead
