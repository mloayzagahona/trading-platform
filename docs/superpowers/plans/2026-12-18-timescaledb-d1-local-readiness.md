# D1 — Local Research Environment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Plan for review, reconciled with `SPEC-MDL-001` v0.1. Its proposed choices below need confirmation before dispatch; the specification is still a draft.

**Goal:** Prove that the local TimescaleDB profile starts with compatible infrastructure and denies unapproved data access before side effects.

**Architecture:** Select exactly one startup path in `trading-app` after the existing mode and strict configuration checks. The opt-in TimescaleDB path verifies infrastructure without opening market-data rows; the JDK-only access contract authorizes later operations independently of startup.

**Tech Stack:** Java 25, Maven Wrapper, Spring Boot 4.x, Docker Compose, PostgreSQL/TimescaleDB, Flyway, Testcontainers.

**Spec:** [D1 UML + EARS specification v0.2](../../../specifications/market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), UC-MDL-001 and UC-MDL-002; [v0.2 design catalog](../specs/2026-12-18-timescaledb-market-data-poc-design.md#deliverables-and-acceptance-order), UC-01 and UC-08.1.

## Global Constraints

- Local `BACKTEST` only; synthetic fixtures and local stubs until written approval. No vendor requests during automated verification.
- Keep core JDK-only, Spring in `trading-app`, and TA4J in `trading-analysis`. No OpenSpec changes.
- Java checks: `./mvnw spotless:apply` then `./mvnw -B verify`. For startup and replay also follow the network-disabled [P0 synthetic](../../../README.md#offline-synthetic-replay) and [P1 packaged fixture](../../../README.md#packaged-offline-fixture-replay) smoke tests.
- For all six plans, Java paths of the form `<module>:<package>/<Class>.java` are relative to `<module>/src/main/java/com/melg/trading/`; test paths use `src/test/java`. A focused Maven check uses `./mvnw -B -pl <module> -am -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false test`. Each task's focused check is run once red and once green.
- D1 ends at startup readiness and an access gate exercised with synthetic fixtures and test evidence. No collection, protected data ingestion, licensed evidence-file format, publication, or operational purge is introduced. The production entitlement composition cannot authorize licensed operations until the later real-data gate is qualified.

## Proposed decisions for review

| Open item in §0 | Plan choice |
|---|---|
| Profile and endpoint | Add `trading.profile=offline\|timescaledb`, default `offline`, validated by `TradingProperties`; bind `trading.database.host`, `.port`, `.name`, and `.role` only for the DB profile. Reject mixed DB and legacy CSV/backtesting configuration. Accept only loopback IP literals `127.0.0.1` and `::1`; reject a URL, hostname, or multiple hosts before creating the database connection. Bind DB credentials separately from external environment variables. |
| Versions and schema | Use PostgreSQL major 17 and TimescaleDB extension `2.23.1`; pin `docker.io/timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31` in Compose and tests. The registry index was inspected; the runtime compatibility test must still pass. Use the existing Spring Boot `4.2.0` BOM pins: JDBC `42.7.14`, Flyway Core and PostgreSQL support `12.11.0`, Testcontainers PostgreSQL `2.0.5`. Require successful Flyway migration `001` in schema `market_data`, with validation against the packaged migration. |
| Role and UTC validation | Bootstrap `market_data_migrator`, `market_data_writer`, and `market_data_reader` independently. Reader and writer may connect, use the schema and inspect migration history; only the writer may insert/update generation metadata. Neither operational role owns the protected schema or may create objects there, act as migrator, or modify migration history/current pointer. D4 adds publication grants. Verify the effective session's UTC timezone (REQ-MDL-003 is proposed); do not silently fix a non-UTC session to make a readiness failure pass. |
| Diagnostics | Stable categories: `DB_ENDPOINT_NOT_LOCAL`, `DB_UNREACHABLE`, `DB_INCOMPATIBLE`, `DB_TIMEZONE`, `DB_SCHEMA`, `DB_ROLE`, and `DATA_ACCESS_DENIED`. Report a category and safe reason; never forward raw driver URLs, exception causes, credential values, raw evidence, or protected market-data values to operator output. |
| Evidence | Define an in-process evidence lookup for tests and later approved metadata. Keep the production lookup unavailable for licensed use in D1. The input format, rights approval process, and retention qualification remain separate real-data gates. |

## Review Focus

- A nonlocal endpoint must be rejected before driver invocation; unsupported mode gets no source at all (D1.1).
- Offline fixtures must run with zero DB initialization even when DB infrastructure is unavailable (D1.1).
- An otherwise functional identity with inherited migration access is not an acceptable application identity (D1.1).
- Evidence expiring exactly at the decision instant, or covering only part of a range, grants no protected access (D1.2).
- A caller's synthetic label cannot bypass proof of fixture origin; DB and entitlement error paths must omit credential/data sentinels (D1.1, D1.2).

---

### Task 1: D1.1 — Pin, migrate, and verify the explicitly selected profile

**Files:**
- Create `compose.timescaledb.yaml`, `trading-app/src/main/resources/db/marketdata/V001__dataset_registry.sql`, and `trading-app:app/{DatabaseProfileConfiguration,DatabaseProfileProperties,DatabaseReadiness}.java`. Keep the configuration beside `TradingApplication` so it can use the same package-private startup boundary.
- Modify `trading-app/pom.xml`, `trading-app:app/{TradingApplication,TradingProperties,ReplayConfiguration}.java`, and `README.md` (local startup and separate provisioning/migration instructions).
- Test `trading-app:app/{DatabaseReadinessTest,DatabaseProfileStartupTest}.java`; reuse the existing offline fixtures and startup checks.

**Interfaces:** Consume `TradingApplication.application()` and `TradingProperties.mode()`. Add `TradingProperties.profile()` with the proposed selector above. `DatabaseProfileProperties` carries `(String host, int port, String name, String role)`. `DatabaseReadiness.verify()` succeeds only after all checks or fails with a sanitized category. The DB profile's `ApplicationRunner` verifies readiness, emits `DatabaseReady profile=timescaledb`, and exits successfully; it does not run the offline replay runner or start ingestion.

**Coverage:** AC-MDL-001–005 and the startup half of AC-MDL-009; REQ-MDL-001–008, REQ-MDL-013–014. Existing mode and offline behaviors are regressions to preserve. D1 adds observably safe diagnostics for a new DB failure surface.

- [ ] Write `compatibleMigratedDbIsReady` (real pinned service for reader and writer; readiness is reported only after checks; no ingestion starts), `incompatibleOrUnreachableDbBlocksIngestion` (independent unreachable, wrong server version, wrong extension version, and missing extension cases), and `nonUtcFailedOrUnappliedMigrationAndBadGrantsFail` (independent non-UTC, failed, pending, missing grant, and inherited migration-authority cases). Reuse the pinned container for real catalogue checks; controlled readiness facts can drive version mismatches or simulated failed history. Add `nonlocalEndpointNeverConnects`, `offlineStartupDoesNotCreateDatasource` (P0 and P1, with an observable zero-init/zero-connect probe), `unsupportedModeNeverOpensAnySource` (`LIVE`, `PAPER`, unknown), `invalidOrMixedProfileConfigurationStopsBeforeSourceOpen`, and `selectedDbProfileUnreachableFailsWithoutFallback` (nonzero startup, safe category, no fixture replay; credential/row sentinels absent from captured output). Exercise the ordinary application entry path for profile selection.
- [ ] Run `./mvnw -B -pl trading-app -am -Dtest=DatabaseReadinessTest,DatabaseProfileStartupTest -Dsurefire.failIfNoSpecifiedTests=false test`. Baseline regression cases may already pass. Require the new behavior to fail for the expected missing capability, not because Docker, fixtures, or dependencies are unavailable.
- [ ] Add the app-scoped test and runtime dependencies and the pinned local Compose service. Provision the extension and roles as operator steps; apply V001 with the migration identity before runtime. Check history without startup schema writes. Bind the mode and profile before touching either backend; validate the loopback address before driver construction. On DB startup, skip legacy CSV composition and the offline runner; reject conflicting offline configuration rather than interpreting it as a fallback. Check compatibility, timezone, migration and effective role grants, including inherited privileges. Expose a sanitized startup failure or readiness signal through the normal main path.
- [ ] Rerun the focused command; require real-container checks to execute without skips. Run `./mvnw spotless:apply` and `./mvnw -B verify`, then the P0/P1 commands in the linked network-disabled smoke test. Expect the legacy fixture outputs to match and no DB initialization to occur.
- [ ] Commit D1.1 files by path: `Add opt-in TimescaleDB readiness profile`.

### Task 2: D1.2 — Gate access before touching data

**Files:**
- Create `trading-core:core/marketdata/{AccessScope,DataAccessGate,DataAccessDeniedException}.java`.
- Create `trading-market-data:marketdata/governance/{EntitlementGate,EntitlementEvidence,EntitlementLookup,InputOriginVerifier}.java`.
- Test `trading-market-data:marketdata/governance/EntitlementGateTest.java`.

**Interfaces:** `DataAccessGate.require(AccessScope scope, Instant now)` returns normally for the exact request or throws `DataAccessDeniedException`. `AccessScope` carries operation (`ACQUIRE`, `STORE`, `REPLAY`), input reference, source, and account where applicable, plus either a dataset identity or a nonempty planned range. `InputOriginVerifier.verify(AccessScope scope)` returns `SYNTHETIC`, `LICENSED`, or `UNKNOWN` from trusted metadata without opening protected data. `EntitlementLookup.find(AccessScope scope, Instant now)` returns `Optional<EntitlementEvidence>`; evidence carries account/source/operation and dataset or range coverage, validity, approval reference, and verified applicable retention controls. `EntitlementGate` consumes both collaborators. Future callers take one decision instant from their injected clock, call `require`, and only on success invoke a protected collaborator.

**Coverage:** AC-MDL-006–008 and the access-denial half of AC-MDL-009; REQ-MDL-009–013. The baseline synthetic path works without credentials; the reusable gate and its error redaction are new behavior.

- [ ] Write `currentEvidenceAuthorizesOnlyExactRequestedScope` (fixed decision time; a protected marker may run only after the decision), `missingExpiredOrWrongScopeDeniedBeforeAccess` (parameterize the three operations and missing/unreadable evidence, wrong account/source/operation/dataset, part-range overlap, exact expiry, and unverified retention), `syntheticAllowedWithoutVendorCredentials`, `unknownOrMislabelledOriginDoesNotBypassGate`, and `denialOmitsCredentialsAndProtectedValues`. On denial, assert zero provider, row-access, and archive interactions. Use trusted synthetic metadata and in-process lookup doubles; never contact a provider.
- [ ] Run `./mvnw -B -pl trading-market-data -am -Dtest=EntitlementGateTest -Dsurefire.failIfNoSpecifiedTests=false test`; require the new gate assertions to fail for the missing behavior.
- [ ] Implement `EntitlementGate.require(...)` so unknown provenance and unavailable, unreadable, expired, or insufficient evidence fail closed. Authorize trusted synthetic input without consulting licensed evidence. Enforce `now < expiresAt` and whole-request scope coverage for licensed input. Use only safe denial categories/reasons. Exercise call ordering with protected probes in tests; D1 creates no live acquisition or replay integration for this port.
- [ ] Rerun the focused command and `./mvnw spotless:apply` followed by `./mvnw -B verify`; require green tests, including the D1.1 startup cases.
- [ ] Commit D1.2 files by path: `Require scoped entitlement before market-data access`.
