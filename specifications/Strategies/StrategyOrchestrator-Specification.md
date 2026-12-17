# Strategy Orchestrator — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Default:** disabled | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, BigDecimal, TTFM 2027 v0.7, IBKR adapter.  
**Notation:** S = source concept as reported in existing analysis; I = inherited specification contract; E = proposed engineering formalization; P = optional research variant. MUST denotes software acceptance requirements, not proven trading edge.

## 1. Purpose and scope

Proposed coordination layer for eleven independent strategy profiles. It collects immutable native intents, enforces causal eligibility, resolves conflicts, delegates risk reservations and execution and reconciles broker events. It creates no new trading signals or stop levels.

Existing strategy and component specifications MUST remain unchanged. This independent document is additive; legacy paths are authoritative until adapter parity is demonstrated. No live enablement.

## 2. Model overview

Session/Timeframe → detectors → strategies → neutral intent adapters → StrategyOrchestrator → existing PortfolioRisk → execution adapter. Optional MarketRegime feeds orchestrator only; strategy never calls orchestrator. Broker events enter journal/reconciliation, not detector dependencies.

```text
long A + long B → one candidate → atomic reserve → execution
long A + short B → reject opposing batch (baseline)
existing exposure + new intent → risk/conflict gate → reject or approved policy
No direct order from any pattern detector.
```

Synthetic diagrams illustrate rules, not original chart frames.

```mermaid
flowchart TD
 A[Versioned calendar and market data] --> B[TradingSession]
 B --> C[TimeframeProfile]
 C --> D[Pure candle and structure detectors]
 C --> E[EMA and shared VWAP]
 B --> E
 D --> F[Existing strategy adapters]
 E --> F
 C --> G[MarketRegime]
 D --> G
 F --> H[StrategyOrchestrator]
 G --> H
 H --> I[Existing portfolio risk]
 I --> J[Execution and reconciliation]
```
Dependency direction is downstream only. Existing ProtectedSwing, POI, SMT, PSP, PositionalEntry, Range, WeaknessStrength, PricePosition, DirectionalCandle, Fibonacci and WickRectangle contracts stay authoritative. No detector invokes a strategy, portfolio, router or broker. A strategy may combine evidence via ports; do not introduce a reverse dependency or infer one component's evidence from another without matching semantics.

## 3. Configuration

```yaml
trading:
  components:
    strategy-orchestrator:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      decision-mode: SHADOW
      routing-enabled: false
      conflict-policy: REJECT_OPPOSING
      same-direction-policy: ONE_PER_CONTRACT
      max-concurrent-intents-per-contract: 1
      allow-pyramiding: false
      require-risk-reservation: true
      unknown-broker-state: BLOCK_NEW
      priority:
        ttfm-2027: 10
        ttfm-2026: 20
        ttfm-scalping: 30
        ttfm-weekly-expansion: 40
        ttfm-asia-session: 50
        jadecap-outside-bar: 60
        jdub-ema-vwap: 70
        mulham-gold-vwap: 80
        mulham-gold-engulfing: 90
        mulham-range-scalping: 100
        mulham-directional-candle: 110
```

All additions are proposed except explicitly inherited defaults. Bind using validated Spring Boot configuration properties; reject missing required values, invalid enums, contradictory flags, negative tick/duration/count values, unsupported calendars/timeframes and decimal ratios outside their defined domain (do not parse monetary values as double). Component keys are separate from native strategy keys. Consumer activation must be explicit and versioned; enabling the component does not activate a strategy. Orchestrator decision-mode SHADOW is non-executing; component BACKTEST_ONLY limits environment, not decision mode. Avoid silent fallback.

## 4. Definitions and formal rules

Each intent has id, strategy/profile/config revision, contract, side s in {-1,+1}, availableAt, expiresAt, entry policy, proposed entry estimate/stop/target, evidence IDs. Eligible iff availableAt<=t<expiresAt, native gates and actual calendar satisfied, no stale evidence, contract consistent, risk approved. Sort candidates in batch of equal decision watermark by configured priority ascending then stable strategy ID and signal ID; reject opposing same-contract candidates by default before reservation, existing position/open orders count as exposure. Dedup identity includes strategy/profile/contract/setup ID/config version; cross-strategy correlation uses contract + direction + shared origin ID when available, otherwise conservative one-per-contract. Risk per contract=abs(E-S)*pointValue+estimated roundtrip costs; quantity=floor(remaining approved risk/riskPerContract), clamp by margin, max quantity, and group exposure limits; zero rejects. Net reward/risk=(abs(T-E)*PV-cost)/(riskPerContract), require native threshold. Long S<E<T; short T<E<S. Example two longs with identical gold contract, one reservation; simultaneous long/short both rejected under baseline. No arbitrary tie-break based on future return. Portfolio risk is authoritative (not duplicated by router).

Common causal convention: bar interval [start,end); end is event time, availableAt is when finalized evidence is received (including all dependencies); use only availableAt <= decisionTime and deterministic event sequence for ties. Validate H>=max(O,C), L<=min(O,C), H>=L, finite decimal values, nonnegative V, positive tick size, identity/contract consistency. Missing is not neutral or false evidence. Historical queries use versioned snapshots, not current mutable state. Prices/ticks use BigDecimal compareTo, not equals or double; exact additions/multiplications, DECIMAL128 for nonterminating division, explicit rounding at execution boundary. Time values use Instant, exchange zone calendar and monotonic sequence.

## 5. Stage requirements

1. Consume market watermark, finalize available bars; route native invalidation/expiry before evaluating new intents. Already working orders follow recorded executable event order.
2. Collect intents from all configured strategies at same causal watermark; normalize through per-strategy adapters without changing stops, target or expiry. If any required feed is absent, fail closed for affected intents.
3. In SHADOW log decisions only (no submission or reservation). In backtest active mode apply optional regime gates, dedup and conflict policy, then deterministic order.
4. Request atomic portfolio reservation and transactional outbox keyed by intent ID; validate current margin and risk at actual executable price, release rejected reservation. Submit once via client order ID; uncertain submit requires reconciliation rather than blind retry.
5. Reconcile partial fills, attach protection for filled quantity immediately, cancel remainder on expiry; cancellation pending not terminal. Late fill after cancel request protected or flattened according to risk protocol.
6. Persist ordered events, reservation and broker IDs; restart with broker position/order reconciliation before new entries. Release remaining reservation only after confirmed cancellation/flat. Kill switch blocks new orders, cancel working orders, existing exposure governed by authorized risk exit; never silently delete a position.

Persist evidence with contract, timeframe/profile, source IDs, configuration/data/calendar revisions, availableAt, sequence, reason codes and stable ID derived from canonical serialized identity. Distinguish observed event time from availability. When validation fails, produce a typed unavailable/rejected reason rather than pretending evidence exists. Fail closed for required inputs. Do not change existing order eligibility, stops, targets, or risk limits.

## 6. State machine

```mermaid
stateDiagram-v2
 RECEIVED --> REJECTED: eligibility or conflict
 RECEIVED --> RESERVED: risk approved
 RESERVED --> SUBMIT_PENDING: outbox committed
 SUBMIT_PENDING --> WORKING: acknowledgement
 SUBMIT_PENDING --> RECONCILE: unknown status
 WORKING --> PARTIAL: fill
 WORKING --> FILLED: full fill
 PARTIAL --> FILLED: remaining fill
 WORKING --> CANCEL_PENDING: expiry
 PARTIAL --> CANCEL_PENDING: expiry
 CANCEL_PENDING --> RECONCILE: late fill or unknown
 CANCEL_PENDING --> CANCELLED: confirmed no open remainder
 FILLED --> EXIT_PENDING: exit
 EXIT_PENDING --> CLOSED: confirmed flat
 RECONCILE --> WORKING: confirmed order
 RECONCILE --> FILLED: confirmed position
 RECONCILE --> CANCELLED: confirmed no exposure
```

State partition by contract, profile/anchor and applicable generation; append immutable transitions with monotonic sequence. Terminal evidence is retained for historical audit; processing the same event twice is idempotent. Recovery replays from a checkpoint; prefix invariance forbids retrospectively changing previously emitted decisions. For simultaneous expiry/invalidation and a new intent, invalidation wins; existing working executions follow recorded broker/market sequence.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Illustrative Java 21 contracts use existing shared Direction, Timeframe, MarketContext, Bar and BrokerEvent types; do not create duplicate domain classes. Split public types into files. No repository compilation performed.

```java
public record NormalizedIntent(String id, String strategyId, String contractId,
 Direction direction, Instant availableAt, Instant expiresAt, String entryPolicy,
 BigDecimal entryEstimate, BigDecimal stop, BigDecimal target,
 List<String> evidenceIds, String configVersion) {
 public NormalizedIntent { evidenceIds=List.copyOf(evidenceIds); }
}
public record ArbitrationDecision(String intentId, String outcome, String reason,
 Instant availableAt, Optional<String> reservationId) {}
public interface StrategyOrchestrator {
 List<ArbitrationDecision> onWatermark(Instant asOf, List<NormalizedIntent> intents);
 void onBrokerEvent(BrokerEvent event);
}
// Existing PortfolioRisk and ExecutionPort own actual reservation and order;
// use transactional journal/outbox adapter, not new broker engine.
```

Maven module: `trading-component-strategy-orchestrator` (or application coordination module for orchestrator); depend on existing domain SPI, never on strategy implementations. Keep pure domain logic independent of Spring. Adapter binds typed configuration via @ConfigurationProperties and validates via Jakarta Validation/custom cross-field validator; inject exchange calendar, clock/event journal and applicable upstream ports. Use immutable records and defensive copies. TA4J BarSeries backed by decimal Num factory pinned to project version; adapter reads exact decimal value without binary floating-point conversion and only up to latest available index. For non-indicator services TA4J is an input adapter only, not a second implementation. Use custom causal indicator/RULE where TA4J lacks required semantics. Existing execution simulator, not a generic TA4J backtest fill assumption, handles orders.

```java
// Shared decimal helper example; reuse project utility when present.
static BigDecimal ratio(BigDecimal n, BigDecimal d) {
 if (d.signum() <= 0) throw new IllegalArgumentException("nonpositive divisor");
 return n.divide(d, MathContext.DECIMAL128);
}
static BigDecimal floorTick(BigDecimal price, BigDecimal tick) {
 if (tick.signum() <= 0) throw new IllegalArgumentException("invalid tick");
 return price.divide(tick, 0, RoundingMode.FLOOR).multiply(tick);
}
```

Observability: bounded Micrometer tags for component/profile/reason, counters for accepted/rejected/duplicate, timers for evaluation, gauges for lag/unavailable/reconciliation. Do not tag instrument-specific IDs, prices or signal IDs at high cardinality; structured journal carries full lineage. Persist configuration hash, calendar revision, dataset ID, fee metadata, code commit and random seed for reproducibility. Use transactional write/outbox for side effects where relevant.

## 8. Relationship to TTFM and existing specifications

Adapter for every existing strategy; TTFM 2027 and 2026 separate profiles, no shared intent class replacement; preserve native risk gates and entry mechanics. Orchestrator consumes, does not call component internals. Optional regime only after standalone benchmarks.

| # | Existing strategy | Native context (non-exhaustive) | Integration contract |
|---:|---|---|---|
| 01 | TTFM 2026 | D1 and native nested fractal | Normalize native intent independently |
| 02 | TTFM 2027 v0.7 | D1 and native wick-confirmation hierarchy | Normalize v0.7 intent; no old precedence override |
| 03 | TTFM Scalping v0.3 | H1/M15/M1; 09:30–12:00 ET research window | Normalize v0.3 intent |
| 04 | TTFM Weekly Expansion | W1/D1 and native refinement | Respect multi-session carry |
| 05 | TTFM Asia Session | D1/H1 or H4/M15; 18:00–00:00 ET research window | Respect native overnight policy |
| 06 | JadeCap Outside Bar | H1/M5 baseline; native next-parent window | Respect resting EQ/FVG vs market policy |
| 07 | Jdub EMA VWAP | D1/M5/M1; cash anchor and OR | Respect native setup and cash cutoff |
| 08 | Mulham Gold VWAP | M15/M1; exchange VWAP anchor | Respect native rectangle entry |
| 09 | Mulham Gold Engulfing | H1/M5 baseline; native alternatives | Respect native BOS/POI/confirmation |
| 10 | Mulham Range Scalping | M15/M1; native range and rectangle rules | Respect range/rectangle intent alternatives |
| 11 | Mulham Directional Candle | D1/H1, H4/M15, H1/M5, M15/M1 | Respect Fibonacci/POI limit and freshness |

All optional features default off; profile-native rules and risk remain authoritative. TTFM 2027 v0.7 and Scalping v0.3 take precedence over their older drafts for their own strategy requirements. Fractal Model v0.6 remains a reusable detector. ProtectedSwing invalidation and POI lifecycle remain independent. SMT and PSP are evidence, not permission; missing correlated data never passes a required filter. PositionalEntry remains a separate entry policy. No circular dependencies: normalize at downstream adapters, not by adding references from upstream detectors to consumers.

## 9. Decisions and open items

- Priority ordering is a reproducibility proposal, not expected profitability rank. Atomic reservation and broker idempotency must be verified against implementation. Partial cancellation with existing filled quantity remains open position, not flat.
- Confirm repository package names and existing interfaces before implementation; these contracts are not a code migration.
- Validate actual exchange schedules, contract metadata, fee versions and market-data completeness per deployment. No hard-coded broker prices.
- Resolve conflicting native settings per profile rather than changing global defaults. Capture decision log and backwards-compatibility fixtures.
- Gate any live activation on separate user approval, broker reconciliation, paper testing and backtesting results; v0.1 is research only.

## 10. Test and validation plan

### 10.1 Unit and integration tests

- opposing conflict: assert exact result and reason code against synthetic fixture.
- same-direction dedup: assert exact result and reason code against synthetic fixture.
- stable tie: assert exact result and reason code against synthetic fixture.
- stale intent: assert exact result and reason code against synthetic fixture.
- shadow no side effects: assert exact result and reason code against synthetic fixture.
- margin rejection: assert exact result and reason code against synthetic fixture.
- concurrent atomic reservation: assert exact result and reason code against synthetic fixture.
- outbox restart: assert exact result and reason code against synthetic fixture.
- partial fill: assert exact result and reason code against synthetic fixture.
- cancellation race: assert exact result and reason code against synthetic fixture.
- unknown acknowledgement: assert exact result and reason code against synthetic fixture.
- gap recheck: assert exact result and reason code against synthetic fixture.
- kill switch: assert exact result and reason code against synthetic fixture.
- broker reconciliation: assert exact result and reason code against synthetic fixture.

- JUnit 5 parameterized tests including exact equality, decimal precision, null/invalid inputs and mirrored direction where meaningful. Assert deterministic evidence IDs and reason codes; property tests for prefix invariance (append or change future observations and compare earlier decisions byte-for-byte).
- Integration: Spring Boot configuration binding and invalid-config startup failure; deterministic clock, in-memory journal plus PostgreSQL/TimescaleDB adapter integration using Testcontainers where available; simulated IBKR event feed only for execution-facing tests. Test concurrent duplicate deliveries, correction and replay after checkpoint.
- TA4J adapter parity against a pure BigDecimal oracle; ensure no series access after as-of maximum index. Run the same domain event handler in batch and incremental replay, compare events, state and decisions. Target >=80% core coverage; branch coverage >=90% for critical boundary/risk code.
- Acceptance: disabled adapter produces zero changes to existing strategy intents; opt-in adapter with equivalent legacy settings must match reference fixture outputs. No source chart invented. Test a synthetic fixture and one licensed reproducible historical sample before promotion.

### 10.2 Twenty backtesting experiments

All experiments are designs, not executed performance claims. Compare one changed factor at a time against the inherited standalone baseline on the same instrument, time interval, capital/risk budget, model and costs. Infrastructure components use downstream strategy results plus correctness/latency metrics; diagnostic unsafe variants are offline negative controls, never live configurations. Use 3–5 years of timestamped contract-level data when available; separate GC/MGC and NQ/MNQ, instrument roll, liquidity and market/session regimes. Chronological 9-month train / 3-month validation / 6-month test with 6-month step; purge overlapping positions and embargo overlapping feature/label horizons. Reserve untouched final holdout. Freeze parameters before each OOS fold. Report trade count, net expectancy, PF, drawdown, Sharpe/Sortino with explicit sampling, MAE/MFE, realized R, turnover, fill rate, reject reason distribution, latency and clustered confidence intervals; portfolio exposures and correlation where applicable. Report inconclusive results when power insufficient, multiplicity-adjust exploratory tests, no optimization on test set. Promotion requires causal/replay parity, acceptable predeclared drawdown and positive robust net expectancy after realistic costs; no automatic live promotion.

| ID | Experimental factor | Evaluation |
|---:|---|---|
| 01 | independent baseline vs orchestrated | Compare with unchanged baseline; report net results and causal/replay parity. |
| 02 | shadow parity | Compare with unchanged baseline; report net results and causal/replay parity. |
| 03 | reject opposing vs priority winner | Compare with unchanged baseline; report net results and causal/replay parity. |
| 04 | one-per-contract vs shared risk aggregation | Compare with unchanged baseline; report net results and causal/replay parity. |
| 05 | fixed priority vs chronological tie | Compare with unchanged baseline; report net results and causal/replay parity. |
| 06 | reverse priority sensitivity | Compare with unchanged baseline; report net results and causal/replay parity. |
| 07 | shared origin dedup off/on | Compare with unchanged baseline; report net results and causal/replay parity. |
| 08 | existing exposure conflict | Compare with unchanged baseline; report net results and causal/replay parity. |
| 09 | correlated instrument group risk | Compare with unchanged baseline; report net results and causal/replay parity. |
| 10 | regime routing off/on | Compare with unchanged baseline; report net results and causal/replay parity. |
| 11 | unknown regime abstention | Compare with unchanged baseline; report net results and causal/replay parity. |
| 12 | latency 0 vs 1 bar | Compare with unchanged baseline; report net results and causal/replay parity. |
| 13 | partial fill stress | Compare with unchanged baseline; report net results and causal/replay parity. |
| 14 | cancel/fill race stress | Compare with unchanged baseline; report net results and causal/replay parity. |
| 15 | submission acknowledgement loss | Compare with unchanged baseline; report net results and causal/replay parity. |
| 16 | restart mid-order | Compare with unchanged baseline; report net results and causal/replay parity. |
| 17 | gap through stop/target | Compare with unchanged baseline; report net results and causal/replay parity. |
| 18 | cost 1 vs 4 ticks | Compare with unchanged baseline; report net results and causal/replay parity. |
| 19 | portfolio drawdown and turnover | Compare with unchanged baseline; report net results and causal/replay parity. |
| 20 | walk-forward portfolio allocation vs single strategy | Compare with unchanged baseline; report net results and causal/replay parity. |

## 11. Cost model

The component does not own fees or risk sizing (orchestrator delegates to existing portfolio-risk service). Use actual instrument tick q, point value PV, quantity n (integer), dated broker/exchange/regulatory fees and currency conversion. For a long/short with direction s=+1/-1, signed gross P&L = s*(exit-entry)*PV*n; net = gross - commissions - fees - additional financing/roll costs where applicable. Bid/ask, trade-through and modeled slippage belong in executable fill prices; never subtract them twice. Estimated round-trip cost per contract = feeEntry+feeExit + (spreadTicks+entrySlipTicks+exitSlipTicks)*q*PV if estimate uses reference mid prices. Planned risk = abs(entry-stop)*PV + estimated costs; net reward = abs(target-entry)*PV - estimated costs. Reject nonpositive risk/target, off-side stop, missing instrument metadata; gaps may exceed stop risk. Use BigDecimal DECIMAL128, tick snapping toward conservative feasible execution and integer contract flooring. Market orders eligible at next actual open after availability; resting limits must exist before touch, require trade-through/queue-aware fill, partials only with modeled liquidity. OHLC simultaneous stop/target ambiguity defaults STOP_FIRST; tick replay preferred. Stress 0/1/2/4/8 ticks per side, fee doubling, spread widening, halt/reopen gaps, latency and missing data. Document any change to native default (e.g. Jdub 2 ticks vs other profile 1) as experiment, not global override.

## 12. Non-goals

- No modification of existing specifications; no automated live trade, broker configuration, or profit guarantee.
- No duplicate detector where an inherited contract already exists; no future bars, historical hindsight, synthetic fill fabrication or unverified price examples.
- No independent research result is claimed. Component is not universal trade permission; strategy-specific filters and portfolio risk remain separate.
- No hard-coded inference of source presenter thresholds, private rules or exact chart values.

## 13. Source references and limitations

Engineering proposal based on shared portfolio/execution contracts across all 11 Library strategy specs. TTFM 2027 v0.7, Scalping v0.3, JadeCap and Mulham Directional describe risk coordination, deterministic order and cancellation/reconciliation. No single source video prescribes arbitration, priority or portfolio optimization; timestamps not applicable.

Reviewed current Library specifications for the eleven strategies, latest Fractal Model v0.6, Protected Swing, SMT, PSP, POI, PositionalEntry, SessionVwapDeviation, WickRectangle, DirectionalCandle, FibonacciRetracement, HighProbabilityRange, WeaknessStrength and PricePosition. Source attribution/timestamps are carried forward from those files; original video frames, full captions and exchange/broker/TA4J documentation were not independently reverified for this extraction. Original analyses have varying transcript and chart limitations. All charts here are synthetic. No Java compilation or historical backtests were performed. Engineering defaults remain hypotheses. Existing files are preserved.

