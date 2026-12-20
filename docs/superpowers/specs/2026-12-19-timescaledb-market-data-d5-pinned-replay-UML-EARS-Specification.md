# D5 — Pinned CSV and TimescaleDB replay: UML + EARS specification

## 0. Document metadata

| Field | Value |
|---|---|
| Specification | `SPEC-MDR-001` |
| Version | `0.1` |
| Status | **READY_FOR_REVIEW** — draft decisions and proposed technical parameters applied; maintainer review pending |
| Scope | D5 of the v0.2 market-data POC; local `BACKTEST` only; synthetic fixtures |
| Date | 2026-12-19 |

| Source | Evidence |
|---|---|
| S1 | [D5 implementation plan draft](../plans/2026-12-18-timescaledb-d5-pinned-replay.md), tasks D5.1–D5.3, global constraints, and review focus. |
| S2 | [v0.2 design catalog](./2026-12-18-timescaledb-market-data-poc-design.md), UC-07.1–07.3, D5 row, aggregation/roll/replay, and rights/acceptance sections. |
| S3 | [v0.2 addendum](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md), §1, §4, §5, §6 M7, §7 MD-027–MD-033. |
| S4 | [CSV POC baseline](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-CSV-POC-Specification-v0.1.md), §4–§6, §10 MD-016–MD-024/MD-030–MD-031, §11 M7. |
| S5 | [D1 specification](../../../specifications/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), [v0.2 D1 copy](../../../specifications/market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), [D4 specification](./2026-12-19-timescaledb-market-data-d4-snapshot-publication-UML-EARS-Specification.md), REQ-MDP-012/013/018–020/023/024/029 and D5 handoff notes. |
| S6 | [ADR 0001](../../../architecture/adr/0001-java-build-and-module-boundaries.md), [ADR 0002](../../../architecture/adr/0002-replay-and-new-york-time.md), and [ADR 0003](../../../architecture/adr/0003-poc-arbitration-spi-and-module-topology.md). |
| S7 | [Curated specification input](./2026-12-19-timescaledb-market-data-d5-pinned-replay-curated-draft.md), proposed decisions and open review items. |

**Provenance.** Confirmed = stated by a source or an explicit acceptance in S1–S6. Derived = necessary to preserve a confirmed outcome; the derivation is stated. Proposed = engineering detail or evidence-gated choice awaiting maintainer review. TBD = unresolved review item. Labels describe source status, not implementation status.

**Source reconciliation.**

- D4 defines the storage-independent `SnapshotRepository`/`SnapshotHandle` contract, eight `MarketFrame` identities, pinned generation semantics, and roll-aware strict eligibility. D5 consumes those contracts and enforces strict filtering at replay/TA4J; it does not reimplement D4 mapping, parity, roll selection, or publication.
- D4 leaves CSV repository/pointer cleanup, replay-time adaptation, TA4J parity, and derivative CSV pointer reconciliation to D5 (REQ-MDP-023, D4 §8.9). The December 18 draft plan omitted reconciliation; this specification and the reconciled plan add the contract and task D5.4.
- S4 assumes a single-contract ordered M1 stream through `BarSource`/`BarAggregation`; S2/S3 require multi-contract precomputed aggregates, evidenced no-trade, grouped simultaneous closes, and roll events. D5 uses a research replay path at the shared snapshot boundary and does not feed materialized bars back into the P1 M1 aggregator.
- Current `Timeframe` lacks M30/W1; D5 extends shared timeframe identity at the boundary without accepting those labels in the P1 CSV configuration path. Exact CSV snapshot-generation layout, pointer-reconciliation entry point, new timeframe labels, and TA4J decimal policy remain proposed review items in §3 and §8.

## 1. Use case definitions

| Definition | UC-MDR-001 — Open and read a pinned snapshot | UC-MDR-002 — Replay closes, rolls, and strict TA4J series | UC-MDR-003 — Compare CSV and DB replay parity | UC-MDR-004 — Reconcile derivative CSV pointer after publication |
|---|---|---|---|---|
| Primary actor | Researcher/caller selecting an explicit store and profile or dataset | Researcher/caller replaying a pinned snapshot over a range | Verifier comparing the two stores | Post-publication reconciliation caller/operator |
| Supporting actors | D1 `REPLAY` gate; explicit CSV snapshot repository or D4 DB repository | Pinned snapshot handle; D4 roll decisions/eligibility projection; research replay sink; TA4J adapter | CSV and DB snapshot repositories; replay sink; canonical trace digest | Committed D4 DB generation/evidence; derivative CSV generation/pointer store; D1 `REPLAY`/scope gate |
| System boundary | Trading Platform authorizes replay, resolves the selected store pointer once (or explicit ID), verifies generation/manifest metadata, and pins an immutable handle. | Trading Platform merges ordered rolls/bars, enforces availability and strict eligibility, resets/warm-ups contract state, and emits deterministic closes/snapshots to TA4J. | Trading Platform replays the same frozen synthetic input/policy/range through both stores and compares canonical logical trace, excluding store IDs/wall-clock metadata. | Trading Platform updates a derivative CSV pointer/export only after DB commit, atomically and idempotently, without changing or rolling back DB state. |
| Trigger | `openCurrent(profileId)` or `open(DatasetId)` for an explicitly selected store | `replay(handle, range, sink)` at the normal research replay entry point | Explicit parity request/comparison for a synthetic fixture | D4 publication commit acknowledged or later reconciliation retry |
| In scope | Store selection, `REPLAY` authorization, manifest/partition verification, pinning, metadata/range reads, closeable resources, explicit failures with no fallback | Roll-before-snapshot order, simultaneous close grouping, tie order, availability barrier, roll reset/warmup, strict eligibility suppression, TA4J exactness, no future/stale/cross-contract data | Canonical logical trace, digest/event/TA4J comparison, negative parity failures, append-stability | Post-commit binding to committed generation/evidence, atomic/idempotent pointer update, failure isolation, no automatic CSV fallback |
| Out of scope | Revocation/purge (D6), new storage schema, DB publication (D4), P1 CSV execution behavior changes | Multi-contract order/fill simulation and P&L across rolls; chart-parity claims; new strategy logic | Real licensed comparison; benchmark timing (D6) | DB publication/recovery logic, CSV becoming authoritative current store, automatic fallback |
| Dependencies | D4 snapshot contracts/DB repository; explicit CSV snapshot generation; D1 `REPLAY` gate | D4 `SnapshotHandle` metadata/roll/eligibility; pinned availability; existing snapshot/strategy evaluation contracts | Both repository adapters; deterministic synthetic fixture; frozen calendar/roll policy/rights | Committed DB publication/evidence; derivative CSV pointer/generation writer; D4 no-rollback guarantee |

## 2. Flow of events

### 2.1 Basic flows

| Flow | System/actor flow | EARS |
|---|---|---|
| BF-MDR-01 | Caller explicitly selects the store (`CSV` or `DB`) and supplies a non-blank profile or explicit dataset ID and replay range. The Trading Platform decides D1 `REPLAY` authorization for the exact scope before protected store access. | REQ-MDR-001, REQ-MDR-002, REQ-MDR-020 |
| BF-MDR-02 | The Trading Platform resolves the selected store's current pointer once (or explicit ID), loads and verifies the generation manifest, schema, metadata, calendar/policy/rights identity, and relevant partition/evidence hashes, then pins the generation in a `SnapshotHandle`. | REQ-MDR-001, REQ-MDR-003, REQ-MDR-004, REQ-MDR-005 |
| BF-MDR-03 | Caller reads metadata and ordered half-open ranges for contracts/frames; exact immutable bars expose actual end, availability, trading-date/week, coverage, quality, and strict eligibility. Exhaustion, early close, handle close, or failure releases resources. | REQ-MDR-005, REQ-MDR-006, REQ-MDR-021 |
| BF-MDR-04 | Replay merges roll and bar streams over the pinned range. At an equal watermark, the roll event is delivered before successor bars; all bars closing at that watermark are grouped in deterministic tie order under the availability barrier. | REQ-MDR-007, REQ-MDR-008, REQ-MDR-013, REQ-MDR-015, REQ-MDR-023 |
| BF-MDR-05 | Replay resets contract-specific state at a roll, warms up only from eligible history, enforces strict eligibility, and suppresses strict signals for ineligible, partial/unknown/invalid, roll-partial W1, and unavailable periods. No future, stale, or cross-contract value is delivered. | REQ-MDR-008, REQ-MDR-009, REQ-MDR-010, REQ-MDR-011, REQ-MDR-014 |
| BF-MDR-06 | The TA4J adapter appends strict-eligible bars available by `asOf` preserving exact decimals, actual period boundaries, contract/frame isolation, chronological order, and no wall-clock dependency; invalid/rounded/cross-contract/future appends are rejected. | REQ-MDR-011, REQ-MDR-012, REQ-MDR-014 |
| BF-MDR-07 | For parity verification, the same authorized synthetic input, frozen policy/calendar/rights, and range is replayed through CSV and DB. The Trading Platform compares canonical logical trace excluding store-dependent IDs and wall-clock metadata; later append-only input must not alter earlier finalized trace. | REQ-MDR-016, REQ-MDR-017, REQ-MDR-018 |
| BF-MDR-08 | After a DB publication commits, the derivative CSV pointer/export reconciliation binds the committed generation/evidence, writes atomically and idempotently, and reports outcome. Any reconciliation failure leaves DB publication/pointer authoritative and never activates automatic CSV fallback. | REQ-MDR-019, REQ-MDR-020, REQ-MDR-021, REQ-MDR-022 |

### 2.2 Alternative flows

| Flow | Guard and outcome |
|---|---|
| AF-MDR-01 | An authorized caller explicitly opens an older immutable generation while the current pointer names a newer one. The older generation opens and remains pinned; current is not changed. REQ-MDR-004, REQ-MDR-006. |
| AF-MDR-02 | A roll becomes effective inside a W1 week. Replay emits the roll before the successor bars, resets successor state, and suppresses strict signals for the roll-partial W1 while preserving inspectable metadata/quality. REQ-MDR-008, REQ-MDR-011, REQ-MDR-013. |
| AF-MDR-03 | Required warmup or roll evidence is insufficient/unavailable. Replay still emits ordered roll/snapshot events and inspectable data where available, but suppresses strict signals and marks the root/period unavailable; no price transfer or substituted bars occur. REQ-MDR-008, REQ-MDR-009, REQ-MDR-011. |
| AF-MDR-04 | A later generation appends newer rows while an earlier pinned range is compared. Earlier finalized roll/snapshot events and TA4J values remain identical; parity compares only logically covered content. REQ-MDR-004, REQ-MDR-018. |
| AF-MDR-05 | The default offline/P1 CSV profile runs. Existing configuration, outputs, and execution engine behavior remain unchanged with zero DB initialization/connection and zero vendor requests. REQ-MDR-017, REQ-MDR-022. |

### 2.3 Unwanted behavior / exception flows

| Flow | Condition, response, and minimum guarantee |
|---|---|
| EX-MDR-01 | Selected store is missing, corrupt, unavailable, staged/unpublished, unauthorized, or validation fails before handle return. Reject explicitly before any row is emitted; no alternate store, stale pointer, or fallback; close resources. REQ-MDR-002, REQ-MDR-003, REQ-MDR-006, REQ-MDR-020. |
| EX-MDR-02 | `REPLAY` scope is missing, expired, forged, or mismatched for profile/dataset/source/account, or a protected access would occur before authorization. Deny before CSV/DB read or pointer reconciliation with safe diagnostics and zero protected side effects. REQ-MDR-020. |
| EX-MDR-03 | Parity differs in H4 alignment, numeric scale/representation, ordering, coverage, roll/eligibility, TA4J output, or future visibility. Fail parity explicitly and prohibit acceptance; do not round/normalize to hide difference. REQ-MDR-016, REQ-MDR-018. |
| EX-MDR-04 | Future/stale/cross-contract value, missing correlation at a watermark, or ineligible bar reaches replay/TA4J. Reject or mark unavailable/suppress the affected strict signal; never fabricate or splice across contracts. REQ-MDR-009, REQ-MDR-010, REQ-MDR-011, REQ-MDR-012. |
| EX-MDR-05 | Derivative CSV pointer reconciliation fails after DB commit. Keep DB generation, evidence, and current pointer unchanged and authoritative; report safe retryable failure; never roll back DB publication or auto-switch to CSV. REQ-MDR-019, REQ-MDR-021, REQ-MDR-022. |
| EX-MDR-06 | Range read or stream traversal fails mid-stream. Close handle/cursor resources, throw explicit sanitized failure, and never present the partial stream as complete. REQ-MDR-006, REQ-MDR-021. |
| EX-MDR-07 | Offline or P1 regression environment runs without a database. Preserve existing behavior with no database connection/initialization and no vendor access. REQ-MDR-017, REQ-MDR-022. |

### 2.4 Interaction diagrams

**SEQ-MDR-001 — Explicit store open, pin, and replayed range read**

```mermaid
sequenceDiagram
    actor R as Researcher/caller
    participant P as Trading Platform
    participant G as D1 REPLAY gate
    participant S as Selected store (CSV or DB)
    participant H as SnapshotHandle (pinned generation)
    R->>P: select store + openCurrent(profileId) or open(datasetId)
    P->>G: Decide REPLAY authorization for exact scope
    alt Denied or invalid scope
        G-->>P: Deny
        P-->>R: Safe failure; zero protected reads
    else Authorized
        P->>S: Resolve selected pointer once or explicit generation
        P->>S: Verify manifest/schema/metadata/calendar/policy/partition evidence
        alt Missing, corrupt, unpublished, or invalid
            S-->>P: Verification failure
            P-->>R: Explicit failure; no partial stream and no fallback
        else Verified
            P->>H: Pin immutable generation + metadata + roll/eligibility
            R->>H: find(contractId, frame, startInclusive, endExclusive)
            H-->>R: Ordered closeable SnapshotBar stream
            R->>H: close()
            H->>S: Release resources
        end
    end
```

**SEQ-MDR-002 — Replay rolls, simultaneous closes, strict eligibility, and TA4J**

```mermaid
sequenceDiagram
    actor R as Researcher/caller
    participant P as PinnedSnapshotReplay
    participant H as SnapshotHandle (pinned)
    participant E as Strict eligibility / roll projection
    participant K as ResearchReplaySink
    participant T as ClosedTa4jSeries
    R->>P: replay(handle, range, sink)
    P->>H: Read ordered metadata/rolls/bars for pinned dataset
    loop Until range exhausted
        P->>P: Advance by availability/close watermark barrier
        opt Roll effective at watermark
            P->>K: onRoll(decision) before any successor bar
            P->>T: Reset switched contract state; transfer no price levels
        end
        P->>E: Filter/find strict eligibility for grouped closes
        alt Insufficient warmup/unavailable/roll-partial/ineligible
            P->>K: Emit inspectable snapshot/events without strict signal for affected root
        else Strict-eligible and available bars
            P->>K: onSnapshot(ordered grouped closes)
            K->>T: append(bar, asOf)
            T-->>K: Exact decimal series updated or rejected
        end
    end
    P->>H: Close streams/handle resources on completion or failure
    P-->>R: Deterministic replay complete or explicit failure
```

**SEQ-MDR-003 — Cross-adapter parity verification**

```mermaid
sequenceDiagram
    actor V as Verifier
    participant P as Trading Platform
    participant C as CSV SnapshotRepository
    participant D as DB SnapshotRepository
    participant T as Pinned snapshot replay + TA4J
    V->>P: compare same fixture, range, calendar, roll policy, rights
    par CSV replay
        P->>C: open explicit CSV generation + pin
        C-->>P: SnapshotHandle (CSV)
        P->>T: replay + canonical logical trace
        T-->>P: trace + TA4J outputs
    and DB replay
        P->>D: open current/explicit DB generation + pin
        D-->>P: SnapshotHandle (DB)
        P->>T: replay + canonical logical trace
        T-->>P: trace + TA4J outputs
    end
    P->>P: Compare digest, ordered roll/snapshot events, exact bars, TA4J outputs
    alt Any difference
        P-->>V: Explicit parity failure; no acceptance
    else Equal trace and append-stable
        P-->>V: Parity verified
    end
```

**SEQ-MDR-004 — Derivative CSV pointer reconciliation after DB commit**

```mermaid
sequenceDiagram
    actor O as Operator/caller
    participant P as Trading Platform
    participant D as Local TimescaleDB
    participant C as Derivative CSV generation/pointer
    O->>P: Reconcile derivative CSV pointer for committed DB generation
    P->>P: Verify REPLAY/scope authorization before protected work
    P->>D: Confirm committed PUBLISHED generation/evidence identity
    D-->>P: Authoritative committed state
    P->>C: Atomically write derivative pointer/export bound to evidence
    alt Write/export fails
        C-->>P: Failure
        P-->>O: Safe retryable failure; DB publication/pointer untouched; no CSV fallback
    else Write succeeds or retry is idempotent
        C-->>P: Derivative pointer matches committed generation
        P-->>O: Reconciliation complete; DB remains authoritative
    end
```

## 3. Special requirements

- **Determinism:** logical time is driven by bar availability/close and roll effective instants, never wall clock. Replay/order/tie rules and parity traces are deterministic for identical frozen inputs.
- **Exactness:** exact decimals, nullable optional sums, coverage counts, actual ends, availability, quality, and strict eligibility are preserved through reads and replay to TA4J; silent rounding or precision loss is rejected.
- **Security and authorization:** D1 `REPLAY` authorization precedes protected CSV/DB reads and reconciliation; diagnostics expose no credentials, raw URLs, filesystem paths, SQL types, protected row values, or unsanitized causes.
- **Compatibility and offline behavior:** default offline/P1 CSV replay, existing CLI output, module topologies (ADR 0001/0003), UTC event order with New York operator display (ADR 0002), and zero-DB offline behavior are preserved. No new public CLI subcommand/configuration namespace, OpenSpec change, or performance target is required; any research entry point uses internal ports/composition unless separately approved.
- **Proposed technical parameters (awaiting review):**
  - Module placement: `ResearchReplaySink` in `trading-core`; explicit CSV repository in `trading-market-data:marketdata/dataset/`; `PinnedSnapshotReplay` in `trading-backtesting`; `ClosedTa4jSeries` in `trading-analysis:analysis/replay/`; explicit research composition in `trading-app`.
  - `Timeframe` may add `MINUTE_30("30m")` and `WEEK_1("1w")` at the shared boundary while rejecting them from the existing P1 CSV configuration path.
  - TA4J decimal conversion may use the CSV baseline's proposed precision-34 `HALF_EVEN` `DecimalNum` policy only if exact values are preserved or unrepresentable values are rejected; the policy must be contract-tested.
  - CSV snapshot generation manifest/pointer layout and the derivative reconciliation invocation point remain proposed implementation details to pin in the reconciled plan.

## 4. Preconditions

- D1 `REPLAY` authorization inputs are available from trusted origin; a synthetic fixture or authorized scope is selected.
- D4 `SnapshotRepository`/`SnapshotHandle`, `SnapshotBar`, `SnapshotMetadata`, `RollDecision`, `StrictEligibility`, `MarketFrame`, and derived roll eligibility are available for the DB adapter.
- An explicit CSV snapshot generation, when selected, contains a verified canonical M1 artifact plus frozen calendar, roll policy, rights/profile identity, and its manifest/pointer; or the caller selects the D4 DB adapter.
- The parity fixture uses the same authorized synthetic input, frozen calendar/policy/rights, and range for both stores.

## 5. Postconditions

- **Open succeeds:** caller has an authorized, immutable, pinned `SnapshotHandle` for the selected store/generation with verified metadata; later pointer movement does not change it.
- **Open/read fails:** no partial stream is presented as complete; no fallback store is used; resources are closed; failure is sanitized.
- **Replay succeeds:** roll events precede successor bars, simultaneous closes are grouped in deterministic order, availability is respected, strict eligibility is enforced, roll state is reset/warmed up, TA4J receives only valid strict bars, and all streams close.
- **Parity succeeds:** canonical logical trace and TA4J outputs match for CSV and DB; any mismatch fails explicitly; later append-only rows do not alter earlier finalized trace.
- **Reconciliation succeeds:** derivative CSV pointer/export matches the committed DB generation/evidence, atomically and idempotently; on failure the DB publication/pointer remains authoritative and valid, with no fallback.

## 6. Extension points

| ID | Extension |
|---|---|
| EP-MDR-001 | Roll event delivery interleaves `onRoll` before `onSnapshot` at an equal watermark during UC-MDR-002 replay. |
| EP-MDR-002 | Post-commit derivative CSV pointer reconciliation extends UC-MDR-004 after a D4 publication commit; it cannot alter DB outcome. |
| EP-MDR-003 | At the normal research entry point, explicit store selection connects CSV or DB repository plus `PinnedSnapshotReplay` without changing the default offline/P1 path. |

## 7. Business rules and invariants

| ID | Rule |
|---|---|
| BR-MDR-001 | The selected store is explicit; the DB pointer is authoritative for DB-backed generations, and a CSV pointer/export is derivative and post-commit only. No automatic DB↔CSV fallback exists. |
| BR-MDR-002 | A pinned handle resolves its generation once and stays immutable across concurrent publication, export, or pointer changes; explicit older generations remain readable while authorized. |
| BR-MDR-003 | Replay order is close/availability watermark then roll-before-bars; simultaneous closes group by product lexicographic, contract ID, timeframe duration ascending (`D1`/`W1` last), then start instant. |
| BR-MDR-004 | Roll resets contract-specific state without price transfer; warmup uses only eligible causally available history; insufficient warmup, unavailable rolls, and roll-partial W1 suppress strict signals. |
| BR-MDR-005 | Only D4 strict-eligible, causally available bars may enter TA4J/strategy strict input. No future, stale substitute, or cross-contract series/price splice is permitted. |
| BR-MDR-006 | TA4J preserves exact prices/volumes, actual period boundaries, contract/frame isolation, chronological indexing, and no wall-clock dependency; silently rounded or mismatched input is rejected. |
| BR-MDR-007 | Parity compares a canonical logical trace excluding store-dependent IDs/wall-clock metadata; H4 alignment, numeric scale, ordering, coverage, eligibility, TA4J output, and append-stability must match. |
| BR-MDR-008 | Derivative CSV pointer reconciliation is atomic, idempotent, bound to committed DB evidence, and cannot roll back or mutate DB publication/pointer state on failure. |

| ID | Invariant |
|---|---|
| INV-MDR-001 | No future, stale substituted, or cross-contract bar is ever delivered as causal replay input. |
| INV-MDR-002 | No ineligible, partial/unknown/invalid, roll-partial W1, or unavailable-root bar produces a strict TA4J/strategy signal. |
| INV-MDR-003 | No failed or corrupt open/read presents a partial stream as complete, and no failed selected store falls back to another store. |
| INV-MDR-004 | A derivative CSV reconciliation failure never changes or rolls back the authoritative DB publication outcome or current pointer. |
| INV-MDR-005 | An open pinned handle's generation, metadata, and range-read inputs never change when current pointers move. |
| INV-MDR-006 | Replay/TA4J consumes precomputed snapshot/aggregate bars at the shared boundary and never feeds materialized bars back into the P1 M1 aggregator. |

## 8. Domain and interface contracts

### 8.1 Store open, pin, and range contract

- `SnapshotRepository.openCurrent(profileId)` and `open(DatasetId)` for the explicitly selected store return `SnapshotHandle`; `openCurrent` resolves the selected store pointer once and pins it.
- `SnapshotHandle` exposes immutable `id()`, `metadata()`, and `find(contractId, MarketFrame frame, startInclusive, endExclusive)` returning a closeable ordered stream over `[startInclusive, endExclusive)` filtered by bar start, plus `close()`.
- `SnapshotMetadata` exposes generation/profile/store-independent identities, frozen calendar/policy/rights/evidence references, contracts, calendars, coverage/bucket summary (including empty buckets), ordered roll decisions, strict-eligibility projection/digest, and digest identities.
- `SnapshotBar` exposes exact OHLCV/optional sums, actual exclusive end, availability = actual end, trading-date/week labels, coverage, quality, and strict eligibility. Empty/closure buckets never invent a price row.
- An explicit CSV generation must verify its manifest/schema, frozen metadata/calendar/policy/rights identity, canonical M1 artifact, and relevant partitions before returning a handle. Proposed layout: explicit manifest plus verified partitions and frozen metadata; exact filenames/paths are implementation details to pin in the plan. Paths are never exposed through the strategy-facing snapshot contract.

### 8.2 Replay event and sink contract

- Replay input is a pinned `SnapshotHandle`, `ReplayRange`, and deterministic sink. The sink receives `onRoll(RollDecision)` before `onSnapshot(MarketSnapshot)` when both occur at the same watermark.
- Snapshot entries are ordered by product lexicographic, contract ID, timeframe duration ascending (D1/W1 last), start instant. All bars closing at a watermark that are causally available are visible together before evaluation.
- Availability is the delivery barrier: a bar may be exposed only when `asOf >= bar.availability()`. Missing correlation at a watermark is unavailable, never filled with stale/future values.
- Replay does not feed precomputed aggregate/materialized bars into the P1 `BarAggregation` M1 stage; it consumes `SnapshotBar`/precomputed bars directly at the shared snapshot boundary.

### 8.3 Strict eligibility and TA4J adapter contract

- D4's roll-aware strict eligibility is authoritative. Bars with `eligible == false`, unavailable roll decisions, partial/unknown/invalid quality, or roll-partial W1 are excluded from strict strategy/TA4J input while metadata remains inspectable.
- `ClosedTa4jSeries.append(SnapshotBar bar, Instant asOf)` accepts only an eligible bar whose availability `<= asOf`, for its initialized contract/frame, preserving chronological order. It rejects cross-contract, future, ineligible, mismatched timeframe/period, or unrepresentable/rounded values.
- Mapping of the eight `MarketFrame` values to shared `Timeframe` identity is complete (M1/M5/M15/M30/H1/H4/D1/W1); extension for M30/W1 must not enable them in the P1 CSV configuration path.
- TA4J period duration/end time use actual bar start/actual end (availability), not wall-clock or nominal bucket width when clipped.

### 8.4 Canonical logical trace contract

The parity trace includes at least: frozen fixture/policy/calendar/range identity capture; ordered roll events with reason/effective time/policy hash; ordered snapshot events with watermark and entry order/keys; exact bar values, coverage, quality, and strict eligibility; TA4J series/indicator values; and append-stability comparison over the covered range. It excludes store-dependent generation IDs, paths, URLs, database identifiers, and wall-clock retrieval/run metadata. A canonical digest is computed over the ordered canonical trace and compared exactly.

### 8.5 Derivative CSV pointer reconciliation contract

Reconciliation input names a committed DB generation ID/evidence identity and target derivative CSV generation/pointer. It verifies authorized scope, confirms authoritative committed `PUBLISHED` DB state/evidence, and writes the derivative pointer/export only after commit. Update is atomic (temporary sibling + durable rename/last pointer), idempotent for the same target/evidence, and safe on retry. Failure returns a sanitized retryable outcome; DB generation/evidence/current pointer remain unchanged, and CSV is not promoted as fallback. Existing readers keep their pinned generation/pointer until a complete successful update.

### 8.6 Lifecycle outcomes

- **Open/pinned:** selected store generation is verified and pinned; pointer movement does not affect the open handle; close releases resources idempotently.
- **Open/read failed:** explicit sanitized failure, no partial complete stream, no fallback; resources released.
- **Replay complete:** deterministic ordered roll/snapshot delivery, strict filtering/reset/warmup applied, TA4J series updated only with valid bars, streams closed.
- **Replay failed:** explicit failure; no future/stale/cross-contract/ineligible bar delivered; resources closed; no partial compliance claim.
- **Parity passed/failed:** passed only when trace/digest/TA4J outputs match and append-stability holds; otherwise explicit failure with no normalization/rounding workaround.
- **Reconciliation applied/failed:** applied binds derivative pointer to committed DB evidence atomically/idempotently; failed leaves DB outcome authoritative, retryable, and never falls back.

### 8.7 EARS requirements

| ID | Provenance | Obligation |
|---|---|---|
| REQ-MDR-001 | Confirmed S1, S2 UC-07.1, S4 MD-019, S5 | WHEN a caller selects an explicit store (`CSV` or `DB`) and requests `openCurrent(profileId)` or `open(datasetId)`, the Trading Platform shall decide `REPLAY` authorization before protected access, resolve that store's pointer once or explicit ID, pin the generation, and return a closeable `SnapshotHandle` with the common metadata/range contract and no cross-store fallback. |
| REQ-MDR-002 | Confirmed S1 Review Focus, S2 UC-07.1, S3 §1/§4 | IF the explicitly selected store is unavailable, unauthorized, missing, corrupt, unpublished, or fails validation, THEN the Trading Platform shall fail explicitly with a sanitized failure and shall not fall back to the other store, a stale pointer, or an alternate path. |
| REQ-MDR-003 | Confirmed S1 D5.1, S4 MD-019-N, S2 UC-07.1 | WHEN opening an explicit CSV snapshot generation, the Trading Platform shall resolve its manifest pointer once and verify manifest/schema, referenced metadata/calendar/roll-policy/rights identity, and relevant partition hashes before returning a handle, rejecting missing/corrupt/partial generations before emitting any row. |
| REQ-MDR-004 | Confirmed S4 MD-019/MD-024, S5 REQ-MDP-018, S2 UC-07.1 | WHILE a snapshot handle is open, concurrent publication/export/pointer movement shall not change its resolved generation, metadata, or range-read inputs; an authorized explicit older generation shall remain openable by ID without changing current. |
| REQ-MDR-005 | Confirmed S1 D5.1, S5 REQ-MDP-029/AC-MDP-015, S2 UC-07.1 | WHEN materializing CSV snapshot metadata/bars for all eight frames, the Trading Platform shall derive them from verified canonical M1 rows and the frozen calendar/roll policy/rights identity using the same D4 Java mapping, reduction, causal-roll, and strict-eligibility semantics so the `SnapshotBar`/`SnapshotMetadata` contract matches the DB adapter. |
| REQ-MDR-006 | Confirmed S4 MD-019, S5 REQ-MDP-020, S2 UC-07.1 | WHEN a pinned handle serves a range read, the Trading Platform shall return an ordered closeable stream over `[startInclusive, endExclusive)` filtered by bar start with exact immutable values, actual end/availability, labels, coverage, quality, and eligibility, and shall close resources and fail explicitly rather than present a partial stream as complete. |
| REQ-MDR-007 | Confirmed S4 §6/MD-020, S1 D5.2 | WHEN replaying a pinned snapshot over a range, the Trading Platform shall merge ordered roll/bar streams by close and availability, group all bars closing at one watermark into one deterministic snapshot using product lexicographic, contract ID, timeframe duration ascending (D1/W1 last), then start instant, and expose only bars causally available at that watermark. |
| REQ-MDR-008 | Confirmed S4 MD-018, S5 REQ-MDP-012/029, S1 D5.2 | WHEN a roll decision is effective at a watermark, the Trading Platform shall deliver the roll event before successor bars at that watermark, reset contract-specific replay/TA4J state without transferring price levels, warm up only from eligible causally available history, and never emit a strict signal for a roll-partial W1. |
| REQ-MDR-009 | Confirmed S4 MD-018-N, S5 REQ-MDP-012/027, S1 D5.2 | IF required warmup, roll decision, or successor history is insufficient or unavailable, THEN the Trading Platform shall mark the affected root/period unavailable, suppress strict signals, and never fabricate, substitute, or use future/stale data. |
| REQ-MDR-010 | Confirmed S4 MD-020-N/MD-018, S2 UC-07.2, S1 constraints | The Trading Platform shall expose no future bar, stale correlated substitute, or cross-contract series/price splice at replay or TA4J boundaries; a missing correlation at a watermark shall be marked unavailable rather than filled. |
| REQ-MDR-011 | Confirmed S5 REQ-MDP-029/BR-MDP-013, S4 MD-016/MD-018/MD-021, S1 D5.2 | The Trading Platform shall enforce D4 roll-aware strict eligibility at the replay/TA4J boundary so only eligible, available bars enter strict strategy/TA4J input while partial/unknown/invalid, roll-partial W1, unavailable-root, or otherwise ineligible bars remain inspectable but suppressed. |
| REQ-MDR-012 | Confirmed S4 MD-021/§6, S1 D5.2 | WHEN adapting a strict bar to TA4J, the Trading Platform shall preserve exact decimal price/volume values, actual period boundaries/end time, contract/frame isolation, chronological indexing, and no wall-clock dependency, and shall reject silently rounded, cross-contract, mismatched, future, or ineligible bars. |
| REQ-MDR-013 | Confirmed S4 MD-020, S2 UC-07.2 | The Trading Platform shall make all eligible bars closing and available at one watermark visible together in one snapshot before strategy/TA4J evaluation, without filling an absent instrument from stale or future data. |
| REQ-MDR-014 | Derived S4 MD-030/MD-020, S5 Q1, S1 D5.2 | The Trading Platform shall map all eight D4 `MarketFrame` identities (`M1/M5/M15/M30/H1/H4/D1/W1`) to shared replay/TA4J timeframe identity, extending core timeframe vocabulary for M30/W1 without enabling those timeframes in the existing P1 CSV configuration path. |
| REQ-MDR-015 | Derived S1 D5.2, S2 UC-07.2 | The Trading Platform shall deliver replay through a deterministic sink with roll-before-snapshot ordering at equal watermark and ordered snapshot entries per REQ-MDR-007, and shall close all snapshot/range streams on completion or failure. |
| REQ-MDR-016 | Confirmed S3 MD-031, S4 MD-024/MD-021, S1 D5.3 | WHEN the same authorized synthetic fixture, frozen calendar/policy/rights, and range are replayed through CSV and DB adapters, the Trading Platform shall produce equivalent canonical logical trace (dataset digest, ordered roll/snapshot events, exact bars/coverage/eligibility, TA4J outputs) excluding store-dependent IDs/wall-clock metadata, and shall fail parity on H4 alignment, numeric scale, ordering, coverage, eligibility, or future-visibility differences. |
| REQ-MDR-017 | Confirmed S3 §1/§4, S1 D5.3, S2 UC-07.1 | At the normal research entry point, the caller shall explicitly choose store/adapter (CSV or DB) and snapshot/profile/range; composition shall wire CSV repository, D4 DB repository, and replay as explicit alternatives with no automatic fallback while preserving default offline/P1 CSV behavior and CLI output. |
| REQ-MDR-018 | Confirmed S1 Review Focus D5.3, S4 MD-024, S2 UC-07.3 | WHILE later generations contain appended rows, earlier finalized replay events, exact bar values, and TA4J outputs for an earlier pinned range shall remain unchanged; any change to H4 timing or decimal fidelity shall fail parity. |
| REQ-MDR-019 | Confirmed S5 REQ-MDP-023, S3 §4, S1 plan-gap correction | WHEN a DB publication commits, any derivative CSV pointer/export reconciliation shall occur only after commit, be bound to the committed generation/evidence, update atomically and idempotently, and on failure leave DB generation/evidence/current pointer authoritative and unchanged with no CSV fallback. |
| REQ-MDR-020 | Confirmed S5 D1 REQ-MDL-009–013 + REQ-MDP-019/025, S3 §4, S6 | The Trading Platform shall decide D1 `REPLAY` authorization for the exact profile/dataset/source/account scope before protected CSV/DB read or pointer reconciliation, deny missing/expired/unverified scopes with safe diagnostics and zero protected side effects, and never expose credentials, raw URLs, filesystem paths, SQL types, or protected row values. |
| REQ-MDR-021 | Derived S4 MD-019-N, S3 §4, S1 D5.1 | The Trading Platform shall close all opened handles/cursors/streams and temporary reconciliation artifacts on success, exhaustion, early close, or failure, and shall update any pointer/manifest atomically and durably so readers never observe partial updates. |
| REQ-MDR-022 | Confirmed S2 design, S1 D5.3/global constraints, S6 | WHERE the default offline/P1 CSV replay profile runs, the Trading Platform shall preserve existing behavior, configuration, and output with zero database initialization/connection and zero vendor requests, and D5 shall introduce no new public CLI/config namespace, OpenSpec change, or performance target. |
| REQ-MDR-023 | Confirmed S2 design §Aggregation/roll/replay, S1 Architecture | WHEN replaying a research snapshot, the Trading Platform shall consume D4 precomputed aggregate/snapshot bars directly at the shared snapshot boundary and shall not feed materialized bars back into the P1 M1 `BarAggregation` stage or synthesize missing bars. |

## 9. Acceptance scenarios

| ID | Requirements | Given / When / Then |
|---|---|---|
| AC-MDR-001 | REQ-MDR-001, REQ-MDR-003, REQ-MDR-004, REQ-MDR-005, REQ-MDR-006, REQ-MDR-021 | **Given** verified explicit CSV and DB snapshot generations containing M1 plus all seven aggregates, an authorized pinned handle, and a pointer change after open, **when** each store is opened and ranges are read with boundary limits, **then** the handle pins its generation across the pointer change, manifest/partitions are verified before handle return, bars are exact and ordered half-open with coverage/quality/eligibility, older explicit IDs remain openable, and exhaustion/early close/handle close release resources. |
| AC-MDR-002 | REQ-MDR-002, REQ-MDR-003, REQ-MDR-006, REQ-MDR-020, REQ-MDR-021 | **Given** missing/corrupt CSV partition, missing/unpublished DB generation, denied/missing/expired `REPLAY` scope, and a mid-stream read failure, **when** open or read is requested, **then** each fails explicitly with a sanitized category, no fallback store is used, no partial stream is presented as complete, no protected read occurs before authorization denial, and opened resources are closed. |
| AC-MDR-003 | REQ-MDR-007, REQ-MDR-008, REQ-MDR-013, REQ-MDR-015, REQ-MDR-023 | **Given** a pinned snapshot where NQ and ES close at the same watermark and a roll is effective at that watermark, **when** replay runs, **then** all available closes appear together in one deterministically ordered snapshot after `onRoll`, the roll precedes successor bars, precomputed bars do not pass through the M1 aggregator, and replay closes all streams on success or failure. |
| AC-MDR-004 | REQ-MDR-008, REQ-MDR-009, REQ-MDR-011, REQ-MDR-014 | **Given** a mid-week roll switch, insufficient warmup fixture, unavailable-root fixture, and all eight `MarketFrame` identities, **when** replay/TA4J receives bars, **then** successor state resets without price transfer, insufficient warmup/unavailable roots suppress strict signals, roll-partial W1 and ineligible bars never enter strict series, M30/W1 map at the shared boundary, and the P1 CSV profile rejects those new labels. |
| AC-MDR-005 | REQ-MDR-010, REQ-MDR-012 | **Given** a bar available after the current `asOf`, a stale correlated substitute, a cross-contract append, a mismatched duration/period, and a value requiring rounding under the adapter policy, **when** replay or TA4J append is attempted, **then** each is rejected or marked unavailable, exact decimals and actual periods are preserved for valid bars, and no wall-clock/future/stale/cross-contract value enters the series. |
| AC-MDR-006 | REQ-MDR-011, REQ-MDR-012, REQ-MDR-014 | **Given** `SnapshotBar` fixtures with COMPLETE, TRUNCATED, PARTIAL_RANGE, UNKNOWN_GAP, INVALID, roll-partial W1, and unavailable-root eligibility/quality states, **when** strict replay and TA4J adaptation run, **then** only `eligible == true` available bars with valid quality/contract/frame are appended, while all non-strict cases remain observable in metadata and produce no strict signal. |
| AC-MDR-007 | REQ-MDR-016, REQ-MDR-017, REQ-MDR-018 | **Given** the same authorized synthetic fixture, frozen calendar/policy/rights, and range in CSV and DB stores, then separately a changed H4 boundary, rounded numeric scale, changed ordering/eligibility, and appended later rows, **when** parity runs through the explicit entry point, **then** equivalent traces/TA4J outputs pass and match, each injected difference fails parity explicitly, later appended rows preserve earlier finalized trace, explicit store selection never falls back, and default offline/P1 output remains unchanged. |
| AC-MDR-008 | REQ-MDR-019, REQ-MDR-020, REQ-MDR-021 | **Given** a committed DB generation/evidence, an authorized reconciliation request, then separately a denied scope and a failing derivative CSV pointer write, **when** reconciliation runs, **then** success writes the derivative pointer atomically/idempotently bound to DB evidence, denial precedes protected activity with zero side effects, failure returns a sanitized retryable error, DB generation/evidence/current pointer remain unchanged, and neither failure path falls back to CSV. |
| AC-MDR-009 | REQ-MDR-022 | **Given** the default offline profile and the existing P1 CSV replay fixture, **when** the full verification/offline smoke runs, **then** existing behavior and output are preserved with zero database initialization/connection and zero vendor requests, and no new public CLI/config namespace or OpenSpec change is introduced. |

## 10. Traceability & verification matrix

| Requirement ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
|---|---|---|---|---|---|
| REQ-MDR-001 | S1/S2 UC-07.1/S4 MD-019/S5; confirmed | BF-MDR-01, BF-MDR-02 | SEQ-MDR-001 | AC-MDR-001 | Repository contract/open/pin test |
| REQ-MDR-002 | S1/S2 UC-07.1/S3 §1,§4; confirmed | EX-MDR-01 | SEQ-MDR-001 | AC-MDR-002 | Failure/no-fallback test |
| REQ-MDR-003 | S1 D5.1/S4 MD-019-N; confirmed | BF-MDR-02, EX-MDR-01 | SEQ-MDR-001 | AC-MDR-001, AC-MDR-002 | Manifest/partition tamper test |
| REQ-MDR-004 | S4 MD-019/MD-024/S5; confirmed | BF-MDR-02, AF-MDR-01, AF-MDR-04 | SEQ-MDR-001 | AC-MDR-001 | Pin-across-pointer-change test |
| REQ-MDR-005 | S1 D5.1/S5 REQ-MDP-029; confirmed | BF-MDR-02, BF-MDR-03 | SEQ-MDR-001 | AC-MDR-001 | CSV-vs-D4 semantics/contract test |
| REQ-MDR-006 | S4 MD-019/S5 REQ-MDP-020; confirmed | BF-MDR-03, EX-MDR-06 | SEQ-MDR-001 | AC-MDR-001, AC-MDR-002 | Range/order/half-open/resource test |
| REQ-MDR-007 | S4 §6/MD-020/S1 D5.2; confirmed | BF-MDR-04 | SEQ-MDR-002 | AC-MDR-003 | Simultaneous-close ordering test |
| REQ-MDR-008 | S4 MD-018/S5 REQ-MDP-012/029; confirmed | BF-MDR-04, AF-MDR-02, AF-MDR-03 | SEQ-MDR-002 | AC-MDR-003, AC-MDR-004 | Roll-before-bars/reset/warmup test |
| REQ-MDR-009 | S4 MD-018-N/S5; confirmed | AF-MDR-03, EX-MDR-04 | SEQ-MDR-002 | AC-MDR-004 | Insufficient-warmup/unavailable test |
| REQ-MDR-010 | S4 MD-020-N/MD-018; confirmed | BF-MDR-05, EX-MDR-04 | SEQ-MDR-002 | AC-MDR-005 | Future/stale/cross-contract negative test |
| REQ-MDR-011 | S5 REQ-MDP-029/S4 MD-016/018/021; confirmed | BF-MDR-05, BF-MDR-06, AF-MDR-02/03 | SEQ-MDR-002 | AC-MDR-004, AC-MDR-006 | Strict-eligibility matrix test |
| REQ-MDR-012 | S4 MD-021/§6/S1 D5.2; confirmed | BF-MDR-06, EX-MDR-04 | SEQ-MDR-002 | AC-MDR-005, AC-MDR-006 | TA4J exactness/period/rejection test |
| REQ-MDR-013 | S4 MD-020/S2 UC-07.2; confirmed | BF-MDR-04 | SEQ-MDR-002 | AC-MDR-003 | Same-watermark grouping test |
| REQ-MDR-014 | S4 MD-030/MD-020/S5 Q1; derived | BF-MDR-05, BF-MDR-06 | SEQ-MDR-002 | AC-MDR-004, AC-MDR-006 | Frame-mapping/P1-gating test |
| REQ-MDR-015 | S1 D5.2/S2 UC-07.2; derived | BF-MDR-04 | SEQ-MDR-002 | AC-MDR-003 | Sink-order/stream-cleanup test |
| REQ-MDR-016 | S3 MD-031/S4 MD-021/024; confirmed | BF-MDR-07, EX-MDR-03 | SEQ-MDR-003 | AC-MDR-007 | Cross-adapter parity negative/positive test |
| REQ-MDR-017 | S3 §1/§4/S1 D5.3; confirmed | BF-MDR-07, AF-MDR-05 | SEQ-MDR-003 | AC-MDR-007, AC-MDR-009 | Entry-point/store-selection test |
| REQ-MDR-018 | S1 Review Focus/S4 MD-024; confirmed | BF-MDR-07, AF-MDR-04, EX-MDR-03 | SEQ-MDR-003 | AC-MDR-007 | Append-stability test |
| REQ-MDR-019 | S5 REQ-MDP-023/S3 §4; confirmed | BF-MDR-08, EX-MDR-05 | SEQ-MDR-004 | AC-MDR-008 | Post-commit reconciliation/failure-isolation test |
| REQ-MDR-020 | S5 D1/S3 §4/S6; confirmed | BF-MDR-01, BF-MDR-08, EX-MDR-02 | SEQ-MDR-001, SEQ-MDR-004 | AC-MDR-002, AC-MDR-008 | Authorization/sanitized-diagnostics test |
| REQ-MDR-021 | S4 MD-019-N/S3 §4; derived | BF-MDR-03, BF-MDR-08, EX-MDR-05/06 | SEQ-MDR-001, SEQ-MDR-004 | AC-MDR-001, AC-MDR-002, AC-MDR-008 | Resource/atomic-write fault-injection test |
| REQ-MDR-022 | S2/S1 D5.3/S6; confirmed | AF-MDR-05, EX-MDR-07 | N/A — offline path has no store/DB interaction | AC-MDR-009 | Offline/network-disabled regression |
| REQ-MDR-023 | S2 §Aggregation/roll/replay/S1 Architecture; confirmed | BF-MDR-04 | SEQ-MDR-002 | AC-MDR-003 | Precomputed-aggregate replay test |

## 11. Quality gate

| Check | Status | Evidence / note |
|---|---|---|
| Structure, stable IDs, and traceability | PASS | Four use cases, eight basic flows, five alternatives, seven exception flows, four sequence diagrams, 23 requirements, nine acceptance scenarios, eight business rules, and six invariants; every requirement maps to at least one acceptance scenario and verification method. |
| EARS syntax and provenance | PASS | Normative obligations use named system, WHEN/IF/WHILE/WHERE patterns, and separate Confirmed/Derived/Proposed/TBD labels; proposed technical parameters are called out in §3 and the curated draft. |
| Flow/diagram consistency | PASS | Sequence diagrams agree with textual order: replay authorization precedes protected reads, roll precedes successor bars at equal watermark, availability/eligibility barriers precede TA4J append, parity excludes store IDs/wall-clock data, and reconciliation occurs only after DB commit. |
| Codebase reconciliation | PASS | Inspected repository: D4 contracts/repositories/migrations and explicit DB read path exist; `CanonicalM1` manifest/partition verification exists; `Timeframe` lacks M30/W1; P1 `BarSource`/`BarAggregation`/`ReplayCoordinator` remains single-contract and unchanged; no D5 CSV snapshot repository, research replay/TA4J adapter, parity entry point, or derivative CSV pointer reconciliation exists yet; D4 publication returns/confirms DB publication without invoking CSV reconciliation. D5 obligations are forward-looking and the plan carries the needed new task/contract. |
| Runtime/implementation verification | NOT VERIFIED | Document-only; D5 implementation has not started. Exact CSV snapshot manifest/pointer layout, reconciliation entry point, M30/W1 labels, and TA4J decimal policy remain visible proposed review items. |
| Unresolved decisions | OPEN | Curated draft §Open review items; none changes confirmed D5 obligations, but they must be pinned before implementation completion. |
