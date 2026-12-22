# TP-M1 Production Acquisition Composition Implementation Plan

This is the original task 1.7 plan. See the [TP-M1 task tracker](../../../progress.md#tp-m11-acquire) for current status.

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
- Follow the [coding guidelines](../../code-guidelines.md). Keep classes near 150 lines and make surgical changes. Use imported class names in Java code bodies.
- Work test-first: red test, minimal implementation, green test. **One commit total** after `./mvnw spotless:apply`, focused tests, and verification are green. Do not stage unrelated working-tree files.

## Review Focus

1. Return a sanitized, fail-closed outcome if the composition is absent, incomplete, or invalid, or if credentials are missing. Apply the same rule in offline or reader-role contexts without writer collaborators. Do not construct acquisition resources or connect to the acquisition database.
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

- [x] **Write the failing access tests.** In `TimescaleM1StagerAccessTest`, write a valid zero-row canonical artifact with metadata rights `("rights-ref-1", "massive", "acct-1")`. Set up the stager with a clock fixed at `2026-12-18T14:30:00Z` and a `PGSimpleDataSource` that never connects. Use an `EntitlementGate` that records the scope and lookup time before denying access. Assert that `stage` rejects with `DATA_ACCESS_DENIED` and that the gate receives `STORE`, source `massive`, account `acct-1`, and the fixed instant. Assert that an invalid UUID produces `M1_INPUT_INVALID` before artifact or gate work. Assert that a manifest rights mismatch produces `M1_ARTIFACT_INVALID` without calling the gate.
- [x] **Run red.**

Run: `./mvnw -B -pl trading-app -am -Dtest=TimescaleM1StagerAccessTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL because the clock constructor is missing and scope/ordering assertions fail.

- [x] **Implement the stager changes.** Add the `Clock` field/overload, replace `Instant.now()` with `clock.instant()`, derive scope source/account from `metadata.rights()`, and move `uuidOf` ahead of artifact verification and `earlyGate` in both `stage` and `reconcile`. Keep existing constructors delegating to `Clock.systemUTC()`.
- [x] **Run green.** Rerun `TimescaleM1StagerAccessTest`, existing `CanonicalM1Test` rights-field tests (in `trading-market-data`), and existing `TimescaleM1StagerTest` (requires Docker/Testcontainers; run when available). Require `BUILD SUCCESS` with zero skipped tests.

## Task 2: Add host-supplied composition and fail-closed host boundary

**Files:**
- Create: `trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1AcquisitionComposition.java`
- Create: `trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1AcquisitionHost.java`
- Create: `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionCompositionTest.java` (validation, denial, sanitization, revocation, success cases)

**Interfaces:**
- Produces `TpM1AcquisitionComposition` record components: `Path acquisitionRoot`, `Path pacingDirectory`, `InputOriginVerifier originVerifier`, `EntitlementLookup entitlementLookup`, `RevocationGate revocationGate`, `StagerFactory stagerFactory`, `Clock clock`, `ProviderFactory providerFactory`, `Environment environment`. Nested functional interfaces: `ProviderFactory.create(String apiKey, Path pacingDirectory) -> MassiveHistoricalProvider`, `StagerFactory.create(MarketDataMetadata metadata, EntitlementGate gate, Clock clock) -> DatasetStager`, `Environment.get(String name) -> String`. Seven-argument production convenience constructor uses `(apiKey, dir) -> new MassiveHistoricalProvider(apiKey, dir)` (fixed production origin) and `System::getenv`; the nine-argument factory seam is for host/test provider injection only.
- Produces `TpM1AcquisitionHost(TpM1AcquisitionComposition composition)` with `CollectionOutcome collect(TpM1Acquisition.Request request, PurgeEvidence purge)`.
- **Inputs:** The host or caller supplies the account, dataset ID, calendar path and digest, trading dates, metadata as-of instant, deadline, attempt limit, rights reference, acquisition root, and pacing directory.
- **Preflight:** Reject blank paths, symbolic links, and existing non-directories for both storage paths. Check `STORE` readiness and purge evidence, verify the pinned calendar, resolve historical bounds, and check both `ACQUIRE` scopes and revocation before constructing the provider. The vendor source and ticker are fixed at `massive` and `MNQZ6`.
- **Outcomes:** Absent or incomplete composition, `RevocationGate.NONE`, and missing or blank environment credentials return `AUTH_BLOCKED` with category `DATA_ACCESS_DENIED`. Invalid request, calendar, or root inputs return `FAILED` with category `MD_PLAN_INVALID`, as does `MarketDataInputException`. Propagated I/O failures return `FAILED` with category `MD_ARCHIVE_INVALID`. Preserve the safe category of `AcquisitionException`.
- Covers: REQ-M1ACQ-002, REQ-M1ACQ-005–016, REQ-M1ACQ-019, REQ-M1ACQ-020, REQ-M1ACQ-022, REQ-M1ACQ-023.

**Steps:**

- [x] **Write failing host tests.**
  - Configuration: absent or incomplete composition and missing or blank `MASSIVE_API_KEY` or `MARKET_DATA_DB_PASSWORD`.
  - Request: blank account, invalid UUID, invalid digest, missing or malformed calendar, empty dates, future metadata as-of, expired deadline, and a file in place of the acquisition root. Preserve constructor exceptions for null fields, `maxAttempts < 3` (floor only), and a blank rights reference. The planner is the single attempt-budget authority: `maxAttempts >= planningAttempts + 2 * pages`, where `pages = ceil(window minutes / 50_000)` and `planningAttempts` counts provider requests during contract resolution (typically 2: contracts + products). A full M1 window (a month of sessions ≈ 31,700 minutes → `pages = 1`) therefore needs `maxAttempts >= 4`; larger windows scale linearly.
  - Governance: unknown origin, missing or invalid entitlement or purge evidence, and missing or effective revocation. Assert that neither factory runs and that no root, archive, or checkpoint is created when preflight rejects the request.
  - During collection: revocation between requests and a stager `UncheckedIOException`. Assert that reported failures contain no path, URL, or secret sentinels.
- [x] **Run red.**

Run: `./mvnw -B -pl trading-app -am -Dtest=TpM1AcquisitionCompositionTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL because the composition/host types are missing.

- [x] **Implement composition and host.** Validate inputs and collaborator completeness without side effects; construct `EntitlementGate` from origin verifier, entitlement lookup, and non-`NONE` revocation gate; run readiness/purge and pinned calendar/bounds checks; check `ACQUIRE` planned-range and dataset scopes; construct provider lazily through `ProviderFactory.create(apiKey, pacingDirectory)` only after preflight passes; pass the gate and clock into `StagerFactory` only when staging occurs; delegate to `TpM1Acquisition` with existing root/clock. Keep only `TpM1Acquisition` outcome semantics for staging; never construct or call publication/current-pointer collaborators.
- [x] **Run green.** Rerun `TpM1AcquisitionCompositionTest` and existing `MassiveAcquisitionStubTest`. Require `BUILD SUCCESS`.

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

- [x] **Write failing Spring integration test.** Build a Spring `AnnotationConfigApplicationContext` with `TpM1AcquisitionConfiguration` and a registered `TpM1AcquisitionComposition` using a concrete `MassiveHistoricalProvider` built with its package-private stub constructor against `StubMarketDataServer`, synthetic `EntitlementEvidence`/`PurgeEvidence`, fixed clock, counting provider/stager factories, and an in-memory stager that reads the canonical manifest and calls `gate.require` for the manifest rights scope. Assert startup does not call factories; `host.collect` returns `STAGED`, manifest carries `rights_reference`/`rights_source=massive`/`rights_account=acct-1`, no archive/manifest contains the API-key sentinel, no generation is `PUBLISHED` and no current pointer is written, and the stub saw the expected requests. Add contexts with no composition, incomplete composition, and an offline/reader-role context without writer collaborators asserting `TpM1AcquisitionHost` is exposed and returns sanitized `AUTH_BLOCKED` without side effects. Keep existing `CanonicalM1Test` missing/mismatched rights-field tests green.
- [x] **Run red.**

Run: `./mvnw -B -pl trading-app -am -Dtest=TpM1AcquisitionCompositionTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL because the production configuration bean is missing.

- [x] **Implement Spring wiring.** Add `TpM1AcquisitionConfiguration`, import it in `TradingApplication`, and keep the host passive at startup.
- [x] **Run green.** Rerun `TpM1AcquisitionCompositionTest`, `TimescaleM1StagerAccessTest`, `TradingApplicationTest`, and offline smoke if replay/startup behavior is touched. Require green.

## Task 4: Update status records and final verification (single commit)

**Files:**
- Modify: `progress.md` (task 1.7 row and TP-M1.1 summary)
- Modify: `docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md` (task 1.7 checkbox/status note)
- Keep: this plan document

**Steps:**

- [x] **Run formatting and targeted checks.** Run `./mvnw spotless:apply`; then focused tests for `TimescaleM1StagerAccessTest`, `TpM1AcquisitionCompositionTest`, `MassiveAcquisitionStubTest`, and `TradingApplicationTest`. Require `BUILD SUCCESS`.
- [x] **Run full verification.** Run `./mvnw -B -T 1C clean verify`; require `BUILD SUCCESS` with zero skipped tests. Run the network-disabled `SyntheticReplayTest` smoke if startup wiring affected replay/CLI.
- [x] **Commit once.** Review `git diff --check` and status, stage only the plan, code, tests, and status record changes, and commit with `feat(tp-m1): wire production acquisition composition`.
