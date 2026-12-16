# MELG Trading Platform — P2 Analysis Providers EARS Specification

**Status:** Implemented and verified; review pending

**Parent:** [Trading Platform POC Specification v0.1](TradingPlatform-POC-Specification-v0.1.md)

**Architecture context:** [Trading Platform Architecture Specification v0.2](TradingPlatform-Architecture-Specification-v0.2.md)

## 1. Purpose and scope

Define the first analysis-provider SPI and registry for the local `BACKTEST`-only POC. P2 validates provider identity and compatibility, resolves required capability dependencies as a deterministic acyclic graph, creates isolated per-run analysis instances, and processes the existing P1 `MarketSnapshot` stream causally.

The acceptance proof uses a deterministic test provider that computes a three-base-bar simple moving average. P2 does not evaluate strategies, authorize entries, create orders, or change the P1 market-data publication contract.

## 2. Architecture and context

P1 remains the source of ordered, immutable `MarketSnapshot` values. The analysis consumer receives each snapshot once, after its included bars are available, and emits analysis results associated with that snapshot's watermark.

The six-module Maven topology remains unchanged:

| Module | P2 responsibility |
| --- | --- |
| `trading-core` | JDK-only provider factory, provider instance, descriptor, capability, snapshot input, readiness, and result contracts needed by callers |
| `trading-analysis` | Provider registry, compatibility and dependency resolver, deterministic graph execution, and test-compatible analysis contracts |
| `trading-app` | Spring-managed provider discovery and composition of replay snapshots into the analysis consumer |
| `trading-market-data` | No P2 changes; retains ownership of the P1 `BarSource` and market-data validation |
| `trading-backtesting` | No change to P1 snapshot ordering or publication semantics |
| `trading-strategies` | No P2 strategy implementation; the synthetic strategy SPI proof belongs to P3 |

Providers do not depend on Spring or TA4J in their public contracts. TA4J remains an internal `trading-analysis` implementation dependency.

## 3. Configuration

P2 discovers provider factories registered in-process through the Spring application composition root. There is no external plugin JAR loading, hot reload, sandbox, or provider-specific user configuration in this milestone.

Each provider descriptor declares:

- A stable provider ID and descriptive provider version.
- The exact analysis SPI/API version it implements.
- The capability IDs it provides and the required capability IDs it consumes.

Provider release versions are identity and diagnostic metadata; P2 does not implement semantic-version range negotiation. A provider is compatible only when its declared SPI/API version exactly matches the P2 runtime API version.

## 4. Definitions and contracts

| Term | Definition |
| --- | --- |
| **Analysis provider** | A registered implementation that produces one or more declared analysis capabilities from causal inputs. |
| **Capability** | A named, versioned analysis output contract that a provider can produce and another provider may require. |
| **Analysis instance** | A provider's isolated state for one replay run. It processes snapshots in order and does not share mutable state across runs. |
| **Readiness** | Whether an analysis result has enough valid causal input to provide its value. |
| **Dependency graph** | The directed acyclic graph connecting required capabilities to their producing providers. |
| **Analysis result** | An immutable capability value, readiness state, watermark, and availability instant. |

Every provider factory is JDK-only and creates a fresh analysis instance for each replay run. An instance receives snapshots and read-only inputs through its declared contracts; it does not access infrastructure through a service locator.

Each result identifies its capability, has the input snapshot's watermark, and records when the result is available. A `NOT_READY` result has no numeric value. A `READY` result carries a `BigDecimal` value in the P2 acceptance contract.

## 5. Functional rules

### EARS requirements

| ID | Requirement | Parent trace |
| --- | --- | --- |
| P2-R01 | When an analysis provider is registered, the platform shall validate its nonblank stable ID, declared provider version, and exact analysis SPI/API version before replay starts. Duplicate provider IDs or incompatible API versions shall reject the run plan. | POC-R06, ADR 0003 |
| P2-R02 | When a run plan requires an analysis capability, the registry shall bind it to exactly one compatible provider. If no provider can produce a required capability, or multiple providers produce an ambiguous binding, the platform shall reject the run plan before opening the market-data source. | POC-R07 |
| P2-R03 | When providers declare required capability dependencies, the registry shall resolve a deterministic dependency DAG. A dependency cycle shall reject the run plan before opening the market-data source; independent eligible providers shall have a stable order independent of registration order. | POC-R07, POC-R18 |
| P2-R04 | When a replay run starts, each registered provider factory shall create a fresh analysis instance for that run. Mutable provider state shall not be shared between consecutive runs. | ADR 0003; P2 exit gate |
| P2-R05 | When the analysis consumer receives a P1 `MarketSnapshot`, it shall process that snapshot once in watermark order and shall not use bars or results from a later watermark. Each produced result shall retain the input watermark and have an availability instant equal to the snapshot's `publishedAt`; any other availability instant shall fail the run. | POC-R04, POC-R18; ADR 0004 |
| P2-R06 | While a required input capability is `NOT_READY`, a dependent provider shall not report its dependent capability as `READY`. When the required inputs become ready, the dependent provider may produce a ready result for that watermark using only inputs available by then. | POC-R05 |
| P2-R07 | If a required provider throws an unhandled exception while processing a snapshot, replay shall fail with one diagnostic identifying the provider, capability, and watermark. The run shall not publish a success manifest. | POC-R19 |
| P2-R08 | When a compatible provider is added through in-process registration, the platform shall make its declared capabilities available without editing `trading-core` source code. Provider implementation discovery and strategy-profile registration shall remain separate concerns. | POC-R09; POC architecture |
| P2-R09 | When the synthetic three-close average provider processes a snapshot, it shall use only `1m` base-bar closes for the P1 single contract, ignoring aggregate entries. It shall report `NOT_READY` until three closes have been observed and then report their arithmetic mean as a `BigDecimal`. | P2 exit gate |
| P2-R10 | When identical ordered snapshots and provider/API versions are processed in independent runs, the platform shall produce identical ordered logical analysis results. Appending later snapshots shall not alter results already produced at earlier watermarks. | POC-R18; P2 exit gate |

## 6. Lifecycle

1. During application startup, discover registered provider factories.
2. Validate provider identity and exact API compatibility.
3. Resolve required capability bindings and reject missing, ambiguous, incompatible, or cyclic plans before opening the market-data source.
4. At replay start, create fresh per-run provider instances in resolved dependency order.
5. For each P1 snapshot, process providers in topological order with deterministic tie-breaking. Make a provider's results available to its dependents only for that same snapshot after the provider completes.
6. If a required provider fails, fail the replay; do not publish success provenance.
7. Discard per-run provider state when replay ends. Repeated runs create new instances.

## 7. Java and module design

The analysis-provider factory and result contracts are JDK-only. `trading-core` owns contracts shared across module boundaries. `trading-analysis` owns registration, resolution, and analysis execution. `trading-app` is the Spring composition root and adapts the P1 snapshot listener seam to the analysis consumer.

Providers communicate through declared capability contracts, not concrete implementations from other engine modules. The P2 synthetic provider is a test fixture, not a production provider registration.

## 8. Dependencies and integration

- Consume the P1 `MarketSnapshot` / `MarketSnapshotListener` publication seam as-is.
- Keep `BarSource` as the P1 input seam; do not introduce a second replay-input interface.
- Keep `trading-core` free of Spring and TA4J dependencies.
- Keep provider registration in-process and composed by `trading-app`.
- Do not introduce a strategy SPI implementation in P2; P3 owns the restricted TTFM and synthetic strategy-provider proof.

## 9. Decisions and open items

### Accepted P2 decisions

- Required capabilities only; optional capability binding and optional-provider failure semantics are deferred.
- One compatible producer per required capability; ambiguous producers fail closed.
- Exact analysis SPI/API version match; provider release versions are descriptive.
- Fresh isolated provider instances per run; optional cross-provider or canonical-key sharing is deferred.
- Stable topological execution order; registration order is not observable.
- Results are available exactly at snapshot delivery time; delayed analysis scheduling is deferred.
- The test-only numeric provider proves readiness and causal behavior without introducing strategy or order semantics.

### Open for later milestones

- Provider-specific configuration and schema compatibility.
- Optional capabilities and capability fallback policies.
- Sharing and caching analysis instances across profiles.
- Rich typed evidence results beyond the P2 `BigDecimal` acceptance result.
- External plugin loading, lifecycle control, sandboxing, and runtime enable/disable.
- Strategy profiles and their relationship to shared analysis results.

## 10. Tests and acceptance

Use in-memory synthetic `MarketSnapshot` fixtures and registered test providers. Do not add market-data fixture files for P2.

| Scenario | Expected result |
| --- | --- |
| Duplicate provider ID or wrong SPI/API version | Startup rejects the plan before the source opens; diagnostic identifies the provider and cause. |
| Missing required capability | Startup rejects the plan before the source opens and identifies the capability. |
| Multiple providers for one required capability | Startup rejects the ambiguous binding and identifies the capability and candidates. |
| Dependency cycle | Startup rejects the plan and identifies a cycle path or involved capabilities. |
| Independent providers registered in different orders | Resolved execution and ordered results are identical. |
| Consecutive replay runs | Each run receives fresh provider instances; state and outputs do not leak between runs. |
| Three-close average warm-up | First two `1m` closes yield `NOT_READY`; the third yields the known-answer arithmetic mean. Aggregate entries do not affect the result. |
| Causal prefix invariance | Processing a prefix yields the same results as processing that prefix before additional later snapshots. |
| Required provider exception | Replay fails with provider, capability, and watermark context; no success manifest is written. |
| Existing P1 offline replay | Snapshot count, ordering, watermark, and P1 output remain unchanged when analysis is composed. |

## 11. Non-functional, security, and operations

- Provider execution is deterministic and synchronous with snapshot replay.
- No provider can observe a snapshot before its declared availability.
- Provider failures fail closed; P2 does not retry or silently substitute providers.
- No untrusted code is loaded. Spring registration is limited to application-composed in-process providers.
- Preserve the existing architecture tests for module boundaries and JDK-only core contracts.
- Run the Java 25 Maven verification gate and network-disabled P1 synthetic replay smoke test.

## 12. Non-goals

- Strategy evaluation, strategy profiles, entry authorization, arbitration, orders, fills, risk, or reports.
- Implementing TTFM or a production technical-analysis indicator suite.
- Optional capabilities, provider fallback, cross-provider instance sharing, or provider caching.
- User-configurable provider settings or provider config-schema migration.
- External JAR loading, hot reload, plugin sandboxing, security isolation, or a separate plugin runtime.
- Changes to P1 CSV ingestion, calendar, aggregation, `MarketSnapshot`, or `BarSource` behavior.

## 13. Sources and limitations

- [POC specification v0.1](TradingPlatform-POC-Specification-v0.1.md), especially POC-R05–R07, POC-R09, POC-R18–R19, and the P2 milestone exit gate.
- [Architecture specification v0.2](TradingPlatform-Architecture-Specification-v0.2.md), including the 13-section high-level specification template and deferred external plugin runtime.
- [ADR 0001: Java build and module boundaries](../architecture/adr/0001-java-build-and-module-boundaries.md).
- [ADR 0003: POC arbitration, SPI, and module topology](../architecture/adr/0003-poc-arbitration-spi-and-module-topology.md).
- [ADR 0004: Market-data publication and the same-watermark snapshot](../architecture/adr/0004-market-data-publication.md).
- [P1 market-data EARS specification](TradingPlatform-POC-P1-Market-Data-EARS-Specification.md) for the unchanged snapshot seam.

This is a POC milestone specification, not a production plugin-security or dynamic-extension contract. Provider identity, exact API compatibility, required capabilities, and causal fixtures are intentionally narrower than the target architecture's proposed plugin runtime.
