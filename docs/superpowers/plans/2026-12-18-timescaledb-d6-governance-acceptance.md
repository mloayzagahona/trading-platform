# D6 — Governance and Cold Acceptance Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Draft for review. Reconcile with the maintainer's UML use-case specification before implementation.

**Goal:** Demonstrate that revocation stops affected access, purge evidence covers the required copies, and the cold benchmark accounts for the full publication path.

**Architecture:** One revocation authority coordinates application and database access plus an inventory-driven purge. The benchmark drives normal collection through publication and distinguishes synthetic timing checks from actual licensed acceptance.

**Tech Stack:** Java 25, PostgreSQL roles and sessions, Flyway, NIO, Testcontainers, local HTTP stub, monotonic time.

**Spec:** [Design and use cases](../specs/2026-12-18-timescaledb-market-data-poc-design.md#uml-use-case-model), UC-08.2–08.4 and UC-09 (MD-002/003/006/022/023/026/032/033).

## Global Constraints

- Depends on [D5](2026-12-18-timescaledb-d5-pinned-replay.md). Inherit [D1](2026-12-18-timescaledb-d1-local-readiness.md) conventions and checks. No OpenSpec changes.
- Suspension immediately denies affected access; termination triggers the required purge. SQL deletion cannot establish deletion from physical storage, WAL, or backups.
- A successful licensed cold run starts at discovery, ends at the DB commit of all eight frames, covers at least two calendar months for NQ/ES/YM/GC, and completes in strictly less than 600 seconds with rate compliance and complete strict coverage.

## Review Focus

- Suspension during a buffered replay or direct DB read must prevent further delivery (D6.1).
- A restore path that can resurrect revoked data must block real-data readiness, even when live tables are empty (D6.2).
- A complete synthetic run at exactly 600 seconds fails; a fast run with a missing frame or invalid request schedule also fails (D6.3).

### D6.1 — Invalidate affected access and cancel in-flight work

**Files:** Create `trading-core:core/marketdata/{RevocationScope,RevocationCoordinator}.java`, `trading-app:app/marketdata/DatabaseRevocationAccess.java`, and `trading-app/src/main/resources/db/marketdata/V007__revocable_access.sql`; extend `EntitlementGate`, `TimescaleSnapshotRepository`, `CanonicalCsvSnapshotRepository`, and `PinnedSnapshotReplay` from earlier tasks. Test `trading-app:app/marketdata/RevocationAccessTest.java`.

**Interface:** `RevocationCoordinator.suspend(RevocationScope scope, Instant effectiveAt)` records revocation, blocks new access, and cancels known affected jobs and readers. Existing gates and handles consult the same authoritative scope before access or event delivery.

- [ ] Write `suspensionStopsBufferedReplayAndNewReads`, `suspensionTerminatesAffectedDatabaseSession`, and `sharedRoleIsDisabledWhenAffectedReadersCannotBeIsolated`; assert unaffected access can resume only after the affected path is blocked.
- [ ] Run the focused `trading-app` check for `RevocationAccessTest`; expect red.
- [ ] Enforce revocable published-read access in DB and application paths, invalidate handles, and suppress buffered delivery. Ensure normal roles cannot bypass the check by reading base tables.
- [ ] Rerun the focused check using independent DB sessions and active replay.
- [ ] Commit task files by path: `Enforce immediate market-data suspension`.

### D6.2 — Drill purge and qualify real-data readiness

**Files:** Create `trading-market-data:marketdata/governance/{PurgeInventory,PurgeEvidence,RealDataReadiness}.java` and `trading-app:app/marketdata/DatasetPurgeCommand.java`; document the operator drill in `docs/market-data-retention.md`. Test `trading-app:app/marketdata/DatasetPurgeCommandTest.java`.

**Interfaces:** `DatasetPurgeCommand.terminate(RevocationScope scope, Instant effectiveAt)` returns `PurgeEvidence` for each inventoried location. `RealDataReadiness.require(AccessScope scope, PurgeEvidence evidence, Instant now)` denies when account-specific permissions or restore-control evidence is incomplete or expired.

- [ ] Write `terminationRemovesAffectedLogicalCopies`, `sharedArtifactsAreEvaluatedForRemainingAuthorizedReferences`, `recoverableWalOrBackupBlocksRealData`, and `repeatedPurgeDoesNotReviveAccess`.
- [ ] Run the focused `trading-app` check for `DatasetPurgeCommandTest`; expect red.
- [ ] Suspend first, then inventory and purge required DB rows, aggregates, files, caches, derived results, and recovery artifacts. Record dated evidence and binding exceptions without retaining revoked payloads. Integrate the fail-closed readiness check before real-data operations; prove the mechanism synthetically.
- [ ] Rerun the focused check and execute the synthetic restore-denial drill. Leave actual provider/operator approval unresolved until evidence exists.
- [ ] Commit task files by path: `Prove revocation and purge readiness with synthetic evidence`.

### D6.3 — Benchmark discovery through authoritative publication

**Files:** Create `trading-app:app/marketdata/{ColdBenchmarkRunner,ColdBenchmarkResult}.java` and `trading-app:app/marketdata/ColdBenchmarkRunnerTest.java` (test tree). Document the separate synthetic and licensed commands in `docs/market-data-retention.md`.

**Interface:** `ColdBenchmarkRunner.run(ColdBenchmarkRequest request)` returns status, elapsed time, attempt metrics, product/timeframe coverage, and committed generation or checkpoint disposition. Include a licensed/synthetic discriminator in every result.

- [ ] Write `completeRunAt540SecondsPasses`, `exactly600SecondsFailsAndReportsCheckpoint`, `missingFrameOrRateViolationFailsBeforeAcceptance`, and `syntheticResultCannotSatisfyLicensedGate`; drive a local stub through the real staging, materialization, and publication path.
- [ ] Run the focused `trading-app` check for `ColdBenchmarkRunnerTest`; expect red.
- [ ] Start monotonic timing immediately before cold discovery and stop after the authoritative DB commit is acknowledged or reconciled. Prove all eight frames and all four products with strict coverage. Report failure without truncating the input or bypassing rate limits. Use no prior provider cache for cold tests.
- [ ] Rerun the focused check, reactor Java checks, and network-disabled replay smoke test. Keep the licensed benchmark marked unverified until separately authorized and measured; never substitute stub results.
- [ ] Commit task files by path: `Verify cold publication acceptance end to end`.
