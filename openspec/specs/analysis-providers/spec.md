# analysis-providers Specification

## Purpose

Define the analysis-provider SPI and registry: provider identity and exact API-compatibility validation, required-capability binding with deterministic dependency resolution, fresh isolated per-run instances, and causal same-watermark snapshot processing with readiness propagation.

## Requirements

### Requirement: P2-R01 Provider identity and compatibility validation

When an analysis provider is registered, the platform SHALL validate its nonblank stable provider ID, declared provider version, and exact analysis SPI/API version before replay starts. Duplicate provider IDs or a declared SPI/API version that does not exactly match the runtime version SHALL reject the run plan. Provider release versions are descriptive and are not range-negotiated.

#### Scenario: Reject a duplicate provider ID

- **GIVEN** two registered providers declaring the same nonblank stable provider ID
- **WHEN** the run plan is resolved at startup
- **THEN** the platform rejects the plan before opening the market-data source with a diagnostic identifying the provider ID and the duplicate-identity cause

#### Scenario: Reject an incompatible SPI/API version

- **GIVEN** a registered provider whose declared analysis SPI/API version differs from the runtime version
- **WHEN** the run plan is resolved at startup
- **THEN** the platform rejects the plan before opening the market-data source with a diagnostic identifying the provider and the incompatible-version cause

#### Scenario: Accept an exactly compatible provider

- **GIVEN** a registered provider with a nonblank unique ID and an SPI/API version exactly matching the runtime version
- **WHEN** the run plan is resolved at startup
- **THEN** the provider is accepted for binding regardless of its descriptive provider release version

### Requirement: P2-R02 Required capability binding

When a run plan requires an analysis capability, the registry SHALL bind it to exactly one compatible provider. If no provider can produce the required capability, or multiple compatible providers produce it, the platform SHALL reject the run plan before opening the market-data source. Optional capability bindings are out of scope for P2.

#### Scenario: Reject a missing required capability

- **GIVEN** a run plan whose required capability has no registered producing provider
- **WHEN** the run plan is resolved at startup
- **THEN** the platform rejects the plan before opening the market-data source with a diagnostic identifying the unbound capability

#### Scenario: Reject an ambiguous capability binding

- **GIVEN** two compatible registered providers that both produce one required capability
- **WHEN** the run plan is resolved at startup
- **THEN** the platform rejects the plan before opening the market-data source with a diagnostic identifying the capability and all candidate providers

### Requirement: P2-R03 Deterministic dependency DAG resolution

When providers declare required capability dependencies, the registry SHALL resolve a deterministic dependency DAG. A dependency cycle SHALL reject the run plan before opening the market-data source. Independent eligible providers SHALL have a stable execution order that does not depend on registration order.

#### Scenario: Reject a dependency cycle

- **GIVEN** registered providers whose required-capability dependencies form a cycle
- **WHEN** the run plan is resolved at startup
- **THEN** the platform rejects the plan before opening the market-data source with a diagnostic identifying the cycle or the involved capabilities

#### Scenario: Resolve order independent of registration order

- **GIVEN** two independent runs registering the same compatible providers in different orders
- **WHEN** each run resolves its dependency DAG
- **THEN** both runs resolve identical execution order for independent eligible providers

### Requirement: P2-R04 Fresh isolated per-run instances

When a replay run starts, each registered provider factory SHALL create a fresh analysis instance for that run. Mutable provider state SHALL NOT be shared between consecutive runs, and per-run instances SHALL be discarded when the run ends.

#### Scenario: No state leaks between runs

- **GIVEN** a stateful test provider registered for two consecutive replay runs
- **WHEN** the second run processes the same snapshot sequence as the first
- **THEN** the second run's instances are freshly created and its results are identical to the first run's, with no carry-over of mutable state

### Requirement: P2-R05 Causal snapshot processing

When the analysis consumer receives a P1 `MarketSnapshot`, it SHALL process that snapshot exactly once in watermark order and SHALL NOT use bars or results from a later watermark. Each produced result SHALL retain the input snapshot's watermark and have an availability instant equal to the snapshot's `publishedAt`. A result with any other availability instant SHALL fail the run.

#### Scenario: Process each snapshot once in order

- **GIVEN** an ordered sequence of `MarketSnapshot` values from the P1 replay seam
- **WHEN** the analysis consumer processes the sequence
- **THEN** each snapshot is delivered to the providers exactly once, in watermark order, and each result carries the watermark of its input snapshot

#### Scenario: Never observe future data

- **GIVEN** a provider computing results at watermark `w`
- **WHEN** its results for `w` are produced
- **THEN** no bar or result from a watermark later than `w` influenced them, and no result is available before the input snapshot's `publishedAt`

#### Scenario: Reject delayed analysis results

- **GIVEN** a provider returns a result whose availability is later than the input snapshot's `publishedAt`
- **WHEN** the consumer validates the result
- **THEN** replay fails before that result is delivered to any dependent provider

### Requirement: P2-R06 Readiness propagation

While a required input capability is `NOT_READY`, a dependent provider SHALL NOT report its dependent capability as `READY`. When the required inputs become ready, the dependent provider MAY produce a ready result for that watermark using only inputs available by then.

#### Scenario: Dependent stays not ready

- **GIVEN** a dependent provider whose required input capability reported `NOT_READY` for the current watermark
- **WHEN** the dependent provider processes that watermark
- **THEN** it reports its own capability as `NOT_READY` and publishes no ready value

#### Scenario: Dependent becomes ready with inputs ready

- **GIVEN** a dependent provider whose required input capability becomes `READY` at watermark `w`
- **WHEN** the dependent provider processes watermark `w`
- **THEN** it may report its capability as `READY` using only inputs available at or before `w`

### Requirement: P2-R07 Fail-closed provider diagnostics

If a required provider throws an unhandled exception while processing a snapshot, replay SHALL fail with exactly one diagnostic identifying the provider, the capability, and the watermark. The failed run SHALL NOT publish a success manifest.

#### Scenario: Required provider failure fails the run

- **GIVEN** a required provider that throws an unhandled exception while processing the snapshot at watermark `w`
- **WHEN** replay reaches that provider
- **THEN** replay fails with one diagnostic identifying the provider ID, capability ID, and watermark `w`
- **AND** no success manifest is published for the run

### Requirement: P2-R08 In-process extensibility

When a compatible provider is added through in-process registration, the platform SHALL make its declared capabilities available without editing `trading-core` source code. Provider implementation discovery and strategy-profile registration SHALL remain separate concerns; P2 registers no strategy providers.

#### Scenario: Add a provider without touching core

- **GIVEN** a new compatible provider registered through application composition only
- **WHEN** the run plan is resolved and replay executes
- **THEN** the provider's declared capabilities are available to the plan without any change to `trading-core` contracts or source

### Requirement: P2-R09 Synthetic three-close average provider

The test-only synthetic provider SHALL use only `1m` base-bar closes for the P1 single contract, ignoring aggregate entries and excluding bars flagged `TRUNCATED`. It SHALL report `NOT_READY` until three closes have been observed, then report their arithmetic mean as a `BigDecimal`.

#### Scenario: Warm-up then ready

- **GIVEN** a fresh synthetic provider processing a stream of `1m` base-bar closes for the single contract
- **WHEN** it has observed one and then two closes
- **THEN** it reports `NOT_READY` with no value
- **AND** at the third close it reports `READY` with the arithmetic mean of the last three closes as a `BigDecimal`

#### Scenario: Ignore aggregate entries

- **GIVEN** snapshots containing both `1m` base bars and `5m`/`15m`/`1h`/`4h`/`1d` aggregate entries
- **WHEN** the synthetic provider processes them
- **THEN** aggregate entries do not affect its close sequence or its computed mean

#### Scenario: Exclude truncated bars

- **GIVEN** a `1m` base bar carrying the `TRUNCATED` flag among the recent closes
- **WHEN** the synthetic provider computes its average
- **THEN** the truncated bar is excluded from the three-close window

### Requirement: P2-R10 Deterministic and prefix-invariant results

When identical ordered snapshots and provider/API versions are processed in independent runs, the platform SHALL produce identical ordered logical analysis results. Appending later snapshots SHALL NOT alter results already produced at earlier watermarks.

#### Scenario: Repeat identical runs

- **WHEN** two independent runs replay the same ordered snapshot sequence with the same registered providers and API versions
- **THEN** their ordered logical analysis results are identical

#### Scenario: Prefix invariance

- **GIVEN** a run processing snapshots up to watermark `w`
- **WHEN** later snapshots are appended and the sequence is replayed from the start
- **THEN** the results produced at watermarks up to and including `w` are unchanged

### Requirement: P2-R11 Observable ordered results

When analysis completes for a snapshot, the platform SHALL notify each registered result listener with that snapshot and an immutable list of its results in deterministic provider/capability order, delivering an empty list when the resolved analysis plan is empty. With no result listener registered, replay behavior SHALL remain unchanged.

#### Scenario: Observe completed results

- **GIVEN** a registered result listener and a snapshot processed by the analysis consumer
- **WHEN** all providers complete successfully for that snapshot
- **THEN** the listener receives the snapshot and the complete ordered results exactly once
- **AND** it receives no partial results if a provider fails

#### Scenario: Empty analysis plan delivers an empty result batch

- **GIVEN** a registered result listener and a replay with no analysis providers registered
- **WHEN** a snapshot is processed
- **THEN** the listener receives the snapshot and an immutable empty result batch exactly once after analysis

#### Scenario: Zero-dependency strategy observes every watermark

- **GIVEN** an enabled strategy with no analysis dependencies and an empty analysis plan
- **WHEN** each snapshot watermark is processed
- **THEN** the strategy receives the snapshot plus an empty immutable result batch once per watermark after analysis
- **AND** ordinary snapshot listeners retain their unchanged pre-analysis delivery

#### Scenario: Strategy delivery relative to analysis

- **GIVEN** an enabled strategy with declared analysis capabilities
- **WHEN** a watermark is processed
- **THEN** the strategy receives the snapshot and its result batch only after all analysis providers complete for that watermark
