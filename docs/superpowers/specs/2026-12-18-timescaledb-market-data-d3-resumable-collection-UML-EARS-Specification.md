# D3 — Resumable four-product collection: UML + EARS specification

## 0. Document metadata

| Field | Value |
|---|---|
| Specification | `SPEC-MDC-001` |
| Version | `0.1` |
| Status | **READY_FOR_REVIEW** — architect recommendations applied; document review pending |
| Scope | D3 of the v0.2 market-data POC; local `BACKTEST` only; synthetic inputs and local provider stub |
| Date | 2026-12-18 |

| Source | Evidence |
|---|---|
| S1 | [D3 implementation plan draft](../plans/2026-12-18-timescaledb-d3-resumable-collection.md), tasks D3.1–D3.2, global constraints, and Review Focus. |
| S2 | [v0.2 design catalog](./2026-12-18-timescaledb-market-data-poc-design.md#use-case-catalog-and-subcases), UC-02.1–UC-02.3, UC-06.2–UC-06.3; [deliverable order](./2026-12-18-timescaledb-market-data-poc-design.md#deliverables-and-acceptance-order), D3 row. |
| S3 | [v0.2 addendum](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md), §1 decision and scope, §2 architecture, §4 items 1–2, §6 revised milestones, §7 MD-027–MD-033. |
| S4 | [CSV baseline](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-CSV-POC-Specification-v0.1.md), §4 definitions, §5.1–§5.4 API/discovery, planning/timing, persistence, quality; §6 state machine; MD-001–MD-008, MD-013, MD-025, MD-026. |
| S5 | [D1 UML + EARS specification](../../../specifications/market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md) (ACQUIRE entitlement gate, sanitized diagnostics, readiness) and [D2 UML + EARS specification](./2026-12-18-timescaledb-market-data-d2-m1-staging-UML-EARS-Specification.md) (canonical M1 artifact, strict coverage, internal staging port). |
| S6 | [ADR 0001 — Java build and module boundaries](../../../architecture/adr/0001-java-build-and-module-boundaries.md) and [ADR 0003 — POC arbitration SPI and module topology](../../../architecture/adr/0003-poc-arbitration-spi-and-module-topology.md), module dependency rules. |
| S7 | Maintainer-accepted architect recommendations, 2026-12-18: module placement, non-duplication of D2 canonicalization/staging, file-lock + monotonic-clock pacing without Bucket4j, RestClient confined to `trading-app` with pinned version, and resolved decisions for interfaces/placement, diagnostics, revision-approval record, acquisition root, and local stub. |

**Provenance.** Confirmed = stated by a source or explicitly accepted by the maintainer in S7. Derived = necessary to preserve a confirmed outcome; the derivation is stated. Proposed = engineering detail awaiting implementation-plan review. Labels describe requirements, not implementation status.

**Source reconciliation.** S4 states the provider's published Basic limit as 5 requests per minute and proposes a 4/min conservative paced schedule; D3 adopts the shared budget in S4 MD-003 (at least 15 seconds between attempt starts, at most four attempts per rolling 60 seconds). S1 and S3 §2 reference Bucket4j and Spring RestClient; the current repository has neither spring-web nor a rate-limit dependency, and S7 resolves the dependency choice: Spring RestClient confined to `trading-app` with a BOM-managed version, no Bucket4j, and a file-lock + monotonic-clock limiter. S4's run-state names include downstream states (`AGGREGATED`, `PUBLISHED`) owned by D4; D3 stops at the D2 staging outcome.

**Applied decisions (architect recommendations).** S7 resolves the open decisions: acquisition contracts (`AcquisitionPlan`, `HistoricalMarketDataProvider`, `RawPage`) live in `trading-core` (JDK-only); acquisition orchestration (`AcquisitionPlanner`, `AcquisitionRunner`, `RawPageArchive`, `AcquisitionCheckpoint`, `RefreshWindow`) lives in `trading-market-data`; provider transport and pacing (`MassiveHistoricalProvider`, `PacedRequests`) live in `trading-app` (ADR 0001, ADR 0003). Collection flows `CanonicalM1` → `MinuteCoverage` → `DatasetStager.stage(DatasetId, Path)` and never duplicates D2 canonicalization, coverage, or staging validation, and never writes `dataset_current` or `PUBLISHED`. Pacing uses one file-lock + monotonic-clock limiter (no Bucket4j); Spring RestClient is added to `trading-app` only with its version pinned by the Spring Boot BOM (`spring-boot.version` 4.2.0). Diagnostic categories are the `MD_*` list plus existing `DATA_ACCESS_DENIED` and `DB_*`. Revision evidence is a JSON record at `<acquisition-root>/revisions/<refresh-plan-id>.json` with an explicit approval state. The acquisition root is one caller-supplied local directory path (no new public property namespace or CLI subcommand). The local HTTP stub is a test-only fixture in `trading-app` tests. No business policy is left open; §3 records the accepted technical parameters for implementation planning. No licensed data, credentials, or real provider traffic is required for D3 verification.

## 1. Use case definition

| Definition | UC-MDC-001 — Freeze acquisition plan and discover contracts | UC-MDC-002 — Fetch, archive, and checkpoint M1 pages | UC-MDC-003 — Resume interrupted collection | UC-MDC-004 — Refresh overlapping window |
|---|---|---|---|---|
| Primary actor | Acquisition caller (an internal caller; synthetic fixture harness now) | Acquisition caller with `ACQUIRE` authorization | Caller after interruption or incomplete attempt | Caller with a previous verified plan |
| Supporting actors | D1 `ACQUIRE` entitlement gate; Massive-compatible provider (local stub in automated tests); dated product/session metadata | D1 `ACQUIRE` gate; provider; shared request budget; immutable raw-page archive; checkpoint store | D1 `ACQUIRE` gate; provider; raw-page archive; checkpoint store | D1 `ACQUIRE` gate; provider; previous verified plan/archive; D2 canonical/staging contracts |
| System boundary | The Trading Platform resolves dated contracts, schedules, and the frozen common window; it performs discovery/schedule calls only under the shared budget. | The Trading Platform fetches ordered M1 pages under one shared attempt budget, archives exact response bytes and redacted provenance, advances checkpoints atomically, then normalizes and stages through D2. | The Trading Platform verifies checkpoint/archive integrity and resumes from the last durably committed verified page without skipping an unverified range. | The Trading Platform freezes a new target, rechecks an overlapping range, reuses unchanged data, and records corrections for review as new-generation work. |
| Trigger | Caller submits a freeze request (asOf, configured warmup, roots NQ/ES/YM/GC). | Caller submits a frozen plan and a caller-supplied dataset ID to collect. | Caller resumes an interrupted or incomplete plan and dataset ID. | Caller requests a refresh against a previous verified plan with a configured overlap. |
| In scope | Window/recency rules; dated outright contract discovery; spread exclusion; expiry/tick retention; dated schedule validation; planned budget. | Page validation and continuation; shared pacing; retries; raw archive and provenance; atomic checkpoints; D2 canonicalization; strict coverage; D2 staging handoff; no publication. | Checkpoint/archive hash verification; bounded requery for expired cursor; tamper handling; idempotent replay; conflict reconciliation; resume to completion. | New plan/warmup freeze; overlap re-fetch; deterministic reuse; logical comparison; revision evidence; approval-required new generation. |
| Out of scope | Contract roll selection, aggregate computation, publication, snapshot replay. | Publication/current pointer, superseding published generations, aggregate computation, replay, licensed benchmark measurement. | Repair of tampered bytes, unquarantine, or publication. | Overwriting or mutating published rows; automatic approval of corrections. |
| Dependencies | D1 `ACQUIRE` gate; S4 §5.1 discovery/schedules; dated session metadata. | Frozen plan (UC-MDC-001); D1 `ACQUIRE` gate; D2 canonical M1 artifact and `DatasetStager` staging port (D2 `STORE` gate applies there). | Frozen plan and durable checkpoint/archive from UC-MDC-002. | Previous verified plan/archive; D1 `ACQUIRE` gate; D2 staging port for the new generation. |

## 2. Flow of events

### 2.1 Basic flows

| Step | Use case | Actor or system action | Requirements |
|---|---|---|---|
| BF-MDC-01 | UC-MDC-001 | Caller submits a freeze request with asOf, configured warmup, and roots NQ/ES/YM/GC. The Trading Platform decides `ACQUIRE` entitlement from trusted origin before any provider call or durable side effect. | REQ-MDC-006, REQ-MDC-007 |
| BF-MDC-02 | UC-MDC-001 | The Trading Platform resolves dated outright contracts, expiry, effective tick size, and trade dates for all four roots, and validates the requested interval against dated versioned product schedules under the shared budget. | REQ-MDC-003, REQ-MDC-004, REQ-MDC-005 |
| BF-MDC-03 | UC-MDC-001 | The Trading Platform computes the latest common fully completed session close no later than asOf minus 8 h 15 min, freezes the common half-open UTC window plus separate warmup, records requested and actual coverage and the planned budget, and returns the immutable acquisition plan. | REQ-MDC-001, REQ-MDC-002 |
| BF-MDC-04 | UC-MDC-002 | Caller submits a frozen plan and a caller-supplied dataset ID. The Trading Platform re-verifies the plan identity and `ACQUIRE` entitlement and loads the durable checkpoint when one exists. | REQ-MDC-006, REQ-MDC-014 |
| BF-MDC-05 | UC-MDC-002 | For each required contract range, the Trading Platform requests ordered 1-minute pages of at most 50,000 rows under the shared pacing budget, inspects status, request identity, ticker/window, follows validated continuations to exhaustion, and handles transient failures under the same budget. | REQ-MDC-008, REQ-MDC-009, REQ-MDC-010, REQ-MDC-011, REQ-MDC-024, REQ-MDC-025 |
| BF-MDC-06 | UC-MDC-002 | For each validated page, the Trading Platform durably archives exact response bytes and redacted provenance by SHA-256, forces file/directory data, and atomically advances the checkpoint only after durability; repeats to exhaustion. | REQ-MDC-012, REQ-MDC-013 |
| BF-MDC-07 | UC-MDC-002 | The Trading Platform normalizes verified rows and metadata through the D2 canonical M1 contract (`CanonicalM1`), classifies strict coverage (`MinuteCoverage`), and when every declared minute is closure/observed/no-trade, submits the dataset ID and canonical artifact path to `DatasetStager.stage(DatasetId, Path)`. No publication or current pointer occurs. | REQ-MDC-019, REQ-MDC-020 |
| BF-MDC-08 | UC-MDC-003 | Caller resumes an interrupted or incomplete plan and dataset ID. The Trading Platform verifies entitlement, checkpoint and archive integrity, and resumes from the last durably committed verified page or bounded requery; then completes BF-MDC-05–07. | REQ-MDC-014, REQ-MDC-015, REQ-MDC-016 |
| BF-MDC-09 | UC-MDC-004 | Caller requests a refresh against a previous verified plan with configured overlap. The Trading Platform freezes a new plan and warmup, re-fetches the overlapping eligible range, compares logical content, reuses unchanged ranges deterministically, and records changed content as revision evidence requiring approval for a new generation. | REQ-MDC-017, REQ-MDC-018 |

**SEQ-MDC-001 — Freeze the plan and discover dated contracts**

```mermaid
sequenceDiagram
    actor C as Caller
    participant P as Trading Platform
    participant E as D1 ACQUIRE gate
    participant S as Provider (local stub in tests)
    C->>P: Freeze plan (asOf, warmup, NQ/ES/YM/GC)
    P->>E: Decide ACQUIRE entitlement for exact scope
    alt Synthetic or licensed scope authorized
        E-->>P: Authorize
        loop Paced discovery and schedule calls
            P->>S: Discovery/schedule request under shared budget
            S-->>P: Response bytes and metadata
        end
        alt Metadata and dated schedules complete
            P->>P: Compute common window, warmup, planned budget
            P-->>C: Immutable acquisition plan
        else Unknown metadata, unknown schedule, or invalid window
            P-->>C: Plan rejected; no page fetch
        end
    else Denied
        E-->>P: Deny
        P-->>C: Safe denial; no network or archive side effect
    end
```

**SEQ-MDC-002 — Fetch, archive, checkpoint, and hand off to D2 staging**

```mermaid
sequenceDiagram
    actor C as Caller
    participant P as Trading Platform
    participant B as Shared request budget
    participant S as Provider (local stub in tests)
    participant A as Raw archive and checkpoint store
    C->>P: Collect frozen plan with caller-supplied dataset ID
    loop For each required contract range and page
        P->>B: Acquire permit for one attempt
        B-->>P: Permit or wait/reject
        P->>S: Ordered M1 page request (at most 50,000 rows)
        S-->>P: Response bytes and continuation metadata
        alt Page valid
            P->>A: Persist exact bytes + redacted provenance by SHA-256
            P->>A: Force and atomically replace checkpoint
            P->>P: Continue while continuation valid, else mark range exhausted
        else Invalid status, page, or continuation
            P-->>C: Abort range; checkpoint remains last verified page
        end
    end
    P->>P: Normalize through D2 canonical M1 contract; verify strict coverage
    alt Strict coverage resolved
        P->>P: Submit dataset ID and artifact to D2 staging port
        P-->>C: Staged outcome from D2 (never published)
    else Unresolved coverage or conflict
        P-->>C: Quality blocked; no staging
    end
```

**SEQ-MDC-003 — Resume interrupted collection**

```mermaid
sequenceDiagram
    actor C as Caller
    participant P as Trading Platform
    participant A as Raw archive and checkpoint store
    participant S as Provider (local stub in tests)
    C->>P: Resume plan and dataset ID
    P->>A: Read checkpoint and verify archive/checkpoint hashes
    alt Checkpoint and archive valid, cursor current
        P->>P: Resume from last durably committed verified page
    else Cursor expired or checkpoint/archive mismatch
        P->>S: Bounded requery of verified range under shared budget
        S-->>P: Verified response or failure
        P->>P: Continue from verified range or stop for repair
    else Archived page tampered
        P->>P: Isolate page and refuse completion
        P-->>C: Safe failure; affected dataset blocked
    end
    P->>P: Continue BF-MDC-05–07 to exhaustion
    P-->>C: Stage or safe terminal outcome
```

**SEQ-MDC-004 — Refresh overlapping window**

```mermaid
sequenceDiagram
    actor C as Caller
    participant P as Trading Platform
    participant S as Provider (local stub in tests)
    C->>P: Refresh previous verified plan with configured overlap
    P->>P: Freeze new target and warmup
    P->>S: Re-fetch overlapping eligible range under shared budget
    S-->>P: Response bytes
    P->>P: Compare refreshed rows with previous verified data
    alt Overlap unchanged
        P-->>C: Reuse verified data deterministically for new dataset ID
    else Corrected historical values
        P->>P: Record revision evidence requiring approval
        P-->>C: New generation required; published rows unchanged
    end
```

### 2.2 Alternative flows

| Flow | Guard and outcome |
|---|---|
| AF-MDC-01 | At BF-MDC-05, a page shorter than the page limit still carries a continuation. Continue fetching; only a page without a continuation marks the range exhausted. REQ-MDC-010. |
| AF-MDC-02 | At BF-MDC-06/BF-MDC-08, a restart occurs between durable archive and checkpoint advance. Resume re-fetches or rediscovers the exact page; equal rows collapse, differing content requires reconciliation, and no duplicate canonical keys result. REQ-MDC-014. |
| AF-MDC-03 | At BF-MDC-09, the refreshed overlap is logically identical to the previous verified data. Reuse verified ranges deterministically: no duplicate logical bars and no content-hash change. REQ-MDC-017. |
| AF-MDC-04 | At BF-MDC-07, the window contains no observed rows because every declared minute is scheduled closure or affirmed no-trade. Coverage resolves without fabricated bars and D2 zero-row staging is permitted. REQ-MDC-019. |
| AF-MDC-05 | At BF-MDC-08, the caller supplies the same plan ID and dataset ID as an unfinished attempt. The frozen plan identity is verified and the attempt resumes without creating a new plan. REQ-MDC-014. |

### 2.3 Unwanted behavior / exception flows

| Flow | Condition, response, recovery, and minimum guarantees |
|---|---|
| EX-MDC-01 | At BF-MDC-01, BF-MDC-04 or BF-MDC-08, origin is unknown or licensed scope is absent/expired/insufficient. Deny before any provider call or archive write; emit only a safe reason; no paid fallback. Correct origin/evidence or use eligible synthetic data. REQ-MDC-006, REQ-MDC-007, REQ-MDC-022. |
| EX-MDC-02 | At BF-MDC-02–03, the requested end lies in the recency embargo, no common eligible close exists, contract identity/expiry/tick/coverage is unknown, a schedule event/holiday is unknown, or the window is invalid. Reject the plan or record an explicitly adjusted eligible end; never fetch within the embargo or guess metadata; no archive side effect. REQ-MDC-001–REQ-MDC-005, REQ-MDC-022. |
| EX-MDC-03 | At BF-MDC-02/BF-MDC-05, the deadline or attempt budget is reached or retries are exhausted. Stop issuing new requests, checkpoint the last verified page, and report an incomplete/deadline outcome; never truncate or bypass pacing. REQ-MDC-009, REQ-MDC-021, REQ-MDC-022. |
| EX-MDC-04 | At BF-MDC-02/BF-MDC-05, the provider returns an unexpected status, malformed page, 200 error payload, foreign/off-origin redirect, repeated or malformed continuation, entitlement error (401/403/400), or an unexpected ticker/window. Abort the affected range without committing completion; entitlement errors stop without retry; never submit payment. REQ-MDC-007, REQ-MDC-008, REQ-MDC-009, REQ-MDC-010, REQ-MDC-011, REQ-MDC-025. |
| EX-MDC-05 | At BF-MDC-06/BF-MDC-08, an archive write/validation fails, or archived bytes fail hash verification on reopen. Leave the checkpoint at the last verified page; detect the mismatch, isolate the page, and refuse completion for the affected dataset. REQ-MDC-012, REQ-MDC-013, REQ-MDC-016, REQ-MDC-022. |
| EX-MDC-06 | At BF-MDC-06/BF-MDC-08, the process crashes between durable archive and checkpoint advance. Resume safely with no duplicate canonical keys; any differing content is reported for reconciliation rather than overwritten. REQ-MDC-014, REQ-MDC-022. |
| EX-MDC-07 | At BF-MDC-08, the cursor expired or the checkpoint hash mismatches. Perform bounded requery of the verified range or stop for repair; never skip an unverified range. REQ-MDC-015, REQ-MDC-022. |
| EX-MDC-08 | At BF-MDC-09, refreshed overlap data differs from previously verified rows (corrected historical OHLC). Record revision evidence, require approval, and produce a new generation only; never mutate or replace a published row. REQ-MDC-018, REQ-MDC-022. |
| EX-MDC-09 | At BF-MDC-07, strict coverage has an unresolved eligible open minute or canonical validation finds a conflicting duplicate key. Block completion and stage nothing; preserve prior verified data; report a safe category. REQ-MDC-019, REQ-MDC-022. |
| EX-MDC-10 | At BF-MDC-07, the D2 staging port returns rejected, retryable, quarantined, or unavailable. Report that safe D2 outcome without publication; follow D2's retry/quarantine rules; leave no current pointer. REQ-MDC-020, REQ-MDC-022. |

### 2.4 Supplementary interaction diagrams

**SEQ-MDC-005 — D3 acquisition run lifecycle**

```mermaid
stateDiagram-v2
    state "PLANNED — frozen plan" as PLANNED
    state "FETCHING — budgeted pages and checkpoints" as FETCHING
    state "DEADLINE — checkpointed, resumable" as DEADLINE
    state "QUALITY_BLOCKED — unresolved coverage or conflict" as QUALITY_BLOCKED
    state "AUTH_BLOCKED — entitlement denied" as AUTH_BLOCKED
    state "FAILED — invalid response, tampered archive, plan failure" as FAILED
    state "STAGED — D2 staging verified, unpublished" as STAGED

    [*] --> PLANNED
    PLANNED --> FETCHING: Plan frozen and entitlement authorized
    PLANNED --> AUTH_BLOCKED: ACQUIRE denied
    PLANNED --> FAILED: Unknown metadata, unknown schedule, or invalid window
    FETCHING --> FETCHING: Page validated, archived, checkpointed
    FETCHING --> DEADLINE: Deadline or budget reached with durable checkpoint
    DEADLINE --> FETCHING: Resume from last verified page
    FETCHING --> QUALITY_BLOCKED: Strict coverage unresolved or conflict
    FETCHING --> FAILED: Invalid continuation, auth stop, or tampered archive
    FETCHING --> STAGED: Ranges exhausted, strict coverage resolved, D2 stage committed
    STAGED --> STAGED: D4 may later publish; D3 never publishes
    AUTH_BLOCKED --> [*]
    QUALITY_BLOCKED --> [*]
    FAILED --> [*]
```

`PUBLISHED`, aggregates, and the `dataset_current` transition are outside D3; D4 owns publication. A D2 stage outcome `QUARANTINED` or `REJECTED` ends the D3 attempt in a safe failure/report state and is not a D3 publication.

## 3. Special requirements

- **Security and privacy:** D3 verifies `ACQUIRE` entitlement from trusted origin before any provider call or archive write. Automated verification uses synthetic fixtures and a local provider stub; no real vendor requests are issued. Credentials and secrets never persist in files, logs, metrics, raw provenance, or diagnostics; the production provider origin is fixed; there is no paid fallback, upgrade, or external export.
- **Integrity and recoverability:** Exact response bytes are archived content-addressed by SHA-256 and remain immutable while licensed. The checkpoint advances only after archive durability and is written atomically. A resumed run starts from the last verified durable page, never skips an unverified range, detects tampered archives, and reprocesses interrupted pages idempotently. Corrected overlap data is recorded for review and requires a new generation; it never mutates published rows.
- **Pacing and request budget:** Every outbound provider attempt — discovery, schedules, page fetches, and retries — consumes one permit from one shared budget: starts are at least 15 seconds apart and no more than four attempts occur in any rolling 60-second window. Concurrent logical jobs and a second writer process share the budget through a file lock and monotonic clock; after an unclean restart with no recent request history, the first attempt waits at least 60 seconds. Pages carry at most 50,000 rows. Requests are bounded by the remaining deadline, and the deadline stops new requests without bypassing pacing.
- **Compatibility:** D3 consumes D1's entitlement gate and D2's canonical M1 artifact/coverage and internal staging port; collection flows `CanonicalM1` → `MinuteCoverage` → `DatasetStager.stage(DatasetId, Path)` without duplicating D2 canonicalization, coverage, or staging validation. D3 never marks a generation `PUBLISHED`, never writes `dataset_current`, and exposes no snapshot read operation. The default offline P0/P1 path remains database- and provider-free. No OpenSpec change is introduced. Core contracts remain JDK-only; Spring RestClient transport and pacing belong to `trading-app`.
- **Performance:** D6 owns the cold end-to-end under-600-second target and the measured licensed benchmark. D3 verifies pacing invariants and reports planned/actual attempt budgets and requested/actual coverage; no new performance target is invented here.
- **Verification:** Use a local HTTP stub, a controlled monotonic clock, synthetic fixtures, and fault injection. Include pacing/concurrency tests, pagination and continuation validation, archive tamper, crash-before-checkpoint resume, expired-cursor requery, overlap correction, strict-coverage failure, and a network-disabled offline regression. Do not assert licensed access, real provider traffic, or production readiness.

### Technical parameters (architect recommendations applied)

These are accepted engineering decisions for implementation planning (S7); functional obligations remain in §1–§8.5.

| Area | Decision |
|---|---|
| Internal interfaces | No new public CLI subcommand. `AcquisitionPlanner.freeze(Instant asOf, Duration warmup, HistoricalMarketDataProvider provider)` returns the immutable window and dated metadata; `AcquisitionRunner.collect(AcquisitionPlan plan, DatasetId id)` returns the collection/stage outcome; `RefreshWindow.forPlan(AcquisitionPlan next, AcquisitionPlan previous, Duration overlap)` computes deterministic reuse and refetch ranges; `PacedRequests.execute(Instant deadline, Supplier<RawPage>)` gates each outbound attempt including retries. Collection writes the canonical artifact with D2's `CanonicalM1.write(Path, Stream<MinuteBar>, MarketDataMetadata)`, classifies strict coverage with `MinuteCoverage.assess(MarketDataMetadata, Stream<MinuteBar>)`, and hands the artifact `Path` and dataset ID to `DatasetStager.stage(DatasetId, Path)`; no D2 validation, coverage, or staging logic is duplicated. |
| Module placement | Create `AcquisitionPlan`, `HistoricalMarketDataProvider`, `RawPage` in `trading-core:core/marketdata/` (JDK-only); `AcquisitionPlanner`, `AcquisitionRunner`, `RawPageArchive`, `AcquisitionCheckpoint`, `RefreshWindow` in `trading-market-data:marketdata/acquisition/`; `MassiveHistoricalProvider` and `PacedRequests` in `trading-app:app/marketdata/`. Per ADR 0001 and ADR 0003, core stays JDK-only and all Spring transport/configuration remains in `trading-app`. |
| Provider transport and origin | Production base is fixed to `https://api.massive.com`; callers cannot supply an alternative origin. Spring RestClient is confined to `trading-app`; its version is pinned by the Spring Boot BOM (`spring-boot.version` 4.2.0). Inject the test transport only through a test seam. |
| Dependencies | Add `org.springframework:spring-web` (RestClient) to `trading-app` only, version pinned via the existing `spring-boot-dependencies` BOM (`spring-boot.version` 4.2.0). Add no rate-limit library (no Bucket4j): the shared limiter is implemented with a file lock and monotonic clock. No new dependency is added to `trading-core` (JDK-only) or `trading-market-data`. Today `trading-app` declares `spring-boot-starter` (not `-web`) plus PostgreSQL, Flyway, Testcontainers, JUnit and ArchUnit. |
| Pacing | One shared budget represented by a file lock + monotonic clock (no Bucket4j); one permit per attempt (discovery, schedules, page fetches, retries); wait or reject a second writer process without issuing a request; 60-second cooldown after an unclean restart when recent history is unavailable. |
| Archive and checkpoint layout | One caller-supplied local acquisition root directory (no new public Spring property namespace or CLI option); beneath it follow S4 §5.3: `raw/<sha256>.json` for exact response bytes, `raw-meta/<request-fingerprint>/<page-id>.json` for redacted provenance, `checkpoints/<plan-id>.json`, and `revisions/<refresh-plan-id>.json` for revision evidence. Write `.part`, force file and directory data where supported, then atomic move. Keep the root on one filesystem with restrictive permissions and no symlink escape; raw objects are immutable while licensed. |
| Checkpoint fields | `planId`, frozen range, candidate identities, query fingerprint, last durable page digest, cursor (redacted/protected), last verified key, range status, attempt count, deadline, and retry state (S4 §5.3). |
| Plan content | Immutable asOf, common window plus separate warmup, candidates with expiry/ticks/trade dates, dated schedule version/hash, planned attempt budget, and request fingerprint. |
| Diagnostics | Accepted safe categories: `MD_PLAN_INVALID`, `MD_METADATA_UNKNOWN`, `MD_SCHEDULE_UNKNOWN`, `MD_BUDGET_DENIED`, `MD_DEADLINE`, `MD_RESPONSE_INVALID`, `MD_ARCHIVE_INVALID`, `MD_CHECKPOINT_INVALID`, `MD_COVERAGE_UNRESOLVED`, plus existing `DATA_ACCESS_DENIED` and `DB_*`. No raw payloads, secret URLs, or credentials. |
| Provider request shape | Illustrative S4 §5.1 endpoints: `/futures/v1/contracts`, `/futures/v1/schedules`, and `/futures/v1/products` (reference metadata; configured reference page size, `limit=1000` in S4) and `/futures/v1/aggs/{ticker}` with 1-minute resolution, ascending sort, and `limit=50000`; auth via supported header or secret query parameter, never persisted in provenance. |
| Revision approval | Write corrected-overlap evidence atomically to `<acquisition-root>/revisions/<refresh-plan-id>.json` with: previous/new plan IDs, previous/new dataset IDs, previous/new logical digests, the half-open overlap, changed-key counts and digests, and an approval record (`PENDING_REVIEW`, `APPROVED`, or `REJECTED`, with reviewer and decision timestamp). A changed overlap ends `PENDING_REVIEW` and stages nothing; only an explicit `APPROVED` record permits a new generation, and `REJECTED` leaves published rows unchanged. |
| Local stub | A test-only local HTTP stub under `trading-app/src/test/java/com/melg/trading/app/marketdata/` using JDK `com.sun.net.httpserver.HttpServer` (no new test dependency). Production code has no stub switch: `MassiveHistoricalProvider` uses the fixed production origin, and tests inject the stub through a package-private test seam. |

## 4. Preconditions

- A D1 entitlement gate is available and can decide `ACQUIRE` for the exact source, account, and planned scope from trusted origin. Synthetic origin is verifiable for automated runs; licensed production approval is not assumed.
- D2's canonical M1 contract, strict coverage classification, and internal `DatasetStager` staging port exist and are verified (SPEC-MDS-001).
- A provider adapter or local stub is available. Automated checks use the local stub and a controlled monotonic clock; no vendor credentials or real traffic are required.
- The operator has provisioned writable archive and checkpoint roots on the same filesystem with restrictive permissions, and a writer lock. For a fresh plan, no prior checkpoint exists; for resume/refresh, a prior plan/checkpoint/archive exists.
- The requested `asOf` instant, configured warmup, and configured overlap (for refresh) are supplied by the caller.

## 5. Postconditions

| Outcome | Observable guarantee |
|---|---|
| Plan frozen | An immutable acquisition plan records the common half-open UTC window, separate warmup, dated contracts with expiry/ticks/trade dates, dated schedule identity, requested/actual coverage, and planned attempt budget. No page archive exists yet. |
| Page archived and checkpointed | Exact response bytes are content-addressed by SHA-256 with redacted provenance; the checkpoint atomically records the last verified page only after durability; no credentials or secret URLs appear in provenance or diagnostics. |
| Collection complete and staged | Every required range is exhausted, D2 canonical validation and strict coverage are resolved, and the D2 staging port returns a verified `STAGED` outcome or another safe D2 outcome. D3 writes no `PUBLISHED` state and no `dataset_current`, and exposes no staged data. |
| Deadline / incomplete | No request is issued after the deadline; the last verified page remains durably checkpointed; an incomplete/deadline outcome is reported and the run is resumable. |
| Resumed | Resume starts from the last durably committed verified page or a bounded requery; no unverified range is skipped; an interrupted page is reprocessed idempotently without duplicate canonical keys. |
| Refreshed unchanged | Identical overlap data reuses verified ranges deterministically with no duplicate logical bars and an unchanged content hash. |
| Refreshed changed | Corrected overlap data is recorded as revision evidence requiring approval; a new generation is produced only after approval; published rows remain unchanged. |
| Rejected / denied / failed | Entitlement denial, invalid window/metadata/schedule, invalid response/continuation, tampered archive, unresolved coverage, or D2 failure produces a safe category with no unintended in-place mutation, no publication, and no paid fallback. |
| Offline compatibility | The default offline P0/P1 path preserves output and issues zero real vendor requests. |

## 6. Extension points

D4 consumes the verified staged generation and its frozen metadata for aggregates, roll maps, and publication. D2's staging port is the handoff from collection to staging. No other optional extension hooks are defined in D3.

## 7. Business rules and invariants

| ID | Rule | Requirements |
|---|---|---|
| BR-MDC-001 | The acquisition window is a common half-open UTC interval `[start, end)` for NQ, ES, YM, and GC spanning at least two calendar months, ending at the latest common fully completed session close no later than `asOf − 8 h 15 min`. Warmup is recorded separately; the recency embargo is never fetched; requested and actual coverage are recorded. | REQ-MDC-001, REQ-MDC-002 |
| BR-MDC-002 | Contract identity is dated outright identity (venue, root, full expiry, or stable provider ID) with ticker as alias; spreads/combinations are excluded; unknown identity, expiry, tick size, or coverage fails the plan rather than guessing or treating a year-digit symbol as durable identity. | REQ-MDC-003, REQ-MDC-004 |
| BR-MDC-003 | Every outbound provider attempt consumes one permit from one shared budget: starts at least 15 seconds apart and at most four attempts in any rolling 60-second window. Concurrent logical jobs and writer processes share the budget via a file lock and monotonic clock; an unclean restart waits 60 seconds when recent history is unavailable. | REQ-MDC-008, REQ-MDC-024 |
| BR-MDC-004 | Pages request ordered 1-minute bars with at most 50,000 rows, follow validated continuations to exhaustion, and are checked for status, request identity, ticker/window, and continuation chain. A short page with a continuation is not exhaustion; an invalid or foreign/repeated continuation aborts the range. | REQ-MDC-010, REQ-MDC-011, REQ-MDC-025 |
| BR-MDC-005 | Retries honor `Retry-After` (date or seconds) or bounded backoff with jitter, re-acquire a permit for every attempt, stop on entitlement/authentication errors, and never submit payment or paid fallback. Requests are bounded by the remaining deadline. | REQ-MDC-009, REQ-MDC-021 |
| BR-MDC-006 | Successful response bytes are preserved exactly and immutably by SHA-256 with redacted request provenance before any checkpoint advance; raw objects remain immutable while licensed. | REQ-MDC-012 |
| BR-MDC-007 | Checkpoints are written `.part`, forced, and atomically moved only after raw bytes and provenance are durable. A failure leaves the last verified checkpoint intact. | REQ-MDC-013 |
| BR-MDC-008 | Resume starts from the last durably committed verified page. An expired cursor or checkpoint hash mismatch triggers bounded requery of the verified range or a stop for repair; an unverified range is never skipped. | REQ-MDC-014, REQ-MDC-015 |
| BR-MDC-009 | Refresh re-fetches a configured overlapping eligible range, reuses verified identical data deterministically, and records corrected content as revision evidence requiring approval for a new generation. Published rows are never overwritten or mutated. | REQ-MDC-017, REQ-MDC-018 |
| BR-MDC-010 | Collection completes only after normalization through the D2 canonical M1 contract and strict coverage resolves every declared minute as scheduled closure, observed, or affirmed no-trade. Unknown eligible minutes or conflicting duplicates block completion; D3 never publishes or writes `dataset_current`. | REQ-MDC-019, REQ-MDC-020 |
| INV-MDC-001 | No provider request occurs before an `ACQUIRE` entitlement decision and without a permit from the shared budget. | REQ-MDC-006, REQ-MDC-007, REQ-MDC-008 |
| INV-MDC-002 | No checkpoint references a page whose exact bytes and provenance are not durably archived and hash-verified; no range is marked exhausted past an unverified segment. | REQ-MDC-012, REQ-MDC-013, REQ-MDC-014, REQ-MDC-015 |
| INV-MDC-003 | Replaying an interrupted page segment produces no duplicate canonical keys; differing content at the same key is never silently overwritten. | REQ-MDC-014, REQ-MDC-016, REQ-MDC-019 |
| INV-MDC-004 | D3 produces no `PUBLISHED` state or `dataset_current` write; the only successful D3 terminal handoff is a D2 staging outcome. | REQ-MDC-020 |

## 8. Domain and interface contracts

### 8.1 Logical terms

- **Acquisition plan:** an immutable, frozen record produced at `asOf`: the common half-open UTC window, separate warmup, dated contract candidates (identity, expiry, tick, trade dates), dated schedule identity, requested/actual coverage, and planned attempt budget. A plan ID identifies it; resuming or refreshing reuses or replaces it per UC-MDC-003/UC-MDC-004.
- **As-of freeze and recency embargo:** `asOf` is a UTC instant; the latest eligible end is the latest common fully completed session close no later than `asOf − 8 h 15 min`. The interval from that end to `asOf` is the embargo; no data inside it is fetched.
- **Warmup:** extra earlier coverage configured separately to warm up later computation; it is recorded separately and never counted as trading performance.
- **Contract identity:** venue + root + full expiry (or stable provider ID); ticker is an alias. Spreads and combinations are excluded.
- **Raw page:** exact response body bytes plus the independently validated page metadata (status, request identity, returned ticker/window, continuation/cursor, page ordering).
- **Content-addressed archive:** immutable storage of exact response bytes keyed by SHA-256, with redacted provenance (sanitized parameters, response hash, request identity, received-at, page/cursor lineage, plan ID).
- **Checkpoint:** durable progress record per plan: frozen range, candidate identities, query fingerprint, last durable page digest, cursor (redacted/protected), last verified key, range status, attempt count, deadline, and retry state.
- **Attempt permit / shared budget:** the single global pacing budget; one permit is consumed by every outbound attempt (discovery, schedules, pages, retries), shared by concurrent jobs and writer processes.
- **Bounded requery:** after an expired cursor or mismatch, re-fetch only the verified affected range with overlap and deduplication, within the same pacing budget and deadline, rather than restarting the whole window.
- **Overlap refresh:** a subsequent run over a configurable overlapping eligible range; unchanged data is reused deterministically; corrected data is revision evidence awaiting approval for a new generation.
- **Dataset ID / generation:** a caller-supplied immutable dataset identity handed with the canonical artifact to the D2 staging port (per SPEC-MDS-001).

### 8.2 Acquisition plan and provider contract

| Contract | Inputs and observable outcomes |
|---|---|
| Freeze request | Caller supplies `asOf`, configured warmup, roots NQ/ES/YM/GC, and configuration. The Trading Platform decides `ACQUIRE` entitlement from trusted origin before any provider call or side effect (`DATA_ACCESS_DENIED` on denial). |
| Discovery/schedule validation | Provider responses supply dated contract/tick/expiry metadata and dated product schedules; the Trading Platform retains required outrights, excludes spreads, rejects missing/unrecognized metadata or unknown session events, and computes the frozen common window and warmup. No page fetch occurs when validation fails. |
| Provider fetch | For an authorized contract range, the provider returns response bytes plus independently validated continuation metadata for 1-minute ascending pages of at most 50,000 rows. The provider origin is fixed to the production base; a local stub transport is injectable in tests. |
| Paging/continuation | A continuation is followed only when valid (HTTPS exact provider origin and path, no userinfo, no cross-origin redirect); a repeated/foreign/malformed continuation aborts the range. A page without a continuation marks the range exhausted even if its row count is below the page limit (while a short page with a continuation is not exhaustion). |
| Response parsing | Prices parse as exact decimals (no binary floating point); integer counts and epoch nanoseconds use checked conversion and floor arithmetic; ticker and requested window are validated per row; status and request identity are inspected and a 200 error payload is a failure. |

### 8.3 Archive, checkpoint, resume, and refresh contract

| Contract | Inputs and observable outcomes |
|---|---|
| Raw archive | On a validated page, write exact response bytes to a content-addressed immutable object keyed by SHA-256, plus redacted provenance (no credentials or secret-bearing URLs). Raw objects are immutable while licensed; no git commits, cloud sync, or shared drives. |
| Checkpoint durability | Write a `.part` temporary file, force file and directory data where supported, then atomically move to the checkpoint path. Advance the checkpoint only after the raw bytes and provenance are durable. Failure leaves the previous checkpoint intact. |
| Resume and requery | Verify entitlement and checkpoint/archive integrity before access; resume from the last durably committed verified page. An expired cursor or checkpoint hash mismatch triggers bounded requery of the verified range or a stop for repair; an unverified segment is never skipped. |
| Tamper detection | Reopening archived bytes verifies their digest; a mismatch isolates the page and refuses completion for the affected dataset. |
| Idempotent replay | A crash between archive durability and checkpoint advance is resumed safely: replayed equal rows collapse, differing rows require reconciliation, and no duplicate canonical keys result. |
| Refresh / revision | Re-fetch a configured overlapping eligible range, compare logical content with previous verified data; identical content reuses verified ranges deterministically; corrected content is recorded as revision evidence requiring approval for a new generation; previously published rows are never changed. |
| Coverage and staging handoff | Normalize verified rows/metadata with D2 `CanonicalM1`, classify strict coverage with `MinuteCoverage`, and block completion on any unresolved eligible minute or conflicting duplicate (no duplicate D2 validation logic). On success, submit the caller-supplied dataset ID and artifact path to `DatasetStager.stage(DatasetId, Path)`; D2 owns the `STAGED`/`QUARANTINED`/retryable outcome and D3 never writes `PUBLISHED` or `dataset_current`. |

### 8.4 Lifecycle outcomes

- `PLANNED`: a frozen plan exists with dated contracts, schedules, window/warmup, and budget; no page archive yet.
- `FETCHING`: pages are requested under the shared budget; each validated page is archived then checkpointed atomically; a deadline or budget stop leaves a resumable durable checkpoint.
- `DEADLINE`: no new request is issued; the last verified page is durably checkpointed; the attempt is incomplete and resumable.
- `STAGED`: all required ranges are exhausted, D2 canonicalization and strict coverage resolve every declared minute, and the D2 staging port returns a verified `STAGED` outcome (unpublished, reader-invisible per D2).
- `AUTH_BLOCKED`, `QUALITY_BLOCKED`, `FAILED`: safe terminal-for-attempt states for entitlement denial, unresolved coverage/conflict, and invalid response/continuation/tampered archive/plan failure, respectively. None publishes or writes `dataset_current`.
- `PUBLISHED`/`AGGREGATED`: produced only by D4; not a D3 outcome.

### 8.5 EARS requirements

| ID | Provenance | Obligation |
|---|---|---|
| REQ-MDC-001 | Confirmed S1, S2 UC-02.1, S4 MD-001 | WHEN an acquisition plan is frozen at a UTC asOf instant for NQ, ES, YM, and GC, the Trading Platform shall compute one common half-open UTC window spanning at least two calendar months ending at the latest common fully completed session close no later than asOf minus 8 h 15 min, include configured warmup separately, and record the exact requested and actual coverage. |
| REQ-MDC-002 | Confirmed S4 MD-001-N, S1 | IF the requested end lies within the recency embargo or no common eligible session close exists, THEN the Trading Platform shall reject the plan or explicitly move the end to the eligible close and record the actual interval; it shall never fetch data inside the embargo. |
| REQ-MDC-003 | Confirmed S1, S2 UC-02.1, S4 MD-004 | WHEN freezing an acquisition plan, the Trading Platform shall resolve dated outright contracts for each root over the full requested interval from dated product/contract metadata, exclude spreads and combinations, and retain full expiry, effective tick size, and trade dates. |
| REQ-MDC-004 | Confirmed S4 MD-004-N, S1 | IF contract identity, expiry, tick size, or required coverage is missing or unrecognized, THEN the Trading Platform shall fail the plan and shall not guess a ticker, maturity, or year-digit identity. |
| REQ-MDC-005 | Confirmed S2 UC-02.1, S4 MD-013 | WHEN validating contract ranges against product sessions, the Trading Platform shall use the dated versioned exchange schedule for each product and contract; IF a session event or holiday schedule for an affected interval is unknown, THEN it shall reject the affected interval rather than assume a regular day. |
| REQ-MDC-006 | Confirmed S3 §1, S4 MD-002, S5 REQ-MDL-009–010 | WHEN discovery, schedule, page-fetch, resume, or refresh activity is requested, the Trading Platform shall decide ACQUIRE entitlement for the exact source, account, and planned scope from trusted origin before any provider request or durable side effect. |
| REQ-MDC-007 | Confirmed S3 §1, S4 MD-002-N/MD-026-N, S5 REQ-MDL-011–012 | WHEN trusted metadata verifies synthetic origin, the Trading Platform shall authorize ACQUIRE without vendor credentials or licensed evidence; IF origin is unverified or licensed coverage is absent, expired, or insufficient, THEN it shall deny before any network or archive side effect and shall not submit a paid request or fallback. |
| REQ-MDC-008 | Confirmed S2 UC-02.2, S4 MD-003 | The Trading Platform shall pace every outbound provider attempt — discovery, schedules, page fetches, and retries — through one shared budget so that attempt starts are at least 15 seconds apart and at most four attempts occur in any rolling 60-second window, consuming one permit per attempt. |
| REQ-MDC-009 | Confirmed S2 UC-02.2, S4 MD-006 | WHEN a transient provider failure occurs, the Trading Platform shall honor Retry-After when present or a bounded backoff with jitter, re-acquire a permit for every retry, and bound the request by the remaining deadline; IF an entitlement or authentication error occurs, THEN it shall stop without retry or paid fallback. |
| REQ-MDC-010 | Confirmed S2 UC-02.2, S4 MD-005 | WHEN fetching an authorized contract range, the Trading Platform shall request 1-minute bars in ascending time order with a page size of at most 50,000 rows, inspect every page (including a short page that still carries a continuation), follow validated continuations to exhaustion, and verify response status, request identity, and returned range. |
| REQ-MDC-011 | Confirmed S4 MD-005-N, S1 | IF a continuation is foreign (not HTTPS on the exact provider origin/path, contains userinfo, or redirects off-origin), repeated, malformed, or the response status/range is unexpected, THEN the Trading Platform shall abort the affected range without committing completion. |
| REQ-MDC-012 | Confirmed S2 UC-02.3, S4 MD-007, S4 §5.3 | WHEN a page is successfully received and validated, the Trading Platform shall preserve its exact response bytes and redacted provenance in a content-addressed SHA-256 archive before advancing any checkpoint, excluding credentials and secret-bearing URLs from provenance. |
| REQ-MDC-013 | Confirmed S2 UC-02.3, S4 §5.3 | WHEN a page is archived, the Trading Platform shall write the checkpoint through a temporary file, force file and directory data where supported, and atomically replace the checkpoint only after the raw bytes and provenance are durable; IF archive write or validation fails, THEN the checkpoint remains at the last verified page. |
| REQ-MDC-014 | Confirmed S2 UC-06.2, S4 MD-008 | IF acquisition is interrupted after archive durability but before the checkpoint advance, THEN the Trading Platform shall resume safely by re-fetching or rediscovering the affected page so that no duplicate canonical keys result and equal rows collapse while differing content is flagged for reconciliation. |
| REQ-MDC-015 | Confirmed S2 UC-06.2, S4 MD-008-N | WHEN resuming an interrupted attempt, the Trading Platform shall verify entitlement, checkpoint integrity/hash, and archive hashes from the last durably committed verified page; IF the cursor expired or the checkpoint hash mismatches, THEN it shall perform a bounded requery of the verified range or stop for repair and shall never skip an unverified range. |
| REQ-MDC-016 | Confirmed S4 MD-007-N | IF archived page bytes fail hash verification on reopen, THEN the Trading Platform shall detect the mismatch, isolate the page, and refuse completion for the affected dataset. |
| REQ-MDC-017 | Confirmed S2 UC-06.3, S4 MD-025 | WHEN a refresh runs against a previous verified plan with configured overlap, the Trading Platform shall freeze a new plan and warmup, re-fetch the overlapping eligible range, compare logical content, and reuse verified unchanged ranges deterministically without duplicate logical bars. |
| REQ-MDC-018 | Confirmed S2 UC-06.3, S4 MD-025-N, S3 MD-029 | IF refreshed overlapping data differs from previously verified data, THEN the Trading Platform shall record revision evidence and require approval; it shall produce a new generation only and shall never overwrite or mutate published rows. |
| REQ-MDC-019 | Confirmed S2 UC-02.3/UC-03.2, S4 MD-012, S5 D2 | WHEN collection completes for a dataset, the Trading Platform shall normalize verified rows and metadata through the D2 canonical M1 contract and classify every declared minute as scheduled closure, observed, affirmed no-trade, or unknown, and shall block completion/staging if any eligible open minute remains unknown or a conflicting duplicate key exists. |
| REQ-MDC-020 | Confirmed S3 §4, S5 D2 REQ-MDS-002/019, S1 | WHEN canonical rows, metadata, and strict coverage are verified, the Trading Platform shall submit the caller-supplied dataset ID and canonical artifact to the D2 staging port and shall not mark a generation `PUBLISHED`, write `dataset_current`, or expose staged data. |
| REQ-MDC-021 | Confirmed S2 UC-02.2, S4 §5.2/MD-006, S1 | WHEN the deadline or attempt budget is reached, the Trading Platform shall stop issuing new provider requests, preserve the last verified durable checkpoint, and report an incomplete/deadline outcome without truncating or bypassing pacing. |
| REQ-MDC-022 | Confirmed S4 MD-026, S5 REQ-MDL-013 | WHEN reporting acquisition, discovery, pacing, archive, resume, refresh, entitlement, or coverage failures, the Trading Platform shall identify a safe category and bounded counts/timing/status/hashes without exposing credentials, secret-bearing URLs, raw market-data values, or unsanitized causes. |
| REQ-MDC-023 | Confirmed S4 MD-026-N, S3 §1, S5 REQ-MDL-007, S1 | WHERE the default offline profile or automated tests run, the Trading Platform shall preserve existing P0/P1/D1/D2 behavior with zero real vendor requests, keep the production provider origin fixed and not caller-overridable, and make the local stub transport injectable only in tests. |
| REQ-MDC-024 | Derived from S4 MD-003-P/N shared-budget rule | The Trading Platform shall share the single budget across concurrent logical jobs and separate writer processes through a file lock and monotonic clock, waiting or rejecting a second writer without issuing a request, and after an unclean restart when recent request history is unavailable shall wait at least 60 seconds before the first attempt. |
| REQ-MDC-025 | Confirmed S4 §5.1 | WHEN parsing a validated response page, the Trading Platform shall parse prices as exact decimal values without binary floating point, convert integer counts and epoch nanoseconds with checked conversion and floor arithmetic, and validate ticker and requested window for every row. |

## 9. Acceptance scenarios

| ID | Requirements | Given / When / Then |
|---|---|---|
| AC-MDC-001 | REQ-MDC-001, REQ-MDC-002 | **Given** a fixed asOf instant and four roots NQ/ES/YM/GC, **when** a plan is frozen, **then** one common half-open UTC window of at least two calendar months ends at the latest common fully completed session close no later than asOf minus 8 h 15 min, warmup is recorded separately, requested and actual coverage are recorded, and a request inside the recency embargo is rejected or moved with the actual interval recorded and never fetched. |
| AC-MDC-002 | REQ-MDC-003, REQ-MDC-004, REQ-MDC-005 | **Given** dated December and March equity contracts plus a spread, a missing expiry/unrecognized identity, and separately a DST-transition session and an unknown holiday schedule, **when** discovery and schedule validation run, **then** required outrights retain expiry/tick/trade dates with spreads excluded, missing/unrecognized metadata fails the plan without guessing, the dated schedule determines DST boundaries, and an unknown session event rejects the affected interval rather than assuming a regular day. |
| AC-MDC-003 | REQ-MDC-006, REQ-MDC-007 | **Given** trusted synthetic origin, separately unknown origin, and licensed origin lacking written coverage or with expired coverage, **when** discovery, schedule, fetch, resume, or refresh is requested, **then** synthetic authorizes without credentials, while unknown/uncovered origins are denied before any provider request or archive write and without a paid fallback. |
| AC-MDC-004 | REQ-MDC-008, REQ-MDC-009, REQ-MDC-024 | **Given** eight scheduled attempts across concurrent logical jobs and a second writer process, and separately a 429 with Retry-After of 70 seconds, a transient 5xx, an entitlement 403, and a remaining deadline, **when** attempts execute, **then** starts are at least 15 seconds apart and never exceed four in any rolling 60-second window, every retry re-acquires a permit and honors the longer delay, auth stops without retry, the second writer waits or is rejected without issuing a request, an unclean restart waits 60 seconds when history is unavailable, and no request starts after the deadline. |
| AC-MDC-005 | REQ-MDC-010, REQ-MDC-011, REQ-MDC-025 | **Given** two pages where the second is the last page without a continuation, separately a short page that still carries a continuation, and separately an unexpected status, malformed page, off-host/foreign or repeated continuation, off-origin redirect, and a 200 error payload, **when** fetching runs, **then** valid pages follow continuations to exhaustion, each invalid case aborts the range without committing completion, decimals/epoch/count parsing is exact and checked, and ticker/window are validated per row. |
| AC-MDC-006 | REQ-MDC-012, REQ-MDC-013 | **Given** a valid page and separately an archive write or validation failure, **when** persistence runs, **then** exact response bytes with redacted provenance (no credentials or secret URLs) are written content-addressed by SHA-256 and forced to disk before the checkpoint atomically advances; a failure leaves the checkpoint at the last verified page. |
| AC-MDC-007 | REQ-MDC-014, REQ-MDC-015 | **Given** an interruption after archive durability but before the checkpoint, and separately an expired cursor or checkpoint hash mismatch, **when** the run resumes, **then** replay/re-fetch is safe with no duplicate canonical keys, and an expired cursor or checkpoint mismatch triggers a bounded requery of the verified range or a stop for repair, never skipping an unverified range. |
| AC-MDC-008 | REQ-MDC-016 | **Given** archived page bytes modified after storage, **when** the archive is reopened, **then** the byte digest mismatch is detected, the page is isolated, and completion for the affected dataset is refused. |
| AC-MDC-009 | REQ-MDC-017, REQ-MDC-018 | **Given** a refresh against the previous verified plan with an identical overlapping session and separately corrected historical OHLC in the overlap, **when** refresh runs, **then** the identical overlap reuses verified data with no duplicate logical bars and unchanged content hash, while a correction records revision evidence, requires approval, and produces a new generation without changing any previously published row. |
| AC-MDC-010 | REQ-MDC-019, REQ-MDC-020 | **Given** a complete synthetic four-product fixture, separately a fixture with an unresolved eligible open minute and a conflicting duplicate key, **when** collection completes, **then** valid rows are normalized through the D2 canonical M1 contract and strict coverage classification, complete strict coverage is handed to the D2 staging port with the caller-supplied dataset ID and returns a D2 outcome with no `PUBLISHED` state or `dataset_current` write, and unresolved coverage/conflict blocks completion without staging. |
| AC-MDC-011 | REQ-MDC-021 | **Given** a run whose deadline or attempt budget is reached mid-range, **when** the deadline arrives, **then** no new request starts, the last verified page remains durably checkpointed, an incomplete/deadline outcome is reported, and pacing is not truncated or bypassed. |
| AC-MDC-012 | REQ-MDC-022 | **Given** failure-injection inputs containing credential, secret-bearing URL, market-data row-value, and exception sentinels across plan, discovery, pacing, fetch, archive, resume, refresh, coverage, and entitlement paths, **when** each fails, **then** captured output names a safe category and bounded counts/timing/hashes without containing any sentinel. |
| AC-MDC-013 | REQ-MDC-023 | **Given** the default offline profile and the automated synthetic test suite, **when** acquisition/provider code is present and offline replay runs, **then** existing P0/P1/D1/D2 behavior is preserved with zero real vendor requests, the production provider origin is fixed and not caller-overridable, and the local stub transport is injectable only in tests. |

## 10. Traceability & verification matrix

| Requirement ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
|---|---|---|---|---|---|
| REQ-MDC-001 | S2 UC-02.1 / S4 MD-001 / S1; confirmed | UC-MDC-001 / BF-MDC-03 | SEQ-MDC-001, SEQ-MDC-005 | AC-MDC-001 | Plan-freeze contract test with controlled clock |
| REQ-MDC-002 | S4 MD-001-N / S1; confirmed | UC-MDC-001 / BF-MDC-03, EX-MDC-02 | SEQ-MDC-001 | AC-MDC-001 | Recency-embargo rejection/adjustment test |
| REQ-MDC-003 | S2 UC-02.1 / S4 MD-004 / S1; confirmed | UC-MDC-001 / BF-MDC-02 | SEQ-MDC-001 | AC-MDC-002 | Dated contract discovery stub test |
| REQ-MDC-004 | S4 MD-004-N / S1; confirmed | UC-MDC-001 / BF-MDC-02, EX-MDC-02 | SEQ-MDC-001 | AC-MDC-002 | Unknown-metadata plan-failure test |
| REQ-MDC-005 | S2 UC-02.1 / S4 MD-013; confirmed | UC-MDC-001 / BF-MDC-02, EX-MDC-02 | SEQ-MDC-001 | AC-MDC-002 | DST/holiday/unknown-schedule test |
| REQ-MDC-006 | S3 §1 / S4 MD-002 / S5 REQ-MDL-009–010; confirmed | UC-MDC-001/002 / BF-MDC-01, EX-MDC-01 | SEQ-MDC-001 | AC-MDC-003 | Protected side-effect probe |
| REQ-MDC-007 | S3 §1 / S4 MD-002-N/MD-026-N / S5 REQ-MDL-011–012; confirmed | UC-MDC-001/002 / BF-MDC-01, EX-MDC-01 | SEQ-MDC-001 | AC-MDC-003 | Origin authorization/denial contract tests |
| REQ-MDC-008 | S2 UC-02.2 / S4 MD-003; confirmed | UC-MDC-002 / BF-MDC-05 | SEQ-MDC-002 | AC-MDC-004 | Monotonic-clock pacing test (15 s / 4 per 60 s) |
| REQ-MDC-009 | S2 UC-02.2 / S4 MD-006; confirmed | UC-MDC-002 / BF-MDC-05, EX-MDC-03/04 | SEQ-MDC-002 | AC-MDC-004 | Retry-After/backoff/auth-stop/deadline test |
| REQ-MDC-010 | S2 UC-02.2 / S4 MD-005; confirmed | UC-MDC-002 / BF-MDC-05 | SEQ-MDC-002 | AC-MDC-005 | Pagination/continuation stub test |
| REQ-MDC-011 | S4 MD-005-N / S1; confirmed | UC-MDC-002 / BF-MDC-05, EX-MDC-04 | SEQ-MDC-002 | AC-MDC-005 | Foreign/repeated/malformed continuation abort test |
| REQ-MDC-012 | S2 UC-02.3 / S4 MD-007 / §5.3; confirmed | UC-MDC-002 / BF-MDC-06 | SEQ-MDC-002 | AC-MDC-006 | Archive byte/provenance/hash test |
| REQ-MDC-013 | S2 UC-02.3 / S4 §5.3; confirmed | UC-MDC-002 / BF-MDC-06, EX-MDC-05 | SEQ-MDC-002 | AC-MDC-006 | Atomic checkpoint/durability ordering test |
| REQ-MDC-014 | S2 UC-06.2 / S4 MD-008; confirmed | UC-MDC-003 / BF-MDC-08, EX-MDC-06 | SEQ-MDC-003 | AC-MDC-007 | Crash-between-archive-and-checkpoint resume test |
| REQ-MDC-015 | S2 UC-06.2 / S4 MD-008-N; confirmed | UC-MDC-003 / BF-MDC-08, EX-MDC-07 | SEQ-MDC-003 | AC-MDC-007 | Expired-cursor/checkpoint-mismatch requery test |
| REQ-MDC-016 | S4 MD-007-N; confirmed | UC-MDC-003 / BF-MDC-08, EX-MDC-05 | SEQ-MDC-003 | AC-MDC-008 | Archive tamper detection/isolation test |
| REQ-MDC-017 | S2 UC-06.3 / S4 MD-025; confirmed | UC-MDC-004 / BF-MDC-09 | SEQ-MDC-004 | AC-MDC-009 | Refresh identical-overlap determinism test |
| REQ-MDC-018 | S2 UC-06.3 / S4 MD-025-N / S3 MD-029; confirmed | UC-MDC-004 / BF-MDC-09, EX-MDC-08 | SEQ-MDC-004 | AC-MDC-009 | Overlap-correction revision-evidence/new-generation test |
| REQ-MDC-019 | S2 UC-02.3/UC-03.2 / S4 MD-012 / S5 D2; confirmed | UC-MDC-002/004 / BF-MDC-07, EX-MDC-09 | SEQ-MDC-002 | AC-MDC-010 | D2 canonicalization/strict-coverage fixture test |
| REQ-MDC-020 | S3 §4 / S5 D2 REQ-MDS-002/019 / S1; confirmed | UC-MDC-002 / BF-MDC-07, EX-MDC-10 | SEQ-MDC-002, SEQ-MDC-005 | AC-MDC-010 | D2 staging-port handoff/no-publication test |
| REQ-MDC-021 | S2 UC-02.2 / S4 §5.2/MD-006 / S1; confirmed | UC-MDC-002 / BF-MDC-05, EX-MDC-03 | SEQ-MDC-002, SEQ-MDC-005 | AC-MDC-011 | Deadline/budget stop-and-checkpoint test |
| REQ-MDC-022 | S4 MD-026 / S5 REQ-MDL-013; confirmed | UC-MDC-001–004 / EX-MDC-01–10 | SEQ-MDC-001–003 | AC-MDC-012 | Failure-output sentinel tests |
| REQ-MDC-023 | S4 MD-026-N / S3 §1 / S5 REQ-MDL-007 / S1; confirmed | UC-MDC-002 / EX-MDC-04 | SEQ-MDC-002 | AC-MDC-013 | Offline regression + fixed-origin/stub-injection test |
| REQ-MDC-024 | Derived from S4 MD-003-P/N | UC-MDC-002 / BF-MDC-05 | SEQ-MDC-002 | AC-MDC-004 | File-lock/concurrency/restart-cooldown test |
| REQ-MDC-025 | S4 §5.1; confirmed | UC-MDC-002 / BF-MDC-05 | SEQ-MDC-002 | AC-MDC-005 | Decimal/epoch/count parsing test |

## 11. Quality gate

| Check | Result | Basis |
|---|---|---|
| Structure, stable IDs, and traceability | PASS | Core use case sections plus supplemental contracts; 25 requirements, 13 acceptance scenarios, 10 business rules, and 4 invariants with no duplicate IDs. Every requirement maps to at least one acceptance scenario and verification method. |
| EARS syntax and provenance | PASS | Every requirement names the Trading Platform, uses an applicable shall pattern, and identifies its source/provenance. |
| Actor/system boundaries and guarantees | PASS | Caller submits freeze/collect/resume/refresh requests; the system authorizes, paces, fetches, archives, checkpoints, normalizes, and reports; failure and recovery guarantees are stated for each path. |
| Scenario/diagram consistency | PASS | Basic, alternate, exception, resume, refresh, and lifecycle diagrams match the prose flows; D3 never publishes. |
| Mermaid rendering | NOT VERIFIED | Diagrams are source-level artifacts; no Mermaid renderer was run for this document. |
| Codebase reconciliation | PASS | CodeGraph inspection confirmed D1 `EntitlementGate`/`AccessScope` (`ACQUIRE`, `STORE`, `REPLAY` operations) and D2 `DatasetStager` (`stage(DatasetId, Path)` / `reconcile(DatasetId, Path)`), `TimescaleM1Stager`, `CanonicalM1`, `MinuteCoverage`, `MarketDataMetadata`, `MinuteBar`, `CoverageAssessment` exist; `trading-core` is JDK-only (enforcer bans non-test dependencies) and `trading-market-data` depends on it; `trading-app` declares `spring-boot-starter` (not `spring-boot-starter-web`) plus PostgreSQL/Flyway/Testcontainers/JUnit/ArchUnit and no spring-web or Bucket4j; no acquisition/provider classes or HTTP transport exist yet; the existing offline CSV path is separate. These are future D3 obligations, not claimed existing behavior. |
| Runtime/implementation verification | NOT VERIFIED | This specification is document-only; no acquisition/planner/provider/archive/checkpoint/refresh implementation exists, so no acceptance scenario has been exercised. |
| Document approval | NOT VERIFIED | Architect recommendations are applied (S7); this specification awaits maintainer review before claiming APPROVED status. |
