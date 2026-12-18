# CSV persistence

## ADDED Requirements

### Requirement: MD-007 Raw page integrity
When a successful response is received, the repository SHALL preserve its exact body bytes and redacted provenance in a content-addressed SHA-256 archive before advancing its checkpoint; raw objects are immutable while licensed.

#### Scenario: MD-007-P
- **GIVEN** a valid page
- **WHEN** persisted
- **THEN** digest matches archived bytes and request metadata excludes credentials

#### Scenario: MD-007-N
- **GIVEN** modified archived bytes
- **WHEN** reopening
- **THEN** detect digest mismatch, isolate and refuse publication

### Requirement: MD-008 Crash-safe resumability
If acquisition is interrupted, the collector SHALL resume from the last durably committed page or restart the affected range with idempotent normalization; expired cursors SHALL trigger bounded requery.

#### Scenario: MD-008-P
- **GIVEN** a crash after raw commit but before cursor checkpoint
- **WHEN** resumed
- **THEN** replay safely without duplicate canonical keys

#### Scenario: MD-008-N
- **GIVEN** a cursor expired or checkpoint hash mismatches
- **WHEN** resumed
- **THEN** requery verified range or stop for repair; never skip it

### Requirement: MD-009 Canonical partition format
The repository SHALL store UTF-8 canonical CSV by product, contract, timeframe and UTC start month with a unique ordered key, exact decimal values, UTC timestamps and explicit schema/version provenance.

#### Scenario: MD-009-P
- **GIVEN** repeated identical M1 rows
- **WHEN** normalized
- **THEN** one ordered canonical row remains

#### Scenario: MD-009-N
- **GIVEN** two conflicting rows with the same key
- **WHEN** normalized
- **THEN** flag conflict and refuse silent last-write-wins

### Requirement: MD-010 Atomic publication
When publishing a dataset, the writer SHALL validate staged files, force data, atomically move files on the same filesystem, and switch a verified manifest pointer last; readers SHALL see one complete generation.

#### Scenario: MD-010-P
- **GIVEN** a reader during refresh
- **WHEN** pointer switches
- **THEN** old or new verified generation is visible, never mixed

#### Scenario: MD-010-N
- **GIVEN** unsupported atomic move, disk full or crash mid-build
- **WHEN** publishing
- **THEN** fail closed and preserve prior snapshot
