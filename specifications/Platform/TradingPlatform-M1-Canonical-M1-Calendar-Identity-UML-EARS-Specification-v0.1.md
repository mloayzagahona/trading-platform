# TP-M1.2 task 2.1 canonical M1 calendar identity: UML + EARS

## 0. Document metadata

`SPEC-M1-CAL-001` v0.1 **READY_FOR_REVIEW** · Calendar identity in the canonical M1 manifest, verified synthetically. This document does not authorize or claim a licensed acquisition run, a certified generation, aggregate attestation, publication, or the G2 flip.

| Attribute | Value |
|---|---|
| Specification ID | `SPEC-M1-CAL-001` |
| Version | 0.1 |
| Date | 2026-12-22 |
| Status | READY_FOR_REVIEW |
| Milestone / task | TP-M1.2 / task 2.1 closeout — canonical M1 calendar identity |
| Execution mode | `BACKTEST_ONLY` — synthetic fixtures and Testcontainers only |
| Parent specification | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) |
| Related specification | [SPEC-M1-ACQ-001 production acquisition composition v0.1](TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md) |
| Plan | [2026-12-22 TP-M1.2 task 2.1 closeout plan](../../docs/plans/2026-12-22-tp-m1.2-task-2.1-calendar-identity-closeout.md) |

| Source | Authority and evidence |
|---|---|
| S1 | [Task 2.1 closeout plan](../../docs/plans/2026-12-22-tp-m1.2-task-2.1-calendar-identity-closeout.md) (2026-12-22, DRAFT — implementation pending approval): goal, architecture note, review focus, tasks 1–2, design notes 1–2. |
| S2 | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md): TP-M1-R03 E (freeze verified metadata, line 390), calendar-hash pinning (line 177), deliverable "dataset-manifest.json … metadata and calendar versions/hashes" (line 539), tests T04 (line 472) and T14 (line 482). |
| S3 | [TP-M1 execution plan](../../docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md): task 2.1 checklist (line 109 — propagate calendar version and SHA-256 through canonical M1 metadata/manifest and publication evidence; reject missing or tampered calendar fields; deliverable "version/hash in manifest"; verify T04, T14) and U2 evidence (line 85 — pinned `data/licensed/calendar.yaml`, `version: CME-MNQ-2026-12-21`, SHA-256 `d4dba0e7…860`). |
| S4 | [D2 M1 staging UML + EARS specification](../../docs/superpowers/specs/2026-12-18-timescaledb-market-data-d2-m1-staging-UML-EARS-Specification.md): REQ-MDS-014/015 (manifest write/verify), BR-MDS-001/006 (digest scope excludes presentation), artifact-layout contract. |
| S5 | [SPEC-M1-ACQ-001](TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md): REQ-M1ACQ-014 (`CalendarLoader.loadPinned` before side effects, delivered by task 1.7) and §8.4 plus open decisions (CSV replay digest pinning attributed to task 2.1). |
| S6 | D4 publication-evidence precedent: [D4 consolidated review](../../prreview/archive/d4-consolidated-review.md) finding E1 and [D4 architect review](../../prreview/archive/d4-code-review-architect-vs-main.md) (a `calendar_digest` contradicting the persisted calendar identity is an integrity violation), with the existing `calendar_digest` key in `PublicationPayloads`, `SnapshotMetadataCodec`, and `V006__snapshot_publication.sql`. |
| S7 | Existing implementation anchors: [CanonicalM1](../../trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CanonicalM1.java) (manifest keys written at lines 136–145; `open` check order at lines 188–196; `verifiedSnapshot` retry path at lines 304–311; `canonicalMetadataString` already covers schedule version and all manifest hashes at lines 608–638; `SCHEMA_VERSION = "0.1"` at line 36), [MarketDataMetadata](../../trading-core/src/main/java/com/melg/trading/core/marketdata/MarketDataMetadata.java) (non-null `ScheduleVersion.version`; unmodifiable `manifestHashes`), [AcquisitionRunner](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionRunner.java) (lines 247–249: `ScheduleVersion(plan.scheduleVersion(), …)` and `Map.of("schedule", plan.scheduleHash())`), [SingleContractPlanner](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/SingleContractPlanner.java) (`freeze` validates the digest against `[0-9a-f]{64}`), [TimescaleM1Stager](../../trading-app/src/main/java/com/melg/trading/app/marketdata/TimescaleM1Stager.java) (`CanonicalM1.open` at line 160; evidence/attestation compared against `CanonicalM1.SCHEMA_VERSION` at lines 298–299), [CanonicalM1Test](../../trading-market-data/src/test/java/com/melg/trading/marketdata/dataset/CanonicalM1Test.java) (metadata helper, lines 38–62), [TpM1AcquisitionHostTimescaleM1StagerIntegrationTest](../../trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionHostTimescaleM1StagerIntegrationTest.java) (`CALENDAR_YAML` `version: fixture` at lines 75–78, `calendarDigest = digest(calendarFile)` at line 134, manifest assertion block at lines 245–249). |
| S8 | [progress.md](../../progress.md) task 2.1 row (line 98): "Calendar pinned; manifest hash recording/evidence incomplete." |

**Source status.** Confirmed means explicit in S1–S6 or existing behavior in S7. Derived means logically required by a confirmed obligation; the derivation is stated in the traceability matrix. Proposed items are engineering choices awaiting review (OD-1, OD-2) and are not binding `shall` obligations. TBD items remain open. This specification does not claim that a licensed acquisition has been executed or that task 2.1 implementation is complete.

**Open decisions and assumptions.**

- **OD-1 Field naming (Resolved 2026-12-22, S1 design note 1, S6).** The reviewer chose camelCase: manifest keys `calendarVersion` / `calendarDigest`, consistent with the existing `schemaVersion` / `metadataDigest` / `logicalDigest` manifest keys. The snake_case alternative (`calendar_version` / `calendar_digest`, matching the `rights_*` keys and the D4 publication-evidence `calendar_digest` key) was considered and not selected. The obligations below use the resolved camelCase identifiers.
- **OD-2 Schema version (Resolved 2026-12-22, S1 design note 2).** `SCHEMA_VERSION` stays `"0.1"`: the two new fields are additive self-description, `metadataDigest` and `logicalDigest` are computed from metadata and rows rather than the manifest, canonical artifacts are always generated fresh, and a bump would ripple into `TimescaleM1Stager` evidence/attestation comparison (S7 lines 298–299) with no certification gain. No schema-version change in this task.
- **OD-3 Pre-change artifact retry (Resolved 2026-12-22, derived edge).** The reviewer approved adding a dedicated regression test for the fail-closed retry: a `write` against an artifact directory that records no calendar identity fields must reject with `M1_ARTIFACT_INVALID` through the existing verified-snapshot path (EX-M1CAL-003, REQ-M1CAL-007), never a silent reuse. The test simulates a pre-change artifact by stripping the calendar fields from a written manifest, so no legacy writer is needed.
- **OD-4 Scope tension with SPEC-M1-ACQ-001 (Resolved 2026-12-22: out of scope).** The reviewer confirmed CSV replay calendar digest pinning stays outside this task; the S1 agreed scope covers only manifest identity recording and verification. Replay pinning is recorded as an open follow-up attributed to task 2.1 per SPEC-M1-ACQ-001 §8.4. This specification creates no replay obligation.
- **Gated scope assumption (S1 status line).** Licensed certified generation, aggregate attestation, and the G2 flip remain gated on an authorized run; task 2.1 closes with synthetic verification only and the record update must carry the gated caveat.
- **Assumption.** "Publication evidence" in S1 design note 1 is the D4 `PublicationEvidence`/`PublicationPayloads` artifact carrying the `calendar_digest` key (S6).

## 1. Use case definitions

| ID | Primary actor and trigger | Platform responsibility and supporting dependencies |
|---|---|---|
| UC-M1CAL-001 | A dataset caller — the acquisition runner during collection, or a test harness — supplies an artifact path, an M1 bar stream, and frozen metadata, and invokes `CanonicalM1.write`. | The Trading Platform validates and normalizes rows and metadata, resolves coverage, and computes digests exactly as today (existing D2 behavior), then writes the manifest with two additional fields recording the frozen calendar identity — `calendarVersion` from `schedule().version()` and `calendarDigest` from `manifestHashes["schedule"]`, null when the key is absent — and publishes the artifact atomically. Dependencies: frozen metadata carrying the pinned calendar identity; the D2 manifest contract. |
| UC-M1CAL-002 | A caller — a reader, `TimescaleM1Stager` during staging or reconciliation, or the `write` retry path via the existing verified-snapshot check — invokes `CanonicalM1.open` with an artifact path and metadata. | The Trading Platform verifies schema version, rights fields, and metadata identity (existing), then verifies `calendarVersion` and `calendarDigest` against the supplied metadata null-safely, then partition paths/hashes/sizes/rows and the logical digest (existing). Any mismatch throws `M1Exception(M1_ARTIFACT_INVALID)` before any row is emitted; success returns the ordered row stream. Dependencies: D2 staging boundary unchanged. |

**Exclusions.** No new manifest fields beyond the two; no `metadataDigest`/`logicalDigest` computation change; no `SCHEMA_VERSION` change (OD-2); no change to acquisition planning, pacing, archive/checkpoint, entitlement, or staging-transaction behavior (D2/D3 contracts preserved); no publication, `dataset_current` write, G2 flip, or certified-generation claim. CSV replay-path calendar pinning is not specified here (OD-4). `CalendarLoader.loadPinned` at acquisition entry remains task 1.7 behavior (S5 REQ-M1ACQ-014).

## 2. Flow of events

### 2.1 Basic flows

| Step | Actor and platform interaction | Requirements |
|---|---|---|
| BF-M1CAL-01 | UC-M1CAL-001: the caller supplies the artifact path, M1 bars, and frozen metadata whose schedule version is non-null and whose `manifestHashes` may or may not carry a `schedule` key. The Trading Platform validates and normalizes rows and metadata and resolves coverage (existing D2 behavior). | REQ-M1CAL-001, REQ-M1CAL-002 |
| BF-M1CAL-02 | UC-M1CAL-001: the Trading Platform computes `metadataDigest` and `logicalDigest` from metadata and rows exactly as today, writes the manifest including `calendarVersion` = schedule version and `calendarDigest` = the `schedule` manifest hash (JSON null when the key is absent), and publishes atomically. | REQ-M1CAL-001, REQ-M1CAL-002, REQ-M1CAL-005 |
| BF-M1CAL-03 | UC-M1CAL-002: the Trading Platform parses the manifest and verifies schema version, rights fields, and `metadataDigest` identity (existing), then verifies `calendarVersion` and `calendarDigest` against the supplied metadata null-safely. | REQ-M1CAL-003, REQ-M1CAL-004 |
| BF-M1CAL-04 | UC-M1CAL-002: the Trading Platform verifies partition paths/hashes/sizes/rows and recomputes the logical digest (existing), then emits the ordered row stream. No row is emitted unless every identity check passed. | INV-M1CAL-001 |

### 2.2 Alternative flows

| Branch | Guard and outcome |
|---|---|
| AF-M1CAL-001 | At BF-M1CAL-01/02, the frozen metadata has no `schedule` manifest-hash key. The Trading Platform records `calendarDigest` as null — no exception, no fabricated value — and a later `open` with the same metadata passes by null-safe equality. REQ-M1CAL-002, REQ-M1CAL-004. |
| AF-M1CAL-002 | At UC-M1CAL-001, the artifact directory already exists and passes full verification including the new checks (existing retry/reuse path). The Trading Platform returns the stored logical digest without rewriting. REQ-M1CAL-005, REQ-M1CAL-006. |
| AF-M1CAL-003 | At UC-M1CAL-002 via `TimescaleM1Stager`, the artifact was written by the acquisition path and the supplied metadata is the same frozen metadata (planner `scheduleVersion`/`scheduleHash`). Both new fields derive from that metadata, which `metadataDigest` already covers, so the new checks pass and staging proceeds unchanged. REQ-M1CAL-006. |
| AF-M1CAL-004 | At UC-M1CAL-002 via the end-to-end synthetic integration test, the manifest published by the real acquisition path carries `calendarDigest` equal to the SHA-256 of the pinned calendar file and `calendarVersion` equal to the fixture calendar's version, proving request → plan → metadata → manifest propagation (T04, T14). REQ-M1CAL-001, REQ-M1CAL-002, REQ-M1CAL-006. |

### 2.3 Unwanted behavior and exception flows

| Branch | Guard and outcome |
|---|---|
| EX-M1CAL-001 | `calendarVersion` was tampered with while the stored `metadataDigest` remains intact, or the field is missing/null while the supplied metadata carries a version. The Trading Platform rejects with `M1Exception(M1_ARTIFACT_INVALID)` before any row is emitted; nothing is materialized. REQ-M1CAL-003. |
| EX-M1CAL-002 | `calendarDigest` was tampered with, fabricated, or nulled while the supplied metadata carries a `schedule` hash — or the supplied metadata has no `schedule` hash while the manifest carries a non-null value. The Trading Platform rejects with `M1_ARTIFACT_INVALID`. REQ-M1CAL-004. |
| EX-M1CAL-003 | `write` is retried against an existing artifact directory produced by a pre-change writer that records no calendar identity fields. The existing verified-snapshot path invokes `open`, the new checks fail, and `write` rejects with `M1_ARTIFACT_INVALID` ("artifact exists but is not valid") — fail-closed, never a silent reuse; regeneration under the current writer is required. (Derived; see OD-3.) REQ-M1CAL-003, REQ-M1CAL-004. |

### 2.4 UML interaction views

**SEQ-M1CAL-001. Write records calendar identity**

```mermaid
sequenceDiagram
    actor Caller as Dataset caller (acquisition runner / test)
    participant W as Canonical M1 writer
    participant M as manifest.json

    Caller->>W: write(artifact, bars, metadata)
    W->>W: Validate, normalize, resolve coverage (existing)
    W->>W: Compute metadataDigest and logicalDigest (existing, unchanged)
    W->>M: Record calendarVersion = schedule().version()
    alt manifestHashes carries the schedule key
        W->>M: Record calendarDigest = pinned SHA-256, byte-identical
    else key absent
        W->>M: Record calendarDigest = null (no exception, no fabrication)
    end
    W->>M: Record existing fields (schema, rights, digests, coverage, files)
    W-->>Caller: Atomic publish; return logical digest
```

**SEQ-M1CAL-002. Open verifies calendar identity**

```mermaid
sequenceDiagram
    actor Caller as Reader / stager / write-retry
    participant O as Canonical M1 reader
    participant F as Partitions and digests

    Caller->>O: open(artifact, metadata)
    O->>O: Schema version, rights, metadataDigest identity (existing)
    O->>O: calendarVersion vs supplied schedule version
    alt Mismatch, including tamper with metadataDigest intact
        O-->>Caller: M1Exception(M1_ARTIFACT_INVALID); zero rows emitted
    else Equal
        O->>O: calendarDigest vs manifestHashes[schedule], null-safe
        alt Mismatch or asymmetric null
            O-->>Caller: M1Exception(M1_ARTIFACT_INVALID); zero rows emitted
        else Equal
            O->>F: Verify partition paths, hashes, sizes, rows (existing)
            F-->>O: Digest inputs verified
            O->>O: Recompute logical digest (existing)
            O-->>Caller: Ordered row stream
        end
    end
```

**SEQ-M1CAL-003. End-to-end calendar identity propagation (verification view; simplifies D3 pacing/archive)**

```mermaid
sequenceDiagram
    participant Host as TP-M1 acquisition host
    participant Plan as SingleContractPlanner
    participant Run as AcquisitionRunner
    participant Man as Canonical M1 manifest
    participant Stg as TimescaleM1Stager

    Host->>Plan: freeze(calendar file, pinned SHA-256, dates, ...)
    Plan->>Plan: Validate digest format [0-9a-f]{64} (existing)
    Plan-->>Run: AcquisitionPlan(scheduleVersion, scheduleHash)
    Run->>Run: metadata = ScheduleVersion(plan.scheduleVersion()) + manifestHashes schedule = plan.scheduleHash() (existing)
    Run->>Man: write(bars, metadata)
    Man-->>Run: manifest records calendarVersion and calendarDigest
    Stg->>Man: open(artifact, same frozen metadata)
    Man-->>Stg: Calendar identity verified; rows staged, never published
```

## 3. Special requirements

- **Integrity and tamper evidence.** The two fields are derived records of metadata that `metadataDigest` already covers (S7 `canonicalMetadataString`), so writer-produced artifacts with the same metadata are implied-consistent and can never fail the new checks; the fields add self-description and independent tamper evidence for the calendar identity, not a new trust root (S1 architecture note). The D4 review treats a `calendar_digest` contradicting persisted calendar identity as an integrity violation (S6 E1); this spec applies the same posture at the canonical-manifest layer.
- **Verbatim digests.** The calendar digest is a lowercase 64-hex SHA-256 validated at plan freeze (S7); the manifest records it exactly — no re-derivation, truncation, or case change (S1 review focus).
- **Fail-closed.** Every identity mismatch rejects with `M1_ARTIFACT_INVALID` before any row is emitted; `write` never silently reuses an artifact that does not fully verify (existing contract, extended by the new checks).
- **Compatibility.** `SCHEMA_VERSION` stays `"0.1"` (OD-2); `metadataDigest`/`logicalDigest` computation and values are unchanged (REQ-M1CAL-005); D2 staging transactions, D3 collection, and D4 publication boundaries are unchanged.
- **Verification.** Unit tests in `CanonicalM1Test` (record fields, tampered version, tampered digest, null-digest null-safety); staging tests `TimescaleM1StagerTest` and Testcontainers `TimescaleM1StagerIntegrationTest`; end-to-end `TpM1AcquisitionHostTimescaleM1StagerIntegrationTest` manifest assertions; closeout checkpoint `./mvnw -B spotless:apply`, `./mvnw -B -T 1C clean verify`, and the network-disabled offline smoke, all exit `0` with zero skipped (S1). No live network, no real credentials, no licensed data.

## 4. Preconditions

- **True preconditions:** The artifact target is either absent (fresh write) or an existing directory the caller intends to verify; frozen metadata carries a non-null schedule version (record contract, S7) and an optional `schedule` manifest hash.
- **Runtime validation obligations:** Row and metadata validity, coverage resolution, schema version, rights fields, `metadataDigest`, and now the two calendar fields are validated at `open` time and must not be assumed true. A missing `schedule` key is **not** a precondition violation — it is specified null behavior (AF-M1CAL-001). Digest-format validation of the pinned calendar happens upstream at plan freeze (existing, S7) and is not repeated by the manifest layer.

## 5. Postconditions

- **Success (write):** A durable, atomically published artifact whose manifest carries both calendar fields exactly as derived from the supplied metadata; the returned logical digest is unchanged from current behavior.
- **Success (open):** The ordered, verified row stream; every identity check passed.
- **Rejection:** `M1Exception(M1_ARTIFACT_INVALID)`; zero rows emitted; the existing artifact, stage, rows, and attestations remain unchanged (staging rollback semantics per D2).
- **Minimum guarantee:** No fabricated calendar value appears in any manifest; no credential or secret material is written (existing D2 guarantees preserved).
- **Closeout guarantee (process, not platform):** `progress.md` and the historical-backtesting plan record task 2.1 complete with the gated caveat; no G2, certified-generation, aggregate-attestation, or publication claim is made.

## 6. Extension points

| ID | Extension point |
|---|---|
| EP-M1CAL-001 | Future manifest fields enter through the same write/open contract; the naming convention decision (OD-1) applies to them, and each new field needs its own record and verify obligations. |
| EP-M1CAL-002 | A future schema version (if OD-2 is revisited) enters via `SCHEMA_VERSION` and the stager's evidence/attestation comparison (S7 lines 298–299); migration is not specified here. |
| EP-M1CAL-003 | CSV replay-path pinned-calendar consumption (OD-4) is a separate integration point; no replay obligation is created or deferred silently by this document. |

## 7. Business rules and invariants

| Rule / invariant | Statement | Requirements |
|---|---|---|
| BR-M1CAL-001 | Calendar identity is the pair (schedule version, schedule SHA-256) of the pinned calendar: the version from `ScheduleVersion.version()` and the digest from the `manifestHashes` key `schedule`. Both are frozen into metadata at plan time and are immutable thereafter. | REQ-M1CAL-001, REQ-M1CAL-002 |
| BR-M1CAL-002 | The manifest fields are derived records, not an independent authority: `metadataDigest` already covers the schedule version and every manifest hash, so the new checks are implied-consistent for writer-produced artifacts and independent only against tampered manifests. | REQ-M1CAL-003–REQ-M1CAL-006 |
| BR-M1CAL-003 | Null equals absent: metadata without a `schedule` key yields a null `calendarDigest`; a JSON null and an absent manifest key compare equal; any asymmetry between expected and recorded values is a mismatch. | REQ-M1CAL-002, REQ-M1CAL-004 |
| BR-M1CAL-004 | Verification order is preserved: schema version, rights, `metadataDigest` identity, calendar fields, partitions, logical digest. The calendar checks run after `metadataDigest` identity and before any partition read. | REQ-M1CAL-003, REQ-M1CAL-004, INV-M1CAL-001 |
| INV-M1CAL-001 | `open` emits zero rows unless every identity check passes; a rejected artifact is never partially materialized. | REQ-M1CAL-003, REQ-M1CAL-004 |
| INV-M1CAL-002 | Digest scope is unchanged: `metadataDigest` and `logicalDigest` exclude manifest presentation fields, so adding the calendar fields cannot change either digest for identical inputs. | REQ-M1CAL-005 |
| INV-M1CAL-003 | Task 2.1 closeout claims are synthetic-only: no certified generation, no G2 flip, no publication, no licensed run. | Scope (S1); REQ-M1CAL-006 |

## 8. Domain and interface contracts

### 8.1 Logical terms

- **Canonical M1 manifest:** `manifest.json` inside a dataset artifact; existing keys `schemaVersion`, `rights_reference`, `rights_source`, `rights_account`, `logicalDigest`, `metadataDigest`, `coverage`, `files` (S7 lines 136–145).
- **Calendar identity fields:** `calendarVersion` (String, non-null given the record contract) and `calendarDigest` (String, nullable). Names per resolved OD-1 (camelCase).
- **Frozen metadata:** `MarketDataMetadata` — immutable record; `schedule()` is `ScheduleVersion(version, start, end)` with non-null `version`; `manifestHashes()` is an unmodifiable map that may lack the `schedule` key (S7).
- **Pinned calendar digest:** lowercase 64-hex SHA-256 of the calendar file, format-validated at plan freeze (`[0-9a-f]{64}`) and propagated as `AcquisitionPlan.scheduleHash()` → `manifestHashes["schedule"]` (S7).
- **Verified snapshot:** the existing `write` retry path that fully verifies an existing artifact directory via `open` before reusing it, and refuses one that does not verify (S7 lines 61–67, 304–311).

### 8.2 Manifest field contract

| Contract | Inputs and observable outcomes |
|---|---|
| `calendarVersion` | **Record:** exactly `metadata.schedule().version()`. **Verify:** strict equality with the supplied metadata's schedule version; a missing, null, or different value — including a tampered value with the stored `metadataDigest` intact — rejects with `M1_ARTIFACT_INVALID`. |
| `calendarDigest` | **Record:** exactly `metadata.manifestHashes().get("schedule")` — byte-identical to the pinned SHA-256, no re-derivation, truncation, or case change; JSON null when the key is absent. **Verify:** null-safe equality with the supplied metadata's value; null-or-absent on both sides passes; any asymmetry or mismatch rejects with `M1_ARTIFACT_INVALID`; the comparison itself never throws on mere key absence. |
| Error surface | Every rejection is `M1Exception` with code `M1_ARTIFACT_INVALID`, emitted before row materialization, with a message identifying the calendar field mismatch. No other exception type or fallback applies. |

### 8.3 Propagation contract (existing chain, asserted end-to-end)

`request.calendarDigest` → `SingleContractPlanner.freeze` (format validation) → `AcquisitionPlan.scheduleHash()` / `scheduleVersion()` → `AcquisitionRunner.metadata` (`manifestHashes["schedule"]`, `ScheduleVersion`) → manifest `calendarDigest` / `calendarVersion` → `TimescaleM1Stager` `open` (S7). The synthetic integration test pins `version: fixture` in `CALENDAR_YAML` and asserts both fields against the computed calendar-file digest (S7 test anchors), proving the chain without a licensed run.

### 8.4 EARS requirements

| ID | Provenance | Obligation |
|---|---|---|
| REQ-M1CAL-001 | Confirmed S1 task 1, S2 deliverable (line 539), S3 task 2.1 | WHEN the Trading Platform writes a canonical M1 artifact, it shall record the frozen metadata's schedule version in the manifest field `calendarVersion` (name per OD-1) as a non-null string. |
| REQ-M1CAL-002 | Confirmed S1 review focus (verbatim digest; null rule), S7 planner format validation | WHEN the Trading Platform writes a canonical M1 artifact, it shall record the `manifestHashes` entry keyed `schedule` in the manifest field `calendarDigest` byte-identical to the pinned SHA-256 — no re-derivation, truncation, or case change — and WHERE the frozen metadata has no `schedule` key, it shall record a null field without throwing and without fabricating a value. |
| REQ-M1CAL-003 | Confirmed S1 review focus (tamper focus) and task 1 `open` verification, S2 T04/T14 | WHEN the Trading Platform opens a canonical M1 artifact, after verifying the stored metadata identity it shall verify that manifest `calendarVersion` equals the supplied metadata's schedule version, and IF the field is missing, null, or different — including when it was altered while the stored `metadataDigest` remains intact — THEN it shall reject with `M1Exception(M1_ARTIFACT_INVALID)` before any row is emitted. |
| REQ-M1CAL-004 | Confirmed S1 review focus (null-safe comparison), S2 T04/T14 | WHEN the Trading Platform opens a canonical M1 artifact, it shall verify manifest `calendarDigest` against the supplied metadata's `manifestHashes["schedule"]` by null-safe equality, and IF the recorded and expected values differ — including asymmetric null or absence — THEN it shall reject with `M1_ARTIFACT_INVALID` before any row is emitted, without throwing on mere key absence. |
| REQ-M1CAL-005 | Derived from S7 `canonicalMetadataString`/`logicalDigest` and S1 design note 2 | The Trading Platform shall compute `metadataDigest` and `logicalDigest` from the frozen metadata and normalized rows respectively, independently of the two calendar manifest fields, so that adding the fields cannot change either digest for identical inputs. |
| REQ-M1CAL-006 | Confirmed S1 review focus (staging must not regress), S4 REQ-MDS-015 | WHEN `TimescaleM1Stager` opens an artifact written by the acquisition path with the same frozen metadata, the Trading Platform shall pass the calendar identity checks and shall preserve existing staging behavior, including evidence/attestation comparison against `SCHEMA_VERSION`, staging transactions, and the unpublished boundary. |
| REQ-M1CAL-007 | Derived from S7 `write`/`verifiedSnapshot` retry path and S1 design note 2 (see OD-3) | IF `write` is invoked against an existing artifact directory that records no calendar identity fields, THEN the Trading Platform shall reject it as invalid through the existing verified-snapshot path (`M1_ARTIFACT_INVALID`) rather than reuse it. |

## 9. Acceptance scenarios

| ID | Requirements | Given / When / Then |
|---|---|---|
| AC-M1CAL-001 | REQ-M1CAL-001, REQ-M1CAL-002 | **Given** metadata with schedule version `"2026.12"` and a `manifestHashes` entry `schedule` set to a fixed 64-hex digest, **when** `write` runs, **then** `manifest.json` records `calendarVersion` equal to `"2026.12"` and `calendarDigest` equal to the fixed digest verbatim. (S1 test `manifestRecordsCalendarIdentity`.) |
| AC-M1CAL-002 | REQ-M1CAL-003, REQ-M1CAL-004 | **Given** a written artifact whose `calendarDigest` alone was rewritten (stored `metadataDigest` untouched) and, separately, one whose `calendarVersion` alone was rewritten, **when** `open` runs, **then** each case rejects with `M1Exception(M1_ARTIFACT_INVALID)` and emits zero rows. (S1 test `openRejectsTamperedCalendarDigest` plus the version variant.) |
| AC-M1CAL-003 | REQ-M1CAL-002, REQ-M1CAL-004 | **Given** metadata without a `schedule` manifest-hash key, **when** `write` runs, **then** `calendarDigest` is null and no exception is thrown; **when** `open` runs with the same metadata, **then** it passes by null-safe equality; **when** `open` runs against a manifest carrying a non-null digest while the supplied metadata has no `schedule` key, **then** it rejects with `M1_ARTIFACT_INVALID`. |
| AC-M1CAL-004 | REQ-M1CAL-005, REQ-M1CAL-006 | **Given** the existing suites (`CanonicalM1Test` digest and schema tests, `TimescaleM1StagerTest`, Testcontainers `TimescaleM1StagerIntegrationTest`), **when** they run after the change, **then** all pass with zero skipped, acquisition-written artifacts open successfully during staging, and `SCHEMA_VERSION` remains `"0.1"`. |
| AC-M1CAL-005 | REQ-M1CAL-001, REQ-M1CAL-002, REQ-M1CAL-006 | **Given** the TP-M1 acquisition host with the real stager integration test and a pinned fixture calendar (`CALENDAR_YAML` `version: fixture`; `calendarDigest` = SHA-256 of the calendar file), **when** collection and staging run, **then** the published manifest's `calendarDigest` equals the computed file digest and `calendarVersion` equals the fixture's version, proving request → plan → metadata → manifest propagation (T04, T14). |
| AC-M1CAL-006 | REQ-M1CAL-005, REQ-M1CAL-006, INV-M1CAL-003 | **Given** the closeout checkpoint, **when** `./mvnw -B spotless:apply`, `./mvnw -B -T 1C clean verify`, and the network-disabled offline smoke run, **then** all exit `0` with `BUILD SUCCESS` and zero skipped, and `progress.md` and the historical-backtesting plan record task 2.1 complete with the gated caveat, claiming no G2, certified generation, aggregate attestation, or publication. |

## 10. Traceability & verification matrix

| Requirement ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
|---|---|---|---|---|---|
| REQ-M1CAL-001 | Confirmed S1 task 1, S2 line 539, S3 task 2.1 | UC-M1CAL-001 / BF-M1CAL-01–02 | SEQ-M1CAL-001, SEQ-M1CAL-003 | AC-M1CAL-001, AC-M1CAL-005 | Unit manifest-field test; integration manifest assertion |
| REQ-M1CAL-002 | Confirmed S1 review focus (verbatim; null rule), S7 planner format validation | UC-M1CAL-001 / BF-M1CAL-02, AF-M1CAL-001 | SEQ-M1CAL-001 | AC-M1CAL-001, AC-M1CAL-003 | Unit record tests (verbatim 64-hex pass-through; null case) |
| REQ-M1CAL-003 | Confirmed S1 review focus (tamper), S2 T04/T14 | UC-M1CAL-002 / BF-M1CAL-03, EX-M1CAL-001, EX-M1CAL-003 | SEQ-M1CAL-002 | AC-M1CAL-002 | Unit tamper test (version altered, `metadataDigest` intact) |
| REQ-M1CAL-004 | Confirmed S1 review focus (null-safe), S2 T04/T14 | UC-M1CAL-002 / BF-M1CAL-03, EX-M1CAL-002 | SEQ-M1CAL-002 | AC-M1CAL-002, AC-M1CAL-003 | Unit tamper and null-asymmetry tests |
| REQ-M1CAL-005 | Derived from S7 digest computation, S1 design note 2 | UC-M1CAL-001/002 / BF-M1CAL-02–04 | N/A: digest scope is not an interaction; derivation stated in matrix | AC-M1CAL-004 | Existing digest/schema unit tests plus full `verify` regression |
| REQ-M1CAL-006 | Confirmed S1 review focus (staging), S4 REQ-MDS-015 | UC-M1CAL-002 / AF-M1CAL-003–004 | SEQ-M1CAL-003 | AC-M1CAL-004, AC-M1CAL-005 | Stager unit test plus Testcontainers integration test |
| REQ-M1CAL-007 | Derived from S7 verified-snapshot path, S1 design note 2 (OD-3) | UC-M1CAL-001 / AF-M1CAL-002, EX-M1CAL-003 | SEQ-M1CAL-002 (open checks fire on retry) | AC-M1CAL-002 (mechanism); no dedicated test (OD-3) | Analysis of the `write`/`verifiedSnapshot` path; optional regression test pending OD-3 |

## 11. Quality gate

| Check | Status | Basis |
|---|---|---|
| Source and scope reconciliation | PASS | S1–S8 aligned; the original task 2.1 checklist (S3) reconciles clause-by-clause: pinned calendar + SHA-256 (done, U2), version/hash propagation through metadata/manifest (this spec), `CalendarLoader.loadPinned` in production composition (done, task 1.7 / S5 REQ-M1ACQ-014), rejection of missing/tampered calendar fields (this spec at the manifest layer). The OD-4 replay-pinning attribution tension is flagged, not silently resolved. |
| Structure, stable IDs, and traceability | PASS | 2 use cases, 4 basic steps, 4 alternative flows, 3 exception flows, 3 sequence diagrams, 7 EARS requirements, 6 acceptance scenarios, 4 business rules, 3 invariants, 3 extension points; every requirement maps to an acceptance scenario and a verification method; no duplicate or retired IDs. |
| Flow and requirement consistency | PASS | Sequence diagrams agree with the textual basic, alternative, and exception flows; every branch has a defined outcome; verification order in BR-M1CAL-004 matches the existing `open` check order (S7 lines 188–196). |
| Planned implementation boundary | PASS | The change superposes two manifest fields and two null-safe checks on the existing write/open contract (S1 tasks 1–2); D2/D3/D4 boundaries, digest computation, and schema version are untouched (REQ-M1CAL-005, OD-2). |
| Mermaid rendering | NOT VERIFIED | Diagrams were authored and reviewed as text; no Mermaid renderer was run. |
| Implementation acceptance | NOT VERIFIED | The S1 plan is DRAFT with implementation pending approval; this specification precedes implementation and claims no passing tests. |
| Maintainer approval | OPEN | Status READY_FOR_REVIEW; no approval is claimed or implied. |
| Open decisions / assumptions | RESOLVED (2026-12-22) | OD-1 field naming: reviewer chose camelCase `calendarVersion` / `calendarDigest`. OD-2: `SCHEMA_VERSION` stays `"0.1"`, no version change. OD-3: pre-change-artifact retry regression test approved for addition. OD-4: CSV replay digest pinning stays out of scope, recorded as a task 2.1 follow-up per SPEC-M1-ACQ-001. Licensed certified generation, aggregate attestation, and the G2 flip remain gated on an authorized run. |