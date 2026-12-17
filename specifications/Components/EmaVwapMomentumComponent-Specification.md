# EMA VWAP Momentum — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Default:** disabled | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, BigDecimal, TTFM 2027 v0.7, IBKR adapter.  
**Notation:** S = source concept as reported in existing analysis; I = inherited specification contract; E = proposed engineering formalization; P = optional research variant. MUST denotes software acceptance requirements, not proven trading edge.

## 1. Purpose and scope

Extract Jdub momentum snapshot and event contracts; distinguish momentum continuation from Mulham deviation mean reversion. S: EMA(9), VWAP, retest/crossover/reclaim/rejection. E: regime and event predicates, strict temporal sequencing. No order ownership.

Existing strategy and component specifications MUST remain unchanged. This independent document is additive; legacy paths are authoritative until adapter parity is demonstrated. No live enablement.

## 2. Model overview

TradingSession → canonical SessionVwapDeviation snapshot; TimeframeProfile → decimal EMA; both → EmaVwapMomentum. No duplicate VWAP accumulation; optional structure/levels provided by strategy.

```text
BULL: price > EMA9 > VWAP (example strong)   pullback → close above both ↑
BEAR: price < EMA9 < VWAP (example strong)   pullback → close below both ↓
EMA/VWAP ordering not required for strong classification; only price vs both.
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
    ema-vwap-momentum:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      ema-period: 9
      ema-warmup-bars: 90
      ema-source: CLOSE
      vwap-anchor: CASH_SESSION
      vwap-source: HLC3_1M
      retest-tolerance-ticks: 2
      retest-timeout-setup-bars: 10
      crossover-retest-required: true
      integration-mode: OBSERVATION_ONLY
```

All additions are proposed except explicitly inherited defaults. Bind using validated Spring Boot configuration properties; reject missing required values, invalid enums, contradictory flags, negative tick/duration/count values, unsupported calendars/timeframes and decimal ratios outside their defined domain (do not parse monetary values as double). Component keys are separate from native strategy keys. Consumer activation must be explicit and versioned; enabling the component does not activate a strategy. Orchestrator decision-mode SHADOW is non-executing; component BACKTEST_ONLY limits environment, not decision mode. Avoid silent fallback.

## 4. Definitions and formal rules

EMA E_i=alpha*C_i+(1-alpha)*E_(i-1), alpha=2/(n+1), initialize first close; default n=9, warmup 90 complete bars; no session reset, reset on contract discontinuity. W_i is canonical session VWAP from existing component (cash anchor, HLC3_1M), unavailable if zero volume or wrong anchor. Strong bullish C>E and C>W; weak bullish W<C<E; strong bearish C<E and C<W; weak bearish E<C<W; equality to either NEUTRAL. Unavailable precedence over all. Slope=(E_i-E_(i-1)) per bar. Touch uses previous completed reference and bar range intersects [ref-q*tolerance,ref+q*tolerance]. Long EMA retest previous C>E, touch previous E, current C>current E,W; short mirror. Crossover long previous E<=W,current E>W and C above both; same anchor required; subsequent retest mandatory default. Reclaim long previous C<=W,current C>W followed by later touch of prior W and close above current W,E; short VWAP_LOSS mirror. Support long prior close above W then touch and close above both; VWAP_REJECTION short mirror. Synthetic E=2401,W=2400,C=2402 strong bullish; C=2400.5 weak bullish; E=2399,W=2400,C=2398 strong bearish; C=2399.5 weak bearish.

Common causal convention: bar interval [start,end); end is event time, availableAt is when finalized evidence is received (including all dependencies); use only availableAt <= decisionTime and deterministic event sequence for ties. Validate H>=max(O,C), L<=min(O,C), H>=L, finite decimal values, nonnegative V, positive tick size, identity/contract consistency. Missing is not neutral or false evidence. Historical queries use versioned snapshots, not current mutable state. Prices/ticks use BigDecimal compareTo, not equals or double; exact additions/multiplications, DECIMAL128 for nonterminating division, explicit rounding at execution boundary. Time values use Instant, exchange zone calendar and monotonic sequence.

## 5. Stage requirements

1. Read completed decimal series and matching canonical VWAP snapshot as-of; check warmup, session ID, quality and data continuity.
2. Compute EMA once on setup series; never recompute VWAP from HTF HLC3. Regime and slope are descriptive.
3. Evaluate retest, crossover, reclaim, loss and support/rejection with strict sequential event order; retain crossing candidate for later retest.
4. Freeze event reference and retest extrema, expiry after ten setup bars or native cutoff; invalidate on opposite strong regime, session reset, required structure invalidation supplied by consumer or gap.
5. Emit all evidence deterministically; Jdub strategy chooses rejection/reclaim > retest > crossover and performs daily/key-level and 1M validation. Component never submits orders.
6. Restore EMA/checkpoint and candidate journal; no stale crossover spanning anchor reset.

Persist evidence with contract, timeframe/profile, source IDs, configuration/data/calendar revisions, availableAt, sequence, reason codes and stable ID derived from canonical serialized identity. Distinguish observed event time from availability. When validation fails, produce a typed unavailable/rejected reason rather than pretending evidence exists. Fail closed for required inputs. Do not change existing order eligibility, stops, targets, or risk limits.

## 6. State machine

```mermaid
stateDiagram-v2
 WARMUP --> READY: decimal EMA and VWAP
 READY --> CROSS_PENDING: crossover or reclaim
 CROSS_PENDING --> EVENT_READY: later retest
 READY --> EVENT_READY: direct retest
 CROSS_PENDING --> EXPIRED: cutoff or opposite
 EVENT_READY --> READY: publication
 EXPIRED --> READY
 READY --> WARMUP: contract change
```

State partition by contract, profile/anchor and applicable generation; append immutable transitions with monotonic sequence. Terminal evidence is retained for historical audit; processing the same event twice is idempotent. Recovery replays from a checkpoint; prefix invariance forbids retrospectively changing previously emitted decisions. For simultaneous expiry/invalidation and a new intent, invalidation wins; existing working executions follow recorded broker/market sequence.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Illustrative Java 21 contracts use existing shared Direction, Timeframe, MarketContext, Bar and BrokerEvent types; do not create duplicate domain classes. Split public types into files. No repository compilation performed.

```java
public enum MomentumRegime {
 STRONG_BULLISH, WEAK_BULLISH, NEUTRAL, WEAK_BEARISH, STRONG_BEARISH, UNAVAILABLE
}
public enum MomentumSetup {
 EMA_RETEST, EMA_VWAP_CROSSOVER, VWAP_RECLAIM, VWAP_LOSS, VWAP_REJECTION, VWAP_SUPPORT
}
public record MomentumSnapshot(String instrument, String sessionId, Timeframe timeframe,
 Instant availableAt, BigDecimal close, BigDecimal ema, BigDecimal vwap,
 BigDecimal emaSlope, MomentumRegime regime) {}
public record MomentumEvent(String id, String instrument, String sessionId,
 Instant availableAt, Instant expiresAt, MomentumSetup setup, Direction direction,
 BigDecimal reference, BigDecimal retestHigh, BigDecimal retestLow, List<String> evidenceIds) {
 public MomentumEvent { evidenceIds=List.copyOf(evidenceIds); }
}
public interface EmaVwapMomentumComponent {
 Optional<MomentumSnapshot> asOf(MarketContext context);
 List<MomentumEvent> detectEvents(MarketContext context);
}
```

Maven module: `trading-component-ema-vwap-momentum` (or application coordination module for orchestrator); depend on existing domain SPI, never on strategy implementations. Keep pure domain logic independent of Spring. Adapter binds typed configuration via @ConfigurationProperties and validates via Jakarta Validation/custom cross-field validator; inject exchange calendar, clock/event journal and applicable upstream ports. Use immutable records and defensive copies. TA4J BarSeries backed by decimal Num factory pinned to project version; adapter reads exact decimal value without binary floating-point conversion and only up to latest available index. For non-indicator services TA4J is an input adapter only, not a second implementation. Use custom causal indicator/RULE where TA4J lacks required semantics. Existing execution simulator, not a generic TA4J backtest fill assumption, handles orders.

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

Native Jdub; Gold VWAP uses shared VWAP only and may observe regime, never default momentum filter. TTFM and Mulham structural strategies optional confluence only. JadeCap optional observation; no duplicate entry.

| # | Existing strategy | Native context (non-exhaustive) | Integration contract |
|---:|---|---|---|
| 01 | TTFM 2026 | D1 and native nested fractal | Optional confluence only |
| 02 | TTFM 2027 v0.7 | D1 and native wick-confirmation hierarchy | Optional context, no daily permission change |
| 03 | TTFM Scalping v0.3 | H1/M15/M1; 09:30–12:00 ET research window | Optional LTF momentum feature |
| 04 | TTFM Weekly Expansion | W1/D1 and native refinement | Optional daily momentum context |
| 05 | TTFM Asia Session | D1/H1 or H4/M15; 18:00–00:00 ET research window | Optional separate anchor research |
| 06 | JadeCap Outside Bar | H1/M5 baseline; native next-parent window | Optional directional context |
| 07 | Jdub EMA VWAP | D1/M5/M1; cash anchor and OR | Native snapshot and event contract |
| 08 | Mulham Gold VWAP | M15/M1; exchange VWAP anchor | Share VWAP only; optional momentum observation |
| 09 | Mulham Gold Engulfing | H1/M5 baseline; native alternatives | Optional confirmation context |
| 10 | Mulham Range Scalping | M15/M1; native range and rectangle rules | Optional strength feature, not replacement |
| 11 | Mulham Directional Candle | D1/H1, H4/M15, H1/M5, M15/M1 | Optional momentum feature, native ordered BOS remains |

All optional features default off; profile-native rules and risk remain authoritative. TTFM 2027 v0.7 and Scalping v0.3 take precedence over their older drafts for their own strategy requirements. Fractal Model v0.6 remains a reusable detector. ProtectedSwing invalidation and POI lifecycle remain independent. SMT and PSP are evidence, not permission; missing correlated data never passes a required filter. PositionalEntry remains a separate entry policy. No circular dependencies: normalize at downstream adapters, not by adding references from upstream detectors to consumers.

## 9. Decisions and open items

- Stock TA4J EMA factory names depend on pinned repo version; adapter must prove decimal parity. MomentumSnapshot has instrument but not contract ID: retain contract scope in storage/context and evidence ID.
- Confirm repository package names and existing interfaces before implementation; these contracts are not a code migration.
- Validate actual exchange schedules, contract metadata, fee versions and market-data completeness per deployment. No hard-coded broker prices.
- Resolve conflicting native settings per profile rather than changing global defaults. Capture decision log and backwards-compatibility fixtures.
- Gate any live activation on separate user approval, broker reconciliation, paper testing and backtesting results; v0.1 is research only.

## 10. Test and validation plan

### 10.1 Unit and integration tests

- EMA seed and alpha: assert exact result and reason code against synthetic fixture.
- warmup 89/90: assert exact result and reason code against synthetic fixture.
- six regime states: assert exact result and reason code against synthetic fixture.
- equality: assert exact result and reason code against synthetic fixture.
- zero volume: assert exact result and reason code against synthetic fixture.
- anchor reset: assert exact result and reason code against synthetic fixture.
- prior touch reference: assert exact result and reason code against synthetic fixture.
- crossover expiry: assert exact result and reason code against synthetic fixture.
- no same-bar retest: assert exact result and reason code against synthetic fixture.
- reclaim vs support: assert exact result and reason code against synthetic fixture.
- duplicate: assert exact result and reason code against synthetic fixture.
- replay: assert exact result and reason code against synthetic fixture.
- VWAP parity: assert exact result and reason code against synthetic fixture.

- JUnit 5 parameterized tests including exact equality, decimal precision, null/invalid inputs and mirrored direction where meaningful. Assert deterministic evidence IDs and reason codes; property tests for prefix invariance (append or change future observations and compare earlier decisions byte-for-byte).
- Integration: Spring Boot configuration binding and invalid-config startup failure; deterministic clock, in-memory journal plus PostgreSQL/TimescaleDB adapter integration using Testcontainers where available; simulated IBKR event feed only for execution-facing tests. Test concurrent duplicate deliveries, correction and replay after checkpoint.
- TA4J adapter parity against a pure BigDecimal oracle; ensure no series access after as-of maximum index. Run the same domain event handler in batch and incremental replay, compare events, state and decisions. Target >=80% core coverage; branch coverage >=90% for critical boundary/risk code.
- Acceptance: disabled adapter produces zero changes to existing strategy intents; opt-in adapter with equivalent legacy settings must match reference fixture outputs. No source chart invented. Test a synthetic fixture and one licensed reproducible historical sample before promotion.

### 10.2 Twenty backtesting experiments

All experiments are designs, not executed performance claims. Compare one changed factor at a time against the inherited standalone baseline on the same instrument, time interval, capital/risk budget, model and costs. Infrastructure components use downstream strategy results plus correctness/latency metrics; diagnostic unsafe variants are offline negative controls, never live configurations. Use 3–5 years of timestamped contract-level data when available; separate GC/MGC and NQ/MNQ, instrument roll, liquidity and market/session regimes. Chronological 9-month train / 3-month validation / 6-month test with 6-month step; purge overlapping positions and embargo overlapping feature/label horizons. Reserve untouched final holdout. Freeze parameters before each OOS fold. Report trade count, net expectancy, PF, drawdown, Sharpe/Sortino with explicit sampling, MAE/MFE, realized R, turnover, fill rate, reject reason distribution, latency and clustered confidence intervals; portfolio exposures and correlation where applicable. Report inconclusive results when power insufficient, multiplicity-adjust exploratory tests, no optimization on test set. Promotion requires causal/replay parity, acceptable predeclared drawdown and positive robust net expectancy after realistic costs; no automatic live promotion.

| ID | Experimental factor | Evaluation |
|---:|---|---|
| 01 | EMA 9 vs 5 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 02 | EMA 9 vs 20 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 03 | 90 vs 45 warmup | Compare with unchanged baseline; report net results and causal/replay parity. |
| 04 | EMA retest only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 05 | crossover only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 06 | reclaim/loss only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 07 | support/rejection only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 08 | retest required vs immediate crossover | Compare with unchanged baseline; report net results and causal/replay parity. |
| 09 | 2 vs 1 tick tolerance | Compare with unchanged baseline; report net results and causal/replay parity. |
| 10 | 2 vs 4 ticks tolerance | Compare with unchanged baseline; report net results and causal/replay parity. |
| 11 | 5 vs 10 bars timeout | Compare with unchanged baseline; report net results and causal/replay parity. |
| 12 | cash vs exchange anchor | Compare with unchanged baseline; report net results and causal/replay parity. |
| 13 | EMA slope optional | Compare with unchanged baseline; report net results and causal/replay parity. |
| 14 | daily alignment optional | Compare with unchanged baseline; report net results and causal/replay parity. |
| 15 | key-level context optional | Compare with unchanged baseline; report net results and causal/replay parity. |
| 16 | opening range break optional | Compare with unchanged baseline; report net results and causal/replay parity. |
| 17 | M5/M1 vs M15/M1 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 18 | equity replication vs futures transfer | Compare with unchanged baseline; report net results and causal/replay parity. |
| 19 | GC/MGC transfer separate | Compare with unchanged baseline; report net results and causal/replay parity. |
| 20 | cost and chop stress | Compare with unchanged baseline; report net results and causal/replay parity. |

## 11. Cost model

The component does not own fees or risk sizing (orchestrator delegates to existing portfolio-risk service). Use actual instrument tick q, point value PV, quantity n (integer), dated broker/exchange/regulatory fees and currency conversion. For a long/short with direction s=+1/-1, signed gross P&L = s*(exit-entry)*PV*n; net = gross - commissions - fees - additional financing/roll costs where applicable. Bid/ask, trade-through and modeled slippage belong in executable fill prices; never subtract them twice. Estimated round-trip cost per contract = feeEntry+feeExit + (spreadTicks+entrySlipTicks+exitSlipTicks)*q*PV if estimate uses reference mid prices. Planned risk = abs(entry-stop)*PV + estimated costs; net reward = abs(target-entry)*PV - estimated costs. Reject nonpositive risk/target, off-side stop, missing instrument metadata; gaps may exceed stop risk. Use BigDecimal DECIMAL128, tick snapping toward conservative feasible execution and integer contract flooring. Market orders eligible at next actual open after availability; resting limits must exist before touch, require trade-through/queue-aware fill, partials only with modeled liquidity. OHLC simultaneous stop/target ambiguity defaults STOP_FIRST; tick replay preferred. Stress 0/1/2/4/8 ticks per side, fee doubling, spread widening, halt/reopen gaps, latency and missing data. Document any change to native default (e.g. Jdub 2 ticks vs other profile 1) as experiment, not global override.

## 12. Non-goals

- No modification of existing specifications; no automated live trade, broker configuration, or profit guarantee.
- No duplicate detector where an inherited contract already exists; no future bars, historical hindsight, synthetic fill fabrication or unverified price examples.
- No independent research result is claimed. Component is not universal trade permission; strategy-specific filters and portfolio risk remain separate.
- No hard-coded inference of source presenter thresholds, private rules or exact chart values.

## 13. Source references and limitations

Jdub Trades https://www.youtube.com/watch?v=WAU3pEeaocM — 01:22–04:39 regimes, 06:12–06:45 three setups, 07:59 EMA9 setting, 08:42–15:39 examples. Captions ambiguous (90 EMA); prior analysis interprets as EMA9. Original equities examples not independently verified; futures transfer unproven. JdubEmaVwapStrategy-Specification.md §3–7; SessionVwapDeviationComponent-Specification.md §4–7.

Reviewed current Library specifications for the eleven strategies, latest Fractal Model v0.6, Protected Swing, SMT, PSP, POI, PositionalEntry, SessionVwapDeviation, WickRectangle, DirectionalCandle, FibonacciRetracement, HighProbabilityRange, WeaknessStrength and PricePosition. Source attribution/timestamps are carried forward from those files; original video frames, full captions and exchange/broker/TA4J documentation were not independently reverified for this extraction. Original analyses have varying transcript and chart limitations. All charts here are synthetic. No Java compilation or historical backtests were performed. Engineering defaults remain hypotheses. Existing files are preserved.

