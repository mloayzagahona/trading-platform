# Outside Bar — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Default:** disabled | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, BigDecimal, TTFM 2027 v0.7, IBKR adapter.  
**Notation:** S = source concept as reported in existing analysis; I = inherited specification contract; E = proposed engineering formalization; P = optional research variant. MUST denotes software acceptance requirements, not proven trading edge.

## 1. Purpose and scope

Extract JadeCap OutsideBarDetector without reinterpreting generic outside bars as directional closures. S: sweep prior adverse extreme and close through opposite extreme. E: explicit geometry classification and optional tick gate.

Existing strategy and component specifications MUST remain unchanged. This independent document is additive; legacy paths are authoritative until adapter parity is demonstrated. No live enablement.

## 2. Model overview

Completed candle port → OutsideBar → DirectionalCandle and JadeCap. No dependency on WeaknessStrength, market structure or entry policies; consumers supply these separately.

```text
BULL                          BEAR
C2 > H1 ─── breakout          H2 > H1 ─── sweep
H1 ───────── prior high       H1 ───────── prior high
L1 ───────── prior low        L1 ───────── prior low
L2 < L1 ─── sweep             C2 < L1 ─── breakout
Generic outside: both extremes swept, close may stay within prior range.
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
    outside-bar:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      detection-mode: JADECAP_STRICT_CLOSURE
      minimum-sweep-ticks: 0
      minimum-close-ticks: 0
      require-adjacency: true
      allow-cross-session: false
```

All additions are proposed except explicitly inherited defaults. Bind using validated Spring Boot configuration properties; reject missing required values, invalid enums, contradictory flags, negative tick/duration/count values, unsupported calendars/timeframes and decimal ratios outside their defined domain (do not parse monetary values as double). Component keys are separate from native strategy keys. Consumer activation must be explicit and versioned; enabling the component does not activate a strategy. Orchestrator decision-mode SHADOW is non-executing; component BACKTEST_ONLY limits environment, not decision mode. Avoid silent fallback.

## 4. Definitions and formal rules

For prior B1, current B2: generic outside range iff H2>H1 and L2<L1; bullish JadeCap iff L2<L1 and C2>H1; bearish iff H2>H1 and C2<L1. Valid OHLC implies both directional cases also span outside range. Generic range alone is NEUTRAL (not automatically a directional signal). Equality fails all strict comparisons. Optional tick gate long L2<=L1-q*n and C2>=H1+q*m, short mirror; require strict base in all cases. DirectionalCandle uses additional 1-tick gate, not a changed JadeCap default. Range D=H2-L2>0, EQ=(H2+L2)/2; long retrace H2-rD, short L2+rD delegated to Fibonacci/PricePosition. Example B1 H=2402 L=2400; B2 H=2404 L=2399 C=2403 bullish, EQ=2401.5; C=2401 generic only; bearish B2 H=2403 L=2398 C=2399. Body color is not an extra default condition.

Common causal convention: bar interval [start,end); end is event time, availableAt is when finalized evidence is received (including all dependencies); use only availableAt <= decisionTime and deterministic event sequence for ties. Validate H>=max(O,C), L<=min(O,C), H>=L, finite decimal values, nonnegative V, positive tick size, identity/contract consistency. Missing is not neutral or false evidence. Historical queries use versioned snapshots, not current mutable state. Prices/ticks use BigDecimal compareTo, not equals or double; exact additions/multiplications, DECIMAL128 for nonterminating division, explicit rounding at execution boundary. Time values use Instant, exchange zone calendar and monotonic sequence.

## 5. Stage requirements

1. Validate two consecutive available closed bars and calendar continuity; reject malformed/zero range.
2. Call inherited strict detector; classify generic outside separately.
3. Apply optional tick gate after strict comparison, freeze H/L/C, EQ, IDs and availability.
4. Publish one observation per pair and policy; no implied intrabar sweep order.
5. Strategy owns meaningful location, next parent interval, price position, POI and invalidation; for directional momentum use actual ordered LTF events.
6. Never apply next-bar data when deciding B2; prior liquidity must be available before relevant parent bar.

Persist evidence with contract, timeframe/profile, source IDs, configuration/data/calendar revisions, availableAt, sequence, reason codes and stable ID derived from canonical serialized identity. Distinguish observed event time from availability. When validation fails, produce a typed unavailable/rejected reason rather than pretending evidence exists. Fail closed for required inputs. Do not change existing order eligibility, stops, targets, or risk limits.

## 6. State machine

```mermaid
stateDiagram-v2
 WAITING --> PAIR_READY: both bars available
 PAIR_READY --> CLASSIFIED: valid geometry
 PAIR_READY --> REJECTED: bad input
 CLASSIFIED --> PUBLISHED: evidence
 PUBLISHED --> WAITING
 REJECTED --> WAITING
```

State partition by contract, profile/anchor and applicable generation; append immutable transitions with monotonic sequence. Terminal evidence is retained for historical audit; processing the same event twice is idempotent. Recovery replays from a checkpoint; prefix invariance forbids retrospectively changing previously emitted decisions. For simultaneous expiry/invalidation and a new intent, invalidation wins; existing working executions follow recorded broker/market sequence.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Illustrative Java 21 contracts use existing shared Direction, Timeframe, MarketContext, Bar and BrokerEvent types; do not create duplicate domain classes. Split public types into files. No repository compilation performed.

```java
public final class OutsideBarDetector {
 public boolean isBullish(Bar previous, Bar current) {
  return current.getLowPrice().isLessThan(previous.getLowPrice())
      && current.getClosePrice().isGreaterThan(previous.getHighPrice());
 }
 public boolean isBearish(Bar previous, Bar current) {
  return current.getHighPrice().isGreaterThan(previous.getHighPrice())
      && current.getClosePrice().isLessThan(previous.getLowPrice());
 }
}
public record OutsideBarEvidence(String id, String contractId,
 Timeframe timeframe, Instant availableAt, String previousId,
 String currentId, boolean outsideRange, Optional<Direction> directionalClosure,
 BigDecimal high, BigDecimal low, BigDecimal close, BigDecimal equilibrium) {}
public interface OutsideBarComponent {
 Optional<OutsideBarEvidence> detect(MarketContext context);
}
```

Maven module: `trading-component-outside-bar` (or application coordination module for orchestrator); depend on existing domain SPI, never on strategy implementations. Keep pure domain logic independent of Spring. Adapter binds typed configuration via @ConfigurationProperties and validates via Jakarta Validation/custom cross-field validator; inject exchange calendar, clock/event journal and applicable upstream ports. Use immutable records and defensive copies. TA4J BarSeries backed by decimal Num factory pinned to project version; adapter reads exact decimal value without binary floating-point conversion and only up to latest available index. For non-indicator services TA4J is an input adapter only, not a second implementation. Use custom causal indicator/RULE where TA4J lacks required semantics. Existing execution simulator, not a generic TA4J backtest fill assumption, handles orders.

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

Native JadeCap detector; Directional Candle must keep its separate momentum/tick qualification. TTFM C2/C3 not synonymous with outside bar; Engulfing not synonymous with outside bar. Other profiles observation-only by default.

| # | Existing strategy | Native context (non-exhaustive) | Integration contract |
|---:|---|---|---|
| 01 | TTFM 2026 | D1 and native nested fractal | Optional C2 geometry; never equate C2 |
| 02 | TTFM 2027 v0.7 | D1 and native wick-confirmation hierarchy | Optional closure observation; native C2/C3 remains |
| 03 | TTFM Scalping v0.3 | H1/M15/M1; 09:30–12:00 ET research window | Optional M15 pattern |
| 04 | TTFM Weekly Expansion | W1/D1 and native refinement | Optional D1 geometry |
| 05 | TTFM Asia Session | D1/H1 or H4/M15; 18:00–00:00 ET research window | Optional H4 reversal evidence |
| 06 | JadeCap Outside Bar | H1/M5 baseline; native next-parent window | Native strict detector |
| 07 | Jdub EMA VWAP | D1/M5/M1; cash anchor and OR | Optional momentum pullback geometry |
| 08 | Mulham Gold VWAP | M15/M1; exchange VWAP anchor | Optional rejection geometry only |
| 09 | Mulham Gold Engulfing | H1/M5 baseline; native alternatives | Optional range overlap, not engulfment |
| 10 | Mulham Range Scalping | M15/M1; native range and rectangle rules | Optional weakness context; no sequence shortcut |
| 11 | Mulham Directional Candle | D1/H1, H4/M15, H1/M5, M15/M1 | Strict detector plus native tick/momentum gates |

All optional features default off; profile-native rules and risk remain authoritative. TTFM 2027 v0.7 and Scalping v0.3 take precedence over their older drafts for their own strategy requirements. Fractal Model v0.6 remains a reusable detector. ProtectedSwing invalidation and POI lifecycle remain independent. SMT and PSP are evidence, not permission; missing correlated data never passes a required filter. PositionalEntry remains a separate entry policy. No circular dependencies: normalize at downstream adapters, not by adding references from upstream detectors to consumers.

## 9. Decisions and open items

- OutsideBarSetup remains owned by JadeCap; no global change to its strict predicates. Generic classification creates no trade intent.
- Confirm repository package names and existing interfaces before implementation; these contracts are not a code migration.
- Validate actual exchange schedules, contract metadata, fee versions and market-data completeness per deployment. No hard-coded broker prices.
- Resolve conflicting native settings per profile rather than changing global defaults. Capture decision log and backwards-compatibility fixtures.
- Gate any live activation on separate user approval, broker reconciliation, paper testing and backtesting results; v0.1 is research only.

## 10. Test and validation plan

### 10.1 Unit and integration tests

- strict high/low equality: assert exact result and reason code against synthetic fixture.
- close equality: assert exact result and reason code against synthetic fixture.
- generic-only: assert exact result and reason code against synthetic fixture.
- mirrored closure: assert exact result and reason code against synthetic fixture.
- one tick gate: assert exact result and reason code against synthetic fixture.
- malformed candle: assert exact result and reason code against synthetic fixture.
- gap: assert exact result and reason code against synthetic fixture.
- rollover: assert exact result and reason code against synthetic fixture.
- same-bar timing: assert exact result and reason code against synthetic fixture.
- EQ exact: assert exact result and reason code against synthetic fixture.
- stable ID: assert exact result and reason code against synthetic fixture.
- parity with inherited detector: assert exact result and reason code against synthetic fixture.

- JUnit 5 parameterized tests including exact equality, decimal precision, null/invalid inputs and mirrored direction where meaningful. Assert deterministic evidence IDs and reason codes; property tests for prefix invariance (append or change future observations and compare earlier decisions byte-for-byte).
- Integration: Spring Boot configuration binding and invalid-config startup failure; deterministic clock, in-memory journal plus PostgreSQL/TimescaleDB adapter integration using Testcontainers where available; simulated IBKR event feed only for execution-facing tests. Test concurrent duplicate deliveries, correction and replay after checkpoint.
- TA4J adapter parity against a pure BigDecimal oracle; ensure no series access after as-of maximum index. Run the same domain event handler in batch and incremental replay, compare events, state and decisions. Target >=80% core coverage; branch coverage >=90% for critical boundary/risk code.
- Acceptance: disabled adapter produces zero changes to existing strategy intents; opt-in adapter with equivalent legacy settings must match reference fixture outputs. No source chart invented. Test a synthetic fixture and one licensed reproducible historical sample before promotion.

### 10.2 Twenty backtesting experiments

All experiments are designs, not executed performance claims. Compare one changed factor at a time against the inherited standalone baseline on the same instrument, time interval, capital/risk budget, model and costs. Infrastructure components use downstream strategy results plus correctness/latency metrics; diagnostic unsafe variants are offline negative controls, never live configurations. Use 3–5 years of timestamped contract-level data when available; separate GC/MGC and NQ/MNQ, instrument roll, liquidity and market/session regimes. Chronological 9-month train / 3-month validation / 6-month test with 6-month step; purge overlapping positions and embargo overlapping feature/label horizons. Reserve untouched final holdout. Freeze parameters before each OOS fold. Report trade count, net expectancy, PF, drawdown, Sharpe/Sortino with explicit sampling, MAE/MFE, realized R, turnover, fill rate, reject reason distribution, latency and clustered confidence intervals; portfolio exposures and correlation where applicable. Report inconclusive results when power insufficient, multiplicity-adjust exploratory tests, no optimization on test set. Promotion requires causal/replay parity, acceptable predeclared drawdown and positive robust net expectancy after realistic costs; no automatic live promotion.

| ID | Experimental factor | Evaluation |
|---:|---|---|
| 01 | generic vs strict closure | Compare with unchanged baseline; report net results and causal/replay parity. |
| 02 | strict vs 1-tick gate | Compare with unchanged baseline; report net results and causal/replay parity. |
| 03 | 1 vs 2 tick gate | Compare with unchanged baseline; report net results and causal/replay parity. |
| 04 | rolling extreme 6 vs 12 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 05 | rolling extreme 24 vs 12 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 06 | confirmed swing location vs rolling | Compare with unchanged baseline; report net results and causal/replay parity. |
| 07 | session extreme vs rolling | Compare with unchanged baseline; report net results and causal/replay parity. |
| 08 | HTF liquidity vs rolling | Compare with unchanged baseline; report net results and causal/replay parity. |
| 09 | location disabled ablation | Compare with unchanged baseline; report net results and causal/replay parity. |
| 10 | EQ vs 0.618 entry | Compare with unchanged baseline; report net results and causal/replay parity. |
| 11 | 0.705 vs EQ | Compare with unchanged baseline; report net results and causal/replay parity. |
| 12 | FVG intersection vs EQ | Compare with unchanged baseline; report net results and causal/replay parity. |
| 13 | CISD confirmation vs resting limit | Compare with unchanged baseline; report net results and causal/replay parity. |
| 14 | protected swing off/on | Compare with unchanged baseline; report net results and causal/replay parity. |
| 15 | SMT off/on | Compare with unchanged baseline; report net results and causal/replay parity. |
| 16 | ordered momentum off/on | Compare with unchanged baseline; report net results and causal/replay parity. |
| 17 | H1/M5 vs H4/M15 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 18 | M15/M1 vs H1/M5 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 19 | one vs two eligible parent windows | Compare with unchanged baseline; report net results and causal/replay parity. |
| 20 | cost and ambiguous intrabar stress | Compare with unchanged baseline; report net results and causal/replay parity. |

## 11. Cost model

The component does not own fees or risk sizing (orchestrator delegates to existing portfolio-risk service). Use actual instrument tick q, point value PV, quantity n (integer), dated broker/exchange/regulatory fees and currency conversion. For a long/short with direction s=+1/-1, signed gross P&L = s*(exit-entry)*PV*n; net = gross - commissions - fees - additional financing/roll costs where applicable. Bid/ask, trade-through and modeled slippage belong in executable fill prices; never subtract them twice. Estimated round-trip cost per contract = feeEntry+feeExit + (spreadTicks+entrySlipTicks+exitSlipTicks)*q*PV if estimate uses reference mid prices. Planned risk = abs(entry-stop)*PV + estimated costs; net reward = abs(target-entry)*PV - estimated costs. Reject nonpositive risk/target, off-side stop, missing instrument metadata; gaps may exceed stop risk. Use BigDecimal DECIMAL128, tick snapping toward conservative feasible execution and integer contract flooring. Market orders eligible at next actual open after availability; resting limits must exist before touch, require trade-through/queue-aware fill, partials only with modeled liquidity. OHLC simultaneous stop/target ambiguity defaults STOP_FIRST; tick replay preferred. Stress 0/1/2/4/8 ticks per side, fee doubling, spread widening, halt/reopen gaps, latency and missing data. Document any change to native default (e.g. Jdub 2 ticks vs other profile 1) as experiment, not global override.

## 12. Non-goals

- No modification of existing specifications; no automated live trade, broker configuration, or profit guarantee.
- No duplicate detector where an inherited contract already exists; no future bars, historical hindsight, synthetic fill fabrication or unverified price examples.
- No independent research result is claimed. Component is not universal trade permission; strategy-specific filters and portfolio risk remain separate.
- No hard-coded inference of source presenter thresholds, private rules or exact chart values.

## 13. Source references and limitations

JadeCap https://www.youtube.com/watch?v=QIIhBtiGhEc — approximate 01:32 outside definition, 02:35 internal structure, 05:10 entry, 12:20 invalidation. Mulham https://www.youtube.com/watch?v=maK6qGILWcY 02:46–04:49 and 06:25–07:49. Inherited JadeCapOutsideBarStrategy-Specification.md §4–7, DirectionalCandleComponent-Specification.md.

Reviewed current Library specifications for the eleven strategies, latest Fractal Model v0.6, Protected Swing, SMT, PSP, POI, PositionalEntry, SessionVwapDeviation, WickRectangle, DirectionalCandle, FibonacciRetracement, HighProbabilityRange, WeaknessStrength and PricePosition. Source attribution/timestamps are carried forward from those files; original video frames, full captions and exchange/broker/TA4J documentation were not independently reverified for this extraction. Original analyses have varying transcript and chart limitations. All charts here are synthetic. No Java compilation or historical backtests were performed. Engineering defaults remain hypotheses. Existing files are preserved.

