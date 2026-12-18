# Market Data Platform — TimescaleDB POC change specification v0.2

**Date:** 2026-12-18 | **Status:** Proposed implementation design; owner has requested TimescaleDB in POC | **Change ID:** add-timescaledb-to-market-data-poc | **Mode:** BACKTEST_ONLY.

This additive change to the CSV POC specification v0.1 and Alexandrian ADR log v0.1 makes TimescaleDB active in M0/M1 instead of deferred. It does not overwrite either document or claim that their OpenSpec changes have been applied. Read this addendum together with the original 13 sections; the explicit overrides below take precedence for the proposed v0.2 profile. No implementation, SQL migration execution, API download, or paid subscription is authorized by this document.

## 1. Decision and scope

Retain Massive Basic historical M1 acquisition, NQ/ES/YM/GC, two calendar months minimum, four attempts/minute, all seven local aggregates and the under-600-second cold target. Preserve raw licensed archive and canonical M1 CSV as reproducible recovery/interchange artifacts. TimescaleDB becomes the authoritative published query store for the DB-backed POC. TA4J, strategies and replay consume the storage-independent repository. CSV-only mode remains useful for synthetic tests; no automatic fallback from failed database import to a new CSV dataset.

Databento is an optional provider adapter/independent validation path, not required to pass the zero-subscription-cost POC. Do not merge vendor records silently. Source selection and license evidence are per dataset; comparisons occur in separate snapshots. No real data before written account-specific rights approval covering local DB storage, CSV/archive, non-display research, derived aggregates, backups and purge. No live trading.

## 2. Architecture and ownership

```mermaid
flowchart TD
 A[Massive Basic REST] --> B[Rate limited acquisition and validation]
 D[Optional Databento provider] -. separate licensed dataset .-> B
 B --> C[Raw archive and canonical M1 CSV]
 C --> E[PostgreSQL COPY staging]
 E --> F[TimescaleDB M1 hypertable]
 G[Versioned exchange calendar and bucket mapping] --> H[SQL aggregate job]
 F --> H
 H --> I[Versioned aggregate hypertable]
 I --> J[Database dataset publication transaction]
 F --> J
 J --> K[Snapshot repository SPI]
 K --> L[TA4J / deterministic replay]
 C -. explicit offline synthetic adapter .-> K
```

Single local Docker Compose TimescaleDB/PostgreSQL service and Java application. Java 25, Spring Boot 4.x, Maven, com.melg.trading, Spring RestClient, Bucket4j, Commons CSV, NIO, Spring JDBC/JdbcClient, PostgreSQL JDBC COPY, Flyway and TA4J; Testcontainers for DB tests; Micrometer optional local Prometheus/Grafana. Pin compatible PostgreSQL/TimescaleDB image and dependencies before implementation, not floating latest. Local volume on protected disk, DB localhost only, least-privilege application roles, credentials injected externally. DB migrations run before timed ingestion; verify extension/version, timezone, schema and storage capabilities. No external DB service or cloud.

## 3. Repository and data model

Use the original Candle and MarketDataRepository ports; add TimescaleDbMarketDataRepository and DatasetWriter adapter. Avoid exposing SQL types to strategies. Keep CSV adapter for test/recovery. The store has one writer and versioned immutable data while rights valid.

| Relation | Type | Key/role |
|---|---|---|
| dataset_generation | Regular | dataset_id; state, source, range, content hash, manifest/rights references |
| dataset_current | Regular | profile_id -> committed dataset_id; atomic pointer |
| instrument / futures_contract | Regular | stable identity, venue, effective tick, expiry, product metadata |
| trading_session / tradable_interval | Regular | dataset/calendar version, product, trading date, ordered UTC intervals |
| contract_rollover | Regular | dataset/root/effective time; evidence and policy hash |
| candle_1m | Hypertable | (dataset_id, contract_id, bar_start) |
| candle_aggregate | Hypertable | (dataset_id, contract_id, timeframe, bar_start) |
| bucket_membership / bucket_definition | Regular | dataset/calendar/policy, contract, timeframe, minute-to-bucket membership, actual start/end and eligibility |
| ingestion_checkpoint / quality_issue | Regular | frozen plan and state, classified gaps and conflict metadata |

Hypertables partition on TIMESTAMPTZ bar_start; unique keys include it (required by TimescaleDB). Use PostgreSQL NUMERIC without an arbitrary scale cap that could silently round vendor prices; Java BigDecimal, BIGINT volume with checked sums/overflow, nullable dollar_volume/transactions, documented UTC microsecond precision sufficient for minute-aligned bar starts/ends; preserve raw epoch-nanosecond fields in source archive if needed. For aggregates keep expected/observed/verified-no-trade counts, quality, available_at and trading-date/week labels. No candle across contracts. Source lineage from generation manifest and raw page hashes. Initial chunk interval 7 days is suggested, benchmark before tuning. No automated retention/drop/compression policies in the initial POC.

## 4. Consistent ingestion and publication

1. Freeze licensed plan; archive raw bytes and page metadata, then checkpoint. Validate/canonicalize M1 CSV; stage a verified generation with hashes. Never expose it as current DB-backed dataset before the DB commit.
2. Stream COPY into staging; validate schema, counts, keys and exact logical hash. Identical duplicate keys deduplicate, conflicting rows block for correction review. Do not use silent overwrite or mixed-provider records.
3. Import validated M1 to a new dataset_id, preserving prior generations. Persist metadata and calendar mapping, compute direct M1 aggregates and validate quality/lineage. Large writes may commit staged generation rows independently; repository only exposes published generations.
4. In one final DB transaction mark generation PUBLISHED and switch dataset_current. Prior published snapshots stay available only while licensed. Avoid distributed dual-write: DB pointer is authority and archive generation is immutable evidence; DB manifest references verified archive. CSV export/pointer is derivative and can be reconciled afterward. If DB fails before final commit, resume from staged CSV/DB checkpoint; no partially loaded snapshot visible. No stale fallback.
5. On restart verify archive and staging hashes, detect orphaned imports and retry or quarantine, not create duplicates. Corrections create a new generation, rebuild affected aggregates and dependent roll maps. Pin dataset_id during replay; do not chase current pointer.
6. on suspension immediately deny affected queries, including direct DB consumers via role/access control; on end of applicable CME rights purge affected DB rows, aggregate materializations, WAL/backup copies, archives and derived reconstructible results as required. Before real data, validate deletion architecture with provider/DB operator including physical/WAL/backup retention; if it cannot comply, synthetic-only mode. No claim that SQL DELETE alone physically purges data.

## 5. Aggregation policy

The strategy contract remains direct M1 OHLCV, exact decimals, calendar-aware closes, no fabricated candles or lookahead. Java CalendarService generates a versioned bucket mapping once per generation. SQL groups validated M1 by dataset/contract/timeframe/bucket start, joins calendar/bucket metadata, and reduces O first by bar_start, H max, L min, C last by bar_start, V checked sum, optional sums null if any required value absent. Derive coverage counts independently from schedule and verified no-trade evidence; do not count absent rows as observed. D1/W1 include scheduled breaks without synthetic prices; exclude partial-range, unresolved or clipped intraday bars from strict strategy patterns as v0.1.

| Frame | Baseline implementation | Alignment |
|---|---|---|
| M5, M15, M30, H1 | SQL materialization with explicit bucket mapping | Local clock, split scheduled breaks |
| H4 | Same SQL reducer using Java-generated mapping | Proposed NY 18:00 anchor, clip at product session boundaries |
| D1 | Same SQL reducer per trading-session mapping | Product exchange trading date |
| W1 | Same SQL reducer per trading-week mapping | Monday-based exchange trading dates, actual final close |

For POC, materialize **all seven** aggregates into immutable versioned rows; no real-time aggregation or automatic refresh dependency for deterministic replay. Continuous aggregates are a separate optimization experiment for regular intraday buckets only if clipped/holiday/DST behavior and snapshot semantics are proven identical. Official Timescale docs require time_bucket on the hypertable partition column; refresh windows only refresh fully fitting buckets and timezone needs explicit treatment. A naive UTC time_bucket('1 day') cannot represent arbitrary exchange schedules. Keep Java reference reducer as independent parity oracle and CSV-only adapter. No extra vendor calls. For future optimization, use materialized-only CAGGs, refresh explicitly, verify complete snapshot and never expose unclosed buckets.

## 6. Revised milestones

| Phase | Added/changed work | Existing work retained |
|---|---|---|
| M0 | Docker Compose, PostgreSQL/TimescaleDB extension, Flyway, Testcontainers, credentials/permissions and licensing including DB purge | Java foundation, synthetic tests, approval gate |
| M1 | Hypertables, generation/metadata tables, TimescaleDB repository, COPY staging, DB transaction publication | Canonical CSV, raw hashes, SPI |
| M2 | No change | Massive contract discovery, pacing, sessions |
| M3 | Resumable CSV-to-DB import and checkpoint reconciliation | Pagination, raw collection, incremental overlap |
| M4 | SQL constraints, CSV/DB digest parity, coverage gate | Data quality and gap evidence |
| M5 | SQL aggregation of all seven frames, independent Java oracle, DST/session parity | Session/holiday rules |
| M6 | Persist versioned causal roll map, reset event | Actual contracts, GC cutoff, no cross-contract candles |
| M7 | TA4J replay from DB snapshot; CSV/DB equivalence | Closed-bar ordering, exact values |
| M8 | Measure cold collector through DB aggregate commit, purge drill and real-data permission | Strict under-600-second target and all acceptance tests |

## 7. EARS change requirements and acceptance scenarios

New IDs extend existing MD-001–026. They refine MD-009/010/019/023/024; MD-024 future migration acceptance is now required for the active DB adapter. Existing EARS scenarios remain unless explicitly overridden by this change.

### MD-027 — Local database readiness (M0)
WHEN DB-backed POC starts, the application SHALL verify compatible local TimescaleDB extension, migrated schema and authorized application role before ingestion.
- P: GIVEN pinned compatible image and completed migrations WHEN startup runs THEN DB repository is ready.
- N: GIVEN absent extension, failed migration or unreachable DB WHEN startup runs THEN block DB ingestion; do not silently switch repository.

### MD-028 — Hypertable data fidelity (M1/M4)
WHEN importing canonical M1, the database adapter SHALL preserve snapshot identity, unique key, exact prices and nullable fields; validate the CSV/DB logical digest.
- P: GIVEN exact decimals, UTC minute boundaries and repeated equal rows WHEN imported THEN one row/key and equal logical digest.
- N: GIVEN conflicting duplicate, precision loss or invalid bar WHEN loaded THEN rollback staging attempt or mark blocked, with prior published dataset intact.

### MD-029 — Transactional publication and recovery (M1/M3)
WHEN the generation passes validation and aggregate parity, the database SHALL publish it and change current pointer atomically; interrupted imports SHALL remain invisible and resumable.
- P: GIVEN staged verified generation WHEN final transaction commits THEN readers see the new full snapshot and pinned readers retain the old.
- N: GIVEN failure after COPY or during final commit WHEN restarted THEN recover or quarantine stage; never expose incomplete/mixed generation.

### MD-030 — Session-aware SQL aggregation (M5)
WHEN generating M5/M15/M30/H1/H4/D1/W1, the database SHALL reduce M1 using versioned product-specific bucket mappings with the v0.1 quality and closed-bar rules.
- P: GIVEN minute fixtures including DST, short day and break WHEN SQL and Java aggregate THEN exact keys, OHLCV, optional sums, quality and actual end agree.
- N: GIVEN partial range, unknown open minute or attempted cross-contract reduction WHEN preparing strict snapshot THEN block affected scope; no fabricated price.

### MD-031 — Repository equivalence (M7)
WHEN replay uses a DB snapshot rather than CSV, the application SHALL produce equivalent ordered events and exact logical digest for same permitted input/policy.
- P: GIVEN identical synthetic fixture WHEN replayed through both adapters THEN digest and TA4J outputs agree.
- N: GIVEN invalid H4 alignment, wrong numeric scale or future candle visibility WHEN comparing THEN fail parity and prohibit acceptance.

### MD-032 — Database-aware revocation (M0/M8)
IF affected data entitlement is suspended or ends, the system SHALL deny access immediately and execute required purge of DB, archive and derived copies, including retention mechanisms as applicable.
- P: GIVEN synthetic revocation fixture WHEN revoke runs THEN affected generations unavailable and inventory/purge evidence recorded.
- N: GIVEN backup/WAL recovery could restore revoked data WHEN validating retention controls THEN fail real-data gate pending compliant approach.

### MD-033 — Cold end-to-end target (M8)
WHEN benchmarking a licensed cold two-month four-product run, the application SHALL measure discovery through DB publication of all eight timeframes and count success only if elapsed <600 seconds with complete strict coverage and rate compliance.
- P: GIVEN complete cold run lasting 540 seconds including COPY and aggregates WHEN accepted THEN PASS.
- N: GIVEN 600 seconds or incomplete DB generation WHEN evaluated THEN FAIL target, checkpoint/resume; no bypass of limits.

## 8. Traceability and prior decision changes

| New ID | Baseline relationship | Evidence |
|---|---|---|
| MD-027 | M0, MD-019/026 | startup positive/negative |
| MD-028 | MD-009/011/019 | exact CSV/DB digest and conflict test |
| MD-029 | MD-007/008/010/025 | fault injection + snapshot pin |
| MD-030 | MD-013/014/015/016 | SQL/Java independent oracle |
| MD-031 | MD-019/020/021/024 | deterministic cross-adapter parity |
| MD-032 | MD-002/022/026 | license denial and purge drill |
| MD-033 | MD-003/006/023 | timed end-to-end benchmark |

The original seven ADRs and 26 EARS requirements are not deleted or renumbered; original ADR-001, ADR-004, ADR-005 and ADR-007 plus namespaced MDP-ADR-001/004/005/013/015/016 are refined or partially superseded for the DB-backed POC. Other licensing, rollover, data quality, rate limiting and source decisions remain binding proposals. The original standalone log contains 16 ADRs; add the following records, do not rewrite history.

## 9. MDP-ADR-017 — Activate TimescaleDB alongside canonical CSV (Alexandrian)

**Status:** Proposed technical design | **Phase:** M0/M1/M3/M7 | **Supersedes:** CSV-only/defer-DB portions of MDP-ADR-001, 004, 005, 015 | **Requirements:** MD-027–029, MD-031, MD-032.

### Prologue (Summary)
In the context of a local futures research platform, facing the need for efficient queries and future growth while preserving repeatable input data, we decided for an active TimescaleDB repository with canonical CSV recovery artifacts to achieve scalable storage and snapshot reproducibility, accepting local database deployment, migrations and additional data-governance controls.

### Discussion (Context)
CSV-only minimizes infrastructure but postpones database contract testing. DB-only removes portable fixtures and raw recovery artifacts. The user explicitly requested adding TimescaleDB to this POC; retaining CSV is a proposed implementation decision. Duplicate authorities introduce split-brain risk, so choose DB as authoritative published query store.

### Solution (Decision)
Local DB via Compose, Flyway, exact keys and COPY staging. CSV/archive remains licensed immutable source evidence; one DB publication transaction switches dataset pointer. Explicit CSV mode for synthetic/offline parity; no automatic fallback. Include database retention and purge verification before real usage.

### Consequences (Results)
Query efficiency, reproducible inputs and earlier migration parity; cost: disk duplication, DB operation and retention governance. Verify all acceptance scenarios above. Revisit if local disk limits, licensing or DB version compatibility block use. No measured performance/implementation yet.

## 10. MDP-ADR-018 — Materialize session-aware aggregate snapshots in SQL (Alexandrian)

**Status:** Proposed | **Phase:** M5/M8 | **Refines:** MDP-ADR-012, 013, 016 | **Requirements:** MD-030, MD-031, MD-033.

### Prologue (Summary)
In the context of generating seven higher timeframes, facing exchange schedules and unstable refresh visibility, we decided for explicit SQL materialization using versioned calendar bucket maps to achieve deterministic aggregation directly from M1, accepting application-managed refresh and parity tests.

### Discussion (Context)
Continuous aggregates can improve recurring query performance but require time_bucket and refresh semantics; arbitrary session breaks and H4 anchor clipping complicate equivalence. Java-only aggregation remains viable but misses the opportunity to prove DB aggregation and storage. Both SQL and Java need same precise session model.

### Solution (Decision)
Generate bucket membership in Java from authoritative schedule, reduce in PostgreSQL/TimescaleDB SQL, persist immutable generation-keyed aggregates; Java reference reducer is reconciliation oracle. Explore CAGGs only if same semantics and snapshot visibility demonstrated. No partial or future bars exposed.

### Consequences (Results)
No extra API calls; deterministic all-frame snapshots; more SQL and mapping fixtures than naive time_bucket and extra storage. Verify independent reducer parity and cold SLO; actual results pending.

## 11. Sources and limitations

Base: MarketDataPlatform-CSV-POC-Specification-v0.1.md and MarketDataPlatform-ADR-Alexandrian-v0.1.md, current saved versions reviewed. Relevant official documentation:
- https://www.tigerdata.com/docs/build/performance-optimization/hypertables-and-unique-indexes (unique indexes include partition columns)
- https://www.tigerdata.com/docs/build/continuous-aggregates/create-a-continuous-aggregate (time_bucket requirement and refresh)
- https://www.tigerdata.com/docs/learn/continuous-aggregates/time-and-continuous-aggregates (explicit timezone)
- https://www.tigerdata.com/docs/reference/timescaledb/continuous-aggregates/refresh_continuous_aggregate (refresh whole buckets)

No code, database, OpenSpec CLI validation, authenticated calls or benchmark run here. Exact DB image/extensions, latency, hardware/storage estimates, H4 parity, GC cutoffs and all licensing/retention permissions remain subject to validation. The SQL materialization strategy, seven-day chunk interval, retention of CSV and optional Databento are proposed design choices. To integrate, review this addendum and merge the new EARS requirements/ADRs into the existing OpenSpec change before implementation; keep original baseline for history.
