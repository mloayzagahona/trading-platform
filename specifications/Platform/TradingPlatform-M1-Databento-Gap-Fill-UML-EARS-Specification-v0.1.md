# TP-M1.2 Databento gap-fill: UML + EARS Specification

## 0. Document metadata

`SPEC-M1-GAP-001` v0.1 **READY_FOR_REVIEW**. This specification formalizes the POC gap-fill capability that fills the 180 unresolved MNQZ6 one-minute bars left by the task 2.2 licensed acquisition from a verified Databento snapshot, stages the merged dataset under a fresh dataset identity, and records per-bar plus dataset-level provenance **without** claiming Massive licensing, certification, or G2 eligibility. All four gating decisions are recorded: OD-1 (baseline alignment with `TP-M1-R28`), OD-2 (Databento rights documentation), OD-3 (`POC_UNLICENSED` governance skip), and OD-5 (landing authorization) were all ratified 2026-12-24; the implementing code landed on `main` as `c076620` (2026-12-23). The spec's own verification pass is complete: per-AC test mapping recorded in §10/§11, with the three remaining dedicated tests (AC-005/006/011) landed 2026-12-24. OD-4 (eligibility) was ratified 2026-12-24 — the maintainer ruled the filled mixed-source dataset may feed the TP-M1.5 November baseline run; OD-6 (Phase E timing) remains open and does not gate this status.

| Attribute | Value |
|---|---|
| Specification ID | `SPEC-M1-GAP-001` |
| Version | 0.1 |
| Date | 2026-12-23 |
| Status | READY_FOR_REVIEW |
| Milestone / task | TP-M1.2 — Databento gap-fill (companion to task 2.2 licensed evidence and task 2.6 coverage classification) |
| Execution mode | Local `BACKTEST`. Synthetic verification plus one already-executed throwaway POC run against a verified Databento snapshot. No publication, no pointer change, no G2 claim. |
| Parent specification | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) |
| Related specifications | [SPEC-M1-LBL-001 label reconciliation](TradingPlatform-M1-Label-Reconciliation-UML-EARS-Specification-v0.1.md); [Production Acquisition Composition v0.1](TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md); [TimescaleDB POC Change Spec v0.2 addendum](../MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md) |
| Implementation plan (unapproved, uncommitted) | `.local/share/opencode/worktree/a7f306/tp-m1.2-task-2.3-warmup-readiness/docs/plans/2026-12-22-tp-m1.2-databento-gap-fill-plan.md` (worktree of branch `tp-m1.2-task-2.3-warmup-readiness`, based on merged task 2.3 commit `0873bbb` ≡ main `23ddfbc`) |
| Code status | **Landed on `main` as `c076620` (2026-12-23)**; OD-5 ratified 2026-12-24 (landing authorization). Files: `DatabentoSnapshot`, `DatabentoBarsCsv`, `DatabentoGapFill`, `DatabentoGapFillTest` (new); `MarketDataMetadata`, `CanonicalM1`, `AcquisitionRunner`, `TpM1Acquisition`, `TpM1AcquisitionHost`, `TpM1AcquisitionComposition`, `TimescaleM1Stager` (modified); `TpM1AcquisitionPolicy` (new enum). The plan's line-44 landing constraint ("Do not commit, merge, push, or open a PR without separate authorization") was satisfied by the maintainer landing the capability themselves and ratifying OD-5. |

| Source | Authority and evidence |
|---|---|
| S1 | Gap-fill implementation plan (path above), Goals + "Settled decisions" (lines 3–44) + Implementation steps (lines 46–99) + Phase E deferral (lines 101–116). Authority: **Proposed** — a session-authored plan document, uncommitted and not maintainer-approved; its "settled decisions" are treated as design inputs, not approvals. |
| S2 | M1 Historical Backtesting Specification v0.1: `TP-M1-R28` (line 415: optional Databento comparison, "fetch a separate snapshot … report all differences **without merging data**"), T29 (line 497), E09 (line 518), optional-comparison reporting rule (line 580: "record SKIPPED with reason if not authorized/available … Differences do not automatically invalidate one source"), `TP-M1-D01` (line 588: "Massive first; Databento optional independent provider — Operator approves rights and account budget before acquisition"), scope diagram (line 92), exclusions (line 47), §4.3 coverage rules (line 173: five coverage classes; corroborate missing tradable minutes; block unresolved relevant coverage; no synthetic prices/fills). Authority: **Confirmed baseline** (approved milestone spec). |
| S3 | TimescaleDB POC Change Spec v0.2 addendum (lines 11, 18, 181): "Databento is an optional provider adapter/independent validation path … **Do not merge vendor records silently.** Source selection and license evidence are per dataset; comparisons occur in separate snapshots." Authority: **Confirmed baseline**. |
| S4 | Production Acquisition Composition Specification v0.1: exclusions (line 46) and `REQ-M1ACQ-006` (line 230): task 1.7 exposes no alternate-provider/Databento configuration surface; target scope fixed to `massive`/`MNQZ6`. Authority: **Confirmed baseline** (this specification extends, and must not silently widen, that scope). |
| S5 | [Task 2.2 licensed reconciliation evidence](2026-12-22-tp-m1.2-task-2.2-evidence.md): acquisition `QUALITY_BLOCKED`/`MD_COVERAGE_UNRESOLVED`; Nov 11 short group 1,260/1,380 scheduled (120 missing) and Nov 12 short group 1,320/1,380 (60 missing), both disposed `DEFERRED_TO_COVERAGE_CLASSIFICATION` (§4, lines 138–139); Nov 12's shortfall removed the first 60 minutes that fall on 2026-11-11 UTC (§4 supporting observations). |
| S6 | Uncommitted WIP code (paths relative to the worktree named in §0): `trading-market-data/.../acquisition/DatabentoSnapshot.java` (constants lines 20–24; `Snapshot` record 26–49; `copyTo`/`writeOnce` 51–69; verification reads 92–146), `DatabentoBarsCsv.java` (PRICE_SCALE 17; `Row` 34–42; `toBar` 43–64 incl. source at 61; `parse` 67–135 incl. instrument check 88, timestamp disagreement 101, volume 124–125), `DatabentoGapFill.java` (`SOURCE`/`USAGE`/`RIGHTS_LABEL` 28–30; `Result` 32–37; `merge` 45–91; `coveredRanges` 110–133; `invalid` → `MD_RESPONSE_INVALID` 135–137), `trading-core/.../MarketDataMetadata.java` (`GapFill` record 136+, `CoveredRange` minute-alignment validation, `withGapFill` 66–76), `AcquisitionRunner.java` (field 49, overload 72/81, merge application 112–114), `TpM1Acquisition.java` (Request field 64, strict rejection 163, pass-through 248), `TpM1AcquisitionHost.java` (policy resolution 73–74, strict rejection 85, POC branch 181), `TpM1AcquisitionPolicy.java` (enum 4–7), `TpM1AcquisitionComposition.java` (policy constructor 30; compatibility constructors defaulting `STRICT` 53, 75), `CanonicalM1.java` (24 gap-fill references: digest/manifest/read-back), `TimescaleM1Stager.java` (2 gap-fill references: frozen-metadata payload), `DatabentoGapFillTest.java` (tests at lines 43, 87, 122). Authority: **Confirmed-as-implemented** (code exists and is unit-tested); **approved** — OD-5 ratified 2026-12-24 (capability landed on `main` as `c076620`). |
| S7 | Committed operator tool `scripts/market-data/fetch_databento.py` (+ `test_fetch_databento.py`) on `main` @ `59b1420`: raw faithful capture ("never commit it", output `data/databento-fetch/` gitignored, docstring lines 1–25); credentials only via owner-only `--env-file` (mode 0600, shared `tp_m1_probe.load_api_key`) or `DATABENTO_API_KEY` environment variable, sent as HTTP Basic auth (key as username), never printed; origin `https://hist.databento.com`, path `/v0/timeseries.get_range` (lines 62–63); `--dataset` default `GLBX.MDP3` (line 229); `--schema` options incl. `ohlcv-1m` default (lines 231–233); `pretty_ts=true,pretty_px=true,map_symbols=true` lossless rendering; `206 Partial Content` = normal end-of-stream; `dataset_unavailable_range` = plan-limited access. Authority: **Confirmed** (committed). |
| S8 | Verified Databento snapshot `.superpowers/sdd/2026-12-22-tp-m1.2-requery-databento/` (gitignored, main worktree; captured 2026-12-22): `metadata.json` with `"role": "independent_comparison_snapshot_not_fill_or_repair"`, `bars.csv` (31,938 bytes), `coverage-summary.json`, `raw/`, capture script `fetch_databento_comparison.py`. Authority: **Confirmed artifact**; its recorded role describes an *independent comparison* purpose — the gap-fill repurposing is the POC override described in S1 and labeled per REQ-M1GAP-009. |
| S9 | Executed run artifacts `data/licensed/acquisition/mnqz6-m1-2026-10-30_2026-11-databento-fill/` (gitignored): checkpoint `status: COMPLETE`; canonical tree `artifacts/plan-e8feae64d9e879cf/53bd0d2b-b4a6-4417-8102-a71cad1378a1/` with `manifest.json` and per-contract monthly CSVs — the 2026-11 file holds **28,515 rows = 28,335 `massive` + 180 `databento`** (verified by count 2026-12-23; no prices inspected); snapshot copy under `gap-fill/snapshot/` incl. `raw/`; `quality/<planId>/<datasetId>/data-quality.json` still recording Massive-only observed counts (written pre-fill). Throwaway harness `.superpowers/sdd/2026-12-22-tp-m1.2-databento-gap-fill/GapFillRun.java` selecting `TpM1AcquisitionPolicy.POC_UNLICENSED` and calling `host.collect(request, null)` (lines 77–94). Authority: **Confirmed artifacts**; harness stdout was not persisted in-repo (see §11). |
| S10 | Rights record: G1 approved account-scoped written vendor authorization for **Massive only** (`MASSIVE-TOS-2026-11-24`/`2026-11-03`, per `progress.md`); the Databento counterpart now exists in-repo as [docs/databento-rights.md](../../docs/databento-rights.md) — OD-2 ratified 2026-12-24 (verified `GLBX.MDP3` entitlement 2026-12-20 + maintainer approval + operator direction; POC scope only, `POC_UNLICENSED`, no G2/certification claims). A `DATABENTO_API_KEY` was available to the operator and used for S7/S8 captures. Authority: **Confirmed** — OD-2 ratified 2026-12-24. Note: a separate 2026-12-24 maintainer ruling (recorded as source S10 in SPEC-M1-LCG-001 and SPEC-M1-PUB-001) retires the platform's rights-ceremony enforcement surface (resolver, manifest, entitlement gates); this spec's lineage disclosure labels (`POC_UNLICENSED*`) and this rights record are unaffected by that ruling. |

Assumptions: (a) the identifier requested by the operator (`2026-12-22-tp-m1.2-databento-gap-fill`) refers to the S1 plan topic; (b) "gap-fill" means filling unresolved minutes with real bars from the second provider — not fabricating no-trade evidence; (c) the operator directing this specification has visibility of the S1 plan and the S9 run.

## 1. Use Case Definition

### 1.1 Name and brief description

**UC-M1GAP-001 — Fill unresolved MNQZ6 minutes from a verified Databento snapshot (POC).** After the task 2.2 licensed acquisition ended `QUALITY_BLOCKED`/`MD_COVERAGE_UNRESOLVED` on 180 missing scheduled-open minutes (Nov 11: 120; Nov 12: 60 — S5), the operator runs a throwaway harness that re-acquires the same Massive window into a **new** acquisition root under a **fresh** dataset identity, then fills exactly those unresolved minutes from the verified Databento snapshot (S8) before canonicalization, carrying explicit per-bar and dataset-level provenance. The run stops at staged; nothing is published and no certification or G2 eligibility is claimed.

### 1.2 Primary actor

Operator (maintainer) — explicitly selects the `POC_UNLICENSED` policy, supplies the snapshot directory, and invokes the throwaway harness.

### 1.3 Supporting actors

- Massive historical API (primary source; paced fetch reusing `data/licensed/pacing/massive` per S1 line 16).
- Databento historical API (independent source; only through the previously captured, hash-verified snapshot S8 — this capability performs **no live Databento fetch**; live fetching remains the S7 operator tool's concern).
- Local TimescaleDB (staging target for the merged generation).

### 1.4 System boundary

The TP-M1 acquisition pipeline inside the Trading Platform: `TpM1AcquisitionHost` → `TpM1Acquisition` → `AcquisitionRunner` (fetch → label reconciliation → quality report → **gap fill** → coverage assessment → canonicalization) → `TimescaleM1Stager` → database. Governance gates (post-ruling: origin-authenticity + revocation checks, purge; the former `EntitlementGate` was retired by the 2026-12-24 ruling — see the S10 note) are inside the boundary and are the object of the policy seam (REQ-M1GAP-001/013).

### 1.5 Trigger

WHEN the operator invokes the gap-fill harness with an explicit `POC_UNLICENSED` policy and a verified snapshot directory, the platform shall execute UC-M1GAP-001.

### 1.6 In scope / out of scope

**In scope:** policy seam (`STRICT` default vs `POC_UNLICENSED` opt-in); snapshot verification and verbatim preservation; merge rules over unresolved scheduled-open minutes; per-bar source marking; dataset-level `GapFill` lineage; canonical digest/manifest/read-back integration; stager frozen-metadata persistence; coverage-gate interaction; fail-closed error behavior; sanitization.

**Out of scope:** publication or current-pointer updates (stop-at-staged, REQ-M1GAP-015); certification, attestation, or G2 eligibility of the filled dataset (BR-7); the R28/T29/E09 comparison *report* itself (a separate obligation — see OD-1 and §7.3); live Databento API calls from the platform; production CLI or Spring property surface (S4 keeps scope fixed; the harness is throwaway, S1 line 42); Phase E governance removal (S1 lines 101–116 — deferred follow-up requiring a separate request, EP-1); any change to the original task 2.2 acquisition root (BR-8/REQ-M1GAP-014).

### 1.7 Dependencies

Pinned calendar `CME-MNQ-2026-12-21` (SHA-256 `d4dba0e…`); the S8 verified snapshot; Massive entitlement for the re-fetch (G1, S10); local TimescaleDB migrated to V007 and running; task 2.2 evidence root intact for comparison; Docker/Testcontainers for synthetic verification.

## 2. Flow of Events

### 2.1 Basic flow

Associated requirement IDs in brackets; diagram SEQ-M1GAP-001 in §2.4.

1. [REQ-M1GAP-001] The host composition resolves the acquisition policy; the default remains `STRICT` (compatibility constructors, S6 `TpM1AcquisitionComposition`:53,75). The gap-fill path requires explicit `POC_UNLICENSED`.
2. [REQ-M1GAP-002] IF the policy is `STRICT` and the request carries a gap-fill snapshot directory, THEN the platform rejects the request before any fetch (S6 `TpM1AcquisitionHost`:85; `TpM1Acquisition`:163).
3. [REQ-M1GAP-013] Under `POC_UNLICENSED`, the platform skips origin/scope/purge/revocation gates (the entitlement gate no longer exists — retired by the 2026-12-24 ruling, see the S10 note) and tolerates null governance collaborators (harness passes `purge=null`, S9), while still enforcing credentials, pinned-calendar loading and bounds, deadlines, composition completeness, coverage enforcement, and no-secret logging.
4. [REQ-M1GAP-014] The platform creates a new acquisition root (`…-databento-fill`) and generates a fresh dataset UUID at run time; the task 2.2 root is not written.
5. The platform fetches the same Massive window (paced, resumable, archive-before-checkpoint — inherited D3 invariants, unchanged by this specification).
6. Label reconciliation runs and `data-quality.json` is written **before** the fill; it therefore records Massive-only observed counts (observed at S9: Nov 11 still 1,260) — the quality report is never rewritten by the fill (Derived from ordering, S6 `AcquisitionRunner`:112–114).
7. [REQ-M1GAP-004/005] The platform reads the snapshot: verifies `provider=databento`, `dataset=GLBX.MDP3`, `schema=ohlcv-1m`, SHA-256 of `metadata.json`, `bars.csv`, and every raw file against declared digests, declared row count, instrument-id agreement, and parses OHLCV rows at exact 1e-9 scale; snapshot metadata (including `role`) is preserved verbatim.
8. [REQ-M1GAP-006] Before merging, the platform copies the verified snapshot bytes into `<acquisition-root>/gap-fill/snapshot/`; re-copying identical bytes is tolerated, differing bytes are rejected `MD_ARCHIVE_INVALID`.
9. [REQ-M1GAP-007/008] The platform merges: the snapshot symbol must match exactly one plan candidate; each accepted row becomes a `MinuteBar` with `Timeframe.MINUTE_1`, source `databento`, and the candidate's contract identity; zero volume is accepted; negative volume is rejected.
10. [REQ-M1GAP-009] The platform attaches dataset-level `GapFill` lineage (fixed usage/rights labels, hashes, covered ranges, filled count, original role).
11. [REQ-M1GAP-010/011] Canonicalization includes the lineage in the metadata digest, manifest, and read-back verification when present (unchanged artifact shape when absent); the stager persists it in the frozen-metadata payload.
12. [REQ-M1GAP-012] The unchanged coverage gate applies **after** the fill: if any unresolved scheduled-open minute remains, canonicalization fails `MD_COVERAGE_UNRESOLVED` and nothing is staged; only a fully resolved window proceeds.
13. Staging proceeds through the existing `TimescaleM1Stager` path (digest parity, recovery invariants unchanged); [REQ-M1GAP-015] the platform publishes nothing and touches no current pointer.
14. [REQ-M1GAP-016] No credential value appears in logs, evidence, or artifacts at any step.

### 2.2 Alternative flows

- **AF-M1GAP-01 — Zero-volume rows.** Branch: step 9. Guard: `volume == 0`. A zero-volume snapshot row is a valid bar and fills its minute (S1 line 28; S6 `DatabentoBarsCsv`:125 rejects only negatives). Termination: normal.
- **AF-M1GAP-02 — Partial snapshot coverage.** Branch: step 12. Guard: snapshot covers fewer than all unresolved minutes. The uncovered minutes stay unresolved; the coverage gate blocks; no canonical artifact, no staging. Missing snapshot rows are never synthesized (S1 lines 29–31; REQ-M1GAP-012). Resume: a corrected snapshot re-run under a fresh attempt.
- **AF-M1GAP-03 — Repeat invocation (idempotent evidence).** Branch: step 8. Guard: destination already exists. Identical bytes → tolerated (`writeOnce`); different bytes → `MD_ARCHIVE_INVALID` "Existing gap-fill snapshot evidence differs" (S6 `DatabentoSnapshot`:60–69). Existing-bar collisions during merge are likewise rejected, never overwritten (REQ-M1GAP-007).

### 2.3 Unwanted behavior / exception flows

All reject-with-stable-reason; minimum guarantee in every case: **nothing canonicalized, nothing staged, original roots and prior artifacts untouched, no secret material logged.**

| ID | Condition | Category / stable reason | Evidence |
|---|---|---|---|
| EX-M1GAP-01 | Snapshot identity mismatch (provider/dataset/schema) | `MD_RESPONSE_INVALID` "Unsupported gap-fill snapshot provider or schema" | S6 `DatabentoSnapshot`:94–96 |
| EX-M1GAP-02 | Snapshot declaration structure or hash defects: `bars_csv` object invalid/wrong file name ("Invalid gap-fill bars metadata"); `row_count` missing/non-positive ("Gap-fill snapshot must contain rows"); bars SHA-256 mismatch ("Gap-fill bars hash mismatch"); `files` map missing/empty ("Gap-fill raw file metadata is missing"); digest malformed ("Invalid gap-fill raw file digest"); any raw file recomputation mismatch | `MD_RESPONSE_INVALID` (exact strings as listed) | S6 `DatabentoSnapshot`:98–134 |
| EX-M1GAP-03 | Existing gap-fill snapshot evidence differs byte-wise on re-copy | `MD_ARCHIVE_INVALID` | S6 `DatabentoSnapshot`:60–69 |
| EX-M1GAP-04 | Snapshot symbol does not match exactly one plan candidate | `MD_RESPONSE_INVALID` "…does not match exactly one contract" | S6 `DatabentoGapFill`:50–54 |
| EX-M1GAP-05 | Row collides with an existing minute | `MD_RESPONSE_INVALID` "…collides with an existing minute" | S6 `DatabentoGapFill`:77–79 |
| EX-M1GAP-06 | Row outside the declared coverage window | `MD_RESPONSE_INVALID` "…outside the declared coverage window" | S6 `DatabentoGapFill`:80–82 |
| EX-M1GAP-07 | Row targets a closure or no-trade-evidence minute | `MD_RESPONSE_INVALID` "…targets a closure or evidence minute" | S6 `DatabentoGapFill`:83–85 |
| EX-M1GAP-08 | Row-level defects: wrong column width ("Invalid gap-fill bars row width"); blank window ("Missing gap-fill window"); instrument mismatch ("Gap-fill instrument id mismatch"); non-minute-aligned event time ("Gap-fill timestamp is not minute aligned"); `ts_event_ns` vs UTC ISO column disagreement ("Gap-fill timestamp columns disagree"); repeated minute ("Duplicate gap-fill minute"); negative volume ("Gap-fill volume must be nonnegative") | `MD_RESPONSE_INVALID` (exact strings as listed) | S6 `DatabentoBarsCsv`:85–104, 124–125 |
| EX-M1GAP-09 | Unresolved scheduled-open minutes remain after fill | `MD_COVERAGE_UNRESOLVED` → lifecycle `QUALITY_BLOCKED` (inherited) | S6 Runner flow + S5 precedent |
| EX-M1GAP-10 | Strict-mode request carries a gap-fill directory | request rejected before fetch | S6 Host:85 / TpM1Acquisition:163 |

### 2.4 Sequence diagrams

SEQ-M1GAP-001 — basic flow (strict rejection shown as alt; partial coverage as alt):

```mermaid
sequenceDiagram
    participant OP as Operator (harness)
    participant HOST as TpM1AcquisitionHost
    participant ACQ as TpM1Acquisition
    participant RUN as AcquisitionRunner
    participant MASS as MassiveHistoricalProvider
    participant Q as DataQualityReport
    participant GF as DatabentoGapFill
    participant CAN as CanonicalM1
    participant STG as TimescaleM1Stager
    participant DB as TimescaleDB

    OP->>HOST: collect(request{gapFillSnapshotDirectory}, purge=null)
    alt policy == STRICT
        HOST-->>OP: reject (gap-fill input not allowed)
    else policy == POC_UNLICENSED
        HOST->>ACQ: collectAuthorized (governance gates skipped; core checks active)
        ACQ->>RUN: collect(plan, datasetId)
        RUN->>MASS: paged fetch (pacing reused)
        RUN->>Q: write data-quality.json (Massive-only observations)
        RUN->>GF: read(snapshotDirectory)
        GF->>GF: verify identities + SHA-256 + row count
        GF->>GF: copyTo(root/gap-fill/snapshot) [writeOnce]
        RUN->>GF: merge(plan, metadata, bars, snapshot)
        GF-->>RUN: Result{merged bars(source=databento), metadata.withGapFill(lineage)}
        alt unresolved minutes remain
            RUN-->>OP: QUALITY_BLOCKED / MD_COVERAGE_UNRESOLVED (nothing staged)
        else fully resolved
            RUN->>CAN: canonicalize (digest+manifest include lineage)
            RUN->>STG: stage(datasetId, artifact)
            STG->>DB: COPY + readback parity (frozen metadata incl. lineage)
            STG-->>OP: staged result (NO publish, NO pointer change)
        end
    end
```

SEQ-M1GAP-002 — policy seam equivalence (what changes and what never changes under `POC_UNLICENSED`):

```mermaid
sequenceDiagram
    participant H as TpM1AcquisitionHost
    participant G as Governance gates (origin/scope/purge/revocation; entitlement gate retired 2026-12-24)
    participant C as Core checks (credentials/calendar/bounds/deadline/composition/coverage/no-secret-logging)

    H->>H: policy = composition.policy()
    alt STRICT (default)
        H->>G: enforce all gates
        H-->>H: reject any gap-fill request
    else POC_UNLICENSED
        H-->G: skip (null collaborators tolerated)
        H->>C: enforce ALL core checks unchanged
    end
```

## 3. Special requirements

- **Determinism:** all evidence is hash-pinned (snapshot metadata/bars/raw SHA-256; canonical metadata digest includes lineage when present). Covered ranges are minute-aligned half-open UTC intervals, validated by the record itself (S6 `CoveredRange`).
- **Sanitization:** no credential values in logs/evidence/artifacts (REQ-M1GAP-016); the `data-quality.json` contract excludes prices/payloads/credentials (inherited); this specification's own evidence practice excludes licensed prices.
- **Exactness:** prices parsed as integers at 1e-9 scale into `BigDecimal` (no double intermediates); volumes are nonnegative `long`; timestamps are nanosecond-exact instants truncated to minutes for grid logic.
- **Retention:** all gap-fill data lives under gitignored paths (`data/licensed/…`, `.superpowers/sdd/…`); nothing licensed enters Git.
- **Claims boundary:** the filled dataset makes **no** certification, attestation, licensing, or G2-eligibility claim (BR-7); the rights label string is part of the lineage (REQ-M1GAP-009).
- Performance/reliability targets: **TBD** — none supplied; no target is invented here.

Normative constraints above are behavioral; concrete technology choices (class names, module placement, column layout in §8) are recorded as implemented contracts, not as mandates for future reimplementation.

## 4. Preconditions

True initial state (validated by the platform at runtime, not assumed):

1. A verified Databento snapshot exists in the documented layout with matching identities and self-consistent SHA-256 declarations (else EX-M1GAP-01/02).
2. The pinned calendar loads and verifies against its expected digest (inherited `CalendarLoader.loadPinned`).
3. Dataset access is authorized by possession of a valid vendor API key for the `ACQUIRE` scope over the requested historical range (per the 2026-12-24 rights-ceremony removal ruling; G1 records the account-scoped authorization; STRICT mode enforces the policy seam plus origin/revocation gates; under POC mode these checks are *skipped by design* — OD-3 ratified 2026-12-24 approving this skip bounded to the harness + tests).
4. Local TimescaleDB is migrated (V007) and writer-ready for staging.
5. The task 2.2 evidence root exists and will not be written (REQ-M1GAP-014).
6. The policy was selected explicitly; `STRICT` remains the default everywhere except the throwaway harness and tests (REQ-M1GAP-001).

Runtime-validated conditions (checked during execution, failing closed): snapshot hashes, symbol↔contract uniqueness, merge collision/window/evidence rules, volume sign, coverage resolution.

## 5. Postconditions

- **Success:** a new acquisition root holds a complete trail (checkpoint `COMPLETE`, canonical artifacts + manifest with lineage in the metadata digest, `gap-fill/snapshot/` copy, quality report reflecting the pre-fill Massive reconciliation) and the merged generation is staged with per-bar mixed sources; **no** publication, **no** pointer change; the original task 2.2 root is bit-unchanged. Observed instance: S9 (28,335 `massive` + 180 `databento` rows in the November canonical file).
- **Failure (any EX flow):** no canonical artifact written, nothing staged, no pointer touched, prior roots/artifacts untouched; failure carries a stable category/reason suitable for `data-quality`-style evidence.
- **Minimum guarantee (partial coverage):** the platform may leave the copied snapshot evidence in place (write-once), but the run remains blocked and idempotent — a corrected re-run converges without conflicts (AF-M1GAP-03).
- **Persistent effects:** gap-fill lineage travels inside canonical metadata (digest-covered) and the stager frozen-metadata payload; downstream readers (publication, replay) see it as metadata only — it confers no eligibility (BR-7).

## 6. Extension points

- **EP-M1GAP-01 — Phase E governance removal** (named between steps 3 and 4 of the basic flow): a future, separately requested change may inventory and remove licensing/entitlement governance components after this capability is verified (S1 lines 101–116). Not defined here; no obligation is created by this specification.
- **EP-M1GAP-02 — Additional providers or gap sets:** filling other contracts/windows/providers is **not** defined; `REQ-M1ACQ-006` scope fixing (massive/MNQZ6) remains the baseline until the maintainer amends it (relates to OD-1/OD-4).

## 7. Business rules and invariants

### 7.1 Rules (stable IDs)

| ID | Rule | Provenance |
|---|---|---|
| BR-M1GAP-01 | Gap fill targets **only unresolved scheduled-open minutes**; existing bars, closure minutes, and evidence minutes are never overwritten or filled. | Confirmed (S1 line 29–31; S6 merge guards) |
| BR-M1GAP-02 | Every filled bar carries per-bar source `databento`; the dataset carries `GapFill` lineage. Provenance is mandatory, never optional. | Confirmed (S6 SOURCE/toBar:61; lineage:93+) |
| BR-M1GAP-03 | Top-level Massive rights fields stay unchanged; Databento identity appears only in the lineage block with usage `POC_UNLICENSED_GAP_FILL` and rights label `POC_UNLICENSED_NOT_MASSIVE_LICENSED_CERTIFIED_OR_G2`. | Confirmed (S1 lines 25–27; S6 constants:28–30) |
| BR-M1GAP-04 | Zero-volume snapshot rows are accepted as bars; negative volume is invalid. | Confirmed (S1 line 28; S6 BarsCsv:125) |
| BR-M1GAP-05 | Snapshot rows missing for an unresolved minute leave it unresolved; coverage still fails. No synthesis. | Confirmed (S1 lines 29–31; master §4.3 line 173) |
| BR-M1GAP-06 | No verified-no-trade interval creates a synthetic price or executable fill (inherited master rule). | Confirmed (S2 §4.3 line 173) |
| BR-M1GAP-07 | The filled dataset claims no Massive licensing, certification, attestation, or G2 eligibility. | Confirmed (S1 lines 7–8; S6 RIGHTS_LABEL) |
| BR-M1GAP-08 | The task 2.2 acquisition root and its evidence remain unchanged; the fill uses a new root and a fresh runtime dataset UUID. | Confirmed (S1 lines 12–15) |
| BR-M1GAP-09 | Snapshot metadata is preserved verbatim, including a role that may say `independent_comparison_snapshot_not_fill_or_repair`; the repurposing for fill is disclosed by the separate lineage record, not by editing the snapshot. | Confirmed (S1 lines 20–24; S8 role string; S9 copy) |
| BR-M1GAP-10 | Prices are exact decimals at 1e-9 scale from integer-scaled text; no double intermediates; window semantics `[start, end)` UTC; naive datetimes rejected. | Confirmed (S7 docstring/params; S6 PRICE_SCALE:17) |

### 7.2 Invariants

- INV-M1GAP-01: At every observable point, either (no canonical artifact AND no staged generation) or (canonical artifact WITH lineage AND staged generation passing digest parity) — never a partial mix. (Derived from EX minimum guarantees + D2 stager invariants.)
- INV-M1GAP-02: `STRICT` is reachable only through defaults or explicit selection; no configuration path silently downgrades a composition to `POC_UNLICENSED`. (Derived from S6 composition constructors 53/75 + S1 line 40–41.)
- INV-M1GAP-03: Merge output bar count = pre-fill bars + accepted rows; accepted rows ⊆ declared-window minutes − evidence minutes − existing minutes. (Paraphrase of S6 merge; test-verifiable.)

### 7.3 Relationship to the approved baseline (material — OD-1 ratified 2026-12-24)

The baseline says: `TP-M1-R28` comparison SHALL report differences "without merging data" (S2:415); the addendum says "Do not merge vendor records silently… comparisons occur in separate snapshots" (S3:11); task 1.7 exposes no Databento surface (S4:230). The maintainer **accepted this interpretation on 2026-12-24 (OD-1 ratified)**: gap-fill is a distinct POC workflow producing a **separate, newly identified dataset** with explicit dual provenance, stopping at staged, claiming no certification — therefore it neither rewrites the R28 comparison obligation nor merges into any certified generation, and it is not "silent" (BR-M1GAP-02/03/09). No baseline amendment or recind is required. OD-4 (whether the filled mixed-source dataset may feed TP-M1.5) was separately decided 2026-12-24: ratified — it may feed the baseline run. Nothing in this specification relaxes R28, D01, or REQ-M1ACQ-006.

**REQ-M1GAP-017 (Confirmed — OD-1 resolved 2026-12-24):** WHERE a filled dataset is referenced in milestone evidence, reports, or planning documents, the Trading Platform SHALL present it strictly as a separate POC artifact carrying full dual provenance, and SHALL NOT cite it as satisfying the `TP-M1-R28` comparison obligation, as certified data, as an attestation source, or as G2-eligible. The 2026-12-24 OD-1 resolution accepts the §7.3 interpretation, which preserves this separate-artifact, no-certification presentation; G2 eligibility now awaits the executed licensed run alone — OD-4 was ratified 2026-12-24 (see the decision register); the presentation obligations above stand regardless.

## 8. Domain and interface contracts

Logical contracts as implemented (S6); names recorded for traceability, not mandated for alternatives.

### 8.1 Verified snapshot layout (input)

```
<snapshot-directory>/
  metadata.json     # top-level provider/dataset/schema, raw_symbol, role, confirmed_instrument_id;
                    # bars_csv: {file: "bars.csv", sha256: <hex>, row_count: <positive int>};
                    # files: {relative-path: sha256-hex} map — required, non-empty, traversal-safe
  bars.csv          # header + exactly row_count data rows; fixed field order per row: window,
                    # instrument_id, ts_event_ns (epoch nanoseconds), UTC ISO-8601 timestamp column
                    # (must equal ts_event_ns exactly), open/high/low/close as 1e-9-scaled integers,
                    # volume (nonnegative); minutes whole-aligned, no repeated minute
  raw/…             # raw capture files at paths matching the files map
```

Verification obligations: provider/dataset/schema equal `databento`/`GLBX.MDP3`/`ohlcv-1m`; the `bars_csv` declaration is structurally valid and its SHA-256 matches recomputation; `row_count` equals the parsed row count; every declared raw-file digest matches recomputation; each row's `instrument_id` equals the metadata `confirmed_instrument_id`; the two timestamp representations agree; volume ≥ 0. Stable reject reasons for every defect are catalogued in §2.3 (EX-M1GAP-02/08). Identity example observed in the ecosystem: MNQZ6 ↔ instrument id 42005282 (S1 step 2); the binding check in code is metadata↔row agreement plus symbol↔candidate uniqueness, not a hard-coded id.

### 8.2 Parsed row → bar mapping

`Row(window, instrumentId, minute:Instant, open/high/low/close:BigDecimal, volume:long)` maps to `MinuteBar(contractId from the uniquely matched plan candidate, timeframe=MINUTE_1, source="databento", …)` with prices de-scaled at 1e-9. Minute keys are UTC instants aligned to whole minutes.

### 8.3 Dataset-level lineage record (`GapFill`)

Fields: `usage` (= `POC_UNLICENSED_GAP_FILL`), `provider`, `dataset`, `schema`, `symbol`, `instrumentId`, `snapshotMetadataSha256`, `barsCsvSha256`, `barsCsvRowCount`, `rawFileSha256` (map), `coveredRanges` (list of half-open minute-aligned UTC `CoveredRange(start,end)`, `start < end`, both minute-aligned, nano-zero — enforced by the record), `filledBarCount`, `originalRole` (verbatim snapshot role), `rightsLabel` (= `POC_UNLICENSED_NOT_MASSIVE_LICENSED_CERTIFIED_OR_G2`). Attached to `MarketDataMetadata` as an additional component with a compatibility copy method so seven-argument callers are unchanged; absent ⇒ legacy artifact shapes and digests unchanged.

### 8.4 Policy and request surface

`TpM1AcquisitionPolicy { STRICT, POC_UNLICENSED }` supplied by host composition (compatibility constructors default `STRICT`). `TpM1Acquisition.Request` gains an optional gap-fill snapshot directory (nullable ⇒ current behavior). Under `POC_UNLICENSED`, governance collaborators (incl. purge evidence) may be null; the acquisition runner receives the snapshot directory only in POC mode (strict pass-through yields null).

### 8.5 Error catalog

See §2.3 EX table: categories used are `MD_RESPONSE_INVALID` (merge/validation failures via the stable `invalid(...)` helper), `MD_ARCHIVE_INVALID` (existing-evidence divergence), and inherited `MD_COVERAGE_UNRESOLVED`/`QUALITY_BLOCKED` (coverage). Messages are stable strings suitable for evidence diffing; none carries credential material or prices.

### 8.6 Time and units

UTC instants throughout; nanosecond-precision source timestamps; minute-truncated grid logic; half-open covered ranges; calendar bounds from the pinned schedule (America/New_York product sessions rendered per the replay/time ADR).

## 9. Acceptance scenarios

*ID convention for table cells: `REQ-x`/`AC-x`/`BR-x`/`EX-x`/`AF-x`/`INV-x` abbreviate `REQ-M1GAP-x`, `AC-M1GAP-x`, `BR-M1GAP-x`, `EX-M1GAP-x`, `AF-M1GAP-x`, `INV-M1GAP-x`; `SEQ-xx` abbreviates `SEQ-M1GAP-xx`.*

| AC ID | Requirement refs | Given / When / Then | Method |
|---|---|---|---|
| AC-M1GAP-001 | 004, 007, 008, 009 | Given a verified snapshot fixture and bars missing only scheduled-open minutes, when the runner merges, then only those minutes fill, each with source `databento`, and lineage records hashes/counts/ranges. (Mirrors WIP test `readsVerifiedSnapshotAndFillsOnlyMissingScheduledOpenMinutes`, S6 Test:43.) | Unit test |
| AC-M1GAP-002 | 003, 010, 011, 012 | Given the full acquisition path with a gap-fill directory under POC policy, when collection runs, then merge happens after quality-report write and before canonicalization/staging, and lineage survives into canonical manifest + staged frozen metadata. (Mirrors `runnerMergesGapFillBeforeCanonicalizationAndStaging`, S6 Test:87.) | Integration test (Testcontainers) |
| AC-M1GAP-003 | 007, 008, EX-04…08 | Given fixtures with a duplicate minute, an out-of-window row, a closure/evidence-minute row, negative volume, and a corrupted hash, when merge/read runs, then each is rejected with its stable reason and nothing is written. (Mirrors `rejectsCollisionsClosuresNegativeVolumeAndHashMismatch`, S6 Test:122.) | Unit test |
| AC-M1GAP-004 | 001, 002, EX-10 | Given `STRICT` policy (default composition), when a request carries a gap-fill directory, then the platform rejects before fetch and no root/artifact is created. | Unit + integration test (exists — strictPolicyRejectsGapFillSnapshotBeforeSideEffects; §11 verified 2026-12-24) |
| AC-M1GAP-005 | 006, AF-03 | Given a target `gap-fill/snapshot/` already holding byte-identical evidence, when the run repeats, then it succeeds; given differing bytes, then `MD_ARCHIVE_INVALID`. | Unit test |
| AC-M1GAP-006 | 012, AF-02 | Given a snapshot covering fewer than all unresolved minutes, when the run completes fetch+fill, then `MD_COVERAGE_UNRESOLVED` blocks canonicalization and nothing stages. | Integration test |
| AC-M1GAP-007 | 013, INV-02 | Given POC policy with null governance collaborators, when the run executes, then credentials/calendar/bounds/deadline/completeness/coverage/no-secret checks still fire (each negatively tested), and given STRICT, all governance gates fire. | Unit test |
| AC-M1GAP-008 | 014, BR-08 | Given the executed run (S9), when comparing roots, then the task 2.2 root is unchanged and the fill root carries checkpoint `COMPLETE`, canonical+manifest, snapshot copy, and pre-fill quality report. Observed 2026-12-23: November canonical file = 28,515 rows (28,335 massive + 180 databento); checkpoint `COMPLETE`; role preserved verbatim. | Demonstration / inspection (sanitized, counts only) |
| AC-M1GAP-009 | 015 | Given a successfully staged fill generation, when inspecting publication state, then no PUBLISHED generation exists for the filled dataset id and `dataset_current` is unchanged. | Inspection (DB read-only) — **status: not yet independently re-verified** (§11) |
| AC-M1GAP-010 | 016, S7 | Given any run or harness log, when scanned, then no `DATABENTO_API_KEY` value, no Basic-auth header, and no licensed price/payload appear. | Inspection / grep of persisted evidence |
| AC-M1GAP-011 | 010 (absence), BR-03 | Given a run **without** gap-fill (legacy path), when artifacts are produced, then metadata digest/manifest shapes are byte-identical to pre-change behavior (compatibility constructors + absent-lineage branch). | Regression test |
| AC-M1GAP-012 | 005, BR-09 | Given snapshot metadata whose role says `independent_comparison_snapshot_not_fill_or_repair`, when lineage is built, then `originalRole` equals that string verbatim and usage/rights labels carry the fill disclosure. | Unit test |
| AC-M1GAP-013 | 017 | Given milestone evidence or planning documents referencing a filled dataset, when reviewed, then the dataset appears only as a separate POC artifact with full dual provenance and is never cited as satisfying R28 comparison, certification, attestation, or G2 eligibility (OD-1 ratified 2026-12-24 accepting §7.3; the presentation obligation stands). | Inspection (document review) |

## 10. Traceability & verification matrix

| Req ID | Source / provenance | Flow / EX | Diagram | AC IDs | Verification method |
|---|---|---|---|---|---|
| REQ-M1GAP-001 | S6 Composition:30,53,75; S1 line 32–33,40–41 — Confirmed-as-implemented | BF-1 | SEQ-002 | 004, 007 | Unit test (composition defaults); inspection |
| REQ-M1GAP-002 | S6 Host:85, TpM1Acquisition:163 — Confirmed-as-implemented | BF-2, EX-10 | SEQ-001/002 | 004 | Unit + integration test (exists — strictPolicyRejectsGapFillSnapshotBeforeSideEffects; §11 verified 2026-12-24) |
| REQ-M1GAP-003 | S6 Runner:112–114; S1 step 3 — Confirmed-as-implemented | BF-6/7 | SEQ-001 | 002 | Integration test (exists, S6 Test:87) |
| REQ-M1GAP-004 | S6 Snapshot:92–146 — Confirmed-as-implemented | BF-7, EX-01/02/08 | SEQ-001 | 001, 003 | Unit test (exists, S6 Test:43,122) |
| REQ-M1GAP-005 | S6 Snapshot role passthrough:93,145; BR-09; S8 — Confirmed | BF-7 | N/A (data preservation, no interaction) | 012 | Unit test (exists — gapFillLineageRoundTripsAndTamperingIsRejected; §11 verified 2026-12-24) |
| REQ-M1GAP-006 | S6 Snapshot copyTo/writeOnce:51–69 — Confirmed | BF-8, AF-03, EX-03 | SEQ-001 | 005 | Unit test (exists — copyToIsWriteOnceAndRejectsDifferingEvidence, landed 2026-12-24; §11 verified) |
| REQ-M1GAP-007 | S6 GapFill merge:50–88 — Confirmed | BF-9, EX-04…07 | SEQ-001 | 001, 003 | Unit test (exists) |
| REQ-M1GAP-008 | S6 BarsCsv toBar:61, volume:125; S1 line 28 — Confirmed | BF-9, AF-01 | N/A | 001, 003 | Unit test (exists) |
| REQ-M1GAP-009 | S6 GapFill record + constants:28–30, lineage:93–133 — Confirmed | BF-10 | N/A | 001, 012 | Unit test (exists — AC-001 lineage asserts + dedicated gapFillLineageRoundTripsAndTamperingIsRejected for 012; §11 verified) |
| REQ-M1GAP-010 | S6 CanonicalM1 (24 refs); S1 step 1 — Confirmed-as-implemented | BF-11 | N/A | 002, 011 | Integration + regression test (exists — AC-002 runner test + absentLineageKeepsCanonicalArtifactsUnchanged for 011, landed 2026-12-24; §11 verified) |
| REQ-M1GAP-011 | S6 Stager (2 refs); S1 step 1 — Confirmed-as-implemented | BF-11 | SEQ-001 | 002 | Integration test (exists) |
| REQ-M1GAP-012 | Master §4.3 (S2:173); S6 Runner gate; S5 precedent — Confirmed | BF-12, AF-02, EX-09 | SEQ-001 | 002, 006 | Integration test (exists — AC-002 runner test + partialSnapshotCoverageBlocksCanonicalizationAndStaging for 006, landed 2026-12-24; §11 verified) |
| REQ-M1GAP-013 | S1 lines 34–37; S6 Host:73–74,181 — **Confirmed** (governance skip; OD-3 ratified 2026-12-24) | BF-3 | SEQ-002 | 007 | Unit test (exists — pocPolicySkipsGovernanceAndAllowsNullCollaboratorsAndPurge; §11 verified) + maintainer approval record (OD-3 ratified 2026-12-24) |
| REQ-M1GAP-014 | S1 lines 12–15; S9 roots — Confirmed (observed) | BF-4 | N/A | 008 | Demonstration/inspection |
| REQ-M1GAP-015 | S1 line 19 ("Stop at staged") — Confirmed-as-designed | BF-13 | SEQ-001 | 009 | Inspection (DB read-only; re-verify — §11) |
| REQ-M1GAP-016 | S7 credential handling; S1 line 37; repo sanitization rules — Confirmed | BF-14 | N/A | 010 | Inspection/grep |
| REQ-M1GAP-017 | S2 R28/T29/E09; S3:11 — **Confirmed interpretation** (OD-1 ratified 2026-12-24) | §7.3 | N/A — documentation/evidence obligation; no runtime interaction | 013 | Maintainer interpretation record (OD-1); document inspection |

Baseline cross-reference (OD-1 ratified 2026-12-24, accepting §7.3): `TP-M1-R28`/T29/E09 — comparison reporting stays non-merging and **unchanged**; gap-fill is a separate workflow per §7.3. `TP-M1-D01` — unchanged; Databento rights documentation now recorded ([docs/databento-rights.md](../../docs/databento-rights.md), OD-2 ratified 2026-12-24). Line 580 SKIPPED rule — unchanged; it governs the comparison report, not gap-fill. Addendum "no silent merge" — satisfied by BR-M1GAP-02/03/09 (explicit, hashed, verbatim-role lineage). `REQ-M1ACQ-006`/S4 — unchanged: no production composition surface is added; the seam is host-supplied and harness-only (OD-3 ratified 2026-12-24 approving the bounded skip; OD-5 ratified 2026-12-24).

## 11. Quality gate

Checks performed while drafting (2026-12-23) and in the operator-ordered verification pass (2026-12-24), reported honestly:

| Check | Result |
|---|---|
| Structure: six-section use case core + supplemental sections present | PASS |
| Unique IDs; no reuse of retired identifiers; no orphan requirement refs in §10 | PASS (self-audit; re-verified in the post-draft verification pass required by the operator) |
| Every normative REQ has provenance, EARS pattern, and a verification method | PASS — at draft time REQ-M1GAP-013/017 were labeled Proposed and gated on OD-3/OD-1; both ODs were ratified 2026-12-24, so both requirements are now binding |
| Actor actions kept in flows, not disguised as system obligations | PASS |
| Exception flows specify category, stable reason, and minimum guarantees | PASS (§2.3) |
| Diagrams agree with textual flows | PASS (structural agreement reviewed); Mermaid **rendering** NOT VERIFIED (no renderer run) |
| Code citations resolve to claimed content | PASS — operator-ordered verification pass completed 2026-12-24; §10 now cites the landed tests per AC |
| Full `./mvnw -B verify` | PASS — green full-reactor run 2026-12-24 on the OD-2 wave (OD-5 landing precondition satisfied; verification pass complete) |
| Staging actually occurred for the S9 run (DB generation state) | NOT VERIFIED in this pass — checkpoint `COMPLETE` and canonical artifacts observed; DB inspection deferred to AC-M1GAP-009 re-verification |
| Harness stdout / run console evidence | NOT PRESERVED in-repo — AC-M1GAP-008 relies on artifact inspection, counts only, sanitized |
| Tests AC-004/005/006/007/011/012 dedicated coverage | PASS — all six dedicated tests exist: AC-004 strictPolicyRejectsGapFillSnapshotBeforeSideEffects, AC-005 copyToIsWriteOnceAndRejectsDifferingEvidence, AC-006 partialSnapshotCoverageBlocksCanonicalizationAndStaging, AC-007 pocPolicySkipsGovernanceAndAllowsNullCollaboratorsAndPurge, AC-011 absentLineageKeepsCanonicalArtifactsUnchanged, AC-012 gapFillLineageRoundTripsAndTamperingIsRejected (005/006/011 landed 2026-12-24 with the OD-2 wave) |

Decision register (ratification status as of 2026-12-24; open decisions block approval, none block reading):

- **OD-1 (material):** Accept §7.3's interpretation that gap-fill does not violate `TP-M1-R28`/addendum/"no silent merge" (separate dataset, explicit lineage, stop-at-staged, no claims) — or require a baseline amendment and/or recind the capability. Owner: maintainer. **RATIFIED 2026-12-24** — the maintainer accepted §7.3's interpretation; no baseline amendment or recind is required. REQ-M1GAP-017 is confirmed.
- **OD-2:** Databento rights: no written Databento-specific authorization/storage/retention record existed (G1 covers Massive only; S10). Approve documenting Databento terms for this POC snapshot, or restrict usage accordingly. Interim control in force: `POC_UNLICENSED` labels + gitignored storage. **RATIFIED 2026-12-24** — the maintainer approved documenting Databento terms for this POC snapshot; the written record is [docs/databento-rights.md](../../docs/databento-rights.md) (verified `GLBX.MDP3` entitlement 2026-12-20 + maintainer approval + operator direction). Per operator direction, licensing/acquisition terms for this POC are assumed approved. This does **not** extend G1 and does **not** confer G2 eligibility by itself (OD-4 was ratified 2026-12-24; the G2 flip still requires the executed licensed run).
- **OD-3:** Approve the `POC_UNLICENSED` seam's governed-by-design skipping of origin/scope/entitlement/purge/revocation checks, bounded to the throwaway harness and tests, with `STRICT` immutable as default (INV-M1GAP-02) — or replace it with an explicit, audited waiver mechanism. **RATIFIED 2026-12-24** — the maintainer approved the bounded `POC_UNLICENSED` seam (throwaway harness + tests only; `STRICT` stays the immutable default per INV-M1GAP-02); no audited waiver mechanism is required. REQ-M1GAP-013 is confirmed.
- **OD-4:** Eligibility: may the filled mixed-source dataset feed the TP-M1.5 November baseline run (and TP-M1.2 task 2.6/2.7 reasoning), given it makes no G2 claim? Relates to the 2.4–2.6 plan's Nov 11–12 disposition options. Owner: maintainer, before 5.x. **RATIFIED 2026-12-24** — the maintainer ruled "yes it is acceptable": the filled mixed-source dataset may feed the TP-M1.5 November baseline run (and the task 2.6/2.7 reasoning); no conditions were attached. Together with OD-1 this satisfies the `BR-M1LCG-04` ratification precondition, so the remaining path to G2 is the executed operator-gated licensed run with every criterion holding. The filled dataset itself still claims no certification, attestation, or G2 eligibility (`BR-M1GAP-07` unchanged).
- **OD-5:** Commit/merge authorization for the WIP (plan line 44 forbids it without separate authorization), contingent on a green full verify and the missing dedicated tests landing first. **RATIFIED 2026-12-24** — the maintainer landed the capability themselves (`c076620`, `main`, 2026-12-23) and confirmed the landing authorization. Record correction (2026-12-24 verification pass): three of the six planned dedicated tests (AC-004/007/012) landed with `c076620`; the remaining three (AC-005/006/011) landed 2026-12-24 with the OD-2 wave. Per-AC mapping is now complete (§10/§11). The WIP landing is complete.
- **OD-6:** Phase E timing (future governance removal) — deferred by design; needs its own request.

This draft makes no stakeholder-approval claim. Structural validity is not semantic proof.