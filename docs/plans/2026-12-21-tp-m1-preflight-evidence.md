# TP-M1.0 Preflight Evidence — Inventory, Rights, and Environment Verification

| Attribute | Value |
|---|---|
| Date | 2026-12-21 |
| Branch / commit | `feature/tp-m1-plan` — preflight execution baseline `ed782c4`; evidence recorded in `15481ca` and updated in later TP-M1 evidence commits (working tree was clean at acquisition workflow; later TP-M1.1 code changes are separate) |
| Plan | [2026-12-21-tp-m1-historical-backtesting-plan.md](2026-12-21-tp-m1-historical-backtesting-plan.md) §5 TP-M1.0 tasks 1–7 |
| Specification | [TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md](../../specifications/Platform/TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) |
| Execution mode | Read-only probes against installed entitlement during TP-M1.0 preflight; **no vendor price data persisted; no code changed by preflight; no spend** (later TP-M1.1 code changes are separate) |

## 0. Rights and data-hygiene statement

- `MASSIVE_API_KEY` was read in-process from the environment only. It was never echoed to output, logged, committed, or written to disk.
- Vendor `next_url` values embed the API key as a query parameter; every `next_url` recorded below is masked to scheme+host+path. Raw values were never printed or persisted.
- Aggregate probe responses were parsed in-memory for counts and session boundaries only; raw JSON temp files were deleted immediately after parsing (`rm -f`). No licensed market data exists on disk as a result of this preflight, so G1 storage rights were not consumed.
- Contract metadata (public reference data, not price data) is recorded in §5.

## 1. Task 1 — module / SPI / provider mapping (verified against installed code)

| Spec §3 component | Installed artifact | Status |
|---|---|---|
| Conceptual `MarketDataProvider` | `trading-core` SPIs: `HistoricalMarketDataProvider`, `MarketDataPageProvider`, `MarketDataMetadataProvider` (`com.melg.trading.core.marketdata`) | Mapping confirmed; exact binding finalized in TP-M1.3 |
| Conceptual `PublishedSnapshotReader` | `SnapshotRepository`, `SnapshotPublisher`, `SnapshotHandle` | Mapping confirmed; binding finalized in TP-M1.3 |
| Acquisition stack (D3) | `trading-market-data/.../acquisition/`: `AcquisitionRunner`, `RangeFetchLoop`, `RawPageArchive`, `AcquisitionCheckpoint`, `AcquisitionPlan`, `RefreshCollection` | Exists — TP-M1.1 reuses, does not rebuild |
| Vendor connector | `MassiveHistoricalProvider` in `trading-app/.../app/marketdata/` | Exists — TP-M1.1 productionizes (pacing, `next_url` handling, durable ordering, secret hygiene) |
| Restricted TTFM strategy | `InstalledProviders.strategyFactories` → `TtfmProfileConfig.forInstrument(PROFILE_ID, contractId, tickSize, quantity)` when instrument facts + backtest configuration are present, else `defaults(PROFILE_ID)`; registers `TtfmStrategyProvider(config, calendar)` only when the profile is in `trading.strategies.enabled-profile-id` | Confirmed in installed code |
| TTFM detector | `InstalledProviders.analysisProviders` → `TtfmDetectorProvider(calendar)` under the same enabled-profile guard | Confirmed |
| Integration test base | `TimescaleM1StagerIntegrationTest`, `TimescaleSnapshotRepositoryTest`, `TimescaleSnapshotPublicationTest`, `DatabaseProfileStartupTest`, `D5SyntheticSnapshots`, `ColdSyntheticProvider` | Present |

**Documented gaps (feed TP-M1.1 / TP-M1.3):**

1. **Historical contract lookup** — no installed lookup of contract metadata by `product_code` + as-of date. The vendor endpoint supports it (`?ticker=…&date=…` verified working, §5); TP-M1.1 must wire point-in-time resolution into the acquisition path.
2. **Calendar-driven bounds** — current market-data config bounds come from `trading.market-data.start/end` (naive); TP-M1.1 must resolve UTC bounds from the pinned CME calendar instead of midnight filters.
3. **Per-profile settings channel** — `StrategyProperties` exposes only `enabled-profile-ids`; no map feeds `TtfmProfileConfig.from(profileId, settings)` (§2.2).

## 2. Task 2 — effective config surface and TTFM native defaults

### 2.1 Installed property surface (verified in `trading-app` properties records)

| Namespace | Keys / enforcement |
|---|---|
| `trading.mode` | `BACKTEST` only (fail-closed) |
| `trading.profile` | `offline` \| `timescaledb` |
| `trading.market-data` | `start`, `end`, `csv-path`, `instrument-metadata-path`, `calendar-path`, `contract-id`, `timeframes`, `calendar-revision`, `results-directory` — all required; fail-closed when prefix present |
| `trading.backtesting` | `initial-capital`, `quantity`, `max-positions-per-instrument` (=1), `max-pending-entries-per-instrument` (=1), `fee-per-contract-per-side`, `slippage-ticks-per-market-or-stop-fill`, `spread-ticks`, `price-reference` (`TRADE_PRICE_PROXY`), `ambiguous-exit-policy` (`STOP_FIRST`), `limit-fill-policy` (`STRICT_TRADE_THROUGH`), `end-of-data-policy` (`MARK_OPEN_AND_FLAG`), `conflict-policy` (`REJECT_OPPOSING`), optional `max-risk-per-trade`; unknown keys rejected |
| `trading.strategies` | `enabled-profile-ids` only (+ `jadecap` sub-namespace); **no per-profile settings map** |
| `trading.database` | `DatabaseProfileProperties` (D1 profile) |

### 2.2 Spec §5.2 overlay gap — finding and resolution

The spec §5.2 illustrative overlay (e.g. `trading.strategies.ttfm-2027.target-r`) **does not map to any installed property**: `StrategyProperties` carries only `enabled-profile-ids`, and nothing in the installed composition passes a settings map to `TtfmProfileConfig.from(profileId, settings)` (which would accept the `SUPPORTED_SETTINGS` keys and reject unknown ones).

**Resolution (no new configuration schema, per spec §5.2's own requirement):** the effective TTFM configuration for TP-M1 runs is

> installed native defaults (§2.3) **+** `forInstrument` injection of `contractId` and `tickSize` from instrument facts and `quantity` from `trading.backtesting.quantity`.

TP-M1.3's `effective-config.yaml` + config hash must record exactly this, and the registry must reject any overlay key that has no installed channel.

### 2.3 TTFM native defaults (`TtfmProfileConfig`, `SPEC_VERSION` 0.7)

`PROFILE_ID = TTFM_2027_POC_FIXED_H4_M15`; `DEFAULT_CONTRACT_ID = MNQ-SYNTHETIC` (overridden by `forInstrument` in production runs).

| Field | Default | Plan task-2 reference |
|---|---|---|
| `tickSize` | 0.25 | matches MNQ vendor-verified tick (§5) |
| `quantity` | 1 (injected from backtesting config) | — |
| `minStopTicks` | 8 | min stop 8 ticks ✓ |
| `entryOffsetTicks` | 2 | entry offset ✓ |
| `stopBufferTicks` | 0 | — |
| `targetR` | 2.0 | 2R target ✓ |
| `minRoomR` | 2.0 | — |
| `maxWickFraction` | 0.25 | — |
| `maxWickInvalidations` | 2 | — |
| `maxAttemptsPerBias` | 1 | — |
| `confirmationCutoff` | 11:00 | cutoff 11:00 ET ✓ |
| `entryCutoff` | 14:00 | cutoff 14:00 ET ✓ |
| `flattenLeadMinutes` | 1 | flatten 1 min before close ✓ |
| `timeframePair` | `H4/M15` (required) | — |
| `wickConfirmation` | `FOUR_HOUR_CLOSURE` (required) | — |
| `smtMode` | `OFF` (required) | — |
| `selectionPolicy` | `FIXED_4H_15M` (required) | — |

`SUPPORTED_SETTINGS` override keys (for the TP-M1.3 hash manifest): `target-r`, `entry-offset-ticks`, `min-stop-ticks`, `stop-buffer-ticks`, `min-room-r`, `max-wick-fraction`, `max-wick-invalidations`, `max-attempts-per-bias`, `confirmation-cutoff`, `entry-cutoff`, `flatten-lead-minutes`, `timeframe-pair`, `wick-confirmation`, `smt-mode`, `selection-policy`.

## 3. Task 3 — rights preflight (G1, D-R5)

**Environment:** `MASSIVE_API_KEY` present and valid (proven by authenticated calls only; never echoed).

**Probe log — 7 authenticated read-only requests across two probe sessions, all HTTP 200, pacing ≤4 req/min respected:**

| # | Endpoint / params (no secrets) | Result |
|---|---|---|
| 1 | `GET /futures/v1/contracts?ticker=MNQZ6` | 200 — contract metadata (§5) |
| 2 | `GET /futures/v1/aggs/MNQZ6?resolution=1min&…&limit=1` | 200 — entitlement to M1 aggregates confirmed |
| 3 | `GET /futures/v1/aggs/MNQZ6` window 2026-11-24→2026-11-28 UTC, `limit=50000` | 200 — 4,995 bars; UTC-day counts 1380 / 1380 / 1140 / 1095 (Nov 24–27); raw JSON deleted after parsing |
| 4 | Same endpoint, window 2026-11-26→2026-11-28 UTC | 200 — 2,235 bars; per-day first/last `window_start` only (§4.2); raw JSON deleted |
| 5 | `GET /futures/v1/contracts?ticker=MNQZ6&date=2026-11-20` | 200 — point-in-time lookup works (§5) |
| 6 | `GET /futures/v1/aggs/MNQZ6` window 2026-11-20 14:00→15:00 UTC (`1795183200000000000`→`1795183560000000000`), `limit=5` | 200 — exactly 5 bars (first `1795183200000000000`, last `1795183440000000000`); `next_url` present (masked) |
| 7 | Continuation slice from `last+60s` | 200 — first bar `1795183500000000000` = exact contiguity, no gap/overlap |

**G0 threshold** "Contract + M1 response/pagination verified" → local-REST half **PASS** (pagination demonstrated via `next_url` presence + window-slice continuation, the mechanism TP-M1.1 will use in `RangeFetchLoop`).

**G1 rights confirmation — RECORDED 2026-12-21 (U1).** Maintainer written confirmation relies on the Massive Individuals Terms of Service (2026-11-24) and Massive Market Data Terms of Service (2026-11-03, §§1, 4.3, 5, 8, 9), covering non-display backtesting and local storage of licensed raw data, canonical data, derived aggregates, backups, and recovery copies for `MNQZ6`/`MNQ` M1 data for September–December 2026. Massive is the contracted data provider; there is no direct CME account (CME source terms referenced by Massive are flow-down conditions, not a separate CME agreement). Databento is an optional independent provider, deferred per D-R7. Retention/purge controls: track every copy, temporary file, log, and backup; purge affected copies when access or license ends or rights are revoked; retain only authorized copies while rights remain valid; no redistribution, external sharing, or AI/ML training. Terms reference `MASSIVE-TOS-2026-11-24/2026-11-03` is recorded in every dataset manifest rights field (D-R5). Maintainer gave explicit go-ahead for TP-M1.1 under D-R11 on 2026-12-21. API probes were **not** license evidence. If rights are later denied → TP-M1 halts at `SYNTHETIC_ONLY` (R02/R4), no silent scope change.

## 4. Task 4 — dated CME calendar (Sep–Dec 2026): resolved, CLOSED

### 4.1 Acquisition attempt log (direct CME access unavailable; resolved via Massive)

| Source | Attempt | Outcome |
|---|---|---|
| `https://www.cmegroup.com/trading/holidays/index.html` | direct `curl` | HTTP 403 (bot protection) |
| Same URL | `web_fetch` ×2 | unusable / misrouted results |
| DuckDuckGo HTML | search | HTTP 202, no parseable results |
| Bing RSS (generic + `site:cmegroup.com`) | search | only irrelevant hits (generic US-holiday sites) |

Direct CME retrieval was unavailable from this environment; that limitation is not a pending action. The dated schedule was resolved through the contracted Massive provider (`GET /futures/v1/schedules`) and pinned locally, so no direct CME account or direct CME pull is required. Databento is optional and deferred per D-R7. See [calendar provenance evidence](2026-12-21-tp-m1-calendar-provenance-evidence.md) for the sanitized probe summary, query parameters, pinned hash, and exact reproducible commands.

### 4.2 Empirical vendor evidence (MNQZ6 1-min, Nov 24–27 UTC; counts and boundaries only)

| UTC day | Bars | Observed trading span (UTC) | Interpretation |
|---|---|---|---|
| Nov 24 | 1,380 | full day | full session; vendor label `2026-11-24` = 1,320 due to probe-window truncation (first 60 min of that session precede the window) |
| Nov 25 | 1,380 | full day | full session; label `2026-11-25` = 1,380 ✓ |
| Nov 26 | 1,140 | 00:00–17:59 **and** 23:00–23:59 | session ended 18:00 UTC = **13:00 ET (early close)**; next session opened 23:00 UTC |
| Nov 27 | 1,095 | 00:00–18:14 continuous | session ended ~18:15 UTC = **13:15 ET** — non-standard close time, anomaly flagged |

**Label reproduction (internal consistency verified):**

- No vendor label `2026-11-26` exists; label `2026-11-27` = **2,295** bars = 1,140 (Nov 26 session) + 1,155 (Nov 27 session, 60 + 1,095). This reproduces the spec §2.1 regression reference (2,295-candle Thanksgiving group) **exactly**.
- Session-duration arithmetic closes: full CME day = 1,380 min (23 h incl. 17:00–18:00 ET halt excluded); Nov 26 session = 1,140 min; Nov 27 session = 1,155 min.

### 4.3 Conflicts and corroboration

- The repo's superpowers plan (`docs/superpowers/plans/2026-12-18-nasdaq-sp500-two-day-test.md`) records "Thanksgiving 2026-11-26 **closed**, early close 2026-11-27". Vendor data shows Nov 26 **traded** (early close, not closed) and Nov 27 also traded (early close). The repo note, the vendor data, and the conventional CME full-closure pattern **all disagree** → the official dated schedule is the only resolver.
- Anchors consistent across sources: DST ends Sun **2026-11-01**; Veterans Day Wed **2026-11-11**; Thanksgiving = 4th Thursday = Thu **2026-11-26**.

### 4.4 Status and carry-forward

- **Calendar pinned 2026-12-21 (U2, D04):** local `data/licensed/calendar.yaml` (`id: CME`, `version: CME-MNQ-2026-12-21`, SHA-256 `d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860`; 85 sessions across 2026-09-01–2026-12-31). Live Massive `GET /futures/v1/schedules` probe returned 518 records / 259 distinct events across the same 85 session dates and matched all 85 pinned intervals with 0 UTC differences after deduplication. It reproduces the Thanksgiving 2,295-minute (1,140 + 1,155) grouping, the Nov 1 DST offset change, the Sep 7 Labor Day combined session, and the Dec 24/25 Christmas schedule. See [calendar provenance evidence](2026-12-21-tp-m1-calendar-provenance-evidence.md) for the sanitized probe record and exact reproducible commands, and [G1 readiness evidence §2](2026-12-21-tp-m1-g1-readiness-evidence.md) for the policy and sources. TP-M1.2 still reconciles vendor label anomalies against this pinned file with discrepancy evidence.
- D04 governs throughout: **pinned calendar supersedes vendor session labels**; vendor labels are never treated as authoritative, and anomalies are never assumed to be errors or holidays without calendar evidence.

## 5. Task 5 — MNQZ6 contract identity (D03/D06)

Point-in-time probe `GET /futures/v1/contracts?ticker=MNQZ6&date=2026-11-20` → HTTP 200, 1 result:

| Field | Value |
|---|---|
| `ticker` / `name` | `MNQZ6` / `MNQZ6 Future` |
| `product_code` / `group_code` | `MNQ` / `NQ` |
| `trading_venue` | `XCME` |
| `trade_tick_size` / `settlement_tick_size` | **0.25** / 0.25 |
| `spread_tick_size` | 0.01 |
| `first_trade_date` | 2025-09-19 |
| `last_trade_date` / `settlement_date` | **2026-12-18** / 2026-12-18 |
| `active` / `days_to_maturity` (as of 2026-11-20) | true / 25 |
| `max_order_quantity` / `min_order_quantity` | 1500 / 1 |

- **Expiry check:** last trade / settlement 2026-12-18 **> evaluation window close** (2026-12-01 exclusive) → MNQZ6 is live for the entire November evaluation window ✓.
- **Tick check:** 0.25 matches `TtfmProfileConfig` native default `tickSize` ✓ (§2.3).
- **Multiplier:** the contracts endpoint returns **no multiplier field**. CME MNQ contract unit = **USD 2 per point**, vendor-verified on 2026-12-21 through live Massive `GET /futures/v1/products?product_code=MNQ&date=2026-11-20` (`type=single`, `unit_of_measure=IPNT`, `unit_of_measure_qty=2.0`, `trade_currency_code=USD`, price quotation `U.S. dollars and cents per index point`) and corroborated by official CME contract specifications and Rulebook Chapter 361. See [metadata evidence](2026-12-21-tp-m1-metadata-evidence.md); reproducible check: `python3 scripts/market-data/verify_tp_m1_metadata.py --env-file /tmp/opencode/massive.env`. TP-M1.2 certification pins both the `/contracts` and `/products` records in the dataset manifest.
- **Identity resolution (D03):** dataset manifest pins ticker `MNQZ6`, product `MNQ`, venue `XCME`; point-in-time as-of lookup (`date` param) verified working for TP-M1.1's historical contract lookup gap (§1 gap 1).

## 6. Task 6 — local DB readiness and synthetic smoke

**Synthetic pipeline smoke — PASS.** Network-disabled offline replay smoke (AGENTS.md recipe):

```
unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am \
  -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Result: `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0` — `BUILD SUCCESS`, exit 0.

**TimescaleDB readiness — PASS (U3, 2026-12-21).** Pinned compose service started healthy on loopback; four local passwords generated and held only in owner-only `/tmp/opencode/tp-m1-db.env` (outside the repository). Flyway 12.11.0 applied packaged migrations `V001`–`V007` as `market_data_migrator` (`migrated=7 target=007`); packaged readiness CLI reported `DatabaseReady profile=timescaledb` (exit 0) for both `market_data_reader` and `market_data_writer`; `DatabaseProfileStartupTest` passed 14/14. Operator workflow: `scripts/market-data/local_db_readiness.py`; see [local DB runbook](2026-12-21-tp-m1-local-db-runbook.md) and [G1 readiness evidence §5](2026-12-21-tp-m1-g1-readiness-evidence.md).

## 7. Task 7 — decision records (D01, D05, D06)

| ID | Decision | Recorded state (2026-12-21) |
|---|---|---|
| D01 | Operator rights + budget | **APPROVED 2026-12-21.** G1 rights confirmation recorded in §3 (U1; terms reference `MASSIVE-TOS-2026-11-24/2026-11-03`; Massive contracted provider, no direct CME account). Budget: no paid plan changes; probes ran read-only within existing entitlement only. If rights later denied → `SYNTHETIC_ONLY` halt (R02/R4). |
| D05 | Reviewed native rule definitions | **REQUESTED.** `native-rule-coverage.csv` (implemented / excluded / not-applicable + justification) frozen from installed P3 code + archived fixtures at TP-M1.4 task 2; maintainer review required (D-R8). G3 real-label half stays PENDING meanwhile (D-R3/D-R4). |
| D06 | Cost model | **SETTLED (plan level).** `POC_BASE` — fees / slippage / spread from `trading.backtesting` properties (`fee-per-contract-per-side`, `slippage-ticks-per-market-or-stop-fill`, `spread-ticks`). No broker-cost claims (R3); stressed-cost arms E11–E12 remain pre-registered optional named diagnostics only. |

Also recorded: **D03** contract identity resolved by §5 probes; **D04** calendar pinned 2026-12-21 (see G1 readiness evidence §2); **D09** unchanged — evaluation dates and effective profile freeze before inspecting any evaluation trade (TP-M1.5).

## 8. TP-M1.0 exit assessment

| Exit criterion | Status |
|---|---|
| Existing synthetic build passes | **PASS** — smoke exit 0, `Tests run: 1, Failures: 0, Errors: 0` (§6) |
| Preflight documented | **PASS** — this document |
| G0 local-REST half flips to PASS | **PASS** — probes 1–7 (§3); connector half was already PASS |
| R01–R03, R14 evidence | R01: BACKTEST_ONLY untouched (no broker/paper/live routes; no code changed). R02: no silent scope change (rights-denial path documented §3/§7). R03: probe hygiene (§0). R14: mapping + config evidence (§1–§2) |

**Closed items:**

1. **G1 written rights confirmation** — recorded 2026-12-21 (U1, §3); explicit TP-M1.1 go-ahead recorded under D-R11.
2. **Authoritative dated CME Sep–Dec 2026 schedule** — pinned 2026-12-21 (U2, §4.4; SHA-256 `d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860`; [calendar provenance evidence](2026-12-21-tp-m1-calendar-provenance-evidence.md)).
3. **TimescaleDB startup + `MARKET_DATA_DB_*` password export** — completed 2026-12-21 (U3, §6; migrations V001–V007 current; readiness CLI reader/writer pass).

**G1 closure:** all G1 threshold components are recorded in [2026-12-21-tp-m1-g1-readiness-evidence.md](2026-12-21-tp-m1-g1-readiness-evidence.md). **No TP-M1.0/G1 open items remain.**

## 9. Reproducibility notes

- Probe URLs/params recorded above contain no credentials (auth was header-only; `next_url` masked).
- All 7 requests returned HTTP 200; no 429/Retry-After encountered; pacing stayed ≤4 req/min.
- Raw aggregate JSON: parsed in-memory, counts/boundaries only recorded, temp files deleted immediately. No vendor price data on disk post-preflight.
- Smoke command is offline-reproducible as written (`-o`, `unshare --net`).
