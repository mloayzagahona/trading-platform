# TP-M1 G2 — Orphan STAGED Dataset Purge Evidence

| Attribute | Value |
|---|---|
| Date | 2026-12-25 |
| Scope | Purge of the orphan STAGED generations from the failed G2 attempts, per [docs/market-data-retention.md](../../docs/market-data-retention.md) and the [purge plan](2026-12-25-tp-m1-g2-orphan-purge-plan.md) |
| Authorization | Operator (LivingLaVidaJava) approved "Execute 1–5 + row erasure" 2026-12-25; destructive phases executed under that authorization |
| Status | **EXECUTED and verified** — six orphans purged; published dataset `21662925-dca5-4ce8-b615-ae94bebad7b4` verified unchanged |

## 1. Scope as executed (six orphans)

Phase 1 reconciliation (`dataset_generation` as migrator) found **six** non-published generations, not five: the five plan orphans plus `53bd0d2b-b4a6-4417-8102-a71cad1378a1` — the session-record discrepancy resolved as a real sixth orphan (the crashed 15:08 driver attempt staged it; its acquisition root was in ephemeral space and was already gone). The plan's scope rule ("a sixth STAGED row joins scope") applied.

| # | Orphan dataset | Pre-purge DB state | On-disk root |
|---|---|---|---|
| 1 | `d381a9ae-936e-49cc-a8c7-db3ad33c3707` | **none** (canonicalized only — quality tree existed, no generation row, no candle rows) | present |
| 2 | `31d00106-3632-4c0d-9c6d-5b7bfffc78e6` | STAGED, 29,895 candle rows | present |
| 3 | `0e68035f-9546-4275-941b-72674560b4a0` | STAGED, 29,895 candle rows | present |
| 4 | `53bd0d2b-b4a6-4417-8102-a71cad1378a1` | STAGED, 29,895 candle rows | **absent** (root lost — crashed attempt's ephemeral root cleaned before purge) |
| 5 | `e7242756-148f-4ae3-8b25-a8ed580f1782` | STAGED, 29,895 candle rows | present |
| 6 | `c6ce5943-e880-45d3-b4b7-9afc19ee1667` | STAGED, 29,895 candle rows + aggregates prepared | present |

## 2. Ordering deviation (forced by SQL semantics, recorded)

The plan ordered suspend (Phase 2) before quarantine (Phase 4). Execution discovered that the V007 `m1_quarantine` wrapper calls `snapshot_assert_active`, which raises `access_suspended` (MD006) for revoked datasets — quarantine-after-revoke is impossible. **Executed order: quarantine → revoke → row erasure → filesystem removal.** The retention doc's "suspend before removal" pattern holds: every removal (rows and files) happened after the revocation tombstone existed; quarantine is a state transition, not a removal. Consequence observed: `m1_state`/`m1_evidence` assert active and reject revoked datasets (six `access_suspended` errors during verification probes) — by design; post-revoke verification uses `dataset_suspended` and migrator role state reads.

## 3. Per-orphan removal evidence (opaque location IDs; six kinds)

Location IDs per the plan's inventory scheme (`orphan-<n>-<kind>`). Outcomes: REMOVED, ABSENT (with reason), or BINDING_EXCEPTION.

| Orphan | DATABASE | AGGREGATE | ARCHIVE | CACHE | DERIVED | RECOVERY |
|---|---|---|---|---|---|---|
| 1 `d381a9ae…` | generation row QUARANTINED (quarantine INSERT branch — no row existed); no candle rows existed | none | root REMOVED | pacing REMOVED | quality tree REMOVED (with root) | ABSENT |
| 2 `31d00106…` | 29,895 candle rows erased; generation QUARANTINED | none | root REMOVED | pacing REMOVED | quality tree REMOVED | ABSENT |
| 3 `0e68035f…` | 29,895 candle rows erased; generation QUARANTINED | none | root REMOVED | pacing REMOVED | quality tree REMOVED | ABSENT |
| 4 `53bd0d2b…` | 29,895 candle rows erased; generation QUARANTINED | none | **ABSENT** (root lost pre-purge) | **ABSENT** (same) | **ABSENT** (same) | ABSENT |
| 5 `e7242756…` | 29,895 candle rows erased; generation QUARANTINED | none | root REMOVED | pacing REMOVED | quality tree REMOVED | ABSENT |
| 6 `c6ce5943…` | 29,895 candle rows erased; generation QUARANTINED | candle_aggregate 9,654 + aggregate_attestation 1 + roll_attestation 1 + roll_decision 27 + strict_eligibility 9,654 + bucket_membership 257,745 + definition rows erased | root REMOVED | pacing REMOVED | quality tree REMOVED | ABSENT |

Erasure executed as migrator (operator-approved erasure-now), scoped `dataset_id IN (six orphans)` across the ten dataset-scoped relations; derived totals from the Phase 1 baseline: `candle_1m` 149,475 rows; `candle_aggregate` 9,654; `aggregate_attestation` 1; `roll_attestation` 1; `roll_decision` 27; `strict_eligibility` 9,654; `bucket_membership` 257,745; `bucket_definition`/`calendar_definition`/`roll_policy` orphan definition rows (published-only rows remain). RECOVERY is ABSENT for every orphan: no recovery copies exist, and physical deletion from WAL/backups requires separate operator and provider approval (out of scope).

Filesystem removal: five acquisition roots (~12 MB each) and five pacing directories (~8 KB each), each root guarded by a quality-tree UUID check before deletion. The first guarded run **aborted on a path-construction error before any deletion** (guard proven to fail safe); the corrected run removed all five. Licensed space now holds only: the task-2.2 root, the gap-fill fixture (**BINDING_EXCEPTION** — shared source with authorized remaining references), the published root, and the two retained pacing directories.

## 4. Verification (post-purge)

- `dataset_suspended` = `true` for all six orphans; `dataset_generation`: 6 QUARANTINED + 1 PUBLISHED; `access_revocation` tombstones = 6 (published: 0 — revocation is permanent and purge did not erase any denial record).
- Published baseline re-check, identical to pre-purge: `m1_state`=PUBLISHED; `m1_evidence` row_count=29,895; reader `current_snapshot_id('tp-m1')`=`21662925…`; `candle_1m`=29,895 rows, single dataset; aggregate/roll relations published-only counts.
- Reader-session drain: no-op by construction — STAGED/QUARANTINED datasets were never readable (published-only reads); no role-level login disable occurred; `restore_reader_access` not needed.
- Known limitation (recorded, not hidden): the QUARANTINED generation rows and revocation tombstones remain as inert state records carrying no data values. Physical erasure of those rows on this disposable volume is the documented volume reset — which also erases the published dataset and is therefore not a purge tool while the G2 record must survive. Deleting SQL rows does not prove physical deletion (WAL/backups out of scope).

## 5. Sanitization

Inventory used opaque location IDs only; no filesystem paths, URLs, or data values appear in this record beyond dataset UUIDs (identifiers, not data). Credentials were never printed. Counts, states, and digests only.

## 6. Disposition

- G2 certified-snapshot evidence §7 follow-up 1 (orphan purge) — **closed**.
- Remaining retention-tracker items (operator decisions, not executed here): the task-2.2 acquisition root and `data/licensed/rights-manifest.yaml` (retired-ceremony artifact).
- STRICT-path exercise — future item per the G2 ruling; not a purge concern.