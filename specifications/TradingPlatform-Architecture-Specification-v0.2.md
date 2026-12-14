# MELG Trading Platform — Architecture Specification

| Field | Value |
|---|---|
| Version | 0.2 |
| Date | 2026-12-14 |
| Status | Proposed; research-first; no live activation authorized |
| Group ID | `com.melg.trading` |
| Baseline | Java 25 LTS, Spring Boot 4.x, Maven, TA4J |
| Method | OpenSpec SDD + EARS |
| Initial scope | MNQ and MGC; IBKR candidate execution adapter; 1-minute base bars |
| Supersedes | Platform architecture proposal v0.1 only |

## 1. Purpose and scope

Build a strategy-independent runtime supporting deterministic multi-strategy trading, historical replay, backtesting, optimization, paper trading, and controlled live execution. Treat existing trading strategies and analysis components as independently versioned plugins. Keep portfolio safety, audit and broker reconciliation mandatory. This document defines platform boundaries, high-level component contracts and acceptance requirements, not trading rules or evidence of profitability.

Existing TTFM 2027 v0.7 and native strategy specifications remain authoritative for strategy behavior. The existing Strategy Orchestrator v0.1 remains the source of its native research defaults (disabled, shadow, backtest-only) until a separate approved change. Java 25 is the proposed platform baseline; older Java 21 strategy specifications are not silently rewritten. All architecture choices not explicitly inherited are proposed.

Non-goals: high-frequency colocated trading, arbitrary untrusted code in the core JVM, immediate production trading, automatic model promotion without approval, claiming proven strategy edge, or mandatory distributed services.

## 2. Architecture and boundaries

```mermaid
flowchart TD
  A[Market providers] --> B[Market data and calendar C01-C04]
  B --> C[Analysis C05-C08]
  C --> D[Strategy registry and evaluation C09-C10]
  D --> E[Orchestrator C11]
  E --> F[Portfolio and risk C12-C13]
  F --> G[OMS C14]
  G --> H[Execution gateway C15]
  H --> I[Broker or simulator]
  I -->|Execution reports| G
  G -->|Committed execution events| F
  G -->|Lifecycle events| D
  J[AI evidence C19-C20] --> C
  J --> E
  K[Replay and research C16-C18] --> B
  K -->|Simulation configuration| H
  L[Persistence and audit C21] --- B
  L --- D
  L --- F
  L --- G
  M[Control plane C22] --> N[Plugin manager and dependency registry C23-C24]
  N -. lifecycle .-> B
  N -. lifecycle .-> C
  N -. lifecycle .-> D
  N -. lifecycle .-> J
```

The shared kernel (domain contracts, event scheduler, clock, identities, configuration and audit primitives) is cross-cutting, not an additional numbered component. Logical modules are not microservices. Control-plane edges govern lifecycle, not order authorization. Execution feedback uses committed domain events rather than reverse package dependencies.

Core invariants: no look-ahead; deterministic replay; no direct broker access by strategies; immutable evidence; central risk reservation; idempotent economic orders; explicit version compatibility; fail closed for new exposure; maintain protection for existing exposure; no authoritative trading state in caches. Optional plugins default disabled. Provider or algorithm replacement does not imply semantic equivalence.

## 3. High-level component catalog

Each numbered component has a bounded responsibility, inbound contract, output contract, permitted dependencies, operational behavior and an acceptance gate. These are architectural contracts; detailed EARS specifications must refine all algorithms, schemas and numeric thresholds before implementation.


### Domain A. Market data

#### C01 — Market Data Gateway

**Classification:** Provider SPI; mandatory capability, replaceable adapters.

**Responsibility:** Normalize live and historical trades, quotes, volume and bars; manage provider sessions, rate limits, backfill and source identity.

| Contract | Specification |
|---|---|
| Inputs | ProviderEvent, HistoricalDataRequest, InstrumentRef |
| Outputs | NormalizedMarketEvent with source sequence, event/receive/available times and revision |
| Dependencies | C04, C21; kernel |
| Invariants / failure policy | Provider failures trigger bounded retry and data-health events; never invent data; one authoritative source policy per series. |
| Minimum acceptance scenario | Replay identical provider fixture twice; deduplicate reconnect overlap and preserve volume units. |

#### C02 — Market Data Quality

**Classification:** Mandatory core; replaceable validation rules.

**Responsibility:** Validate OHLCV bounds, missing/duplicate/out-of-order records, staleness and data provenance. Quarantine suspect data and track coverage.

| Contract | Specification |
|---|---|
| Inputs | NormalizedMarketEvent, CalendarSnapshot, QualityPolicy |
| Outputs | ValidatedMarketEvent or QuarantineRecord; DataHealth |
| Dependencies | C01, C04, C21 |
| Invariants / failure policy | Missing/late events cannot be silently filled; corrections become new revisions; stale critical input blocks new entries. |
| Minimum acceptance scenario | Inject gaps, duplicates, stale ticks and invalid OHLC; assert reason codes and blocked dependent signals. |

#### C03 — Bar Aggregation Engine

**Classification:** Mandatory capability; configurable aggregation policies.

**Responsibility:** Construct session-aligned bars, close/watermark handling, partial-session metadata and multi-timeframe snapshots.

| Contract | Specification |
|---|---|
| Inputs | ValidatedMarketEvent, CalendarSnapshot, TimeframeRequest |
| Outputs | BarClosed, BarRevised, SeriesSnapshot |
| Dependencies | C02, C04, C21 |
| Invariants / failure policy | Separate forming from closed bars; no retroactive live decisions; aggregate volume only from compatible source units. |
| Minimum acceptance scenario | Verify exact OHLCV, DST, session breaks and end-of-session partial bars against fixtures. |

#### C04 — Instrument & Calendar Service

**Classification:** Mandatory capability; versioned providers.

**Responsibility:** Own contract identity, tick size, multiplier, currency, sessions, holidays, expiry and rollover policy.

| Contract | Specification |
|---|---|
| Inputs | InstrumentReferenceData, CalendarRevision, RolloverPolicy |
| Outputs | InstrumentSpec, TradingSession, ContractMapping |
| Dependencies | C21; external reference adapter |
| Invariants / failure policy | Missing or stale mandatory metadata blocks trading; continuous research symbols never route orders directly. |
| Minimum acceptance scenario | Resolve two contract expiries, DST and holiday sessions without ambiguous tradable identifiers. |


### Domain B. Technical analysis

#### C05 — Indicator Engine

**Classification:** Replaceable indicator plugins.

**Responsibility:** Compute incremental EMA, ATR, RSI, VWAP and other numeric features; expose TA4J through internal adapters.

| Contract | Specification |
|---|---|
| Inputs | SeriesSnapshot, IndicatorDescriptor, Parameters |
| Outputs | IndicatorSnapshot including validity/warmup and lineage |
| Dependencies | C03, C04, C24 |
| Invariants / failure policy | Cache only by provider/series revision, configuration, plugin version, scope and watermark; never share incompatible state. |
| Minimum acceptance scenario | Batch/incremental parity, warm-up enforcement and distinct anchored VWAP instances. |

#### C06 — Market Structure Engine

**Classification:** Replaceable detector plugins.

**Responsibility:** Provide Fractal Model, CISD, Protected Swing, liquidity sweep, FVG, POI, Fresh Structure and objective lifecycle evidence.

| Contract | Specification |
|---|---|
| Inputs | Closed bars, IndicatorSnapshot, StructureState |
| Outputs | MarketEvidence, EvidenceInvalidated, DetectorCheckpoint |
| Dependencies | C03-C05, C24 |
| Invariants / failure policy | Confirmed pivots become available only after required confirmation; evidence expires or invalidates explicitly. |
| Minimum acceptance scenario | Future-bar mutation leaves previously emitted evidence unchanged; test invalidation and restore. |

#### C07 — Pattern Recognition Engine

**Classification:** Replaceable pattern plugins.

**Responsibility:** Recognize engulfing, outside bar, directional candle, wick rectangle, range, Fibonacci and related patterns.

| Contract | Specification |
|---|---|
| Inputs | SeriesSnapshot, optional structure evidence, PatternParameters |
| Outputs | PatternEvidence with direction, levels, validity and availability |
| Dependencies | C03-C06, C24 |
| Invariants / failure policy | Do not reinterpret native rule semantics or publish signals with incomplete mandatory evidence. |
| Minimum acceptance scenario | Bullish/bearish fixtures, boundary cases, missing evidence and causal replay. |

#### C08 — Market Context Engine

**Classification:** Replaceable context plugins; calendar core remains mandatory.

**Responsibility:** Publish SMT/PSP, market regime, session/timeframe profiles, strength/weakness and optional AI context.

| Contract | Specification |
|---|---|
| Inputs | Synchronized series/evidence, CalendarSnapshot, optional IntelligenceEvidence |
| Outputs | MarketContextSnapshot; typed unavailable status |
| Dependencies | C03-C07, C19-C20 via read-only evidence ports, C24 |
| Invariants / failure policy | Cross-market watermark and max skew explicit; unavailable required data never passes a gate; context is not permission. |
| Minimum acceptance scenario | Delayed correlated instrument and stale model fixtures yield deterministic unavailable or configured fallback. |


### Domain C. Strategy runtime

#### C09 — Strategy Registry

**Classification:** Mandatory registry; replaceable strategy profiles.

**Responsibility:** Manage logical strategy identity, versions, profile configuration, mode and activation revision.

| Contract | Specification |
|---|---|
| Inputs | PluginDescriptor, StrategyProfile, ActivationRequest |
| Outputs | ValidatedStrategyProfile, ProfileState |
| Dependencies | C23-C24, C21 |
| Invariants / failure policy | Separate installed plugin artifacts from configured instances; default inactive; freeze research run manifests. |
| Minimum acceptance scenario | Register two versions and multiple independent configurations without state collisions. |

#### C10 — Strategy Evaluation Engine

**Classification:** Mandatory host; replaceable strategy and entry/exit policy plugins.

**Responsibility:** Evaluate native strategy rules with immutable evidence; maintain versioned state; emit trade or management intentions and explanations.

| Contract | Specification |
|---|---|
| Inputs | StrategyContext, DomainEvent, StrategyCheckpoint |
| Outputs | StrategyDecision, TradeIntent, PositionManagementIntent, new checkpoint |
| Dependencies | C05-C09 via contracts, C24, C21 |
| Invariants / failure policy | No broker handle, order ID allocation or risk mutation; only committed execution feedback affects fill-based state. |
| Minimum acceptance scenario | Native parity fixtures; isolated strategy failures; replay equality; reject stale activation epoch. |

#### C11 — Strategy Orchestrator

**Classification:** Mandatory eligibility path; replaceable arbitration policies.

**Responsibility:** Resolve candidate batches, deduplicate, handle conflicting intentions, optional hierarchy and regime routing.

| Contract | Specification |
|---|---|
| Inputs | Native TradeIntent, ContextSnapshot, PortfolioView, PolicyVersion |
| Outputs | EligibleIntent or RejectionDecision |
| Dependencies | C08-C10, C12 read-only, C21 |
| Invariants / failure policy | Preserve native stops/targets; baseline reject opposing same-contract batch and one same-direction candidate; no risk mutation. |
| Minimum acceptance scenario | Stable same-watermark ordering; no duplicate candidate; opposing signals rejected; shadow produces no orders. |


### Domain D. Portfolio and execution

#### C12 — Portfolio Engine

**Classification:** Mandatory core.

**Responsibility:** Own internal execution-derived positions, P&L, exposure, strategy attribution and broker discrepancy status.

| Contract | Specification |
|---|---|
| Inputs | CommittedFill, AccountSnapshot, MarkPrice, ReconciliationEvent |
| Outputs | PortfolioSnapshot, ExposureChanged |
| Dependencies | C04, C21; execution-event contracts |
| Invariants / failure policy | Never infer fills from signals; reconcile with external broker; isolate run/account books; explicit netting policy. |
| Minimum acceptance scenario | Duplicate fills, partial fills, fees and broker discrepancies preserve ledger invariants. |

#### C13 — Risk Management Engine

**Classification:** Mandatory enforcement; configurable sizing and risk policies.

**Responsibility:** Validate native constraints, available capital, margin, exposure, loss/drawdown and cost assumptions; atomically reserve risk.

| Contract | Specification |
|---|---|
| Inputs | EligibleIntent, PortfolioSnapshot, RiskPolicy, DataHealth |
| Outputs | RiskDecision, RiskReservation, ApprovedOrderRequest |
| Dependencies | C04, C12, C21 |
| Invariants / failure policy | Serialize or transactionally lock by account/risk group; reserve pending orders; reject stale/unreconciled inputs; gap losses can exceed planned risk. |
| Minimum acceptance scenario | Concurrent requests cannot over-allocate; kill switch blocks entries; partial fills transfer reservation to exposure without double counting. |

#### C14 — Order Management System

**Classification:** Mandatory core.

**Responsibility:** Own authoritative internal order state, durable command outbox, idempotency, protective orders, cancel/replace, execution dedup and reconciliation.

| Contract | Specification |
|---|---|
| Inputs | ApprovedOrderRequest, ManagementIntent, ExecutionReport, ControlCommand |
| Outputs | OrderCommand, OrderEvent, CommittedFill, ReconciliationEvent |
| Dependencies | C13 authorization contract, C15 gateway port, C21 |
| Invariants / failure policy | Persist before side effects; ambiguous submission requires reconciliation, not blind retry; retain protection until confirmed flat; exit path survives plugin failure. |
| Minimum acceptance scenario | Crash around submit, cancel-fill race, duplicate callback, partial fill and reconnect; no duplicate economic order. |

#### C15 — Execution Gateway

**Classification:** Mandatory capability; replaceable broker/simulator adapters.

**Responsibility:** Translate authorized order commands into venue-specific calls and normalize asynchronous reports; query open orders, executions and positions.

| Contract | Specification |
|---|---|
| Inputs | OrderCommand, ReconciliationRequest |
| Outputs | ExecutionReport, BrokerSnapshot, ConnectivityStatus |
| Dependencies | C04, C21; external broker or simulator |
| Invariants / failure policy | Only OMS may issue commands; reject unsupported order types; no automatic broker failover with unresolved exposure. |
| Minimum acceptance scenario | Contract tests for submission, rejection, reconnect, stable IDs, partial fills and cancellation. |


### Domain E. Quantitative research

#### C16 — Historical Replay Engine

**Classification:** Replaceable dataset source; mandatory replay semantics.

**Responsibility:** Drive the common event scheduler with virtual time, ordered event streams and versioned point-in-time datasets.

| Contract | Specification |
|---|---|
| Inputs | RunManifest, DatasetVersion, ReplayRange |
| Outputs | Ordered MarketEvent stream, ReplayCheckpoint |
| Dependencies | C01-C04 contracts, C21 |
| Invariants / failure policy | No wall-clock logic in strategy evaluation; record lateness and deterministic tie-break ordering; immutable data revisions. |
| Minimum acceptance scenario | Two runs reproduce canonical decisions and simulated fills; resume at checkpoint equals uninterrupted replay. |

#### C17 — Backtesting Engine

**Classification:** Research runtime; replaceable execution model policies.

**Responsibility:** Compose isolated trading core, virtual clock and C15 simulator; model order arrival, price/volume constraints, spread, fees, slippage, latency and ambiguity.

| Contract | Specification |
|---|---|
| Inputs | RunManifest, ReplayEvents, CostModel, FillModel |
| Outputs | Simulated execution events, TradeLedger, BacktestResult |
| Dependencies | C09-C16, C21 |
| Invariants / failure policy | Orders cannot fill before availability/arrival; resting limits require eligible subsequent events; OHLC ambiguity conservatively resolved; no real broker credentials. |
| Minimum acceptance scenario | Next-executable-event market fills, resting-stop gaps, simultaneous stop/target ambiguity, fees and reproducible partial fills. |

#### C18 — Optimization & Evaluation Engine

**Classification:** Replaceable search and metric policies.

**Responsibility:** Run parameter sweeps, walk-forward and untouched holdout tests, ablation, robustness and portfolio experiments.

| Contract | Specification |
|---|---|
| Inputs | ExperimentPlan, ParameterSpace, RunManifest, BacktestResult |
| Outputs | ExperimentResult, Metrics, PromotionCandidate |
| Dependencies | C16-C17, C21 |
| Invariants / failure policy | Track trial count and selection bias; never tune using holdout; research candidates do not auto-enable live trading. |
| Minimum acceptance scenario | Leakage checks, stable seeds, cost stress, strategy-alone versus combination comparisons and report lineage. |


### Domain F. Intelligence

#### C19 — AI Market Intelligence

**Classification:** Optional replaceable intelligence plugins.

**Responsibility:** Ingest news, deduplicate, classify sentiment via FinBERT or alternatives; adapt existing swing bot evidence; optional LLM explanations outside critical path.

| Contract | Specification |
|---|---|
| Inputs | NewsEvent, InstrumentMap, ModelRequest, MarketContext input contract |
| Outputs | IntelligenceEvidence with model, source, availableAt, expiry and uncertainty |
| Dependencies | C21, C24; model-serving port C20 |
| Invariants / failure policy | OFF/SHADOW first; timeouts explicit; no same-timestamp retrospective sentiment; no broker access. |
| Minimum acceptance scenario | Compare sentiment OFF and SHADOW/FILTER on identical causal replay; verify missing news/model behavior. |

#### C20 — ML Model Engine

**Classification:** Optional replaceable training/inference plugins.

**Responsibility:** Build point-in-time features, train and validate models, maintain registry and serve versioned inference.

| Contract | Specification |
|---|---|
| Inputs | FeatureDefinition, TrainingDataset, ModelArtifact, InferenceRequest |
| Outputs | FeatureSnapshot, ModelVersion, PredictionEvidence, EvaluationReport |
| Dependencies | C03-C07 read-only, C21, C24 |
| Invariants / failure policy | Pin model artifact and feature schema; training isolated; no automatic live promotion; record model output for exact replay when inference is nondeterministic. |
| Minimum acceptance scenario | Train/test split with no leakage; model rollback; stale/incompatible feature handling; baseline comparison. |


### Domain G. Operations

#### C21 — Persistence & Audit Engine

**Classification:** Mandatory capability; replaceable storage adapters.

**Responsibility:** Own repositories, event journal, outbox, checkpoints, research manifests, migrations and recovery evidence.

| Contract | Specification |
|---|---|
| Inputs | DomainEvent, TransactionalWrite, Checkpoint, DatasetArtifact |
| Outputs | CommittedEvent, DurableCheckpoint, AuditQueryResult |
| Dependencies | Kernel; PostgreSQL/TimescaleDB and object store adapters |
| Invariants / failure policy | Append-only decision/execution audit; transactional consistency; bounded retention by data class; caches not authoritative; restore verified. |
| Minimum acceptance scenario | Fault-injection across commits and outbox; backup/restore; event replay reconciles orders and risk. |

#### C22 — Trading Control Plane

**Classification:** Mandatory operational controls; replaceable UI.

**Responsibility:** Expose authenticated APIs, observability, configuration approvals, activation, pause, drain, kill switch, reconciliation and research control.

| Contract | Specification |
|---|---|
| Inputs | OperatorCommand, Query, HealthEvent |
| Outputs | AuditedControlEvent, ReadModel, Alert |
| Dependencies | C09, C12-C15, C18, C21, C23-C24 via application ports |
| Invariants / failure policy | No direct broker command path; RBAC and audit; separate paper/live credentials; kill switch policy must distinguish entry block, cancel and controlled flatten. |
| Minimum acceptance scenario | Unauthorized command rejected; kill switch effective; config revision traceable; dashboards cannot mutate ledgers. |


### Domain H. Plugin platform

#### C23 — Plugin Management Engine

**Classification:** Mandatory host; optional external JAR loader.

**Responsibility:** Discover, verify, load, initialize, activate, pause, drain, stop, upgrade and remove trusted plugin packages.

| Contract | Specification |
|---|---|
| Inputs | SignedOrAllowlistedArtifact, PluginDescriptor, LifecycleCommand |
| Outputs | PluginState, ActivationEpoch, PluginLifecycleEvent |
| Dependencies | C24, C21; lifecycle ports for affected capabilities |
| Invariants / failure policy | Quarantine incompatible packages; transactional activation plan; no unload until dependencies, callbacks, unresolved orders and state ownership resolved. Classloader is not sandbox. |
| Minimum acceptance scenario | Reject incompatible API, duplicate IDs and unsigned/unapproved packages; drain and rollback upgrade with outstanding fills. |

#### C24 — Component Dependency Registry

**Classification:** Mandatory core.

**Responsibility:** Resolve versioned capabilities and dependency graph; bind required/optional providers; track shared instances, scopes and references.

| Contract | Specification |
|---|---|
| Inputs | ComponentDescriptor, Requirement, ProfileConfiguration |
| Outputs | ResolvedGraph, CapabilityBinding, DependencyDiagnostic |
| Dependencies | C21; kernel; no direct runtime dependency on consumers |
| Invariants / failure policy | Reject cycles, incompatible versions, missing required capabilities and ambiguous bindings; disable only when no active required consumers remain. |
| Minimum acceptance scenario | Cycle and diamond graph tests; shared-instance ref counting; required dependency disable rejected; optional fallback explicitly audited. |

## 4. Plugin architecture and contracts

Strategy, analysis, intelligence, market-data, execution and research-policy plugins implement typed SPIs. Mandatory core services are not arbitrary plugins. Use a Spring-managed registration adapter first; evaluate ServiceLoader or PF4J for external trusted JARs only after compatibility and lifecycle testing. The platform API must be stable independently of loader choice. Untrusted or resource-intensive code runs in isolated processes with restricted capabilities, network and credentials. In-process Java plugins must be trusted; capability APIs alone cannot enforce a security sandbox.

A descriptor includes plugin ID/version, API compatibility range, artifact digest, capability ID and semantic version, provided/required/optional dependencies, scopes, supported run modes, parameter schema, state schema, resource limits, warm-up requirements and provenance. Resolve capability implementations explicitly; fail on ambiguity or cycle. `REQUIRED` cannot be removed while a dependent is active; `OPTIONAL` must declare missing-data behavior. Configuration enablement cannot override native mandatory evidence.

Illustrative SPI (not a compiled implementation):

```java
public interface StrategyPlugin {
    PluginDescriptor descriptor();
    StrategyInstance create(StrategyProfile profile, StrategyServices services);
}
public interface StrategyInstance {
    StrategyTransition onEvent(StrategyState state, StrategyEvent event,
                               StrategyContext context);
}
public interface AnalysisPlugin<I, O> {
    PluginDescriptor descriptor();
    ComponentInstance<I, O> create(ComponentConfiguration configuration);
}
public interface ComponentInstance<I, O> {
    ComponentTransition<O> evaluate(ComponentState state, I input);
}
```

State transitions carry next state, decisions and immutable evidence; the host commits and dispatches them. Stateful plugins cannot mutate external account state. SPI exposes read-only market evidence, clock and permitted logs only. No Spring, TA4J or broker classes in public plugin API. Native adapters translate old contracts without changing rule semantics. Persist plugin version and digest, config revision, state schema and activation epoch; pin them during research runs.

```mermaid
stateDiagram-v2
    [*] --> DISCOVERED
    DISCOVERED --> VALIDATED
    VALIDATED --> LOADED
    LOADED --> WARMING
    WARMING --> READY
    READY --> ACTIVE
    ACTIVE --> PAUSED
    PAUSED --> ACTIVE
    ACTIVE --> DRAINING
    PAUSED --> DRAINING
    DRAINING --> STOPPED
    STOPPED --> UNLOADED
    UNLOADED --> [*]
    VALIDATED --> FAILED
    WARMING --> FAILED
    ACTIVE --> FAILED
    FAILED --> DRAINING
```

Pause blocks new entries but continues execution callbacks and position management. Draining blocks new entries, cancels eligible pending entries and preserves protective orders; wait for confirmed flat/no unresolved orders or explicitly transfer management to approved core policy with state lineage and reconciliation. Failed plugin cannot leave positions unmanaged. Late callbacks from old activation epochs are journaled and reconciled, not discarded. Actual classloader reclamation is best effort: release scheduled tasks, references and caches; restart may be required. Upgrade requires quiescence, dependency validation, state migration test and rollback; do not roll back external fills. Live plugin activation is staged, audited and operator-approved. External installation and hot unloading are target capabilities, not initial release requirements.

## 5. Strategy and analysis ecosystem

| Family | Native profiles | Principal evidence |
|---|---|---|
| TTFM | 2026, 2027 v0.7, Scalping (orchestrator references v0.3), Weekly Expansion, Asia Session | Fractal Model, Protected Swing, CISD, POI, timeframe/session, SMT optional where native rules permit |
| JadeCap | Outside Bar | Outside Bar, POI, native EQ/FVG entry |
| Jdub | EMA/VWAP | EMA/VWAP momentum, price context |
| Mulham | Gold VWAP, Gold Engulfing, Range Scalping, Directional Candle | Session VWAP deviations, Wick Rectangle, Engulfing, Range, Directional Candle, Fibonacci, Fresh Structure |

The 11 profiles are the inventory in Strategy Orchestrator v0.1, not a guarantee that every profile is implemented or validated. Shared analysis inventory includes Protected Swing, SMT, PSP, Positional Entry (entry policy), POI, Session VWAP Deviation, Wick Rectangle, High Probability Range, Weakness/Strength, Price Position, Directional Candle, Fibonacci Retracement, Fresh Structure, Engulfing, Outside Bar, Trading Session, Timeframe Profile, EMA/VWAP Momentum and Market Regime. Fractal Model v0.6 remains a reusable detector, not a competing strategy.

Composition modes: INDEPENDENT first; HIERARCHICAL uses explicit parent context with causal versioning, not parent order permission; REGIME_ROUTED and ENSEMBLE are research hypotheses. Never impose trend gates on mean-reversion strategies without ablation. Opposing same-contract intents reject by baseline; same-side intents select at most one using frozen priority and stable ID tie-break; ranking is not expected profitability. Portfolio risk remains final authority.

## 6. Event and data contracts

Canonical contracts: InstrumentId (venue, product, expiry, currency), MarketEvent, CandleBar, SeriesSnapshot, MarketEvidence, StrategyContext, StrategyDecision, TradeIntent, PositionManagementIntent, EligibleIntent, RiskReservation, ApprovedOrderRequest, OrderCommand, ExecutionReport, CommittedFill, PortfolioSnapshot, PluginDescriptor, RunManifest, EventJournal, TradingClock.

Every event carries stable ID, source and source sequence, event time, received time, available time, schema revision, correlation/causation IDs and partition sequence. Decisions carry profile/artifact/configuration/activation IDs, evidence lineage, decision watermark and rejection reason. Use UTC instants internally and versioned exchange-local calendar rules for bars. Define event availability as when complete information can first be used; replay must reproduce it rather than infer future availability. Historical corrected data is a new dataset revision. For cross-market evidence require explicit watermark, skew and stale policy. Snapshot batches finalize eligible events in stable sequence; partition market analysis by instrument/series, synchronize cross-market evidence, serialize risk and OMS state per account with transactional guarantees. Avoid unbounded queues and never drop execution reports; shed nonessential metrics or throttle research instead.

Prices and costs use BigDecimal/explicit precision and instrument tick policies; quantities respect venue increments. TA4J adapters use compatible decimal representation. Stable tie breaks, fixed precision, pinned models and recorded nondeterministic inputs ensure canonical replay; processing latency diagnostics are excluded from equality hashes. Data ownership: C04 instrument metadata, C03 bars, C06/C07 evidence, C10 strategy state, C12 portfolio ledger, C13 reservations, C14 orders, C20 model artifacts, C23 lifecycle; C21 persists on their behalf. No cross-module writes outside owner ports.

## 7. Configuration, risk and execution

Illustrative configuration (not a live activation or exact existing YAML schema):

```yaml
trading:
  runtime:
    mode: BACKTEST
    live-routing-enabled: false
  plugins:
    loader: SPRING_REGISTRY
    external-loading-enabled: false
    require-approved-artifact: true
  strategies:
    ttfm-2027:
      plugin: ttfm
      profile-version: '0.7'
      enabled: false
      bindings:
        fractal-model: {provider: fractal, required: true}
        protected-swing: {provider: protected-swing, required: true}
        smt-divergence: {provider: smt, required: false, mode: CONTEXT_ONLY}
  orchestration:
    mode: INDEPENDENT
    conflict-policy: REJECT_OPPOSING
    same-direction-policy: ONE_PER_CONTRACT
    decision-mode: SHADOW
  intelligence:
    mode: OFF
  risk:
    require-reservation: true
    unknown-broker-state: BLOCK_NEW
    allow-pyramiding: false
```

Configuration is typed, immutable per activation epoch/run, validated for cross-field contradictions, versioned and hashed. No implicit live fallback. Risk limits must be explicitly approved per account; no default live risk budget. Planned risk per contract = absolute(entry-stop) times point value plus estimated non-double-counted round-trip costs. Quantity is floor(remaining approved risk / planned risk per contract), capped by margin, liquidity, portfolio/group limits and pending exposure. Zero quantity rejects. Gap/slippage may exceed planned loss. Core management handles order expiry, pending cancel, partials, protective coverage, reconciliation and authorized reduction/exit even if plugin absent. Risk reduction must not be blocked by an entry halt; controlled flatten requires an explicit policy and connectivity. Risk reservations and durable order commands must commit atomically or through a tested saga that never leaks/doubles exposure. Broker external side effects are not exactly-once transactions; use durable correlation, deduplication and reconciliation before retrying uncertain commands.

## 8. Research and AI integration

Research uses isolated accounts/namespaces, a virtual clock and simulator behind C15, never live credentials. Prefer tick/quote data where execution fidelity requires it; 1m bars are initial signal feed, not sufficient to infer intrabar sequencing or true order queue. A resting order must exist before a later eligible touch/trade-through; use conservative OHLC ambiguity rule and disclose fill limitations. Cost models capture spread, fees, slippage, latency, gaps and liquidity; avoid double count. Version dataset, code, artifact hashes, calendar, cost model, model features, seed and parameters. Compare all strategies independently, combinations, ablations, walk-forward, holdout, cost stress, parameter sensitivity and drawdown. Metrics include net expectancy R, net P&L, profit factor, drawdown, trade count, MAE/MFE, turnover, exposure and execution costs. Use appropriate return series for Sharpe/Sortino; report trial count and uncertainty.

AI runs OFF first, then SHADOW, with FILTER/ROUTING/SCORING only in controlled experiments. Existing swing bot is notification/signal-only, has incomplete Laya integration and restart window/cursor gaps per ARCHITECTURE(1).md; integrate via evidence adapter after causal replay and state restore tests. FinBERT and alternative sentiment models are independently replaceable. News records include publication, received and available timestamps, source, revision, dedup hash and mapping; model outputs include model digest, feature/schema versions, uncertainty and expiry. LLM explanations are asynchronous to trading decisions; no autonomous order tools. Separate training/inference from core resource budgets. OFF must remain a complete trading path; mandatory configured AI evidence unavailable blocks dependent strategies, not protective exits.

## 9. Module structure and deployment

```text
melg-trading-platform/
  pom.xml / trading-bom/
  trading-kernel/                  # pure domain, contracts, clock, events
  trading-plugin-api/              # stable public SPI, no broker classes
  trading-plugin-runtime/          # C23-C24
  trading-market-data/             # C01-C04
  trading-analysis/                # C05-C08 host
  trading-strategies/              # C09-C11 host
  trading-portfolio/               # C12-C13
  trading-execution/               # C14-C15 host
  trading-research/                # C16-C18
  trading-intelligence/            # C19-C20 host
  trading-persistence/             # C21 adapters
  trading-control/                 # C22 API/observability
  trading-plugins/
    strategy-ttfm/ strategy-jadecap/ strategy-jdub/ strategy-mulham/
    analysis-fractal/ analysis-protected-swing/ analysis-smt/ ...
    data-ibkr/ execution-ibkr/ execution-simulator/
    intelligence-finbert/ intelligence-laya/ ...
  trading-apps/                    # live, paper, research, ingestion, API
  trading-test-support/
  trading-ui/
  openspec/ architecture/ deployment/ CLAUDE.md
```

Dependencies point toward stable domain and SPI. Plugin implementations depend on SPI, never on OMS internals or consumer implementation modules. Application composition roots wire ports. ArchUnit and Maven Enforcer verify dependency direction and version rules. Introduce modules as needed; this is target topology, not mandatory initial module count.

Start local Docker Compose: trading core JVM with in-process event scheduler, separate research JVM and optional ingestion/AI workers; PostgreSQL + TimescaleDB authoritative persistence; optional Caffeine/Valkey cache; optional MinIO-compatible object storage/Parquet for research; Micrometer, Prometheus, Grafana, OpenTelemetry, optional Loki. UI candidate React/TypeScript, authenticated REST and WebSocket/SSE read models. Broker session adapter deployment depends on IBKR constraints. Keep live/paper/research secrets and DB namespaces separate; one active writer per trading account enforced by lease/fencing or equivalent, not just process convention. Research and model training cannot starve core; configure resource caps. No Kafka/Kubernetes requirement initially. Remote access, secrets and live endpoints require dedicated security review.

## 10. EARS architecture requirements and acceptance

| ID | Requirement | Minimum verification |
|---|---|---|
| ARC-001 | The platform shall register new strategy implementations through the stable SPI without editing trading core source. | Fixture plugin registers and generates shadow decision. |
| ARC-002 | When a plugin is registered, the platform shall validate artifact approval, API compatibility, configuration and dependency graph before activation. | Reject bad digest, version, missing capability and cycle. |
| ARC-003 | When a strategy is disabled, the platform shall reject new entry intentions from its prior activation epoch and continue management of existing exposure. | Disable with pending and partially filled orders. |
| ARC-004 | While unresolved orders, positions or required dependent references exist, the platform shall prevent unsafe removal of the associated implementation. | Attempt removal; deny or verified handoff. |
| ARC-005 | If a mandatory input is missing, stale or invalid, the platform shall block dependent new exposure and record a reason. | Inject missing data or plugin. |
| ARC-006 | The platform shall not accept broker commands from strategy, detector or intelligence plugins. | ArchUnit and API authorization negative tests. |
| ARC-007 | When multiple eligible intentions compete for capital, the platform shall reserve risk atomically. | Concurrent reservation stress test. |
| ARC-008 | When a submission result is uncertain, the OMS shall reconcile before retrying an economically equivalent order. | Crash after broker accepts before local acknowledgement. |
| ARC-009 | When a run is replayed with the same manifest and canonical inputs, the platform shall reproduce canonical decisions and simulated execution results. | Compare hashes and checkpoint/resume. |
| ARC-010 | The platform shall consume only evidence available at or before the evaluation watermark. | Future mutation and delayed correlated feed tests. |
| ARC-011 | While live routing is not explicitly approved, the platform shall reject real broker order commands. | Backtest/paper command injection negative test. |
| ARC-012 | When AI is disabled, the platform shall operate eligible non-AI strategy profiles without intelligence dependencies. | OFF vs absent worker parity. |
| ARC-013 | When a plugin upgrade is requested, the platform shall validate state migration and rollback before activating a new epoch. | Incompatible checkpoint and failed migration tests. |
| ARC-014 | When the platform restarts, it shall restore durable checkpoints and reconcile broker orders, positions and risk before new exposure. | Restart with partial fill and unknown orders. |
| ARC-015 | The platform shall retain traceability from authorized order through intent, evidence, configuration and artifact versions. | Audit query for every test order. |
| ARC-016 | If the operator blocks new entries, the platform shall continue authorized risk-reducing management and protective orders. | Kill switch with open position. |
| ARC-017 | While a research run is active, the platform shall keep the resolved plugin graph and run manifest immutable. | Attempt config/hot-upgrade during run. |
| ARC-018 | When optional evidence is unavailable, the platform shall apply only the explicitly configured and audited fallback. | Missing SMT or FinBERT fixture. |
| ARC-019 | The platform shall isolate execution environments and prevent concurrent unauthorized writers to a live account. | Wrong account credentials, stale lease and competing instance tests. |
| ARC-020 | The platform shall preserve native strategy rules through adapter parity before replacing a legacy path. | Compare decision lineage and results on frozen fixtures. |

Proposed quality gates: JUnit 5/Mockito, Testcontainers, ArchUnit, JaCoCo, Maven Enforcer and CI; 85% overall coverage target subject to approval, plus all critical safety scenarios regardless of coverage. Latency targets from prior proposal (incremental analysis p99 <10ms, batch strategy p99 <50ms) are benchmark hypotheses, not guarantees. Measure feed age, queue depth, evaluation latency, broker time, stale inputs, rejection reasons, protection coverage and reconciliation. Bound metric cardinality; full identities in structured journal only. Define RPO/RTO, retention, access and restoration targets after workload and account requirements are confirmed.

## 11. Implementation milestones and specification plan

| Milestone | Scope | Gate |
|---|---|---|
| M0 | Foundation and ADRs | Build and CI, no Java strategy required |
| M1 | Kernel, event contracts, plugin SPI, C23-C24 minimal runtime | Register/disable fixture; graph and epoch tests |
| M2 | C01-C02 ingestion/quality and C21 persistence | Validated immutable dataset, recovery fixture |
| M3 | C03-C04 calendar and bars | Session/DST/rollover fixtures |
| M4 | C05 indicators | Incremental parity |
| M5 | C06-C08 analysis plugins | Causal detector fixtures |
| M6 | TTFM profiles in C09-C10 | Native parity, shadow intents |
| M7 | JadeCap, Jdub, Mulham profiles | Native parity, isolated state |
| M8 | C11 orchestration | Conflict, dedup and shadow parity |
| M9 | C12-C13 portfolio/risk | Concurrent atomic risk tests |
| M10 | C14-C15 OMS and simulator | Idempotency, partial-fill and protection tests |
| M11 | C16-C17 replay/backtesting | End-to-end canonical replay |
| M12 | C18 optimization and evaluation | Walk-forward, cost stress, holdout |
| M13 | IBKR adapter and paper integration | Reconciliation and paper tests |
| M14 | C19 news and FinBERT | OFF/SHADOW baseline |
| M15 | C20 feature/model registry | Leakage and rollback tests |
| M16 | C22 dashboard/control plane | RBAC and control command tests |
| M17 | External trusted plugin loader, recovery, security and resilience hardening | Upgrade/drain/restart and failure drills |
| M18 | Controlled live readiness | Separate approval, frozen research, paper and operational evidence |

Replay fixtures, persistence, security, audit and observability begin in M1 rather than being deferred to final milestones. External JAR loading is not necessary for M1; runtime enable/disable of registered plugins is. Implement only enough modules for the current milestone. Maintain RTM from architecture IDs to EARS requirements, tests, ADRs and OpenSpec changes. Each high-level spec should follow a 13-section template: purpose/scope; architecture/context; configuration; definitions/contracts; functional rules; lifecycle; Java/module design; dependencies/integration; decisions/open items; tests/acceptance; NFR/security/operations; non-goals; sources/limitations.

## 12. Decisions and unresolved issues

Proposed ADRs: modular monolith + isolated workloads; Java 25 baseline; stable typed SPI; loader-agnostic registry; capability dependency graph; causal event/clock; authoritative PostgreSQL; shared production/research core; risk and OMS authority; explicit plugin lifecycle/epoch; durable outbox/reconciliation; AI optional; immutable manifests; security and environment separation. Detailed ADRs not created here.

Validate historical provider licenses and volume units, exchange calendar and contract rollover, market data and broker API constraints, broker order protection capabilities, actual TA4J and external loader compatibility, data retention and cost, live account limits, acceptable recovery objectives, per-strategy native latest versions, independent quantitative edge, and state migration semantics. No compilation, benchmark, broker connection, backtest, full repository audit or live activation performed. The master specification is a proposal; it does not change existing files. Source snippets were inspected, not all full component contracts.

## 13. Source references and limitations

- `Ttfm2027Strategy-SpecificationV0.7.md`: consolidated native TTFM 2027 strategy; shared Fractal Model, Protected Swing/SMT, MNQ/MGC, 1m base feed and external risk/broker routing.
- `StrategyOrchestrator-Specification.md` v0.1: eleven native profiles, independent intent adapters, downstream dependency direction, conflict policies, shadow/research defaults.
- `ARCHITECTURE(1).md`: existing swing bot signal/notification scope, Laya wiring gaps, restart persistence limitations.
- Previous platform architecture v0.1 and plugin extension discussion: 22 original components plus C23-C24, Java 25/Spring Boot 4.x, candidate storage and deployment topology.
- Existing strategy and component specifications remain authoritative for their own rules; plugin abstractions are engineering proposals, not source-video claims. Exact third-party library versions and provider terms are pending validation.
