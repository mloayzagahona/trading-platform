# Design

## Context

P1 publishes immutable same-watermark `MarketSnapshot` values through the JDK-only `MarketSnapshotListener` seam; `TradingApplication`'s pre-refresh initializer validates market-data inputs before any source opens, and the replay runner composes listener beans, calls `ReplayCoordinator.replay`, and writes the success manifest only after replay returns. Nothing consumes the snapshots. See proposal.md for motivation. Constraints: `trading-core` is JDK-only (ADR 0001); Spring lives only in `trading-app`; TA4J stays test-scoped in `trading-analysis`; provider factories create fresh per-run instances that receive logical time and read-only views through their contracts (ADR 0003); replay time is UTC instants (ADR 0002); the P1 `TRUNCATED` pattern-input exclusion defers to P2.

## Goals / Non-Goals

**Goals:**

- A JDK-only analysis-provider SPI in `trading-core` (descriptor, factory, instance, result, readiness, capability identifier) with an exact analysis API version.
- Fail-closed registry resolution in `trading-analysis`: identity, compatibility, required-capability binding, and a deterministic dependency DAG, all rejected before the market-data source opens.
- Causal, deterministic per-snapshot execution with fresh isolated per-run instances, proven by a test-only synthetic three-close-average provider.

**Non-Goals:**

- Optional capability bindings, provider configuration schema, external JAR loading, hot reload, sandboxing, instance sharing, strategies, orders, and any change to P1 CSV, calendar, aggregation, `MarketSnapshot`, `BarSource`, or `ReplayCoordinator` behavior.

## Decisions

1. **JDK-only analysis contracts in `trading-core` (`com.melg.trading.core.analysis`).** A `CapabilityId` value type, a `Readiness` enum (`NOT_READY`, `READY`), an `AnalysisProviderDescriptor` (nonblank stable provider ID, descriptive provider version, declared analysis SPI/API version, provided and required capability IDs), an `AnalysisProviderFactory` (`descriptor()` plus `createInstance()` — no configuration argument in P2), an `AnalysisInstance` whose `onSnapshot(MarketSnapshot, upstreamResults)` returns the instance's results for that watermark, and an immutable `AnalysisResult` (capability ID, input watermark, readiness, `BigDecimal` value required only when `READY`, availability instant). A runtime `AnalysisApi` constant holds the current exact SPI/API version. *Alternative rejected:* the POC spec's illustrative `AnalysisPlugin`/`ComponentState`/`ComponentConfiguration` shape — P2 has no provider configuration or platform-managed component state; per-run instance state lives inside the instance.

2. **Registry, resolver, and plan live in `trading-analysis`; rejection is structured and total.** `AnalysisProviderRegistry` validates nonblank unique provider IDs, descriptive provider versions, and exact API-version match against `AnalysisApi.CURRENT`, binds each required capability to exactly one compatible producer, and resolves a deterministic topological order (Kahn's algorithm, lexicographic provider-ID tie-breaking so order never depends on registration order). Duplicate identity, wrong API version, missing required capability, ambiguous binding, and dependency cycles all reject the plan with one diagnostic naming the provider, capability, or cycle involved; the resolved `AnalysisPlan` is immutable. *Alternative rejected:* lazy per-run binding — the spec requires rejection before the source opens, so failures must surface at startup.

3. **Per-run composition in `trading-app`, resolved before source open.** After context refresh has registered the Spring `AnalysisProviderFactory` beans, the replay runner discovers them, builds the registry, and resolves the plan before calling `ReplayCoordinator.replay` or opening the `BarSource`. A rejection aborts startup without opening the source (P2-R01/R02/R03). The resolved plan is used to create a fresh consumer for the run. With no factories registered, the replay chain retains the P1 behavior. *Alternatives rejected:* discovery in the pre-refresh initializer, before configuration bean definitions have been processed; and a singleton analysis consumer with run-reset logic, which risks leaking state between runs.

4. **Causal execution model: explicit same-watermark inputs, enforced invariants.** The per-run consumer processes each snapshot once: providers run in plan order, each instance receiving the snapshot plus an immutable map of upstream `AnalysisResult`s for that same watermark, produced only after its dependencies completed. The consumer enforces that every result's watermark equals the input watermark, that `availableAt` equals the snapshot's `publishedAt`, that each provider returns exactly one result per provided capability, and that every required capability is present in a dependent's inputs. A result available earlier or later fails the run before delivery to dependents; delayed analysis requires logical-time scheduling deferred beyond P2. If any required input is `NOT_READY`, a dependent's `READY` result violates P2-R06 and fails the run; providers may otherwise decide their own readiness. Violations fail the run like provider errors. *Alternative rejected:* a shared mutable analysis context instances query — it hides the causal window and couples instance state across providers.

5. **Fail-closed provider failures with one diagnostic.** An unhandled exception from a required provider is wrapped once, carrying provider ID, capability ID, and watermark, and propagates through `ReplayCoordinator.replay` so the runner aborts before `publishManifest` — the existing P1 flow already suppresses the success manifest on any runner exception. No retries, no provider substitution. *Alternative rejected:* per-provider catch-and-continue — POC-R19 requires the run to fail.

6. **Exact API-version match, no semver negotiation.** Providers declare the exact analysis SPI/API version they implement; the registry accepts only an exact match with the runtime constant. Provider release versions are descriptive metadata only. *Alternative rejected:* semver range negotiation — a version-resolution layer is not justified at POC scale and would weaken the compatibility guarantee P2-R01 exists to prove.

7. **Test-only synthetic provider in `trading-analysis` test scope.** `ThreeCloseAverageProvider` keeps the last three `1m` base-bar closes (`Timeframe.MINUTE_1`, not `truncated`, matching the single P1 contract), ignoring aggregate entries; it reports `NOT_READY` until three closes are observed, then `READY` with the arithmetic mean as a `BigDecimal` at a fixed scale and rounding mode documented in the fixture and asserted by known-answer tests. It is never registered in `main/`; P2 adds no market-data fixture files — tests use in-memory synthetic `MarketSnapshot` fixtures, and `trading-app` tests compose their own small in-test factories rather than consuming a published test-jar. *Alternative rejected:* registering the synthetic provider in the packaged CLI — the spec keeps it a test fixture, and the P0/P1 smoke paths must stay unchanged.

8. **Determinism by construction.** Results are an ordered list per snapshot (watermark order across snapshots, plan order within a snapshot); instances are strictly sequential and causal, so identical ordered inputs yield identical ordered logical results and appending later snapshots cannot alter earlier results (P2-R10). *Alternative rejected:* parallel provider execution — it would make result ordering and interleaving nondeterministic.

## Risks / Trade-offs

- [Exact version match rejects providers on any API change] → Fail-fast at startup makes the rejection cheap to diagnose; re-acceptance is a one-line descriptor change, and semver negotiation is deferred by decision.
- [Ambiguous bindings fail closed, so adding a second producer for one capability requires an explicit plan change] → Intended: fail-closed binding is the P2-R02 guarantee; plan changes are a deliberate composition edit.
- [Per-run instances re-warm each run (repeated `NOT_READY` windows)] → Required by P2-R04 isolation; caching/sharing is deferred by decision and would break the isolation guarantee.
- [Lexicographic tie-breaking makes execution order observable when provider IDs change] → Order depends only on the registered ID set, not registration order; tests assert registration-order invariance, and result ordering is part of the deterministic acceptance contract.
- [Analysis consumer appended to the existing listener chain may print a console snapshot line before a provider failure aborts the run] → Console output is debug reporting, not acceptance; the failure diagnostic and manifest suppression remain authoritative.

## Migration Plan

POC-internal change with no external API and no modification to P1 contracts: `MarketSnapshot`, `MarketSnapshotListener`, `ReplayCoordinator`, CSV ingestion, calendar, aggregation, and the provenance manifest are untouched. With no analysis providers composed, replay output is identical to P1. New core contracts are additive; new `trading-analysis` production code and `trading-app` composition hooks are the only edits. Rollback is a revert of the change; no data migration is required. After implementation and verification, update `progress.md` and the standalone P2 EARS specification status.
