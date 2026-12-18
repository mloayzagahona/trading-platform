# Deterministic replay and storage abstraction

## ADDED Requirements

### Requirement: MD-019 Storage-independent read model
The market data service SHALL expose snapshot-pinned contract/timeframe range queries and metadata without exposing CSV paths, provider payloads or database types to strategies.

#### Scenario: MD-019-P
- **GIVEN** a pinned dataset and query
- **WHEN** read via CSV adapter
- **THEN** return ordered immutable domain bars in the half-open range

#### Scenario: MD-019-N
- **GIVEN** unavailable dataset or corrupt partition
- **WHEN** requested
- **THEN** return explicit failure and no partial stream presented as complete

### Requirement: MD-020 Deterministic event order
When replay advances, the coordinator SHALL emit only eligible closed bars with availableAt not later than logical clock, group simultaneous product closes and use stable tie-breaking and versioned input/config hashes.

#### Scenario: MD-020-P
- **GIVEN** NQ and ES close at the same instant
- **WHEN** evaluating SMT context
- **THEN** both are visible in one snapshot before strategy evaluation

#### Scenario: MD-020-N
- **GIVEN** future H4 high or unavailable ES minute
- **WHEN** evaluating at an earlier time
- **THEN** no future or stale substituted value is exposed

### Requirement: MD-021 TA4J numeric parity
When adapting bars to TA4J, the adapter SHALL preserve exact decimal price and volume values, actual period boundaries, contract isolation and chronological indexing, with no wall-clock dependency.

#### Scenario: MD-021-P
- **GIVEN** known DecimalNum input values
- **WHEN** adapting and running twice
- **THEN** indicator results and event digests match under frozen numeric policy

#### Scenario: MD-021-N
- **GIVEN** mismatched contract or an ineligible partial bar
- **WHEN** adapting
- **THEN** reject rather than append to the existing series

### Requirement: MD-024 Future database parity
When a future TimescaleDB adapter replaces CSV, the same snapshot contract, keys, precision, session alignment, ordering and replay digest SHALL be preserved; migration is outside this POC.

#### Scenario: MD-024-P
- **GIVEN** identical synthetic data exported and reimported
- **WHEN** comparing repository contract fixtures
- **THEN** logical content hashes and event ordering match

#### Scenario: MD-024-N
- **GIVEN** a database adapter changes H4 boundaries or rounds prices
- **WHEN** comparing
- **THEN** reject the migration
