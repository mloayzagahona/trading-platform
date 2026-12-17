# Market Regime — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Default:** disabled | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, BigDecimal, TTFM 2027 v0.7, IBKR adapter.  
**Notation:** S = source concept as reported in existing analysis; I = inherited specification contract; E = proposed engineering formalization; P = optional research variant. MUST denotes software acceptance requirements, not proven trading edge.

## 1. Purpose and scope

Proposed descriptive causal classification, not a video-derived universal market law. A regime is evidence for research routing, not trade authorization or calibrated probability. Separate structural direction from volatility and trend efficiency.

Existing strategy and component specifications MUST remain unchanged. This independent document is additive; legacy paths are authoritative until adapter parity is demonstrated. No live enablement.

## 2. Model overview

TimeframeProfile + optional authoritative structure/EMA snapshots → MarketRegime → StrategyOrchestrator or strategy observation. No reverse dependency on strategy decisions, P&L or router. Missing optional feature remains missing.

```text
TREND_UP:    /\/\/↗  high efficiency, positive net change
TREND_DOWN:  \/\/\↘  high efficiency, negative net change
RANGE:       /\/\/\   small net change, high path variation
Separate axis: expansion/compression based on causal TR / prior ATR.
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
    market-regime:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      lookback-bars: 20
      atr-period: 14
      trend-efficiency-min: "0.60"
      range-efficiency-max: "0.25"
      expansion-ratio-min: "1.50"
      compression-ratio-max: "0.70"
      confirmation-bars: 2
      minimum-history-bars: 40
      routing-enabled: false
```

All additions are proposed except explicitly inherited defaults. Bind using validated Spring Boot configuration properties; reject missing required values, invalid enums, contradictory flags, negative tick/duration/count values, unsupported calendars/timeframes and decimal ratios outside their defined domain (do not parse monetary values as double). Component keys are separate from native strategy keys. Consumer activation must be explicit and versioned; enabling the component does not activate a strategy. Orchestrator decision-mode SHADOW is non-executing; component BACKTEST_ONLY limits environment, not decision mode. Avoid silent fallback.

## 4. Definitions and formal rules

At completed index t, efficiency ER=abs(C_t-C_(t-N))/sum_{j=t-N+1..t} abs(C_j-C_(j-1)); zero denominator is unavailable (flat market may be explicitly classified FLAT). True range TR=max(H-L,abs(H-Cprev),abs(L-Cprev)). ATR uses Wilder recurrence A_t=(A_prev*(p-1)+TR_t)/p seeded by first p TRs; ratio VR=TR_t/A_(t-1), denominator positive. Direction sign(C_t-C_(t-N)). TREND_UP/DOWN when ER>=.60 and directional, RANGE when ER<=.25, else MIXED. Volatility axis EXPANSION if VR>=1.50, COMPRESSION if <=.70 else NORMAL. Structural reversal flag only when available confirmed opposite MSS relative to prior committed direction; no hindsight pivot. Require two consecutive raw classifications to transition; unavailability immediately suppresses eligible routing. Numeric thresholds are P. Example net change 12, total absolute changes 16 gives ER=.75; + direction TREND_UP, TR=6 prior ATR=4 gives EXPANSION. -12 gives TREND_DOWN. Net change 1/16 gives RANGE. Do not conflate VWAP deviation with a mean-reversion regime; it is a separate location feature.

Common causal convention: bar interval [start,end); end is event time, availableAt is when finalized evidence is received (including all dependencies); use only availableAt <= decisionTime and deterministic event sequence for ties. Validate H>=max(O,C), L<=min(O,C), H>=L, finite decimal values, nonnegative V, positive tick size, identity/contract consistency. Missing is not neutral or false evidence. Historical queries use versioned snapshots, not current mutable state. Prices/ticks use BigDecimal compareTo, not equals or double; exact additions/multiplications, DECIMAL128 for nonterminating division, explicit rounding at execution boundary. Time values use Instant, exchange zone calendar and monotonic sequence.

## 5. Stage requirements

1. Validate complete historical window, positive denominator, synchronized optional structure; reject stale required feature.
2. Compute ER, ATR and VR from causal decimal bars; record versioned feature vector and raw labels.
3. Apply hysteresis independently to trend and volatility; reset candidates on raw label change, reset on contract discontinuity.
4. Emit immutable snapshot including feature IDs/availability and reasons; no confidence probability unless separately calibrated.
5. Provide optional route eligibility to orchestrator as a read-only observation; native strategy permissions still required.
6. Freeze thresholds per replay run; optimize only on training folds. Missing data is UNAVAILABLE, not an automatic range classification.

Persist evidence with contract, timeframe/profile, source IDs, configuration/data/calendar revisions, availableAt, sequence, reason codes and stable ID derived from canonical serialized identity. Distinguish observed event time from availability. When validation fails, produce a typed unavailable/rejected reason rather than pretending evidence exists. Fail closed for required inputs. Do not change existing order eligibility, stops, targets, or risk limits.

## 6. State machine

```mermaid
stateDiagram-v2
 WARMUP --> UNKNOWN: insufficient history
 WARMUP --> STABLE: features ready
 STABLE --> PENDING: changed raw label
 PENDING --> STABLE: confirmation count
 PENDING --> STABLE: raw reverts
 STABLE --> UNKNOWN: stale data
 UNKNOWN --> WARMUP: recovery
```

State partition by contract, profile/anchor and applicable generation; append immutable transitions with monotonic sequence. Terminal evidence is retained for historical audit; processing the same event twice is idempotent. Recovery replays from a checkpoint; prefix invariance forbids retrospectively changing previously emitted decisions. For simultaneous expiry/invalidation and a new intent, invalidation wins; existing working executions follow recorded broker/market sequence.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Illustrative Java 21 contracts use existing shared Direction, Timeframe, MarketContext, Bar and BrokerEvent types; do not create duplicate domain classes. Split public types into files. No repository compilation performed.

```java
public enum TrendRegime { TREND_UP, TREND_DOWN, RANGE, MIXED, UNAVAILABLE }
public enum VolatilityRegime { EXPANSION, COMPRESSION, NORMAL, UNAVAILABLE }
public record RegimeSnapshot(String contractId, Timeframe timeframe, Instant availableAt,
 TrendRegime trend, VolatilityRegime volatility, BigDecimal efficiency,
 BigDecimal atr, BigDecimal volatilityRatio, boolean reversalConfirmed,
 List<String> evidenceIds) {
 public RegimeSnapshot { evidenceIds=List.copyOf(evidenceIds); }
}
public interface MarketRegimeComponent {
 Optional<RegimeSnapshot> asOf(MarketContext context);
}
```

Maven module: `trading-component-market-regime` (or application coordination module for orchestrator); depend on existing domain SPI, never on strategy implementations. Keep pure domain logic independent of Spring. Adapter binds typed configuration via @ConfigurationProperties and validates via Jakarta Validation/custom cross-field validator; inject exchange calendar, clock/event journal and applicable upstream ports. Use immutable records and defensive copies. TA4J BarSeries backed by decimal Num factory pinned to project version; adapter reads exact decimal value without binary floating-point conversion and only up to latest available index. For non-indicator services TA4J is an input adapter only, not a second implementation. Use custom causal indicator/RULE where TA4J lacks required semantics. Existing execution simulator, not a generic TA4J backtest fill assumption, handles orders.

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

All 11 optional observation; routing candidates: TTFM expansion/continuation, JadeCap structural reversal, Jdub trend, Gold VWAP extreme rejection, Range valid range, Engulfing fresh BOS, Directional rapid impulse. No strategy automatically qualifies from label.

| # | Existing strategy | Native context (non-exhaustive) | Integration contract |
|---:|---|---|---|
| 01 | TTFM 2026 | D1 and native nested fractal | Observe structural expansion |
| 02 | TTFM 2027 v0.7 | D1 and native wick-confirmation hierarchy | Observe directional/expansion labels |
| 03 | TTFM Scalping v0.3 | H1/M15/M1; 09:30–12:00 ET research window | Observe intraday trend/range |
| 04 | TTFM Weekly Expansion | W1/D1 and native refinement | Observe weekly expansion |
| 05 | TTFM Asia Session | D1/H1 or H4/M15; 18:00–00:00 ET research window | Observe overnight context |
| 06 | JadeCap Outside Bar | H1/M5 baseline; native next-parent window | Observe reversal plus native location |
| 07 | Jdub EMA VWAP | D1/M5/M1; cash anchor and OR | Observe trend label |
| 08 | Mulham Gold VWAP | M15/M1; exchange VWAP anchor | Observe deviation separately from label |
| 09 | Mulham Gold Engulfing | H1/M5 baseline; native alternatives | Observe structure/reversal flag |
| 10 | Mulham Range Scalping | M15/M1; native range and rectangle rules | Observe range label; not substitute for qualified range |
| 11 | Mulham Directional Candle | D1/H1, H4/M15, H1/M5, M15/M1 | Observe expansion plus direction |

All optional features default off; profile-native rules and risk remain authoritative. TTFM 2027 v0.7 and Scalping v0.3 take precedence over their older drafts for their own strategy requirements. Fractal Model v0.6 remains a reusable detector. ProtectedSwing invalidation and POI lifecycle remain independent. SMT and PSP are evidence, not permission; missing correlated data never passes a required filter. PositionalEntry remains a separate entry policy. No circular dependencies: normalize at downstream adapters, not by adding references from upstream detectors to consumers.

## 9. Decisions and open items

- No empirically justified regime thresholds yet. Use deterministic labels, not inferred win rates. Unknown should suppress only opt-in routing; do not change legacy independent execution.
- Confirm repository package names and existing interfaces before implementation; these contracts are not a code migration.
- Validate actual exchange schedules, contract metadata, fee versions and market-data completeness per deployment. No hard-coded broker prices.
- Resolve conflicting native settings per profile rather than changing global defaults. Capture decision log and backwards-compatibility fixtures.
- Gate any live activation on separate user approval, broker reconciliation, paper testing and backtesting results; v0.1 is research only.

## 10. Test and validation plan

### 10.1 Unit and integration tests

- ER trend/mirror: assert exact result and reason code against synthetic fixture.
- zero denominator: assert exact result and reason code against synthetic fixture.
- TR gap: assert exact result and reason code against synthetic fixture.
- ATR seed: assert exact result and reason code against synthetic fixture.
- prior denominator: assert exact result and reason code against synthetic fixture.
- thresholds equal: assert exact result and reason code against synthetic fixture.
- hysteresis: assert exact result and reason code against synthetic fixture.
- stale: assert exact result and reason code against synthetic fixture.
- missing structure: assert exact result and reason code against synthetic fixture.
- reversal flag: assert exact result and reason code against synthetic fixture.
- reset: assert exact result and reason code against synthetic fixture.
- prefix invariance: assert exact result and reason code against synthetic fixture.
- no router dependency: assert exact result and reason code against synthetic fixture.

- JUnit 5 parameterized tests including exact equality, decimal precision, null/invalid inputs and mirrored direction where meaningful. Assert deterministic evidence IDs and reason codes; property tests for prefix invariance (append or change future observations and compare earlier decisions byte-for-byte).
- Integration: Spring Boot configuration binding and invalid-config startup failure; deterministic clock, in-memory journal plus PostgreSQL/TimescaleDB adapter integration using Testcontainers where available; simulated IBKR event feed only for execution-facing tests. Test concurrent duplicate deliveries, correction and replay after checkpoint.
- TA4J adapter parity against a pure BigDecimal oracle; ensure no series access after as-of maximum index. Run the same domain event handler in batch and incremental replay, compare events, state and decisions. Target >=80% core coverage; branch coverage >=90% for critical boundary/risk code.
- Acceptance: disabled adapter produces zero changes to existing strategy intents; opt-in adapter with equivalent legacy settings must match reference fixture outputs. No source chart invented. Test a synthetic fixture and one licensed reproducible historical sample before promotion.

### 10.2 Twenty backtesting experiments

All experiments are designs, not executed performance claims. Compare one changed factor at a time against the inherited standalone baseline on the same instrument, time interval, capital/risk budget, model and costs. Infrastructure components use downstream strategy results plus correctness/latency metrics; diagnostic unsafe variants are offline negative controls, never live configurations. Use 3–5 years of timestamped contract-level data when available; separate GC/MGC and NQ/MNQ, instrument roll, liquidity and market/session regimes. Chronological 9-month train / 3-month validation / 6-month test with 6-month step; purge overlapping positions and embargo overlapping feature/label horizons. Reserve untouched final holdout. Freeze parameters before each OOS fold. Report trade count, net expectancy, PF, drawdown, Sharpe/Sortino with explicit sampling, MAE/MFE, realized R, turnover, fill rate, reject reason distribution, latency and clustered confidence intervals; portfolio exposures and correlation where applicable. Report inconclusive results when power insufficient, multiplicity-adjust exploratory tests, no optimization on test set. Promotion requires causal/replay parity, acceptable predeclared drawdown and positive robust net expectancy after realistic costs; no automatic live promotion.

| ID | Experimental factor | Evaluation |
|---:|---|---|
| 01 | N=10 vs 20 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 02 | N=40 vs 20 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 03 | ATR 7 vs 14 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 04 | ATR 28 vs 14 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 05 | ER trend .50 vs .60 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 06 | ER trend .70 vs .60 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 07 | range .15 vs .25 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 08 | range .35 vs .25 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 09 | expansion 1.25 vs 1.50 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 10 | expansion 2 vs 1.50 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 11 | compression .5 vs .7 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 12 | confirmation 1 vs 2 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 13 | confirmation 3 vs 2 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 14 | structure reversal feature off/on | Compare with unchanged baseline; report net results and causal/replay parity. |
| 15 | EMA feature observation off/on | Compare with unchanged baseline; report net results and causal/replay parity. |
| 16 | routing disabled vs regime-gated | Compare with unchanged baseline; report net results and causal/replay parity. |
| 17 | unknown no trade vs native baseline | Compare with unchanged baseline; report net results and causal/replay parity. |
| 18 | volatility stratified costs | Compare with unchanged baseline; report net results and causal/replay parity. |
| 19 | instrument/session robustness | Compare with unchanged baseline; report net results and causal/replay parity. |
| 20 | walk-forward frozen vs trained thresholds | Compare with unchanged baseline; report net results and causal/replay parity. |

## 11. Cost model

The component does not own fees or risk sizing (orchestrator delegates to existing portfolio-risk service). Use actual instrument tick q, point value PV, quantity n (integer), dated broker/exchange/regulatory fees and currency conversion. For a long/short with direction s=+1/-1, signed gross P&L = s*(exit-entry)*PV*n; net = gross - commissions - fees - additional financing/roll costs where applicable. Bid/ask, trade-through and modeled slippage belong in executable fill prices; never subtract them twice. Estimated round-trip cost per contract = feeEntry+feeExit + (spreadTicks+entrySlipTicks+exitSlipTicks)*q*PV if estimate uses reference mid prices. Planned risk = abs(entry-stop)*PV + estimated costs; net reward = abs(target-entry)*PV - estimated costs. Reject nonpositive risk/target, off-side stop, missing instrument metadata; gaps may exceed stop risk. Use BigDecimal DECIMAL128, tick snapping toward conservative feasible execution and integer contract flooring. Market orders eligible at next actual open after availability; resting limits must exist before touch, require trade-through/queue-aware fill, partials only with modeled liquidity. OHLC simultaneous stop/target ambiguity defaults STOP_FIRST; tick replay preferred. Stress 0/1/2/4/8 ticks per side, fee doubling, spread widening, halt/reopen gaps, latency and missing data. Document any change to native default (e.g. Jdub 2 ticks vs other profile 1) as experiment, not global override.

## 12. Non-goals

- No modification of existing specifications; no automated live trade, broker configuration, or profit guarantee.
- No duplicate detector where an inherited contract already exists; no future bars, historical hindsight, synthetic fill fabrication or unverified price examples.
- No independent research result is claimed. Component is not universal trade permission; strategy-specific filters and portfolio risk remain separate.
- No hard-coded inference of source presenter thresholds, private rules or exact chart values.

## 13. Source references and limitations

Engineering proposal inspired by TTFM 2027, Jdub regimes (https://www.youtube.com/watch?v=WAU3pEeaocM 01:22–04:39), Mulham Range (https://www.youtube.com/watch?v=W0IDzp_v-1w 06:52–09:55) and Directional (https://www.youtube.com/watch?v=maK6qGILWcY 02:46–04:49). No source defines this classifier or universal threshold.

Reviewed current Library specifications for the eleven strategies, latest Fractal Model v0.6, Protected Swing, SMT, PSP, POI, PositionalEntry, SessionVwapDeviation, WickRectangle, DirectionalCandle, FibonacciRetracement, HighProbabilityRange, WeaknessStrength and PricePosition. Source attribution/timestamps are carried forward from those files; original video frames, full captions and exchange/broker/TA4J documentation were not independently reverified for this extraction. Original analyses have varying transcript and chart limitations. All charts here are synthetic. No Java compilation or historical backtests were performed. Engineering defaults remain hypotheses. Existing files are preserved.

