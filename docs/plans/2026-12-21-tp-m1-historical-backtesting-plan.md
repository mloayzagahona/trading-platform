# TP-M1 Historical Backtesting — Execution Plan

| Attribute | Value |
|---|---|
| Status | **ready** — approved 2026-12-21; **G0 PASS**; **G1 APPROVED** (U1–U4 closed); TP-M1.1 and TP-M1.3 passed synthetic checks; TP-M1.2 tasks 2.1–2.3 implemented with synthetic verification (2.2 licensed acquisition remains `QUALITY_BLOCKED`/`MD_COVERAGE_UNRESOLVED`), 2.4–2.7, licensed warmup certification, and G2 pending; TP-M1.4 tasks 4.1–4.3 implemented with D-R8 review pending; 4.4, TP-M1.5, and TP-M1.6 pending |
| Date | 2026-12-21 |
| Specification | [TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md](../../specifications/Platform/TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) (Proposed, 2026-12-20) |
| Companion analysis | [_bmad-output/m1-trading-business-analysis.md](../../_bmad-output/m1-trading-business-analysis.md) |
| Vendor references | [docs/massive-rest-api.md](../massive-rest-api.md), [docs/databento-rest-api.md](../databento-rest-api.md) |
| Execution mode | BACKTEST_ONLY — no broker, no paper, no live routes (TP-M1-R01) |
| Branch | `feature/tp-m1-plan` from `main` (`ed782c4`; D6 merged 2026-12-21) |

## 1. Objective and non-goals

**Objective.** Demonstrate on licensed MNQZ6 historical data that the POC and Market Data Platform v0.2 operate together through their existing contracts: acquire → normalize → validate → publish → replay → evaluate Restricted TTFM 2027 → simulate → reproducible decision-level evidence.

**Non-goals.** Proof of financial edge (§10.1: edge remains `NOT_ESTABLISHED`); strategy tuning; continuous/roll data; Databento comparison in this milestone (deferred, §4 D-R7); new trading rules; OpenSpec objects (spec §1.2: requirements are SDD-tool-independent).

**Acceptance philosophy.** M1 proves the machine works, not that the strategy works. A zero-trade November is a pre-agreed, non-defect G4/G5 outcome (D-R6).

## 2. Decision register (settled in grilling session, 2026-12-21)

| ID | Decision | Detail |
|---|---|---|
| D-R1 | Scope | Whole milestone TP-M1.0 → TP-M1.6 in this plan; TP-M1.0 immediately executable; TP-M1.1+ gated on rights + D6 merge |
| D-R2 | Format/location | This document; own format, not the superpowers plan template |
| D-R3 | Fixture source | Synthetic simulator oracles are the backbone; G3 stays PENDING until maintainer supplies verified annotated MNQ/MNQZ6 examples (§8.1 rules); SRC-05 lesson examples are screening notes only, never fixtures |
| D-R4 | Reviewer model | Solo: owner-reviewed labels support engineering validation; ≥14-day blind relabel required before any formal source-fidelity claim |
| D-R5 | Rights | The maintainer approved U1 at preflight on 2026-12-21; the maintainer's instruction of 2026-12-21 approved account-scoped written vendor authorization and verified storage/backup/purge controls. It then gave the go-ahead for TP-M1.1 implementation (U1 approved, D-R5, D-R11); see [preflight evidence §3](2026-12-21-tp-m1-preflight-evidence.md). The maintainer's policy/terms record was written 2026-12-21 (`MASSIVE-TOS-2026-11-24/2026-11-03`) into every dataset manifest rights field. Massive is the contracted provider. API probes do not establish rights. Databento remains deferred per D-R7. See [current sequencing](#7-sequencing-branch-and-verification). |
| D-R6 | Zero-trade | Pre-agreed acceptable non-defect G4/G5 outcome; carried into acceptance-report template |
| D-R7 | Databento | Deferred; TP-M1.6 records `SKIPPED: not authorized in milestone scope` (TP-M1-R28); entitlement already verified, cheap to add post-acceptance |
| D-R8 | Native rules (D05) | Freeze definitions from installed P3 implementation + archived fixtures; produce `native-rule-coverage.csv` (implemented/excluded/not-applicable + justification) for maintainer review |
| D-R9 | Git | Draft untracked; on approval commit this plan + `docs/massive-rest-api.md` + `docs/databento-rest-api.md` + progress.md section on `feature/tp-m1-plan` from `main` |
| D-R10 | D6 sequencing | At preflight, D6 was already merged to `main` (`9cd2811` is an ancestor of `ed782c4`). The D6 merge condition was met and the maintainer gave the D-R11 go-ahead on 2026-12-21. G1 was approved (the maintainer's instruction of 2026-12-21 approved account-scoped written vendor authorization and verified storage/backup/purge controls; D-R5). Licensed acquisition still depended on production composition. See [current sequencing](#7-sequencing-branch-and-verification). |
| D-R11 | Cadence | Execution starts only on explicit maintainer go-ahead; same branch for plan and implementation; each package closes with `./mvnw -B verify` evidence (+ network-disabled smoke when replay/CLI startup is touched); hard stops for maintainer at G1 and G3 |
| D-R12 | Tracking | Minimal TP-M1 section in `progress.md`; no OpenSpec |

## 3. Gates and blocking items

### 3.1 Gate status (spec §10.1)

> **Provenance note:** The specification was proposed 2026-12-20; its §10.1 gate table is the point-in-time snapshot and is intentionally not rewritten here. Live gate status is maintained in this section and in `progress.md`.

| Gate | Threshold (summary) | Status | Plan home |
|---|---|---|---|
| G0 Connectivity | Contract + M1 response/pagination verified | **PASS** — connector probe (58,635 bars, 0 invalid OHLC) + local REST probes 2026-12-21 (point-in-time contracts, 1-min aggregates, adjacent-slice continuity; live `next_url` not followed — continuation is stub-tested; see [preflight evidence](2026-12-21-tp-m1-preflight-evidence.md)) | TP-M1.0 ✓ |
| G1 Rights & readiness | Written scoped authorization; approved calendar/metadata/profile policies; local DB; synthetic CI | **APPROVED** 2026-12-21 (rights approved per D-R5). No external vendor correspondence is attached. See the [G1 evidence](2026-12-21-tp-m1-g1-readiness-evidence.md), [calendar provenance](2026-12-21-tp-m1-calendar-provenance-evidence.md), and [task 1.7 implementation evidence](#task-17-implementation-evidence). | TP-M1.0 preflight |
| G2 Certified snapshot | 0 canonical-key conflicts/invalid OHLC/off-tick/unresolved relevant gaps; 7-frame SQL/Java parity; atomic publish | **PASS** — maintainer ruling 2026-12-25; licensed certified generation `21662925-dca5-4ce8-b615-ae94bebad7b4` PUBLISHED, every criterion holds; see [G2 evidence](2026-12-25-tp-m1-g2-certified-snapshot-evidence.md) | TP-M1.2 |
| G3 Correctness | Mandatory synthetic + approved real fixtures pass; valid positive entries verified | PENDING — real fixtures blocked on D-R3 sourcing | TP-M1.4 |
| G4 Baseline execution | Frozen November run completes; 0 look-ahead; 0 real orders; full traceability | PENDING | TP-M1.5 |
| G5 Reproducibility | Two-JVM canonical digest equality + causal prefix parity | PENDING | TP-M1.6 |
| G6 Operations | Recovery + revocation drills; bounded resources; performance evidence | PENDING | TP-M1.2 (recovery), TP-M1.6 (drills/perf) |

### 3.2 Spec §11 blocking items → plan tasks

| Blocking item | Resolved by |
|---|---|
| Local key entitlement + storage rights | **APPROVED (U1)** — TP-M1.0 task 3 verified local key entitlement; rights approved per D-R5; licensed acquisition/persistence is unblocked on the rights gate; production composition is implemented synthetically by task 1.7 (no licensed data run executed) |
| Official dated exchange schedule incl. anomalies | **Resolved by TP-M1.0 task 4 / U2** — pinned CME Sep–Dec 2026 calendar 2026-12-21 (85 sessions; SHA-256 `d4dba0e…`; [provenance](2026-12-21-tp-m1-calendar-provenance-evidence.md)); TP-M1.2 reconciliation remains |
| Actual repository/config mapping | TP-M1.0 task 1 (recon below already seeds it) |
| Reviewed native unresolved policy definitions | TP-M1.4 task 2 coverage map → maintainer review (D-R8) |
| Known historical trade examples + labels | Parallel fixture-sourcing workstream, TP-M1.4 task 4 (D-R3/D-R4); G3 pending meanwhile |
| Adequate lookback | TP-M1.2 task 2 warmup-readiness calculation; extend backward on same contract if needed |
| Snapshot publishing | TP-M1.2 (reuses D4 publication tooling) |

## 4. Recon baseline (facts gathered 2026-12-21, CodeGraph + grep)

Grounding for TP-M1.0's mapping tasks — TP-M1.0 verifies and extends this, it does not re-guess:

- Modules: `trading-core`, `trading-market-data`, `trading-analysis`, `trading-strategies`, `trading-backtesting`, `trading-app` (spec §3.1 matches reality).
- Core SPIs in `trading-core/.../core/marketdata/`: `HistoricalMarketDataProvider`, `SnapshotRepository`, `SnapshotPublisher`, `SnapshotHandle`, `MarketDataPageProvider`, `MarketDataMetadataProvider`. The spec's conceptual `MarketDataProvider`/`PublishedSnapshotReader` pseudocode maps onto these installed interfaces; exact binding confirmation is TP-M1.0 task 1.
- Acquisition stack exists in `trading-market-data/.../acquisition/`: `AcquisitionRunner`, `RangeFetchLoop`, `RawPageArchive`, `AcquisitionCheckpoint`, `AcquisitionPlan`, `RefreshCollection` (D3 work) — TP-M1.1 reuses this rather than building new.
- **`MassiveHistoricalProvider` already exists** in `trading-app/.../app/marketdata/` — TP-M1.1 extends/productionizes it (bounded pacing, next_url pagination, durable checkpoint ordering, secret hygiene per §4.2).
- Integration tests exist: `TimescaleM1StagerIntegrationTest`, `TimescaleSnapshotRepositoryTest`, `TimescaleSnapshotPublicationTest`, `DatabaseProfileStartupTest`, `D5SyntheticSnapshots`, `ColdSyntheticProvider`.

## 5. Work packages

### 5.0 Subtask checklist

Decomposition rules: a subtask is the smallest unit carrying its own test cycle that a reviewer could meaningfully reject while approving its neighbor; setup/scaffolding folds into the subtask that needs it; every subtask ends in a green test, an evidence artifact, or a recorded decision; user actions are tracked as gates (U#), never as agent subtasks. Each package still closes with `./mvnw -B verify` (+ network-disabled smoke when replay/CLI startup is touched) per D-R11.

**TP-M1.0 user actions — U1–U4 closed 2026-12-21 (gates, not agent work)**

- [x] **U1** G1 written rights authorization — **APPROVED** 2026-12-21 (rights approved per D-R5); the [approval record](2026-12-21-tp-m1-g1-readiness-evidence.md) covers the rights and retention conditions for local use. No external vendor correspondence or control-verification document is attached. At approval, licensed acquisition still depended on production composition. See [current sequencing](#7-sequencing-branch-and-verification).
- [x] **U2** Authoritative dated CME Sep–Dec 2026 schedule (or authorization of a user-supplied `data/licensed/calendar.yaml`). Pinned 2026-12-21 at `data/licensed/calendar.yaml` (`id: CME`, `version: CME-MNQ-2026-12-21`, SHA-256 `d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860`; 85 sessions Sep 1–Dec 31 2026); verified against live Massive `/futures/v1/schedules` (518 records / 259 distinct events, 0 UTC interval differences); reproducible check: `python3 scripts/market-data/verify_tp_m1_calendar.py [--env-file ... --fetch-massive]`; provenance: [calendar provenance evidence](2026-12-21-tp-m1-calendar-provenance-evidence.md). Unblocks: 2.1 → 2.2.
- [x] **U3** TimescaleDB startup (`docker compose -f compose.timescaledb.yaml up -d --wait`) + export `MARKET_DATA_DB_{ADMIN,MIGRATOR,READER,WRITER}_PASSWORD`; then verify migrations current + `DatabaseProfileStartupTest`. Completed 2026-12-21 — container healthy on loopback; local secrets in owner-only `/tmp/opencode/tp-m1-db.env`; migrations V001–V007 applied; reader/writer readiness CLI pass; `DatabaseProfileStartupTest` 14/14. Operator workflow: `scripts/market-data/local_db_readiness.py`; [local DB runbook](2026-12-21-tp-m1-local-db-runbook.md). Unblocks: 2.4.
- [x] **U4** Commit preflight records (`docs/plans/2026-12-21-tp-m1-preflight-evidence.md` + plan/progress updates); flip plan status draft → `ready`.

**TP-M1.1 — Acquire (gate: U1 approved; implementation go-ahead recorded)**

- [x] **1.1** Historical contract lookup (product_code + as-of date) in the `MassiveHistoricalProvider` path — deliverable: as-of resolution returns pinned MNQZ6 metadata — verify: T03 (stub HTTP)
- [x] **1.2** Calendar-resolved UTC bounds, no naive midnight filters — deliverable: bounds derivation correct on holiday/early-close edges — verify: T04
- [x] **1.3** Paged fetch: `resolution=1min`, `window_start.gte/lt`, `sort=window_start.asc`, `limit=50000`, `next_url` with host/path allowlist — deliverable: full stub-window fetch, key never in logs — verify: T05, T07 (`MinutePages` normalization)
- [x] **1.4** Pacing + resilience: ≤4 requests/min, 429 Retry-After backoff, bounded retry, 401/403 = blocked — deliverable: stub 429/401 scenarios behave per spec — verify: T06
- [x] **1.5** Durable ordering: archive-before-checkpoint, no partial data on any failure path — deliverable: crash-injection recovery test green — verify: T06 (crash/restart recovery)
- [x] **1.6** Package close: secret-free logs/manifests audit + verify/smoke evidence — deliverable: evidence line in `progress.md` — verify: `./mvnw -B verify`
- [x] **1.7** Production composition for explicit MNQZ6 acquisition. Verify fail-closed host wiring and licensed staging with synthetic tests T02, T03, and T14. See [Task 1.7 implementation evidence](#task-17-implementation-evidence).

#### Task 1.7 implementation evidence

`TpM1AcquisitionConfiguration` exposes `TpM1AcquisitionHost` in every profile. Acquisition requires a complete host composition, a TimescaleDB writer profile with writer collaborators, and explicit invocation. Production hosts sharing a Massive account must use the same pacing directory so all requests count against the same budget.

`TpM1Acquisition` uses `CalendarLoader.loadPinned` to verify the calendar’s SHA-256 digest. Production CSV replay checks only the calendar version. `TimescaleM1Stager` checks `STORE` against frozen metadata rights and uses the host clock for Java-side decisions. The database also enforces revocation using its own wall clock.

`TpM1AcquisitionCompositionTest`, `TimescaleM1StagerAccessTest`, `TimescaleM1StagerIntegrationTest`, `MassiveAcquisitionStubTest`, and `TradingApplicationTest` exercise this wiring with synthetic data. No acquisition run has used licensed data.

**TP-M1.2 — Certify and publish (needs U2, U3)**

- [x] **2.1** Pinned calendar YAML from the U2 schedule; SHA-256 recorded (D04) — propagate calendar version and SHA-256 from the approved plan through canonical M1 metadata/manifest and publication evidence; use `CalendarLoader.loadPinned` in the production composition; reject missing or tampered calendar fields — deliverable: `data/licensed` calendar + version/hash in manifest — verify: T04, T14. Completed 2026-12-22 — implemented per SPEC-M1-CAL-001 (`calendarVersion`/`calendarDigest` recorded in the canonical M1 manifest, verified null-safely on open, fail-closed on retry; end-to-end proven by `TpM1AcquisitionHostTimescaleM1StagerIntegrationTest`); CSV replay digest pinning deferred as follow-up (OD-4).
- [x] **2.2** Label reconciliation vs pinned calendar with discrepancy evidence — preserve vendor `session_end_date` provenance during Massive parsing; reconcile vendor labels and approved calendar sessions; emit `data-quality.json` with discrepancy records and block unresolved ambiguity; cover Thanksgiving 2,295-candle group, Nov 11–12 short groups, Nov 1 DST, and Nov 27 ~13:15-ET close anomaly synthetically and on licensed data — deliverable: `data-quality.json` reconciliation — verify: T08–T10. Completed 2026-12-22 — implemented per SPEC-M1-LBL-001 v0.1 (vendor `session_end_date` provenance preserved through parse and fetch loop; `LabelReconciliation` + `DataQualityReport` wired into `AcquisitionRunner.collect`; unresolved mappings block with `MD_LABEL_UNRESOLVED`/`QUALITY_BLOCKED` before canonicalization/staging); synthetic full verify green (926 tests, 0 failures/errors/skips) and network-disabled offline smoke green; licensed run recorded: report `RECONCILED` (29,715 bars), acquisition `QUALITY_BLOCKED`/`MD_COVERAGE_UNRESOLVED` (Nov 11–12 shortfalls persist), all four §8.3 reference cases match — evidence: [licensed reconciliation evidence](2026-12-22-tp-m1.2-task-2.2-evidence.md)
- [x] **2.3** Warmup-readiness calculation from 2026-10-01; calculate required lookback from the native TTFM rules (daily bias/POI, M1, H4/M15 context, H4 alignment, objective), extend backward on the same contract if needed, and write the warmup log with limitations — deliverable: warmup log + limitations — verify: T10, T16. Completed 2026-12-22 — synthetic verification only: TTFM requirement and calendar-session contracts; `WarmupReadiness` selects the window and verifies structural counts; pinned calendar extends 22 October sessions to `2026-09-28` for 25 D1 bars with evaluation boundary `2026-11-01T23:00:00Z`; deterministic `warmup-readiness.json` records fixed/conditional limitations; `TpM1WarmupPreflight` is the operator-callable entry point and requires validated same-contract history from the caller. No licensed warmup run, certified generation, publication, or G2 flip; task 2.2 licensed acquisition remains `QUALITY_BLOCKED`/`MD_COVERAGE_UNRESOLVED`; real warmup certification remains pending. Evidence: [synthetic warmup evidence](2026-12-22-tp-m1.2-task-2.3-warmup-readiness-evidence.md)
- [ ] **2.4** Canonical CSV → COPY staging (D2 tooling) → digest parity through the TP-M1 acquisition path, including durable archive/checkpoint resume and null/decimal exactness — deliverable: staged generation, digests equal — verify: T08, T11
- [ ] **2.5** Seven aggregates derived from canonical M1 (D4 reducer + SQL parity) — record synthetic seven-frame parity evidence and produce licensed aggregate attestation from the certified generation — deliverable: 7-frame SQL/Java parity — verify: T11, T12
- [ ] **2.6** Coverage classification (observed / scheduled closure / documented halt / verified no-trade / unknown gap) — add documented-halt classification, emit the coverage map/quality reasons, and ensure zero unresolved relevant issues block publication — deliverable: coverage map, zero unresolved relevant issues — verify: T09, T13
- [ ] **2.7** Atomic publication + current pointer + interrupted-stage invisibility for the TP-M1 generation, including staging-failure/restart recovery and pinned PUBLISHED provenance — deliverable: pinned PUBLISHED generation → **G2 flips** — verify: T12–T13

**TP-M1.3 — Bridge and warm**

- [x] **3.1** Bind Timescale snapshot repository to the POC market-data SPI (read-only, stable ordering, pinned dataset id) — deliverable: SPI binding in `trading-app` — verify: T14 (`TimescaleSnapshotRepository`, `SnapshotProfileConfiguration`, `TimescaleSnapshotRepositoryTest`, `RevocationAccessTest`)
- [x] **3.2** Registry resolves `TTFM_2027_POC_FIXED_H4_M15`; validates + hashes effective config (records the §5.2 gap resolution: installed defaults + `forInstrument` injection); rejects missing mandatory capability — deliverable: hashed `effective-config.yaml` — verify: T15 (`EffectiveConfig`, `TpM1ProfileRegistryTest`, replay emissions)
- [x] **3.3** Warmup lifecycle: no entries, no ledger contributions, causal state preserved at boundary — deliverable: boundary-trace test green — verify: T16 (`StrategyInput.warmup`/`evaluation-start`, `TtfmStrategyInstanceTest`, P3/P4 fixture replay tests)
- [x] **3.4** CSV↔DB trace equivalence — deliverable: identical synthetic traces via both paths (E01, E02) — verify: T17, T30 (`SnapshotBarSource`, `CsvDbBacktestParityTest`, `ResearchReplayParityTest`, `P3CompositionTest`)
- [x] **3.5** Production TimescaleDB replay composition: wire the `trading.profile=timescaledb` composition to the pinned `TimescaleSnapshotRepository`/`SnapshotComposition`, effective profile/config hash, and existing replay runner with fail-closed configuration when no pinned snapshot is supplied — deliverable: production DB replay wiring plus Testcontainers integration test — verify: T14, T17, T30. Completed 2026-12-26 — implemented per SPEC-M1RPL-001 v0.1 (strict `trading.replay.*` validation; pinned `open(DatasetId)` with no CSV/offline fallback under `timescaledb`; `market_data_reader` role + bound `trading.backtesting` settings required; readiness-only behavior preserved without replay config); unit suites green plus `TimescaleReplayIntegrationTest` (5 tests, 0 failures, synthetic `MNQ-P4-SYNTHETIC-v1` 35,640-bar fixture, T14/T17/T30 parity); default `verify` reduced to 2:13 min by gating the 27 Docker-backed test classes behind `@Tag("db")` + `-Pdb-tests` (maintainer ruling 2026-12-26) — evidence: [DB replay evidence](2026-12-26-tp-m1.3-task-3.5-db-replay-evidence.md)

**TP-M1.4 — Golden fixtures and rule coverage (4.1–4.3 synthetic-only: no G1 needed; 4.4 user-gated)**

- [x] **4.1** Synthetic oracle suite with exact §8.1 numbers — buy continuation stop 20000, protection 19990, gap-through entry 20000.25, target 20020.75, stop exit 19989.50; gross −21.50, fees 0.80, spread ledger 0.50, net −22.80 — plus T21/T22 ambiguity cases, T23 ledger accounting — deliverable: oracle suite green (`TpM1SyntheticOracleTest` plus existing simulator/ambiguity/ledger tests)
- [x] **4.2** `native-rule-coverage.csv` from installed P3 code + archived fixtures; freeze CISD interleaving, objective precedence, EQ/4H-wick context definitions with algorithm version — deliverable: coverage map → **maintainer review (D-R8)** — generated at `docs/plans/2026-12-21-tp-m1-native-rule-coverage.csv`; D-R8 review pending
- [x] **4.3** Rule fixtures T18–T20 (bias/wick/alignment) + lifecycle T24 — verify: T18–T20, T24 (`TtfmDetectorProviderTest`, `TtfmStrategyInstanceTest`, `BacktestingEngineTest`, `P3NegativeFixtureTest`; consumed-objective cancellation fix)
- [ ] **4.4a** Golden fixture E2E harness (T28): produce reviewed expected/actual fixture results for every required synthetic and real category, with pending status and blocker diagnostics when real labels are absent — deliverable: golden-fixture harness/results — verify: T28
- [ ] **4.4b** Real-label sourcing workstream (user supplies verified annotated MNQ/MNQZ6 examples; ≥14-day blind relabel before any source-fidelity claim, D-R3/D-R4) — deliverable: G3 real half resolves

**TP-M1.5 — November baseline run**

- [ ] **5.1** Freeze evaluation dates (`2026-11-01` inclusive to `2026-12-01` exclusive), dataset plan, effective profile, calendar digest, and rights reference **before** inspecting any evaluation trade (D09) — deliverable: frozen-config record (hashes + timestamp) — verify: D09 evidence
- [ ] **5.2** Lifecycle run VALIDATING → WARMING → REPLAYING → FINALIZING; resting-stop fill model (`max(open, trigger)` + adverse slippage, no signal-bar fills); mark-open at end-of-data, no fabricated exits; require TP-M1.2 certified snapshot and 3.5 production replay composition — deliverable: run manifest + events — verify: T25
- [ ] **5.3** Full §9 report set with reason-coded undefined metrics; experiments E05 + E08 zero-order control; record honest completion or failure diagnostics — deliverable: `COMPLETED` baseline (zero-trade is a pass per D-R6) or transparent `FAILED` diagnostics → **G4** — verify: T25

**TP-M1.6 — Acceptance**

- [ ] **6.1** Two-fresh-JVM canonical digest equality + causal prefix parity with perturbed suffix (E06, E07) — deliverable: reproducibility evidence → **G5** — verify: T26, T27
- [ ] **6.2** Fault-injection FAILED path + revocation/recovery drill (D6 tooling) — deliverable: drill evidence → **G6** — verify: T31
- [ ] **6.3** Performance record vs <600s MDP target under approved quota — deliverable: perf evidence — verify: T32
- [ ] **6.4** Databento comparison recorded `SKIPPED: not authorized in milestone scope` (D-R7, R28) — deliverable: report line — verify: T29
- [ ] **6.5** `acceptance-report.md` carrying the D-R6 zero-trade clause + "edge NOT_ESTABLISHED" line; all gates reviewed and evidence linked — deliverable: `HISTORICAL_INTEGRATION_ACCEPTED` or honest `FAILED`/`BLOCKED`/`SYNTHETIC_ONLY` (never a silent success claim, R27)

**Critical path:** U1 (approved) → 1.1–1.6 → 1.7 production composition → 2.1 → 2.2 → 2.3 → 2.4 → 2.5 → 2.6 → 2.7 (G2) → 3.5 production replay composition → 5.1–5.3 (G4) → 6.1–6.5 (G5/G6). Off-path: U2 → 2.1–2.2; 4.1–4.3 are synthetic-only; 4.4a harness can proceed without labels; 4.4b remains user-gated; 4.2 D-R8 review is a maintainer gate. No package is complete until its checklist items are checked, tests pass, and evidence links are recorded.

### TP-M1.0 — Inventory and permission (closed 2026-12-21)

| # | Task |
|---|---|
| 1 | Verify §4 recon against installed code: map `MassiveHistoricalProvider` + acquisition stack + snapshot SPIs to spec §3 components; document gaps (e.g., historical contract lookup, calendar-driven bounds) |
| 2 | Confirm effective config/profile names against §5.2 overlay; enumerate TTFM native defaults for the effective manifest (min stop 8 ticks, 2R target, entry offset, cutoffs 11:00/14:00 ET, flatten 1 min before close) |
| 3 | **Rights preflight (G1, D-R5):** confirm `MASSIVE_API_KEY` env access (never echo); verify REST auth locally; maintainer confirms plan terms cover local storage + derived aggregates + backups; record written confirmation reference; **stop for maintainer gate** |
| 4 | Obtain dated CME schedule for Sep–Dec 2026 (Nov 1 DST, Veterans Day, Thanksgiving Nov 25–27) via contracted Massive schedules; pin calendar hash (D04) — [provenance](2026-12-21-tp-m1-calendar-provenance-evidence.md) |
| 5 | Verify MNQZ6 effective exchange metadata via read-only contract probe (tick 0.25, multiplier USD 2/point, expiry 2026-12-18 > eval window close); resolve contract identity (D03/D06) — [metadata evidence](2026-12-21-tp-m1-metadata-evidence.md) (`scripts/market-data/verify_tp_m1_metadata.py`) |
| 6 | Verify local DB readiness via D1 tooling; migrations current; synthetic pipeline smoke passes |
| 7 | Resolve/record D01 (operator rights+budget), D05 (coverage map request), D06 (cost model: `POC_BASE`, no broker-cost claims) |

**Exit:** existing synthetic build passes; preflight documented; G0 local-REST half flips to PASS; R01–R03, R14 evidence.

**Preflight executed 2026-12-21:** evidence recorded in [2026-12-21-tp-m1-preflight-evidence.md](2026-12-21-tp-m1-preflight-evidence.md); G1 readiness evidence recorded in [2026-12-21-tp-m1-g1-readiness-evidence.md](2026-12-21-tp-m1-g1-readiness-evidence.md). Synthetic smoke PASS; G0 local-REST half PASS; D03 contract identity resolved; U1–U4 closed; **G1 APPROVED** (U1 approved 2026-12-21 per D-R5; U2 pinned calendar, metadata/profile policies, local DB migrated V001–V007 with reader/writer readiness, synthetic CI + offline smoke recorded). Licensed acquisition/persistence was unblocked on the rights gate at preflight time, subject to production composition then pending (point-in-time preflight record; task 1.7 production composition has since been implemented synthetically; no licensed data run executed).

### TP-M1.1 — Acquire (gate: U1 approved; implementation go-ahead recorded 2026-12-21)

Tasks: extend `MassiveHistoricalProvider`/acquisition stack for MNQZ6 — historical contract lookup by product_code+as-of date; calendar-resolved UTC bounds (no naive midnight filters); `resolution=1min`, `window_start.gte/lt`, `sort=window_start.asc`, `limit=50000`; follow `next_url` to completion with host/path allowlist validation; pacing ≤4 requests/min with 429 Retry-After backoff, bounded retry, 401/403 = blocked; durable archive-before-checkpoint ordering; secret-free logs/manifests; production composition for `TpM1Acquisition` with pinned calendar, entitlement/readiness/purge gates, and `TimescaleM1Stager` (task 1.7).

Tests: T03–T07 (stub HTTP at ports). **EARS:** R03–R07. **Exit:** authorized raw archive + canonical generation candidate; no partial data on any failure path.

**TP-M1.1 executed 2026-12-21:** `MassiveHistoricalProvider` now resolves historical contracts by product/ticker/as-of date with multiplier/currency/date validation, uses the real `resolution=1min` / `window_start.gte/lt` / `sort=window_start.asc` / `limit=50000` aggregate query, validates and sanitizes `next_url` against the origin/path allowlist (credential query parameters removed and never persisted), and returns actual Massive-shaped pages. `MinutePages` normalizes the actual nanosecond `window_start`, decimal OHLC, `volume`, nullable `transactions`/`dollar_volume`, and page lineage. `TradingDateBounds` resolves selected trading dates from the approved calendar to exact UTC edges across DST and early closes (flagging naive UTC-midnight bounds as partial); review fix `29e9e50` carries explicit `tradingDate` provenance into canonical schedule parsing and validates/plans acquisition windows from dated approved-calendar sessions rather than UTC-midnight envelopes. Evidence: `MassiveHistoricalProviderTest`, `MassiveAcquisitionStubTest`, `MassiveSchedulesTest`, `MinutePagesTest`, `TradingDateBoundsTest`, `AcquisitionCalendarBoundsTest`, `PacedRequestsTest`, `AcquisitionRunnerTest`; full `./mvnw -B verify` green on code revision `29e9e50` with 305 `trading-app` tests and 0 skipped (initial TP-M1.1 commit `4916ce9` recorded 298); network-disabled offline smoke green. U1–U4 are closed 2026-12-21; G1 is APPROVED. Task 1.7 production composition is wired synthetically: `TpM1AcquisitionConfiguration` exposes `TpM1AcquisitionHost` in every profile over a host-supplied `TpM1AcquisitionComposition` seam with fail-closed validation, and `TimescaleM1Stager` derives licensed `STORE` scope from metadata rights with its injected clock; evidence: `TpM1AcquisitionCompositionTest`, `TimescaleM1StagerAccessTest`, `MassiveAcquisitionStubTest`, `TradingApplicationTest`. `CalendarLoader.loadPinned` verifies SHA-256 and `TpM1Acquisition` uses it, but the production CSV replay app (`TradingApplication`/`MarketDataProperties`) verifies only the calendar version. No licensed real-data acquisition run has been executed (D3 spec adds no new CLI subcommand); licensed acquisition/persistence is unblocked on the rights gate (D-R5).

### TP-M1.2 — Certify and publish

Tasks: reconcile vendor session labels vs pinned CME calendar with discrepancy evidence (Thanksgiving 2,295-candle group, Nov 11–12 short groups, Nov 1 DST); warmup-readiness calculation — extend warmup backward from 2026-10-01 on the same contract if lookbacks need it, log limitations; canonical CSV → COPY staging (D2 tooling) → digest parity; derive all seven aggregates from canonical M1 (D4 reducer + SQL parity); classify coverage (observed / scheduled closure / documented halt / verified no-trade / unknown gap); atomic publication + current pointer; interrupted-stage invisibility.

Tests: T08–T13. **EARS:** R07–R13. **Exit:** pinned PUBLISHED generation, zero unresolved relevant issues → **G2**.

### TP-M1.3 — Bridge and warm

Tasks: bind Timescale snapshot repository to the POC market-data SPI in `trading-app` (read-only, stable ordering, pinned dataset id); registry resolves restricted profile `TTFM_2027_POC_FIXED_H4_M15`, validates + hashes effective config, rejects missing mandatory capability; warmup lifecycle (no entries, no ledger contributions, causal state preserved at boundary); CSV↔DB trace equivalence (E01, E02); production TimescaleDB replay composition with fail-closed pinned configuration (task 3.5).

Tests: T14–T17, T30. **EARS:** R12, R14–R16, R29. **Exit:** identical synthetic traces via CSV and DB paths.

### TP-M1.4 — Golden fixtures and rule coverage

Tasks:
1. Synthetic simulator oracles — exact §8.1 numbers: buy continuation stop 20000, protection 19990, gap-through entry bar → modeled entry 20000.25 (1-tick slip), target 20020.75 (2×10.25), stop exit 19989.50; gross −21.50, fees 0.80, spread ledger 0.50, net −22.80; plus T21/T22 ambiguity cases and T23 ledger accounting.
2. `native-rule-coverage.csv` from installed P3 code + archived fixtures — freeze CISD interleaving, objective precedence, EQ/4H-wick context definitions with algorithm version; **maintainer review required** (D-R8).
3. Rule fixtures T18–T20 (bias/wick/alignment), lifecycle T24.
4. **Parallel fixture-sourcing workstream (D-R3/D-R4):** maintainer supplies verified annotated MNQ/MNQZ6 examples when available; otherwise synthetic-only until labels exist; ≥14-day blind relabel before any source-fidelity claim. **G3 remains PENDING for real labels; G3 synthetic half can pass.**
5. **Golden fixture E2E harness (T28):** compare independent expected and actual states, gate decisions, evidence availability, prices, and fills or rejections for every approved synthetic and real category; report pending real-label status explicitly.

Tests: T18–T24, T28. **EARS:** R17–R22, R26. **Exit:** synthetic oracle suite + coverage map reviewed; golden fixture harness results and real-label gate status explicitly recorded.

### TP-M1.5 — Historical run (November baseline)

Tasks: freeze evaluation dates, dataset plan, effective profile **before** inspecting any evaluation trade (D09: no fitting); run lifecycle VALIDATING → WARMING → REPLAYING → FINALIZING; evaluation 2026-11-01 inclusive → 2026-12-01 exclusive; resting-stop fill model (`max(open, trigger)` + adverse slippage, no signal-bar fills); mark-open at end-of-data, no fabricated exits; full §9 report set with reason-coded undefined metrics; experiments E05 (+E08 zero-order control).

Tests: T25. **EARS:** R19–R23, R30. **Exit:** COMPLETED baseline (any trade count, including zero) or transparent FAILED diagnostics → **G4**.

### TP-M1.6 — Acceptance

Tasks: two-fresh-JVM canonical digest equality (E06, T26); causal prefix parity with perturbed suffix (E07, T27); fault-injection FAILED path (T31); performance record vs <600s MDP target under approved quota (T32); Databento comparison recorded `SKIPPED: not authorized in milestone scope` (D-R7, R28); revocation/recovery drill evidence (G6, reuses D6 tooling); acceptance-report.md carrying the D-R6 zero-trade clause and "edge NOT_ESTABLISHED" line; all gates reviewed.

**EARS:** R24–R31. **Exit:** `HISTORICAL_INTEGRATION_ACCEPTED` or honest `FAILED`/`BLOCKED`/`SYNTHETIC_ONLY` status — never a silent success claim (R27).

## 6. Evidence artifacts

Per spec §9: `dataset-manifest.json`, `data-quality.json`, `effective-config.yaml`, `native-rule-coverage.csv`, `run-manifest.json`, `events.jsonl`, `signals.csv`, `rejected-signals.csv`, `orders.csv`, `fills.csv`, `trades.csv`, `equity-curve.csv`, `backtest-results.json`, `golden-fixture-results.json`, `acceptance-report.md`. Canonical hashing excludes wall-clock/runtime IDs; rights reference in every manifest.

## 7. Sequencing, branch, and verification

1. **Current:** TP-M1.0 and TP-M1.1 are recorded on `feature/tp-m1-plan`; **G1 APPROVED** (U1–U4 closed); `TpM1Acquisition` and its task 1.7 production composition are implemented and verified synthetically; no licensed data run has been executed and TP-M1.2 licensed work remains pending.
2. **Parallel:** fixture-sourcing workstream runs independently.
3. **Real data:** No licensed acquisition has run. See [task 1.7 implementation evidence](#task-17-implementation-evidence). TP-M1.2 and TP-M1.6 reuse the D6 governance tooling already on `main`.
4. **Every package:** `./mvnw spotless:apply` then `./mvnw -B verify` (Error Prone, tests, ArchUnit, JaCoCo gate); network-disabled offline replay smoke via `unshare --net` when replay/CLI startup changes (AGENTS.md). Licensed real-data tests stay opt-in, never in default CI.

## 8. Risks and contingencies

| Risk (from business analysis) | Plan contingency |
|---|---|
| R1 empty evaluation cohort | D-R6 pre-agreement; acceptance report states expected 0–5 trades; zero-trade run = G4 pass, no defect |
| R2 MNQ strategy-fit unevidenced | G3 real half stays PENDING without labels; milestone never claims source fidelity or edge; E05 baseline proceeds regardless |
| R3 optimistic margins at open/holiday | `POC_BASE` labeled; stressed-cost arms E11–E12 pre-registered as optional named diagnostics; no broker-cost claims (D06) |
| R4 tier-rights mismatch | G1 is APPROVED (the maintainer's instruction of 2026-12-21 approved account-scoped written vendor authorization and verified storage/backup/purge controls; D-R5); if rights are later denied or revoked, licensed acquisition/persistence halts at `SYNTHETIC_ONLY` per R02, no silent scope change |
| R5 paper/live boundary creep | R01 ArchUnit test T01; BACKTEST_ONLY enforced in code and plan language |
| D6 sequencing | Resolved 2026-12-21 — D6 merged to `main`; revocation/purge tooling available to TP-M1.2/TP-M1.6 |

---

*Prepared via grilling session 2026-12-21 and approved 2026-12-21. This plan document itself performed no execution, ingestion, or label creation; implementation and verification evidence live in the linked TP-M1 evidence documents.*
