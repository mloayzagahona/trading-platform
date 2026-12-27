# TP-M1.5 — Historical Baseline Run (Frozen November) — UML + EARS Specification

## 0. Document metadata

| Field | Value |
| --- | --- |
| Specification ID | SPEC-M1BLR-001 |
| Version | 0.1 |
| Status | DRAFT |
| Milestone package | TP-M1.5 — Historical run (November baseline) |
| Source references | Master M1 spec `specifications/Platform/TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md` (EARS TP-M1-R19–R23, R30; T25; §9 artifacts; §10.1 gate G4; D06/D09); master plan `docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md` (tasks 5.1–5.3); task 3.5 replay composition (SPEC-M1RPL-001); task 2.3 warmup readiness evidence. |
| Provenance model | Confirmed (explicitly supplied / ratified), Derived (logically necessary), Proposed (engineering suggestion), TBD (unknown). |

### Assumptions and open decisions carried into this spec

| ID | Item | Status |
| --- | --- | --- |
| ASM-01 | Evaluation window is `2026-11-01` inclusive → `2026-12-01` exclusive (Confirmed, master plan 5.1). |
| ASM-02 | Certified dataset `21662925-dca5-4ce8-b615-ae94bebad7b4`, plan `plan-6da1037099049b72`, profile `tp-m1` (Confirmed, G2 PASS 2026-12-25). |
| ASM-03 | Contract `MNQ\|XCME\|MNQZ6\|2026-12-18`, tick 0.25, multiplier USD 2/point (Confirmed). |
| ASM-04 | Calendar `CME-MNQ-2026-12-21`, SHA-256 `d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860` (Confirmed). |
| ASM-05 | Restricted profile `TTFM_2027_POC_FIXED_H4_M15` v0.7 (Confirmed). |
| ASM-06 | Rights reference `MASSIVE-TOS-2026-11-24/2026-11-03`, a declared label only; manifest/resolver rights ceremony retired 2026-12-24 (Confirmed ruling). |
| ASM-07 | Cost model **POC_BASE** (ratified D06) is realized in code by `BacktestConfiguration` cost tokens and manifest `costModelVersion=TRADE_PRICE_PROXY_V1` (Confirmed correspondence; resolves the earlier POC_BASE-not-in-index flag). |
| **OPEN-01** | **Warmup-dataset prerequisite:** warmup readiness for the `2026-11-01` boundary requires lookback to ≈`2026-09-28` (25 D1 / ~22 sessions), but the certified dataset window is `2026-10-30..2026-11-30` (earliest tradingDay `2026-10-30`; no sessions before). The licensed November *run* therefore needs a wider acquisition. **The harness is buildable and verifiable on synthetic fixtures; the licensed run is operator-gated and blocked until the dataset gap is closed** (Confirmed gap; resolution TBD — operator decision). |
| OPEN-02 | G3 real-label half (4.4b) is user-gated and does **not** block E05 baseline (R2: "E05 baseline proceeds regardless") (Confirmed). |

## 1. Use Case Definition

### 1.1 Name and brief description
**UC-TP15-001 — Execute the frozen November historical backtest baseline.** The system freezes the evaluation configuration, replays the certified (or synthetic) dataset through the restricted TTFM strategy over a four-phase lifecycle, and emits the full §9 report set with an honest completion or failure disposition. Zero trades is a valid, pre-agreed outcome.

### 1.2 Primary actor
Operator (maintainer) — initiates the run and grants per-run licensed authorization when real data is used.

### 1.3 Supporting actors
- Restricted TTFM strategy (signal production).
- Execution simulator / ledger / risk (fill + accounting).
- TimescaleDB snapshot reader (pinned dataset).
- Report renderer / publisher (artifacts + canonical digest).

### 1.4 System boundary
The TP-M1.5 baseline execution capability inside the existing POC modules: configuration freeze, run lifecycle orchestration, replay/execution wiring, and report assembly. **No broker, paper, or live execution** (BACKTEST-only, TP-M1-R01). The harness composes existing building blocks; it does not reimplement the simulator, ledger, or report renderers.

### 1.5 Trigger
Operator invokes the baseline run (synthetic for automated checks; licensed only with explicit per-run authorization, BR-M1LCG-06).

### 1.6 In scope / out of scope

| In scope | Out of scope |
| --- | --- |
| Frozen-config record (5.1, D09) | Parameter fitting / optimization (D09 forbids) |
| Lifecycle VALIDATING→WARMING→REPLAYING→FINALIZING (5.2) | Broker / paper / live orders |
| Resting-stop fill model + mark-open (R19, R20, R22) | The licensed November *run* execution itself (operator-gated; blocked by OPEN-01) |
| §9 report set + reason-coded metrics (5.3, R23) | TP-M1.6 acceptance (G5/G6: E06, E07, fault drill, perf) |
| E05 baseline + E08 zero-order control | Golden real labels (G3 / 4.4b, user-gated) |
| Honest COMPLETED / FAILED disposition (R27, R30) | Databento comparison (optional, SKIPPED) |

### 1.7 Dependencies
- TP-M1.2 certified snapshot PUBLISHED (pinned `DatasetId`).
- Task 3.5 production replay composition (`TimescaleSnapshotRepository`, pinned `open(DatasetId)`, fail-closed, no CSV/offline fallback under `timescaledb`).
- Restricted profile resolution + effective-config hashing (`BacktestingProperties`, `EffectiveConfig`).
- Pinned calendar + contract metadata.
- **Dataset must cover warmup lookback + evaluation window** (OPEN-01 gap for the licensed run).

## 2. Flow of Events

### 2.1 Basic flow

| Step | Action | Requirement |
| --- | --- | --- |
| BF-01 | Operator initiates the run; system validates inputs (dataset, profile, calendar, contract) — **VALIDATING**. | REQ-TP15-002, REQ-TP15-013 |
| BF-02 | System freezes evaluation dates, dataset plan, effective profile, calendar digest, rights reference; emits frozen-config record (hashes + timestamp) **before** any evaluation trade is inspected. | REQ-TP15-001, BR-TP15-001 |
| BF-03 | System warms up structural lookback (D1 bias, M15 context, H4 alignment); entries prohibited and warmup excluded from financial metrics — **WARMING**. | REQ-TP15-011, REQ-TP15-002 |
| BF-04 | System replays bars causally; strategy produces decisions; risk/simulate arms native resting-stop orders; fills use the frozen gap/slippage rule — **REPLAYING**. | REQ-TP15-003, REQ-TP15-004, REQ-TP15-005 |
| BF-05 | On cutoff / invalidation / end-of-data, system processes native cancellation/flatten and marks open exposure without fabricated fills — **REPLAYING→FINALIZING**. | REQ-TP15-006 |
| BF-06 | System finalizes: emits manifest, ordered decision/gate traces, rejections, orders/fills, equity, metrics, canonical digest, versioned schemas — **FINALIZING**. | REQ-TP15-007, REQ-TP15-010 |
| BF-07 | System records honest disposition: `COMPLETED` (any trade count incl. zero) or transparent `FAILED` with diagnostics. | REQ-TP15-012, BR-TP15-003 |

**SEQ-TP15-001 — basic lifecycle sequence**

```mermaid
sequenceDiagram
    participant Op as Operator
    participant Run as BaselineRun
    participant Fz as FreezeConfig
    participant Wm as Warmup
    participant Eng as BacktestingEngine
    participant Rpt as ReportPublisher
    Op->>Run: initiate (synthetic | licensed+auth)
    Run->>Fz: freeze evaluation config (D09)
    Fz-->>Run: frozen-config record (hash+ts)
    Run->>Wm: warm structural lookback
    Wm-->>Run: ready | not-ready
    Run->>Eng: replay pinned dataset (causal)
    Eng-->>Run: decisions, orders, fills, ledger
    Run->>Rpt: finalize §9 artifacts + canonical digest
    Rpt-->>Run: run-manifest, trades, equity, events
    Run-->>Op: COMPLETED | FAILED (honest)
```

### 2.2 Alternative flows

| ID | Variant | Guard | Requirement |
| --- | --- | --- | --- |
| AF-TP15-01 | **Zero-trade November** (E05 produces no entries) | Expected 0–5 trades; not a defect | BR-TP15-002, REQ-TP15-012 |
| AF-TP15-02 | **E08 zero-order control** (all strategies disabled) | Must yield zero orders | REQ-TP15-009 |
| AF-TP15-03 | **Synthetic verification path** | Automated checks use synthetic fixtures, no licensed data | BR-TP15-005 |
| AF-TP15-04 | **Licensed run** | Requires explicit per-run operator authorization | BR-TP15-004, OPEN-01 |

### 2.3 Unwanted behavior / exception flows

| ID | Failure condition | Required response | Requirement |
| --- | --- | --- | --- |
| EX-TP15-01 | Required plugin / data reader / report writer fails fatally | Mark run `FAILED` with diagnostic artifacts; **no** successful result publication | REQ-TP15-008 |
| EX-TP15-02 | Warmup evidence unavailable / insufficient lookback | Block or run not-ready; zero orders; retain causal bias at boundary | REQ-TP15-011 |
| EX-TP15-03 | OHLC cannot resolve fill ordering | Conservative declared path policy + record ambiguity; never optimistic fills | REQ-TP15-004 |
| EX-TP15-04 | Fill-time room/capacity failure | Request native exit; do **not** erase fills | REQ-TP15-005 |
| EX-TP15-05 | Mandatory gate / fixture failure | Report indicates failure/pending; prohibit successful milestone claim | BR-TP15-003 |

### 2.4 Supplementary interaction diagrams
N/A — SEQ-TP15-001 covers the lifecycle; variant interactions are fully described by the flow tables above (no additional material interaction).

## 3. Special Requirements

| ID | Attribute | Obligation | Provenance |
| --- | --- | --- | --- |
| NFR-TP15-001 | Determinism | Identical pinned inputs yield identical canonical events + result digests (canonical hash excludes wall-clock/runtime IDs) | Derived from R24/§9; verified by TP-M1.6 E06 |
| NFR-TP15-002 | Causality / no look-ahead | 0 look-ahead violations; decisions use only data available at the watermark | G4 threshold; R25 |
| NFR-TP15-003 | Isolation | 0 real orders; no broker/paper/live binding | G4 threshold; TP-M1-R01 |
| NFR-TP15-004 | Traceability | All decisions and order transitions traceable (intent→risk→order→fill→trade) | G4 threshold; §9 |
| NFR-TP15-005 | Honesty | No silent success claim; disposition is COMPLETED / FAILED / BLOCKED / SYNTHETIC_ONLY | R27 |
| NFR-TP15-006 | Rights | Rights reference present in every manifest | §9; ASM-06 |

Measurable targets: none supplied for TP-M1.5 beyond the G4 qualitative thresholds (performance <600s is TP-M1.6/T32, out of scope here). Marked **TBD** where unapproved.

## 4. Preconditions

| ID | Precondition | True precondition vs runtime-validated |
| --- | --- | --- |
| PRE-TP15-01 | Certified snapshot PUBLISHED with pinned `DatasetId` | Runtime-validated (VALIDATING) |
| PRE-TP15-02 | Task 3.5 replay composition installed; `timescaledb` profile resolves pinned `SnapshotRepository.open(DatasetId)` | Runtime-validated (VALIDATING) |
| PRE-TP15-03 | Restricted profile `TTFM_2027_POC_FIXED_H4_M15` resolvable; effective config hashable | Runtime-validated (VALIDATING) |
| PRE-TP15-04 | Pinned calendar + contract metadata available | Runtime-validated (VALIDATING) |
| PRE-TP15-05 | Dataset covers warmup lookback **and** evaluation window | **Not met for the licensed run (OPEN-01).** Met for synthetic verification fixtures. |
| PRE-TP15-06 | For licensed runs: explicit per-run operator authorization | Operator precondition (BR-M1LCG-06) |

## 5. Postconditions

| Outcome | Guarantee |
| --- | --- |
| `COMPLETED` | Full §9 report set emitted; canonical digest computed; frozen-config record present; 0 look-ahead, 0 real orders; all decisions/order transitions traceable; no unresolved unexplained exposure. Zero trades is acceptable (BR-TP15-002). |
| `FAILED` | Diagnostic artifacts emitted; **no** successful publication; failure reason recorded (R30, R27). |
| Minimum guarantee | On any failure, no partial/successful result is published and the frozen config + diagnostics remain available for audit. |
| Persistent effects | Run directory + artifacts under the POC result layout; rights reference in every manifest. |

## 6. Extension Points
- EP-TP15-01: Optional `provider-comparison.csv` (Databento) — **N/A** for TP-M1.5 (recorded SKIPPED; TP-M1.6/T29).
- EP-TP15-02: Optional cost-sensitivity arms (E10–E12) — out of scope; required engineering comparisons are E05 + E08 only.

## 7. Business Rules and Invariants

### Business rules

| ID | Rule | Provenance |
| --- | --- | --- |
| BR-TP15-001 | **D09:** No parameter fitting on the November baseline. Freeze config and separate later holdout/research plans. Freeze precedes inspecting any evaluation trade. | Confirmed (D09) |
| BR-TP15-002 | **D-R6:** A zero-trade November is a pre-agreed, acceptable non-defect G4/G5 outcome (expected 0–5 trades). Zero-trade run = G4 pass. | Confirmed (D-R6) |
| BR-TP15-003 | **R27:** Never a silent success claim. Honest `COMPLETED` / `FAILED` / `BLOCKED` / `SYNTHETIC_ONLY`. | Confirmed (R27) |
| BR-TP15-004 | **BR-M1LCG-06:** Per-run licensed authorization is separate for every run. Never execute a licensed run without explicit per-run operator approval. | Confirmed |
| BR-TP15-005 | **TP-M1-R01:** BACKTEST-only. No broker/paper/live. Synthetic fixtures for automated checks; licensed runs opt-in, operator-gated. | Confirmed |
| BR-TP15-006 | **D06:** POC_BASE simulator cost model retained, not labeled SRC-05 BASE. No broker-cost claims. | Confirmed (D06) |

### Invariants

| ID | Invariant | Verification |
| --- | --- | --- |
| INV-TP15-001 | The frozen-config hash is computed **before** any evaluation trade is inspected, and the record is immutable. | Inspection + D09 evidence (AC-TP15-001) |
| INV-TP15-002 | No look-ahead: a decision at a watermark uses only data available at that watermark. | Causality test (NFR-TP15-002) |
| INV-TP15-003 | 0 real orders; no broker binding in any path. | Architecture/isolation test (NFR-TP15-003) |
| INV-TP15-004 | Canonical digest excludes wall-clock, runtime IDs, output directory, random UUID, operational timestamps. | Canonical-hash test (§9) |
| INV-TP15-005 | Rights reference appears in every manifest. | Manifest inspection (NFR-TP15-006) |
| INV-TP15-006 | Undefined metrics are null **with a reason**, never inflated. | Report test (REQ-TP15-010, T25) |

## 8. Domain and Interface Contracts

### 8.1 Frozen-config record (5.1)
Logical content: evaluation start (`2026-11-01` inclusive) and end (`2026-12-01` exclusive), dataset plan id + dataset id, effective profile id/version, calendar digest, rights reference, cost-model identity. Output: deterministic hash(es) + freeze timestamp. Contract: computed before evaluation-trade inspection; immutable thereafter.

### 8.2 Run configuration (existing anchor)
`BacktestConfiguration` (trading-core) already carries the semantic fields this run depends on: `evaluationStart` (Instant), `endOfDataPolicy` (`MARK_OPEN_AND_FLAG`), `ambiguousExitPolicy`, `limitFillPolicy`, `conflictPolicy` (`STOP_FIRST`/`STRICT_TRADE_THROUGH`/`REJECT_OPPOSING`/`TRADE_PRICE_PROXY` tokens), `slippageTicksPerMarketOrStopFill`, `spreadTicks`, `feePerContractPerSide`, `maxRiskPerTrade`, `initialCapital`, `quantity`, position caps. It exposes `canonicalText()` (path-free canonical identity). **The baseline run supplies these; it does not redefine them.**

### 8.3 Run engine (existing anchor)
`BacktestingEngine.execute(BacktestRequest, BarSource, BarAggregation, BacktestEvaluationPort)` owns one run from replay through atomic publication (reserves run directory via `RunDirectoryAllocator`, replays via `ReplayCoordinator`, publishes via `ReportPublisher`). **The lifecycle runner composes this; it does not replace it.**

### 8.4 Report set (§9)
Required artifacts: `dataset-manifest.json`/`data-quality.json`, `effective-config.yaml`/`native-rule-coverage.csv`, `run-manifest.json`, `events.jsonl`/`signals.csv`/`rejected-signals.csv`, `orders.csv`/`fills.csv`/`trades.csv`, `equity-curve.csv`/`backtest-results.json`, `golden-fixture-results.json`/`acceptance-report.md`; optional `provider-comparison.csv`. Each includes units/timezone, schema version, stable logical IDs. Reported quantities: eligible sessions, no-bias/no-POI days, bias/wick counts, wick invalidations, alignment/CISD outcomes, objective/risk rejection reasons, candidate/armed/filled counts, ambiguous executions, cancellations, closed/open trade count, gross/net P&L, costs, win rate, profit factor, net expectancy in R, max drawdown, MFE/MAE where valid, elapsed.

### 8.5 Lifecycle states
`VALIDATING → WARMING → REPLAYING → FINALIZING`. Each phase has a defined entry guard and exit guarantee (see §5). A fatal failure at any phase yields `FAILED` (EX-TP15-01).

## 9. Acceptance Scenarios

| ID | Given / When / Then | Requirements | Verification |
| --- | --- | --- | --- |
| AC-TP15-001 | Given the run starts, when the frozen-config record is produced, then its hash+timestamp exist **before** any evaluation trade is inspected (D09). | REQ-TP15-001, INV-TP15-001 | Inspection + D09 evidence |
| AC-TP15-002 | Given no trades, all winning, all losing, or open exposure, when finalizing, then valid **reason-coded** undefined metrics and complete trace linkage are emitted. | REQ-TP15-007, REQ-TP15-010, INV-TP15-006 | Unit/integration test (T25) |
| AC-TP15-003 | Given a resting stop triggers in a future eligible minute, when the fill model runs, then fill = `max(open, trigger)` + adverse slippage and **never** a signal-bar fill. | REQ-TP15-003 | Simulator test (T21/T22) |
| AC-TP15-004 | Given OHLC cannot resolve fill ordering, when the fill model runs, then the conservative declared path is applied and ambiguity is recorded. | REQ-TP15-004 | Simulator test (T22) |
| AC-TP15-005 | Given a fill occurs, when the ledger records it, then exact price/qty/fees/spread/slippage attribution + planned/actual risk are stored; a fill-time failure requests exit without erasing fills. | REQ-TP15-005 | Ledger test (T23) |
| AC-TP15-006 | Given end-of-data with an open position, when the run ends, then the position is marked open + flagged and **no** fabricated exit fill is produced. | REQ-TP15-006 | Lifecycle test (T24) |
| AC-TP15-007 | Given all strategies disabled (E08), when the run executes, then **zero** orders are produced. | REQ-TP15-009 | Control test (T15/T30) |
| AC-TP15-008 | Given a fatal plugin/reader/writer failure, when replaying, then the run is `FAILED` with diagnostics and **no** successful publication. | REQ-TP15-008 | Fault-injection test (T31) |
| AC-TP15-009 | Given a zero-trade November (E05), when the run completes, then disposition is `COMPLETED` and G4 passes (D-R6). | REQ-TP15-012, BR-TP15-002 | Baseline test (D-R6) |
| AC-TP15-010 | Given warmup evidence is unavailable, when starting evaluation, then the run blocks/not-ready with zero orders and causal bias retained at the boundary. | REQ-TP15-011 | Warmup test (T16) |

## 10. Traceability & Verification Matrix

| Requirement | Source / provenance | Flow | Diagram | Acceptance | Verification method |
| --- | --- | --- | --- | --- | --- |
| REQ-TP15-001 (freeze, D09) | Master plan 5.1; D09; R14 | BF-02 | SEQ-TP15-001 | AC-TP15-001 | Inspection + D09 evidence |
| REQ-TP15-002 (lifecycle) | Master plan 5.2 | BF-01..06 | SEQ-TP15-001 | AC-TP15-002 | Integration test |
| REQ-TP15-003 (resting-stop fill) | R19 | BF-04 | N/A | AC-TP15-003 | Simulator unit test (T21/T22) |
| REQ-TP15-004 (ambiguity) | R20 | EX-TP15-03 | N/A | AC-TP15-004 | Simulator unit test (T22) |
| REQ-TP15-005 (ledger) | R21 | BF-04 | N/A | AC-TP15-005 | Ledger unit test (T23) |
| REQ-TP15-006 (cutoff/end-of-data) | R22 | BF-05 | N/A | AC-TP15-006 | Lifecycle test (T24) |
| REQ-TP15-007 (finalize §9) | R23; §9 | BF-06 | SEQ-TP15-001 | AC-TP15-002 | Report integration test (T25) |
| REQ-TP15-008 (fatal failure) | R30 | EX-TP15-01 | N/A | AC-TP15-008 | Fault-injection test (T31) |
| REQ-TP15-009 (E05 + E08) | Master plan 5.3; E05/E08 | AF-TP15-02 | N/A | AC-TP15-007 | Control/baseline test |
| REQ-TP15-010 (undefined metrics) | T25; §9 | BF-06 | N/A | AC-TP15-002 | Report unit test (T25) |
| REQ-TP15-011 (warmup) | R15; T16 | BF-03 | SEQ-TP15-001 | AC-TP15-010 | Warmup integration test (T16) |
| REQ-TP15-012 (honest disposition) | R27; D-R6 | BF-07 | SEQ-TP15-001 | AC-TP15-009 | Baseline test (D-R6) |
| REQ-TP15-013 (input validation) | Derived from VALIDATING phase; PRE-TP15-01..04 | BF-01 | SEQ-TP15-001 | AC-TP15-001 | VALIDATING test |

## 11. Codebase anchors (for audit)

Existing building blocks the baseline run **composes** (not reimplements):

| Anchor | Location | Role |
| --- | --- | --- |
| `BacktestingEngine.execute` | trading-backtesting `BacktestingEngine.java` | Run from replay through atomic publication |
| `BacktestConfiguration` | trading-core `backtesting/BacktestConfiguration.java` | Semantic config: `evaluationStart`, `endOfDataPolicy`, fill/cost tokens, `canonicalText()` |
| `BacktestRequest` / `BacktestResult` | trading-core `backtesting/` | Run input/output |
| `ExecutionSimulator` | trading-backtesting `ExecutionSimulator.java` | Resting-stop fill, adverse slippage, protective orders |
| `TradingLedger` / `WorkingOrder` / `TradeRecord` | trading-backtesting / trading-core | Exact price/qty/fees/spread/slippage/risk accounting |
| `MetricsCalculator` / `BacktestMetrics` | trading-backtesting / trading-core | Reason-coded undefined metrics (`NO_CLOSED_TRADES`, `NO_LOSING_TRADES`, null-reason fields) |
| `ReportRenderer` / `ManifestRenderer` / `ReportPublisher` / `CanonicalHasher` | trading-backtesting `reporting/` | §9 artifacts + canonical digest (`costModelVersion=TRADE_PRICE_PROXY_V1`) |
| `WarmupSchedule` / `WarmupReadiness` / `TpM1WarmupPreflight` | trading-backtesting `warmup/` / trading-app | Warmup floors + readiness |
| `TimescaleReplayRunner` | trading-app `com.melg.trading.app` | Task 3.5 replay runner (execute over pinned snapshot) |
| `TimescaleSnapshotRepository` | trading-app `com.melg.trading.app.marketdata` | Task 3.5 pinned `SnapshotRepository.open(DatasetId)`, fail-closed |
| `PinnedSnapshotReplay` | trading-backtesting `com.melg.trading.backtesting` | Pinned-snapshot replay helper (no fallback) |
| `BacktestingProperties.evaluation-start` / `EffectiveConfig` | trading-app | Evaluation-start config + effective-config hash |
| `MarketDataMetadata.Rights` | trading-core `marketdata/` | Rights reference identity |
| `EnabledStrategy` / `StrategyPlanValidator` / `TtfmProfileConfig` | trading-strategies | Profile resolution + E08 disable |

### Net-new (to be built by the plan)
- **Frozen-config record** (5.1/D09): no `FrozenConfig` artifact exists; `AcquisitionPlanner.freeze` freezes *acquisition plans*, not the evaluation-config freeze.
- **Lifecycle runner** (5.2): no VALIDATING→WARMING→REPLAYING→FINALIZING state machine / November-baseline entry point exists in main code.
- **E05/E08 orchestration** (5.3): report plumbing + E08 disable exist; the baseline run + experiment orchestration recording honest disposition is new.

## 12. Quality Gate

| Check | Result | Notes |
| --- | --- | --- |
| No duplicate IDs / orphan references | PASS | IDs unique; all references resolve |
| Every normative requirement has named system + EARS pattern + provenance + verification | PASS | See §10 |
| Actor actions not specified as system obligations | PASS | Operator steps are scenario-level |
| Flows have defined branches + outcomes; exceptions specify minimum guarantees | PASS | §2.2/§2.3/§5 |
| Every requirement has acceptance/verification coverage | PASS | §10 |
| Diagrams agree with textual flows | PASS | SEQ-TP15-001 matches BF-01..07 |
| Invariants/states/permissions/units clear | PASS | §7/§8 |
| Proposed decisions distinct from approved | PASS | OPEN-01/OPEN-02 marked TBD/operator-gated |
| No unrequested technologies / implementation code | PASS | Spec is implementation-independent; anchors are existing |
| Rendering validation | NOT VERIFIED | Mermaid not rendered in this environment |

**Unresolved material items:** OPEN-01 (warmup-dataset gap — blocks the licensed run; harness verifiable on synthetic fixtures), OPEN-02 (G3 real labels — does not block E05).