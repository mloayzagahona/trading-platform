# D4 — Complete Snapshot Publication Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Draft for review. Reconcile with the maintainer's UML use-case specification before implementation.

**Goal:** Prepare and atomically publish an immutable, complete TimescaleDB generation with all seven higher timeframes and a causal roll map.

**Architecture:** Java derives versioned product-specific bucket membership and independently reduces the minute input. SQL materializes the buckets from staged M1. The final DB transaction is the sole authority for publication.

**Tech Stack:** Java 25, PostgreSQL/TimescaleDB, Flyway, Spring JDBC in `trading-app`, Testcontainers.

**Spec:** [Design and use cases](../specs/2026-12-18-timescaledb-market-data-poc-design.md#uml-use-case-model), UC-04, UC-05.1, UC-06.4 (MD-010, MD-013–017, MD-019, MD-029–030).

## Global Constraints

- Depends on [D3](2026-12-18-timescaledb-d3-resumable-collection.md). Inherit [D1](2026-12-18-timescaledb-d1-local-readiness.md) conventions and checks. No OpenSpec changes.
- Materialize M5/M15/M30/H1/H4/D1/W1 directly from M1 per contract. Preserve UTC instants, exact numbers, actual ends, coverage counts, availability, and quality. No continuous-aggregate or real-time refresh dependency.
- Publish only the fully validated generation. A CSV pointer is derivative; reconciliation after DB commit never changes the DB outcome.

## Review Focus

- A repeated New York hour has two distinct UTC buckets; a nonexistent hour introduces no bucket (D4.1).
- An empty but fully evidenced bucket has coverage and no price; null sums and overflow cannot become zero or rounded values (D4.1).
- A future successor volume or missing delivery cutoff cannot make a root eligible (D4.2).
- An interrupted or ambiguously acknowledged commit cannot lead to a mixed publication or second generation (D4.3).

### D4.1 — Materialize calendar-aware aggregates and prove SQL/Java parity

**Files:** Create `trading-core:core/marketdata/{MarketFrame,SnapshotBar,BucketDefinition,BucketMembership,BucketMapping}.java`, `trading-market-data:marketdata/dataset/{CalendarBucketMapper,ReferenceCandleReducer}.java`, `trading-app:app/marketdata/SqlCandleMaterializer.java`, and `trading-app/src/main/resources/db/marketdata/V003__aggregate_buckets.sql`. Test `trading-app:app/marketdata/SqlCandleMaterializerTest.java`.

**Interfaces:** `CalendarBucketMapper.map(MarketDataMetadata metadata, Instant startInclusive, Instant endExclusive)` returns `BucketMapping` of definitions and contract/minute membership. `ReferenceCandleReducer.reduce(BucketMapping mapping, Stream<MinuteBar> bars)` returns ordered `List<SnapshotBar>` for verification. `SqlCandleMaterializer.materialize(DatasetId id, BucketMapping mapping)` persists coverage and bars for comparison. `SnapshotBar` includes stable contract identity, `MarketFrame`, start, actual end, availability, exact OHLCV, nullable optional sums, trading-date/week labels, coverage, and quality.

- [ ] Write `sqlMatchesJavaAcrossAllSevenFrames`, `repeatedAndMissingDstHoursUseUtcIdentity`, `holidayBreakAndEarlyCloseUseActualEnd`, `emptyEvidencedBucketHasNoCandle`, and `nullOptionalValueAndOverflowAreNotCoerced`. Use explicit known-answer rows as well as SQL/Java comparison.
- [ ] Run the focused `trading-app` check for `SqlCandleMaterializerTest`; expect red.
- [ ] Implement local-clock intraday grids, proposed NY 18:00 H4 alignment, D1 exchange dates, and Monday-based W1 labels. Persist definitions independently of observed rows. Group on generation, contract and bucket; check integral sums before `BIGINT` conversion. Compare values, keys, coverage, quality, actual end, and availability before attesting parity.
- [ ] Rerun the focused check on real TimescaleDB.
- [ ] Commit task files by path: `Materialize and reconcile all seven aggregate frames`.

### D4.2 — Calculate and persist the causal roll map

**Files:** Create `trading-core:core/marketdata/{RollDecision,RollPolicy}.java`, `trading-market-data:marketdata/dataset/CausalRollSelector.java`, `trading-app:app/marketdata/TimescaleRollStore.java`, and `trading-app/src/main/resources/db/marketdata/V004__roll_map.sql`. Test `trading-market-data:marketdata/dataset/CausalRollSelectorTest.java`.

**Interfaces:** `CausalRollSelector.select(MarketDataMetadata metadata, RollPolicy policy, Stream<SnapshotBar> closedDailyBars)` returns ordered `List<RollDecision>`. `TimescaleRollStore.save(DatasetId id, List<RollDecision> decisions)` stores effective/decision times, input evidence, reason or unavailability, and policy hash.

- [ ] Write `opensWithCompletedWarmupVolume`, `tieKeepsIncumbent`, `futureVolumeCannotChangeEarlierDecision`, and `mandatoryRollNeedsApprovedCutoffAndSuccessor`; explicitly fixture GC and no backward roll.
- [ ] Run the focused `trading-market-data` check for `CausalRollSelectorTest`; expect red.
- [ ] Select using only eligible contracts and complete prior sessions; enforce dated cutoffs and deterministic successor ordering. Persist unavailable decisions when evidence or suitable contracts are missing.
- [ ] Rerun the focused check. Exercise persistence through the publication check below.
- [ ] Commit task files by path: `Version causal futures roll decisions`.

### D4.3 — Publish once and recover uncertain outcomes

**Files:** Create `trading-core:core/marketdata/{SnapshotPublisher,SnapshotRepository,SnapshotHandle,SnapshotMetadata}.java` and `trading-app:app/marketdata/{TimescaleSnapshotPublisher,TimescaleSnapshotRepository}.java`; test `trading-app:app/marketdata/TimescaleSnapshotPublicationTest.java`.

**Interfaces:** `SnapshotPublisher.publish(StagedDataset stage, SnapshotMetadata metadata)` returns the committed `DatasetId` only after verifying generation attestations. `SnapshotRepository.openCurrent(String profileId)` and `open(DatasetId id)` return `SnapshotHandle`. The handle exposes `id()`, `metadata()`, `find(String contractId, MarketFrame frame, Instant startInclusive, Instant endExclusive)` as a closeable ordered `Stream<SnapshotBar>`, and `close()`. `SnapshotMetadata` carries generation and policy/content/calendar/roll identities, the contract and calendar metadata, and the ordered roll decisions.

- [ ] Write `readerSeesOldOrWholeNewGeneration`, `pinnedReaderKeepsOldGeneration`, `failedCommitPreservesCurrent`, `lostCommitAckResolvesAuthoritativeState`, and `missingAggregateOrRollAttestationBlocksCommit`.
- [ ] Run the focused `trading-app` check for `TimescaleSnapshotPublicationTest`; expect red.
- [ ] Verify staged M1, rights, strict coverage, archive lineage, seven-frame parity and roll attestations; publish and update `dataset_current` in one transaction. Reconcile by generation and profile after an uncertain result. Enforce authorization and published-state filtering for both open methods and reads.
- [ ] Rerun the focused check with fault injection and independent reader connections; run the reactor Java checks.
- [ ] Commit task files by path: `Publish verified TimescaleDB generations atomically`.
