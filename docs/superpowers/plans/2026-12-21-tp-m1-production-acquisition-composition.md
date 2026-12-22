# TP-M1 Production Acquisition Composition Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Wire the host-supplied production acquisition composition for `TpM1Acquisition` with fail-closed validation, lazy protected-resource construction, licensed stager rights scope, and sanitized outcomes.

**Architecture:** A host supplies `TpM1AcquisitionComposition` collaborators through `TpM1AcquisitionConfiguration`, which exposes `TpM1AcquisitionHost` in every profile. The host validates composition, request, credentials, governance evidence, pinned calendar, and bounds before constructing the provider or invoking the existing `TpM1Acquisition` path. `TimescaleM1Stager` derives its `STORE` scope from frozen metadata rights and uses its injected clock.

**Tech Stack:** Java 25, Maven Wrapper, Spring Boot composition, JUnit 5, local HTTP stub, Spotless, Error Prone, ArchUnit, JaCoCo.

**Spec:** [SPEC-M1-ACQ-001](../../../specifications/Platform/TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md).

## Global Constraints

- Local `BACKTEST` only; synthetic tests and local HTTP stub only; no live provider calls, no licensed data, and no real credentials.
- Add no new public CLI subcommand or Spring property namespace; keep source fixed to `massive` and ticker fixed to `MNQZ6`.
- Preserve `TpM1Acquisition.Request`/`collect`, D3 pacing/archive/checkpoint, D4 publication, and D5 replay contracts.
- Production credentials come only from `MASSIVE_API_KEY` and `MARKET_DATA_DB_PASSWORD`; fail closed on missing/blank values and never leak credentials, paths, raw URLs, protected values, or unsanitized causes.
- Follow [coding guidelines](../../code-guidelines.md); keep classes near 150 lines, use imports only in Java bodies (no fully qualified class names), and make surgical changes.
- Work test-first: red test, minimal implementation, green test. **One commit total** after `./mvnw spotless:apply`, focused tests, and verification are green. Do not stage unrelated working-tree files.

## Review Focus

1. Absent, incomplete, reader-role/offline, or invalid composition plus missing credentials must return a sanitized fail-closed outcome without constructing the provider, stager, archive, or checkpoint or touching the database.
2. `TimescaleM1Stager` must authorize the metadata rights source/account with the injected clock, reject non-UUID dataset IDs before artifact/DB work, and reject manifest rights mismatches before staging.
3. Revocation effective before or between provider requests/retries/continuations or before staging must stop work immediately with a blocked outcome and no fallback/switch.
4. Propagated path-bearing `IOException`, `UncheckedIOException`, and `MarketDataInputException` failures from calendar, pacing, archive/checkpoint, canonicalization, or stager must translate into sanitized outcomes.
5. Invalid request inputs (blank account, non-UUID dataset ID, missing/mismatched calendar, empty dates, future metadata as-of, expired/zero deadline, invalid acquisition root) must fail before side effects while preserving existing `TpM1Acquisition.Request` constructor exceptions.

---

## Task 1: Align `TimescaleM1Stager` licensed scope, clock, and UUID validation order

**Files:**
- Modify: `trading-app/src/main/java/com/melg/trading/app/marketdata/TimescaleM1Stager.java`
- Create: `trading-app/src/test/java/com/melg/trading/app/marketdata/TimescaleM1StagerAccessTest.java`

**Interfaces:**
- Consumes: `MarketDataMetadata.Rights`, `EntitlementGate.require(AccessScope, Instant)`, `DatabaseReadiness`, `CanonicalM1.open` rights verification.
- Produces: public `TimescaleM1Stager(MarketDataMetadata, DataSource, EntitlementGate, DatabaseReadiness, Clock)`; existing constructors delegate with `Clock.systemUTC()`. `STORE` scope uses `metadata.rights().source()`/`account()` and `clock.instant()`; `stage`/`reconcile` validate UUID before artifact verification and readiness checks. Document that Java decisions use the injected clock while the database revocation gate uses the database transaction clock, so production clocks must stay synchronized.
- Covers: REQ-M1ACQ-012 (staging revocation), REQ-M1ACQ-017, REQ-M1ACQ-018 (existing `CanonicalM1` manifest rights checks remain green).

**Steps:**

- [ ] **Write the failing access tests.** In `TimescaleM1StagerAccessTest`, write a valid zero-row canonical artifact with metadata rights `("rights-ref-1", "massive", "acct-1")`, a capturing `EntitlementGate` that records the `AccessScope` and lookup instant then denies with `Optional.empty()`, a fixed clock `Instant.parse("2026-12-18T14:30:00Z")`, and a `PGSimpleDataSource` that never connects. Assert `stage` returns rejected `DATA_ACCESS_DENIED`, captured scope operation is `STORE`, source/account are `massive`/`acct-1`, and captured instant equals the fixed clock. Add tests asserting a non-UUID `DatasetId` returns rejected `M1_INPUT_INVALID` before a missing artifact or gate call, and a metadata-rights mismatch between written artifact and stager metadata returns rejected `M1_ARTIFACT_INVALID` without calling the gate.
- [ ] **Run red.**

Run: `./mvnw -B -pl trading-app -am -Dtest=TimescaleM1StagerAccessTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL because the clock constructor is missing and scope/ordering assertions fail.

- [ ] **Implement the stager changes.** Add the `Clock` field/overload, replace `Instant.now()` with `clock.instant()`, derive scope source/account from `metadata.rights()`, and move `uuidOf` ahead of artifact verification and `earlyGate` in both `stage` and `reconcile`. Keep existing constructors delegating to `Clock.systemUTC()`.
- [ ] **Run green.** Rerun `TimescaleM1StagerAccessTest`, existing `CanonicalM1Test` rights-field tests (in `trading-market-data`), and existing `TimescaleM1StagerTest` (requires Docker/Testcontainers; run when available). Require `BUILD SUCCESS` with zero skipped tests.

## Task 2: Add host-supplied composition and fail-closed host boundary

**Files:**
- Create: `trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1AcquisitionComposition.java`
- Create: `trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1AcquisitionHost.java`
- Create: `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionCompositionTest.java` (validation, denial, sanitization, revocation, success cases)

**Interfaces:**
- Produces `TpM1AcquisitionComposition` record components: `Path acquisitionRoot`, `Path pacingDirectory`, `InputOriginVerifier originVerifier`, `EntitlementLookup entitlementLookup`, `RevocationGate revocationGate`, `StagerFactory stagerFactory`, `Clock clock`, `ProviderFactory providerFactory`, `Environment environment`. Nested functional interfaces: `ProviderFactory.create(String apiKey, Path pacingDirectory) -> MassiveHistoricalProvider`, `StagerFactory.create(MarketDataMetadata metadata, EntitlementGate gate, Clock clock) -> DatasetStager`, `Environment.get(String name) -> String`. Seven-argument production convenience constructor uses `(apiKey, dir) -> new MassiveHistoricalProvider(apiKey, dir)` (fixed production origin) and `System::getenv`; the nine-argument factory seam is for host/test provider injection only.
- Produces `TpM1AcquisitionHost(TpM1AcquisitionComposition composition)` with `CollectionOutcome collect(TpM1Acquisition.Request request, PurgeEvidence purge)`. Null/incomplete/disabled composition, `RevocationGate.NONE`, or missing/blank env credentials return sanitized `AUTH_BLOCKED`/`DATA_ACCESS_DENIED`; invalid request/calendar/root return sanitized `FAILED`/`MD_PLAN_INVALID`; propagated `IOException`/`UncheckedIOException` return `FAILED`/`MD_ARCHIVE_INVALID`; `MarketDataInputException` returns `FAILED`/`MD_PLAN_INVALID`; `AcquisitionException` preserves its safe category. No runtime input gets a hardcoded production default: account, dataset ID, calendar path/digest, dates, metadata-as-of, deadline, max attempts, rights reference, root, and pacing directory are caller/host-supplied. Validate root/pacing directory as nonblank, non-symlink, and absent or directory before side effects. Preflight checks `STORE` readiness/purge, `CalendarLoader.loadPinned`, `TradingDateBounds.resolve`, historical dates, `ACQUIRE` planned-range and dataset scopes, and revocation before constructing provider or invoking `TpM1Acquisition`. Fixed scopes use source `massive` and ticker `MNQZ6`.
- Covers: REQ-M1ACQ-002, REQ-M1ACQ-005–016, REQ-M1ACQ-019, REQ-M1ACQ-020, REQ-M1ACQ-022, REQ-M1ACQ-023.

**Steps:**

- [ ] **Write failing host tests.** Cover: absent/incomplete composition, missing/blank `MASSIVE_API_KEY` and `MARKET_DATA_DB_PASSWORD`, invalid request table (blank account, non-UUID dataset, blank/bad calendar digest, missing calendar with sentinel path, malformed calendar with sentinel `MarketDataInputException` path, empty dates, future metadata-as-of, expired/zero deadline, acquisition root file), unknown origin, missing/expired/wrong-scope/unverified-retention evidence, missing/future/wrong-dataset/incomplete purge evidence, `RevocationGate.NONE`, active revocation, revocation between provider requests, and a stager `UncheckedIOException` containing path/URL/secret sentinels. Assert provider/stager factory counters stay zero on every denial/validation failure, no acquisition root/archive/checkpoint is created, and no outcome contains sentinel text. Preserve `Request` constructor exception assertions for null fields, `maxAttempts < 3`, and blank rights reference.
- [ ] **Run red.**

Run: `./mvnw -B -pl trading-app -am -Dtest=TpM1AcquisitionCompositionTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL because the composition/host types are missing.

- [ ] **Implement composition and host.** Validate inputs and collaborator completeness without side effects; construct `EntitlementGate` from origin verifier, entitlement lookup, and non-`NONE` revocation gate; run readiness/purge and pinned calendar/bounds checks; check `ACQUIRE` planned-range and dataset scopes; construct provider lazily through `ProviderFactory.create(apiKey, pacingDirectory)` only after preflight passes; pass the gate and clock into `StagerFactory` only when staging occurs; delegate to `TpM1Acquisition` with existing root/clock. Keep only `TpM1Acquisition` outcome semantics for staging; never construct or call publication/current-pointer collaborators.
- [ ] **Run green.** Rerun `TpM1AcquisitionCompositionTest` and existing `MassiveAcquisitionStubTest`. Require `BUILD SUCCESS`.

## Task 3: Expose production Spring wiring and end-to-end synthetic integration

**Files:**
- Create: `trading-app/src/main/java/com/melg/trading/app/TpM1AcquisitionConfiguration.java`
- Modify: `trading-app/src/main/java/com/melg/trading/app/TradingApplication.java`
- Modify: `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionCompositionTest.java` (Spring context success/startup tests)
- Modify: `trading-app/src/test/java/com/melg/trading/app/TradingApplicationTest.java` (only if needed to assert host bean exposure)

**Interfaces:**
- Produces public `@Configuration(proxyBeanMethods = false)` `TpM1AcquisitionConfiguration` with bean `TpM1AcquisitionHost tpM1AcquisitionHost(ObjectProvider<TpM1AcquisitionComposition> composition)` using `composition.getIfUnique()` so absent/ambiguous composition resolves fail-closed.
- `TradingApplication` imports `TpM1AcquisitionConfiguration` in all profiles; no startup acquisition invocation, no new property keys, and existing offline/TimescaleDB readiness startup stays unchanged. The composition seam is profile-agnostic; only a host-supplied `StagerFactory` with writer-role collaborators can construct a stager, so reader-role/offline contexts fail closed before stager construction.
- Covers: REQ-M1ACQ-001–004, REQ-M1ACQ-008, REQ-M1ACQ-017, REQ-M1ACQ-018, REQ-M1ACQ-021, REQ-M1ACQ-022.

**Steps:**

- [ ] **Write failing Spring integration test.** Build a Spring `AnnotationConfigApplicationContext` with `TpM1AcquisitionConfiguration` and a registered `TpM1AcquisitionComposition` using a concrete `MassiveHistoricalProvider` built with its package-private stub constructor against `StubMarketDataServer`, synthetic `EntitlementEvidence`/`PurgeEvidence`, fixed clock, counting provider/stager factories, and an in-memory stager that reads the canonical manifest and calls `gate.require` for the manifest rights scope. Assert startup does not call factories; `host.collect` returns `STAGED`, manifest carries `rights_reference`/`rights_source=massive`/`rights_account=acct-1`, no archive/manifest contains the API-key sentinel, no generation is `PUBLISHED` and no current pointer is written, and the stub saw the expected requests. Add contexts with no composition, incomplete composition, and an offline/reader-role context without writer collaborators asserting `TpM1AcquisitionHost` is exposed and returns sanitized `AUTH_BLOCKED` without side effects. Keep existing `CanonicalM1Test` missing/mismatched rights-field tests green.
- [ ] **Run red.**

Run: `./mvnw -B -pl trading-app -am -Dtest=TpM1AcquisitionCompositionTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL because the production configuration bean is missing.

- [ ] **Implement Spring wiring.** Add `TpM1AcquisitionConfiguration`, import it in `TradingApplication`, and keep the host passive at startup.
- [ ] **Run green.** Rerun `TpM1AcquisitionCompositionTest`, `TimescaleM1StagerAccessTest`, `TradingApplicationTest`, and offline smoke if replay/startup behavior is touched. Require green.

## Task 4: Update status records and final verification (single commit)

**Files:**
- Modify: `progress.md` (task 1.7 row and TP-M1.1 summary)
- Modify: `docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md` (task 1.7 checkbox/status note)
- Keep: this plan document

**Steps:**

- [ ] **Run formatting and targeted checks.** Run `./mvnw spotless:apply`; then focused tests for `TimescaleM1StagerAccessTest`, `TpM1AcquisitionCompositionTest`, `MassiveAcquisitionStubTest`, and `TradingApplicationTest`. Require `BUILD SUCCESS`.
- [ ] **Run full verification.** Run `./mvnw -B -T 1C clean verify`; require `BUILD SUCCESS` with zero skipped tests. Run the network-disabled `SyntheticReplayTest` smoke if startup wiring affected replay/CLI.
- [ ] **Commit once.** Review `git diff --check` and status, stage only the plan, code, tests, and status record changes, and commit with `feat(tp-m1): wire production acquisition composition`.
