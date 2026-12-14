# MELG Trading Platform — POC Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-14  
**Parent:** `TradingPlatform-Architecture-Specification-v0.2.md` (24-component target architecture)  
**Stack:** Java 25, Spring Boot 4.x, Maven, TA4J, BigDecimal, JUnit 6, Mockito, ArchUnit, JaCoCo, Maven Enforcer  
**Group ID:** `com.melg.trading`  
**Delivery:** OpenSpec SDD + EARS; local-first; no broker connectivity or live orders.

> This is a new, additive master specification for a proof of concept. It does not replace or modify existing platform, strategy or detector specifications. MUST denotes a proposed binding POC software requirement; RESEARCH denotes an unvalidated trading or simulation assumption. No profitability is asserted.

## 1. Purpose and scope

Build a small, deterministic trading runtime that proves the feasibility of reusable analysis components, configuration-driven strategy selection and historical execution simulation. The POC is an architectural experiment, not a production trading system.

### 1.1 Goals

- Load and validate one-minute OHLCV market data for one tradable futures contract per run, initially MNQ.
- Produce causally available, session-aligned higher-timeframe bars and technical evidence.
- Run a restricted TTFM 2027 profile first; subsequently add an independent JadeCap Outside Bar profile without editing kernel, registry, replay or simulator source code.
- Enable or disable already installed strategy and optional analysis components between runs. Required dependencies must be validated before replay starts.
- Simulate orders, stops, targets, costs and fixed-size risk controls; produce reproducible results with full decision traceability.
- Demonstrate unit, integration and architecture tests and an extensibility acceptance fixture.

### 1.2 Initial scope and staged delivery

| Capability | POC baseline | Deferred |
|---|---|---|
| Instrument | One actual MNQ contract per run; MGC supported after metadata/fixture validation | Multi-contract portfolios, continuous-series trading, rollover execution |
| Source | Local CSV with closed 1m OHLCV | Live market data, ticks, quotes, external API |
| Strategy | Restricted TTFM 2027 profile; initially JadeCap disabled | Remaining nine strategy profiles, full TTFM profile coverage |
| Plugin mechanism | Java interfaces + Spring DI discovery at startup; per-run instances | External JAR loading, PF4J, hot unload, classloader isolation |
| Storage | Local immutable input and run output files; in-memory working state | PostgreSQL, TimescaleDB, Valkey, distributed messaging |
| Execution | Historical simulation only | IBKR, paper broker, live OMS and partial fills |
| AI | None | FinBERT, Laya, XGBoost, LLMs |
| UI | CLI, CSV/JSON reports; optional Grafana | React trading dashboard |
| Runtime | One JVM per run; optional local metrics sidecars | Kubernetes, cloud, microservices |

## 2. Architecture and model overview

```mermaid
flowchart TD
    CSV[Immutable historical CSV + contract metadata + calendar] --> D[C01 Market Data Engine]
    D --> B[C02 Technical Analysis Engine]
    R[C03 Plugin Registry] --> B
    R --> S[C04 Strategy Engine]
    B --> S
    D --> E[C05 Backtesting and Risk Engine]
    S --> E
    E -->|Execution events| S
    E --> A[C06 Analytics and Reporting]
    S --> A
    D --> A
    R --> A
```

The replay coordinator in C05 controls logical time and invokes C01–C04 in a fixed order. Data arrows are runtime data flow, not Maven dependencies. Execution feedback is a domain event, never a reverse compile-time dependency. C06 has read-only access to results and audit events. Domain contracts, clock abstraction and dependency descriptors are shared kernel facilities within `trading-core`, not extra POC engines.

### 2.1 Component catalog

| ID | Component | Primary input | Primary output | Target architecture mapping |
|---|---|---|---|---|
| POC-C01 | Market Data Engine | CSV, instrument metadata, calendar | Validated base bars, closed aggregates | C01–C04 |
| POC-C02 | Technical Analysis Engine | Causal market snapshots, component configuration | Immutable evidence, indicator snapshots | C05–C08 |
| POC-C03 | Plugin Registry | Provider descriptors, run configuration | Validated bindings and instance factories | C09, C23–C24 |
| POC-C04 | Strategy Engine | Evidence, strategy state, execution events | Decisions, intentions, state transitions | C10–C11 |
| POC-C05 | Backtesting & Risk Engine | Market events, intentions, run configuration | Simulated orders, fills, positions, risk decisions | C12–C17 |
| POC-C06 | Analytics & Reporting | Run journal, equity, fills, manifest | CSV/JSON artifacts, metrics | C18, C21–C22 |

## 3. Configuration and domain conventions

Example initial configuration. Values below are simulation settings, not live trading recommendations. Fee and slippage parameters are illustrative; validate against a dated source before any empirical claim. Calendar and contract files are mandatory run inputs, not optional placeholders that silently fall back to guessed values.

```yaml
trading:
  mode: BACKTEST
  market-data:
    provider: csv
    instrument: MNQ
    contract-id: MNQ-SYNTHETIC
    path: data/MNQ-1m.csv
    metadata-path: data/instruments.yaml
    calendar-path: data/calendar.yaml
    base-timeframe: 1m
    timestamp-convention: BAR_END_UTC
    gap-policy: FAIL_RUN
    duplicate-policy: FAIL_RUN
    aggregate-timeframes: [5m, 15m, 1h, 4h, 1d]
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
      profile: JADECAP_POC_H1_M5_EQ
      specification-version: '0.1'
      target-r: '3.0'
  backtesting:
    initial-capital: '10000.00'
    quantity: 1
    max-positions-per-instrument: 1
    max-pending-entries-per-instrument: 1
    fee-per-contract-per-side: '0.40'
    slippage-ticks-per-market-or-stop-fill: 1
    spread-ticks: 1
    price-reference: TRADE_PRICE_PROXY
    ambiguous-exit-policy: STOP_FIRST
    limit-fill-policy: STRICT_TRADE_THROUGH
    end-of-data-policy: MARK_OPEN_AND_FLAG
    conflict-policy: REJECT_OPPOSING
  execution:
    provider: simulator
    live-enabled: false
  reporting:
    output-directory: results
  observability:
    metrics-enabled: false
```

`MNQ-SYNTHETIC` is only a fixture identity; a real historical run MUST supply a specific actual contract ID, provenance, tick size, multiplier and exchange schedule for the data interval. Reject unknown config fields, invalid decimals, missing required capabilities, unsupported modes, negative costs and off-grid metadata. Freeze a canonical validated configuration and compute its SHA-256 per run. Native strategy defaults not overridden by the restricted profile are inherited from the corresponding specification, with explicit effective values in the run manifest. No implicit enabling of unsupported optional modes.

### 3.1 Domain records

| Record | Required semantics |
|---|---|
| InstrumentId | Contract identity, root, exchange; no root-only execution |
| CandleBar | Contract, timeframe, start/end UTC, OHLCV, availableAt, source sequence |
| MarketSnapshot | As-of logical time, immutable closed-bar views, data quality and session state |
| Evidence | Type, version, instrument, timeframe, evidence ID, availableAt, expiry/validity, provenance |
| StrategyState | Per-run/per-profile state, schema version, checkpoint-compatible representation |
| StrategyDecision | Decision ID, outcome, reason, evidence IDs, state transition |
| TradeIntent | Intent ID, strategy/profile, side, entry policy/price, stop, target, availableAt, expiry |
| RiskDecision | Accepted/rejected, reason, approved quantity and estimated risk |
| SimOrder / ExecutionReport | Order identity, status, fill price/quantity, fees, logical timestamps |
| RunManifest | Dataset, metadata, calendar, plugin and config hashes; code revision, policy versions |

Prices and cash use BigDecimal; quantity is an integer number of contracts; tick rounding is explicit and tested. Volume uses a nonnegative integer or a documented provider-specific decimal representation. Use `Instant` for event time and a versioned exchange-calendar service for local session conversion. Each record distinguishes event time from availability where applicable.

## 4. High-level component specifications

### 4.1 POC-C01 — Market Data Engine

**Purpose:** Provide a reliable, provider-neutral, causal market stream.

**Inputs:** Immutable CSV file with `timestamp,open,high,low,close,volume`; separate instrument metadata and session calendar. Explicit timezone and timestamp meaning; file SHA-256 and dataset provenance.

**Responsibilities:** Stream rows in chronological order; reject duplicate or out-of-order timestamps, malformed numbers, negative volume, invalid OHLC relationships, nonfinite/invalid prices, off-tick values where applicable and missing scheduled bars under the strict gap policy. Distinguish exchange closure/holiday/halt from a data gap. Aggregate bars in exchange-session buckets, including overnight sessions and DST transitions, using the first open, max high, min low, last close and summed volume. Publish only completed aggregate bars. Explicitly mark/exclude truncated bars from pattern detection; never manufacture missing candles. Provide warm-up bars without allowing trades until the requested start.

**Outputs:** Validated `CandleBar`, `BarClosed` and data-quality diagnostics. When multiple intervals close together, deliver a complete same-watermark snapshot rather than allowing partial timeframe visibility.

**Dependencies:** Domain contracts, calendar and metadata; no dependency on strategy or execution code.

**Failure policy:** Fail run on unexpected data gaps or invalid inputs; record file/row/reason. Do not silently repair price history.

**Acceptance:** Synthetic overnight, holiday, DST and truncated-session fixtures yield exact expected OHLCV; malformed CSV and duplicate rows fail with a stable reason; appending future bars does not alter earlier finalized bars.

### 4.2 POC-C02 — Technical Analysis Engine

**Purpose:** Provide independently replaceable, causal analysis capabilities.

**Inputs:** Market snapshots, component descriptor/configuration and isolated component state.

**Baseline capabilities:** Fractal C2/C3, confirmed swings, CISD, liquidity sweep, FVG, POI, protected swing, daily EQ/wick evidence and objective lifecycle required by the restricted TTFM profile. Add Outside Bar and JadeCap location/EQ calculations in P5. TA4J is an internal adapter for applicable standard indicators and bar-series operations; custom detectors implement existing authoritative semantics. SMT, PSP, EMA/ATR and VWAP are not mandatory POC capabilities unless explicitly required by a selected profile; unsupported features must be rejected rather than fabricated.

**Responsibilities:** Topologically evaluate declared dependencies; expose typed, immutable evidence; prevent consumption of unconfirmed pivots or future candle extremes; maintain per-run state; share identical configured capabilities only when scope, state and input identity match. Use explicit `NOT_READY`, `UNAVAILABLE`, `AVAILABLE` results rather than interpreting missing evidence as neutral or passing.

**Outputs:** Evidence snapshots with IDs, availability, source bars and invalidation/expiry information.

**Dependencies:** C01 output contracts and registry-resolved upstream analysis capabilities. No access to broker, order or portfolio commands.

**Failure policy:** Missing required evidence prevents entry; exceptions terminate the affected POC run with diagnostics rather than silently skipping results.

**Acceptance:** Bullish/bearish synthetic fixtures, equality and invalidation cases, prefix-invariance tests and duplicate shared-instance evaluation checks pass. Replacing a compatible optional implementation requires configuration only after registration.

### 4.3 POC-C03 — Plugin Registry

**Purpose:** Demonstrate pluggability without implementing a general-purpose plugin framework.

**Inputs:** Spring-discovered provider factories, plugin descriptors and immutable run configuration.

**Responsibilities:** Discover providers by unique ID/version; validate API compatibility, configuration and requested capabilities; reject missing required dependencies, ambiguous bindings, incompatible versions and cycles; resolve a stable DAG; instantiate fresh state per run and profile; optionally share analysis instances by canonical key `(capability, implementation/version, config hash, input contract, timeframe, run scope)`. The strategy registry manages logical profiles; provider discovery manages implementations. Do not allow direct lookup of infrastructure services from plugins.

**Outputs:** Immutable resolved run plan, deterministic evaluation order and plugin manifest.

**Lifecycle:** DISCOVERED → VALIDATED → INITIALIZED → READY → RUNNING → STOPPED. A failed run is terminal. Enable/disable and replace between runs only; no dynamic unloading or mutation within a run. Shared components remain bound while any active profile requires them.

**Dependencies:** Domain and plugin SPI only. Spring is an application composition adapter.

**Failure policy:** Reject invalid run plans before data replay. A disabled strategy is not evaluated and cannot emit intentions. Disabling a required capability while its consumer is enabled is rejected.

**Acceptance:** Register a synthetic independent strategy and later JadeCap by adding a provider and configuration; core source is unchanged. Verify duplicate IDs, cycles, missing capabilities, disabled components and isolation between consecutive runs.

### 4.4 POC-C04 — Strategy Engine

**Purpose:** Evaluate native rules and convert outcomes into neutral trade intentions without order access.

**Inputs:** Causal evidence, immutable configuration, logical clock, strategy state and simulated execution reports.

**Responsibilities:** Apply the restricted profile rules and native invalidations; track per-profile states; emit accepted/rejected decisions with reason and evidence lineage; enforce intention expiry; collect all enabled strategy decisions for the same watermark before arbitration. Initial independent mode only. Opposing intentions on one contract are rejected as a batch; same-direction duplicates select one by configured priority then stable ID; existing open or pending exposure blocks additional entries. Priority is a reproducibility policy, not a profitability ranking. A strategy can issue cancel/exit requests, not direct orders. State moves to in-trade only on a fill report; a rejection or cancellation is explicitly processed.

**Outputs:** `StrategyTransition`, `TradeIntent`, cancellation/exit intentions and audit events.

**Dependencies:** C02 evidence contracts, C03 provider bindings, execution report contracts. No simulator implementation imports or direct order access.

**Failure policy:** Invalid intent is rejected with reason; plugin exceptions fail the run and retain diagnostic state. No live exposure exists in this POC.

**Acceptance:** Fixed fixture decisions match expected event/price/time; adding a disabled plugin produces no decision differences; enabling a second plugin produces deterministic arbitration and no duplicate exposure.

### 4.5 POC-C05 — Backtesting & Risk Engine

**Purpose:** Own the event clock, replay loop, simulated execution, capital and risk ledger.

**Inputs:** C01 events, C04 decisions, frozen run configuration and contract metadata.

**Responsibilities:** Process deterministic event batches; reserve risk before simulated order placement; own orders and positions; enforce fixed integer quantity, one pending entry or position per contract, nonnegative equity/available risk rules, valid stop/target and configurable monetary cap if supplied. Margin and portfolio exposure beyond the simplified constraints are explicitly unsupported. Calculate gross and net P&L, fees and estimated cost from the contract multiplier. Support market, stop and limit entry semantics; attach protective stop and target on entry; cancel/expire pending orders; propagate execution events. Track cash/realized P&L and mark-to-market equity at defined bar closes.

**Outputs:** Orders, execution reports, position changes, risk decisions, equity and journal records.

**Dependencies:** Domain, data/strategy contracts and simulator policies. Owns replay orchestration; no dependency on a particular strategy class.

**Failure policy:** Reject invalid intent or insufficient simulated risk capacity. Failed replay produces a failed manifest, not a success report. No broker adapters, credentials or network routing in application composition.

**Acceptance:** Test next-open entry, stop gaps, limit non-fill/touch, expiry, same-bar ambiguity, target/stop symmetry, fee accounting, one-position constraint and repeatability. Report unresolved end-of-data exposure explicitly.

### 4.6 POC-C06 — Analytics & Reporting

**Purpose:** Provide auditable, reproducible output with no mandatory database or dashboard.

**Inputs:** Immutable journal, orders/fills, strategy decisions, equity series and manifest.

**Responsibilities:** Write per-run outputs to a unique directory; compute net/gross P&L, trade count, win rate, profit factor, net expectancy in R, maximum drawdown and cost attribution. Define undefined metrics as null with reason (e.g. no losing trades for profit factor; no closed trades for expectancy). Keep open positions separate from closed-trade metrics. Use initial risk at entry as R denominator, with gap losses allowed to exceed 1R. Optional Micrometer/Prometheus/Grafana monitoring must not change decision semantics. Avoid high-cardinality metric tags; detailed IDs belong in output files.

**Outputs:** `run-manifest.json`, `trades.csv`, `signals.csv`, `rejected-signals.csv`, `orders.csv`, `equity-curve.csv`, `events.jsonl`, `backtest-results.json`; canonical result hash. Include units, timestamps and schema versions.

**Dependencies:** Domain and read-only result contracts; no order authority.

**Failure policy:** Atomic publication of completed results (temporary directory then finalize); incomplete outputs marked failed. Never overwrite a prior run.

**Acceptance:** Hand-calculated trade fixture matches reports; empty/zero-loss/open-position cases handled; output hashes equal across equivalent runs after excluding operational metadata.

## 5. Strategy profiles and composition

### 5.1 TTFM 2027 restricted POC profile

Reference: `Ttfm2027Strategy-SpecificationV0.7.md`. Use daily C2/C3 bias, 4H closure wick confirmation, fixed 4H/15m pairing, associated 15m CISD, protected swing, native POI and objective-room requirements, structural stop and resting continuation stop entry. Retain EQ invalidation, running-extreme handling, entry and confirmation cutoffs, minimum stop, evidence generation IDs and native cancellation/retry behavior wherever applicable to this restricted profile. Fixed 2R target; no runner; no upward/downward escalation, alternate hourly-only confirmation or time-exit research variants. SMT OFF is an explicit research override of the native context-only default. Native flatten/cutoff and order invalidation rules remain in force; exact calendar and effective defaults must be frozen before P3.

This is deliberately not full TTFM v0.7 parity. P3 must produce a traceability table listing each native requirement as implemented, explicitly excluded, or not applicable. Unresolved contradictions or missing mandatory rules block P3 acceptance; they cannot silently be simplified. The first slice may use synthetic fixtures rather than a large historical dataset.

### 5.2 JadeCap restricted POC profile

Reference: `JadeCapOutsideBarStrategy-Specification.md` v0.1. Implement the independent H1/M5 baseline using strict outside-bar sweep/opposite close, native location requirements, EQ limit entry proxy, full outside-range structural stop, fixed 3R target and native expiry/invalidation policies. Exact effective location lookback, holding and session rules must be approved in P5; the EQ proxy and 3R are research assumptions, not verified performance claims. No FVG/positional/CISD entry variants or hierarchical mode initially. Disabled by default. Native semantics take precedence over convenience of the simulator.

### 5.3 Extensibility experiment

Run TTFM only; run JadeCap only; run both with deterministic conflict policy; run neither and confirm zero order creation. Record module diff and capability bindings. A third tiny synthetic strategy can validate SPI independently before complex trading rules are implemented. A newly added plugin may require a new analysis capability, but must not require changes to replay, portfolio, simulator or registry internals.

## 6. Java contracts and replay lifecycle

The following snippets define conceptual contracts, not compilable production code. SPI types are JDK/domain types only; Spring and TA4J remain internal adapters. Factories rather than mutable singleton strategy instances provide run isolation.

```java
public interface MarketDataProvider {
    Stream<CandleBar> load(InstrumentId instrument, TimeRange range);
}

public interface AnalysisPlugin {
    PluginDescriptor descriptor();
    AnalysisInstance create(ComponentConfiguration configuration);
}

public interface AnalysisInstance {
    ComponentTransition evaluate(ComponentState state, AnalysisInput input);
}

public interface StrategyPlugin {
    PluginDescriptor descriptor();
    StrategyInstance create(StrategyProfile profile);
}

public interface StrategyInstance {
    StrategyTransition onEvent(StrategyState state,
                               StrategyEvent event,
                               StrategyContext context);
}

public interface BacktestingEngine {
    BacktestResult execute(BacktestRequest request);
}
```

`PluginDescriptor` declares stable ID, version, API compatibility, provided and required capability IDs, optional capabilities, scope, configuration/state schema and warm-up needs. `StrategyContext` exposes only read-only evidence and account/position views. `StrategyTransition` carries next state, intentions and diagnostics. No direct wall clock, random generator, network, global mutable state or broker access from deterministic plugins. Inject logical time and seeded randomness if a future experiment requires it.

```mermaid
stateDiagram-v2
    [*] --> Validating
    Validating --> Warming: valid inputs and bindings
    Validating --> Failed: validation error
    Warming --> Replaying: warmup complete
    Warming --> Failed: insufficient history
    Replaying --> Finalizing: end of data
    Replaying --> Failed: fatal error
    Finalizing --> Completed: outputs committed
    Finalizing --> Failed: publication error
    Completed --> [*]
    Failed --> [*]
```

### 6.1 Deterministic event ordering

At each base bar interval: (1) process eligible resting orders and existing protection using that interval's OHLC under the declared simulator policy; (2) publish execution reports and update portfolio/strategy state; (3) finalize the bar and all higher timeframes ending at its close; (4) evaluate the analysis DAG; (5) evaluate enabled strategies in stable order using the full same-watermark snapshot; (6) arbitrate intents and validate risk; (7) submit simulated orders for the next eligible interval; (8) journal and mark equity. A close-derived intention cannot fill inside the bar that generated it. The next interval may start at the same timestamp as the previous interval's close; sequence phase determines causal ordering. Expiry and session boundaries are checked before eligible fills; intra-bar expiry not resolvable from OHLC is conservatively handled and labeled. Execution callbacks must not introduce retroactive orders inside a processed interval.

## 7. Repository and infrastructure

```text
melg-trading-platform/
  pom.xml
  trading-core/         # domain, SPI, registry contracts and implementation
  trading-market-data/  # CSV adapter, validation, calendar, aggregation
  trading-analysis/     # TA4J adapter and custom component providers
  trading-strategies/   # TTFM and JadeCap provider implementations
  trading-backtesting/  # replay, simulation, risk, reports
  trading-app/          # Spring composition, CLI, configuration
  data/                # synthetic fixtures; licensed data excluded from git
  results/             # generated run output; excluded from git
  deployment/          # optional Prometheus/Grafana Compose profile
  architecture/        # master and component specs, ADRs
  openspec/
  CLAUDE.md
  README.md
```

Dependency rules: core depends on JDK only; market-data, analysis and strategies depend on core contracts, not one another's concrete implementations; backtesting depends on core contracts and run bindings, not named strategy implementations; app composes modules. TA4J stays in analysis. Spring annotations/composition may live in app or thin adapters without infecting pure domain classes. ArchUnit and Maven Enforcer verify boundaries and version convergence. Use Java 25 toolchain, pinned compatible Spring Boot 4.x and TA4J versions, reproducible Maven builds. Exact versions must be selected and compatibility-tested in P0; this specification does not assert current release compatibility. Default CLI run exits after reports; optional metrics profile can expose bounded run metrics while active, but short runs do not require scrape availability. Docker Compose is optional for observability, not required for core execution.

## 8. Integration with target architecture

The six components are bounded slices of the target 24-component architecture. Retain stable domain and SPI contracts so later TimescaleDB and broker adapters can replace CSV and simulation without altering strategy rules. Extract production-grade persistence, risk, OMS and plugin runtime only after validated need. POC order IDs, state transitions and journaling should be compatible in concept with later OMS evolution, but restart recovery, broker idempotency and partial fills are not proven by this simulation. The existing architecture v0.2 remains the target, not the POC implementation backlog.

## 9. Decisions, assumptions and open items

| ID | Decision / assumption | Validation or follow-up |
|---|---|---|
| D01 | One JVM, six Maven modules, CLI-first | P0 build and synthetic smoke test |
| D02 | One actual MNQ contract per run | Verify provenance, tick metadata and calendar; MGC later |
| D03 | CSV only; no database | Prove data integrity and memory usage |
| D04 | Spring factory discovery, immutable run plans | Prove add/remove and dependency tests |
| D05 | Fixed H4/M15 TTFM restricted profile | Approve native-rule coverage map in P3 |
| D06 | JadeCap second; initially disabled | Approve restricted rules and source limitations in P5 |
| D07 | One position or pending entry, fixed quantity | Verify accounting and risk scenarios; not live-grade risk |
| D08 | OHLC-only simulation, conservative ambiguity | Sensitivity tests; no queue or liquidity fidelity claims |
| D09 | Optional Grafana/Prometheus | Prove core works without sidecars |
| D10 | No AI, broker or external plugin JAR | Reassess only after POC exit gate |
| D11 | Historical contract/market data not supplied | Obtain licensed data; use labeled synthetic fixtures meanwhile |
| D12 | No overnight rollover/cross-contract portfolio | Use a single contract and explicit run boundaries |

## 10. Formal requirements, validation and milestones

### 10.1 EARS requirements and traceability

| ID | EARS requirement | Component | Acceptance scenario |
|---|---|---|---|
| POC-R01 | The platform shall accept BACKTEST mode only. | C05/app | Live or paper mode fails startup. |
| POC-R02 | When CSV input is loaded, the platform shall validate schema, sequence and prices before consuming each event. | C01 | Invalid high/low or duplicate timestamp fails run. |
| POC-R03 | If an expected scheduled bar is absent, the platform shall fail the strict replay. | C01 | Missing active-session minute fails; holiday gap passes. |
| POC-R04 | When an aggregate timeframe closes, the platform shall publish only its finalized causal OHLCV. | C01 | Future constituent bars do not change past published bars. |
| POC-R05 | While an analysis capability is not ready, the platform shall prevent dependent entry authorization. | C02 | Missing confirmed swing yields rejection/no intent. |
| POC-R06 | When a provider is registered, the platform shall validate identity and compatibility. | C03 | Duplicate ID or incompatible SPI fails. |
| POC-R07 | If a required dependency is absent or cyclic, the platform shall reject the run plan. | C03 | Disabled required detector or dependency cycle fails before replay. |
| POC-R08 | Where a strategy is disabled, the platform shall exclude it from evaluation and intention generation. | C03/C04 | Both strategies disabled produces zero orders. |
| POC-R09 | The platform shall support adding a compatible strategy provider without editing kernel source code. | C03/C04 | Synthetic provider and JadeCap registered by configuration/composition only. |
| POC-R10 | When multiple strategies evaluate at one watermark, the platform shall arbitrate their intents deterministically. | C04 | Opposing batch rejected; same direction stable winner. |
| POC-R11 | When a strategy emits an intent, the platform shall validate price geometry, tick size, expiry and capacity before simulation. | C05 | Wrong-side stop, expired intent or occupied instrument rejected. |
| POC-R12 | While an entry order or position exists, the platform shall prevent additional exposure for the contract. | C05 | Concurrent second entry rejected. |
| POC-R13 | When a bar-close signal produces an order, the platform shall prevent fills in the signal bar. | C05 | Next-interval fixture passes; same-bar fill rejected. |
| POC-R14 | When stop and target order cannot be distinguished within an OHLC bar, the platform shall apply the configured conservative policy. | C05 | STOP_FIRST fixture yields stop exit. |
| POC-R15 | When a simulated fill occurs, the platform shall apply configured costs and emit an execution report. | C05 | Hand-calculated cash and fees match. |
| POC-R16 | When replay ends with open exposure, the platform shall mark and report unresolved positions separately from closed trades. | C05/C06 | Open final position is not invented as a closed trade. |
| POC-R17 | The platform shall produce a versioned run manifest and traceable result artifacts. | C06 | Every simulated order links to risk, intent and evidence. |
| POC-R18 | When identical canonical inputs and executable versions are replayed, the platform shall produce identical canonical output hashes. | All | Two independent JVM runs yield equal hashes. |
| POC-R19 | If a required plugin throws an unhandled exception, the platform shall mark the run failed and retain diagnostic artifacts. | C03–C06 | Injected exception cannot publish success. |
| POC-R20 | The platform shall operate without AI, broker, database or observability sidecars. | App | Offline synthetic integration test succeeds. |

### 10.2 Test approach

JUnit 6 parameterized unit tests for mathematical and strategy rules; Mockito only at external port boundaries; integration tests with actual CSV and registered providers. ArchUnit checks dependency direction and absence of broker imports; Maven Enforcer checks runtime/dependency compatibility; JaCoCo proposed initial gate 80% line coverage overall and 90% branch coverage for critical simulator/risk rules, with explicit exceptions reviewed. No percentage substitutes for causal and negative-path coverage. Add prefix invariance (future data edits cannot affect past decisions), mirror bullish/bearish tests, DST/holiday fixtures, invalid OHLC, stale evidence, all entry order types, gap handling, duplicate/expired intents, deterministic replay, component sharing and cross-run isolation.

Research experiments: synthetic known-answer trade; zero-cost vs baseline vs stressed costs; conservative ambiguity sensitivity; TTFM standalone; JadeCap standalone; combined; both disabled; optional component ablation when implemented; chronological train/validation/holdout if parameter selection is attempted. Preserve dataset IDs and never tune on final holdout. No minimum win rate or profit factor is a POC acceptance requirement.

### 10.3 Implementation milestones

| ID | Scope | Exit gate |
|---|---|---|
| P0 | Maven foundation, Java/toolchain, Spring Boot, CI, OpenSpec, ADRs | Clean build; architecture and offline smoke test |
| P1 | Domain records, CSV, calendar, aggregation | Known-answer OHLCV, gaps, DST and provenance tests |
| P2 | Analysis providers and initial SPI/registry | Dependency DAG, isolated instances, causal fixtures |
| P3 | Restricted TTFM strategy and synthetic strategy SPI proof | Native coverage map, deterministic signal/state fixtures |
| P4 | Replay, risk, simulator, reporting | End-to-end synthetic trades and deterministic hashes |
| P5 | JadeCap provider and combined evaluation | No core edits required; standalone/combined/disabled tests |
| P6 | POC evaluation and architecture review | Acceptance matrix, reproducible reports, known limitations and go/no-go for next scope |

Begin thin end-to-end synthetic replay early in P1–P3; do not wait until P4 to exercise event contracts. Each milestone has an EARS specification, proposal/design/tasks, requirement traceability and positive/negative acceptance scenarios using OpenSpec SDD. No strategy implementation starts before relevant contracts and test fixtures are agreed.

## 11. Execution assumptions, transaction costs and metrics

Historical bars do not encode within-bar sequence, bid/ask, queue position, latency or actual executable liquidity. Therefore simulated results are estimates. Market orders fill at the next eligible open plus modeled adverse costs; stop orders must rest before trigger and gap through at a worse opening price where applicable; limit entries require strict trade-through, with no favorable fill improvement in the baseline. Limit touch alone is not a fill. Never apply a cost adjustment that violates a limit price. Use a separate spread cost ledger for the trade-price proxy (half configured spread per side in monetary units); apply adverse slippage to modeled market/stop prices, not to limit prices; deduct fees once per fill side. Avoid counting spread or slippage twice. Quantize executable prices to the tick grid. A target limit requires the same declared trade-through assumption; stop protection is conservatively activated on the entry bar, and ambiguous entry/exit orderings use worst feasible outcomes under the OHLC path assumption, recorded with a reason. Gaps can exceed planned risk. No partial fills, market impact or volume participation claims in this POC.

For quantity q, multiplier M, side s (+1 long/-1 short), executable prices E and X:

- Gross price P&L = s × (X − E) × M × q.
- Net P&L = gross price P&L − fees − separately accounted spread costs (slippage already in E/X).
- Planned risk = |planned entry − stop| × M × q + estimated round-trip costs, including expected adverse slippage. Use this frozen positive amount as R denominator; report actual loss separately.
- Net expectancy = mean of net trade P&L divided by each trade's frozen planned risk.
- Maximum drawdown = maximum peak-to-trough decline of the mark-to-market equity series; report cash and percentage with defined denominator.

Example synthetic fixture: MNQ assumed multiplier $2 per point, tick $0.25, one contract. Planned entry 20000, stop 19990; market fill 20000.25 and stop fill 19989.75 after adverse slippage. Gross loss $21.00; fees $0.80; separate 1-tick round-trip spread cost $0.50; net loss $22.30. Fixture metadata and costs are illustrative, not verified broker pricing.

At end of data cancel pending entries in the simulation, retain any open position marked at final available price, and identify unresolved exposure and unrealized P&L. A native session exit should have been simulated if the relevant eligible events exist. Do not fabricate a closing fill at the dataset boundary. Canonical outputs exclude run UUID, wall-clock duration, output directory and operational timestamps but include logical timestamps, ordered decisions, fills, effective configuration and all input digests.

## 12. Non-goals and POC exit criteria

Non-goals: live trading, paper broker execution, hot plugin unloading, production-grade OMS, crash-resumable trading, order book modeling, AI, full eleven-strategy implementation, portfolio optimization, distributed infrastructure and GUI. No source-video reproduction or profitability guarantee.

POC succeeds when POC-R01–R20 pass, the restricted native-rule coverage maps are reviewed, the two strategy plugins are independently configurable, synthetic end-to-end fills and accounting are verified, canonical results reproduce across independent runs, and an architecture review confirms no core changes for the second strategy. A licensed historical dataset is needed for an empirical historical evaluation; if unavailable, label the outcome **synthetic architectural proof only**, not historical strategy validation. Historical results, if produced, remain research evidence and do not authorize trading.

## 13. References, limitations and revision policy

Internal source contracts: `TradingPlatform-Architecture-Specification-v0.2.md`; `Ttfm2027Strategy-SpecificationV0.7.md`; `JadeCapOutsideBarStrategy-Specification.md` v0.1; `StrategyOrchestrator-Specification.md` v0.1; relevant existing Fractal Model, Protected Swing, POI, Trading Session, Timeframe Profile and Outside Bar specifications. Existing documents remain unchanged. The restricted profiles and simulator assumptions are POC engineering proposals; original video transcripts/charts, broker fees, calendar revisions, data licensing and actual dependency compatibility have not been independently reverified for this document. No Java code has been implemented or compiled, and no historical backtests have been run.

Next deliverable: `TradingPlatform-POC-P0-Foundation-EARS-Specification.md`, with an OpenSpec-ready implementation proposal. Generate subsequent P1–P6 requirements and component-level specifications as needed; do not create all production components upfront.

Revision 0.1 — initial local-first POC scope, six component specifications, two staged strategies, deterministic simulation and acceptance gates.
