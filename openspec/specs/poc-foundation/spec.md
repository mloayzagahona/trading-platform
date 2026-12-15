# POC Foundation Specification

## Purpose

Establish a backtest-only application that can replay a closed market bar offline and present logical replay time in New York civil time.

## Requirements

### Requirement: P0-R01 Backtest-only startup

If the application is configured with a mode other than `BACKTEST`, it SHALL reject startup before opening any market-data source, identify the unsupported mode, and exit unsuccessfully.

#### Scenario: Reject unsupported operating modes

- **WHEN** the CLI is launched in `LIVE`, `PAPER`, or an unrecognized mode
- **THEN** it exits with a nonzero status and a diagnostic identifying the unsupported mode
- **AND** it opens no market-data source and creates no orders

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

### Requirement: P0-R04 New York time presentation

When the platform displays a replay timestamp to an operator, it SHALL render that instant in `America/New_York` with its effective UTC offset, regardless of the host timezone. The platform SHALL preserve the UTC instant as the event timestamp and basis for replay ordering.

#### Scenario: Apply seasonal New York offsets

- **WHEN** the platform displays `2026-01-15T14:31:00Z` and `2026-07-15T13:31:00Z` on a host configured to UTC
- **THEN** it displays the first instant as `2026-01-15 09:31:00 -05:00` and the second as `2026-07-15 09:31:00 -04:00`, or equivalent representations with those offsets
- **AND** the underlying event timestamps remain the original UTC instants

#### Scenario: Distinguish both occurrences of the fall-back hour

- **WHEN** the platform displays `2026-11-01T05:30:00Z` and `2026-11-01T06:30:00Z`
- **THEN** both display as `01:30` New York time, with offsets `-04:00` and `-05:00` respectively
- **AND** the first instant remains earlier in replay order
