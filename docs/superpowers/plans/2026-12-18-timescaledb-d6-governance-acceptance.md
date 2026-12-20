# D6 — Governance and Cold Acceptance Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Reviewed 2026-12-20 — ready for implementation; reconciled against the merged D5 codebase (`501ce53`). Execution method TBD at maintainer handoff.

**Goal:** Demonstrate that revocation stops affected access, purge evidence covers the required copies, and the cold benchmark accounts for the full publication path.

**Architecture:** One revocation authority coordinates application and database access plus an inventory-driven purge. The benchmark drives normal collection through publication and distinguishes synthetic timing checks from actual licensed acceptance.

**Tech Stack:** Java 25, PostgreSQL roles and sessions, Flyway, NIO, Testcontainers, local HTTP stub, monotonic time.

**Spec:** [Design and use cases](../specs/2026-12-18-timescaledb-market-data-poc-design.md#uml-use-case-model), UC-08.2–08.4 and UC-09 (MD-002/003/006/022/023/026/032/033). **Baseline approval:** UC-08.2–08.4 and UC-09 were approved as D6's working spec baseline by the maintainer on 2026-12-20; the design document remains "Draft for approval" for the broader scope, which is out of scope here. **Specification:** [D6 UML + EARS specification](../specs/2026-12-20-timescaledb-market-data-d6-governance-acceptance-UML-EARS-Specification.md) (`SPEC-MDG-001`, `READY_FOR_REVIEW`).

## Global Constraints

- Depends on the merged D5 lineage: [D5 UML + EARS specification](../specs/2026-12-20-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md) and [D5 plan](2026-12-20-timescaledb-market-data-d5-pinned-replay.md) (D5 lineage `10ea850`–`5ac3dbf`, tracker closeout `182960e`; merged to `main`). Inherit [D1](2026-12-18-timescaledb-d1-local-readiness.md) conventions and checks. No OpenSpec changes.
- Suspension immediately denies affected access; termination triggers the required purge. SQL deletion cannot establish deletion from physical storage, WAL, or backups.
- A successful licensed cold run starts at discovery, ends at the DB commit of all eight frames, covers at least two calendar months for NQ/ES/YM/GC, and completes in strictly less than 600 seconds with rate compliance and complete strict coverage.

## Review Focus

- Suspension during a buffered replay or direct DB read must prevent further delivery (D6.1).
- A restore path that can resurrect revoked data must block real-data readiness, even when live tables are empty (D6.2).
- A complete synthetic run at exactly 600 seconds fails; a fast run with a missing frame or invalid request schedule also fails (D6.3).
- No per-read entitlement check exists today: gating is open-time only (`SnapshotAccess.requireProfile` / `requireDataset` → `DataAccessGate.require`), and `TimescaleSnapshotHandle.find` checks range and contract only. UC-08.2's "deny new affected reads immediately" therefore requires D6.1 to add hooks at the open gate, handle reads, and replay delivery; placement is a D6.1 design decision.
- `EntitlementGate` passes `SYNTHETIC` origins unconditionally; revocation and purge must not break the synthetic `BACKTEST` path.

### D5→D6 host-composition contract

The D5→D6 host-composition contract is currently specified only by test fixtures: the `ResearchReplayRunner` constructor's `Map<Store, Supplier<SnapshotRepository>>` stores and `BiFunction<Store, DatasetId, PlannedRange> trustedCoverage`, the `Inputs` authorization callbacks supplied to `CanonicalCsvSnapshotRepository` through those store suppliers, and the single-writer-per-profile assumption. D6.1's revocation gates must compose against a real host composition; this section pins the contract D6 inherits.

### Approved UC acceptance to named tests

- UC-08.2 → `suspensionStopsBufferedReplayAndNewReads`, `suspensionTerminatesAffectedDatabaseSession`, `sharedRoleIsDisabledWhenAffectedReadersCannotBeIsolated` (D6.1)
- UC-08.3 → `terminationRemovesAffectedLogicalCopies`, `sharedArtifactsAreEvaluatedForRemainingAuthorizedReferences`, `recoverableWalOrBackupBlocksRealData`, `repeatedPurgeDoesNotReviveAccess` (D6.2)
- UC-08.4 → the `RealDataReadiness.require` denial paths plus the restore-denial drill (D6.2); **flag:** written rights and retention approval is external evidence, not a synthetic test
- UC-09 → `completeRunAt540SecondsPasses`, `exactly600SecondsFailsAndReportsCheckpoint`, `missingFrameOrRateViolationFailsBeforeAcceptance`, `syntheticResultCannotSatisfyLicensedGate` (D6.3)

### D6.1 — Invalidate affected access and cancel in-flight work

**Files:** Create `trading-core:core/marketdata/{RevocationScope,RevocationCoordinator}.java`, `trading-app:app/marketdata/DatabaseRevocationAccess.java`, and `trading-app/src/main/resources/db/marketdata/V007__revocable_access.sql`; extend `EntitlementGate`, `TimescaleSnapshotRepository`, `CsvRepositoryAuthorization`, `CsvGenerationVerifier`, `CanonicalCsvSnapshotRepository`, and `PinnedSnapshotReplay` from earlier tasks. The post-split CSV seams are `CsvRepositoryAuthorization` (authorization) and `CsvGenerationVerifier` (verification), extracted from `CanonicalCsvSnapshotRepository` by the D5 review repairs; revocation gates must consult those seams rather than the repository body. Also modify `trading-app/src/main/java/com/melg/trading/app/DatabaseReadinessMigrationVerifier.java`: it hardcodes the completed SQL migrations 001–006 and must be extended when `V007__revocable_access.sql` lands. Test `trading-app:app/marketdata/RevocationAccessTest.java`.

**Interface:** `RevocationCoordinator.suspend(RevocationScope scope, Instant effectiveAt)` records revocation, blocks new access, and cancels known affected jobs and readers. Existing gates and handles — including the open-time `SnapshotAccess` gate, `TimescaleSnapshotHandle` reads, replay delivery, and the `CsvRepositoryAuthorization` / `CsvGenerationVerifier` seams — consult the same authoritative scope before access or event delivery.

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

The licensed run and the measured `<600 s` result are separate evidence gates outside the `BACKTEST`-only POC scope.
