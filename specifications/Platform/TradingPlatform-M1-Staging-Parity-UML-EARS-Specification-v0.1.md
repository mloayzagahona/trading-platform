# TP-M1.2 task 2.4 canonical CSV → COPY staging parity: UML + EARS Specification

## 0. Document metadata

`SPEC-M1-STP-001` v0.1 **DRAFT**. Task 2.4 proves that the TP-M1 acquisition path carries validated canonical M1 bars through COPY staging into TimescaleDB with exact digest parity, durable resume, and null/decimal exactness — reusing the D2 staging machinery (`SPEC-MDS-001`) and closing the task-level gap recorded in `progress.md`: "D2/tooling and synthetic coverage exist; TP-M1 artifact pending". Approval of the decisions below does not certify a snapshot, publish a generation, or flip G2.

| Attribute | Value |
|---|---|
| Specification ID | `SPEC-M1-STP-001` |
| Version | 0.1 |
| Date | 2026-12-23 |
| Status | DRAFT |
| Milestone / task | TP-M1.2 task 2.4 — canonical CSV → COPY staging parity through the TP-M1 acquisition path |
| Execution mode | Local `BACKTEST`. Synthetic fixtures only in committed tests; any licensed staging run requires separate authorization (G1 pattern) and stops at staged. |
| Parent specification | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) |
| Related specifications | [SPEC-MDS-001 D2 M1 staging](../../docs/superpowers/specs/2026-12-18-timescaledb-market-data-d2-m1-staging-UML-EARS-Specification.md); [SPEC-M1-LBL-001 label reconciliation](TradingPlatform-M1-Label-Reconciliation-UML-EARS-Specification-v0.1.md); [SPEC-M1-GAP-001 Databento gap-fill](TradingPlatform-M1-Databento-Gap-Fill-UML-EARS-Specification-v0.1.md); [Production Acquisition Composition v0.1](TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md) |
| Implementation plan | [2026-12-22 TP-M1.2 tasks 2.4–2.6 plan](../../docs/plans/2026-12-22-tp-m1.2-tasks-2.4-2.6-implementation.md) §4 and §10 tracker items 1.x |

| Source | Authority and evidence |
|---|---|
| S1 | [TP-M1 execution plan](../../docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md) task 2.4 row (line 112): "Canonical CSV → COPY staging (D2 tooling) → digest parity through the TP-M1 acquisition path, including durable archive/checkpoint resume and null/decimal exactness — deliverable: staged generation, digests equal — verify: T08, T11". |
| S2 | M1 Historical Backtesting Specification v0.1: §4.3 validation and duplicate rules (line 173: "Identical acquisition duplicates may collapse with count/provenance; conflicting duplicates quarantine; canonical replay duplicates fail"; five coverage classes; no synthetic prices/fills); §4.5 staging chain (line 197: "validated canonical CSV -> COPY staging -> digest comparison -> M1 and aggregate generation -> validate coverage/parity -> transactional publication… The previous generation remains immutable and readable only while authorized. No in-place correction"); `TP-M1-R07` (line 394: block affected scope with a stable reason); tests T08 (line 476), T11 (line 479), T13 (line 481). |
| S3 | SPEC-MDS-001 (D2): REQ-MDS-007 (fixed v0.1 21-column CSV, UTF-8/no-BOM/RFC4180/LF/plain-decimal/ISO-UTC, monthly UTC partitions, frozen metadata); REQ-MDS-008 (decimal identity, null distinct from zero, checked long overflow); REQ-MDS-009 (logical-digest composition and exclusions); REQ-MDS-010 (row validation matrix, rejection with no database side effect); REQ-MDS-011 (collapse equal complete rows including source identity; reject conflicting values — null versus zero or differing source identity — rather than silently overwriting); REQ-MDS-002/003/004/006 (internal STORE interface, caller-supplied identity, entitlement from trusted origin, reader isolation from staged rows); BF-MDS-05 (COPY + independent readback + attestation + `STAGED` in one transaction; nothing published or reader-visible). |
| S4 | Existing implementation (verified 2026-12-23, `main` @ `23ddfbc`): `CanonicalM1.write` runs `collapseAndSort(validateAndNormalize(...))` (`trading-market-data/.../dataset/CanonicalM1.java`:69); collapse keeps the first of equal complete rows and throws `M1_KEY_CONFLICT` "conflicting rows at key …" otherwise (:590–608); row equality covers every payload field plus coverage counts, quality, and source (:615–636); key = `contractId|timeframe.label|barStart.epochSecond` (:611–613); `sourceBarCount` validated nonnegative (:447). `AcquisitionRunner.canonicalize` assesses coverage and raises `MD_COVERAGE_UNRESOLVED` before writing any artifact (:215–224). `RangeFetchLoop` rejects conflicting minute keys during fetch (:350). `CsvBarReader` fails duplicate replay rows (:226). |
| S5 | Existing staging machinery and its tests (inherited, all on `main`): `TimescaleM1Stager` (`trading-app/.../marketdata/TimescaleM1Stager.java`) — `stage`:111, `verifyArtifact`:158, `earlyGate`:176, `execute`:228, `writeAll`:325, `readbackAndCheck`:405, `readCoverage`:450, `probeAfterFailure`:490; row-equality readback check includes `sourceBarCount` (:695); COPY column list carries `dollar_volume, trade_count, source_bar_count` (:342, :377). `TimescaleM1StagerTest`: `copyPreservesDigestIncludingNulls`:381, `interruptedCopyCanRetrySameId`:490, `revocationDuringCopyRollsBackStagedRows`:522, `databaseSuspensionRejectsStagingWhenJavaGateAllowsIt`:558, `wrongDigestQuarantinesStage`:586, `readerCannotReadStagingOrBaseTables`:620, `reconcileReturnsVerifiedStageUnchanged`:635, `differentContentIdentityRejected`:658, `quarantinedIdRejectsRetries`:694, `publishedStateRejectedThroughProbe`:722, `concurrentSameIdAttemptsConvergeOnOneStage`:757, `doesNotConsumeCallerOwnedIngress`:840, `zeroRowArtifactStagesWithExplicitCoverage`:880. Integration coverage: `TimescaleM1StagerIntegrationTest`, `TimescaleM1StagerAccessTest`, `TpM1AcquisitionHostTimescaleM1StagerIntegrationTest` (task 1.7 STORE-scope and clock tests). |
| S6 | [Task 2.2 licensed evidence](../../docs/plans/2026-12-22-tp-m1.2-task-2.2-evidence.md): label reconciliation runs and `data-quality.json` is written **before** canonicalization; unresolved coverage raises `MD_COVERAGE_UNRESOLVED` → lifecycle `QUALITY_BLOCKED` with no artifact, no staging (ordering inherited by 2.4). |
| S7 | `progress.md`: task 2.4 status "D2/tooling and synthetic coverage exist; TP-M1 artifact pending"; task 1.7 "Synthetic tests cover fail-closed validation and the `TimescaleM1Stager` `STORE` scope and clock"; task 1.5 "Durable archive-before-checkpoint ordering — implemented — Crash-injection tests exist"; D5 acceptance "Equal logical digests" (CSV↔DB parity precedent). |
| S8 | [2.4–2.6 implementation plan](../../docs/plans/2026-12-22-tp-m1.2-tasks-2.4-2.6-implementation.md) §4: the T08 audit (2.4.1), gap-closure option (2.4.2), TP-M1 fixture matrix (2.4.3–2.4.5), verification gates, and commit convention. Audit result recorded 2026-12-23: identical-collapse exists (S4); **no per-record quarantine artifact exists** — conflicting duplicates fail closed globally (S4); see OD-1. |

Assumptions: (a) "digest parity" means the D2/D5 logical-digest equality of REQ-MDS-009, not byte equality of the CSV file against a database dump; (b) task 2.4's deliverable is evidence that the *TP-M1 path* satisfies the inherited machinery end to end, plus the duplicate-semantics decision of OD-1; (c) coverage *classification* (five kinds) belongs to task 2.6 and is referenced here only as the inherited gate.

## 1. Use Case Definition

### 1.1 Name and brief description

**UC-M1STP-001 — Stage a TP-M1 canonical M1 generation with exact parity.** Validated canonical M1 bars produced by the TP-M1 acquisition path are frozen into the canonical CSV artifact, verified, COPY-staged into a generation-keyed TimescaleDB hypertable, and read back so that the stored rows reproduce the artifact's logical digest exactly — including nulls and exact decimals. The previous pinned generation stays immutable and readable throughout; a staged generation is invisible to readers until publication (task 2.7, out of scope here).

### 1.2 Primary actor

The TP-M1 acquisition operator path: `TpM1AcquisitionHost` → `TpM1Acquisition` → `AcquisitionRunner` → `TimescaleM1Stager` (task 1.7 composition, strict mode).

### 1.3 Supporting actors

- Massive historical API (bar source; pacing/archive/checkpoint invariants inherited from D3).
- Local TimescaleDB (staging target; migrations through V007 per U3).
- The D2 stager (`DatasetStager` SPI) and its frozen-metadata/attestation machinery.

### 1.4 System boundary

Inside: canonical validation and collapse semantics, canonical artifact writing, coverage-gate ordering, artifact verification, COPY staging, readback parity, resume/concurrency behavior, gate enforcement (STORE entitlement, readiness, purge), generation invisibility. Outside: coverage *classification* expansion (2.6), aggregate generation (2.5), publication and pointer change (2.7), Databento gap-fill merge (SPEC-M1-GAP-001), warmup (2.3), replay.

### 1.5 Trigger

WHEN the TP-M1 acquisition path reaches canonicalization with fetched bars, the platform shall execute UC-M1STP-001.

### 1.6 In scope / out of scope

**In scope:** T08 validation matrix at the TP-M1 path; duplicate collapse/conflict semantics (S4 + OD-1); canonical artifact → COPY → readback digest parity; null/decimal exactness through TP-M1 fixtures; interrupted-COPY resume and same-ID convergence; wrong-digest quarantine; zero-row explicit coverage; revocation-during-copy rollback; reader isolation; archive-before-checkpoint ordering (TP-M1.1 task 1.5); the staged-generation parity evidence deliverable.

**Out of scope:** publication/`dataset_current` (2.7); coverage five-way classification and `coverage-map.json` (2.6); aggregates (2.5); licensed runs without separate authorization; any change to D2/D3/D5 machinery semantics (this specification binds TP-M1 usage and evidence, not re-implementation).

### 1.7 Dependencies

Pinned calendar (`CME-MNQ-2026-12-21`, SHA-256 `d4dba0e…`); task 2.1 calendar identity in manifests; task 2.2 reconciliation ordering (S6); task 1.7 composition (STORE scope, clock); Docker/Testcontainers for synthetic verification; local DB migrated and writer-ready.

## 2. Flow of Events

### 2.1 Basic flow

Requirements in brackets; diagram SEQ-M1STP-001 (§2.4).

1. The TP-M1 path fetches bars (paced and resumable per the D3 invariants; archive-before-checkpoint ordering per TP-M1.1 task 1.5) [REQ-M1STP-012].
2. Label reconciliation runs; `data-quality.json` is written before canonicalization (inherited, S6) — ordering is not redefined here.
3. [REQ-M1STP-005] IF `MinuteCoverage.assess` finds unresolved relevant minutes, THEN canonicalization raises `MD_COVERAGE_UNRESOLVED` and writes nothing (S4 `AcquisitionRunner`:215–224; S6).
4. [REQ-M1STP-001] The platform validates every row: minute alignment, `bar_end = bar_start + 1 minute`, contract/range/session membership, OHLC order/positivity and tick grid, nonnegative volume/counts, checked integral limits; invalid rows are rejected with no database side effect (inherited REQ-MDS-010).
5. [REQ-M1STP-002/003] [REQ-M1STP-002] Equal complete rows at one key collapse, preserving count and provenance; [REQ-M1STP-003] conflicting rows at a key block with a stable reason (semantics per OD-1).
6. [REQ-M1STP-006] The platform writes the canonical CSV artifact in the fixed v0.1 format with frozen metadata and manifest digests (inherited REQ-MDS-007; calendar identity per task 2.1).
7. [REQ-M1STP-007] The stager verifies the artifact against the manifest digest before any COPY; a mismatch quarantines the stage and fails.
8. [REQ-M1STP-008] COPY writes rows and frozen metadata into the generation-keyed M1 hypertable; an independent readback recomputes the logical digest; attestation and `STAGED` state commit in one transaction; nothing is published or reader-visible (inherited REQ-MDS-006, BF-MDS-05).
9. [REQ-M1STP-013] The run's evidence records the staged generation with artifact digest equal to the readback logical digest — the task 2.4 deliverable.
10. [REQ-M1STP-011] Throughout, STORE-scope entitlement, database readiness, and purge-evidence gates are enforced in strict mode (inherited task 1.7 composition).

### 2.2 Alternative flows

- **AF-M1STP-01 — Zero-row artifact.** A canonical artifact with zero rows stages with explicit coverage accounting; it claims no completeness (inherited `zeroRowArtifactStagesWithExplicitCoverage`, S5:880).
- **AF-M1STP-02 — Retry after an interrupted attempt.** A same-ID retry after an uncommitted COPY converges to one staged generation with equal digests (S5:490, :757; REQ-M1STP-009).
- **AF-M1STP-03 — Reconcile an existing verified stage.** Re-running against an already-verified stage returns it unchanged; a different artifact for the same identity is rejected (S5:635, :658; REQ-M1STP-014).

### 2.3 Unwanted behavior / exception flows

Minimum guarantee in every case: the previous pinned generation stays intact and readable while authorized; no partial generation is visible; no secret or licensed payload enters logs or evidence.

| ID | Condition | Required response | Evidence |
|---|---|---|---|
| EX-M1STP-01 | Artifact digest mismatch at verification | Stage quarantined; staging fails; nothing COPYed | S5:586 `wrongDigestQuarantinesStage` |
| EX-M1STP-02 | Conflicting rows at a canonical key | Scope blocked with stable reason `M1_KEY_CONFLICT`; per OD-1, optionally with per-record quarantine evidence | S4 `CanonicalM1`:601–603; `RangeFetchLoop`:350 |
| EX-M1STP-03 | Duplicate row in canonical replay input | Canonical replay fails | S4 `CsvBarReader`:226 |
| EX-M1STP-04 | Entitlement revocation during COPY | Staged rows roll back; no partial generation | S5:522 `revocationDuringCopyRollsBackStagedRows` |
| EX-M1STP-05 | Database-side gate denies while the Java gate allows | Staging rejected (database authority wins) | S5:558 `databaseSuspensionRejectsStagingWhenJavaGateAllowsIt` |
| EX-M1STP-06 | Reader attempts to read staged rows or base tables | Denied (reader isolation) | S5:620; REQ-MDS-006 |
| EX-M1STP-07 | Retry against a quarantined generation ID | Rejected terminally | S5:694 `quarantinedIdRejectsRetries` |
| EX-M1STP-08 | Probe of a published-state generation through the staging path | Rejected | S5:722 `publishedStateRejectedThroughProbe` |
| EX-M1STP-09 | Unresolved relevant coverage before canonicalization | `MD_COVERAGE_UNRESOLVED` → `QUALITY_BLOCKED`; no artifact, no stage | S4 Runner:215–224; S6 |
| EX-M1STP-10 | Caller-owned canonical artifact passed to the stager | Not consumed or mutated by staging | S5:840 `doesNotConsumeCallerOwnedIngress` |

### 2.4 Sequence diagrams

SEQ-M1STP-001 — basic flow (gates and parity):

```mermaid
sequenceDiagram
    participant HOST as TpM1AcquisitionHost (strict)
    participant RUN as AcquisitionRunner
    participant CAN as CanonicalM1
    participant STG as TimescaleM1Stager
    participant DB as TimescaleDB

    HOST->>RUN: collect(plan, datasetId) [STORE gates: entitlement, readiness, purge]
    RUN->>RUN: fetch (paced, archive-before-checkpoint)
    RUN->>RUN: label reconcile + data-quality.json
    alt unresolved relevant coverage
        RUN-->>HOST: MD_COVERAGE_UNRESOLVED -> QUALITY_BLOCKED (nothing written)
    else coverage resolved
        RUN->>CAN: write(artifact, rows, metadata)
        CAN->>CAN: validateAndNormalize + collapseAndSort
        CAN-->>RUN: canonical CSV + manifest (logical digest)
        RUN->>STG: stage(datasetId, artifact)
        STG->>STG: verifyArtifact (manifest digest)
        STG->>DB: COPY rows + frozen metadata (one transaction)
        STG->>DB: independent readback + digest recompute
        STG-->>RUN: STAGED + attestation (reader-invisible, unpublished)
    end
```

SEQ-M1STP-002 — interrupted COPY and same-ID convergence (alt to step 8):

```mermaid
sequenceDiagram
    participant RUN as AcquisitionRunner
    participant STG as TimescaleM1Stager
    participant DB as TimescaleDB

    RUN->>STG: stage(id, artifact) attempt 1
    STG->>DB: COPY ... (interrupted before commit)
    DB-->>STG: failure; no committed stage
    Note over DB: previous pinned generation intact and readable
    RUN->>STG: stage(id, artifact) attempt 2 (or concurrent same-ID)
    STG->>DB: probe committed stage (none) -> COPY + readback + attestation
    STG-->>RUN: one staged generation, digest equal to artifact
```

## 3. Special requirements

- **Exactness:** decimal spellings that are numerically equal are one value, without rounding; null stays distinct from numeric zero; checked `long` overflow (inherited REQ-MDS-008). `dollar_volume` and `trade_count` are nullable with no default zero (master §4.3, lines 167–168).
- **Determinism:** the logical digest covers sorted normalized row values and classification-relevant frozen metadata, and excludes dataset ID, filesystem paths, timestamps, and run identifiers (inherited REQ-MDS-009).
- **Isolation:** staged data is invisible to readers and unpublished until task 2.7 (inherited REQ-MDS-006, BF-MDS-05).
- **Sanitization:** no credentials or licensed payloads in logs, evidence, or committed fixtures; synthetic fixtures carry no real prices.
- Performance targets: **TBD** — none supplied; none invented.

## 4. Preconditions

Runtime-validated (failing closed): pinned calendar loads and verifies; STORE entitlement, readiness, and purge evidence pass in strict mode; the canonical artifact is caller-owned and complete; the database schema is migrated through V007. True preconditions: task 1.7 composition wired; task 2.2 ordering in place; Docker up for Testcontainers (no silent skips).

## 5. Postconditions

- **Success:** a `STAGED` generation exists for the dataset ID with attestation; readback logical digest equals the artifact's; readers see nothing new; the previous pinned generation is untouched; the evidence records both digests (REQ-M1STP-013).
- **Failure (any EX flow):** no committed partial generation; the previous generation remains intact and readable while authorized; the failure carries a stable reason suitable for quality evidence.
- **Quarantine:** a proven-corrupt stage ID is terminally quarantined; retries against it are rejected (EX-M1STP-07).
- **Persistent effects:** frozen metadata, attestation, and `STAGED` state persist; corrections require a new dataset ID (no in-place correction, master §4.5).

## 6. Extension points

- **EP-M1STP-01 — Publication** (named between steps 9 and 10): task 2.7 consumes the staged generation; this specification defines no publication obligation.
- **EP-M1STP-02 — Coverage classification** (named at step 3): task 2.6 extends classification and the coverage map; the gate behavior in step 3 is inherited unchanged until then.
- **EP-M1STP-03 — Gap-fill merge** (named before step 3): SPEC-M1-GAP-001 inserts merged bars and lineage before canonicalization; this specification's obligations apply to whatever rows reach step 4.

## 7. Business rules and invariants

### 7.1 Rules

| ID | Rule | Provenance |
|---|---|---|
| BR-M1STP-01 | Parity means logical-digest equality (REQ-MDS-009 composition) between canonical artifact and staged rows, with value-exact preservation of nulls and decimals. Byte-level CSV-versus-dump equality is not the criterion. | Confirmed (S3, S7 D5 precedent) |
| BR-M1STP-02 | No in-place correction: corrections generate a new dataset ID and rerun dependents. | Confirmed (S2 §4.5:197) |
| BR-M1STP-03 | Canonical key = `contractId|timeframe.label|barStart.epochSecond`; equality covers every payload field plus coverage counts, quality, and source. | Confirmed (S4 `CanonicalM1`:611–636) |
| BR-M1STP-04 | Null is not zero: a null versus zero conflict is a conflicting duplicate, not an equal one. | Confirmed (S3 REQ-MDS-011) |
| BR-M1STP-05 | The coverage gate precedes artifact writing; a blocked run leaves no canonical artifact. | Confirmed (S4 Runner:215–224; S6) |
| BR-M1STP-06 | Archive-before-checkpoint ordering holds for TP-M1 fetch and resume. | Confirmed (TP-M1.1 task 1.5 crash-injection tests `AcquisitionRunnerTest`:199, :454, S7; D3 pacing/checkpoint invariants per composition-spec exclusions; S1) |
| BR-M1STP-07 | Staged ≠ published ≠ reader-visible; readers cannot reach staged rows or base tables. | Confirmed (S3 REQ-MDS-006; S5:620) |
| BR-M1STP-08 | Identical acquisition duplicates may collapse; the collapsed row keeps its count and provenance fields unchanged. | Confirmed (S2:173 permissive; S4 implementation) — see OD-2 for the count question |

### 7.2 Invariants

- INV-M1STP-01: At every observable instant, each dataset ID has at most one committed staged generation; interrupted attempts leave none (from S5:490/:757 behavior).
- INV-M1STP-02: Throughout any staging failure window, the previous pinned generation is intact and readable while authorized (S2 §4.5; S5:522).
- INV-M1STP-03: Staging never consumes or mutates the caller-owned canonical artifact (S5:840).

## 8. Domain and interface contracts

Logical contracts only; implementations stay as they are (this task binds TP-M1 usage and evidence).

- **Canonical artifact:** fixed v0.1 21-column CSV, UTF-8/no-BOM/RFC4180/LF/plain-decimal/ISO-UTC, monthly UTC partitions, frozen metadata with manifest hashes (inherited REQ-MDS-007; calendar identity fields per task 2.1). Row fields relevant to parity: `open/high/low/close` plain decimals; nullable `dollar_volume`, `trade_count`; `volume` BIGINT; `source_bar_count`, coverage counts, `quality`, `source` (S4 COPY list :342).
- **Staging interface:** internal `DatasetStager.stage(DatasetId, Path)` — caller-supplied identity, durable artifact, no public operator command (inherited REQ-MDS-002). Outcome types: `StagingResult`, generation states incl. `STAGED`, quarantine, and probe/reconcile semantics (S5).
- **Parity evidence record (task deliverable):** dataset ID, artifact logical digest, readback logical digest, row counts, coverage accounting, generation state — no prices, no credentials (REQ-M1STP-013).
- **Error families:** `M1Exception.Code.M1_KEY_CONFLICT` (row conflict), `AcquisitionException MD_COVERAGE_UNRESOLVED` (gate), `MD_RESPONSE_INVALID`/`MD_ARCHIVE_INVALID` (artifact problems), database-category failures (EX-M1STP-04/05). Stable messages feed quality evidence.

## 9. Acceptance scenarios

"Existing" = pinned by a test already on `main` (inherited machinery; re-run as regression). "TP-M1" = new test the task adds at the TP-M1 path (plan §4).

| AC ID | Requirements | Given / When / Then | Method | Status |
|---|---|---|---|---|
| AC-M1STP-001 | 001, 006, 008, 013 | Given synthetic TP-M1 fixtures through the stub provider, when a run completes, then a canonical artifact exists, staging reaches `STAGED`, and evidence records artifact digest == readback logical digest with row counts. | Integration (Testcontainers) | TP-M1 (new; plan §4.2) |
| AC-M1STP-002 | 001, EX matrix | Given rows with negative volume, off-tick prices, malformed OHLC geometry, out-of-range values, or missing required fields, when validated, then each is rejected with a stable reason and no database side effect. | Unit + integration | TP-M1 (new; plan §4.3 T08 matrix) |
| AC-M1STP-003 | 002, BR-03/04/08 | Given equal complete rows differing only in fetch order, when canonicalized, then they collapse to one bar preserving count/provenance; given a null-versus-zero or source-differing pair, then the key conflicts (OD-1 semantics). | Unit | TP-M1 (new; pins existing `collapseAndSort`) |
| AC-M1STP-004 | 003, EX-02 | Given a conflicting duplicate, when canonicalization runs, then the scope blocks with `M1_KEY_CONFLICT` and no artifact is written (plus OD-1 quarantine evidence if chosen). | Unit | TP-M1 (new) |
| AC-M1STP-005 | 004, EX-03 | Given a duplicate minute row in canonical replay input, when replay parses it, then it fails. | Unit | Existing (`CsvBarReader`:226) + TP-M1 regression |
| AC-M1STP-006 | 005, EX-09 | Given unresolved relevant coverage, when canonicalize runs, then `MD_COVERAGE_UNRESOLVED` fires and no artifact file exists afterwards. | Integration | Existing behavior (S4/S6) + TP-M1 test (plan §4.4 adjacency) |
| AC-M1STP-007 | 007, EX-01 | Given a tampered artifact, when staging runs, then the stage quarantines and fails before COPY. | Integration | Existing (`wrongDigestQuarantinesStage`:586) |
| AC-M1STP-008 | 008, BR-01/04 | Given artifacts with null `dollar_volume`/`trade_count` and exact decimals, when staged and read back, then nulls stay null, decimals round-trip exactly, and the digests are equal. | Integration | Existing (`copyPreservesDigestIncludingNulls`:381) + TP-M1 fixture (plan §4.5) |
| AC-M1STP-009 | 009, AF-02, INV-01/02 | Given an interrupted COPY, when a same-ID retry (or concurrent attempts) run, then exactly one generation stages with equal digests; the previous pinned generation stays readable; revocation mid-copy rolls back staged rows. | Integration/fault injection | Existing (:490, :522, :757) + TP-M1 resume demonstration (plan §4.6) |
| AC-M1STP-010 | 010, AF-01 | Given a zero-row artifact, when staged, then explicit coverage accounting is recorded and no completeness is implied. | Integration | Existing (:880) |
| AC-M1STP-011 | 011 | Given strict-mode composition, when gates fail at any point (origin, scope, entitlement, readiness, purge), then staging does not proceed; database-side denial overrides the Java gate. | Integration | Existing (task 1.7 composition tests; `TpM1AcquisitionHostTimescaleM1StagerIntegrationTest`; :558) |
| AC-M1STP-012 | 012 | Given fetch interruption mid-window, when the run resumes, then archive-before-checkpoint ordering holds (no checkpoint without a durable archive). | Integration | Existing (`AcquisitionRunnerTest`:199 `crashAfterArchiveBeforeCheckpointResumesIdempotently`, :454; S7 task 1.5) |
| AC-M1STP-013 | 014, AF-03, EX-06/07/08/10 | Given existing verified/quarantined/published states and reader access, when probed, then each is rejected or returned unchanged per contract; the caller-owned artifact is not consumed. | Integration | Existing (:620, :635, :658, :694, :722, :840) |
| AC-M1STP-014 | 006 (format), 008 | Given a staged TP-M1 generation, when comparing CSV and database values field by field on a sanitized fixture, then every field matches including spellings that are numerically equal but differently formatted (one logical value). | Integration | TP-M1 (new; plan §4.5) |

## 10. Traceability & verification matrix

| Req ID | Source / provenance | Flow / EX | Diagram | AC IDs | Verification method |
|---|---|---|---|---|---|
| REQ-M1STP-001 | S2 §4.3:173; S3 REQ-MDS-010; S4 — Confirmed | BF-4 | SEQ-001 | 002 | Unit + integration test |
| REQ-M1STP-002 | S2:173; S4 `collapseAndSort`:590–608 — Confirmed | BF-5 | N/A (data transformation, no interaction) | 003 | Unit test |
| REQ-M1STP-003 | S2:173; S4:601–603; S3 REQ-MDS-011 — Confirmed fail-closed; per-record quarantine **Proposed** pending OD-1 | BF-5, EX-02 | SEQ-001 (alt) | 003, 004 | Unit test + maintainer decision record |
| REQ-M1STP-004 | S4 `CsvBarReader`:226 — Confirmed | EX-03 | N/A | 005 | Unit test (existing + regression) |
| REQ-M1STP-005 | S4 Runner:215–224; S6 — Confirmed | BF-3, EX-09 | SEQ-001 (alt) | 006 | Integration test |
| REQ-M1STP-006 | S2 §4.5:197; S3 REQ-MDS-007 — Confirmed | BF-6 | SEQ-001 | 001, 014 | Integration test + inspection |
| REQ-M1STP-007 | S5 `verifyArtifact`:158, test:586 — Confirmed | EX-01 | SEQ-002 | 007 | Integration test (existing) |
| REQ-M1STP-008 | S3 REQ-MDS-008/009, BF-MDS-05; S5 `readbackAndCheck`:405, test:381 — Confirmed | BF-8 | SEQ-001/002 | 001, 008, 014 | Integration test |
| REQ-M1STP-009 | S5 tests :490/:522/:757, `probeAfterFailure`:490 — Confirmed | AF-02, EX-04 | SEQ-002 | 009 | Integration/fault-injection test |
| REQ-M1STP-010 | S5 test:880 — Confirmed | AF-01 | N/A | 010 | Integration test (existing) |
| REQ-M1STP-011 | Task 1.7 composition; S3 REQ-MDS-002/003/004/006 — Confirmed | BF-10, EX-05/06 | SEQ-001 | 011 | Integration test (existing) |
| REQ-M1STP-012 | S7 TP-M1.1 task 1.5 (`AcquisitionRunnerTest`:199, :454); S1 — Confirmed | BF-1 | N/A | 012 | Integration test (existing crash-injection) |
| REQ-M1STP-013 | S1 deliverable; S7 "TP-M1 artifact pending" — **Proposed** (task 2.4 delta) | BF-9 | SEQ-001 | 001 | Demonstration + evidence document (synthetic; licensed only under separate authorization) |
| REQ-M1STP-014 | S5 tests :620/:635/:658/:694/:722/:840 — Confirmed | AF-03, EX-06…08/10 | N/A (state rejections, no new interaction) | 013 | Integration tests (existing) |

Baseline cross-references: T08 → AC-002/003/004/005; T11 (M1 side) → AC-001/008/014 (the seven-frame aggregate half of T11 belongs to task 2.5); T13 (staging half) → AC-007/009 (publication half belongs to 2.7); `TP-M1-R07` → REQ-M1STP-003/005; D5 "equal logical digests" → BR-M1STP-01.

## 11. Quality gate

| Check | Result |
|---|---|
| Structure: use case core + supplemental sections | PASS |
| Unique IDs; no orphan references; every REQ has source, provenance, and a verification method | PASS (self-audit 2026-12-23; post-draft codebase verification pass required by the operator follows separately) |
| Provenance discipline: Confirmed vs Proposed distinct; nothing proposed stated as binding | PASS — REQ-M1STP-013 and the quarantine option in REQ-M1STP-003 are labeled |
| Existing-test citations resolve to real tests on `main` @ `23ddfbc` | PASS at draft time (S5 line numbers captured 2026-12-23); re-verified in the post-draft pass |
| Diagrams agree with textual flows | PASS (structural review); Mermaid rendering NOT VERIFIED |
| Code citations for S4 (CanonicalM1, Runner, RangeFetchLoop, CsvBarReader) | Verified 2026-12-23 by targeted inspection; post-draft pass re-checks line numbers |
| Full-reactor verification | N/A for a specification document; the task's own gate is in the plan §4 |
| ODs unresolved | OD-1, OD-2 below — both block *implementation choices*, not reading |

Open decisions:

- **OD-1 (conflicting-duplicate semantics):** master §4.3 says "conflicting duplicates quarantine"; the established D2 interpretation (REQ-MDS-011) *rejects* them fail-closed, and generation-level quarantine exists only for proven stored corruption. Option A: ratify rejection (`M1_KEY_CONFLICT`, stable reason) as satisfying §4.3/R07 — zero code change, evidence only. Option B: implement per-record quarantine evidence (plan §4 2.4.2 proposed `<root>/quarantine/<datasetId>/` + a `MD_BAR_QUARANTINED` unresolved entry) — new behavior, new tests, a deviation from D2 semantics that needs its own justification. Owner: maintainer. Recommendation on file: Option A for task 2.4 (smallest change; R07 says "block affected scope with a stable reason", which rejection does), with Option B revisited only if a future task needs partial-scope continuation.
- **OD-2 (collapsed-row count semantics):** master §4.3 "may collapse with count/provenance" is permissive. Current behavior keeps the first record's `source_bar_count` unchanged (S4:590–608). Option A: ratify keep-as-is. Option B: increment the count to reflect N fetched sources — changes canonical bytes and breaks equality with D2-era artifacts' expectations; requires migrating the equality rule. Owner: maintainer. Recommendation: Option A.

This draft makes no stakeholder-approval claim. Structural validity is not semantic proof.