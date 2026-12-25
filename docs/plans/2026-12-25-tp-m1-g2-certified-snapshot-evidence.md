# TP-M1 G2 — Certified Snapshot Evidence

| Attribute | Value |
|---|---|
| Date | 2026-12-25 |
| Milestone / gate | TP-M1.2 / **G2 — Certified snapshot** |
| Branch / commit | `main` — run head `be816d0` (`fix(tp-m1): reattach gap-fill lineage in metadata reconstruction`); this evidence record follows |
| Specification | Master M1 spec §10.1 (:574, G2 criteria); [SPEC-M1-LCG-001](../../specifications/Platform/TradingPlatform-M1-Licensed-Certified-Generation-UML-EARS-Specification-v0.1.md) Part 2, REQ-M1LCG-011 |
| Plan | [2026-12-21 TP-M1 plan](2026-12-21-tp-m1-historical-backtesting-plan.md) :48 (G2 row) |
| Status | **G2 PASS** — flipped 2026-12-25 by maintainer ruling; every G2 criterion holds on the licensed certified generation `21662925-dca5-4ce8-b615-ae94bebad7b4`; OD-M1LCG-01 ratified 2026-12-23 |

## 1. Licensed run identity and authorization

- **Run:** `data/licensed/runs/20261225T183314Z-tp-m1-g2` (gitignored operator space), attempt 6 of the 2026-12-25 campaign; harness `LicensedG2Run` exit **0**; driver sanitizer scan clean; `harness.log` SHA-256 `180cbbc7b61168b1c8825ecfca7624911999cc7e3d33ae79946a4caafdba2126`.
- **Authorization:** "approved by LivingLaVidaJava 2026-12-25 under SPEC-M1-LCG-001 Part 2; re-run approved after parity-seam decoder, calendar-root, and lineage-reconstruction fixes" — per-run authorization recorded in the run report and attempt ledger; confirmation satisfied; ledger guard cleared.
- **Git:** `main` @ `be816d0f82e1abe7e4ca1c3aea68f3b81e9b3791`, clean. The driver prepends each module's fresh `target/classes` to the harness classpath, so the run executed the committed fixes (stale `~/.m2` jars shadowed).
- **Fix provenance:** attempts 1–5 surfaced three production defects in the certified path, each fixed with dedicated tests and full `verify` green before the successful attempt: the frozen-payload gapFill decoder (`3721c58`), the aggregate calendar root identity (`dc3ef4a`), and the lineage reconstruction that dropped gap-fill lineage from reconstructed metadata and replayed rows (`be816d0`).
- **Contract/scope:** `MNQZ6`, contract `MNQ|XCME|MNQZ6|2026-12-18`, single-contract scope per REQ-M1ACQ-006.
- **Window:** 2026-10-30..2026-11-30 (21 trading days); bounds `2026-10-29T22:00:00Z`..`2026-11-30T22:00:00Z`; warmup readiness extends to 2026-09-28; `--metadata-as-of 2026-11-30T00:00:00Z`.
- **Rights:** declared label `MASSIVE-TOS-2026-11-24/2026-11-03` — the rights-manifest ceremony was retired by the 2026-12-24 maintainer ruling (S10); runtime enforcement stays in the publication chain.
- **Calendar pin:** SHA-256 `d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860` (`CME-MNQ-2026-12-21`), verified by `CalendarLoader.loadPinned`; the same digest appears on the published frozen metadata's `manifestHashes.schedule`.
- **Gap-fill snapshot:** 180 rows, S8/S9 capture shape verified by the driver preflight (header + row count).
- **Credential:** real `MASSIVE_API_KEY` from the owner-only env file; name-only in every record, never argv, never stdout.

## 2. Outcome and post-run checks

- `CollectionOutcome`: **PUBLISHED**; `publishedDatasetId=21662925-dca5-4ce8-b615-ae94bebad7b4`; `aggregateParityDigest=10f97644ffa7c9732a69aaeee3139c2abfe290427238c59db7e956d3d495b9b7`; canonical digest present; dataset identity plan `plan-6da1037099049b72`, profile `tp-m1`.
- Post-run checks (run report): checkpoint-complete **PASS**; data-quality `RECONCILED` **PASS**; canonical-source-split `{massive: 29715, databento: 180}` **PASS** (databento == 180 expected); coverage-map-present **PASS**.
- Run record: `outcome=success`, git head `be816d0`, authorization text recorded, sanitization attestation clean.

## 3. G2 criteria evaluation (master M1 spec :574 / master plan :48)

| G2 criterion | Licensed-run evidence |
|---|---|
| 0 conflicting/duplicate canonical keys | Canonicalization and publication succeeded; conflicting duplicates block canonicalization with `M1_KEY_CONFLICT` and never reach PUBLISHED (validation matrix proven synthetically in task 2.7); `data-quality.json` status `RECONCILED` |
| 0 invalid OHLC | Fail-closed canonical validation passed on all 29,895 staged rows |
| 0 off-tick bars | Same validation matrix (tick size 0.25) passed |
| 0 unresolved relevant active gaps | `m1_coverage` unknown=0; the coverage gate did not fire (task 2.2 proved it fires as `MD_COVERAGE_UNRESOLVED` when gaps are unresolved); 29,895 observed + 16,185 scheduled-closure = 46,080 expected |
| Exact SQL/Java parity | Parity seam passed; the DB `aggregate_attestation` parity_digest equals the harness Java-side digest exactly; a mismatch (`AGGREGATE_PARITY_INVALID`) blocks publication |
| Atomic publish | One publication committed evidence + pointer + generation state together (`committed_evidence=t`); interrupted stages remain invisible by design |

Preconditions: OD-M1LCG-01 **RATIFIED** 2026-12-23 (route (a), gap-fill-merged mixed-source dataset); the `BR-M1LCG-04` ratification precondition is satisfied (gap-fill OD-1/OD-3/OD-4/OD-5 ratified 2026-12-24). REQ-M1LCG-011: G2 remains PENDING until all G2 criteria hold on the licensed certified generation and OD-M1LCG-01 is ratified — both halves hold.

## 4. Database verification (controlled interface)

Base tables are migrator-owned with no direct operational grants — even `dataset_generation` SELECT is denied to the writer role — so every read below went through the SECURITY DEFINER controlled-interface functions as `market_data_writer` / `market_data_reader` (2026-12-25).

| Function | Result |
|---|---|
| `m1_state(<id>)` | `PUBLISHED` |
| `publication_status('tp-m1', <id>)` | current_dataset_id `21662925…`; candidate_state `PUBLISHED`; committed_evidence `t`; content_digest `0bde761a4ac3997de28e19f9b73d0c6237e6e04f7d361636184e019fbb67ddf7` |
| `current_snapshot_id('tp-m1')` (reader) | `21662925-dca5-4ce8-b615-ae94bebad7b4` — current pointer live |
| `m1_evidence(<id>)` | row_count = attestation_row_count = 29,895; metadata_count = attestation_count = 1; metadata_logical_digest = attestation_logical_digest = `303f77d7251a3fa39a73ef9c85440e2a31bdf57f8a98d1967cf5c9254a2ed9b1` |
| `aggregate_attestation(<id>)` | parity_digest `10f97644ffa7c9732a69aaeee3139c2abfe290427238c59db7e956d3d495b9b7` (exact match with the harness); mapping_digest `8975fd66c9fdfa439b600b6577434874a59520c9deeff476cb44082e80ffb253`; closed_through `2026-11-30T22:00:00Z` |
| `roll_attestation_row(<id>)` | roll attestation present (`c277e60f0ef56669b533e08e4e7a35bcf05662749d464c6d3249a66a443aa040`); mapping_digest `8975fd66…` consistent with the aggregate attestation; policy `tp-m1-roll/v1` |
| `dataset_suspended(<id>)` | `false` |
| `snapshot_metadata(<id>)` (reader) | readable — the published-only read path works; frozen metadata carries the full `gapFill` lineage (usage `POC_UNLICENSED_GAP_FILL`, 180 filled bars, covered ranges 2026-11-11T20:00–22:00Z and 23:00–24:00Z, three raw-file digests) plus `rightsReference=MASSIVE-TOS-2026-11-24/2026-11-03`, `rightsSource=massive` |
| `m1_coverage` (frozen evidence) | six components: unknown=**0**, expected=46,080, observed=29,895, documentedHalt=0, verifiedNoTrade=0, scheduledClosure=16,185 — arithmetic closes |

## 5. Verdict and maintainer ruling

**G2 flips to PASS.** The maintainer (LivingLaVidaJava) ruled 2026-12-25 that this run satisfies the master M1 spec's "licensed run" wording for G2 purposes: it executed under the `POC_UNLICENSED` acquisition policy — forced by current production code, since gap-fill merge is rejected under STRICT — with the real licensed `MASSIVE_API_KEY` credential, the pinned calendar, the declared rights reference, every fail-closed gate (coverage, canonical validation, parity, publication), and per-run operator authorization.

Recorded limitations (the honest-caveat set):

- The `POC_UNLICENSED` policy makes the host skip the in-process origin/revocation/readiness assertions; the STRICT governance path remains unexercised on licensed data. Per the ruling this is a future exercise item, not a G2 gate.
- Purge evidence was CONSTRUCTED (all six kinds REMOVED), not drilled — no gate consumes it under POC policy, and no purge drill ran.
- The rights reference is a declared label only (S10 ruling, 2026-12-24); there is no manifest and no validity-window gate anywhere in publication.
- The Databento-sourced minutes keep their required disclosure label `POC_UNLICENSED_NOT_MASSIVE_LICENSED_CERTIFIED_OR_G2` inside the lineage block. The flip rests on the maintainer ruling plus every criterion holding; it does not re-license the Databento-sourced minutes, and the Massive-sourced minutes carry the licensed source identity.

## 6. Sanitization attestation

Console output redacted; persisted logs scanned for credential values, credential-assignment patterns, and Basic/Bearer auth headers (driver sanitizer: clean). This record contains counts, digests, and statuses only — no prices or bar payloads. Credentials never appeared in argv or stdout at any point in the campaign.

## 7. Follow-ups

1. **Orphan STAGED generations** — purge/quarantine per [docs/market-data-retention.md](../../docs/market-data-retention.md). Five orphans recovered from the acquisition roots' `quality/<planId>/<datasetId>/` trees: `d381a9ae-936e-49cc-a8c7-db3ad33c3707`, `31d00106-3632-4c0d-9c6d-5b7bfffc78e6`, `0e68035f-9546-4275-941b-72674560b4a0`, `e7242756-148f-4ae3-8b25-a8ed580f1782`, `c6ce5943-e880-45d3-b4b7-9afc19ee1667`. The purge pass must reconcile against `dataset_generation` (migrator role) for any STAGED rows not represented here — the session record also listed a `53bd0d2b…` prefix with no matching on-disk quality tree. Destructive operations require separate authorization.
2. **Committed-record decision** — resolved: this file is the committed record of the run and the verdict; the run report, harness log, and acquisition roots stay gitignored under `data/licensed/`.
3. **STRICT-path exercise** — future item: exercise the origin/revocation/readiness assertions on a licensed run when the governance code permits gap-fill under STRICT (or when a non-gap-fill certified run is authorized). Not a G2 gate per the 2026-12-25 ruling.