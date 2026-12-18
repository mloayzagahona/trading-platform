# D5 — Pinned CSV and TimescaleDB Replay Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Draft for review. Reconcile with the maintainer's UML use-case specification before implementation.

**Goal:** Prove the same authorized v0.2 input produces equivalent CSV and TimescaleDB event order, logical digests, and TA4J outputs.

**Architecture:** Both backends implement the same snapshot handle. A research replay path merges closed-bar streams and roll decisions at the existing snapshot boundary while keeping the existing single-contract CSV and execution behavior intact.

**Tech Stack:** Java 25, Spring Boot composition, Commons CSV, PostgreSQL JDBC, TA4J, Testcontainers.

**Spec:** [Design and use cases](../specs/2026-12-18-timescaledb-market-data-poc-design.md#uml-use-case-model), UC-07 (MD-018–021, MD-024, MD-029, MD-031).

## Global Constraints

- Depends on [D4](2026-12-18-timescaledb-d4-snapshot-publication.md). Inherit [D1](2026-12-18-timescaledb-d1-local-readiness.md) conventions and checks. No OpenSpec changes.
- Keep logical time independent of wall clock. Verify exact numerics, no future or stale substituted data, and no cross-contract TA4J series or execution expansion.

## Review Focus

- A corrupt CSV generation fails before a partial stream can appear valid (D5.1).
- A roll at a shared watermark resets first; the successor's roll-partial W1 is not a strict signal (D5.2).
- Later append-only inputs may not alter earlier finalized events. A change to H4 timing or decimal fidelity must fail parity (D5.3).

### D5.1 — Add the explicit v0.2 CSV snapshot adapter

**Files:** Create `trading-market-data:marketdata/dataset/CanonicalCsvSnapshotRepository.java`; test `trading-market-data:marketdata/dataset/CanonicalCsvSnapshotRepositoryTest.java`.

**Interface:** Implement D4's `SnapshotRepository` and `SnapshotHandle` using the canonical manifest, D2 CSV rows, and D4 Java calendar mapper and reference reducer. Opening current resolves the explicit CSV manifest pointer once.

- [ ] Write `pinsManifestAcrossPointerChange`, `rejectsBadPartitionBeforeReturningHandle`, `returnsStartInclusiveEndExclusiveInKeyOrder`, and `unavailablePinIsExplicit`.
- [ ] Run the focused `trading-market-data` check for `CanonicalCsvSnapshotRepositoryTest`; expect red.
- [ ] Verify the manifest, referenced metadata, and relevant partition hashes before returning a handle. Use the versioned calendar and policy to produce the same `SnapshotBar` contract from explicit CSV input.
- [ ] Rerun the focused check.
- [ ] Commit task files by path: `Read explicit canonical CSV snapshot generations`.

### D5.2 — Replay snapshots and causal rolls without changing the execution engine

**Files:** Create `trading-core:core/marketdata/ResearchReplaySink.java`, `trading-backtesting:backtesting/PinnedSnapshotReplay.java`, and `trading-analysis:analysis/replay/ClosedTa4jSeries.java`; test `trading-backtesting:backtesting/PinnedSnapshotReplayTest.java` and `trading-analysis:analysis/replay/ClosedTa4jSeriesTest.java`.

**Interfaces:** `PinnedSnapshotReplay.replay(SnapshotHandle snapshot, ReplayRange range, ResearchReplaySink sink)` delivers `sink.onRoll(RollDecision)` before `sink.onSnapshot(MarketSnapshot)` at the same watermark. `ClosedTa4jSeries.append(SnapshotBar bar, Instant asOf)` accepts only eligible, available bars for its initialized contract and frame.

- [ ] Write `groupsSimultaneousNqAndEsCloses`, `rollResetsBeforeSuccessorAndDoesNotSignalPartialWeek`, `insufficientWarmupSuppressesSignals`, and `lateAvailabilityDoesNotLeakFutureBar`; in the analysis test assert exact decimal conversion, actual duration, and rejection of cross-contract or future append.
- [ ] Run both focused module checks; expect red.
- [ ] Merge the ordered streams by close, break ties by product, contract, frame and start, and preserve availability as the delivery barrier. Carry v0.2 frame identity to `CandleBar`/`Timeframe` at the shared boundary, extending the enum for M30 and W1 where needed without enabling them in the P1 CSV profile. Close all streams on success and failure.
- [ ] Rerun both focused checks and the existing replay coordinator suite.
- [ ] Commit task files by path: `Replay pinned multi-contract research snapshots`.

### D5.3 — Integrate both profiles and verify parity at the entry point

**Files:** Create `trading-app:app/marketdata/ResearchReplayConfiguration.java` and `trading-app:app/marketdata/ResearchReplayParityTest.java`; modify composition in `trading-app:app/TradingApplication.java` only as needed to wire the explicit research path.

**Interfaces:** Compose D4's DB repository, D5.1's CSV repository, and `PinnedSnapshotReplay.replay(...)` as alternative inputs to one research runner. Use a canonical logical trace that omits store-dependent IDs and wall-clock metadata.

- [ ] Write `csvAndDbMatchAtNormalEntryPoint`, `changedH4OrRoundedPriceFailsParity`, and `appendingLaterRowsPreservesEarlierTrace`; assert dataset logical digest, ordered roll/snapshot trace, and analysis values independently.
- [ ] Run the focused `trading-app` check for `ResearchReplayParityTest`; expect red.
- [ ] Wire explicit store and snapshot selection with no fallback. Compare the same synthetic fixture under both adapters through the CLI composition and preserve normal offline configuration.
- [ ] Rerun the focused check, reactor Java checks, and the network-disabled smoke test.
- [ ] Commit task files by path: `Verify v0.2 CSV and TimescaleDB replay parity`.
