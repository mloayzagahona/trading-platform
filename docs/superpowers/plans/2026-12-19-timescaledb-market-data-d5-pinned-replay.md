# D5 — Pinned CSV and TimescaleDB Replay Implementation Plan

> **Superseded.** Use the [December 20 D5 implementation plan](2026-12-20-timescaledb-market-data-d5-pinned-replay.md) for current tasks. The status and tasks below record the December 19 plan.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Reconciled with [SPEC-MDR-001](../specs/2026-12-19-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md) for review. Implementation has not started. This plan supersedes the [December 18 draft](2026-12-18-timescaledb-d5-pinned-replay.md).

**Goal:** Prove the same authorized v0.2 input produces equivalent CSV and TimescaleDB event order, logical digests, and TA4J outputs, and reconcile a derivative CSV pointer only after an authoritative DB publication commits.

**Architecture:** Both stores implement D4's `SnapshotRepository`/`SnapshotHandle`. A research replay path merges closed-bar and roll streams at the shared snapshot boundary, enforces D4 roll-aware strict eligibility, and exposes causal closes to TA4J; the existing single-contract P1 CSV and execution behavior remain intact. CSV pointer/export reconciliation is a post-commit derivative of the committed DB generation, never an alternate authority.

**Tech Stack:** Java 25, Maven wrapper, Spring Boot composition, Jackson 3, JUnit 5, Testcontainers, TA4J, PostgreSQL JDBC, Google Java Format, Error Prone, ArchUnit, JaCoCo.

**Spec:** [SPEC-MDR-001 v0.1](../specs/2026-12-19-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md), [curated input](../specs/2026-12-19-timescaledb-market-data-d5-pinned-replay-curated-draft.md), and [v0.2 design catalog](../specs/2026-12-18-timescaledb-market-data-poc-design.md), UC-07.1–07.3.

## Global Constraints

- Depends on accepted D4 (`0eca160`, closeout `a076c52`). Inherit D1 authorization/readiness conventions, D4 snapshot contracts/eligibility, and D4's DB-authoritative publication rule. No OpenSpec changes.
- `trading-core` stays JDK-only. Spring/JDBC stay in `trading-app`; TA4J stays in `trading-analysis`; no TA4J in `trading-core` or D4 production code.
- Local `BACKTEST` only; deterministic synthetic fixtures; zero vendor calls or licensed data. Preserve the default offline/P1 CSV profile, existing CLI output, and zero database initialization/connection attempts.
- Explicit store selection only. A selected CSV or DB store failure is explicit; no automatic fallback, stale pointer, or CSV promotion. D4 DB publication/pointer is authoritative; derivative CSV reconciliation is post-commit only and never rolls back or changes DB state.
- D4 strict eligibility is authoritative at the replay/TA4J boundary: only eligible, available bars enter strict strategy/TA4J input. Never expose future, stale substituted, or cross-contract bars; never feed materialized aggregates back into the P1 M1 aggregator.
- Exact decimals, actual durations/ends, availability barriers, contract/frame isolation, UTC ordering, and no wall-clock replay decisions are mandatory. No silent rounding.
- Every changed/new class follows [coding guidelines](../../code-guidelines.md): roughly 150 lines per class, explicit dependency injection, and matching existing adapter/repository patterns. Split responsibility seams rather than growing large classes.
- TDD per task: write failing behavior tests first, run red, implement the minimum, run green. Keep focused checks and then `./mvnw -B verify` green. Commit task files by path with Conventional Commits.

## Review Focus

- A corrupt CSV generation fails before a partial stream can appear valid (D5.1).
- A roll at a shared watermark resets first; roll-partial W1 and unavailable roots do not produce strict TA4J signals (D5.2).
- Later append-only inputs may not alter earlier finalized events; H4 timing, ordering, coverage, eligibility, or decimal fidelity differences fail parity (D5.3).
- A derivative CSV pointer failure never rolls back or changes DB publication/pointer state and never becomes fallback (D5.4).

## File structure and proposed contracts

- **D5.1 CSV repository:** `trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CanonicalCsvSnapshotRepository.java` plus test. Explicit CSV snapshot generation manifest/pointer verifies canonical M1 artifact, frozen metadata/calendar/roll-policy/rights identity, and partitions before handle return; derives D4-compatible metadata/bars using `CalendarBucketMapper`, `ReferenceCandleReducer`, `CausalRollSelector`, and `RollEligibilityProjector`. Proposed generation file layout is pinned in tests and documented in the class; no strategy-facing path is exposed.
- **D5.2 replay/TA4J:** `trading-core/src/main/java/com/melg/trading/core/marketdata/ResearchReplaySink.java`, `trading-backtesting/src/main/java/com/melg/trading/backtesting/PinnedSnapshotReplay.java`, `trading-analysis/src/main/java/com/melg/trading/analysis/replay/ClosedTa4jSeries.java`; tests for each. Shared `Timeframe` gains M30/W1 identity while the P1 CSV property validation keeps rejecting those labels.
- **D5.3 entry-point parity:** `trading-app/src/main/java/com/melg/trading/app/marketdata/ResearchReplayConfiguration.java` and parity/entry-point tests. Explicit store selection wires CSV/D4 DB repositories and `PinnedSnapshotReplay` as alternatives with no fallback; canonical trace excludes store IDs/wall-clock metadata.
- **D5.4 post-commit reconciliation:** `trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/DerivativeCsvPointer.java` and `trading-app/src/main/java/com/melg/trading/app/marketdata/CsvPointerReconciler.java`; tests. Reconciliation verifies authorization and committed DB `PUBLISHED` evidence, atomically/idempotently binds derivative CSV pointer/export, and isolates failures from DB state.

### D5.1 — Add the explicit v0.2 CSV snapshot adapter

**Files:** Create `trading-market-data:marketdata/dataset/CanonicalCsvSnapshotRepository.java`; test `trading-market-data:marketdata/dataset/CanonicalCsvSnapshotRepositoryTest.java`.

**Interface:** Implement D4's `SnapshotRepository` and `SnapshotHandle` using an explicit CSV manifest pointer, canonical M1 rows, frozen calendar/roll policy/rights identity, and D4 Java mapping/reducer/roll/eligibility logic. `openCurrent(profileId)` resolves the explicit CSV manifest pointer once; `open(DatasetId)` opens an explicit generation. Verify manifest/schema, referenced metadata/calendar/policy/rights identity, and relevant partition hashes before returning a handle.

- [ ] Write `pinsManifestAcrossPointerChange`, `rejectsBadPartitionBeforeReturningHandle`, `returnsStartInclusiveEndExclusiveInKeyOrder`, `unavailablePinIsExplicitNoFallback`, and `computesD4EquivalentBarsAndEligibilityForAllEightFrames`. Assert no partial stream/handle on corrupt manifest or partition and all resources closed on failure/close.
- [ ] Run `./mvnw -B -pl trading-market-data -am -Dtest=CanonicalCsvSnapshotRepositoryTest -Dsurefire.failIfNoSpecifiedTests=false test`; expect red.
- [ ] Implement verified manifest/pointer resolution and immutable handle; bound paths under the generation with symlink/path-escape rejection; derive metadata/bars using existing D4 Java classes without duplicating rules; enforce `REPLAY` authorization through the existing access gate/composition boundary; never expose paths in metadata/bars.
- [ ] Rerun the focused check and existing D4 mapping/roll tests. Require exact metadata/read/eligibility parity with D4 and no behavior change to P1 CSV replay.
- [ ] Commit task files by path: `Read explicit canonical CSV snapshot generations`.

### D5.2 — Replay snapshots and causal rolls without changing the execution engine

**Files:** Create `trading-core:core/marketdata/ResearchReplaySink.java`, `trading-backtesting:backtesting/PinnedSnapshotReplay.java`, `trading-analysis:analysis/replay/ClosedTa4jSeries.java`; modify `trading-core:Timeframe.java` and the P1 CSV profile/timeframe validation path as needed; tests `PinnedSnapshotReplayTest.java`, `ClosedTa4jSeriesTest.java`, and the existing P1 configuration test.

**Interfaces:** `PinnedSnapshotReplay.replay(SnapshotHandle snapshot, ReplayRange range, ResearchReplaySink sink)` delivers `sink.onRoll(RollDecision)` before `sink.onSnapshot(MarketSnapshot)` at the same watermark. `ClosedTa4jSeries.append(SnapshotBar bar, Instant asOf)` accepts only eligible, available bars for its initialized contract/frame. Replay consumes precomputed bars at the shared boundary and does not call the P1 M1 aggregator.

- [ ] Write `groupsSimultaneousNqAndEsClosesInTieOrder`, `rollResetsBeforeSuccessorAndDoesNotSignalPartialWeek`, `insufficientWarmupAndUnavailableRootSuppressSignals`, `lateAvailabilityDoesNotLeakFutureBar`, `missingCorrelationIsUnavailable`, and `rejectsStaleOrCrossContractBars`; in the analysis test assert exact decimal conversion, actual duration/period end, chronological indexing, no wall clock, and rejection of cross-contract/future/ineligible/rounded-or-mismatched appends. Add P1 configuration assertions that `30m`/`1w` remain rejected in the existing CSV profile path.
- [ ] Run both focused module checks plus the P1 configuration test; expect red.
- [ ] Implement replay stream merge by close/availability watermark, tie order product lexicographic → contract ID → timeframe duration ascending (D1/W1 last) → start instant, roll-before-bars delivery, contract state reset/warmup with no price transfer, D4 strict eligibility filtering, and no future/stale/cross-contract values. Extend `Timeframe` identity for M30/W1 at the shared boundary only; close all streams/handles on success/failure. Implement `ClosedTa4jSeries` with exact decimal/actual-period adapter policy and explicit rejection.
- [ ] Rerun both focused checks, `ReplayCoordinatorTest`, and the existing P1 CSV/configuration suite. Require no behavior change to the existing execution engine/offline path.
- [ ] Commit task files by path: `Replay pinned multi-contract research snapshots`.

### D5.3 — Integrate both profiles and verify parity at the entry point

**Files:** Create `trading-app:app/marketdata/ResearchReplayConfiguration.java` and parity/entry-point tests; modify `trading-app:app/TradingApplication.java` only as needed to wire the explicit internal research path. Keep public offline/TimescaleDB CLI output unchanged.

**Interfaces:** Compose D4's DB repository, D5.1's CSV repository, and `PinnedSnapshotReplay.replay(...)` as explicit alternatives to one research runner. Use a canonical logical trace excluding store-dependent IDs and wall-clock metadata. No automatic fallback or new public CLI/config namespace.

- [ ] Write `csvAndDbMatchAtNormalEntryPoint`, `changedH4OrRoundedPriceFailsParity`, `changedOrderingCoverageOrEligibilityFailsParity`, `futureVisibilityFailsParity`, `appendingLaterRowsPreservesEarlierTrace`, `explicitStoreFailureNeverFallsBack`, and `offlineReplayRemainsUnchanged`; assert dataset logical digest, ordered roll/snapshot events, exact bars/coverage/eligibility, and TA4J values independently.
- [ ] Run `./mvnw -B -pl trading-app -am -Dtest=ResearchReplayParityTest,SyntheticReplayTest,DatabaseProfileStartupTest -Dsurefire.failIfNoSpecifiedTests=false test`; expect red and preserve offline assertions.
- [ ] Wire explicit store/snapshot/profile/range selection through internal composition with no fallback, preserving normal offline/P1 configuration and existing TimescaleDB readiness output; add canonical trace/digest comparison through both adapters with resource cleanup.
- [ ] Rerun the focused check, reactor Java checks, and the network-disabled smoke test.
- [ ] Commit task files by path: `Verify v0.2 CSV and TimescaleDB replay parity`.

### D5.4 — Reconcile derivative CSV pointer after DB publication commit

**Files:** Create `trading-market-data:marketdata/dataset/DerivativeCsvPointer.java`, `trading-app:app/marketdata/CsvPointerReconciler.java`; tests `DerivativeCsvPointerTest.java`, `CsvPointerReconcilerTest.java`.

**Instances/interface:** Post-commit reconciliation accepts an authorized profile/DB generation identity and target derivative CSV generation/pointer. It confirms committed `PUBLISHED` DB evidence, atomically and idempotently updates the derivative pointer/export bound to that evidence, and returns a sanitized outcome. A failure never mutates DB generation/evidence/current pointer, never rolls back publication, and never activates CSV fallback.

- [ ] Write `reconcilesAfterCommitAtomically`, `idempotentRetryLeavesSamePointer`, `deniedScopePrecedesProtectedActivity`, `failedDerivativeWriteLeavesDbAuthoritativeAndRetryable`, and `corruptCsvTargetNeverBecomesFallback`; assert DB state/pointer unchanged on failure, no partial pointer visible, and no path/credential/row-value leakage.
- [ ] Run `./mvnw -B -pl trading-app -am -Dtest=CsvPointerReconcilerTest,DerivativeCsvPointerTest -Dsurefire.failIfNoSpecifiedTests=false test`; expect red.
- [ ] Implement atomic temporary-sibling-plus-durable-rename pointer updates, committed-evidence binding, idempotent same-target retry, safe failure classification, and D1 `REPLAY`/scope authorization before protected reads/writes. Reject path escape/symlinks and never make reconciliation part of the DB publication transaction or an automatic fallback.
- [ ] Rerun focused checks and D4 publication/repository/readiness regression tests. Require D4 publication outcome and DB pointer unchanged across reconciliation failures.
- [ ] Commit task files by path: `Reconcile derivative CSV pointer after DB commit`.

## Acceptance trace and final delivery

| Tasks | D5 acceptance scenarios |
|---|---|
| D5.1 | AC-MDR-001, AC-MDR-002 |
| D5.2 | AC-MDR-003, AC-MDR-004, AC-MDR-005, AC-MDR-006 |
| D5.3 | AC-MDR-007, AC-MDR-009 |
| D5.4 | AC-MDR-008 |

- [ ] Review design decisions against the implementation diff. Verify manifest/partition verification, roll-before-bars/reset/warmup, strict eligibility suppression, exact TA4J adaptation, canonical parity, append-stability, and DB-authoritative reconciliation. Do not claim licensed/real-data parity, chart parity, D6 revocation/cold acceptance, or production performance.
- [ ] Run `./mvnw spotless:apply` then `./mvnw -B verify` with Docker available. Require `BUILD SUCCESS`, real-container tests executed, and repository-wide 80% line coverage gate passed. Verify every acceptance case above.
- [ ] Run `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test`. Require existing offline synthetic replay behavior unchanged with zero DB/vendor access.
- [ ] Record commands/results in a D5 implementation evidence document, mark completed steps, update the D5 row in `progress.md`, and commit D5 files by path with Conventional Commits. Do not stage unrelated maintainer edits.

## Out of scope

- D4 changes to snapshot publication/DB schema; D6 revocation, purge, cold benchmark/timing, and real-data authorization.
- Multi-contract order/fill simulation, P&L across rolls, cross-contract strategy logic, and chart/TradingView parity.
- Automatic migration/export of existing generations; fallback between CSV/DB; new public CLI/config namespace.
