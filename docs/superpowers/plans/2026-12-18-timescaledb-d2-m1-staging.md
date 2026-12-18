# D2 — Exact, Recoverable M1 Staging Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Draft for review. Reconcile with the maintainer's UML use-case specification before implementation.

**Goal:** Stage synthetic canonical M1 in TimescaleDB with exact CSV/DB parity and reproducible restart behavior.

**Architecture:** Validate a typed canonical stream before COPY; verify stored rows independently before marking the stage ready. All staged data stays invisible to public reads.

**Tech Stack:** Java 25, Commons CSV, NIO, PostgreSQL JDBC COPY, Flyway, Testcontainers.

**Spec:** [Design and use cases](../specs/2026-12-18-timescaledb-market-data-poc-design.md), UC-03, UC-05.2, UC-06.1 (MD-008/009/011/012/019/028/029).

## Global Constraints

- Depends on [D1](2026-12-18-timescaledb-d1-local-readiness.md); inherit its path conventions, Java checks, authorization rules, and module boundaries.
- Canonical row keys use contract, timeframe, and UTC start; staged DB keys also carry generation. Preserve exact decimals, `long` counts, and null separately from zero. No current pointer is written in D2.

## Review Focus

- Identical repeated rows collapse; different nullable fields at the same key conflict (D2.1).
- Unknown open minutes block strict coverage; affirmed no-trade affects coverage without emitting a bar (D2.1).
- A COPY interruption and a tampered stage cannot create duplicate rows or expose a dataset (D2.2).

### D2.1 — Define exact M1, schedule evidence, and canonical artifacts

**Files:** Create `trading-core:core/marketdata/{DatasetId,MinuteBar,MarketDataMetadata,CoverageAssessment}.java` and `trading-market-data:marketdata/dataset/{CanonicalM1,MinuteCoverage}.java`; test `trading-market-data:marketdata/dataset/CanonicalM1Test.java`.

**Interfaces:** `CanonicalM1.write(Path, Stream<MinuteBar>, MarketDataMetadata)` returns the canonical logical digest; `CanonicalM1.open(Path, MarketDataMetadata)` returns an ordered, closeable `Stream<MinuteBar>`. `MinuteCoverage.assess(MarketDataMetadata, Stream<MinuteBar>)` returns observed/no-trade/unknown counts and issues. Metadata includes contract ticks, versioned ordered product intervals, and affirmative no-trade evidence. `MinuteBar` carries contract, UTC start, exact OHLC, volume, and nullable dollar volume/trade count; end is start plus one minute.

- [ ] Write `preciseDecimalAndNullRoundTrip`, `equalDuplicateCollapsesButNullVersusZeroConflicts`, `invalidTickOrOverflowIsRejected`, and `closedAndProvenNoTradeAreNotUnknown`; compare independent known-answer rows and counts.
- [ ] Run the focused `trading-market-data` check for `CanonicalM1Test`; expect red.
- [ ] Implement v0.1 canonical layout, stable sorted serialization and logical hash, tick/range/session checks, checked integral values, and durable file write before exposing the artifact. Reject an unknown eligible minute from strict scope.
- [ ] Rerun the focused check.
- [ ] Commit task files by path: `Define canonical exact M1 dataset artifacts`.

### D2.2 — COPY, attest, and reconcile the stage

**Files:** Create `trading-core:core/marketdata/{StagedDataset,DatasetStager}.java`, `trading-app/src/main/resources/db/marketdata/V002__m1_staging.sql`, and `trading-app:app/marketdata/TimescaleM1Stager.java`; test `trading-app:app/marketdata/TimescaleM1StagerTest.java`.

**Interfaces:** `DatasetStager.stage(DatasetId id, Stream<MinuteBar> bars, MarketDataMetadata metadata, String digest)` returns `StagedDataset` with ID, digest and verified coverage. `DatasetStager.reconcile(DatasetId id, String digest)` returns a stage only if it is verifiably complete, otherwise an explicit resumable or quarantined outcome.

- [ ] Write real-DB tests `copyPreservesDigestIncludingNulls`, `interruptedCopyCanRetrySameId`, `wrongDigestQuarantinesStage`, and `readerCannotReadStagingOrBaseTables`.
- [ ] Run the focused `trading-app` check for `TimescaleM1StagerTest`; expect red.
- [ ] Implement generation-keyed staging and an M1 hypertable using `TIMESTAMPTZ`, unrestricted `NUMERIC`, and `BIGINT`. Recompute the logical digest by streaming stored rows; persist only a matching attestation. Serialize same-generation writes and reconcile ambiguous retries by ID and digest.
- [ ] Rerun the focused check with the DB container, then run the reactor Java checks.
- [ ] Commit task files by path: `Stage canonical M1 with checked COPY and recovery`.
