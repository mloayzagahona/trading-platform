# TP-M1 G2 — Orphan STAGED Dataset Purge Plan

| Attribute | Value |
|---|---|
| Date | 2026-12-25 |
| Scope | Cleanup of the five orphan STAGED generations from the failed G2 attempts, per [docs/market-data-retention.md](../../docs/market-data-retention.md) |
| Basis | Retention drill rules (suspend → inventory → remove → evidence); [G2 certified-snapshot evidence](2026-12-25-tp-m1-g2-certified-snapshot-evidence.md) §7 follow-up 1 |
| Status | **EXECUTED 2026-12-25** under operator authorization ("Execute 1–5 + row erasure"); per-orphan evidence, verification, and the two recorded deviations: [purge evidence](2026-12-25-tp-m1-g2-orphan-purge-evidence.md) |

## 1. Scope

**In scope** — five orphan STAGED generations and their on-disk trees:

| Orphan dataset | Acquisition root (ARCHIVE/DERIVED) | Pacing dir (CACHE) |
|---|---|---|
| `d381a9ae-936e-49cc-a8c7-db3ad33c3707` | `mnqz6-m1-g2-certified-2026-12-25` | `massive-g2-20261225` |
| `31d00106-3632-4c0d-9c6d-5b7bfffc78e6` | `mnqz6-m1-g2-certified-2026-12-25b` | `massive-g2-20261225b` |
| `0e68035f-9546-4275-941b-72674560b4a0` | `mnqz6-m1-g2-certified-2026-12-25c` | `massive-g2-20261225c` |
| `e7242756-148f-4ae3-8b25-a8ed580f1782` | `mnqz6-m1-g2-certified-2026-12-25d` | `massive-g2-20261225d` |
| `c6ce5943-e880-45d3-b4b7-9afc19ee1667` | `mnqz6-m1-g2-certified-2026-12-25e` | `massive-g2-20261225e` |

Orphan UUIDs recovered from the acquisition roots' `quality/<planId>/<datasetId>/` trees; Phase 1 reconciles them against `dataset_generation` (the session record also listed a `53bd0d2b…` prefix with no matching on-disk tree — if a sixth STAGED row exists, it joins scope).

**Out of scope:**

- **Published dataset `21662925-dca5-4ce8-b615-ae94bebad7b4`** with root `...-2026-12-25f` and pacing `massive-g2-20261225f` — the G2 record; never purged, verified intact before and after.
- **Gap-fill fixture** `mnqz6-m1-2026-10-30_2026-11-databento-fill` — shared source capture with authorized remaining references (published lineage attests to it; future re-runs need it): **BINDING_EXCEPTION**, stays in place.
- **Task 2.2 root** `mnqz6-m1-2026-10-30_2026-11` (+ pacing `massive`) — licensed raw copies, nothing staged (`QUALITY_BLOCKED` on 2026-12-22); separate operator decision, flagged here for the retention tracker, not included in this plan.
- **Physical deletion from WAL, backups, and restore paths** — requires separate operator and provider approval per the retention doc; on this disposable local volume, physical erasure happens at the documented volume reset (`data/timescaledb` removal), which also erases the published dataset and is therefore not a purge tool here.
- `data/licensed/rights-manifest.yaml` — retired ceremony artifact, not dataset data; retention-tracker item only.

## 2. Mechanism and role split

Operational roles have no direct SELECT/DELETE on base tables (grant design; even `dataset_generation` SELECT is writer-denied). The purge therefore uses:

- **migrator (owner)** — read-only reconciliation in Phase 1; optional row erasure in Phase 4 (operator's choice).
- **writer** — `revoke_access`, `m1_quarantine` via the controlled-interface wrappers.
- **operator shell** — filesystem deletion of the gitignored licensed trees.

`DatasetPurgeCommand` is library-only (not CLI-wired); a throwaway harness for five disposable orphans would be disproportionate. The operator-driven sequence below follows the retention doc's evidence rules: every tracked kind covered, failures recorded as categories only (never paths or values), missing kinds block readiness.

## 3. Phase 1 — Reconciliation and integrity precheck (read-only)

1. As migrator: `SELECT dataset_id, state FROM market_data.dataset_generation` — confirm exactly the five STAGED rows above plus `21662925…` PUBLISHED; resolve the `53bd0d2b` discrepancy; expand scope if another STAGED row exists.
2. As writer: published-dataset integrity baseline — `m1_state`=PUBLISHED, `publication_status('tp-m1', …)` current pointer, `m1_evidence` row_count=29,895. Phase 5 re-verifies this exact baseline.
3. Confirm no active reader sessions concern any orphan (published-only reads make STAGED rows unreadable regardless).

## 4. Phase 2 — Suspend each orphan (drill pattern: suspend before inventory or removal)

For each orphan:

1. `SELECT market_data.revoke_access(<id>, now())` (writer) — revocation tombstone, permanent, keyed by dataset ID without a generation foreign key; purge cannot erase the denial record or revive access.
2. Verify `market_data.dataset_suspended(<id>)` = `true`.
3. If `revoke_access` rejects a never-published dataset, record the rejection as a known state: STAGED generations were never readable (published-only reads), so the tombstone is belt-and-braces. Not a failure.

Reader suspension is global (shared-role drain). STAGED datasets hold no readable sessions, so the drain is expected to be a no-op; if role-level login disable occurs, Phase 5 restores it only after every affected path is blocked.

## 5. Phase 3 — Inventory (six kinds per orphan; opaque location IDs; no paths, URLs, or data values in IDs)

| Kind | Opaque location ID | Contents |
|---|---|---|
| DATABASE | `orphan-<n>-db` | `dataset_generation` row + `candle_1m` staged rows (row counts from the run records) |
| AGGREGATE | `orphan-<n>-agg` | aggregate/roll preparation rows where present — attempt 5 (`c6ce5943…`) reached parity so its aggregates were prepared; earlier orphans failed before or during generation — inspect as migrator |
| ARCHIVE | `orphan-<n>-arc` | acquisition root: `artifacts`, canonical manifest, `raw/`, `raw-meta/`, `collections/`, `attempts/`, `checkpoints/`, `collection.lock`, `gap-fill/snapshot` evidence copies |
| CACHE | `orphan-<n>-cache` | pacing directory (~8 KB each) |
| DERIVED | `orphan-<n>-der` | quality tree (`data-quality.json`, `coverage-map.json`) — inside the root, listed separately for coverage |
| RECOVERY | `orphan-<n>-rec` | expected **ABSENT** — no recovery copies of orphans exist; record as absent-with-reason, not REMOVED; WAL/backup physical deletion is out of scope |

Gap-fill evidence copies inside orphan roots are removable with the root: their only remaining authorized references would be the orphan datasets themselves. The shared fixture is the BINDING_EXCEPTION (section 1).

## 6. Phase 4 — Removal

DB (writer):

1. `SELECT market_data.m1_quarantine(<id>)` — transitions `dataset_generation` STAGED→QUARANTINED (advisory-locked, single statement; a missing row is inserted as QUARANTINED). The writer holds no DELETE grant on the staging relations by design, so the staged rows become inert — QUARANTINED state + revocation tombstone + published-only reads — rather than being deleted.
2. **Optional immediate erasure** (migrator DELETE of the orphan rows in `candle_1m` and the aggregate/roll relations): only on explicit operator preference for erasure-now instead of erasure-at-volume-reset. Record as executed or deferred; a deferred choice keeps the rows inert, not deleted.

Filesystem (operator shell, gitignored licensed space):

3. Remove the five orphan acquisition roots and the five pacing directories (`rm -rf` under `data/licensed/acquisition/` and `data/licensed/pacing/`).

Evidence: per orphan and per kind, a LocationResult — REMOVED, BINDING_EXCEPTION (with reason), or FAILED (category only). Failed removals and empty inventories never count as a complete purge.

## 7. Phase 5 — Verification and recording

1. `m1_state(<orphan>)` = QUARANTINED (or rows erased); `dataset_suspended(<id>)` = `true`.
2. Published-dataset re-check identical to the Phase 1 baseline: pointer, PUBLISHED state, row_count 29,895, digests unchanged.
3. Reader sessions drained; `restore_reader_access` only if role login was disabled and every affected path is blocked.
4. Record sanitized purge evidence in `docs/plans/2026-12-25-tp-m1-g2-orphan-purge-evidence.md` (committed): per-orphan evidence table, failure categories, reconciliation outcome, authorization text.

## 8. Known limitations (recorded, not hidden)

- QUARANTINED state + tombstone is not physical row deletion, and deleting SQL rows does not prove physical deletion (WAL/backups). Full physical erasure on this volume is the documented disposable reset, which is not a purge tool while the published dataset must survive.
- The retention doc's synthetic drill (`DatasetPurgeCommandTest`) is a repository test, not an authorization to use licensed data. This plan is operator-driven cleanup of failed-attempt artifacts under the same evidence rules.
- The `53bd0d2b` discrepancy is resolved in Phase 1; scope expands automatically if a sixth STAGED row exists.

## 9. Authorization

Phases 2–4 are destructive and irreversible (permanent tombstones; filesystem deletion). They execute only on separate explicit operator authorization recorded in the evidence file. Phase 1 (read-only) may run under the same authorization as the evidence curation.

## 10. Execution note (2026-12-25)

Executed under the operator authorization above. Two deviations from the plan as drafted, both recorded in the [evidence file](2026-12-25-tp-m1-g2-orphan-purge-evidence.md):

1. **Scope grew to six orphans** — Phase 1 reconciliation found `53bd0d2b-b4a6-4417-8102-a71cad1378a1` (the session-record discrepancy) as a real sixth STAGED orphan of the crashed 15:08 attempt; its acquisition root was already gone (DB-only orphan). Conversely, `d381a9ae…` turned out to have no DB rows at all (canonicalized only). The plan's scope rule applied automatically.
2. **Quarantine precedes revoke** — the V007 `m1_quarantine` wrapper asserts active access (`snapshot_assert_active` raises `access_suspended`/MD006 on revoked datasets), so the plan's suspend-then-quarantine order is impossible. Executed order: quarantine → revoke → erasure → filesystem removal; every removal still happened after the tombstone existed, preserving the retention doc's suspend-before-removal pattern. Quarantine is a state transition, not a removal.

Row erasure (the optional Phase 4 step 2) was approved and executed as migrator across all ten dataset-scoped relations. The filesystem guard aborted the first run on a path-construction error before any deletion, proving the guard fails safe.