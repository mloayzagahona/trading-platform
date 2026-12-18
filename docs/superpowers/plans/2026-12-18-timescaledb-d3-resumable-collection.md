# D3 — Resumable Four-Product Collection Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Draft for review. Reconcile with the maintainer's UML use-case specification before implementation.

**Goal:** Acquire an eligible NQ/ES/YM/GC M1 window from a Massive-compatible stub, then deliver an exact, recoverable staged generation.

**Architecture:** Separate window and contract discovery, the rate-limited provider adapter, and the durable archive/checkpoint runner. Hand verified rows to D2 and leave publication to D4.

**Tech Stack:** Java 25, Spring RestClient in `trading-app`, Bucket4j, monotonic test clock, NIO, local HTTP stub.

**Spec:** [Design and use cases](../specs/2026-12-18-timescaledb-market-data-poc-design.md), UC-02 and UC-06.2–06.3 (MD-001/003–008/013/025/026).

## Global Constraints

- Depends on [D2](2026-12-18-timescaledb-d2-m1-staging.md); inherit D1 conventions and checks. Use no real vendor data in tests.
- At least two calendar months ending at the latest common fully eligible session close, calculated using `asOf - 8h15m`. M1 pages have at most 50,000 rows. All HTTP attempts are at least 15 seconds apart, at most four per rolling 60 seconds.

## Review Focus

- A short page with a continuation still needs fetching, and an unknown dated schedule cannot be assumed (D3.1).
- An unsafe or repeated continuation must stop; a 70-second retry must also respect the global budget (D3.1).
- After a crash between archive and checkpoint, exact reprocessing is idempotent; changed overlaps cannot replace a published row (D3.2).

### D3.1 — Freeze the acquisition plan and enforce all request limits

**Files:** Create `trading-core:core/marketdata/{AcquisitionPlan,HistoricalMarketDataProvider,RawPage}.java`, `trading-market-data:marketdata/acquisition/AcquisitionPlanner.java`, and `trading-app:app/marketdata/{MassiveHistoricalProvider,PacedRequests}.java`; test `trading-app:app/marketdata/MassiveHistoricalProviderTest.java`.

**Interfaces:** `AcquisitionPlanner.freeze(Instant asOf, Duration warmup, HistoricalMarketDataProvider provider)` returns the immutable window and dated metadata. Provider methods `discover(DiscoveryQuery)`, `schedules(ScheduleQuery)`, and `fetch(MinuteQuery)` return `RawPage` with response bytes and independently validated continuation metadata; query records live on the provider interface. `PacedRequests.execute(Instant deadline, Supplier<RawPage>)` gates each outbound attempt, including retries.

- [ ] Write stub tests `freezesCommonTwoMonthWindow`, `unknownSessionFails`, `shortPageWithCursorContinues`, `rejectsForeignOrRepeatedCursor`, and `honorsRetryAfter70SecondsUnderSharedBudget`; assert 15-second spacing for eight attempts and no request after deadline.
- [ ] Run the focused `trading-app` check for `MassiveHistoricalProviderTest`; expect red.
- [ ] Implement strict discovery and dated schedule validation, permit ownership and restart cooldown, cursor/range validation, redacted diagnostics, and bounded retries. Keep the production origin fixed; inject the local stub transport in tests.
- [ ] Rerun the focused check.
- [ ] Commit task files by path: `Plan and pace Massive historical acquisition`.

### D3.2 — Archive, resume, and refresh without mutable snapshots

**Files:** Create `trading-market-data:marketdata/acquisition/{AcquisitionRunner,RawPageArchive,AcquisitionCheckpoint,RefreshWindow}.java`; test `trading-market-data:marketdata/acquisition/AcquisitionRunnerTest.java`.

**Interface:** `AcquisitionRunner.collect(AcquisitionPlan plan, DatasetId id)` sends verified canonical rows, metadata, and digest to `DatasetStager.stage(...)`. The same plan ID and generation ID resume an unfinished attempt. `RefreshWindow.forPlan(AcquisitionPlan next, AcquisitionPlan previous, Duration overlap)` determines deterministic reuse and refetch ranges.

- [ ] Write `crashAfterArchiveBeforeCheckpointIsIdempotent`, `expiredCursorRequeriesVerifiedRange`, `tamperedPageStopsResume`, `changedOverlapRequiresReview`, and `completeFixtureStagesFourProducts`.
- [ ] Run the focused `trading-market-data` check for `AcquisitionRunnerTest`; expect red.
- [ ] Write exact bytes and redacted lineage by hash, then force and atomically replace checkpoints. Verify hashes on restart, bound requery, normalize through D2, and record corrections as new-generation work rather than silently applying them. Run strict coverage before marking collection complete.
- [ ] Rerun the focused check and reactor Java checks.
- [ ] Commit task files by path: `Archive and resume provider pages and overlaps`.
