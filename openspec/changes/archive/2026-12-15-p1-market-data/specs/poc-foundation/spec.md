# Spec Delta

## MODIFIED Requirements

### Requirement: P0-R02 Offline one-bar replay

When the CLI runs in `BACKTEST` mode with the one-bar synthetic fixture, the platform SHALL publish exactly one immutable market snapshot containing a single bar-close entry at the fixture's declared UTC close and complete successfully with zero orders, without accessing any external service.

#### Scenario: Replay one closed synthetic bar

- **GIVEN** one closed synthetic `1m` bar from `2026-01-15T14:30:00Z` to `2026-01-15T14:31:00Z`, available at its close
- **WHEN** the CLI runs in `BACKTEST` mode with network access unavailable and no broker, database, AI, or monitoring services
- **THEN** it publishes exactly one immutable market snapshot at `2026-01-15T14:31:00Z` containing that single bar-close entry
- **AND** it completes successfully after that snapshot, with zero orders

### Requirement: P0-R03 Repeatable replay

When the same one-bar fixture, effective configuration, and executable are replayed in independent runs, the platform SHALL produce the same ordered logical observations: ordered market snapshots with UTC close times, successful completion, and zero orders.

#### Scenario: Repeat the offline smoke replay

- **WHEN** two fresh application runs replay the same fixture with identical inputs and executable
- **THEN** their logical observations are identical regardless of wall-clock startup time
