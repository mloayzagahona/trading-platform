# MELG Trading Platform — M1 Historical Backtesting Specification

| Document attribute | Value |
|---|---|
| Version | 0.1 |
| Date | 2026-12-20 |
| Status | Proposed integration and acceptance specification |
| Gate status (synced 2026-12-21) | G0 PASS; G1 APPROVED; G2–G6 PENDING |
| Milestone | TP-M1 — first real-data end-to-end backtest |
| Execution mode | BACKTEST_ONLY |
| Stack | Java 25, Spring Boot 4.x, Maven, TA4J, PostgreSQL/TimescaleDB, JUnit 5, Testcontainers |
| Group ID | `com.melg.trading` |
| Primary strategy | `TTFM_2027_POC_FIXED_H4_M15`, strategy specification v0.7 |
| Primary instrument | Actual MNQ December 2026 contract (Massive ticker `MNQZ6`) |

## 1. Purpose, scope and source of truth

### 1.1 Objective

Demonstrate, on licensed historical futures data, that the already implemented Trading Platform POC and Market Data Platform v0.2 can operate together through their existing contracts: acquire, normalize, validate, publish, replay, evaluate Restricted TTFM 2027, simulate execution and produce reproducible decision-level evidence.

The first milestone is an **engineering validation**, not proof of a profitable strategy. A known winning lesson example proves only that one expected setup can be recognized and simulated. Independently labeled negative and losing cases are equally necessary. A clean November run with no trades is not a defect by itself; a baseline golden dataset with no positive entry cases is insufficient.

### 1.2 Normative sources and precedence

| ID | Existing project document | Authority |
|---|---|---|
| SRC-01 | TradingPlatform-Architecture-Specification-v0.2.md | Target 24-component architecture and boundaries |
| SRC-02 | TradingPlatform-POC-Specification-v0.1.md | Six POC components, plugin SPI, restricted profile (§5.1), simulation and event ordering (§6.1, §11) |
| SRC-03 | MarketDataPlatform-CSV-POC-Specification-v0.1.md | Canonical data contract, raw archive, acquisition, quality and calendar |
| SRC-04 | MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md | Published generation, repository SPI, SQL aggregation, rights and snapshot semantics |
| SRC-05 | Ttfm2027Strategy-SpecificationV0.7.md | Native strategy rules, definitions, lifecycle, execution and research safeguards |

SRC-04 overrides SRC-03 only where stated and SRC-02's CSV-only deployment decision is extended for TP-M1. SRC-02 §5.1 overrides SRC-05's general profile selection and SMT defaults; all remaining applicable native strategy rules remain in force. TP-M1 adds data integration and tests, not new trading rules. Resolve contradictions by reviewed, versioned decisions before real-data replay; do not silently change an implementation to fit a historical example.

The user's reported implementation status is accepted as project context. Repository code, actual schema, build, APIs and coverage have not been inspected in this specification. Map the proposed integration to the installed contracts before modifying code. Prefix TP-M1 distinguishes this milestone from the M1 milestones in SRC-04 and SRC-05. Requirements below use EARS, independent of any SDD tool.

### 1.3 In scope / out of scope

| In scope | Not in TP-M1 |
|---|---|
| Massive historical contract discovery and M1 ingestion; local TimescaleDB | Live feeds, broker, paper orders, distributed deployment |
| Single actual MNQZ6 contract, one strategy, one simulated position, quantity 1 | Cross-contract trading, rollover, portfolio, independent multi-market SMT |
| M1 execution; D1 bias; H4/M15 alignment; H1 for EQ checks; standard aggregate set | Full TTFM profile, 1H/5m entry fallback, runners, new execution modes |
| Synthetic and independently labeled real golden fixtures | FinBERT, LLMs, sentiment, VFI enhancement, automatic parameter optimization |
| Deterministic replay, costs, reports, data and causal tests | Claims of source fidelity or financial edge without evidence |
| Databento comparison if authorized and available | Mandatory purchase/subscription or automatic provider failover |

## 2. Baseline observed evidence and dataset plan

### 2.1 Massive connectivity probe (observed 2026-12-20)

The previous Massive connector session successfully queried contract metadata as of 2026-11-10 and historical aggregate data in two pages. These are observations from the connector, NOT proof of the local account's standalone REST permissions, storage rights or a persisted dataset.

| Observation | Result |
|---|---|
| Endpoint | GET /futures/v1/aggs/MNQZ6 |
| Resolution | 1min |
| UTC query range | [2026-10-01T00:00:00Z, 2026-12-01T00:00:00Z) |
| Page counts | 50,000 + 8,635 = 58,635 |
| Unique start timestamps | 58,635 |
| First / last start (UTC) | 2026-10-01 00:00 / 2026-11-30 23:59 |
| Vendor session-date groups | 43, including partial boundary groups |
| Invalid OHLC, negative volume, off-tick, off-minute | 0 each |
| Contract | MNQZ6; XCME; single; active on 2026-11-10 |
| First trade / last trade and settlement dates (vendor) | 2025-09-19 / 2026-12-18 |
| Trade tick size | 0.25 points |
| Multiplier | Not returned by probe; SRC-05 states USD 2/point, USD 0.50/tick; verify effective exchange metadata |

Calendar anomalies found: vendor session-date 2026-11-27 contains 2,295 candles spanning Thanksgiving-related activity on Nov 25–27; Nov 11 and Nov 12 groups are also shorter than typical 1,380-minute groups. The UTC query begins/ends inside sessions. Vendor settlement/trading-date labels are provenance, not sufficient proof of the strategy's D1 partition. Reconcile against a dated product-specific exchange calendar before publishing. Counts above are a connectivity regression reference, not the expected count of the corrected dataset. No raw response files or dataset hash were retained in the local project by the probe.

### 2.2 Proposed frozen evaluation cohort

| Phase | Session-date range | Rules |
|---|---|---|
| Calibration of infrastructure | Synthetic fixtures and separately labeled real golden windows | No parameter tuning on evaluation period |
| Warmup | October 2026 initially; extend backward until all declared lookbacks are ready | No simulated orders or financial metrics; update causal bias/analysis state |
| Evaluation | Trading dates 2026-11-01 inclusive to 2026-12-01 exclusive | Include only eligible sessions; no optimization or cherry-picking |
| Optional comparative research | Separate named run after baseline frozen | Never replace the baseline, disclose prior observations |

Resolve each session-date interval through the approved exchange calendar to [first eligible session open, last eligible session close), using UTC instants. Under the nominal regular CME calendar, October 1 starts September 30 at 22:00 UTC and November 30 closes November 30 at 22:00 UTC; these are candidate bounds only, not a substitute for validating the actual schedule. Resolve all holidays, special openings/closures, DST and maintenance. Do not use naive UTC midnight filters for the final dataset.

The daily POI lookback is 20 prior completed eligible daily bars excluding formation bars; include additional formation context, 2-right-bar swing confirmations, objective lookbacks, indicator initialization, and dependencies' declared warmup. October alone may be insufficient. Extend earlier using the same contract if tradable and sufficiently liquid; verify coverage, log limitations; do not introduce artificial or continuous-contract bars. If history is insufficient, block TP-M1 historical acceptance or obtain a reviewed replacement contract/range.

Freeze evaluation dates, dataset plan and complete effective profile before inspecting evaluation trades. Dates drawn from known examples are fixtures, not unbiased holdout evidence. November is an integration evaluation, not a statistically independent proof of edge.

## 3. High-level architecture and components

```mermaid
flowchart LR
    M[Massive futures REST] --> A[MDP acquisition adapter]
    D[Optional Databento] -. separate generation .-> A
    A --> R[Licensed immutable raw archive and canonical CSV]
    R --> V[Validation and COPY staging]
    C[Contract metadata and versioned calendar] --> V
    V --> T[(TimescaleDB M1 and aggregate snapshot)]
    T --> P[Published snapshot repository]
    P --> B[POC-C01 market-data adapter]
    B --> E[POC-C05 replay and simulation]
    E --> N[POC-C02 causal analysis]
    G[POC-C03 plugin registry] --> N
    G --> S[POC-C04 Restricted TTFM]
    N --> S
    S -->|Trade intentions| E
    E -->|Execution events| S
    E --> O[POC-C06 audit and reports]
    S --> O
```

Data-flow arrows do not create Maven dependency arrows. Existing components remain the owners; do not introduce another market-data service or TTFM engine.

| Component | Inputs | Outputs / responsibilities | Failure boundary |
|---|---|---|---|
| MDP provider adapter | Frozen fetch plan, external credential | Contract definitions, raw pages, cursor/checkpoints, bounded pacing | Fail/retain sanitized diagnostics on auth, rights, quota, invalid response |
| MDP canonicalization and quality | Raw archives, metadata, calendar | Exact M1 bars, coverage classification, canonical CSV/hash | Quarantine conflict, unresolved gap, invalid precision |
| MDP publication | Verified M1, bucket mappings | Immutable generation, M1 and seven aggregates, committed pointer | No partial publication; recover or quarantine |
| POC-C01 | Published generation, range, calendar | Ordered base bars, complete watermark snapshots, aggregate views | No fallback, no future visibility |
| POC-C02 | As-of snapshots, analysis DAG | Fractal, CISD, FVG/POI, protected swing, EQ/wick, objective evidence | Missing readiness blocks dependent entries |
| POC-C03 | Providers, profile/config | Validated immutable plan, per-run instances | Missing capability or invalid profile fails preflight |
| POC-C04 | Evidence, state, logical clock, execution reports | Native strategy decisions, trade/cancel/exit intentions | No broker/data-vendor dependencies; reject unavailable evidence |
| POC-C05 | Base bars, intentions, risk policy | Logical clock, order lifecycle, fills, ledger, equity | No live routes; invalid orders rejected; fatal failures terminal |
| POC-C06 | Journals, manifest and metrics | Versioned audit, result files, reproducibility digest | Failed/incomplete runs cannot publish successful status |

### 3.1 Module integration

Reuse existing Maven modules (`trading-core`, `trading-market-data`, `trading-analysis`, `trading-strategies`, `trading-backtesting`, `trading-app`) and market-data project modules as installed. The application composition layer binds the DB-backed market-data adapter to the existing POC `MarketDataProvider` SPI (`Stream<CandleBar> load(InstrumentId, TimeRange)`). MarketDataPlatform owns its existing `MarketDataRepository`, `DatasetWriter` and schema. If repositories are separate, use their versioned library/port or a thin read-only adapter, not shared source duplication or cross-project ORM coupling.

Conceptual adapter contract (not a replacement for installed interfaces):

```java
// Pseudocode: use the project's actual snapshot and domain types.
interface PublishedSnapshotReader {
    SnapshotManifest manifest(DatasetId id);
    Stream<CandleBar> loadBaseBars(DatasetId id,
                                    InstrumentId instrument,
                                    TimeRange range);
}
```

The run resolves and pins one dataset ID before constructing the existing provider. SQL is isolated behind the adapter; no provider, database, Spring, TA4J or wall-clock dependencies in strategy-domain SPI. TA4J remains an internal analysis adapter with exact decimal/tick arithmetic for execution.

## 4. Market-data acquisition and publication

### 4.1 Preflight

- Confirm account-specific historical futures entitlement for MNQZ6, time range, licensed non-display backtesting, local DB/CSV/raw storage, derived aggregates, backups and required purge. No real-data persistence until written rights approval under SRC-04; successful API calls are not license evidence.
- Confirm REST access with the user's local key (environment variable or secret store; never commit, echo, record in URLs/logs or include in manifests). Confirm permissions and billing limits before running acquisition; no paid plan changes.
- Resolve contract definition by ticker/product/as-of date (historical lookup because MNQZ6 is expired at document date). Verify venue, expiry, tradable range, tick size, currency, multiplier and effective dates.
- Verify pinned compatible Java/dependencies, PostgreSQL and TimescaleDB extension, existing Flyway migrations, write/read roles, localhost-only DB exposure and approved storage/purge capability. Smoke-test synthetic pipeline first.

### 4.2 Massive adapter

Previously discovered endpoints: GET /futures/v1/contracts, GET /futures/v1/aggs/{ticker}. Use the former with product_code=MNQ, ticker=MNQZ6 and a historical date; aggregate request uses resolution=1min, window_start.gte and window_start.lt (nanosecond UTC boundary or documented date form), sort=window_start.asc, limit=50000. Follow returned next_url until absent. Verify actual REST host and authentication locally using current provider documentation before productionizing. Official documentation entry: https://massive.com/docs/rest/futures/overview (reference for implementation verification; not freshly opened for this document).

Retain SRC-03/04 pacing (four attempts/minute unless a reviewed account-specific limit changes it), bounded retry and cold-ingestion target; handle 429 with Retry-After when available and backoff, transient 5xx/timeouts with bounded attempts, 401/403 as blocked, invalid schema as quarantine. Validate pagination scheme/host/path against configured allowlist, sanitize cursor metadata, detect cycles/nonprogress, and do not forward secrets to unexpected hosts. Archive raw pages and checkpoint only once durable; retry must not duplicate canonical records. Do not use continuous tickers, backadjustment, or silent provider fallback.

### 4.3 Canonical fields and validation

| Massive field | Existing market-data field / treatment |
|---|---|
| ticker | Resolve stable actual contract_id, root, venue; preserve vendor ticker |
| window_start | UTC epoch nanoseconds -> Instant (seconds + remainder); bar_start |
| inferred interval | bar_end=bar_start+60s; source is a minute window, not a close timestamp |
| session_end_date | Preserve as vendor provenance; derive canonical session_date independently |
| open/high/low/close | Exact BigDecimal, grid check against effective trade tick |
| volume | Nonnegative integer, checked BIGINT |
| transactions | Nonnegative nullable trade_count |
| dollar_volume | Exact nullable decimal; no default zero |
| source metadata | Page hash/request identity, dataset generation, provider, acquisition timestamp |

Example time conversion: `Instant.ofEpochSecond(Math.floorDiv(ns, 1_000_000_000L), Math.floorMod(ns, 1_000_000_000L))`. Payload validation uses raw JSON decimal tokens, not double intermediates. Preserve raw nanoseconds; PostgreSQL microsecond storage is sufficient for minute-aligned starts.

Validate range, contract identity, alignment, monotonicity, duplicates, exact OHLC geometry, effective tick grid, required field presence, nonnegative volume/count, calendar membership. Identical acquisition duplicates may collapse with count/provenance; conflicting duplicates quarantine; canonical replay duplicates fail. Distinguish observed minutes, scheduled closure, documented halt, verified no-trade intervals, unknown gap. Massive aggregates may omit minutes without trades; repeated empty response alone is not proof of no trades. Independently corroborate missing tradable minutes where feasible; block strict historical publication/replay for unresolved relevant coverage. A verified no-trade interval cannot create a synthetic price or executable fill.

### 4.4 Calendar and aggregation

Use the existing product calendar and bucket mapping from SRC-03/04. Timezone America/New_York (version tzdb), product-specific tradable intervals, trading day starts typically 18:00 ET and ends 17:00 ET next day. Verify session labels and holiday notices, pin calendar hash. Specifically reconcile Nov 1 DST, Veterans Day-related anomalous groups, Thanksgiving and Nov 27 shortened session. Preserve vendor labels and record any mapping discrepancy with evidence; do not assume all anomalies are errors or holidays.

Derive M5/M15/M30/H1/H4/D1/W1 directly from canonical M1, not vendor higher frames. OHLC = first open, max high, min low, last close; sum volume with overflow checks. Optional totals remain null when completeness is unknown. Local clock intraday buckets; H4 nominal NY 18:00 anchor: 18–22, 22–02, 02–06, 06–10, 10–14, 14–17 (last truncated). Handle actual elapsed time and DST by explicit bucket mapping; never aggregate across contracts. D1/W1 use actual trading session/week. Persist expected/observed/verified-no-trade counts, actual endpoints, quality and availability. Exclude truncated intraday, partial-range and unknown-gap bars from strict patterns, retain observed data for risk monitoring. Do not join nonconsecutive eligible pattern bars across excluded intraday intervals. Cross-session D1 pattern adjacency uses next eligible trading session.

SQL materialized generation aggregates must match independent Java reducer for all seven frames. Precomputed aggregates are not visible until their actual closes (and modeled availability) at replay watermark. Historical corrected data is not proof of original as-published feed latency; label zero additional historical latency assumption.

### 4.5 TimescaleDB snapshot

Keep existing relations and generation keys; no competing market-data table. Read through existing repository SPI.

| Existing relation | TP-M1 use |
|---|---|
| dataset_generation / dataset_current | PUBLISHED + pinned dataset_id; source, rights, hashes |
| instrument / futures_contract | Effective contract metadata |
| trading_session / tradable_interval | Versioned product calendar |
| candle_1m | (dataset_id, contract_id, bar_start) |
| candle_aggregate | (dataset_id, contract_id, timeframe, bar_start) |
| bucket_definition / bucket_membership | Explicit aggregation oracle |
| ingestion_checkpoint / quality_issue | Resumable ingestion, unresolved defects |

Use validated canonical CSV -> COPY staging -> digest comparison -> M1 and aggregate generation -> validate coverage/parity -> transactional publication and current-pointer update. The previous generation remains immutable and readable only while authorized. No in-place correction; corrections generate a new ID and rerun dependent tests. DB failure leaves incomplete generation invisible; resume/quarantine. Pin dataset/calendar/profile/code versions per replay. Read-only access with stable ordering; rights revocation overrides snapshot pinning. Retain/purge licensed data, WAL, backups and reconstructible derivatives according to approved rights plan; do not claim DELETE alone is secure physical deletion. No licensed data in Git, shared reports or cloud tools without permission.

## 5. Restricted strategy and replay

### 5.1 Effective profile and rule traceability

| Native stage | TP-M1 treatment | Source |
|---|---|---|
| D1 bias C2/C3 and POI | Required; next eligible session, strict boundary reclaim, conflict rejection; C4 disabled | SRC-05 §§4–5.1 |
| Wick gate | FOUR_HOUR_CLOSURE with native FVG/EQ context, small-wick and EQ filter, running-extreme generation and invalidation | SRC-02 §5.1, SRC-05 §5.2 |
| Alignment | FIXED_4H_15M; closed directional H4 C2/C3 and associated M15 CISD; protected swing required | SRC-05 §5.3 |
| Entry | Resting continuation stop; high + offset for long, low − offset for short; no retroactive arm | SRC-05 §5.4 |
| Objective | Nearest known unconsumed previous session level or confirmed directional H4 swing; room gate; reviewed policy required | SRC-05 §4 consolidation |
| Risk/expiry | Structural stop, min stop, entry cutoff, HTF/session expiry, invalidation and fill-time room recheck | SRC-05 §§5.4–5.6 |
| Exit | Fixed 2R from actual fill; preserve protective stop, native EQ/session flatten and exit lifecycle | SRC-05 §5.5 |
| Optional | SMT OFF, no VFI/FinBERT, no fresh-entry CISD variant, no fallback, no runner or stop refinement | SRC-02 §5.1 |

C2/C3, POI, EQ special rule, FVG, CISD opposing run, wick confirmation, evidence reuse, objective consumption and protected swing definitions are inherited, not redefined. H1 remains necessary for closed-hourly EQ invalidation despite the fixed H4/M15 entry pair. Freeze unresolved native definitions (notably quantitative CISD small interleaving, objective precedence, EQ and 4H wick context) with owner-reviewed fixtures and exact algorithm version. Required rules cannot be disabled to make examples pass. Produce full native requirement coverage map (implemented/excluded/not applicable with justification); table above is summary, not evidence of implementation.

### 5.2 Configuration contract (illustrative overlay)

Use actual installed property names and validated native defaults; no new incompatible configuration schema required.

```yaml
trading:
  mode: BACKTEST
  market-data:
    provider: timescaledb
    source-provider: massive
    dataset-id: "${TP_M1_DATASET_ID}"
    instrument: MNQ
    contract-id: "${TP_M1_CONTRACT_ID}"
    calendar-version: "${TP_M1_CALENDAR_VERSION}"
    base-timeframe: 1m
    aggregate-timeframes: [5m, 15m, 30m, 1h, 4h, 1d, 1w]
    gap-policy: FAIL_RUN
    incomplete-pattern-bars: EXCLUDE
  strategies:
    ttfm-2027:
      enabled: true
      profile: TTFM_2027_POC_FIXED_H4_M15
      specification-version: '0.7'
      wick-confirmation: FOUR_HOUR_CLOSURE
      smt-mode: OFF
      target-r: '2.0'
      entry-offset-ticks: 2
    jadecap-outside-bar:
      enabled: false
  backtesting:
    warmup-start-session: '2026-10-01'
    evaluation-start: '2026-11-01T00:00:00-04:00'
    evaluation-end-session-exclusive: '2026-12-01'
    initial-capital: '10000.00'
    quantity: 1
    max-positions-per-instrument: 1
    max-pending-entries-per-instrument: 1
    fee-per-contract-per-side: '0.40'
    slippage-ticks-per-market-or-stop-fill: 1
    spread-ticks: 1
    ambiguous-exit-policy: STOP_FIRST
    limit-fill-policy: STRICT_TRADE_THROUGH
    end-of-data-policy: MARK_OPEN_AND_FLAG
  execution:
    provider: simulator
    live-enabled: false
  reporting:
    output-directory: results
```

Proposed warmup start may move earlier by deterministic readiness calculation before freezing. Resolve all placeholders or fail preflight. Normal native cutoffs: confirmation 11:00 ET inclusive, entry cutoff 14:00 ET exclusive, flatten request one minute before actual close, clamp to calendar. Profile native defaults including 25% max wick fraction, two wick invalidations, one filled attempt/bias, min stop 8 ticks, zero stop buffer, minimum room 2R, fixed 2R and candidate expiry follow SRC-05 and must be explicitly enumerated in effective manifest. Do not accept POC profile if mandatory capability missing. All dates, costs and risk parameters are research settings, not advice. Cost case above follows SRC-02 simulator (not identical to the SRC-05 named BASE cost case, which assumes zero extra slippage); label `POC_BASE`, never silently mix the two.

### 5.3 Deterministic replay and order model

Run lifecycle: VALIDATING -> WARMING -> REPLAYING -> FINALIZING -> COMPLETED or FAILED. Warmup computes causal history, strategy state and readiness but cannot submit/fill orders; no warmup ledger contributions. At transition preserve valid bias/evidence for first evaluation session, but no warmup pending orders or positions. If any required history unavailable, fail before evaluation.

For each M1 interval in ascending order:

1. Check entry expiry, calendar and eligibility at interval start; process already-working orders and protection against interval OHLC conservatively.
2. Deliver execution reports and update strategy/portfolio state.
3. Advance logical time to bar close, publish all newly completed and available frames as one snapshot.
4. Evaluate analysis DAG once in stable topological order; evaluate enabled strategy on immutable evidence.
5. Apply invalidations/cancellations, arbitrate intentions, validate risk and submit for next eligible minute.
6. Journal transitions, gate results, order events and equity; never reprocess a consumed interval.

Resting continuation stops are not generic market-next-open orders: a buy-stop is executable only when a later eligible minute high reaches stop trigger; fill at max(open, trigger) plus adverse slippage. Sell-stop mirrors min(open, trigger). Structural stop gap fill at worse of open and stop with slippage. Do not fill on signal bar or at expiry; sequence phase disambiguates equal close/start timestamps. Target is fixed 2R from actual fill relative to structural stop; use strict trade-through for limit execution. If both protective stop and target touched and order unknown, choose feasible stop-first; on entry bar charge touched protective stop conservatively, credit target only if post-entry order established. If actual fill violates risk/room, record the fill then request protective exit under native lifecycle; never erase trade. Time/market exit uses next eligible open after decision (adverse slippage); no hindsight close. Unresolved intrabar expiry uses conservative exclusion with ambiguity reason. No partial fills or queue modeling.

Use actual prices for fills, tick-aligned exact decimal arithmetic, separate spread ledger (half configured spread per side), one fee per side, adverse slippage in market/stop fill prices. Gross price P&L = side × (exit−entry) × multiplier × quantity; net = gross − fees − separate spread. Freeze planned risk R per SRC-02 §11 including modeled round-trip costs; report native price-based initial risk separately. Do not double count slippage or imply maximum loss is guaranteed. End-of-data cancels pending orders; mark open position and disclose unrealized exposure, never fabricate an exit. Native flatten unresolved is a diagnostic and blocks normal acceptance pending investigation.

## 6. UML use cases (six-section format)

### UC-01 — Acquire and publish a historical dataset

1. **Name / ID:** UC-01 Acquire, validate and publish MNQZ6.
2. **Actors:** Operator (primary); Massive API, product calendar source, TimescaleDB (supporting).
3. **Preconditions:** Licensed plan approved, valid key, metadata and calendar, DB migration ready, target range frozen.
4. **Trigger / main success scenario:** Operator starts ingestion; discover contract; resolve UTC bounds; page and archive; canonicalize and classify coverage; COPY staged M1; materialize seven frames; compare oracle; commit snapshot; emit manifest.
5. **Alternate/exception flows:** 401/403 block; 429 backoff; interruption resume; conflicting rows/unknown gap quarantine; DB failure preserves previous pointer; revoked rights deny access.
6. **Postconditions:** Exactly one complete immutable generation published, or terminal blocked/failed state with no partial data visible.

```mermaid
sequenceDiagram
    actor O as Operator
    participant M as MarketDataPlatform
    participant A as Massive
    participant C as Calendar
    participant T as TimescaleDB
    O->>M: Ingest approved frozen plan
    M->>A: Resolve historical contract
    M->>C: Resolve eligible UTC intervals
    loop Until cursor absent
        M->>A: Request minute page
        A-->>M: Bars and optional next_url
        M->>M: Durable archive and checkpoint
    end
    M->>M: Normalize, validate and classify coverage
    M->>T: COPY verified M1 and materialize aggregates
    M->>M: Validate SQL/Java parity and digests
    alt All quality gates pass
        M->>T: Atomically publish generation and pointer
        M-->>O: Dataset manifest and quality report
    else Any gate fails
        M-->>O: Blocked or failed; prior snapshot intact
    end
```

### UC-02 — Replay Restricted TTFM 2027

1. **Name / ID:** UC-02 Execute an immutable historical run.
2. **Actors:** Operator; snapshot repository, plugin registry, simulator (supporting).
3. **Preconditions:** UC-01 complete, snapshot licensed, native coverage reviewed, frozen config, enough warmup, only required profile enabled.
4. **Trigger / main success scenario:** Operator requests run by dataset ID; validate; bind plugins; warm; stream M1; process resting orders; publish closed frames; evaluate causal strategy; simulate qualified intentions; finalize report.
5. **Alternate/exception flows:** Missing history/dependency blocks; stale evidence rejects entry; expired or wrong-side intent rejected; ambiguous execution conservative; plugin failure marks failed; unresolved exposure flagged.
6. **Postconditions:** Auditable result and canonical digest, or failed diagnostic artifacts; no real orders.

```mermaid
sequenceDiagram
    actor O as Operator
    participant R as Replay engine
    participant D as Snapshot repository
    participant P as Plugin registry
    participant S as Simulator
    participant A as Analysis and TTFM
    participant J as Journal
    O->>R: Run frozen dataset and profile
    R->>D: Pin generation and read manifest
    R->>P: Resolve immutable bindings
    R->>A: Warm up with entries disabled
    loop Each evaluation minute
        R->>D: Next base bar and eligible completed frames
        R->>S: Process previously working orders
        S-->>A: Execution events
        R->>A: Publish full causal close snapshot
        A-->>R: Decisions and intentions
        R->>S: Validate, arm for next eligible interval
        R->>J: Record trace and equity
    end
    R->>J: Finalize manifest and canonical digest
    R-->>O: Run status and results
```

### UC-03 — Verify golden cases and repeatability

1. **Name / ID:** UC-03 Compare expected versus actual behavior.
2. **Actors:** Strategy reviewer (primary), test runner, replay engine.
3. **Preconditions:** Independently labeled timestamped fixtures, reviewed rule versions, pinned dataset/hash or synthetic input.
4. **Trigger / main success scenario:** Execute each fixture; compare gate sequence, evidence availability, prices, state changes, fills/rejections; run the same full baseline in two fresh JVMs; compare canonical hashes; publish acceptance matrix.
5. **Alternate/exception flows:** Unverified example marked pending, not fabricated; mismatch traced and independently adjudicated; fixture change versioned; no rule tuning to evaluation outcome.
6. **Postconditions:** Required tests pass with evidence, or failure/inconclusive status, never a claimed profitable strategy.

```mermaid
sequenceDiagram
    actor O as Reviewer
    participant F as Fixture registry
    participant T as Test runner
    participant R as Replay engine
    O->>F: Approve independent labels
    T->>F: Load frozen expected trace
    T->>R: Run fixture
    R-->>T: Actual causal trace
    T->>T: Compare IDs, states, times, prices, outcomes
    T->>R: Repeat baseline in fresh JVMs
    R-->>T: Canonical result digests
    T-->>O: Acceptance matrix and discrepancies
```

## 7. EARS requirements and requirements traceability matrix

All SHALL statements are proposed binding TP-M1 engineering acceptance requirements. Existing POC-R01–R20 and MD-027–033 remain applicable within their scope; this milestone adds integration requirements, not replacement IDs. Each row maps to use case, owner and tests; section 8 defines fixture/test procedures. U=ubiquitous, E=event-driven, S=state-driven, X=unwanted behavior, O=optional feature.

| ID / type | EARS requirement | UC / owner | Test IDs |
|---|---|---|---|
| TP-M1-R01 U | The system SHALL operate in BACKTEST mode only and contain no enabled broker execution route. | UC-02 / app,C05 | T01 |
| TP-M1-R02 X | IF historical data rights or local account entitlement are unverified, THEN the system SHALL block real-data acquisition/persistence as applicable and retain synthetic-only capability. | UC-01 / MDP | T02 |
| TP-M1-R03 E | WHEN a historical plan is accepted, the adapter SHALL resolve an actual contract and verified effective metadata and freeze the approved session range. | UC-01 / MDP | T03,T04 |
| TP-M1-R04 E | WHEN aggregate pages are retrieved, the adapter SHALL follow validated cursors to completion and preserve raw page lineage and durable checkpoints without exposing credentials. | UC-01 / MDP | T05,T06 |
| TP-M1-R05 X | IF authorization fails, retries are exhausted, a cursor is invalid or a response is malformed, THEN ingestion SHALL fail or quarantine the affected generation without publishing partial data. | UC-01 / MDP | T05,T06 |
| TP-M1-R06 E | WHEN source bars are normalized, the adapter SHALL preserve exact prices, appropriate nullable fields, minute starts and canonical contract identity, and derive close/availability timestamps. | UC-01 / MDP | T07 |
| TP-M1-R07 X | IF invalid OHLC, off-grid prices, conflicting duplicates, wrong contract or unresolved relevant coverage is detected, THEN strict publication/replay SHALL block affected scope with a stable reason. | UC-01 / MDP,C01 | T08,T09 |
| TP-M1-R08 E | WHEN a vendor trading-date label conflicts with the versioned product calendar, the system SHALL preserve both, reconcile the mapping with evidence and reject unresolved ambiguity affecting aggregation. | UC-01 / MDP | T10 |
| TP-M1-R09 E | WHEN aggregation runs, the system SHALL derive all seven higher frames from M1 and produce exact SQL/Java parity including calendar bounds and quality. | UC-01 / MDP | T11 |
| TP-M1-R10 S | WHILE an intraday pattern bar is truncated or a bar is partial-range, unknown-gap or not yet available, the strategy SHALL exclude it from applicable strict pattern evaluation; observed risk data remains usable where valid. | UC-02 / C01,C02 | T11,T12 |
| TP-M1-R11 E | WHEN generation quality, rights and parity gates pass, the writer SHALL atomically publish the complete generation and current pointer; interrupted stages SHALL remain invisible. | UC-01 / MDP | T13 |
| TP-M1-R12 S | WHILE a run is active, the reader SHALL use its pinned immutable dataset and effective contract/calendar versions, subject to rights. | UC-02 / C01 | T13,T14 |
| TP-M1-R13 X | IF rights are revoked, THEN the system SHALL deny affected access, stop affected replay and execute the approved purge policy. | UC-01/02 / MDP,app | T02,T14 |
| TP-M1-R14 E | WHEN a run starts, the registry SHALL resolve the restricted profile and required capabilities, validate and hash effective configuration, and instantiate isolated state. | UC-02 / C03 | T15 |
| TP-M1-R15 S | WHILE warmup is active or required evidence is unavailable, the system SHALL prohibit entries and exclude warmup from financial metrics. | UC-02 / C02,C05 | T16 |
| TP-M1-R16 E | WHEN a base interval closes, replay SHALL publish all available completed frames at one watermark after eligible execution events and before new decisions. | UC-02 / C01,C05 | T12,T17 |
| TP-M1-R17 S | WHILE the restricted strategy is enabled, the engine SHALL apply the frozen D1 bias, H4 wick and H4/M15 alignment, native CISD/protected swing, POI, EQ, objective, cutoff and invalidation rules without optional escalation or sentiment. | UC-02 / C02,C04 | T18,T19,T20 |
| TP-M1-R18 E | WHEN an intention is produced, risk/simulation SHALL verify geometry, tick grid, expiry, room, capacity and one-position constraint before arming its native order type. | UC-02 / C05 | T20,T21 |
| TP-M1-R19 E | WHEN a resting stop triggers in a future eligible minute, the simulator SHALL apply the frozen gap/slippage rule and emit fill and state events, never a signal-bar fill. | UC-02 / C05 | T21,T22 |
| TP-M1-R20 E | WHEN OHLC cannot resolve fill ordering, the simulator SHALL apply the conservative declared path policy and record ambiguity rather than optimistic fills. | UC-02 / C05 | T22 |
| TP-M1-R21 E | WHEN a fill occurs, the ledger SHALL record exact price, quantity, fees, spread, slippage attribution, planned and actual risk; native fill-time failures SHALL request exit without erasing fills. | UC-02 / C04,C05 | T23 |
| TP-M1-R22 E | WHEN a cutoff, invalidation or end-of-data occurs, the system SHALL process native cancellation/flatten rules and identify any unresolved exposure without fabricated fills. | UC-02 / C04,C05 | T20,T24 |
| TP-M1-R23 E | WHEN a run finalizes, reporting SHALL emit the manifest, ordered decision/gate traces, rejections, orders/fills, equity, metrics and canonical digest with versioned schemas. | UC-02 / C06 | T25 |
| TP-M1-R24 E | WHEN identical pinned inputs are replayed in independent JVMs, the system SHALL produce identical canonical events and result digests. | UC-03 / all | T26 |
| TP-M1-R25 E | WHEN future bars are appended or perturbed after a watermark, earlier causal decisions SHALL remain identical. | UC-03 / C01–C05 | T27 |
| TP-M1-R26 E | WHEN a golden fixture is approved, the harness SHALL compare independent expected and actual states, gate decisions, evidence availability, prices and fills or rejections. | UC-03 / test | T18–T24,T28 |
| TP-M1-R27 X | IF mandatory tests or reviewed fixture gates fail, THEN the acceptance report SHALL indicate failure or pending status and prohibit a successful historical milestone claim. | UC-03 / test,C06 | T28 |
| TP-M1-R28 O | WHERE Databento comparison is enabled and licensed, the system SHALL fetch a separate snapshot, reconcile contract/session/schema semantics and report all differences without merging data. | UC-01/03 / MDP | T29 |
| TP-M1-R29 U | Strategy and analysis plugins SHALL remain independent of concrete data-provider, SQL and simulator implementations; new compatible registrations SHALL not require core changes. | UC-02 / registry,app | T30 |
| TP-M1-R30 E | WHEN a required plugin, data reader or report writer fails fatally, the run SHALL be marked FAILED with diagnostic artifacts and no successful result publication. | UC-02 / all | T31 |
| TP-M1-R31 U | Historical data ingestion and replay SHALL use bounded streaming resources, local-only infrastructure and the existing configured pacing/deadline policy. | UC-01/02 / MDP,app | T32 |

## 8. Verification plan and golden dataset

### 8.1 Golden dataset protocol

The user wants a known case where TTFM works. Obtain exact instrument, contract, session date, timezone, timeframe alignment and chart setup from a user-provided annotated trade or independently verified lesson. SRC-05 references silver/oil examples whose original chart data is unverified; they are not automatically MNQ cases or compatible with the restricted profile. Do not invent dates, prices or expected outcomes. If the user supplies a screenshot without a date or ticker, request those fields before calling it a real fixture. Candidate screening by daily C2/C3 alone is not a verified trade.

1. Freeze rule versions and effective settings before labeling.
2. Acquire sufficient history and subsequent evaluation window through licensed provider; fixture references immutable generation and exact range, rather than duplicating data where rights prohibit.
3. Reviewer advances chart one closed bar at a time with future hidden; label D1 bias/POI, wick generations and availableAt, H4 alignment, M15 CISD, swing, entry/stop/target/objective, deadlines, expected transitions and rejections. Inspect future path only after freezing the entry label to label execution outcome. Do not use engine predictions as expected truth.
4. Label at least one independently verified valid bullish and bearish entry, one no-trade, one invalidated/rejected setup and one valid losing trade from actual historical data (loss may be one of the two direction cases); these are proposed minimum fixture coverage, not a profit sample. Use separate older/other verified MNQZ6 windows if needed; check adequate history and actual contract. If any category unavailable, keep TP-M1 historical golden gate pending and continue synthetic engineering tests.
5. Prefer second reviewer; when solo, blind relabel after >=14 days per SRC-05 before claiming formal source-fidelity validation; record agreement, disagreement and adjudication. Initial owner-reviewed labels may support TP-M1 engineering validation, not full research parity.
6. Freeze expected values and tolerance (exact ticks/timestamps/ordered decisions for common semantics), fixture hash and reviewer/version; never change labels simply because the engine disagrees. Compare first divergent event and reason. Record intentional difference from lesson profile if present; incompatible examples are research-only.

Fixture metadata example (placeholders intentionally unresolved, not a fabricated trade):

```yaml
fixture-id: GOLD-REAL-001
status: PENDING_VERIFICATION
kind: REAL_HISTORICAL
profile: TTFM_2027_POC_FIXED_H4_M15
dataset-id: null
dataset-hash: null
contract-id: null
session-date: null
warmup-range: null
evaluation-range: null
source-reference: null
reviewer: null
label-version: 1
calendar-hash: null
effective-config-hash: null
expected:
  direction: null
  bias: null
  wick-generation: null
  evidence: []
  transitions: []
  order: null
  fills: []
  rejection-reasons: []
  final-state: null
```

Synthetic simulator oracle (not a full historical strategy example): with metadata tick 0.25, multiplier 2, quantity 1; buy continuation stop 20000, structural protection 19990; pre-existing stop triggers on next eligible minute with open 19999.75/high 20001/low 19998/close 20000.50; modeled entry 20000.25 (1 tick slip) and target 20020.75 (2 × 10.25 above actual fill). Later bar opens 19989.75, gaps through protection, modeled stop exit 19989.50. Gross −21.50 USD, fees 0.80, spread ledger 0.50, net −22.80 USD. Verify target/stop order eligibility, exact prices, no retrospective changes, no duplicate cost. Planned risk includes estimated costs as SRC-02 defines.

### 8.2 Test cases / acceptance scenarios

| Test | Layer | GIVEN / WHEN / THEN expected |
|---|---|---|
| T01 | ArchUnit + integration | Given live/paper config or broker execution binding, when starting, then reject; synthetic backtest starts offline. |
| T02 | Integration/security | Given no rights/entitlement or synthetic revocation, when accessing affected data, then block, log sanitized reason and exercise purge inventory; authorized synthetic tests remain available. |
| T03 | Adapter | Given MNQZ6 expired now but active on evaluation date, when resolving historical metadata, then exact ID/tick/multiplier/venue dates verified; root-only/unknown metadata rejected. |
| T04 | Calendar | Given approved calendar and selected trading dates, when planning range, then correct UTC edges including DST; naive midnight query identified as partial. |
| T05 | HTTP stub | Given two pages and cursor, when downloading, then correct parameters/count and termination; reject cursor cycle, foreign host and invalid body. |
| T06 | HTTP stub + restart | Given rate limit, timeout, 401/403, interrupted page or durable checkpoint, when retry/restart, then bounded backoff or block, resume exactly once logically; no key in logs. |
| T07 | Unit | Given actual-shape provider record with nanosecond start, decimals and null optional fields, when normalized, then exact Instant/OHLCV/close and null semantics. |
| T08 | Unit + DB | Given duplicate identical vs conflicting prices, negative volume, off-tick, out-of-range, malformed OHLC, when validated, then dedup with lineage or quarantine; no silent replacement. |
| T09 | Calendar + integration | Given scheduled closure, verified no-trade and unknown active minute, when checking coverage, then classify separately; unknown blocks; no fabricated candles/fills. |
| T10 | Real-data diagnostic + synthetic | Given Thanksgiving vendor label spans multiple dates, when mapping using approved calendar, then canonical buckets and discrepancy evidence independently reconciled; unresolved mapping blocks. |
| T11 | TimescaleDB Testcontainers | Given known M1 sequences across regular, DST, weekend, holiday and shortened intervals, when all seven frames reduced, then independent SQL/Java parity for keys, exact OHLCV, nullable totals, quality and ends. |
| T12 | Integration | Given precomputed H4/D1 and truncated final H4, when replaying before/at close, then no future visibility and truncated bar excluded from pattern but not observed risk. |
| T13 | Integration/fault injection | Given staging failure after COPY/before commit, pointer change and restart, when reading, then old/pinned snapshot unchanged, no partial generation, correct recovery. |
| T14 | Integration | Given current pointer changes or rights revoked during run, when reader advances, then same authorized ID or immediate abort; never switch datasets. |
| T15 | Registry/unit | Given missing detector, duplicate IDs, unknown profile field, disabled strategy or new run, when binding, then reject invalid dependency plan; fresh state and no disabled outputs. |
| T16 | Integration | Given insufficient daily lookback or warmup signals, when starting evaluation, then block/not-ready or valid warmup with zero orders, retain causal bias at boundary. |
| T17 | Event sequence | Given base/H1/H4/D1 closing together and working order, when processing interval, then fills and complete watermark precede new decision, no incomplete snapshot. |
| T18 | Rule fixture | Given bullish/bearish C2 and C3, equality, no POI and conflict, when daily closes, then exact native outcome and next-session bias. |
| T19 | Rule fixture | Given H4 FVG/EQ confirmation, oversized wick, EQ breach and stale generation, when evaluating, then expected gate outcomes and invalidations; hourly-only confirmation cannot pass. |
| T20 | Rule fixture | Given associated CISD, protected swing, missing objective, consumed target, room shortage, cutoff or invalidation, when evaluating alignment/entry, then reviewed arm or stable rejection/cancel; no fallback. |
| T21 | Simulator | Given legal continuation stop, no-touch, touch, gap-through, expiry equality or wrong-side stop, when replaying, then next-eligible-only fill or rejection; mirrored long/short and one-position constraint. |
| T22 | Simulator | Given stop/target both touched or entry-bar ordering unknown, when fill model runs, then worst feasible declared outcome and ambiguity reason, no unjustified target credit. |
| T23 | Ledger | Given synthetic oracle above, actual fill-time room failure or fee/spread inputs, when processing fills, then exact accounting and recorded protective exit request; no erased trade. |
| T24 | Lifecycle | Given session flatten, cancel or end-of-data with open position, when replay ends, then execute only eligible native exit, otherwise mark unresolved, separate unrealized P&L. |
| T25 | Report | Given no trades, all winning/losing or open exposure, when finalizing, then valid reason-coded undefined metrics and complete trace linkage. |
| T26 | E2E | Given same pinned source and executable, when two fresh JVMs run, then canonical trace/digest equal; different runtime IDs excluded. |
| T27 | Causality | Given future suffix changed/appended, when replay prefix compared through same watermark, then equal prior evidence/decisions/eligible fills; exclude end-of-data artifacts and changed provenance IDs from prefix comparison. |
| T28 | Golden fixture E2E | Given reviewed expected trace for each required real/synthetic category, when testing, then exact decisions, evidence timing, states and execution outcomes; pending/mismatch blocks respective gate. |
| T29 | Optional comparison | Given same licensed contract and eligible interval from Databento, when separately normalized, then matched/unmatched bars and exact tick/volume delta report with causes; no merged snapshot. |
| T30 | Architecture | Given existing CSV and DB adapter plus a compatible synthetic strategy, when composing, then same canonical input yields equivalent domain events; adding provider requires no core edits; disabled strategy no intents. |
| T31 | Fault injection | Given fatal analysis, DB reader or report error, when replaying, then FAILED status, diagnostics and no success report. |
| T32 | Performance | Given frozen hardware/profile and eligible scope, when cold acquisition plus DB publication and replay run, then record throughput, elapsed, heap and bounded retries; compare MDP scope against existing <600s target under approved quota; no extrapolation from connector. |

Implement with JUnit 5 parameterized rules, Mockito/stub HTTP only at ports, Testcontainers with pinned DB image, actual file/DB integration and separate opt-in licensed historical tests. JaCoCo and ArchUnit/Maven Enforcer retain existing POC goals (proposed 80% line overall, 90% branch critical simulator/risk; strategy deterministic coverage target per SRC-05). Use existing Maven module profiles; do not create a mandatory network dependency for normal CI. Suggested workflow: `mvn clean verify` offline synthetic; opt-in authorized ingestion/replay through existing CLI, then golden suite and two independent JVM runs. Actual commands and profile names must be documented after repository inspection.

### 8.3 Dataset/strategy research experiment register

No exploratory arms are required to pass the engineering baseline; pre-register each before evaluation, track every attempted arm and preserve common dataset/labels. Required engineering comparisons E01–E07 are tests, not optimization trials. Optional research arms remain separately named and cannot substitute for baseline.

| ID | Experiment | Status / purpose |
|---|---|---|
| E01 | Synthetic CSV known-answer | Required smoke |
| E02 | Same synthetic data via TimescaleDB | Required parity |
| E03 | Negative/invalid input cases | Required |
| E04 | Real golden fixture replay, valid/invalid directions | Required historical labels |
| E05 | Frozen November TTFM restricted / POC_BASE | Required baseline |
| E06 | Independent JVM repeat E05 | Required determinism |
| E07 | Perturbed future suffix and cutoff prefix | Required causal test |
| E08 | All strategies disabled | Required zero-order control under T15/T30 |
| E09 | Same real interval Databento vs Massive | Optional authorized comparison |
| E10 | No-cost simulation | Optional diagnostic, not realistic benchmark |
| E11 | SRC-05 BASE costs (zero extra slip) | Optional named cost sensitivity |
| E12 | Stressed spread/slippage/cost | Optional named cost sensitivity |
| E13 | One-tick stop buffer | Deferred research |
| E14 | Alternate wick confirmation policy | Deferred research |
| E15 | Fresh-entry CISD versus associated reuse | Deferred research |
| E16 | Alternate objective policy | Deferred research |
| E17 | Fixed H1/M5 entry pair | Deferred research |
| E18 | SMT context vs OFF with separate synchronized instruments | Deferred research |
| E19 | VFI + CISD additional confirmation | Deferred research, new profile |
| E20 | FinBERT off/on with timestamped news and versioned scores | Deferred research, not OHLCV feed |

Before any claim of edge or later paper gate, honor SRC-05 preregistration/trial budget, chronological walk-forward, untouched holdout, multi-year bare-trigger falsification, dependence-aware uncertainty and cost robustness. TP-M1 does not waive those research safeguards or authorize live/paper trading.

## 9. Observability, evidence and metrics

Persist reports in existing POC result layout, scoped per run and approved rights. Proposed additions are logical artifacts, not new database schema requirements.

| Artifact | Required content |
|---|---|
| dataset-manifest.json / data-quality.json | Dataset ID, source/contract/ranges, metadata and calendar versions/hashes, quality reasons, page counts and hashes, coverage and parity, rights reference |
| effective-config.yaml / native-rule-coverage.csv | Exact resolved defaults, plugin versions, exclusions, reviewed outstanding decisions |
| run-manifest.json | Dataset hash, config hash, code revision/build hash, JDK/dependency/TA4J versions, schema, simulator version, logical timestamps, status, output hash |
| events.jsonl / signals.csv / rejected-signals.csv | Ordered transitions, watermark, event vs availableAt, evidence/parent IDs, gate results/reasons, expiry and decision link |
| orders.csv / fills.csv / trades.csv | Links intent→risk→order→fill→trade; price, quantity, actual/estimated costs, risk, ambiguity, open vs closed |
| equity-curve.csv / backtest-results.json | Mark-to-market, realized/unrealized P&L, metrics, counts, status |
| golden-fixture-results.json / acceptance-report.md | Expected vs actual, first divergence, reviewer, test evidence, pass/fail/pending |
| provider-comparison.csv | Optional paired/unpaired bar and characteristic differences; separate dataset IDs |

Each result includes units/timezone, schema version and stable logical IDs. Hash deterministic ordered logical content (canonical decimals, stable order, UTF-8); exclude wall-clock runtime, output directory, random run UUID and operational timestamps. Include effective config, dataset, calendar, code and policy digests. For causal prefix comparisons normalize IDs that necessarily incorporate full dataset hashes and omit end-of-data artifacts.

Report total eligible sessions, no-bias/no-POI days, bias and wick counts, wick invalidations, alignment/CISD outcomes, objective and risk rejection reasons, candidate/armed/filled counts, ambiguous executions, cancellations, closed/open trade count, gross/net P&L, costs, win rate, profit factor, net expectancy in R, max drawdown, MFE/MAE where valid, and elapsed time. Undefined metrics (no trades/no losing trades, zero denominators) null with reason, not inflated. Use Micrometer and optional local Grafana with bounded labels (provider, profile, timeframe, gate, result); detailed IDs in audit, not tags. No dashboard required for acceptance.

## 10. Implementation work packages and gates

Treat existing implementation as starting point, not greenfield rewrite. Each package delivers code/config changes only where needed, traceability, positive/negative tests and evidence.

| Package | Tasks | Exit / dependency |
|---|---|---|
| TP-M1.0 — Inventory and permission | Inspect repositories, profiles, schema, mappings and tests; approve rights, cost/calendar/strategy decisions; verify local key and DB | Existing synthetic build passes; preflight documented; R01–03,R14 |
| TP-M1.1 — Acquire | Reuse/add Massive adapter, historical contract lookup, corrected bounds, pagination/checkpoints, pacing | Authorized archive and canonical generation candidate; R03–07 |
| TP-M1.2 — Certify and publish | Calendar reconciliation, all seven aggregates SQL/Java parity, COPY, snapshot publication and failure recovery | Pinned PUBLISHED generation with zero unresolved relevant issues; R07–13 |
| TP-M1.3 — Bridge and warm | Bind DB repository to POC SPI, validate effective profile, causal ordering, warmup and CSV equivalence | Same synthetic traces DB/CSV; R14–16,R29 |
| TP-M1.4 — Golden fixtures and rule coverage | Independently annotate actual examples; synthetic strategy/simulator oracles and full coverage map | Expected/actual fixture evidence, required labels; R17–22,R26 |
| TP-M1.5 — Historical run | Frozen November run, execute full replay, collect reports and costs | Completed baseline or transparent failure; R19–23,R30 |
| TP-M1.6 — Acceptance | Fresh-JVM repeat, prefix checks, optional independent vendor comparison, report | All mandatory gates below reviewed; R24–31 |

Recommended delivery order: thin synthetic end-to-end before authorized real ingestion; do not wait for historical data to validate the integration. Stop on a failed prerequisite rather than hiding it behind an optional provider or altered strategy.

### 10.1 Acceptance gates

| Gate | Mandatory threshold | Current status |
|---|---|---|
| G0 — Connectivity | Contract and M1 response/pagination verified | **PASS** — connector probe and local REST probes recorded 2026-12-21 |
| G1 — Rights and readiness | Written scoped data authorization, approved calendar/metadata/profile policies, local DB and synthetic CI | **APPROVED** — maintainer approval recorded 2026-12-21; U1–U4 closed; no external vendor correspondence attached |
| G2 — Certified snapshot | 0 conflicting/duplicate canonical keys, invalid OHLC, off-tick bars, unresolved relevant active gaps; exact SQL/Java seven-frame parity; atomic publish | **PASS** — maintainer ruling 2026-12-25; licensed certified generation `21662925-dca5-4ce8-b615-ae94bebad7b4` PUBLISHED with every criterion holding; [evidence](../../docs/plans/2026-12-25-tp-m1-g2-certified-snapshot-evidence.md) |
| G3 — Correctness | Required EARS scenarios pass, native coverage reviewed, all mandatory synthetic and approved real fixtures pass; valid positive entries verified | PENDING |
| G4 — Baseline execution | Frozen evaluation run completes, 0 look-ahead violations, 0 real orders, all decisions/order transitions traceable, no unresolved unexplained exposure | PENDING |
| G5 — Reproducibility | Exact two-JVM canonical digest equality plus causal prefix parity | PENDING |
| G6 — Operations | Recovery and revocation drills, bounded resources, performance evidence and applicable inherited MDP performance gate | PENDING |

Databento comparison is optional: record SKIPPED with reason if not authorized/available, otherwise evaluate matched minute OHLC/volume with vendor eligibility/session conventions. Differences do not automatically invalidate one source; investigate material unresolved quality defects before certifying the affected range. No minimum win rate, profit factor or P&L is a milestone acceptance criterion.

Overall statuses: SYNTHETIC_ONLY (no qualified historical snapshot or labels), BLOCKED (prerequisite), FAILED (test/replay failure), HISTORICAL_INTEGRATION_ACCEPTED (all mandatory gates pass). A successful replay without independent positive real fixtures is historical execution evidence, not full TP-M1 acceptance. Financial edge remains NOT_ESTABLISHED.

## 11. Architectural decisions, open items and limitations

| ID | Decision / question | Owner / resolution |
|---|---|---|
| TP-M1-D01 | Massive first; Databento optional independent provider | Operator approves rights and account budget before acquisition |
| TP-M1-D02 | TimescaleDB authoritative published snapshot, CSV archive/recovery, no new competing tables | Architect confirms installed repository/schema |
| TP-M1-D03 | MNQZ6 single actual contract and November evaluation, extend warmup when required | Strategy/data reviewer validates coverage and freezes dates |
| TP-M1-D04 | Calendar is authoritative over vendor label for pattern mapping | Data reviewer obtains dated CME schedule, resolves Nov anomalies/DST |
| TP-M1-D05 | Fixed H4/M15 and native resting-stop; no generic next-open entry | Strategy reviewer confirms native rules including unresolved CISD/EQ/objective details |
| TP-M1-D06 | POC_BASE simulator cost model retained, not labeled SRC-05 BASE | Owner verifies assumptions/contract currency, multiplier; no broker cost claim |
| TP-M1-D07 | Independently labeled real positive and negative fixtures prerequisite | User/reviewer supplies verified instrument, exact dates/chart examples or labels |
| TP-M1-D08 | FinBERT/SMT/VFI experiments deferred | Separate profiles after baseline, preserve pluggability |
| TP-M1-D09 | No parameter fitting on November baseline | Freeze config and separate later holdout/research plans |

Open items that still block completion: reviewed native unresolved policy definitions (plan 4.2/D-R8); known historical trade examples and their exact labels (plan 4.4/D-R3/D-R4); adequate lookback and certified snapshot publishing (TP-M1.2); and production composition of the licensed acquisition path. Rights approval (U1), pinned calendar (U2), local DB readiness (U3), and preflight records (U4) are recorded; do not turn remaining items into silent defaults.

Initial proposal note (2026-12-20): no code had been changed, no local ingestion or TimescaleDB load performed, no full historical dataset exported, no official holiday schedule certified, no manual golden labels created, and no historical TTFM result verified by this document. The prior connector probe supported connectivity and basic OHLCV checks only. Status update (2026-12-21): G0 PASS; G1 APPROVED; TP-M1.0, TP-M1.1, and TP-M1.3 recorded with synthetic implementation; TP-M1.2, task 4.4, TP-M1.5, and TP-M1.6 remain pending. Simulation is an OHLC approximation and cannot establish queue/market-liquidity fidelity.

**Next action:** complete TP-M1.2 certified snapshot and production composition; obtain verified MNQ trade labels for TP-M1.4; then run the TP-M1.5 November baseline and TP-M1.6 acceptance.

Revision 0.1 — initial milestone integration and acceptance proposal, based on existing POC, target architecture, MarketDataPlatform v0.2, native TTFM v0.7 and Massive probe observations. Gate status and task mapping synced with the TP-M1 execution plan on 2026-12-21.
