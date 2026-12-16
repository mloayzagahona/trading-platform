# Proposal

## Why

P1 replays validated local market data and publishes atomic same-watermark `MarketSnapshot` values, but nothing consumes them: there is no analysis-provider SPI, no registry, and no way to attach causal analysis to the snapshot stream. P2 delivers the first analysis-provider seam required by POC-R06/POC-R07 and the P2 milestone exit gate (dependency DAG, isolated instances, causal fixtures), proving deterministic, causal analysis execution with a test-only synthetic provider while leaving the P1 market-data publication contract untouched.

## What Changes

- Add JDK-only analysis-provider contracts in `trading-core`: a provider descriptor (stable ID, descriptive provider version, exact analysis SPI/API version, provided and required capability IDs), a provider factory that creates a fresh per-run analysis instance, and an immutable analysis result (capability ID, input watermark, readiness `NOT_READY`/`READY`, `BigDecimal` value when ready, availability instant).
- Add a provider registry and plan resolver in `trading-analysis`: validate provider identity and exact API-version compatibility, bind each required capability to exactly one compatible provider, and resolve a deterministic dependency DAG. Missing, ambiguous, incompatible, duplicate, or cyclic bindings reject the run plan before the market-data source opens.
- Add deterministic graph execution: per replay run, create fresh isolated provider instances in resolved dependency order; for each P1 `MarketSnapshot` processed in watermark order, run providers topologically with stable tie-breaking, making each provider's results available to dependents only for that same snapshot. An unhandled required-provider failure fails the run with one diagnostic identifying provider, capability, and watermark; no success manifest is published.
- Add a test-only synthetic three-close-average provider fixture: averages the last three non-truncated `1m` base-bar closes for the single P1 contract, ignoring aggregate entries; reports `NOT_READY` until three closes are observed, then the arithmetic mean as a `BigDecimal`. It excludes `TRUNCATED`-flagged bars, honoring the P1-R05 deferral of pattern-input exclusion to P2.
- Extend `trading-app` to compose registered provider factories in-process through Spring and adapt the P1 `MarketSnapshotListener` seam to the analysis consumer. No production provider is registered in `main/`; the P0 smoke fixture and offline CSV replay continue to work unchanged when no analysis is composed.
- Expose each snapshot's ordered analysis results through a JDK-only result-listener contract, and resolve providers/create the per-run analysis listener at the Spring composition boundary.
- Out of scope: optional capability bindings, provider configuration schema, external JAR loading, hot reload, sandboxing, instance sharing/caching, strategies, orders, and any change to P1 CSV ingestion, calendar, aggregation, `MarketSnapshot`, or `BarSource` behavior.

## Capabilities

### New Capabilities

- `analysis-providers`: The analysis-provider SPI and registry — provider identity and exact API-compatibility validation, required-capability binding and deterministic dependency-DAG resolution, fresh isolated per-run instances, causal same-watermark snapshot processing with readiness propagation, fail-closed provider diagnostics, and the deterministic synthetic three-close-average proof.

### Modified Capabilities

- None. `market-data` and `poc-foundation` requirements are unchanged; P2 consumes the existing P1 `MarketSnapshot` publication seam as-is.

## Impact

- `trading-core`: new JDK-only analysis contracts (provider descriptor/factory, analysis instance, capability identifiers, readiness, analysis result). No Spring or TA4J; existing ArchUnit JDK-only rule and core-contract presence test extend naturally.
- `trading-analysis`: new production content — registry, plan resolver, dependency-graph execution; the synthetic provider and snapshot fixtures stay test-scoped. TA4J remains test-scoped.
- `trading-app`: startup-time provider discovery and plan resolution before `BarSource` opens; analysis consumer wired into the existing snapshot listener chain; failure path suppresses the success manifest.
- Tests: registry validation/rejection scenarios (duplicate ID, wrong API version, missing/ambiguous capability, cycle), determinism and registration-order invariance, fresh-instance isolation across consecutive runs, causal prefix invariance, three-close warm-up and aggregate/truncation exclusion, provider-failure diagnostic without manifest, and the unchanged P1 offline replay smoke path.
- Build: no new external dependencies; Java 25, Spotless, Error Prone, ArchUnit, and the aggregate JaCoCo gate apply.
