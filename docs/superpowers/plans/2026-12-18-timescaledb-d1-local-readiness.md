# D1 — Local Research Environment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Draft for review. Reconcile with the maintainer's UML use-case specification before implementation.

**Goal:** Prove that the local TimescaleDB profile starts with compatible infrastructure and denies unapproved data access before side effects.

**Architecture:** Bind an explicit profile in `trading-app`. Separate database readiness, entitlement checks, and the existing offline boot path.

**Tech Stack:** Java 25, Maven Wrapper, Spring Boot 4.x, Docker Compose, PostgreSQL/TimescaleDB, Flyway, Testcontainers.

**Spec:** [Design and use cases](../specs/2026-12-18-timescaledb-market-data-poc-design.md#deliverables-and-acceptance-order), UC-01 and UC-08.1 (MD-002, MD-026, MD-027).

## Global Constraints

- Local `BACKTEST` only; synthetic fixtures and local stubs until written approval. No vendor requests during automated verification.
- Keep core JDK-only, Spring in `trading-app`, and TA4J in `trading-analysis`. No OpenSpec changes.
- Java checks: `./mvnw spotless:apply` then `./mvnw -B verify`. For startup and replay also follow the [network-disabled smoke test](../../../README.md#offline-synthetic-replay).
- For all six plans, Java paths of the form `<module>:<package>/<Class>.java` are relative to `<module>/src/main/java/com/melg/trading/`; test paths use `src/test/java`. A focused Maven check uses `./mvnw -B -pl <module> -am -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false test`. Each task's focused check is run once red and once green.

## Review Focus

- Existing fixture boot must not touch a datasource; a selected but broken DB profile must never fall back (D1.1).
- Missing, expired, or wrong-scope rights must fail before network, DB row, or archive access; diagnostics must omit credentials (D1.2).

### D1.1 — Pin, migrate, and verify the database profile

**Files:** Create `compose.timescaledb.yaml`, `trading-app/src/main/resources/db/marketdata/V001__dataset_registry.sql`, `trading-app:app/marketdata/DatabaseProfileConfiguration.java`, and `trading-app:app/marketdata/DatabaseReadiness.java`; modify `pom.xml` and `trading-app/pom.xml` for pinned dependencies. Test `trading-app:app/marketdata/DatabaseReadinessTest.java`.

**Interface:** `DatabaseReadiness.verify()` returns normally only with compatible PostgreSQL/TimescaleDB, UTC, the expected migration version, and the configured role's required grants.

- [ ] Write Testcontainers tests `compatibleMigratedDbIsReady`, `missingExtensionWrongVersionOrGrantsFail`, and app tests `offlineStartupDoesNotCreateDatasource`, `selectedDbProfileUnreachableFailsWithoutFallback`.
- [ ] Run the focused `trading-app` check for `DatabaseReadinessTest`; expect the new capability to fail before implementation.
- [ ] Pin a compatible image and dependencies, assert extensions against the pinned versions, migrate generation/current metadata with the migration role, and bind read/write roles only in the selected profile. Use loopback Compose binding, a local volume, and external credentials. Keep PostgreSQL resources scoped to this profile.
- [ ] Rerun the focused check; require the real-container cases to run. Execute the network-disabled smoke test.
- [ ] Commit task files by path: `Add opt-in TimescaleDB readiness profile`.

### D1.2 — Gate access before touching data

**Files:** Create `trading-core:core/marketdata/AccessScope.java` and `trading-core:core/marketdata/DataAccessGate.java`; create `trading-market-data:marketdata/governance/EntitlementGate.java`. Test `trading-market-data:marketdata/governance/EntitlementGateTest.java`.

**Interface:** `DataAccessGate.require(AccessScope scope, Instant now)` either authorizes the scope or throws a sanitized denial. Scope identifies synthetic versus licensed input, source, dataset or planned range, and operation (`ACQUIRE`, `STORE`, `REPLAY`). Use an injected time source at entry points.

- [ ] Write tests `syntheticAllowedWithoutVendorCredentials`, `missingExpiredOrWrongScopeDeniedBeforeAccess`, and `denialOmitsCredentials`; assert collaborator call counts remain zero on denial.
- [ ] Run the focused `trading-market-data` check for `EntitlementGateTest`; expect red.
- [ ] Implement scope and expiry checks using local evidence, including required storage and retention permissions. Keep real operations disabled without coverage; do not add authenticated integration tests.
- [ ] Rerun the focused check and the reactor Java checks.
- [ ] Commit task files by path: `Require scoped entitlement before market-data access`.
