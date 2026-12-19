# D2 — Exact, recoverable M1 staging: UML + EARS specification

## 0. Document metadata

| Field | Value |
|---|---|
| Specification | `SPEC-MDS-001` |
| Version | `0.1` |
| Status | **READY_FOR_REVIEW** — design decisions confirmed; document review pending |
| Scope | D2 of the v0.2 market-data POC; local `BACKTEST` only; synthetic inputs |
| Date | 2026-12-18 |

| Source | Evidence |
|---|---|
| S1 | [D2 implementation plan draft](../plans/2026-12-18-timescaledb-d2-m1-staging.md), task outlines and Review Focus. |
| S2 | [v0.2 design catalog](./2026-12-18-timescaledb-market-data-poc-design.md#use-case-catalog-and-subcases), UC-03.1, UC-03.2, UC-05.2, and UC-06.1; [deliverable order](./2026-12-18-timescaledb-market-data-poc-design.md#deliverables-and-acceptance-order), D2 row. |
| S3 | [v0.2 addendum](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md), §§3–4 repository/publication rules, §6 M1/M3 scope, MD-028, and MD-029. |
| S4 | [CSV baseline](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-CSV-POC-Specification-v0.1.md), §5.3 canonical persistence and manifest, §5.4 quality rules, and MD-008, MD-009, MD-011, MD-012, MD-019. |
| S5 | [D1 UML + EARS specification](../../../specifications/market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), readiness, role separation, entitlement-before-side-effect, sanitized diagnostics, and offline independence. |
| S6 | Maintainer-confirmed design decisions from the D2 working session, 2026-12-18: Q1 invocation boundary; Q2 frozen input; Q3 coverage boundary; Q4 commit unit; Q5 schema readiness; Q6 retry/quarantine; Q7 concurrency; Q8 decimal identity; Q9 coverage evidence ownership; Q10 artifact publication; Q11 persisted metadata; Q12 digest composition; Q13 storage layout; Q14 caller-supplied identity; Q15 canonical schema. |

**Provenance.** Confirmed = stated by a source or explicitly accepted by the maintainer in S6. Derived = necessary to preserve a confirmed outcome. Proposed = engineering detail awaiting implementation-plan review. Labels describe requirements, not implementation status.

**Source reconciliation.** S3's addendum sketches the M1 key as `(dataset_id, contract_id, bar_start)`; D2 extends it with `timeframe` (S6 Q13) because the staging key must name the resolved timeframe. S3's proposed `dataset_generation` carries wide metadata columns; V001 implements only `(dataset_id, state)`, so the persisted metadata/evidence and attestation columns D2 requires are added by V002.

**Confirmed scope decisions.** D2 is an internal staging capability, not an operator command. It consumes an immutable canonical artifact selected by the caller, using a caller-supplied dataset ID. It requires packaged migrations through V002. It loads directly into the final generation-keyed M1 hypertable in one transaction, persists frozen classification metadata and an attestation, never publishes, and keeps staged data unreadable to the operational reader. A verified empty range is valid. Equivalent decimal spellings denote one exact value; null is not zero. Quarantine is terminal for that dataset ID.

**Open decisions.** No business policy is left open. Proposed implementation details (serialization format parameters, hash algorithm, diagnostic labels, and physical relation names beyond the confirmed M1 hypertable) are listed in §3 for plan review and do not alter §1–§8.5 obligations. Licensed-data qualification, provider acquisition, publication, and benchmarks remain in later deliverables.

## 1. Use case definition

| Definition | UC-MDS-001 — Prepare canonical M1 artifact | UC-MDS-002 — Stage and attest M1 generation | UC-MDS-003 — Reconcile staged generation |
|---|---|---|---|
| Primary actor | Caller (a synthetic fixture harness now; D3 acquisition later) | Caller with `STORE` authorization | Caller after interruption, uncertain commit, or suspected corruption |
| Supporting actors | Trusted origin metadata and D1 entitlement gate | D1 entitlement gate; local database service and operator-provisioned role/migrations | Trusted origin metadata; local database service; caller's durable artifact |
| System boundary | The Trading Platform validates and freezes rows and metadata into a durable canonical artifact. No database write occurs. | The Trading Platform re-verifies the artifact and stores rows, frozen metadata, and a matching attestation atomically in TimescaleDB. It does not publish or serve reads. | The Trading Platform compares the verified artifact with stored evidence and reports, reuses, retries, or quarantines the generation. |
| Trigger | Caller submits typed M1 rows and frozen metadata for a new dataset ID. | Caller submits the dataset ID and durable artifact through the internal staging port. | Caller submits the same ID and artifact after an interruption, uncertain result, or integrity concern. |
| In scope | Canonical v0.1 format; row/tick/schedule validation; duplicate and coverage classification; content digest; durable atomic artifact publication. | Entitlement and schema readiness; same-ID serialization; exact COPY to the final M1 hypertable; independent readback digest; persisted metadata/attestation in one transaction; isolation of staged data. | Verified reuse; rejection of a different artifact for a valid stage; retry after an uncommitted attempt; terminal quarantine after proven stored corruption; transient failure without state mutation. |
| Out of scope | Provider calls, schedule inference, acquisition checkpoints, licensed evidence qualification. | Publication/current-pointer switch, snapshot read API, aggregates, roll maps, replay, retention/compression automation. | Automatic repair of corrupted rows, unquarantine, or publication. Corrected content uses a new dataset ID. |
| Dependencies | D1 `STORE` authorization for verified synthetic origin. | Artifact from UC-MDS-001; D1 DB readiness extended to require V002; operational writer/reader grants. | Artifact from UC-MDS-001 and staging state created by UC-MDS-002. |

## 2. Flow of events

### 2.1 Basic flows

| Step | Use case | Actor or system action | Requirements |
|---|---|---|---|
| BF-MDS-01 | UC-MDS-001 | Caller submits a caller-owned dataset ID, M1 rows, and frozen metadata through the internal port. The Trading Platform decides `STORE` entitlement from trusted origin before creating the artifact. | REQ-MDS-002, REQ-MDS-003, REQ-MDS-004 |
| BF-MDS-02 | UC-MDS-001 | The Trading Platform validates rows, normalizes numeric identity, collapses equal duplicates, rejects conflicts, and resolves every declared minute as closure, observed, proven no-trade, or unknown. | REQ-MDS-007–REQ-MDS-013 |
| BF-MDS-03 | UC-MDS-001 | The Trading Platform writes the canonical v0.1 partitions and manifest durably, publishes the artifact atomically under the new dataset ID, and returns the digest and coverage. No database change occurs. | REQ-MDS-014, REQ-MDS-015 |
| BF-MDS-04 | UC-MDS-002 | Caller submits the same dataset ID and durable artifact. The Trading Platform re-verifies the artifact, checks entitlement, confirms V002 readiness and role access, and serializes attempts for that ID before reading stage state. | REQ-MDS-002–REQ-MDS-006, REQ-MDS-015, REQ-MDS-020, REQ-MDS-022 |
| BF-MDS-05 | UC-MDS-002 | If no committed stage exists, the Trading Platform COPYs rows and frozen metadata into the generation-keyed M1 hypertable, independently reads stored rows back, recomputes the logical digest, and writes the matching attestation and `STAGED` state. One transaction commits the whole generation. Nothing is published or exposed to the reader. | REQ-MDS-016–REQ-MDS-019 |
| BF-MDS-06 | UC-MDS-003 | Caller submits the same dataset ID and durable artifact after an interruption, uncertain result, or integrity concern. The Trading Platform verifies the artifact and compares it with authoritative committed state, returning the verified `STAGED` generation, a retryable absence, or terminal `QUARANTINED` per stored evidence. | REQ-MDS-015, REQ-MDS-023–REQ-MDS-026 |

**SEQ-MDS-001 — Prepare and verify the canonical artifact**

```mermaid
sequenceDiagram
    actor C as Caller
    participant P as Trading Platform
    participant E as D1 STORE gate
    C->>P: Dataset ID, typed M1 rows, frozen metadata
    P->>E: Request STORE authorization from trusted origin
    alt Synthetic origin verified
        E-->>P: Authorize exact scope
        P->>P: Validate rows, collapse equals, reject conflicts, resolve coverage
        alt Input valid and strict coverage resolved
            P->>P: Write partitions and manifest durably; atomic publish at new ID
            P-->>C: Canonical artifact, logical digest, verified coverage
        else Invalid, conflicting, or unresolved coverage or evidence
            P-->>C: Sanitized rejection; no artifact published
        end
    else Origin unknown or not eligible synthetic-only access
        E-->>P: Deny
        P-->>C: Sanitized denial; no artifact or DB side effect
    end
```

**SEQ-MDS-002 — Stage, verify, and commit one generation**

```mermaid
sequenceDiagram
    actor C as Caller
    participant P as Trading Platform
    participant E as D1 STORE gate
    participant D as Local TimescaleDB service
    C->>P: Stage dataset ID and durable artifact
    P->>E: Request STORE authorization from trusted origin
    E-->>P: Authorize verified synthetic scope
    P->>P: Verify manifest hashes and logical digest
    alt Artifact invalid or DB not ready at V002
        P-->>C: Sanitized rejection; no database mutation
    else Artifact valid and DB ready
        P->>D: Begin transaction; serialize this dataset ID
        alt No committed generation for ID
            P->>D: COPY M1 rows and persist frozen metadata
            P->>D: Stream stored rows and recompute logical digest
            alt Stored digest and coverage match artifact
                P->>D: Persist matching attestation and STAGED state; commit
                D-->>P: Commit acknowledged
                P-->>C: Verified staged generation and coverage
            else Readback differs or write fails
                P->>D: Roll back transaction
                P-->>C: Sanitized failure; no visible stage
            end
        else Existing STAGED generation
            P->>D: Read stored rows, metadata, and attestation; recompute digest
            alt Stored evidence matches artifact
                P-->>C: Existing verified stage unchanged
            else Valid artifact with different content identity
                P-->>C: Rejection; existing stage, rows, metadata, and attestation unchanged
            else Proven stored mismatch or orphan rows
                P->>D: Persist QUARANTINED state; commit
                P-->>C: Quarantined generation; corrected content needs new ID
            end
        else Existing QUARANTINED generation
            P-->>C: Rejection: dataset ID is quarantined
        end
    end
```

### 2.2 Alternative flows

| Flow | Guard and outcome |
|---|---|
| AF-MDS-01 | At BF-MDS-02, every declared minute is a scheduled closure or has affirmative no-trade evidence and no observed rows exist. Accept a verified zero-row artifact; BF-MDS-03 and stage commit a zero-row generation with explicit coverage counts and zero-bar attestation. REQ-MDS-013, REQ-MDS-016, REQ-MDS-018. |
| AF-MDS-02 | At BF-MDS-04, a previously committed `STAGED` generation exists for the same ID and same logical artifact. After serialization and stored-evidence verification, return that verified stage unchanged without writing rows or a new attestation. REQ-MDS-020, REQ-MDS-023. |
| AF-MDS-03 | At UC-MDS-002, a concurrent request for the same ID arrives while another attempt holds the serialization boundary. Wait, then inspect committed state: equal verified evidence returns the single stage; contradictory evidence is rejected or handled per EX-MDS-04/05. Requests for different IDs may stage independently. REQ-MDS-020, REQ-MDS-021, REQ-MDS-022. |
| AF-MDS-04 | At UC-MDS-003, the caller reconciles after a restart. The Trading Platform verifies the artifact and stored evidence and returns a verified `STAGED` generation unchanged when digests, coverage, and metadata agree. REQ-MDS-023. |

### 2.3 Unwanted behavior / exception flows

| Flow | Condition, response, recovery, and minimum guarantees |
|---|---|
| EX-MDS-01 | At BF-MDS-01 or staging/reconciliation, origin is unknown or licensing cannot be established. Deny before creating an artifact or opening a staging transaction; emit only a safe reason. Correct trusted origin or use eligible synthetic data. REQ-MDS-003, REQ-MDS-004, REQ-MDS-027. |
| EX-MDS-02 | At BF-MDS-02, a row is invalid, a duplicate key conflicts, a tick/grid/integral check fails, declared evidence contradicts itself, or an open minute remains unknown. Reject before DB or publish no artifact; preserve any existing artifact/stage. Correct input or supply affirmative evidence. REQ-MDS-010–REQ-MDS-015, REQ-MDS-027. |
| EX-MDS-03 | At BF-MDS-04, DB is unreachable/incompatible, the packaged migration checksum fails, V002 is absent, or a required operational grant is missing/invalid. Reject staging with a safe category, roll back/unstarted transaction, no fallback profile. Provision/repair and retry. REQ-MDS-001, REQ-MDS-005, REQ-MDS-006, REQ-MDS-018, REQ-MDS-025, REQ-MDS-027, REQ-MDS-028, REQ-MDS-029. |
| EX-MDS-04 | Caller presents a valid artifact with a different content identity for an ID that already has a verified `STAGED` generation. Reject the request and leave the existing stage, rows, metadata, and attestation unchanged. REQ-MDS-015, REQ-MDS-021, REQ-MDS-027. |
| EX-MDS-05 | Reconciliation finds committed stored rows, metadata, or attestation that disagree with the verified artifact, or committed rows lacking a valid committed stage/attestation. Quarantine that dataset ID permanently; never publish, repair in place, or silently overwrite it. Corrected data requires a new dataset ID. REQ-MDS-015, REQ-MDS-023, REQ-MDS-024, REQ-MDS-027. |
| EX-MDS-06 | A COPY or transaction is interrupted before commit, or commit acknowledgement is lost. An aborted attempt leaves no visible rows, metadata, or attestation and no `STAGED` generation; same ID and artifact can retry. After an uncertain acknowledgement, reconciliation checks authoritative DB state before deciding: verified stage, retryable absence, or quarantine. No duplicate logical rows. REQ-MDS-018, REQ-MDS-022–REQ-MDS-025, REQ-MDS-027. |
| EX-MDS-07 | Reconciliation cannot read/verify the artifact, or the database is unavailable/transiently unreadable. Report a safe failure and make no state change; do not quarantine without proven storage corruption. Retry when inputs/service are available. REQ-MDS-015, REQ-MDS-026, REQ-MDS-027. |

### 2.4 Supplementary interaction diagrams

**SEQ-MDS-003 — Reconcile interrupted or suspect stage**

```mermaid
sequenceDiagram
    actor C as Caller
    participant P as Trading Platform
    participant D as Local TimescaleDB service
    C->>P: Reconcile dataset ID and artifact
    P->>P: Decide STORE and verify artifact manifest/digest
    alt Artifact unavailable, unreadable, or invalid
        P-->>C: Safe failure; database state unchanged
    else Artifact valid
        P->>D: Acquire ID boundary; read generation, metadata, rows, attestation
        alt DB unavailable or transient read failure
            P-->>C: Safe unavailable failure; state unchanged
        else No committed rows or attestation
            P-->>C: Retryable; no mutation or quarantine
        else Committed evidence fully matches verified artifact
            P-->>C: Verified staged generation unchanged
        else Proven mismatch or persisted orphan rows
            P->>D: Persist terminal QUARANTINED state
            P-->>C: Quarantined; same ID rejected until corrected content gets new ID
        end
    end
```

**SEQ-MDS-004 — Generation state model in D2**

```mermaid
stateDiagram-v2
    state "No committed stage" as Absent
    state "STAGED — verified, unpublished" as STAGED
    state "QUARANTINED — terminal for ID" as QUARANTINED

    [*] --> Absent
    Absent --> Absent: Failed, interrupted, or rolled-back attempt remains retryable
    Absent --> STAGED: Exact single-transaction commit and attestation match
    Absent --> QUARANTINED: Reconcile proves persisted orphan rows
    STAGED --> STAGED: Retry/reconcile with same verified artifact returns unchanged
    STAGED --> QUARANTINED: Proven stored data or attestation mismatch
    QUARANTINED --> QUARANTINED: Same ID requests rejected; new ID required for correction
```

`PUBLISHED` and the `dataset_current` transition are outside D2; D4 owns publication. A read of a staged generation must not resolve through a snapshot reader because no D2 snapshot read operation exists and the reader identity has no privileges on staged relations.

## 3. Special requirements

- **Security and privacy:** D2 accepts only verified synthetic origin. It invokes the D1 gate for `STORE` before producing an artifact or staging. Operational reader access must not expose staged rows, frozen metadata, generation records, or attestations. Failure output contains no credentials, protected/row values, raw URLs, or unsanitized driver/filesystem causes. The database remains local and role-separated.
- **Integrity and recoverability:** Artifact publication is durable and atomic. Staged rows, frozen metadata, and attestation commit atomically only after an independent readback digest matches the verified artifact. A retry is idempotent for the same ID and content identity. A proven persisted mismatch is terminal quarantine for that ID; an uncommitted or unreadable attempt is not quarantine.
- **Compatibility:** The default offline P0/P1 paths remain database-free. D1’s TimescaleDB profile remains readiness-only (a startup profile, not a CLI subcommand), now requiring V002. D2 exposes no acquisition, publication, snapshot read, or replay entry point.
- **Performance:** No D2 latency or throughput target is supplied; D6 owns the cold benchmark and workload targets. Correctness, exactness, and recovery behavior are D2’s measurable acceptance criteria.
- **Verification:** Use synthetic fixtures and a pinned local PostgreSQL/TimescaleDB service. Include real-container COPY/readback/role tests, fault-injected interruption/commit tests, concurrent ID tests, and network-disabled offline regression. Do not assert licensed access, provider traffic, or production readiness.

### Proposed technical parameters for implementation review

These details make the plan concrete but are not functional obligations of §1–§8.5.5.

| Area | Proposal |
|---|---|
| Internal interface | `DatasetStager.stage(DatasetId id, Path artifact)` and `reconcile(DatasetId id, Path artifact)` return a verified staged result, a retryable result, quarantine, or a safe rejection/unavailable result. `DatasetId` is supplied by the caller. No public CLI subcommand is added; the existing TimescaleDB startup entry point stays readiness-only and gains only the D2 schema/grant checks. |
| Migration and relations | Confirmed: `V002__m1_staging.sql` as the latest packaged migration after `V001__dataset_registry.sql`. V001 currently creates only `dataset_generation(dataset_id,state)` and `dataset_current(profile_id,dataset_id)`; proposed V002 contents are a generation-keyed `market_data.candle_1m` TimescaleDB hypertable partitioned by UTC `bar_start` (`TIMESTAMPTZ`, minute-aligned) with unique logical key including `(dataset_id, contract_id, timeframe, bar_start)`, plus generation metadata/evidence and attestation relations. Preserve V001 state values `STAGED`, `PUBLISHED`, `QUARANTINED` and do not write `PUBLISHED` or `dataset_current` in D2. |
| Artifact layout | Follow v0.1 §5.3: `snapshots/<generation>/canonical/<root>/<contract-id>/<tf>/<YYYY-MM>.csv` (with `<generation>` being the caller-supplied dataset ID and `<tf>` = `1m`), frozen metadata/evidence under `metadata/`, and `manifest.json` listing partition hashes/counts/min-max bounds, schema versions, metadata/evidence hashes, source lineage, and the logical digest; `staging/<run-id>/` remains the v0.1 run-staging directory, not the canonical target. Publish atomically under the new dataset ID using the caller-supplied data root; refuse a nonempty existing target. |
| Serialization/digest | Use deterministic UTF-8 serialization of sorted logical records and classification metadata. Proposed hash algorithm: SHA-256 over the versioned canonical byte projection, excluding dataset ID, paths, creation/retrieval timestamps, and run identifiers. Content identity excludes presentation scale and normalizes decimal values before hashing. |
| Transaction/concurrency | Use one database transaction per attempt; acquire a per-dataset-ID database write boundary/serialization lock before inspecting or writing existing state. Independently stream stored rows through a fresh readback inside the transaction before writing attestation and committing. On uncertain acknowledgement, query authoritative committed state. V001 currently grants both operational roles only `SELECT` on `flyway_schema_history`, writer `SELECT, INSERT, UPDATE` on `dataset_generation`, and no `dataset_current` write; V002 must grant writer staging/metadata/attestation privileges, deny reader privileges on D2 staging relations, and leave `dataset_current` unwritable by the operational writer. |
| Diagnostics | Proposed safe category names: `M1_INPUT_INVALID`, `M1_KEY_CONFLICT`, `M1_COVERAGE_UNRESOLVED`, `M1_ARTIFACT_INVALID`, `M1_MISMATCH`, `M1_QUARANTINED`, `M1_UNAVAILABLE`, plus existing `DATA_ACCESS_DENIED`, `DB_*`. Keep category names separate from user/row data. |
| No automatic maintenance | V002 creates no automatic compression, retention/drop, or continuous-aggregate policy. Leave storage tuning to later measured work. |

## 4. Preconditions

- The caller provides a caller-owned dataset ID, synthetic M1 input or an existing durable artifact, and frozen metadata/evidence sufficient to classify the declared ranges.
- The D1 `STORE` entitlement decision and trusted origin verification are available. Licensed production authorization is not assumed available in D2.
- For successful staging, an operator has provisioned the local pinned service and applied packaged V001 and V002 with the migration identity, and operational writer/reader roles exist. Reachability, version compatibility, migration state, role grants, UTC session, and file permissions are validated at runtime, not presumed from provisioning.
- For existing-ID requests, the ID may already have committed `STAGED` or `QUARANTINED` state; reconciliation must inspect it rather than assume fresh.

## 5. Postconditions

| Outcome | Observable guarantee |
|---|---|
| Canonical artifact published | A complete, durable, immutable v0.1 artifact and manifest exist at the new ID, with verified coverage, normalized exact values, sorted/deduplicated rows, and stable logical digest. No database transaction occurred. |
| Generation staged | Rows, frozen metadata, and a matching attestation commit atomically for `STAGED`; exact values/nulls/metadata equal the verified artifact on independent readback; coverage is recorded; generation is unpublished, reader-invisible, and not current. |
| Existing stage reused | Same ID and same logical artifact returns the previously verified `STAGED` stage and coverage without duplicate rows, new rows, state change, or new attestation. |
| Retryable / no committed stage | No partial rows, metadata, or attestation from the failed attempt are visible. Same ID and artifact may be staged again with one logical result. |
| Quarantined | ID is terminal `QUARANTINED`; no publication/current pointer exists; later same-ID requests are rejected and corrected content requires a new ID. |
| Rejected or unavailable | Entitlement denial, invalid/conflicting input, incompatible schema/roles, unreadable input, or unavailable DB produces a safe category and leaves artifact/stage state unchanged for failures before commit. A denied request has no side effects. |
| Offline startup | Existing P0/P1 fixtures preserve output and record zero DB initialization/connection attempts; no DB profile is selected. |

## 6. Extension points

N/A in D2. D3 may supply acquired/frozen rows and evidence into UC-MDS-001; D4 consumes the staged generation/metadata for aggregation and publication. No optional extension hooks are defined here.

## 7. Business rules and invariants

| ID | Rule | Requirements |
|---|---|---|
| BR-MDS-001 | A dataset ID is caller-supplied, identifies one immutable generation, and is never reused for corrected content after quarantine. Content digest excludes ID and write-time metadata. | REQ-MDS-002, REQ-MDS-009, REQ-MDS-021, REQ-MDS-024 |
| BR-MDS-002 | Times are UTC instants; M1 bar start is minute-aligned, half-open end is start plus one minute, and declared coverage ranges are half-open UTC intervals `[start, end)`. | REQ-MDS-007, REQ-MDS-010, REQ-MDS-012 |
| BR-MDS-003 | Prices and dollar volume use exact decimal values without rounding; `BigDecimal` presentation scale is not identity; nullable values preserve absent separately from numeric zero; volumes/counts are checked signed 64-bit integers and overflow rejects input. | REQ-MDS-008, REQ-MDS-010, REQ-MDS-011, REQ-MDS-016 |
| BR-MDS-004 | Every declared contract minute is classified as scheduled closure, observed bar, affirmed no-trade, or unknown. Scheduled closure and affirmed no-trade contribute coverage without fabricating a bar; unknown eligible open minutes block strict staging. Overlapping/contradictory schedule or evidence fails validation. | REQ-MDS-012, REQ-MDS-013, REQ-MDS-016 |
| BR-MDS-005 | Canonical rows are sorted by contract, timeframe, and UTC start; equal duplicates with identical values and source identity collapse; any differing value (including null vs zero or source) at the same key conflicts and blocks. | REQ-MDS-011 |
| BR-MDS-006 | The logical digest covers normalized sorted rows plus frozen metadata affecting classification and schema version, excluding dataset ID, paths, creation/write timestamps, and retrieval/run identifiers. | REQ-MDS-009 |
| BR-MDS-007 | Rows and attestation for one ID commit in a single transaction after independent stored-row digest verification. No partial generation or duplicate logical key persists. | REQ-MDS-016–REQ-MDS-018, REQ-MDS-022 |
| BR-MDS-008 | D2 never marks a generation `PUBLISHED`, never writes `dataset_current`, and provides no snapshot read operation. The operational reader cannot read staged rows, metadata, generation records, or attestations. | REQ-MDS-006, REQ-MDS-018 |
| BR-MDS-009 | Quarantine is a terminal state for a dataset ID after proven persisted corruption/mismatch/orphan rows. Transient inability to read input/DB is not quarantine. | REQ-MDS-023–REQ-MDS-026 |
| INV-MDS-001 | No committed M1 row exists without a generation and a matching committed attestation; no committed `STAGED` generation lacks verified rows/metadata/attestation. | REQ-MDS-016–REQ-MDS-019 |
| INV-MDS-002 | Staged rows never become current or reader-visible in D2, even when fully verified. | REQ-MDS-006, REQ-MDS-018 |
| INV-MDS-003 | An existing verified `STAGED` generation is immutable under retries with the same artifact and protected against different-content requests. | REQ-MDS-020, REQ-MDS-021 |

## 8. Domain and interface contracts

### 8.1 Logical terms

- **Dataset generation:** one caller-supplied dataset ID with frozen source/contract metadata, declared per-contract half-open UTC windows, versioned schedule and closure/no-trade evidence, canonical artifact identity, staged rows, coverage resolution, and attestation.
- **Existing CSV boundary:** the committed offline path uses the distinct six-column CSV contract `timestamp,open,high,low,close,volume` with `BAR_END_UTC`, strict file ordering, and no duplicate timestamps. D2 uses the separate 21-column canonical artifact described below; that distinction prevents `CsvBarSource`/`CsvBarReader` from being treated as an interchangeable parser.
- **M1 logical key:** `(contract_id, timeframe = 1m, bar_start UTC)` within a generation; the staged key additionally includes `dataset_id`. `bar_end = bar_start + 1 minute`.
- **Declared coverage window:** per-contract half-open UTC interval supplied in frozen metadata. It determines the calendar of minutes to classify; the versioned product schedule determines whether each minute is tradable or a scheduled closure. Absent evidence is unknown, not closure.
- **Observed minute:** one canonical row with exact OHLC, volume `BIGINT >= 0`, optional exact `dollar_volume >= 0` or absent, optional `trade_count BIGINT >= 0` or absent, and source identity. M1 raw row conventions follow v0.1: `source_bar_count=1`, expected/observed `1`, verified-no-trade `0`, quality `COMPLETE`; no row is fabricated for closure/no-trade.
- **Normalized numeric identity:** exact value equality; equivalent spellings such as `1.0` and `1.00` have one identity and deterministic plain-decimal canonical formatting without exponent or rounding. Null (`∅`) is distinct from `0`.

### 8.2 Canonical artifact contract

- Reuses v0.1 §5.3 layout and fixed 21-column header: `root,venue,contract_id,ticker,timeframe,bar_start,bar_end,session_date,open,high,low,close,volume,dollar_volume,trade_count,source_bar_count,expected_trading_minutes,observed_minutes,verified_no_trade_minutes,quality,source`.
- Encoding/format: RFC 4180 CSV, UTF-8 without BOM, comma separator, LF, fixed header, ISO UTC instants, ISO dates, plain decimals (no scientific notation), nullable fields empty only, deterministic sort, monthly UTC partition by `bar_start`.
- Artifact directory includes canonical partitions, frozen metadata/evidence, and `manifest.json`/manifest contract recording schema versions, partition relative paths/hashes/counts/min-max bounds, metadata/evidence identity, logical digest, and source lineage. Manifest/logical hash excludes execution timestamps and run IDs.
- Artifact target is new/immutable at the v0.1 §5.3 snapshot path `snapshots/<generation>/` (where `<generation>` is the caller-supplied dataset ID; `staging/<run-id>/` is reserved for run staging, not this artifact): temporary sibling write with file and directory durability and atomic publication; an existing target is never overwritten, though a matching verified artifact may be reused. Re-verification before use checks manifest hashes and logical digest; a tampered artifact is invalid and cannot change a valid stage.
- M1 rows are emitted only for observed bars; closures/no-trade appear in frozen coverage metadata and counts, not fake rows.

### 8.3 Staging and persistence contract

| Contract | Inputs and observable outcomes |
|---|---|
| Staging request | Caller supplies `DatasetId`, verified artifact, and frozen metadata. Requires D1 `STORE` authorization and D1 DB readiness through V002. Outcomes are `STAGED` (with digest and coverage), rejected-safe-category, retryable absence (no stage), quarantined (on proven mismatch), or unavailable-safe-category. |
| Artifact verification | Before COPY/reconcile, check manifest file hashes, schema version, logical digest and coverage classification against frozen metadata. Invalid/tampered/unreadable artifact returns M1-invalid/unavailable without DB mutation; valid different content for existing STAGED ID returns mismatch rejection preserving stage. |
| M1 storage | Rows load directly into the final generation-keyed M1 hypertable: keyed by generation/contract/timeframe/UTC start, exact numeric values and nullable optional fields, checked integers, source lineage and metadata retained. Unique logical key prevents duplicates/conflicts inside a generation. V002 adds no automatic retention/compression/drop policy. |
| Transactional attestation | Eligible attempt opens one transaction serialized for its dataset ID, checks existing state, COPYs rows, persists frozen metadata/evidence, independently streams stored rows to recompute digest/coverage, and writes attestation only on match before commit. Rollback on any failure; state is `STAGED`, never `PUBLISHED` and never current pointer. |
| Same-ID retry/concurrency | Same ID + same verified logical artifact after serialization returns the existing verified stage unchanged after stored-evidence check. Same ID + different artifact is rejected without change. Concurrent same-ID attempts serialize so equal requests converge to one stage and contradictory ones cannot mix rows/attestation. Different IDs may progress without shared staging state. |
| Reconciliation | Compares verified artifact with authoritative committed rows/metadata/attestation. Agreeing committed stage → verified; no committed rows/attestation → retryable with no mutation; proven mismatch/orphan persisted stage → terminal `QUARANTINED`; unavailable artifact/DB → safe failure with no state change. |
| Visibility/roles | No D2 snapshot-read operation exists. Operational reader has no read access to M1 rows, frozen metadata, generation records, or attestations; writer has staging/attestation write privilege for its role and no `dataset_current` write privilege. Readiness validates required operational grants and V002 migration state. |

### 8.4 Lifecycle outcomes

- Absent/no committed stage: retryable; a failed attempt can be restarted with same ID/artifact. No quarantine.
- `STAGED` verified: exact normalized rows, metadata/evidence, and attestation committed; unpublished and reader-invisible; only D4 may later publish.
- `QUARANTINED`: terminal for the dataset ID after proven persisted mismatch/orphan; no repair/unquarantine in D2; corrected content uses a new dataset ID.
- `PUBLISHED`/current-pointer transition: not produced by D2.

### 8.5 EARS requirements

| ID | Provenance | Obligation |
|---|---|---|
| REQ-MDS-001 | Confirmed S1, S5, S6 Q1 | WHERE the TimescaleDB profile starts, the Trading Platform shall remain readiness-only and shall not invoke M1 staging, acquisition, replay, ingestion, or publication. |
| REQ-MDS-002 | Confirmed S6 Q1,Q2,Q14 | WHEN M1 staging or reconciliation is requested, the Trading Platform shall accept it only through its internal STORE interface with a caller-supplied dataset identity and durable canonical M1 artifact, not an implicitly allocated identity or public operator command. |
| REQ-MDS-003 | Confirmed S5, S6 Q1 | WHEN a caller requests artifact creation, staging, or reconciliation, the Trading Platform shall decide `STORE` entitlement from trusted input origin before any artifact or database side effect. |
| REQ-MDS-004 | Confirmed S5, S6 Q1,Q2 | WHEN trusted metadata verifies synthetic origin, the Trading Platform shall authorize `STORE` without vendor credentials or licensed-data evidence; IF origin is not verified synthetic or licensed production evidence is unavailable, THEN it shall deny before artifact or database side effects. |
| REQ-MDS-005 | Confirmed S1, S3, S5, S6 Q5 | WHEN the TimescaleDB profile starts, the Trading Platform shall require packaged migrations through V001 and V002 to be successfully applied and checksum-valid; a V001-only database shall be rejected with a schema diagnostic. |
| REQ-MDS-006 | Confirmed S5, S6 Q1,Q13 | The Trading Platform shall maintain operational database privileges so the reader has no read access to staged M1 rows, frozen metadata, generation records, or attestations, while the writer may write staging metadata/attestations and neither operational role may write `dataset_current`. |
| REQ-MDS-007 | Confirmed S3, S4 §5.3, S6 Q11,Q15 | WHEN a canonical M1 artifact is written, the Trading Platform shall use the fixed v0.1 21-column CSV format, UTF-8/no-BOM/RFC4180/LF/plain-decimal/ISO-UTC conventions, monthly UTC partitions, and frozen metadata covering source identity, contracts/ticks, declared half-open ranges, versioned schedule, closure/no-trade evidence, and manifest hashes. |
| REQ-MDS-008 | Confirmed S3, S4 §5.3, S6 Q8 | WHEN exact decimal values and nullable fields are validated or serialized, the Trading Platform shall treat numerically equal decimal spellings as one value without rounding, preserve null separately from numeric zero, and reject checked `long` overflow. |
| REQ-MDS-009 | Confirmed S1, S4 §5.3, S6 Q12 | WHEN the logical digest is computed, the Trading Platform shall cover sorted normalized row values, frozen metadata affecting classification, and canonical schema version, excluding dataset ID, filesystem paths, creation/write timestamps, and run/retrieval identifiers. |
| REQ-MDS-010 | Confirmed S2 UC-03.1, S3 MD-028, S4 MD-011, S6 Q3 | WHEN input rows are validated, the Trading Platform shall require minute alignment and `bar_end = bar_start + 1 minute`, declared contract/range/session membership, valid OHLC order/positivity and tick grid, nonnegative volume/counts, checked integral limits, and shall reject invalid rows with no database side effect. |
| REQ-MDS-011 | Confirmed S2 UC-03.1, S3 §§4–5, S4 MD-009/MD-011, S3 MD-028 | WHEN rows share a logical key `(contract_id, 1m, UTC bar_start)`, the Trading Platform shall collapse equal complete rows including equal numeric values and source identity, and shall reject any conflicting value including null versus zero or differing source identity rather than silently overwriting. |
| REQ-MDS-012 | Confirmed S2 UC-03.2, S4 MD-012, S6 Q3,Q9 | WHEN declared contract windows and versioned schedule evidence are validated, the Trading Platform shall classify every covered minute as scheduled closure, observed, affirmed no-trade, or unknown; reject contradictory overlaps; and block strict staging when any eligible open minute remains unknown. |
| REQ-MDS-013 | Confirmed S1, S6 Q3,Q9 | WHEN every declared minute is a scheduled closure or has affirmative no-trade evidence and no observed bars exist, the Trading Platform shall accept a zero-row canonical artifact and preserve explicit coverage without fabricating bars. |
| REQ-MDS-014 | Confirmed S1, S4 §5.3, S6 Q10 | WHEN an artifact is published, the Trading Platform shall write it durably to a temporary location and atomically publish it under a new caller-supplied dataset ID at the v0.1 §5.3 snapshot path, shall refuse to overwrite a nonempty existing target, and shall reuse an already verified artifact on retry rather than rewriting it. |
| REQ-MDS-015 | Confirmed S4 MD-019, S3 MD-028, S6 Q6,Q10 | WHEN an artifact is reopened, staged, or reconciled, the Trading Platform shall verify manifest file hashes and logical digest against frozen schema/metadata before accepting it; a tampered/invalid artifact shall be rejected without mutating any existing artifact or stage. |
| REQ-MDS-016 | Confirmed S3 §§3–4, S6 Q13 | WHEN verified rows are stored, the Trading Platform shall COPY them directly into the final generation-keyed M1 TimescaleDB hypertable with UTC `TIMESTAMPTZ` minute starts, unrestricted exact `NUMERIC` prices/optional sums, checked `BIGINT` volume/counts, preserved nulls, source lineage, and a unique logical key including generation/contract/timeframe/start, without rounding or duplicate rows. |
| REQ-MDS-017 | Confirmed S3 §3, S6 Q13 | The Trading Platform shall not create or apply automatic retention, compression, or drop policies for D2 M1 storage. |
| REQ-MDS-018 | Confirmed S3 MD-028/MD-029, S6 Q4 | WHEN staging executes, the Trading Platform shall write rows, frozen metadata, and only a matching attestation in one database transaction after independently streaming stored rows and recomputing the logical digest; any failure, COPY interruption, or uncertain pre-commit outcome shall leave no partially visible generation and permit retry from the verified artifact. |
| REQ-MDS-019 | Confirmed S3 §4, S5, S6 Q5,Q11,Q13 | WHEN staging commits successfully, the Trading Platform shall persist the frozen generation metadata/evidence, artifact/manifest hashes, verified coverage and matching digest attestation with state `STAGED`; it shall not mark the generation `PUBLISHED`, write `dataset_current`, or expose staged data through a read operation. |
| REQ-MDS-020 | Confirmed S2 UC-06.1, S6 Q6,Q7,Q14 | WHEN the same dataset ID and verified artifact are staged again, the Trading Platform shall serialize the ID, re-verify stored rows/metadata/attestation, and return the existing verified `STAGED` stage unchanged without new rows, duplicates, or a new attestation. |
| REQ-MDS-021 | Confirmed S6 Q6 | IF an existing verified `STAGED` generation receives a different valid artifact/content identity for the same dataset ID, THEN the Trading Platform shall reject the request and preserve the existing stage, rows, metadata, and attestation unchanged. |
| REQ-MDS-022 | Confirmed S6 Q7 | WHEN concurrent attempts target the same dataset ID, the Trading Platform shall serialize them at the database write boundary so equal verified attempts converge on one complete stage and contradictory attempts cannot mix rows, metadata, or attestations; different IDs may stage independently. |
| REQ-MDS-023 | Confirmed S2 UC-06.1, S6 Q4,Q6 | WHEN reconciliation completes against committed evidence whose stored rows, metadata, and attestation match the verified artifact, the Trading Platform shall report and return that verified `STAGED` generation unchanged. |
| REQ-MDS-024 | Confirmed S2 UC-05.2/UC-06.1, S4 MD-008, S6 Q6 | IF reconciliation proves that committed stored rows, metadata, or attestation disagree with the verified artifact, or committed rows exist without a valid committed stage/attestation, THEN the Trading Platform shall mark that dataset ID terminally `QUARANTINED`, reject later same-ID requests, and require a new dataset ID for corrected content. |
| REQ-MDS-025 | Confirmed S4 MD-008, S6 Q4,Q6 | WHEN reconciliation finds no committed generation rows or attestation (including an interrupted/uncommitted attempt), the Trading Platform shall report a retryable absence without mutating state or quarantining, and the same ID/artifact may be staged from scratch. |
| REQ-MDS-026 | Derived from S1/S5 failure safety and S6 Q6 | WHEN the artifact is unavailable/unreadable or the database is unavailable/transiently unreadable during reconciliation, the Trading Platform shall report a safe unavailable failure without changing generation state or quarantining it. |
| REQ-MDS-027 | Confirmed S4 MD-026, S5 REQ-MDL-013, S6 Q1 | WHEN reporting an artifact, staging, reconciliation, entitlement, or quarantine failure, the Trading Platform shall identify a safe reason category without exposing credentials, row/market-data values, raw URLs, or unsanitized driver/filesystem causes. |
| REQ-MDS-028 | Confirmed S5 REQ-MDL-007, S6 Q1 | WHERE the TimescaleDB profile is not selected, the Trading Platform shall preserve existing P0/P1 offline replay behavior with zero database initialization or connection attempts, and D1 readiness/entitlement behavior shall remain unchanged except for D2 V002 readiness and staging-grant validation. |
| REQ-MDS-029 | Derived from S5 REQ-MDL-005 and the D2 visibility boundary | The Trading Platform shall extend operational readiness to validate the V002 staging relations and effective reader/writer grants required by D2 without granting either operational role authority over `dataset_current`. |

## 9. Acceptance scenarios

| ID | Requirements | Given / When / Then |
|---|---|---|
| AC-MDS-001 | REQ-MDS-007, REQ-MDS-008, REQ-MDS-009, REQ-MDS-014 | **Given** a synthetic valid M1 input with exact decimals (including `1.0`/`1.00` and null optional values), checked counts, and frozen metadata, **when** the artifact is written and reopened, **then** the artifact has the fixed v0.1 layout/month partitions, rows round-trip exactly with null distinct from zero, repeated serialization yields the same logical digest, and the digest excludes dataset ID/path/timestamps. |
| AC-MDS-002 | REQ-MDS-011 | **Given** repeated equal rows at one logical key (including numerically equal decimals) and separately differing nullable fields or source identity at the same key, **when** canonical validation runs, **then** equal rows collapse to one and each differing set is rejected before database side effects. |
| AC-MDS-003 | REQ-MDS-010, REQ-MDS-027 | **Given** independently a non-minute start/end, out-of-range/undeclared contract, off-tick or invalid OHLC, negative count, and overflow value, **when** artifact preparation runs, **then** each fails with a safe category before database access. |
| AC-MDS-004 | REQ-MDS-012, REQ-MDS-013 | **Given** fixture windows containing scheduled closures, observed bars, affirmative no-trade minutes, an unresolved open minute, and contradictory evidence, **when** coverage is assessed, **then** closures/no-trade contribute coverage without fabricated rows, contradictory evidence fails, the unknown open minute blocks strict staging, and an all-closure/no-trade window accepts zero rows. |
| AC-MDS-005 | REQ-MDS-013, REQ-MDS-016, REQ-MDS-018, REQ-MDS-019 | **Given** a fully proven zero-row artifact and a ready DB at V002, **when** it is staged, **then** a `STAGED` generation commits zero M1 rows with explicit nonzero/zero coverage counts, frozen metadata and a matching zero-bar attestation atomically; reader cannot read it and current pointer is unchanged. |
| AC-MDS-006 | REQ-MDS-014, REQ-MDS-015 | **Given** a new artifact target and separately a tampered partition/manifest, **when** a write is attempted or a tampered artifact is reopened/staged/reconciled, **then** the new target receives one durable atomically published artifact, no existing target is overwritten, and tamper is rejected before DB mutation. |
| AC-MDS-007 | REQ-MDS-006, REQ-MDS-016, REQ-MDS-017, REQ-MDS-018, REQ-MDS-019 | **Given** a ready real TimescaleDB service with V001+V002 and a valid synthetic artifact containing exact decimals, nulls, and counts, **when** staging succeeds, **then** stored rows independently read back match the logical digest/coverage, exact values/types/source metadata are preserved, metadata/attestation commit in one transaction with state `STAGED`, no current pointer exists, operational reader cannot select staging/base data, and catalog inspection shows no automatic compression/retention/drop policy. |
| AC-MDS-008 | REQ-MDS-005, REQ-MDS-006, REQ-MDS-029 | **Given** a V001-only database, a pending/failed V002, and a properly applied/checksum-valid V001+V002 with required role grants, **when** TimescaleDB readiness runs, **then** V001-only/incomplete cases fail with a schema diagnostic and V002-ready service passes without performing staging or replay. |
| AC-MDS-009 | REQ-MDS-020, REQ-MDS-021, REQ-MDS-022 | **Given** an existing verified `STAGED` generation and simultaneous requests for the same ID with the same artifact, then with a different valid artifact, **when** staging is invoked repeatedly, **then** equal requests/retries converge on one unchanged verified stage with no duplicate rows, different-content request is rejected preserving stage, and no contradictory rows/attestation are mixed. |
| AC-MDS-010 | REQ-MDS-018, REQ-MDS-023, REQ-MDS-025 | **Given** an injected COPY/transaction interruption before commit and separately a lost commit acknowledgement after a successful commit, **when** retry/reconciliation runs, **then** the interrupted attempt has no visible partial stage and same ID/artifact can retry once, while reconciliation returns verified stage after landed commit or retryable absence after rollback with no duplicate logical rows. |
| AC-MDS-011 | REQ-MDS-023, REQ-MDS-024 | **Given** a committed `STAGED` generation whose stored row/metadata/attestation is tampered or whose persisted rows are orphaned, **when** reconciliation runs, **then** a matching untouched stage returns verified, while proven mismatch/orphan marks ID `QUARANTINED` terminally, later same-ID staging is rejected, corrected content stages under a new ID, and no current pointer is exposed. |
| AC-MDS-012 | REQ-MDS-025, REQ-MDS-026 | **Given** no committed stage versus an unavailable/transiently unreadable artifact or DB during reconcile, **when** reconciliation runs, **then** absence reports retryable/no mutation and unavailable reports a safe failure/no mutation or quarantine. |
| AC-MDS-013 | REQ-MDS-003, REQ-MDS-004, REQ-MDS-027 | **Given** trusted synthetic origin, separately unknown origin, and licensed/unverified origin without production evidence, **when** artifact/staging/reconciliation is requested, **then** synthetic authorizes without vendor credentials while unknown/denied origin has zero artifact/DB side effects and emits no credential sentinel. |
| AC-MDS-014 | REQ-MDS-027 | **Given** failure-injection inputs containing credential, row-value, URL, and exception sentinels across artifact, staging, DB, and quarantine paths, **when** each fails, **then** captured output names a safe category and contains none of the sentinels. |
| AC-MDS-015 | REQ-MDS-001, REQ-MDS-002, REQ-MDS-028 | **Given** the default offline profile and a selected TimescaleDB profile, **when** P0/P1 offline replay and DB startup run, **then** offline output is preserved with zero DB probes, DB startup remains readiness-only with no staging/replay/public subcommand, and D1 readiness/entitlement regressions pass. |

## 10. Traceability & verification matrix

| Requirement ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
|---|---|---|---|---|---|
| REQ-MDS-001 | S1/S5/S6 Q1; confirmed readiness-only boundary | UC-MDS-002 / BF-MDS-04, EX-MDS-03 | SEQ-MDS-002 | AC-MDS-015 | Startup/profile regression with workload probe |
| REQ-MDS-002 | S6 Q1,Q2,Q14; confirmed internal durable-interface boundary | UC-MDS-001/002 / BF-MDS-01, BF-MDS-04 | SEQ-MDS-001, SEQ-MDS-002 | AC-MDS-015 | Internal-port acceptance test; CLI no-command inspection |
| REQ-MDS-003 | S5 REQ-MDL-009; S6 Q1; confirmed gate ordering | UC-MDS-001/002 / BF-MDS-01, EX-MDS-01 | SEQ-MDS-001 | AC-MDS-013 | Protected side-effect probe/contract test |
| REQ-MDS-004 | S5 REQ-MDL-011/012; S6 Q1; confirmed synthetic-only D2 | UC-MDS-001/002 / BF-MDS-01, EX-MDS-01 | SEQ-MDS-001 | AC-MDS-013 | Synthetic-origin and denied-origin contract tests |
| REQ-MDS-005 | S1/S5/S6 Q5; confirmed V002 readiness | UC-MDS-002 / BF-MDS-04, EX-MDS-03 | SEQ-MDS-002 | AC-MDS-008 | Real DB migration-state/readiness integration test |
| REQ-MDS-006 | S5 role separation/S6 Q1,Q13; confirmed staging visibility | UC-MDS-002/003 / BF-MDS-05 | SEQ-MDS-002 | AC-MDS-007, AC-MDS-008 | Effective-grant and reader-access integration tests |
| REQ-MDS-007 | S3/S4 §5.3/S6 Q11,Q15; confirmed v0.1 artifact | UC-MDS-001 / BF-MDS-02–03 | SEQ-MDS-001 | AC-MDS-001 | Artifact format/round-trip contract test |
| REQ-MDS-008 | S3/S4 §5.3/S6 Q8; confirmed exact numeric identity | UC-MDS-001 / BF-MDS-02 | SEQ-MDS-001 | AC-MDS-001, AC-MDS-007 | Precision/null/overflow unit and DB round-trip tests |
| REQ-MDS-009 | S1/S4 §5.3/S6 Q12; confirmed digest scope | UC-MDS-001 / BF-MDS-02–03 | SEQ-MDS-001 | AC-MDS-001, AC-MDS-007 | Known-answer canonical digest and independent readback test |
| REQ-MDS-010 | S2 UC-03.1/S3 MD-028/S4 MD-011/S6 Q3; confirmed validation | UC-MDS-001 / BF-MDS-02, EX-MDS-02 | SEQ-MDS-001 | AC-MDS-003 | Table-driven invalid-row/overflow contract test |
| REQ-MDS-011 | S2 UC-03.1/S3 MD-028/S4 MD-009,011/S6 Q8; confirmed dedupe/conflict | UC-MDS-001 / BF-MDS-02, EX-MDS-02 | SEQ-MDS-001 | AC-MDS-002 | Known-answer duplicate/conflict test |
| REQ-MDS-012 | S2 UC-03.2/S4 MD-012/S6 Q3,Q9; confirmed coverage classification | UC-MDS-001 / BF-MDS-02, EX-MDS-02 | SEQ-MDS-001 | AC-MDS-004 | Schedule/evidence classification tests including unknown and contradiction |
| REQ-MDS-013 | S1/S6 Q3,Q9; confirmed empty-range acceptance | UC-MDS-001/002 / AF-MDS-01 | SEQ-MDS-001, SEQ-MDS-002 | AC-MDS-004, AC-MDS-005 | Zero-row coverage/attestation fixture test |
| REQ-MDS-014 | S4 §5.3/S6 Q10; confirmed atomic immutable publication | UC-MDS-001 / BF-MDS-03, EX-MDS-02 | SEQ-MDS-001 | AC-MDS-006 | Atomic durable-write/overwrite-rejection/retry test |
| REQ-MDS-015 | S4 MD-019, S3 MD-028/S6 Q6,Q10; confirmed artifact verification | UC-MDS-002/003 / BF-MDS-04, EX-MDS-02/04/05/07 | SEQ-MDS-002, SEQ-MDS-003 | AC-MDS-006, AC-MDS-007 | Tamper/manifest mismatch tests |
| REQ-MDS-016 | S3 §§3–4/S6 Q13; confirmed direct hypertable layout | UC-MDS-002 / BF-MDS-05 | SEQ-MDS-002 | AC-MDS-005, AC-MDS-007 | Real TimescaleDB COPY/readback/type/constraint integration test |
| REQ-MDS-017 | S3 §3/S6 Q13; confirmed no automatic maintenance | UC-MDS-002 / BF-MDS-05 | SEQ-MDS-002 | AC-MDS-007 | Catalog inspection test |
| REQ-MDS-018 | S3 MD-028/029/S6 Q4; confirmed single transaction/readback | UC-MDS-002 / BF-MDS-05, EX-MDS-03/06 | SEQ-MDS-002 | AC-MDS-007, AC-MDS-010 | Fault-injected transaction/COPY/commit-ack integration test |
| REQ-MDS-019 | S3 §4/S5/S6 Q5,Q11,Q13; confirmed persisted evidence/no publication | UC-MDS-002 / BF-MDS-05 | SEQ-MDS-002 | AC-MDS-005, AC-MDS-007 | Persistence/readback and current-pointer visibility integration test |
| REQ-MDS-020 | S2 UC-06.1/S6 Q6,Q7,Q14; confirmed idempotent reuse | UC-MDS-002 / AF-MDS-02, AF-MDS-03 | SEQ-MDS-002 | AC-MDS-009 | Sequential/concurrent same-ID retry test |
| REQ-MDS-021 | S6 Q6; confirmed different-content protection | UC-MDS-002 / EX-MDS-04 | SEQ-MDS-002 | AC-MDS-009 | Same-ID mismatch preservation test |
| REQ-MDS-022 | S6 Q7; confirmed serialized concurrency boundary | UC-MDS-002 / AF-MDS-03, EX-MDS-06 | SEQ-MDS-002 | AC-MDS-009 | Concurrent staging test with independent DB connections |
| REQ-MDS-023 | S2 UC-06.1/S6 Q4,Q6; confirmed reconcile match | UC-MDS-003 / BF-MDS-06, AF-MDS-04 | SEQ-MDS-003 | AC-MDS-010, AC-MDS-011 | Reconcile digest/metadata agreement integration test |
| REQ-MDS-024 | S2 UC-05.2/06.1/S4 MD-008/S6 Q6; confirmed quarantine | UC-MDS-003 / BF-MDS-06, EX-MDS-05, EX-MDS-06 | SEQ-MDS-003, SEQ-MDS-004 | AC-MDS-011 | Tamper/orphan quarantine/terminal/new-ID integration test |
| REQ-MDS-025 | S4 MD-008/S6 Q4,Q6; confirmed retryable absence | UC-MDS-003 / BF-MDS-06, EX-MDS-06 | SEQ-MDS-003, SEQ-MDS-004 | AC-MDS-010, AC-MDS-012 | Interrupted/uncommitted state reconciliation test |
| REQ-MDS-026 | S1/S5 failure safety/S6 Q6; derived transient failure boundary | UC-MDS-003 / BF-MDS-06, EX-MDS-07 | SEQ-MDS-003 | AC-MDS-012 | Unavailable artifact/DB reconcile test |
| REQ-MDS-027 | S4 MD-026/S5 REQ-MDL-013/S6 Q1; confirmed safe diagnostics | UC-MDS-001/002/003 / EX-MDS-01–07 | SEQ-MDS-001–003 | AC-MDS-003, AC-MDS-013, AC-MDS-014 | Failure-output sentinel tests |
| REQ-MDS-028 | S5 REQ-MDL-007/S6 Q1; confirmed offline compatibility | UC-MDS-002 / EX-MDS-03 | SEQ-MDS-002 | AC-MDS-015 | Network-disabled P0/P1 and D1 regression tests |
| REQ-MDS-029 | Derived from S5 REQ-MDL-005 and D2 staging visibility | UC-MDS-002 / BF-MDS-04, EX-MDS-03 | SEQ-MDS-002 | AC-MDS-008 | V002 schema/grant integration test with independent reader/writer connections |

## 11. Quality gate

| Check | Result | Basis |
|---|---|---|
| Structure, stable IDs, and traceability | PASS | Six-section core, supplemental contracts, 29 requirements, 15 acceptance scenarios, and no duplicate IDs. Every requirement maps to at least one acceptance scenario and verification method. |
| EARS syntax and provenance | PASS | Every requirement names the Trading Platform and uses an applicable shall pattern; confirmed/derived sources are identified. |
| Actor/system boundaries and guarantees | PASS | Caller submits inputs/requests; system validates, authorizes, persists, and reports; operator provisioning is outside runtime. Failure outcomes and minimum guarantees are stated for each path. |
| Scenario/diagram consistency | PASS | Basic, empty, retry, concurrency, tamper, quarantine, unavailable, and authorization branches match prose and diagrams at the specified level of interaction; offline compatibility is covered by the acceptance scenario and verification method rather than a separate D2 diagram. |
| Mermaid rendering | NOT VERIFIED | Diagrams are source-level artifacts; no Mermaid renderer was run for this document. |
| Codebase reconciliation | PASS | CodeGraph inspection found no existing contradiction after the specification corrections: readiness pins migration 001 and must gain V002 checks; V001 exposes only `dataset_generation(dataset_id,state)` and `dataset_current`; D1 operational grants lack D2 staging relations; the six-column offline CSV parser is distinct from the 21-column D2 artifact; and D2 uses a direct single-transaction COPY/readback path rather than the legacy replay flow. These are future D2 obligations, not claimed existing behavior. |
| Runtime/implementation verification | NOT VERIFIED | This specification is document-only: the V002 migration, V002 readiness checks, the canonical 21-column M1 format/coverage contracts, and the staging/reconcile runtime are not implemented, so no acceptance scenario has been exercised. |
| Document approval | NOT VERIFIED | Design decisions are confirmed; this specification awaits maintainer review before claiming APPROVED status. |

## D4 amendment (2026-12-19)

SPEC-MDP-001 preserves D2 staging behavior and its historical acceptance evidence while narrowing the privilege path: V003 removes direct writer/reader DML/SELECT on `dataset_generation`, `dataset_current`, `candle_1m`, `dataset_metadata`, and `dataset_attestation` and replaces writer staging/readback with the controlled `m1_*` interface; D4 aggregate/roll/publication/read interfaces follow under V004–V006. The reader still cannot read staged M1 rows, frozen metadata, generation records, or attestations; it may read only published snapshot metadata and bars through the V006 published-only READER interface. REQ-MDS-006 and REQ-MDS-029 are amended accordingly: readiness verifies the narrowed role interfaces rather than direct staging grants, and neither operational role may directly write `dataset_current`.
