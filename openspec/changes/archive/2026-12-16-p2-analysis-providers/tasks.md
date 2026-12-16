# Tasks

## 1. Core contracts (trading-core, JDK-only)

- [x] 1.1 Add the `CapabilityId` value type (nonblank invariant), the `Readiness` enum (`NOT_READY`, `READY`), and the `AnalysisApi` runtime SPI/API version constant; verify contract tests and that ArchUnit keeps `trading-core` JDK-only
- [x] 1.2 Add `AnalysisProviderDescriptor` (provider ID, descriptive provider version, declared API version, provided and required capability IDs) and the immutable `AnalysisResult` with `notReady`/`ready` factories (value required exactly when `READY`); verify blank-ID rejection, immutability, and result-invariant tests
- [x] 1.3 Add the `AnalysisInstance` contract (`onSnapshot` receiving the snapshot plus immutable same-watermark upstream results and returning the instance's results) and the `AnalysisProviderFactory` contract (`descriptor()`, `createInstance()`); verify core contract tests and module-boundary checks pass

## 2. Registry and plan resolution (trading-analysis)

- [x] 2.1 Implement registry identity and compatibility validation: nonblank unique provider IDs, descriptive provider versions, and exact match against `AnalysisApi.CURRENT`; verify duplicate-ID, blank-identity, and API-mismatch plans reject with one diagnostic naming the provider and cause
- [x] 2.2 Implement required-capability binding: exactly one compatible producer per required capability; verify a missing producer and an ambiguous multi-producer binding each reject the plan with a diagnostic naming the capability (and candidates when ambiguous)
- [x] 2.3 Implement deterministic dependency-DAG resolution: Kahn topological order with lexicographic provider-ID tie-breaking, cycle detection, and the immutable resolved `AnalysisPlan`; verify a cycle rejects with a diagnostic naming the involved capabilities and that identical provider sets registered in different orders resolve identical execution order

## 3. Causal execution (trading-analysis)

- [x] 3.1 Implement the per-run analysis consumer factory: each run creates fresh `AnalysisInstance`s in plan order and discards them at run end; verify consecutive runs over the same snapshot sequence produce identical results with no mutable-state carry-over (P2-R04)
- [x] 3.2 Implement snapshot processing: run providers in plan order, pass each provider an immutable map of same-watermark upstream results produced after its dependencies complete, and enforce that result watermarks equal the input watermark, `availableAt` equals `publishedAt`, each provider emits one result per provided capability, and dependents receive every required capability; fail the run if a dependent emits `READY` while any required input is `NOT_READY`. Verify each snapshot is processed once in watermark order, no future data is observed, early and delayed results fail before delivery to dependents, readiness violations fail closed, and dependents may become ready with inputs ready (P2-R05, P2-R06)
- [x] 3.3 Implement fail-closed provider failure handling: wrap an unhandled provider exception once with provider ID, capability ID, and watermark, and propagate it out of the listener chain; verify one diagnostic surfaces, no retry or substitution occurs, and the success path is blocked (P2-R07)
- [x] 3.4 Verify determinism fixtures: two independent runs over identical ordered snapshots yield identical ordered logical results, and replaying a prefix plus later snapshots leaves earlier-watermark results unchanged (P2-R10)

## 4. Synthetic provider fixture (trading-analysis, test scope)

- [x] 4.1 Implement the test-only `ThreeCloseAverageProvider` factory and instance: use only `1m` base-bar closes (`Timeframe.MINUTE_1`, not `TRUNCATED`) for the single contract, ignore aggregate entries, report `NOT_READY` until three closes are observed, then `READY` with their arithmetic mean as a `BigDecimal` at the fixture's fixed scale and rounding mode; verify known-answer warm-up (1 and 2 closes `NOT_READY`, 3rd close equals the expected mean), aggregate exclusion, and truncated-bar exclusion
- [x] 4.2 Verify the fixture stays test-scoped: no `main/` registration exists, and registry/execution tests use in-memory synthetic `MarketSnapshot` fixtures without new market-data files; verify the two-run isolation scenario (P2-R09 acceptance) passes

## 5. Application composition (trading-app)

- [x] 5.1 After context refresh, discover registered `AnalysisProviderFactory` beans and resolve the registry and plan in the replay runner before calling `ReplayCoordinator.replay` or opening the `BarSource`; verify with in-test factories that each rejection (duplicate ID, wrong API version, missing/ambiguous capability, cycle) aborts startup before the source opens, that a factory registered only through application composition exposes its capability without any `trading-core` edit (P2-R08), and that zero factories leave startup and replay unchanged
- [x] 5.2 Wire the per-run analysis consumer into the replay runner's listener chain; verify composed replay preserves P1 snapshot count, ordering, watermarks, and console output, and that a provider failure aborts the run before the provenance manifest is written (no success manifest)
- [x] 5.3 Expose completed ordered per-snapshot results through a JDK-only listener contract and Spring observer composition; resolve the analysis listener at the composition boundary, remove the redundant consumer-factory wrapper, and verify completed-only delivery and unchanged no-provider replay.

## 6. Integrated exit gate

- [x] 6.1 Run `./mvnw spotless:apply`, then `./mvnw -B verify`: verify formatting, Error Prone, all tests, ArchUnit module boundaries (JDK-only core, no cross-engine dependencies, Spring only in `trading-app`, TA4J test-scoped in `trading-analysis`), and the aggregate JaCoCo gate pass
- [x] 6.2 Run the network-disabled offline synthetic-replay and packaged-CLI smoke checks from README; verify P1 replay behavior, snapshot output, and manifest writing are unchanged

## Workflow follow-up

- [x] Update `progress.md` P2 status and the standalone P2 EARS specification status after implementation and verification.
- [x] Sync the `analysis-providers` delta into the main specs and archive the change. The maintainer approved archiving while review follow-up was still pending.
