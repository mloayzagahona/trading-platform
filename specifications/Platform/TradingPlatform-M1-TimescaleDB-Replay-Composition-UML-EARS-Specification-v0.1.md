# TP-M1.3 Production TimescaleDB Replay Composition: UML + EARS Specification

## 0. Document metadata

`SPEC-M1-RPL-001` v0.1 **APPROVED** (audited and implemented; see the implementation plan and evidence links below). This specification formalizes task 3.5 of TP-M1.3: the production composition that runs the existing replay/backtesting runner under `trading.profile=timescaledb` against a pinned published snapshot read through the existing `TimescaleSnapshotRepository`, with trusted host composition inputs, hashed effective configuration, and fail-closed configuration when no pinned snapshot is supplied. It does not add a replay engine, an acquisition path, a publication path, or the TP-M1.5 baseline run.

| Attribute | Value |
|---|---|
| Specification ID | `SPEC-M1-RPL-001` |
| Version | 0.1 |
| Date | 2026-12-26 |
| Status | APPROVED |
| Milestone / task | TP-M1.3 — Bridge and warm, task 3.5 (production TimescaleDB replay composition) |
| Execution mode | Local `BACKTEST`. Synthetic fixtures in automated tests; optional operator-gated licensed replay is not executed by this specification. |
| Parent specification | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) |
| Related specifications | [SPEC-M1-PUB-001 publication](TradingPlatform-M1-Publication-UML-EARS-Specification-v0.1.md); [SPEC-M1-ACQ-001 production acquisition composition](TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md); [SPEC-M1-LCG-001 licensed certified generation](TradingPlatform-M1-Licensed-Certified-Generation-UML-EARS-Specification-v0.1.md) |
| Implementation plan | [4-task implementation plan](../../docs/superpowers/plans/2026-12-26-tp-m1-timescaledb-replay-composition.md) — executed; landing `d5b3f2f`; evidence: [task 3.5 evidence](../../docs/plans/2026-12-26-tp-m1.3-task-3.5-db-replay-evidence.md) |

| Source | Authority and evidence |
|---|---|
| S1 | Master M1 specification v0.1: `TP-M1-R12` (:399 pinned immutable dataset while a run is active), `TP-M1-R14` (:401 registry resolves restricted profile, validates and hashes effective configuration, isolated state), `TP-M1-R15` (:402 warmup prohibits entries and excludes warmup from financial metrics), `TP-M1-R16` (:403 completed frames published at one watermark after execution events and before new decisions), `TP-M1-R29` (:416 plugins independent of concrete provider/SQL/simulator), tests `T14`–`T17` and `T30` (:482–485, :498), §3.1 module integration (:124–141), §4.5 TimescaleDB snapshot (:183–197), §5.2 configuration contract (:216–267), §10 work package TP-M1.3 (:561). Authority: **Confirmed baseline** (approved milestone spec). |
| S2 | [TP-M1 plan](../../docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md): task 3.5 (:123 "wire the `trading.profile=timescaledb` composition to the pinned `TimescaleSnapshotRepository`/`SnapshotComposition`, effective profile/config hash, and existing replay runner with fail-closed configuration when no pinned snapshot is supplied — deliverable: production DB replay wiring plus Testcontainers integration test — verify: T14, T17, T30"), critical path (:147 `… 2.7 (G2) → 3.5 production replay composition → 5.1–5.3 (G4) …`), §TP-M1.3 (:179–183), and task 5.2's dependency on 3.5 (:136). Authority: **Confirmed** (approved plan). |
| S3 | Boundary notes in committed TP-M1.2 implementation records: DB-path watermark enforcement in production replay lands with task 3.5 ([task 2.5 execution plan](../../docs/plans/2026-12-23-tp-m1.2-tasks-2.4-2.6-execution-plan.md):132); T14's full reader-side enforcement lands with 3.5 ([task 2.7 implementation](../../docs/plans/2026-12-23-tp-m1.2-task-2.7-publication-implementation.md):385, :403); in-process M30/W1 replay aggregation is a watch item for 3.5 only ([execution plan](../../docs/plans/2026-12-23-tp-m1.2-tasks-2.4-2.6-execution-plan.md):136, [plan](../../docs/plans/2026-12-22-tp-m1.2-tasks-2.4-2.6-implementation.md):74). Authority: **Confirmed** (committed records). |
| S4 | [TP-M1 preflight evidence](../../docs/plans/2026-12-21-tp-m1-preflight-evidence.md): installed property surface (§2.1, :38–47), §5.2 overlay gap resolution (:49–57: effective config is installed native defaults + `forInstrument` injection; registry rejects overlay keys with no installed channel), TTFM native defaults (§2.3, :59–83). Authority: **Confirmed** (committed evidence). |
| S5 | Installed shipped code: `TradingApplication` (`trading-app/src/main/java/com/melg/trading/app/TradingApplication.java:56–93`, `:147–235`), `DatabaseProfileConfiguration` (:22–48, :85–90), `DatabaseProfileProperties`, `SnapshotProfileConfiguration` (:25–48, :68–86), `SnapshotComposition` (:15–42), `TimescaleSnapshotRepository` (:17–79), `SnapshotBarSource` (:21–83), `SnapshotAccess` (:21–93), `OriginRevocationGate`, `ReplayConfiguration` (:47–99), `ReplaySnapshotConfiguration`, `StrategyConfiguration`, `BacktestingConfiguration`, `EffectiveConfig` (:25–152), `SessionBarAggregator` (:28–75), `BacktestingEngine` (:33–103), `ManifestRenderer` (:21–92), `SnapshotMetadata`, `SnapshotHandle`, `InputIdentities`, `InstrumentFacts`, `TradingSessionCalendar`. Authority: **Confirmed-as-implemented** (observed on `main` at `6d4c495`). |
| S6 | [G2 certified snapshot evidence](../../docs/plans/2026-12-25-tp-m1-g2-certified-snapshot-evidence.md): published dataset `21662925-dca5-4ce8-b615-ae94bebad7b4`, profile `tp-m1`, current pointer live, committed evidence true; G2 PASS 2026-12-25. Authority: **Confirmed**; context for the later TP-M1.5 run, not a precondition for this spec's synthetic verification. |
| S7 | 2026-12-24 rights-ceremony removal ruling and implementation evidence: `OriginRevocationGate` enforces origin authenticity and revocation; publication evidence era v3 with `(reference, source, account)`; `SPEC-M1-LCG-001` Part 1 retired; `SnapshotComposition` has six components (`datasetScopes`, `profileScopes`, `gate`, `trustedPlans`, `acquisitionRoot`, `clock`). Authority: **Confirmed**. |
| S8 | D5 pinned replay plan and implementation (`docs/superpowers/plans/2026-12-20-timescaledb-market-data-d5-pinned-replay.md`; `ResearchReplayRunner`, `CanonicalCsvSnapshotRepository`, `PinnedSnapshotReplay`; `CsvDbBacktestParityTest`, `ResearchReplayParityTest`): existing pinned read/replay infrastructure and CSV↔DB parity evidence. Authority: **Confirmed-as-implemented**. |

Assumptions: (a) "pinned snapshot" means one explicit published dataset identity supplied by the operator and opened through `SnapshotRepository.open(DatasetId)`, never a current-pointer lookup; (b) "existing replay runner" means the existing P4 `BacktestingEngine` → `ReplayCoordinator` → `ReplaySnapshotConfiguration` / `StrategyConfiguration` composition plus its artifacts and `effective-config.yaml`; (c) automated tests use synthetic fixtures and the pinned local TimescaleDB Testcontainers image.

## 1. Use Case Definition

### 1.1 Name and brief description

**UC-M1RPL-001 — Replay a pinned published TimescaleDB snapshot through the production replay composition.** Under `trading.profile=timescaledb` and the reader role, the operator supplies a complete pinned replay configuration (explicit dataset id, profile id, contract, range, timeframes, metadata/calendar inputs, results directory, trusted scope labels) plus the existing backtesting and strategy settings. The platform composes the production DB replay path over `TimescaleSnapshotRepository`/`SnapshotBarSource`, runs the existing P4 replay and backtesting pipeline, emits the standard artifacts and hashed `effective-config.yaml`, and fails closed when the pinned snapshot or trusted composition inputs are absent or invalid.

### 1.2 Primary actor

Operator (maintainer) — supplies the local reader connection, the pinned dataset id and replay configuration, and runs the CLI.

### 1.3 Supporting actors

- Existing replay runner components: `BacktestingEngine`, `ReplayCoordinator`, `ReplaySnapshotConfiguration`, `StrategyConfiguration`, `EffectiveConfig`, `SessionBarAggregator`.
- Local TimescaleDB reader role (`market_data_reader`) through `TimescaleSnapshotRepository`.
- Pinned synthetic or licensed snapshot generation (`SnapshotMetadata`/`SnapshotHandle`); no vendor network call is made by replay.

### 1.4 System boundary

The `trading-app` Spring composition root and application adapters: `TradingApplication` configuration validation, `DatabaseProfileConfiguration`, `SnapshotProfileConfiguration`, `SnapshotComposition`, `TimescaleSnapshotRepository`, `SnapshotBarSource`, `SnapshotAccess`, `RevocationGate`, `ReplayConfiguration`/replay runner, `EffectiveConfig`, and the reporting pipeline. Strategy, analysis, core, and backtesting module contracts are unchanged.

### 1.5 Trigger

WHEN the operator starts the CLI with `trading.profile=timescaledb` and a complete pinned replay configuration, the platform shall execute UC-M1RPL-001.

### 1.6 In scope / out of scope

**In scope:** activation and strict validation of pinned replay configuration under `trading.profile=timescaledb`; reader-role-only enforcement; pinned dataset binding by explicit id; production `SnapshotComposition` trusted inputs; replay `BarSource` and in-process aggregation; reuse of the existing replay/backtesting runner and artifacts; effective profile/config hash emission; warmup and complete-watermark causal semantics on the DB path; fail-closed lack of pinned snapshot or trusted inputs; revocation abort behavior; sanitized diagnostics; Testcontainers integration test covering T14, T17, T30.

**Out of scope:** acquisition, staging, certification, aggregate attestation, publication, pointer update, purge (tasks 1.x/2.x); `TimescaleSnapshotRepository`/publisher internals (D4, unless a defect is surfaced and reported); new analysis/strategy rules; new schema or migrations; warmup-readiness calculation (task 2.3); the TP-M1.5 November baseline run or any G4/G5/G6 evidence (tasks 5.x/6.x); broker/paper/live routes; any licensed network call.

### 1.7 Dependencies

Local TimescaleDB v2.23.1 migrated to V009 with a PUBLISHED generation and the reader role; pinned synthetic fixtures for automated tests; existing offline replay config path unchanged; Docker/Testcontainers for the integration tests.

## 2. Flow of Events

### 2.1 Basic flow

Associated requirement IDs in brackets; diagram `SEQ-M1RPL-001` in §2.4.

1. The operator starts the CLI with `trading.profile=timescaledb`, `trading.database.*` for the reader role, and a complete pinned replay configuration.
2. [REQ-M1RPL-001] The initializer validates the replay configuration and composes the production DB replay path for the reader role.
3. [REQ-M1RPL-005] The platform validates the database readiness for the reader role and opens the pinned dataset through `SnapshotRepository.open(DatasetId)`, never through `openCurrent`.
4. [REQ-M1RPL-007] The production host composition provides trusted `SnapshotComposition` inputs (profile and dataset scopes bounded by the configured range, origin/revocation gate, clock) so `SnapshotAccess` can authorize `REPLAY` access for the pinned dataset.
5. [REQ-M1RPL-008] `SnapshotBarSource` streams the pinned dataset's M1 bars for the configured contract and range in stable start order through the `BarSource` SPI.
6. [REQ-M1RPL-009] `SessionBarAggregator` derives the configured higher frames from M1 using the pinned calendar; the existing replay runner processes events in causal order.
7. [REQ-M1RPL-010] The registry resolves the restricted profile and capabilities, validates configuration, and the runner writes the standard run artifacts plus the hashed `effective-config.yaml` into the run directory.
8. [REQ-M1RPL-011/012] Warmup bars run with entries disabled and without ledger/metric effects; at each base close the complete watermark is published after eligible execution events and before new decisions.
9. [REQ-M1RPL-013] The run completes with the standard `ReplayCompleted`/`RunDirectory` console lines and standard run artifacts.

### 2.2 Alternative flows

- **AF-M1RPL-01 — Readiness-only `timescaledb` profile.** WHEN no pinned replay configuration is supplied, the profile remains the existing readiness command (`DatabaseReady profile=timescaledb`, exit 0) and does not start replay (REQ-M1RPL-003).
- **AF-M1RPL-02 — Legacy snapshot replay without backtesting settings.** If the existing P4 path supports a replay-only mode, the DB composition may use the same `ReplayCoordinator` path without `trading.backtesting` when the operator supplies the pinned replay configuration; otherwise the backtesting configuration is required (see §11 open decision OD-M1RPL-01 and REQ-M1RPL-009).
- **AF-M1RPL-03 — Zero enabled strategies.** A replay with no enabled strategies completes with zero intents/orders and no disabled outputs (REQ-M1RPL-010/015; T15/T30/E08).
- **AF-M1RPL-04 — Warmup boundary absent.** With no `evaluation-start`, the full range evaluates, matching the offline path (REQ-M1RPL-011).

### 2.3 Unwanted behavior / exception flows

- **EX-M1RPL-01 — Missing/invalid pinned snapshot configuration.** IF replay settings are present without a non-blank pinned dataset id or with any required replay field missing or invalid, THEN startup fails before opening any market-data source or database connection with a sanitized diagnostic and non-zero exit (REQ-M1RPL-002).
- **EX-M1RPL-02 — Non-reader role.** IF replay is requested with a role other than `market_data_reader`, THEN startup rejects the configuration before opening any snapshot (REQ-M1RPL-004).
- **EX-M1RPL-03 — Missing trusted composition inputs.** IF the production composition lacks trusted scope/gate inputs, THEN `SnapshotAccess` fails closed with denied access and no data is read (REQ-M1RPL-007).
- **EX-M1RPL-04 — Pointer move during run.** IF the profile's current pointer changes while a run is active, THEN the run continues on its pinned dataset id and never switches datasets (REQ-M1RPL-005).
- **EX-M1RPL-05 — Revocation during run.** IF the pinned dataset becomes revoked or unauthorized while the run is active, THEN the next authorized read aborts the run with a sanitized `DATA_ACCESS_DENIED`-class failure and the run is not reported successful (REQ-M1RPL-006).
- **EX-M1RPL-06 — Invalid snapshot bar.** IF a bar streamed from the pinned dataset is not a valid replayable M1 bar (wrong frame/contract, invalid availability, `INVALID` or `UNKNOWN_GAP` quality), THEN the replay fails closed with the existing sanitized snapshot error (REQ-M1RPL-008).
- **EX-M1RPL-07 — Runner or report failure.** IF replay, analysis, strategy, or reporting fails fatally, THEN the run is reported `FAILED` with sanitized diagnostics and no successful result publication (REQ-M1RPL-014).

### 2.4 Sequence diagrams

`SEQ-M1RPL-001` — Production pinned DB replay.

```mermaid
sequenceDiagram
    actor O as Operator
    participant App as TradingApplication
    participant DbCfg as DatabaseProfileConfiguration
    participant Repo as TimescaleSnapshotRepository
    participant Access as SnapshotAccess
    participant Source as SnapshotBarSource
    participant Agg as SessionBarAggregator
    participant Engine as BacktestingEngine
    participant Out as Run directory

    O->>App: timescaledb profile + pinned replay config + trading.backtesting/strategies
    App->>DbCfg: validate replay config (fail closed if pin missing)
    App->>DbCfg: compose database readiness + reader DataSource
    App->>Access: trusted SnapshotComposition (scopes, gate, clock)
    App->>Engine: replay runner + BarSource + aggregation + effective config
    Engine->>Repo: open(DatasetId pin) once
    Repo->>Access: requireDataset(REPLAY, id)
    Access-->>Repo: authorized scope + revocation/origin gate
    Engine->>Source: open() M1 stream for pinned id, contract, range
    Source->>Repo: open(pin) + find(contract, M1, start, end)
    Source-->>Engine: ordered M1 bars
    Engine->>Agg: derive configured frames
    Agg-->>Engine: complete frames at watermark
    Engine->>Out: run-manifest.json, events, signals, orders, fills, trades, equity, results, effective-config.yaml
```

`SEQ-M1RPL-002` — Fail-closed missing pin / revocation.

```mermaid
sequenceDiagram
    actor O as Operator
    participant App as TradingApplication
    participant Repo as TimescaleSnapshotRepository
    participant Access as SnapshotAccess

    alt missing/invalid pinned snapshot config
        O->>App: timescaledb profile + partial replay settings
        App-->>O: startup rejected before source/DB open (sanitized)
    else revocation during active run
        O->>App: valid pinned replay
        App->>Repo: open(DatasetId pin)
        Repo->>Access: requireDataset(REPLAY, id)
        Access-->>Repo: allowed
        Access->>Access: revocation becomes active (DB state)
        Repo-->>App: next read denied (DATA_ACCESS_DENIED)
        App-->>O: run aborted, no successful result publication
    end
```

## 3. Special Requirements

- **Determinism and causality.** The DB path SHALL use the same UTC instants, deterministic ordering, and complete-watermark semantics as the offline path (S1 `TP-M1-R16`, T17).
- **Read-only replay.** The replay composition SHALL use only `REPLAY` authorizations; it SHALL NOT write market data or publication state.
- **Sanitization.** Failure diagnostics SHALL NOT include DB passwords, SQL text, raw exception causes, or credential values; existing `MarketDataInputException` / `SnapshotException` categories and messages are the convention.
- **Resource bounds.** The replay SHALL read only the configured contract and range through the pinned snapshot handle and close the handle and streams on success and failure.
- **Local-only.** The replay uses loopback TimescaleDB only; no provider or network calls occur during replay.

## 4. Preconditions

- Local TimescaleDB (pinned image) is running and migrated; a PUBLISHED snapshot exists for the configured profile/dataset in the local database when an integration replay runs.
- The reader role credentials are supplied externally (`MARKET_DATA_DB_PASSWORD`); no password is stored in configuration or logs.
- The operator supplies the complete pinned replay configuration, including an explicit dataset id, contract, range, timeframes, results directory, metadata/calendar inputs, and trusted scope labels (source/account) for the host composition.
- Enabled strategies/analysis providers resolve through existing registry validation; unknown or unsupported configuration keys are rejected.

## 5. Postconditions

**Success guarantees:** the run directory contains the standard P4 artifacts and `effective-config.yaml` with `effective-config-hash`; the run identity records the pinned dataset id, snapshot digests, calendar identity, contract, range, and semantic configuration; console output includes the standard `Snapshot watermark=…` and `ReplayCompleted orders=…` lines, plus `RunDirectory=…` for backtesting-enabled runs (the legacy coordinator path prints no `RunDirectory` line).

**Failure guarantees:** missing/invalid pinned configuration fails before any source or DB open; missing trusted composition inputs deny access; revocation aborts the run; failures are sanitized and no successful result is published.

**Minimum guarantees:** `trading.profile=offline` behavior and `timescaledb` readiness-only behavior are unchanged; no schema migration is introduced by this change.

## 6. Extension Points

- **EP-M1RPL-01 — TP-M1.5 November baseline run.** The baseline run (task 5.2) consumes this production DB replay composition; its frozen configuration, lifecycle, report set, and G4 evidence are outside this specification.
- **EP-M1RPL-02 — Licensed replay.** Running this composition against the G2 published dataset is operator-gated and requires separate authorization; this specification verifies synthetically.

## 7. Business Rules and Invariants

| ID | Rule | Provenance |
|---|---|---|
| BR-M1RPL-01 | A DB replay run pins exactly one immutable dataset identity; the current pointer is never consulted during a run. | Confirmed (S1 R12, T14; S2 task 3.5) |
| BR-M1RPL-02 | Replay under `timescaledb` requires the reader operational role; writer role runs readiness/acquisition/publication only. | Derived from installed role-scoped `SnapshotProfileConfiguration` and plan task 3.5 reader semantics |
| BR-M1RPL-03 | The production host composition must supply trusted `SnapshotComposition` inputs; absent inputs fail closed (never trust snapshot metadata as authority). | Confirmed (S5 `SnapshotComposition.failClosed`, `SnapshotProfileConfiguration`; S1 §4.5) |
| BR-M1RPL-04 | The offline profile and readiness-only `timescaledb` behavior remain unchanged; there is no CSV/offline fallback under `timescaledb`. | Confirmed (S5 `DatabaseProfileConfiguration` rejection and `TradingApplication` profile split; S2 task 3.5) |
| BR-M1RPL-05 | Effective configuration is installed native defaults plus `forInstrument` injection (`contractId`, `tickSize`, `quantity`); no overlay settings channel exists. | Confirmed (S4 :49–57; S5 `EffectiveConfig`) |
| BR-M1RPL-06 | Higher frames are derived in-process from M1 using the pinned calendar and configured `Timeframe` labels; the installed `Timeframe` enum supports `1m`, `5m`, `15m`, `1h`, `4h`, `1d` only. | Confirmed-as-implemented (S5 `Timeframe`, `SessionBarAggregator`); watch item S3 |
| BR-M1RPL-07 | The DB replay emits the same artifact schema and effective-config hash as the offline P4 path; no new artifact schema is introduced. | Confirmed (S2 deliverable, S3 boundary; S5 `ManifestRenderer`, `EffectiveConfig`) |
| INV-M1RPL-01 | For identical pinned M1 input and configuration, the DB and CSV replay paths produce equivalent domain events and canonical results. | Confirmed (S1 T30; S5 `CsvDbBacktestParityTest`) |

## 8. Domain and Interface Contracts

### 8.1 Pinned replay configuration (logical fields — adopted implementation mapping)

A complete pinned replay configuration supplies: explicit dataset id (UUID), profile id (e.g. `tp-m1`), contract id, start and end instants (offset-bearing, minute-aligned, start < end), configured timeframes (subset of installed `Timeframe` labels), results directory (existing writable directory), instrument metadata path, calendar path and calendar revision, plus declared source and account labels used only to construct trusted `SnapshotComposition` scopes. The existing `trading.backtesting.*` and `trading.strategies.*` surfaces provide run settings and enabled profiles.

Property mapping (adopted; implemented in `TimescaleReplayProperties`): a dedicated `trading.replay.*` namespace under `trading.profile=timescaledb`, bound and strictly key-checked in the initializer alongside `trading.database.*`; `trading.market-data.*` remains the offline CSV-only surface and continues to be rejected for `timescaledb`.

### 8.2 Trusted `SnapshotComposition` contract

The production reader composition shall provide:

- profile scope for the configured profile id: `REPLAY`, `inputReference = profile id`, declared `source` and `account`, `plannedRange = [start, end)`, null dataset id (matching `SnapshotAccess.requireProfile` validation);
- dataset scope for the pinned dataset id: `REPLAY`, non-blank `inputReference`, declared `source` and `account`, `datasetId = pinned id`, null planned range (matching the `OriginRevocationGate` scope validation: exactly one of `datasetId` and `plannedRange` is non-null, and `SnapshotAccess.requireDataset` requires `resolved.datasetId = pinned id`);
- a `DataAccessGate` (`OriginRevocationGate` with a trusted `InputOriginVerifier` and the database-backed `RevocationGate` for the reader role) that verifies origin authenticity and checks revocation on every protected access;
- `clock` used for revocation/gate evaluation; `trustedPlans` and `acquisitionRoot` may remain the fail-closed/reader-unused values because replay performs no publication or lineage verification.

### 8.3 Snapshot bar source contract

`SnapshotBarSource` binds `SnapshotRepository`, pinned `DatasetId`, contract id, and `[from, to)` range; `open()` streams `MarketFrame.M1` bars ordered by start and maps each bar to `CandleBar` with `Timeframe.MINUTE_1`, rejecting non-M1, wrong-contract, invalid-availability, `INVALID`, and `UNKNOWN_GAP` bars with `MD_SNAPSHOT_INVALID`; truncated/partial-range bars are marked truncated.

### 8.4 Effective configuration artifact

`effective-config.yaml` renders the restricted profile instance (installation defaults plus `forInstrument` injection) deterministically with a trailing `effective-config-hash` SHA-256 over the canonical body; the file is written atomically into the run directory exactly as on the offline P4 path.

### 8.5 Error catalog

| Condition | Expected behavior |
|---|---|
| Missing/blank pinned dataset id with replay settings present | Startup rejection with a sanitized property diagnostic; no DB/source open |
| Invalid/unknown replay property, timeframe, range, or path | Startup rejection with sanitized property diagnostic |
| Non-reader role with replay settings | Startup rejection before snapshot open |
| Absent trusted scopes/gate | `DATA_ACCESS_DENIED` on protected access (fail closed) |
| Revoked dataset during run | Sanitized `DATA_ACCESS_DENIED` abort; no successful run publication |
| Invalid snapshot bar | Sanitized `MD_SNAPSHOT_INVALID` failure; run marked failed |
| Fatal analysis/strategy/report failure | Sanitized `FAILED` run with diagnostic; no success publication |

## 9. Acceptance Scenarios

| AC ID | Requirement(s) | Given / When / Then |
|---|---|---|
| AC-M1RPL-001 | REQ-M1RPL-001 | Given `trading.profile=timescaledb`, reader role, a PUBLISHED synthetic snapshot in the Testcontainers DB, and a complete pinned replay configuration; when the CLI starts; then the production DB composition runs the existing replay runner over the pinned snapshot and exits 0 with standard artifacts and console completion lines. |
| AC-M1RPL-002 | REQ-M1RPL-002 | Given `trading.profile=timescaledb` and replay settings present but no pinned dataset id (or a missing required replay field); when startup runs; then it fails before opening a database connection or market-data source with a sanitized diagnostic. |
| AC-M1RPL-003 | REQ-M1RPL-003 | Given `trading.profile=timescaledb` with only `trading.database.*`; when readiness runs; then behavior is unchanged (`DatabaseReady profile=timescaledb`, exit 0) and no replay runner starts. |
| AC-M1RPL-004 | REQ-M1RPL-004 | Given `trading.profile=timescaledb`, writer role, and a complete pinned replay configuration; when startup runs; then replay is rejected before any snapshot is opened. |
| AC-M1RPL-005 | REQ-M1RPL-005 | Given an active pinned DB replay and a pointer move to a newer PUBLISHED dataset; when the reader advances; then it keeps the originally pinned dataset id and never switches datasets. |
| AC-M1RPL-006 | REQ-M1RPL-006 | Given an active pinned DB replay; when the dataset is revoked mid-run; then the next read aborts with a sanitized access-denied failure and no successful result is reported. |
| AC-M1RPL-007 | REQ-M1RPL-007 | Given the `timescaledb` profile with no host `SnapshotComposition` inputs; when a snapshot read is attempted; then `SnapshotAccess` denies access (fail closed) and no rows are read; a complete host composition authorizes the pinned scope only. |
| AC-M1RPL-008 | REQ-M1RPL-008 | Given a valid pinned snapshot containing M1 bars for the contract/range; when the DB `BarSource` opens; then bars are returned in stable start order and non-replayable M1 bars fail with the existing sanitized snapshot error. |
| AC-M1RPL-009 | REQ-M1RPL-009 | Given a pinned snapshot and configured `1m,5m,15m,1h,4h,1d` timeframes; when the DB replay runs; then the existing replay/backtesting engine produces `run-manifest.json`, `events.jsonl`, `signals.csv`, `rejected-signals.csv`, `orders.csv`, `fills.csv`, `trades.csv`, `equity-curve.csv`, `backtest-results.json`, and `effective-config.yaml`. |
| AC-M1RPL-010 | REQ-M1RPL-010 | Given the restricted TTFM profile enabled in a DB replay; when the run starts; then `effective-config.yaml` is written with the deterministic body and valid SHA-256 `effective-config-hash`, and unknown/no-channel overlay keys are rejected. |
| AC-M1RPL-011 | REQ-M1RPL-011 | Given a DB replay with an `evaluation-start` warmup boundary; when warmup bars close; then zero orders and zero financial contributions occur before the boundary while causal state is preserved for the first post-boundary evaluation. |
| AC-M1RPL-012 | REQ-M1RPL-012 | Given base and configured higher frames close together with a working order; when the base interval closes; then the complete watermark and eligible execution events precede new decisions, no incomplete frame is published, and truncated/partial bars are excluded from strict patterns. |
| AC-M1RPL-013 | REQ-M1RPL-013 | Given a completed DB replay; when the run identity is inspected; then it records the pinned dataset id, snapshot content/digest, calendar identity/digest, contract id, range, and semantic configuration; a repeated run on identical pinned input is deterministic. |
| AC-M1RPL-014 | REQ-M1RPL-014 | Given a fatal analysis or reporting failure during a DB replay; when the run fails; then `run-manifest.json` reports `FAILED` with a sanitized diagnostic, no successful result is published, and no credential or raw SQL leaks. |
| AC-M1RPL-015 | REQ-M1RPL-015 | Given equivalent pinned synthetic M1 input for CSV and DB paths; when both replay; then domain events and canonical results are equivalent, adding the DB provider requires no core changes, and a disabled strategy emits no intents (T17/T30). |
| AC-M1RPL-016 | REQ-M1RPL-003, REQ-M1RPL-014 | Given `trading.profile=offline` synthetic fixtures; when the existing replay smoke runs after this change; then behavior is unchanged (network-disabled smoke green, artifacts unchanged). |

## 10. Traceability & Verification Matrix

| Requirement ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
|---|---|---|---|---|---|
| REQ-M1RPL-001 | S2 task 3.5; S1 R14 | BF-1/2 | SEQ-M1RPL-001 | AC-M1RPL-001, 003 | Integration test (Testcontainers) + CLI test |
| REQ-M1RPL-002 | S2 task 3.5 ("fail-closed configuration when no pinned snapshot is supplied") | EX-M1RPL-01 | SEQ-M1RPL-002 | AC-M1RPL-002 | Unit + CLI startup test |
| REQ-M1RPL-003 | S2 task 3.5; S5 `DatabaseProfileConfiguration` | AF-M1RPL-01 | N/A (readiness-only) | AC-M1RPL-003, 016 | Existing startup tests + new regression |
| REQ-M1RPL-004 | Derived (S5 reader/writer beans; BR-M1RPL-02) | EX-M1RPL-02 | N/A (construction rejection) | AC-M1RPL-004 | Unit/startup test |
| REQ-M1RPL-005 | S1 R12, T14; BR-M1RPL-01 | BF-3, EX-M1RPL-04 | SEQ-M1RPL-001/002 | AC-M1RPL-005 | Integration test (pointer move) |
| REQ-M1RPL-006 | S1 R12/R13, T14; S7 | EX-M1RPL-05 | SEQ-M1RPL-002 | AC-M1RPL-006 | Integration test (revocation) |
| REQ-M1RPL-007 | S5 `SnapshotComposition.failClosed`, `SnapshotAccess`; S7 | BF-4, EX-M1RPL-03 | SEQ-M1RPL-001 | AC-M1RPL-007 | Unit + integration test |
| REQ-M1RPL-008 | S2 task 3.1/3.4; S5 `SnapshotBarSource` | BF-5, EX-M1RPL-06 | SEQ-M1RPL-001 | AC-M1RPL-008 | Unit/integration test |
| REQ-M1RPL-009 | S2 task 3.5; S1 T17, T30; S5 `BacktestingEngine` | BF-6/9 | SEQ-M1RPL-001 | AC-M1RPL-009, 015 | Integration test + parity test |
| REQ-M1RPL-010 | S1 R14, S4 :49–57; S5 `EffectiveConfig` | BF-7 | SEQ-M1RPL-001 | AC-M1RPL-010 | Integration test + manifest/artifact assertions |
| REQ-M1RPL-011 | S1 R15, T16 | BF-8, AF-M1RPL-04 | SEQ-M1RPL-001 | AC-M1RPL-011 | Integration test (warmup boundary) |
| REQ-M1RPL-012 | S1 R16, T17; S3 boundary note | BF-8 | SEQ-M1RPL-001 | AC-M1RPL-012 | Integration test (ordered events/watermark) |
| REQ-M1RPL-013 | S1 §9/§10 evidence; S5 `ManifestRenderer`; S6 context | BF-7/9 | N/A (artifact inspection) | AC-M1RPL-013 | Integration test + artifact inspection |
| REQ-M1RPL-014 | S1 R27/R30; S5 sanitized error conventions | EX-M1RPL-07 | SEQ-M1RPL-002 | AC-M1RPL-014, 016 | Fault-injection test |
| REQ-M1RPL-015 | S1 R29, T30, E08 | AF-M1RPL-03 | N/A (architecture/parity) | AC-M1RPL-015 | ArchUnit + parity/zero-order test |

## 11. Quality Gate

- Structure: PASS — six-section use case core, numbered flows, stable IDs, sections 0–11 present.
- Requirement atomicity and coverage: PASS — each REQ-M1RPL has a source note, EARS pattern, and at least one acceptance scenario/verification method.
- Diagrams: PASS (text review only; rendering not executed).
- Terminology: PASS — `pinned dataset id`, `SnapshotComposition`, `SnapshotBarSource`, `effective-config.yaml`, `complete watermark`, `warmup` consistent with S1/S5.
- Audit performed 2026-12-26 (spec-audit-plan pipeline): file/line anchors and behavioral claims checked against disk; 0 Critical / 0 High findings; 4 Medium + 2 Low fixed before implementation ([evidence](../../docs/plans/2026-12-26-tp-m1.3-task-3.5-db-replay-evidence.md)).
- Decisions (open at draft; resolved by the plan and implementation):
  - **OD-M1RPL-01 (Resolved).** `trading.backtesting` is required: the initializer binds `BacktestingProperties` and fails closed without it ("timescaledb replay requires trading.backtesting settings"), the minimal valid path consistent with `EffectiveConfig.resolve`.
  - **OD-M1RPL-02 (Resolved).** Namespace fixed to `trading.replay.*` with strict kebab-case key validation (`TimescaleReplayProperties.PREFIX`/`KNOWN_KEYS`, `rejectUnknownKeys` in `DatabaseProfileConfiguration.installReplay`); `trading.market-data.*` remains the offline-only surface.
  - **OD-M1RPL-03 (Resolved).** Run identity maps `snapshot.m1LogicalDigest` to `InputIdentities.csvSha256` (the DB path has no CSV file), host instrument-metadata and calendar file hashes to `instrumentMetadataSha256`/`calendarSha256`, and `calendar.version()` to `calendarVersion`; snapshot `contentDigest`/`m1LogicalDigest` are additionally recorded in `semanticConfiguration`. No artifact schema change (BR-M1RPL-07).
  - **OD-M1RPL-04 (Resolved).** Smallest composition: the runner opens the pinned handle once for metadata/identity, and `SnapshotBarSource` opens its own handle per `open()` through the explicit pin; both preserve BR-M1RPL-01.
