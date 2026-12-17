# Market Data Specification

## Purpose

Define deterministic, offline replay of validated one-minute market data for one contract: CSV ingestion and validation, versioned instrument metadata and exchange calendar, replay-range selection, session-aligned bar aggregation, atomic same-watermark snapshot publication, and run provenance.

## Requirements

### Requirement: P1-R01 Startup validation before source open

The CLI SHALL reject startup before opening any market-data source when it is launched in a mode other than `BACKTEST` or when the configured inputs fail validation, exiting unsuccessfully with one structured diagnostic identifying the unsupported mode, input file, or configuration property and the reason.

#### Scenario: Reject unsupported operating modes

- **WHEN** the CLI is launched in `LIVE`, `PAPER`, or an unrecognized mode
- **THEN** it exits with a nonzero status and a diagnostic identifying the unsupported mode
- **AND** it opens no market-data source and creates no orders

#### Scenario: Validate configured inputs before opening the source

- **GIVEN** CSV replay is configured with a missing or unreadable input file, an unknown contract identifier, an unknown calendar revision, an unsupported timeframe, or a missing or non-minute-aligned `start`/`end` bound
- **WHEN** the CLI starts in `BACKTEST` mode
- **THEN** it rejects startup before opening the market-data source with one structured diagnostic identifying the fully qualified configuration property and reason

### Requirement: P1-R02 One-minute CSV row validation

When reading a CSV row, the market-data source SHALL validate its schema, one-minute UTC bar-end timestamp, chronological sequence, OHLC relationships, tick alignment, and nonnegative integer volume before replay consumes it. A malformed, duplicate, or out-of-order row SHALL fail the run.

#### Scenario: Consume a valid row

- **GIVEN** a CSV row with a well-formed schema, a one-minute UTC bar-end timestamp later than the previous row's, consistent OHLC values, a tick-aligned price, and nonnegative integer volume
- **WHEN** the source reads that row
- **THEN** it emits the corresponding closed candle bar with its contract, timeframe, UTC start, end, availability, source sequence, decimal OHLC, and integer volume

#### Scenario: Fail on an invalid row

- **GIVEN** a CSV row that is malformed, duplicates an earlier bar, appears out of chronological order, violates OHLC relationships, or carries an off-tick price or negative volume
- **WHEN** the source reads that row
- **THEN** the run fails with one structured diagnostic identifying the file, the row, and the reason

### Requirement: P1-R03 Scheduled minute completeness

If an expected minute within the run range is absent, replay SHALL fail. The versioned calendar SHALL distinguish active trading from scheduled closures. The source SHALL never manufacture candles.

#### Scenario: Fail on a missing scheduled minute

- **GIVEN** a minute that the calendar marks as active trading within the run range and the CSV contains no row for it
- **WHEN** the source reaches that minute
- **THEN** the run fails with a structured diagnostic identifying the missing minute

#### Scenario: Replay bars within the declared range

- **GIVEN** explicit minute-aligned UTC `start` and `end` bounds for the run
- **WHEN** the source selects bars to replay
- **THEN** it replays only bars whose close is after `start` and at or before `end`
- **AND** a bar closing exactly at `start` belongs to the preceding interval and is not replayed

#### Scenario: Do not raise gap errors on closures

- **GIVEN** the calendar marks a date closed, a session as a holiday, or a scheduled break
- **WHEN** the source passes those intervals without CSV rows
- **THEN** it raises no gap error

### Requirement: P1-R04 Session-aligned aggregation

When a configured `5m`, `15m`, `1h`, or `4h` bucket closes, aggregation SHALL use the first open, highest high, lowest low, last close, and summed volume of its constituent bars. Intraday buckets SHALL restart at scheduled exchange reopens and retain their boundaries across process restarts. A `1d` bar SHALL span the full scheduled trading session including its overnight portion and is complete when it covers every scheduled minute, even on an early-close day.

#### Scenario: Aggregate constituent bars

- **GIVEN** constituent one-minute bars within one intraday bucket
- **WHEN** the bucket closes
- **THEN** the aggregate bar carries the first open, highest high, lowest low, last close, and summed volume of those constituents

#### Scenario: Restart the intraday grid at a scheduled reopen

- **GIVEN** a `5m` bucket starting at `10:00` that is cut short by a `10:02` scheduled break and a `10:12` scheduled reopen
- **WHEN** replay continues after the reopen
- **THEN** the next full `5m` close occurs at `10:17`

#### Scenario: Preserve bucket boundaries across process restarts

- **WHEN** the platform restarts mid-session with the same calendar revision and effective configuration
- **THEN** intraday bucket boundaries are identical to an uninterrupted run

#### Scenario: Complete the daily bar on an early-close day

- **GIVEN** an early-close session in which every scheduled minute has a constituent bar
- **WHEN** the session's final scheduled minute closes
- **THEN** the `1d` bar is complete despite the session ending before its usual close

### Requirement: P1-R05 Truncated, cropped, and forming buckets

P1 replay SHALL publish scheduled-break-truncated bars with a `TRUNCATED` flag and preserve it in snapshots; P2 pattern-input consumers SHALL exclude flagged bars. Publish a cropped aggregate only when all its scheduled constituent bars are available. End-of-file SHALL not finalize a forming bucket.

#### Scenario: Publish a truncated bar at a scheduled break

- **GIVEN** a scheduled break shortens an open intraday bucket
- **WHEN** the break begins
- **THEN** replay publishes the shortened bar at the break with a `TRUNCATED` flag
- **AND** the snapshot entry retains its `TRUNCATED` flag for downstream consumers
- **AND** P2 pattern-input consumers exclude the truncated bar

#### Scenario: Withhold the cropped first aggregate

- **GIVEN** replay starts mid-bucket and earlier validated bars for that bucket are unavailable outside the run range
- **WHEN** the bucket would otherwise close
- **THEN** replay withholds that cropped aggregate and continues publishing base bars

#### Scenario: Withhold a forming bucket at end-of-file

- **GIVEN** the CSV ends while an intraday bucket is still forming
- **WHEN** replay reaches end-of-file
- **THEN** it does not finalize or publish the forming bucket

### Requirement: P1-R06 Atomic snapshot publication

When bars close at the same watermark, replay SHALL synchronously deliver exactly one immutable market snapshot containing all eligible closes, no earlier than the latest included bar availability. A bar-close record SHALL appear only as a snapshot entry, never as a separate event. Identical inputs, effective configuration, and executable SHALL produce the same ordered logical snapshots.

#### Scenario: Publish one snapshot for simultaneous closes

- **GIVEN** a session starting at `14:30Z` with a configured `5m` timeframe
- **WHEN** replay passes `14:34Z` and then `14:35Z`
- **THEN** the `14:34Z` snapshot contains only the `1m` close
- **AND** the `14:35Z` snapshot contains the `1m` close and the finalized `5m` bar with exact known-answer OHLCV
- **AND** there is no early or separate aggregate publication

#### Scenario: Never deliver a snapshot before availability

- **GIVEN** a snapshot whose included bars have differing availability instants
- **WHEN** replay delivers that snapshot
- **THEN** delivery occurs no earlier than the latest included bar availability

#### Scenario: Repeat identical runs

- **WHEN** two runs replay identical inputs with identical effective configuration and executable
- **THEN** their ordered logical snapshots are identical
- **AND** appending later rows does not alter a finalized snapshot in the original range

### Requirement: P1-R07 Structured failure diagnostics

If a required input cannot be read or fails validation, the CLI SHALL exit nonzero with exactly one structured diagnostic. File diagnostics SHALL identify the file, the row where applicable, and the reason; configuration diagnostics SHALL identify the fully qualified property and the reason. A missing scheduled minute SHALL identify the replay CSV and missing minute (there is no source row to identify). A failed run SHALL publish neither a success manifest nor partial result artifacts.

#### Scenario: Emit one diagnostic per failure

- **GIVEN** a run whose required input fails to read or fails validation
- **WHEN** the run terminates
- **THEN** it exits nonzero with exactly one structured diagnostic identifying the file and optional row, or the configuration property, and the reason

#### Scenario: Leave no partial artifacts on failure

- **GIVEN** a run that fails during startup validation or replay
- **WHEN** the run terminates
- **THEN** no success manifest and no partial result artifacts exist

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

### Requirement: P1-R09 Packaged offline fixture replay

When the packaged CLI replays the valid synthetic fixture from a read-only mount with networking disabled, it SHALL complete successfully with exit status `0`, publish the expected snapshots and a provenance manifest, and create zero orders. Synthetic fixtures SHALL be committed under `data/`; licensed inputs under `data/licensed/` SHALL be excluded from version control.

#### Scenario: Offline container replay

- **GIVEN** the packaged CLI, a read-only mount of the valid synthetic fixture, and networking disabled
- **WHEN** the CLI runs in `BACKTEST` mode against that fixture
- **THEN** it exits `0`, publishes the expected snapshots and provenance manifest, and creates zero orders

#### Scenario: Retain the P0 smoke fixture

- **GIVEN** the in-memory P0 smoke fixture configuration
- **WHEN** the CLI runs in `BACKTEST` mode with networking disabled
- **THEN** it still replays that fixture offline with one close in a one-entry snapshot and zero orders
