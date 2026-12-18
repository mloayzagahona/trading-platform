# Market Data Platform — CSV POC Specification

**Version:** 0.1 | **Date:** 2026-12-18 | **Status:** Proposed / BACKTEST_ONLY | **Change:** add-csv-market-data-poc  
**Group:** com.melg.trading | **Stack:** Java 25, Spring Boot 4.x, Maven, Apache Commons CSV, Java NIO, Bucket4j, Spring RestClient, TA4J.

This is an additive companion to TradingPlatform-POC-Specification-v0.1.md (C01 market data engine) and Ttfm2027Strategy-SpecificationV0.7.md. Their current Library versions were consulted for scope and 13-section conventions. This document does not modify them, their strategy rules, or their MNQ/MGC execution scope. NQ/ES/YM/GC are research data roots; they are not substitutes for micro-contract execution prices. SHALL denotes proposed binding acceptance criteria, not already implemented behavior. No source code, data downloads or authenticated tests are included.

## 1. Purpose and scope

Acquire at least two calendar months of historical minute OHLCV for Nasdaq-100 E-mini (NQ), S&P 500 E-mini (ES), Dow E-mini (YM), and Gold (GC). Build a local, repeatable, licensed CSV dataset plus M5, M15, M30, H1, H4, D1, W1. Provide both actual-contract views and a separately versioned root selection map. Target a cold acquisition, validation, storage and aggregate build under ten minutes, without spending or exceeding the free API entitlement. Support daily catch-up on demand, deterministic historical replay and TA4J; do not connect to a broker.

| Product | Exchange | Role |
|---|---|---|
| NQ | CME | Nasdaq strategy research |
| ES | CME | SMT pairing |
| YM | CBOT | Independent SMT reference |
| GC | COMEX | Gold/Mulham research |

## 2. Architecture and model overview

```mermaid
flowchart TD
  P[Massive REST] --> R[Shared paced client]
  R --> D[Discovery and calendar]
  D --> Q[Download planner]
  R --> A[Immutable raw page archive]
  Q --> R
  A --> V[Normalize and validate]
  V --> C[Canonical M1 CSV]
  D --> G[Session aggregator]
  C --> G
  C --> L[Roll mapping]
  G --> M[Versioned manifest]
  L --> M
  M --> S[Snapshot repository SPI]
  S --> T[TA4J and replay C01/C02]
  F[Future TimescaleDB] -. alternative adapter .-> S
```

Single local JVM and single writer per data root; readers pin a committed generation. The application supports plan, acquire, resume, validate, aggregate, replay, and purge operations (proposed CLI semantics). Network access only during authorized acquisition; replay needs no network. No database, Spring Batch, Kafka, or container dependency. Data lifecycle is DISCOVER → PLAN → FETCH → NORMALIZE → VALIDATE → AGGREGATE → PUBLISH; failure yields INCOMPLETE or BLOCKED rather than an apparently successful partial snapshot.

## 3. Configuration

Proposed YAML (not vendor properties). Real access is disabled by default; approvals are external evidence, not a boolean that substitutes for a license. Pin versions in Maven dependency management at implementation; enforce JDK 25, reproducible build and dependency compatibility. Freeze configuration and calendar per run.

```yaml
trading:
  mode: BACKTEST_ONLY
  market-data:
    provider: massive
    repository: csv
    data-dir: ./market-data
    products: [NQ, ES, YM, GC]
    history-months: 2
    warmup-sessions: 10 # proposal, override per strategy
    eligibility:
      historical-lag: 8h
      safety-lag: 15m
      require-license-evidence: true
      real-data-enabled: false
    massive:
      base-url: https://api.massive.com
      api-key: ${MASSIVE_API_KEY}
      requests-per-minute: 4
      minimum-interval: 15s
      page-size: 50000
      reference-page-size: 1000
      max-attempts: 5
      request-timeout: 60s
      retry-base: 65s
      retry-max: 10m
    acquisition:
      workers: 1
      target-duration: 600s
      overlap-sessions: 2
    csv:
      partition: UTC_START_MONTH
      schema-version: 1
      enforce-atomic-move: true
    aggregation:
      timeframes: [1m, 5m, 15m, 30m, 1h, 4h, 1d, 1w]
      zone: America/New_York
      h4-anchor-local: '18:00'
      exclude-truncated-pattern-bars: true
    rollover:
      policy: PREVIOUS_SESSION_VOLUME
      lead-sessions: 1
      require-approved-delivery-cutoff: true
    quality:
      unresolved-gap-policy: BLOCK
    replay:
      precision: 34
      rounding: HALF_EVEN
      closed-bars-only: true
```

Validate product allow-list, positive durations, no gaps between request pages, page sizes, rounding, directory ownership, same-filesystem staging, approved plan and date range before fetch. Use UTC for persisted instants; New York for strategy clocks, product schedule events for true session boundaries. No hard-coded current contract identifiers.

## 4. Definitions and formal rules

- Interval [start,end); M1 availability is barStart + 60 seconds in event time, not retrieval time. This models historical event-time replay, NOT access to real-time data on Basic. RetrievedAt and provider recency are separate audit fields. Do not simulate live availability of an 8-hour-old feed.
- Freeze asOf UTC at run start. Eligible end is the latest common fully completed session close no later than asOf minus 8h15m; start is that end converted to New York local date-time minus two calendar months, expanded backward to the relevant session open. Record exact requested and actual coverage. Warmup is separate and can expand the download; align full weeks when necessary, but don't count warmup performance as trading.
- Product root ≠ contract. Contract identity = venue + root + full expiry or stable provider ID, with ticker as alias. A year-digit symbol alone is not a durable identity. Prices exact BigDecimal; volume long in units of contracts; transactions map to nullable tradeCount. No implied settlement, adjusted prices or notional value. VWAP = sum(dollarVolume)/sum(volume) if all numerator fields present and denominator positive; use configured MathContext for division. If absent, VWAP is unavailable, never silently approximate.
- Canonical unique key (contractId,timeframe,barStart); byte order UTC chronological then stable ID. No forward fill. Distinguish expected trading minutes, scheduled closed intervals, no-trade evidenced minutes, unknown holes, and pre-listing/post-expiry.
- Bucket reduction: O=first eligible O, H=max H, L=min L, C=last C, V=sum V; dollar volume and transactions sum only when all source values present, otherwise null. Sum integer values with overflow checks. Empty bucket has coverage status but no artificial candle.
- Event time for a bucket is actual exclusive interval end (including schedule clipping); emit only after end. An incomplete range or unknown coverage is not a completed eligible bucket. Known no-trade intervals can contribute zero to completeness counts without generating synthetic price data.
- M5/M15/M30/H1 align to local clock minute/hour boundaries; H4 proposed local anchors 18:00, 22:00, 02:00, 06:00, 10:00, 14:00. Construct boundaries using ZoneRules, convert to UTC, preserve both offsets during repeated hour for hourly buckets, skip nonexistent local times; reject ambiguities not resolved by recorded schedule. Split at session end or internal breaks; no candle spans closed intervals for intraday buckets. Mark any clipped intraday candle TRUNCATED, available for inspection but excluded from strict patterns. Standard H4 session tail 14–17 ET is thus 3h, not full H4; strategy-specific TradingView parity needs owner approval.
- D1 spans all tradable intervals of one exchange session, including internal breaks without synthetic rows. W1 groups session dates by ISO Monday-based week, including Sunday evening as Monday session. Complete scheduled holidays/short days are legitimate D1/W1; partial endpoints of a requested range, listing or roll are not. W1 available at actual final scheduled session close, not arbitrary midnight. Use contract-specific series, no cross-contract OHLC.
- Roll selection (proposed research policy): preapprove eligible candidate set and product-specific expiry/delivery safety cutoffs; GC must have an explicit approved first-notice/delivery cutoff from appropriate reference, not simply last trade date. Select initial candidate using volumes from a completed warmup session. At session boundary, keep incumbent unless a later eligible candidate has strictly greater volume in previous completed session (both complete); tie holds incumbent. Mandatory change before cutoff even if volume rule not met; choose eligible successor by prior volume, then expiry, then stable ID. No backwards rolls; missing evidence or safe successor → root unavailable. Record inputs, decisionTime, effectiveTime, policy hash. Mapping may reference only bars of active contract; on switch emit reset and warmup; no price adjustment, no rollover execution.

## 5. Stage requirements

### 5.1 API and discovery (public documentation checked 2026-12-18)

| Endpoint | Parameters (illustrative) | Entitlement |
|---|---|---|
| GET /futures/v1/contracts | product_code=NQ, date=YYYY-MM-DD, active=true, limit=1000, sort=ticker.asc | Basic reference [S3,S6] |
| GET /futures/v1/schedules | product_code=NQ, session_end_date.gte / .lte, limit=1000 | Basic reference [S4] |
| GET /futures/v1/products | product_code=NQ, date=YYYY-MM-DD | Basic reference [S1,S3] |
| GET /futures/v1/aggs/{ticker} | resolution=1min, window_start.gte=epochNs, window_start.lt=epochNs, sort=window_start.asc, limit=50000 | Basic minute data [S2] |

Base https://api.massive.com; actual API contract verified from docs, not authenticated. Use auth in supported header or secret query parameter after smoke test; never persist key in request provenance. Check all pages even if result count < limit; next_url is opaque, only HTTPS exact api.massive.com, correct path/endpoint, no userinfo, no cross-origin redirects. Do not blindly follow staging URLs shown in samples. If cursor expires, replay bounded interval from last verified timestamp with overlap and deduplication, or restart it. Parse integers as long/BigInteger with checked conversion, prices as decimal directly (no double); nanosecond epoch conversion via floorDiv/floorMod. Validate ticker and window for every row. Inspect status and request_id. Provider's transactions → trade_count; dollar_volume → dollar_volume; session_end_date → session_date; window_start → bar_start. Note schedules list events, not ready-made sessions: map recognized open/close/pause/resume event types into nonoverlapping UTC tradable intervals; exclude pre-open. Unknown event types or missing calendar block use until reviewed.

Discovery queries at start/end and intermediate dates around expiry/roll windows; union distinct outright candidates with intersecting first/last trade dates; use product metadata and reference filters to check candidates entering/exiting inside range. Verify scan covers all candidate listing windows, including dates not represented at endpoints; use extra calls or reviewed local metadata if uncovered, never assume endpoint snapshots prove absence. Use date-specific metadata and validate actual ticker forms; current range after March 2026 supports type=single, but historical documentation reports older anomalies; explicitly filter combos. Download incumbent and viable successors with sufficient prior-session warmup to compute causal volumes. GC cutoff and candidates may need operator verification; block if unavailable. Never use future volume to narrow an already simulated decision.

### 5.2 Request planning and timing

Published Basic: 5 requests per minute shared across futures, 2 years history, 8h historical lag, no bulk S3/ticks/quotes. Use 4/min conservative paced schedule, one permit for each attempt including reference/pagination/retry; use a file lock and monotonic clock, wait 60s after unclean restart if recent request history unavailable, and coordinate with other API clients (operator reserves bucket). No account/key rotation. 429 respect Retry-After (date or seconds), otherwise ≥65s with jitter; 5xx/timeouts bounded exponential backoff, 401/403/400 stop; not authorized is not absence. 200 with error payload is failure. Bound request duration by remaining deadline.

Nominal estimate 42 sessions × 1380 minutes × 4 = 231,840 active-contract bars. Eight theoretical price pages at 50k (2 per root), not an actual contract-aware count. Example cold budget: 8 discovery pages (2 dates × 4), 4 schedules, 4 products, 16 price pages incl. overlap/warmup, 4 extra reference or retry calls = 36 attempts × 15s ≈540s, leaving 60s for non-overlapping latency/finalization. This is optimistic and not a guarantee: new candidates, metadata queries, pagination, gaps or retries can exceed it; 40 starts in 600s is the approximate hard pacing ceiling, not a completion guarantee. Precompute plan budget, reuse verified reference cache on warm runs, pipeline local processing without additional HTTP workers. Stop/checkpoint at budget, report target missed and resume; no truncation or skipping contracts to hit target. Cold SLO includes metadata, transfer, validation, disk, all aggregates, checksums and pointer commit; no cached provider data. Pre-approved licensing and established runtime are prerequisites; benchmark them separately from collection time. Track rate-wait, network, CPU, disk, bytes, rows, expected/actual coverage and attempts.

### 5.3 Persistence and normalization

Directory convention:
```text
market-data/
  raw/<sha256>.json
  raw-meta/<request-fingerprint>/<page-id>.json
  staging/<run-id>/
  snapshots/<generation>/
    metadata/{instruments,contracts,sessions,rollovers}.csv
    canonical/<root>/<contract-id>/<tf>/<YYYY-MM>.csv
    quality/{gaps,conflicts,rejections}.csv
    manifest.json
  checkpoints/<plan-id>.json
  current.json
```

Raw response bytes exact, write once while licensed, plus sanitized request parameters, response hash/request id/receivedAt, page/cursor lineage and plan id. Raw objects may contain licensed data; no git commits, cloud sync, shared drives or automatic remote backup. Use permissions limited to user, restrictive directories, no symlink escape. Canonical partition UTC bar_start month (including W1); read adjacent partitions as needed for interval intersections. RFC 4180 CSV, UTF-8 no BOM, comma, LF, header fixed, decimal plain string (no scientific notation), ISO UTC instants, ISO dates; nullable fields empty only. Use stable formatting and deterministic sort for byte-level data hash. Schema:
```csv
root,venue,contract_id,ticker,timeframe,bar_start,bar_end,session_date,open,high,low,close,volume,dollar_volume,trade_count,source_bar_count,expected_trading_minutes,observed_minutes,verified_no_trade_minutes,quality,source
```
For W1 session_date is last represented session date; use metadata bucket bounds and week ID. M1 from provider uses source_bar_count=1; expected/observed=1. For aggregated bars, quality COMPLETE, TRUNCATED, PARTIAL_RANGE, UNKNOWN_GAP or INVALID; precedence INVALID > UNKNOWN_GAP > PARTIAL_RANGE > TRUNCATED > COMPLETE; record reasons separately. Observed counts cannot exceed expected; known no-trade counts need evidence; unknown count=expected-observed-verified_no_trade. Include partition rows/size/hash, min/max timestamps, data coverage and issue counts, source page lineage, calendar and roll mapping digest, code and schema versions, normalized config digest, license evidence reference and acquisition date in manifest. Hash sorted logical rows/metadata separate from run id and retrievedAt for repeatability. Extra execution timestamps excluded from deterministic content digest.

Checkpoint: planId, frozen range, candidate identities, query fingerprint, last durable page digest, cursor (redacted/protected), last verified key, range status, attempt count, deadline and retry state. Write .part then force file and atomic move; store checkpoint only after raw and metadata durable. If process stops between page and checkpoint, re-fetch or rediscover exact page; duplicate equal rows collapse, conflicts require reconciliation. Staging and pointer on same filesystem; force file data and directory metadata where supported (test Linux); reject unsupported atomic moves for strict mode. Pointer written last via atomic rename, old generations read-only while licensed, readers pin manifest and validate hashes; use explicit writer lock. Recovery scans unreferenced staging files and resumes or quarantines them. Corrections create new generation only after reviewed conflict and affected aggregates rebuilt. No in-place append to published partition.

### 5.4 Quality and aggregate processing

Validate OHLC ordering, positivity for these instruments if instrument metadata requires, effective tick grid (BigDecimal remainder), volume/transactions nonnegative, minute alignment, range, session membership, no unexpected duplicates, chronological ordering, decimal precision, contract tradability. Negative tests use synthetic data. Missing minute inside trading schedule is not automatically an outage: provider omits no-trade intervals [S2]. Compare a requery/independent authorized evidence if available; empty repeated API results alone do not prove no trade. Classify UNKNOWN if unresolved. Strict publication/replay blocks requested affected active ranges; candidate history gaps block volume decisions if relevant. Structural break during scheduled closure is permitted for D1/W1 only. For short-day intraday marks, complete duration patterns excluded. All higher bars derived from M1 (zero higher-timeframe API calls); validate exact sums and first/last, compare aggregate series to independent test oracle. Report coverage per root/session/contract; no strategy profitability claims.

### 5.5 Licensing and security — implementation gate

[S7–S9] permit only scope of actual entitlement; the public individual agreement describes licensed personal storage, while CME source terms can impose additional restrictions. Confirm in writing with Massive (and CME where required) that this account and Basic historical use allow automated non-display backtests, local raw/canonical CSV retention, higher-timeframe derivation, internal root mapping and backups. Check professional/nonprofessional classification honestly; personal research is not firm use. No payment, purchasing or commercial use. Do not infer non-display rights from a successful HTTP response or marketing examples. No AI/ML training, sharing, redistribution, external services or synthetic feed exports. Treat derived aggregates and reconstructible results as licensed; track all copies, logs, temp and backups. On suspension block reads immediately; when CME license ends immediately purge affected copies (not the general 30-day grace rule); retain only explicitly lawful exceptions with use blocked and separate non-reconstructible personal results only if authorized. Archive immutable while license remains valid, not WORM retention. Record dated evidence, scope, expiry/review date, terms versions, approver and purge confirmation. Reconfirm on plan/terms changes and before refresh or replay. Until approval, synthetic-only development and benchmark fixtures. API subscription $0 advertised, licensing eligibility and any fees not confirmed; if paid rights needed, free POC must use synthetic or an alternative permitted source pending owner decision.

## 6. State machine and lifecycle

Run states: PLANNED → FETCHING → STAGED → VALIDATED → AGGREGATED → PUBLISHED; AUTH_BLOCKED, QUALITY_BLOCKED, DEADLINE, FAILED are explicit terminal-for-attempt states. Resume creates attempt ID under same frozen plan, validates checkpoint and licensing before access. Publication permitted only when all required ranges exhausted and strict coverage resolved. Revocation marks affected generations inaccessible immediately, cancels ongoing jobs and initiates purge inventory; successful purge removes pointer and all linked data as required. A failure report contains operational counts and sanitized IDs, no market data in external logs.

Replay sequence per event time t: (1) process roll events and reset contract context, (2) release all eligible base/aggregate candle closes at t, (3) atomically build multi-instrument snapshot, (4) expose indicators, (5) allow external strategy evaluation. Tie order: product lexicographic, contract ID, timeframe duration ascending (D1/W1 last), start instant. No future high/low, no stale correlated substitute, no processing-clock decisions. For missing correlation mark unavailable. Replay output hash excludes wall-clock run metadata. Historical bar close is simulated availability, not assertion of Basic data delivery. Warmup bars processed before trading enabled; strategy-specific warmup may exceed default.

## 7. Implementation outline (Java/TA4J; no implementation)

Maven packages/modules: trading-market-data-api (contracts), trading-market-data-core (validation/calendar/aggregation/roll/replay), trading-market-data-massive (REST adapter), trading-market-data-csv (filesystem adapter), trading-market-data-app (Boot CLI/config). Can initially use packages within existing trading-core/market-data module to avoid unnecessary new build boundaries; preserve dependency inversion. Java 25 records, BigDecimal and Instant; Spring RestClient for bounded synchronous reads; Bucket4j with paced scheduling and shared process lock; Apache Commons CSV parser/printer, NIO FileChannel force and Files.move ATOMIC_MOVE; JUnit 5, Mockito, local mock HTTP server, JaCoCo/ArchUnit/Maven Enforcer. Use Micrometer timers/counters optional local Grafana; low cardinality product, endpoint and result tags. No raw cursor/key/contract-request-id metric labels.

Contract signatures are descriptive IDL, not Java implementation:

| Port | Operations / guarantees |
|---|---|
| HistoricalMarketDataProvider | discover(query) → page of ContractDefinition; schedules(query) → event page; fetch(ContractRange, Cursor) → RawPage; provider errors typed |
| MarketDataRepository | open(snapshotId) → CloseableSnapshot; find(snapshot, contract, timeframe, startInclusive, endExclusive) → closeable ordered stream of Candle; metadata(snapshot) → contract/calendar/roll definitions |
| DatasetWriter | stage(plan) → staging handle; putPage, writePartition, publish(verifiedManifest) → SnapshotId; abort; no mutation of published snapshot |
| CalendarService | sessions(product, range) → ordered UTC open intervals with trading date; validate completeness |
| CandleAggregator | aggregate(M1 iterator, calendar, timeframe, policy) → bars + quality summary |
| RollSelector | select(previous completed volumes, eligible metadata, prior mapping, session) → decision or unavailable |
| HistoricalReplay | replay(snapshot, range, policy) → ordered event groups; no external API access |
| Ta4jBarAdapter | to closed-series(contract,timeframe,policy,bar stream); DecimalNum policy fixed; index and actual end time retained |

Candle record fields per §5.3, immutable. Range queries select bar_start in [from,to); availability filter is independent and mandatory during replay. Snapshot handles pin generation and close resources; no vendor model or filesystem type in strategy API. TA4J version must be selected and contract-tested for Java 25/Boot 4 compatibility; build closed bars using actual period/end time, DecimalNum (precision 34 HALF_EVEN proposal); reject silently rounded data or cross-contract series. Aggregate availability state stays outside TA4J if its Bar type cannot represent it. No lookahead via prebuilt higher timeframe series; expose as-of slices only. Use existing trading POC MarketData Engine contract as integration boundary, not a conflicting replay implementation.

## 8. Relationship to existing components and future migration

Existing TradingPlatform POC accepts local 1m CSV and calendar; this change supplies validated datasets, not strategy changes. It supports research on NQ/ES/YM/GC but does not replace initial MNQ execution fixtures. TTFM 2027, Protected Swing, SMT, JadeCap and Mulham use causal closed bars; optional VFI and VWAP consume real volume and dollar_volume. No order-flow reconstruction from minute OHLCV. Additional 3m timeframe from full TTFM ladder is explicitly out of this restricted data scope and can be added via same reducer later.

Future TimescaleDB: implement same read/write SPI; map key to contract/timeframe/start unique key with time partition, exact NUMERIC and timestamptz, separate metadata and snapshot IDs; stage import using PostgreSQL COPY; preserve already-computed bucket boundaries and schema; do not rely on naive time_bucket for daily/weekly/DST. Compare row counts, key sets, exact values, coverage, logical hashes and event digests. Shadow-run both adapters using same authorized snapshot, switch configuration only on parity; rollback to CSV while rights valid. No migration or SQL implementation now.

## 9. Decisions and open items

| ADR | Decision (proposed) |
|---|---|
| ADR-001 | CSV local storage, immutable licensed snapshots and SPI |
| ADR-002 | Basic REST, paced 4/min, bounded ten-minute target |
| ADR-003 | Per-contract canonical data, causal root roll map |
| ADR-004 | Direct M1 aggregation, product-specific session calendar |
| ADR-005 | Atomic snapshot publication, checkpoints and digests |
| ADR-006 | Entitlement gate and revocable retention |
| ADR-007 | Deterministic replay, DecimalNum, future adapter parity |

Open before real data: O1 written use/retention authorization and eligibility; O2 actual account entitlement and response schema smoke test; O3 approved GC delivery cutoff and candidate rule; O4 H4 TradingView and early closure parity with strategy specs; O5 exact dependency versions/builder; O6 benchmark on Ryzen 9/32GB/NVMe; O7 classify provider gaps with evidence. O1–O3 block applicable real-data paths; O4 blocks claiming chart/strategy parity; all are visible in run reports. No existing specification edited.

## 10. Formal EARS requirements, tests and milestones

EARS pattern: ubiquitous SHALL, event-driven WHEN, state-driven WHILE, unwanted IF; scenarios map directly to acceptance tests. Each requirement has positive and negative acceptance. All statuses NOT IMPLEMENTED. See ZIP for OpenSpec deltas and RTM.

### MD-001 — Scope and window
The collector SHALL freeze a UTC half-open interval spanning at least two calendar months ending at the latest fully eligible common session close (Basic recency plus safety lag), for NQ, ES, YM and GC.

- **MD-001-P:** GIVEN a frozen eligible end and four products; WHEN planning a cold run; THEN all four have the same requested two-month interval plus configured warmup
- **MD-001-N:** GIVEN a request within the recency embargo; WHEN planning; THEN reject it or explicitly move the end and record the actual interval

### MD-002 — License gate
While account eligibility or permissions for local storage, automated historical processing, aggregation and retention are unconfirmed, the system SHALL disable real-data download and replay; synthetic fixtures remain permitted.

- **MD-002-P:** GIVEN dated documented permission and eligible account; WHEN starting historical acquisition; THEN enable only authorized scope
- **MD-002-N:** GIVEN missing or expired approval; WHEN download or replay is requested; THEN deny it before network or data access

### MD-003 — Shared request budget
The collector SHALL pace every futures HTTP attempt at least 15 seconds apart globally, including discovery, schedules, pages and retries; no more than four attempts in any rolling 60-second window.

- **MD-003-P:** GIVEN concurrent logical jobs; WHEN 8 attempts are scheduled; THEN starts are globally paced and never exceed four in any rolling half-open 60-second window
- **MD-003-N:** GIVEN a fifth attempt inside the window or another writer; WHEN requested; THEN wait or reject the second process without issuing the request

### MD-004 — Contract discovery
When building a download plan, the collector SHALL resolve dated outright contracts and effective metadata for each root, enumerate coverage across the interval, exclude spreads and retain expiry and tick size; unresolved coverage SHALL block publication.

- **MD-004-P:** GIVEN December and March equity contracts plus a spread; WHEN resolving the window; THEN both required outrights and their trade dates are represented
- **MD-004-N:** GIVEN missing expiry or unrecognized contract identity; WHEN validating discovery; THEN fail the plan instead of guessing ticker or maturity

### MD-005 — Pagination and response validation
When fetching an authorized contract range, the collector SHALL request 1-minute bars with stable ascending time order, page size at most 50000, follow validated continuation URLs to exhaustion and verify response status and returned range.

- **MD-005-P:** GIVEN two pages and last page without a cursor; WHEN fetching; THEN archive both and mark range exhausted
- **MD-005-N:** GIVEN a repeated cursor, off-host redirect, unexpected status or malformed page; WHEN fetched; THEN abort the range without committing completion

### MD-006 — Retry and bounded execution
If a transient failure occurs, the collector SHALL honor Retry-After or bounded backoff with jitter, re-acquire the global permit, and checkpoint on deadline; entitlement or authentication errors SHALL stop without paid fallback.

- **MD-006-P:** GIVEN 429 with Retry-After 70 seconds; WHEN retrying; THEN wait at least 70 seconds and obey the shared limiter
- **MD-006-N:** GIVEN 403 or exhausted retry budget; WHEN error occurs; THEN persist incomplete state and exit nonzero

### MD-007 — Raw page integrity
When a successful response is received, the repository SHALL preserve its exact body bytes and redacted provenance in a content-addressed SHA-256 archive before advancing its checkpoint; raw objects are immutable while licensed.

- **MD-007-P:** GIVEN a valid page; WHEN persisted; THEN digest matches archived bytes and request metadata excludes credentials
- **MD-007-N:** GIVEN modified archived bytes; WHEN reopening; THEN detect digest mismatch, isolate and refuse publication

### MD-008 — Crash-safe resumability
If acquisition is interrupted, the collector SHALL resume from the last durably committed page or restart the affected range with idempotent normalization; expired cursors SHALL trigger bounded requery.

- **MD-008-P:** GIVEN a crash after raw commit but before cursor checkpoint; WHEN resumed; THEN replay safely without duplicate canonical keys
- **MD-008-N:** GIVEN a cursor expired or checkpoint hash mismatches; WHEN resumed; THEN requery verified range or stop for repair; never skip it

### MD-009 — Canonical partition format
The repository SHALL store UTF-8 canonical CSV by product, contract, timeframe and UTC start month with a unique ordered key, exact decimal values, UTC timestamps and explicit schema/version provenance.

- **MD-009-P:** GIVEN repeated identical M1 rows; WHEN normalized; THEN one ordered canonical row remains
- **MD-009-N:** GIVEN two conflicting rows with the same key; WHEN normalized; THEN flag conflict and refuse silent last-write-wins

### MD-010 — Atomic publication
When publishing a dataset, the writer SHALL validate staged files, force data, atomically move files on the same filesystem, and switch a verified manifest pointer last; readers SHALL see one complete generation.

- **MD-010-P:** GIVEN a reader during refresh; WHEN pointer switches; THEN old or new verified generation is visible, never mixed
- **MD-010-N:** GIVEN unsupported atomic move, disk full or crash mid-build; WHEN publishing; THEN fail closed and preserve prior snapshot

### MD-011 — Bar validation
When normalizing M1, the validator SHALL enforce timestamp alignment, contract identity, session membership, tick-grid OHLC, valid range, nonnegative integral volume and transaction count, and preserve exact dollar volume when supplied.

- **MD-011-P:** GIVEN a valid tick-aligned minute; WHEN parsed; THEN values and original source lineage are preserved
- **MD-011-N:** GIVEN high below close, wrong tick or overflow; WHEN parsed; THEN quarantine and block affected coverage

### MD-012 — Gap treatment
The validator SHALL classify missing minutes using dated sessions, contract activity and provider evidence; unexplained eligible-minute gaps SHALL remain unresolved and block the strict replay profile.

- **MD-012-P:** GIVEN a scheduled break or verified no-trade period; WHEN validating; THEN record classification without fabricating candles
- **MD-012-N:** GIVEN an absent open-market minute with no proof; WHEN validating; THEN mark UNKNOWN and block affected replay

### MD-013 — Session calendar
When assigning a session, the system SHALL use versioned product-specific exchange intervals and breaks, validate provider trading date, and represent timezone conversion using IANA America/New_York and exchange UTC instants.

- **MD-013-P:** GIVEN a session spanning the DST transition weekend; WHEN aligned; THEN actual UTC schedule determines its local boundaries
- **MD-013-N:** GIVEN unknown session event or missing holiday schedule; WHEN aggregating; THEN reject the affected interval rather than assume a regular day

### MD-014 — Intraday bars
When a completed bucket is built, the aggregator SHALL generate M5, M15, M30, H1 and H4 directly from one contract’s M1 rows using explicit alignment, scheduled bounds and OHLCV reduction.

- **MD-014-P:** GIVEN five valid M1 rows; WHEN generating M5; THEN first open, max high, min low, final close and summed volume match fixture
- **MD-014-N:** GIVEN a bucket crossing a break or session boundary; WHEN aggregating; THEN honor clipping and quality flags, not merge distinct sessions

### MD-015 — Daily and weekly bars
When all scheduled intervals of a trading day or trading week have elapsed and coverage is resolved, the aggregator SHALL form D1 by exchange session date and W1 by Monday-based trading-date week, separately per contract.

- **MD-015-P:** GIVEN Sunday evening trades assigned to Monday and a Friday early close; WHEN generating W1; THEN include Monday through Friday sessions with actual final close
- **MD-015-N:** GIVEN an incomplete final week or a range beginning mid-week; WHEN publishing; THEN mark partial and exclude from eligible strategy inputs

### MD-016 — Completeness and optional fields
While a bucket is unclosed, boundary-partial or contains unresolved gaps, the system SHALL withhold it from the strict strategy profile; unknown optional sums SHALL stay null rather than silently treat missing as zero.

- **MD-016-P:** GIVEN a closed 5m bucket with one unknown dollar volume; WHEN reduced; THEN OHLCV is preserved and dollar volume is null
- **MD-016-N:** GIVEN a partial 4H bucket at session closing; WHEN queried for strict signals; THEN return no eligible full-duration pattern bar

### MD-017 — Causal roll selection
When a rollover is evaluated, the system SHALL select among approved eligible outright contracts using only previously completed session volumes and dated expiry cutoffs, persist effective session boundary and reason, and never splice a candle across contracts.

- **MD-017-P:** GIVEN a successor leads previous-session volume and is eligible; WHEN next session starts; THEN mapping may switch according to the frozen rule
- **MD-017-N:** GIVEN successor volume known only after today closes; WHEN replaying today; THEN mapping cannot depend on that volume

### MD-018 — Reset at roll boundary
When a root mapping changes, the replay adapter SHALL emit a rollover event before new-contract bars, reset contract-specific state, and warm up from eligible new-contract history without transferring price levels.

- **MD-018-P:** GIVEN a roll gap; WHEN replay switches; THEN no FVG or swing is formed from the old and new contracts together
- **MD-018-N:** GIVEN insufficient warmup or delivery cutoff unknown; WHEN switching; THEN suppress signals and mark root unavailable

### MD-019 — Storage-independent read model
The market data service SHALL expose snapshot-pinned contract/timeframe range queries and metadata without exposing CSV paths, provider payloads or database types to strategies.

- **MD-019-P:** GIVEN a pinned dataset and query; WHEN read via CSV adapter; THEN return ordered immutable domain bars in the half-open range
- **MD-019-N:** GIVEN unavailable dataset or corrupt partition; WHEN requested; THEN return explicit failure and no partial stream presented as complete

### MD-020 — Deterministic event order
When replay advances, the coordinator SHALL emit only eligible closed bars with availableAt not later than logical clock, group simultaneous product closes and use stable tie-breaking and versioned input/config hashes.

- **MD-020-P:** GIVEN NQ and ES close at the same instant; WHEN evaluating SMT context; THEN both are visible in one snapshot before strategy evaluation
- **MD-020-N:** GIVEN future H4 high or unavailable ES minute; WHEN evaluating at an earlier time; THEN no future or stale substituted value is exposed

### MD-021 — TA4J numeric parity
When adapting bars to TA4J, the adapter SHALL preserve exact decimal price and volume values, actual period boundaries, contract isolation and chronological indexing, with no wall-clock dependency.

- **MD-021-P:** GIVEN known DecimalNum input values; WHEN adapting and running twice; THEN indicator results and event digests match under frozen numeric policy
- **MD-021-N:** GIVEN mismatched contract or an ineligible partial bar; WHEN adapting; THEN reject rather than append to the existing series

### MD-022 — Retention and isolation
If CME data rights end or are suspended, the system SHALL immediately deny affected reads and downloads; on termination it SHALL immediately purge affected data and copies, including derived reconstructible files, subject to documented binding exceptions.

- **MD-022-P:** GIVEN license ends for an archived dataset; WHEN revocation is recorded; THEN block access and produce purge confirmation across tracked locations
- **MD-022-N:** GIVEN a revoked snapshot or unauthorized export; WHEN accessed; THEN deny access; do not restore a backup or upload data

### MD-023 — Measured acquisition target
When running the authorized cold two-month benchmark for four roots, the system SHALL measure elapsed wall time from discovery through verified canonical and aggregate publication; success requires under 600 seconds and no unresolved gaps.

- **MD-023-P:** GIVEN complete permitted data and run duration 540 seconds; WHEN benchmark completes; THEN report PASS with request count and row coverage
- **MD-023-N:** GIVEN 600 seconds or incomplete coverage; WHEN deadline is reached; THEN report target missed and checkpoint; never truncate or bypass limits

### MD-024 — Future database parity
When a future TimescaleDB adapter replaces CSV, the same snapshot contract, keys, precision, session alignment, ordering and replay digest SHALL be preserved; migration is outside this POC.

- **MD-024-P:** GIVEN identical synthetic data exported and reimported; WHEN comparing repository contract fixtures; THEN logical content hashes and event ordering match
- **MD-024-N:** GIVEN a database adapter changes H4 boundaries or rounds prices; WHEN comparing; THEN reject the migration

### MD-025 — Incremental refresh
When a subsequent update runs, the collector SHALL re-fetch a configurable overlapping eligible range, detect corrections, and publish a new verified generation without changing pinned snapshots.

- **MD-025-P:** GIVEN a rerun with an identical last session; WHEN refreshed; THEN no duplicate logical bars and no change in content hash
- **MD-025-N:** GIVEN corrected historical OHLC; WHEN refreshed; THEN record revision evidence, require approval and rebuild impacted aggregates

### MD-026 — Credentials and observability
The application SHALL keep credentials outside files and logs, emit bounded operational metrics and redacted diagnostics, and prevent external data exports or accidental paid requests.

- **MD-026-P:** GIVEN a successful authorized run; WHEN inspecting reports; THEN counts, timing, status and hashes appear without key or raw prices
- **MD-026-N:** GIVEN a redirect, secret-bearing URL or paid request prompt; WHEN encountered; THEN refuse or sanitize as applicable, and never submit payment

### Implementation milestones and experiments

| Milestone | Acceptance deliverable |
|---|---|
| M0 | Maven/Java toolchain, synthetic fixtures, license gate, ADR signoff |
| M1 | Repository contracts, CSV model, manifest and atomic writer |
| M2 | REST client, shared limiter, retry, discovery and calendar |
| M3 | Pagination, resume and raw normalization |
| M4 | Quality validation and coverage reports |
| M5 | Seven aggregates, DST and holiday tests |
| M6 | Roll mapping, causal reset, GC safeguards |
| M7 | Pinned replay, TA4J parity, integration with C01 |
| M8 | Cold performance benchmark, security/retention drill and POC signoff |

Experiments (planned): E01 exact parse incl. nanoseconds; E02 equal duplicate; E03 conflicting correction; E04 invalid OHLC/tick; E05 pagination short final page; E06 cursor loop and foreign URL; E07 429 and Retry-After; E08 crash pre/post checkpoint; E09 atomic publication concurrent reader; E10 DST spring/fall; E11 holiday/early close; E12 incomplete boundary week; E13 H4 clipping; E14 roll gap/no false FVG; E15 cross-instrument close ordering; E16 TA4J numerical replay; E17 missing no-trade versus unknown; E18 synthetic cold benchmark with simulated 15s pacing and real authorized cold benchmark; E19 revoke and purge all copies; E20 future adapter contract parity fixture. Use frozen clock and local mock responses; synthetic fixtures with explicit expected outputs. Authenticated tests opt-in only and require O1/O2. Run negative tests as well as positive; compare aggregate oracle against independent simple reducer; repeat replay twice and compare SHA-256 of canonical event sequence. Gate all mandatory tests, fail if unresolved required scope. Proposed coverage goal ≥85% lines on core and all critical branching scenarios tested; no test execution yet.

### Acceptance accounting

At least two actual calendar months per root, all seven aggregate outputs, strict coverage, zero duplicate keys, no unexplained required gaps, no license violations, no network calls on replay, no TimescaleDB dependency. Measure full initial run elapsed <600s, report per-stage times and cold versus warm classification. Aggregation-only target <10s on reference desktop is optional exploratory metric, not guaranteed; benchmark after I/O and formatting decisions. If deadline missed, resume and report separately, not claim acceptance. Do not judge strategy profitability on two months.

## 11. Cost model, capacity and operational metrics

Nominal 231,840 M1 rows plus ~74,628 higher bars ≈306,468 rows for four active roots, ~31MB at 100 bytes/row. Actual rows/storage can be higher (raw JSON, provenance, warmup, overlap candidates and multiple generations); measure filesystem bytes instead of assuming estimate. Session/holiday/week boundary counts differ. Subscription $0 conditional on valid free rights; no upgrade automatically. JVM heap and runtime are to be benchmarked on local Ryzen 9 3900, 32GB RAM and 1TB NVMe. Proposed metrics: market_data_requests_total (endpoint/status), rate_wait_duration, download_rows_total (product), gap_count (reason), run_duration (phase), checkpoint_recoveries, manifest_validations, license_gate_state; no price payload or credentials in telemetry. Transaction costs/slippage remain in parent backtest engine; M1 cannot resolve intrabar ordering/spread, tick-level fills or market depth.

## 12. Non-goals and exit criteria

No Java implementation in this delivery; no live strategy, orders, broker, AI/ML training, commercial redistribution, paid API, SQL, Flyway, continuous synthetic price feeds, back-adjusted execution prices, tick reconstruction or order-book analytics. No automatic strategy approval. Exit from implementation POC requires O1–O3 resolved for real data, source smoke and acceptance tests passing, actual cold benchmark under target, manifest and replay reproducibility, owner review of H4 alignment, and review of licensing before future migration. Synthetic POC can be accepted separately as engineering only, never as a real-data SLO pass.

## 13. Source references, limitations and revision policy

Sources checked 2026-12-18; summaries are paraphrased. Documentation evidence does not establish account-specific licensing or throughput. Legal wording is not legal advice; confirm applicable agreement and permissions with provider. All proposed defaults above require review; no authenticated requests, no downloaded market data, no code or performance execution. Existing master and strategy documents remain unchanged. Subsequent changes use new OpenSpec change IDs, versioned manifests, ADRs and regression tests; do not archive these proposed deltas as implemented until acceptance.

Internal baselines: TradingPlatform-POC-Specification-v0.1.md (Library version 0); Ttfm2027Strategy-SpecificationV0.7.md (Library version 5); both read for this deliverable.

- **[S1] [Massive Futures plan](https://massive.com/pricing?product=futures)** — Basic advertised free, 2-year history, minute data, four exchanges, individual use; no flat files listed.
- **[S2] [Aggregate API](https://massive.com/docs/rest/futures/aggregates?assetClass=futures&license=personal&name=futures_basic)** — 1min, half-open timestamp filters, 50,000 rows/page, 8-hour historical recency; transactions, dollar_volume; no bar when no trades.
- **[S3] [Contracts API](https://massive.com/docs/rest/futures/contracts)** — Point-in-time discovery, up to 1000 rows/page; trade dates, tick size, outright type.
- **[S4] [Schedules API](https://massive.com/docs/rest/futures/schedules)** — UTC event timestamps, session dates, range modifiers, up to 1000 rows/page; actual schedule history starts 2025-03-17.
- **[S5] [Rate limits](https://massive.com/knowledge-base/article/what-is-the-request-limit-for-massives-restful-apis)** — Free 5/min per asset class; keys share entitlement; no separately published hourly cap in this source.
- **[S6] [Futures intraday example](https://massive.com/knowledge-base/article/how-do-i-get-intraday-bars-for-a-futures-contract)** — Outright lookup then bar request; historical type filter anomalies; nearest expiry not necessarily liquid.
- **[S7] [Individuals terms (2026-11-24)](https://massive.com/legal/individuals-terms-of-service)** — Personal use only; authorization, account responsibility, no credential sharing.
- **[S8] [Market Data terms (2026-11-03), §§1, 4.3, 5, 8, 9](https://massive.com/legal/market-data-terms-of-service)** — Conditional local storage; CME source terms; no unauthorized redistribution or AI training; immediate CME purge on license end.
- **[S9] [CME Subscriber Addendum (June 2026)](https://www.cmegroup.com/market-data/files/ILA-Subscriber-Addendum-june-2026.pdf)** — Source-specific permission, non-display, redistribution and retention constraints; confirm actual subscriber agreement.
- **[S10] [OpenSpec schema](https://github.com/Fission-AI/OpenSpec/blob/main/schemas/spec-driven/schema.yaml)** — Proposal/design/tasks + capability delta specs with SHALL and scenarios.
- **[S11] [OpenSpec CLI](https://github.com/Fission-AI/OpenSpec/blob/main/docs-lab/reference/cli.md)** — Strict change validation command.
