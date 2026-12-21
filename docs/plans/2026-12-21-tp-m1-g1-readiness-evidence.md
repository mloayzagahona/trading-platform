# TP-M1 G1 — Rights and Readiness Evidence

| Attribute | Value |
|---|---|
| Date | 2026-12-21 |
| Milestone / gate | TP-M1.0 / **G1 — Rights and readiness** |
| Branch / commit | `feature/tp-m1-plan` — TP-M1.1 implementation baseline `4916ce9`; G1 evidence record `0274a5c`; evidence updates through `5fabb32` and later TP-M1 evidence commits |
| Specification | [TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md](../../specifications/Platform/TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) §10.1 |
| Plan | [2026-12-21-tp-m1-historical-backtesting-plan.md](2026-12-21-tp-m1-historical-backtesting-plan.md) §3, §5.0 |
| Status | **G1 PENDING** — U2 calendar, metadata/profile, U3 DB, and synthetic CI components recorded; U1 rights gate open: no account-scoped written vendor authorization recorded and verified storage, backup, and purge controls pending; licensed acquisition/persistence blocked at `SYNTHETIC_ONLY` |

## 1. Maintainer rights policy record and pending written authorization (U1 open, D-R5)

On 2026-12-21 the maintainer recorded a rights policy position based on the public generic Massive terms and maintainer instruction, and gave the go-ahead for TP-M1.1 implementation (U1 policy record, D-R5, D-R11); see [preflight evidence §3](2026-12-21-tp-m1-preflight-evidence.md):

- **Terms reference:** `MASSIVE-TOS-2026-11-24/2026-11-03` — Massive Individuals Terms of Service (2026-11-24) and Massive Market Data Terms of Service (2026-11-03, §§1, 4.3, 5, 8, 9). Massive is the contracted provider; there is no direct CME account (CME source terms referenced by Massive are flow-down conditions, not a separate CME agreement). Databento is the optional independent provider, deferred per D-R7.
- **Scope:** `MNQZ6` / `MNQ` M1 historical data, September–December 2026.
- **Permitted operations recorded (maintainer policy interpretation):** non-display backtesting, local storage of licensed raw data, canonical data, derived aggregates, backups, and recovery copies. This is the maintainer policy record, not account-scoped vendor authorization; no account-specific written vendor authorization exists.
- **Retention/purge controls (recorded policy intent):** track every copy, temporary file, log, and backup; purge affected copies when access or license ends or rights are revoked; retain only authorized copies while rights remain valid; no redistribution, external sharing, or AI/ML training. **Pending:** account-scoped written vendor authorization and verification of storage, backup, and purge controls on licensed copies and recovery paths.
- **Manifest rule:** the caller-supplied rights reference, source, and account are recorded in the canonical M1 `manifest.json` fields (`rights_reference`, `rights_source`, `rights_account`) and in D4 publication metadata; `CanonicalM1.open` rejects missing or mismatched rights fields. The maintainer policy record above does not substitute for account-scoped vendor authorization.
- **API probes are not license evidence.** Licensed acquisition/persistence stays blocked at `SYNTHETIC_ONLY` per R02/R4 until account-scoped written vendor authorization and verified storage, backup, and purge controls are recorded.
- **Maintainer approval:** recorded 2026-12-21 (maintainer instruction to treat approvals as granted; explicit TP-M1.1 implementation go-ahead recorded under D-R11). Maintainer approval is not vendor authorization; account-specific written confirmation must come from Massive (or Databento if that provider is later authorized). No CME account action is required.

## 2. Approved calendar policy (U2, D04)

Pinned local calendar file: `data/licensed/calendar.yaml` (gitignored under `data/licensed/`; never committed with licensed data).

- **Calendar identity:** `id: CME`, `version: CME-MNQ-2026-12-21`, timezone `America/New_York`.
- **SHA-256:** `d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860`.
- **Scope:** 85 dated trading sessions from 2026-09-01 through 2026-12-31; the calendar has no separate trading date for September 7, November 26, or December 25. `closedDates` lists only December 25.
- **Session rules:** Sunday–Friday CME Globex equity-index schedule; each trading date opens the prior calendar day at 18:00 ET (Monday opens Sunday 18:00 ET) and closes 17:00 ET; daily maintenance break is 17:00–18:00 ET between sessions.
- **DST:** explicit offset-bearing intervals; Monday 2026-11-02 opens Sunday 2026-11-01 at 18:00 EST (`-05:00`), while sessions before 2026-11-01 carry EDT (`-04:00`).
- **Holiday/early-close reconciliations:**
  - **Labor Day:** no 2026-09-07 trade date; session `2026-09-08` combines Sunday 2026-09-06 18:00 EDT → Monday 2026-09-07 13:00 EDT and Monday 2026-09-07 18:00 EDT → Tuesday 2026-09-08 17:00 EDT.
  - **Thanksgiving:** no 2026-11-26 trade date; session `2026-11-27` combines Wednesday 2026-11-25 18:00 EST → Thursday 2026-11-26 13:00 EST and Thursday 2026-11-26 18:00 EST → Friday 2026-11-27 13:15 EST. `CalendarLoader` validation produced **2,295 trading minutes**, reproducing the preflight vendor group (1,140 + 1,155).
  - **Christmas:** 2026-12-24 early close 13:15 ET; 2026-12-25 closed; 2026-12-28 opens Sunday 2026-12-27 18:00 EST.
  - **Columbus Day (2026-10-12)** and **Veterans Day (2026-11-11)** remain normal trading sessions.
- **Source basis:** verified live against Massive `GET /futures/v1/schedules?product_code=MNQ&session_end_date.gte=2026-09-01&session_end_date.lte=2026-12-31&limit=1000&sort=session_end_date.asc` on 2026-12-21 (HTTP 200, status `OK`): 518 raw records, 259 distinct `(session_end_date, event, timestamp)` events across exactly 85 session dates (`pre_open`/`open`/`close`), with duplicate records collapsed. Mapping `open` → next `pre_open`/`close` across all 85 dates produced **0 differences** from the pinned calendar intervals in UTC. Massive is the contracted provider and the live reference source; no direct CME account or pull is required. See [calendar provenance evidence](2026-12-21-tp-m1-calendar-provenance-evidence.md) for the sanitized probe summary and exact reproducible commands. Direct CME pages return Akamai HTTP 403 from this environment, an environment constraint rather than a pending action. CME notes holiday hours are subject to change; the pinned version/hash above is authoritative for this milestone and must be reconfirmed before any later extension.
- **Validation:** loaded successfully with `CalendarLoader.load` (85 sessions, 1 closed date); `TradingDateBounds` test coverage verifies DST, early closes, and naive-midnight partiality. Reproducibility check: `scripts/market-data/verify_tp_m1_calendar.py` verifies the pinned file/hash/schema locally and with `--env-file /tmp/opencode/massive.env --fetch-massive` verifies all intervals against live Massive schedules and that the reconstructed YAML matches the pinned SHA-256; it fails clearly when the local file is absent or changed.
- **Runtime pinning and composition status:** `CalendarLoader.loadPinned` verifies the file SHA-256 and `TpM1Acquisition` uses it, but the production CSV replay app (`TradingApplication`/`MarketDataProperties`) verifies only the calendar version, not the digest. `TpM1Acquisition` is an implemented host class verified synthetically and constructed only in tests; no production Spring/application composition invokes `TpM1Acquisition`, `resolveContract`, or the pinned calendar. Production composition remains pending (the D3 specification adds no new CLI subcommand).

## 3. Approved metadata policy (D03/D06)

- **Instrument:** single actual contract `MNQZ6`; product `MNQ`; group `NQ`; venue `XCME`.
- **Stable contract ID:** `MNQ|XCME|MNQZ6`; ticker `MNQZ6` is the vendor alias.
- **Effective dates:** first trade date `2025-09-19`; last trade/settlement date `2026-12-18`; active on the evaluation window (November 2026) and resolved via historical point-in-time lookup with the as-of date.
- **Tick / currency / multiplier:** trade tick `0.25` (vendor-verified); currency `USD`; multiplier **USD 2 per point** for CME MNQ — vendor-verified through live Massive `GET /futures/v1/products?product_code=MNQ&date=2026-11-20` (`type=single`, `unit_of_measure=IPNT`, `unit_of_measure_qty=2.0`, `trade_currency_code=USD`, price quotation `U.S. dollars and cents per index point`) and corroborated by official CME contract specifications and Rulebook Chapter 361. See [metadata evidence](2026-12-21-tp-m1-metadata-evidence.md) and reproducible script `scripts/market-data/verify_tp_m1_metadata.py`. TP-M1.2 certification pins both `/contracts` and `/products` records in the manifest.
- **Validation policy:** root-only or unknown metadata is rejected (`MD_METADATA_UNKNOWN`); ticker/product/venue/tick/date mismatches, spreads/combinations, inactive as-of dates, and missing required fields are rejected. Implemented in `MassiveHistoricalProvider.resolveContract` / `MassiveContractCodec` and covered by T03 tests.
- **Manifest policy:** dataset manifest pins ticker `MNQZ6`, product `MNQ`, venue `XCME`, contract ID, tick size, multiplier, currency, dates, and rights reference.

## 4. Approved profile policy (§5.2 gap resolution)

- **Restricted profile:** `TTFM_2027_POC_FIXED_H4_M15`.
- **Effective configuration:** installed native defaults (`TtfmProfileConfig`, `SPEC_VERSION` 0.7) plus `forInstrument` injection of `contractId` and `tickSize` from instrument facts and `quantity` from `trading.backtesting.quantity`.
- **Frozen mandatory defaults:** `minStopTicks=8`, `entryOffsetTicks=2`, `targetR=2.0`, `minRoomR=2.0`, cutoffs `confirmationCutoff=11:00 ET` / `entryCutoff=14:00 ET`, `flattenLeadMinutes=1`, `timeframePair=H4/M15`, `wickConfirmation=FOUR_HOUR_CLOSURE`, `smtMode=OFF`, `selectionPolicy=FIXED_4H_15M`.
- **Overlay rule:** no new profile-settings configuration schema; any overlay key without an installed channel is rejected. `effective-config.yaml` and its hash are produced by TP-M1.3.
- **Maintainer approval:** profile and metadata policies approved 2026-12-21 under the maintainer instruction to treat approvals as granted.

## 5. Local DB readiness (U3)

- **Service:** `docker compose -f compose.timescaledb.yaml up -d --wait` brought up the pinned image `timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31`, binding `127.0.0.1:5432`; container healthy.
- **Credentials:** four local passwords generated for this environment and stored only in owner-only `/tmp/opencode/tp-m1-db.env` (mode `0600`, outside the repository); no secrets are committed or echoed.
- **Bootstrap:** compose initialization ran `scripts/market-data/bootstrap.sql`; server reports PostgreSQL 17.6 and TimescaleDB 2.23.1; UTC session timezone.
- **Migrations:** applied packaged `V001`–`V007` through Flyway 12.11.0 as `market_data_migrator`; result `migrated=7 target=007`.
- **Readiness CLI:** both operational roles passed from the packaged jar:
  - `market_data_reader`: `DatabaseReady profile=timescaledb`, exit `0`.
  - `market_data_writer`: `DatabaseReady profile=timescaledb`, exit `0`.
- **Startup test:** `DatabaseProfileStartupTest` — 14 tests, 0 failures, 0 errors, 0 skipped.
- **Durable operator workflow:** `scripts/market-data/local_db_readiness.py` with packaged Flyway 12.11.0 helper `scripts/market-data/FlywayMigrate.java`; see [local DB runbook](2026-12-21-tp-m1-local-db-runbook.md) for prerequisites, owner-only env template, migration/readiness commands, credential rotation, and sanitized command evidence.

## 6. Synthetic CI

- `./mvnw -B verify`: **BUILD SUCCESS** — 305 `trading-app` tests, 0 failures/errors/skipped (re-verified 2026-12-21 after TP-M1 review fixes at code revision `29e9e50`; the initial G1 evidence record `0274a5c` recorded 298 tests); compilation with Error Prone, architecture checks, Spotless, and aggregate JaCoCo coverage gate green. Reproducible sanitized command evidence: [TP-M1 command evidence](2026-12-21-tp-m1-command-evidence.md).
- Network-disabled offline smoke (`unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am '-Dtest=SyntheticReplayTest,DatabaseProfileStartupTest#offlineReplayDoesNotCreateOrConnectToDatabase' -Dsurefire.failIfNoSpecifiedTests=false test`): **BUILD SUCCESS** — 3 tests, 0 failures/errors/skipped.

## 7. G1 decision

G1 remains **PENDING**. Three of the four threshold components are recorded; the rights component is not satisfied:

1. Written scoped data authorization — **NOT SATISFIED (U1 open).** A maintainer policy and terms record exists in §1, but no account-specific written vendor authorization exists and verified storage, backup, and purge controls on licensed copies and recovery paths remain pending. Licensed acquisition/persistence stays blocked at `SYNTHETIC_ONLY` until both are recorded.
2. Approved calendar/metadata/profile policies — pinned and recorded (U2).
3. Local DB readiness — running, migrated through V007, readiness verified for reader and writer (U3).
4. Synthetic CI — verify and network-disabled smoke green.

**G1 PENDING (corrected).** U2 and U3 are closed; U1 remains open. This record captures the maintainer policy position and local readiness only; it does not establish vendor authorization or verified storage, backup, and purge controls. Licensed acquisition/persistence remains blocked at `SYNTHETIC_ONLY` pending account-scoped written vendor authorization and verified controls. TP-M1.2 licensed work cannot proceed until G1 closes and production composition exists: `TpM1Acquisition` is an implemented host class verified synthetically, constructed only in tests, and no production Spring/application composition invokes `TpM1Acquisition`, `resolveContract`, or the pinned calendar; the production CSV replay app verifies only the calendar version. The licensed benchmark remains unverified and outside the `BACKTEST`-only POC.
