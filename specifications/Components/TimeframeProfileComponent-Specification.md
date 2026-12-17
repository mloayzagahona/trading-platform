# Timeframe Profile — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Default:** disabled | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, BigDecimal, TTFM 2027 v0.7, IBKR adapter.  
**Notation:** S = source concept as reported in existing analysis; I = inherited specification contract; E = proposed engineering formalization; P = optional research variant. MUST denotes software acceptance requirements, not proven trading edge.

## 1. Purpose and scope

Proposed calendar-aware multi-timeframe aggregation and as-of alignment contract. Extracts common mechanics without changing the native strategy profiles. Timeframe names are not fixed wall-time durations for D1/W1. No bias or pattern detection.

Existing strategy and component specifications MUST remain unchanged. This independent document is additive; legacy paths are authoritative until adapter parity is demonstrated. No live enablement.

## 2. Model overview

TradingSession + immutable canonical market data → TimeframeProfile → TA4J series → all detectors. No dependencies on strategies or orchestration.

```text
M1: |  :30 | :31 | :32 | :33 | :34 | :35 | :36 |
M5: |---------- parent -----------| closed at :35
                                     received :35:02
                                     next eligible child starts :36
No constituent reused as subsequent confirmation.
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
    timeframe-profile:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      canonical: M1
      gap-policy: UNAVAILABLE
      truncated-setup-bars: REJECT
      profiles:
        daily-hourly: [D1, H1]
        four-hour-fifteen: [H4, M15]
        hourly-five: [H1, M5]
        fifteen-one: [M15, M1]
        weekly-daily: [W1, D1]
        ttfm-scalping: [H1, M15, M1]
        jdub: [D1, M5, M1]
        engulfing-nested: [D1, H4, M15]
```

All additions are proposed except explicitly inherited defaults. Bind using validated Spring Boot configuration properties; reject missing required values, invalid enums, contradictory flags, negative tick/duration/count values, unsupported calendars/timeframes and decimal ratios outside their defined domain (do not parse monetary values as double). Component keys are separate from native strategy keys. Consumer activation must be explicit and versioned; enabling the component does not activate a strategy. Orchestrator decision-mode SHADOW is non-executing; component BACKTEST_ONLY limits environment, not decision mode. Avoid silent fallback.

## 4. Definitions and formal rules

For calendar-defined parent interval P=[a,b), aggregate complete constituent bars i whose intervals partition eligible P (scheduled closure is not a missing bar). O=first O, H=max H, L=min L, C=last C, V=sum V; all decimal. availableAt(P)=max(b, all child availableAt, finalization event). Parent can be read at t only if availableAt<=t. For action strictly subsequent to parent, require child.start >= parent.end AND child.start >= parent.availableAt (or explicit event sequence at same boundary); do not reuse final constituent. Child ending same timestamp may contribute to parent but not post-parent confirmation. Intraday anchors are calendar/profile-defined; D1 trading date, W1 exchange week. Example 09:30–09:35 M5 from 5 M1 bars, close received 09:35:02: 09:35 M1 open already passed; next eligible execution is next actual open after decision. If H1 covers market closure, only use as setup if complete under native rules, never fill artificial bars.

Common causal convention: bar interval [start,end); end is event time, availableAt is when finalized evidence is received (including all dependencies); use only availableAt <= decisionTime and deterministic event sequence for ties. Validate H>=max(O,C), L<=min(O,C), H>=L, finite decimal values, nonnegative V, positive tick size, identity/contract consistency. Missing is not neutral or false evidence. Historical queries use versioned snapshots, not current mutable state. Prices/ticks use BigDecimal compareTo, not equals or double; exact additions/multiplications, DECIMAL128 for nonterminating division, explicit rounding at execution boundary. Time values use Instant, exchange zone calendar and monotonic sequence.

## 5. Stage requirements

1. Validate profile descending timeframe order, compatible anchors and contract calendar. Preserve existing native timeframe IDs as aliases via adapter.
2. Validate canonical bars (identity, sequence, OHLC, nonnegative volume), retain revisions and event times.
3. Aggregate per interval; explicit COMPLETE, TRUNCATED, MISSING, CORRECTED states; no forward-fill. Partial intervals can be risk observations but not setup evidence by default.
4. Build immutable indexed TA4J series per timeframe from complete bars. Expose as-of window with bounded maximum index.
5. Synchronize correlated instruments through common watermark and per-contract schedule; no nearest future match; stale/missing required evidence fails closed.
6. Corrections rebuild affected descendants with revision lineage; historical decision ledger immutable; defer live orders when replay incomplete.

Persist evidence with contract, timeframe/profile, source IDs, configuration/data/calendar revisions, availableAt, sequence, reason codes and stable ID derived from canonical serialized identity. Distinguish observed event time from availability. When validation fails, produce a typed unavailable/rejected reason rather than pretending evidence exists. Fail closed for required inputs. Do not change existing order eligibility, stops, targets, or risk limits.

## 6. State machine

```mermaid
stateDiagram-v2
 COLLECTING --> COMPLETE: coverage and close
 COLLECTING --> MISSING: gap at watermark
 COLLECTING --> TRUNCATED: shortened interval
 COMPLETE --> PUBLISHED: available
 MISSING --> REBUILDING: correction
 PUBLISHED --> REBUILDING: correction
 REBUILDING --> COMPLETE
```

State partition by contract, profile/anchor and applicable generation; append immutable transitions with monotonic sequence. Terminal evidence is retained for historical audit; processing the same event twice is idempotent. Recovery replays from a checkpoint; prefix invariance forbids retrospectively changing previously emitted decisions. For simultaneous expiry/invalidation and a new intent, invalidation wins; existing working executions follow recorded broker/market sequence.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Illustrative Java 21 contracts use existing shared Direction, Timeframe, MarketContext, Bar and BrokerEvent types; do not create duplicate domain classes. Split public types into files. No repository compilation performed.

```java
public record TimeframeProfile(String id, List<Timeframe> orderedFrames,
 String anchorPolicy, String version) {
 public TimeframeProfile { orderedFrames=List.copyOf(orderedFrames); }
}
public record CandleWindow(String contractId, Timeframe timeframe, Instant start,
 Instant end, Instant availableAt, BigDecimal open, BigDecimal high,
 BigDecimal low, BigDecimal close, BigDecimal volume,
 String quality, List<String> childIds) {
 public CandleWindow { childIds=List.copyOf(childIds); }
}
public interface TimeframeProfileComponent {
 Optional<CandleWindow> latestComplete(String contractId, Timeframe timeframe, Instant asOf);
 List<CandleWindow> history(String contractId, Timeframe timeframe, Instant asOf, int limit);
 boolean subsequent(CandleWindow parent, CandleWindow child);
}
```

Maven module: `trading-component-timeframe-profile` (or application coordination module for orchestrator); depend on existing domain SPI, never on strategy implementations. Keep pure domain logic independent of Spring. Adapter binds typed configuration via @ConfigurationProperties and validates via Jakarta Validation/custom cross-field validator; inject exchange calendar, clock/event journal and applicable upstream ports. Use immutable records and defensive copies. TA4J BarSeries backed by decimal Num factory pinned to project version; adapter reads exact decimal value without binary floating-point conversion and only up to latest available index. For non-indicator services TA4J is an input adapter only, not a second implementation. Use custom causal indicator/RULE where TA4J lacks required semantics. Existing execution simulator, not a generic TA4J backtest fill assumption, handles orders.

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

All 11 use native profile mappings; only normalize time identity and availability. TTFM 2027 v0.7 overrides old strategy requirements; Scalping v0.3 controls its profiles; do not replace with directional candle alternatives.

| # | Existing strategy | Native context (non-exhaustive) | Integration contract |
|---:|---|---|---|
| 01 | TTFM 2026 | D1 and native nested fractal | Native bias and nested confirmation |
| 02 | TTFM 2027 v0.7 | D1 and native wick-confirmation hierarchy | Native wick and entry levels |
| 03 | TTFM Scalping v0.3 | H1/M15/M1; 09:30–12:00 ET research window | Native H1/M15/M1 |
| 04 | TTFM Weekly Expansion | W1/D1 and native refinement | Native W1/D1 |
| 05 | TTFM Asia Session | D1/H1 or H4/M15; 18:00–00:00 ET research window | Native daily/hourly and H4/M15 |
| 06 | JadeCap Outside Bar | H1/M5 baseline; native next-parent window | Native H1/M5 and replay |
| 07 | Jdub EMA VWAP | D1/M5/M1; cash anchor and OR | Native daily/M5/M1 |
| 08 | Mulham Gold VWAP | M15/M1; exchange VWAP anchor | Native M15/M1 |
| 09 | Mulham Gold Engulfing | H1/M5 baseline; native alternatives | Native H1/M5 plus alternatives |
| 10 | Mulham Range Scalping | M15/M1; native range and rectangle rules | Native M15/M1 plus alternatives |
| 11 | Mulham Directional Candle | D1/H1, H4/M15, H1/M5, M15/M1 | Native four pairs |

All optional features default off; profile-native rules and risk remain authoritative. TTFM 2027 v0.7 and Scalping v0.3 take precedence over their older drafts for their own strategy requirements. Fractal Model v0.6 remains a reusable detector. ProtectedSwing invalidation and POI lifecycle remain independent. SMT and PSP are evidence, not permission; missing correlated data never passes a required filter. PositionalEntry remains a separate entry policy. No circular dependencies: normalize at downstream adapters, not by adding references from upstream detectors to consumers.

## 9. Decisions and open items

- Profile aliasing and H4 anchor must be checked against existing repository; same-timestamp sequencing must be captured in feed. Actual trading date calendar is prerequisite.
- Confirm repository package names and existing interfaces before implementation; these contracts are not a code migration.
- Validate actual exchange schedules, contract metadata, fee versions and market-data completeness per deployment. No hard-coded broker prices.
- Resolve conflicting native settings per profile rather than changing global defaults. Capture decision log and backwards-compatibility fixtures.
- Gate any live activation on separate user approval, broker reconciliation, paper testing and backtesting results; v0.1 is research only.

## 10. Test and validation plan

### 10.1 Unit and integration tests

- five-child aggregation: assert exact result and reason code against synthetic fixture.
- high low order: assert exact result and reason code against synthetic fixture.
- zero volume: assert exact result and reason code against synthetic fixture.
- missing middle: assert exact result and reason code against synthetic fixture.
- delayed child: assert exact result and reason code against synthetic fixture.
- parent same-close: assert exact result and reason code against synthetic fixture.
- scheduled halt: assert exact result and reason code against synthetic fixture.
- truncation: assert exact result and reason code against synthetic fixture.
- D1/W1 trading date: assert exact result and reason code against synthetic fixture.
- DST: assert exact result and reason code against synthetic fixture.
- stale cross-market: assert exact result and reason code against synthetic fixture.
- correction: assert exact result and reason code against synthetic fixture.
- prefix invariance: assert exact result and reason code against synthetic fixture.

- JUnit 5 parameterized tests including exact equality, decimal precision, null/invalid inputs and mirrored direction where meaningful. Assert deterministic evidence IDs and reason codes; property tests for prefix invariance (append or change future observations and compare earlier decisions byte-for-byte).
- Integration: Spring Boot configuration binding and invalid-config startup failure; deterministic clock, in-memory journal plus PostgreSQL/TimescaleDB adapter integration using Testcontainers where available; simulated IBKR event feed only for execution-facing tests. Test concurrent duplicate deliveries, correction and replay after checkpoint.
- TA4J adapter parity against a pure BigDecimal oracle; ensure no series access after as-of maximum index. Run the same domain event handler in batch and incremental replay, compare events, state and decisions. Target >=80% core coverage; branch coverage >=90% for critical boundary/risk code.
- Acceptance: disabled adapter produces zero changes to existing strategy intents; opt-in adapter with equivalent legacy settings must match reference fixture outputs. No source chart invented. Test a synthetic fixture and one licensed reproducible historical sample before promotion.

### 10.2 Twenty backtesting experiments

All experiments are designs, not executed performance claims. Compare one changed factor at a time against the inherited standalone baseline on the same instrument, time interval, capital/risk budget, model and costs. Infrastructure components use downstream strategy results plus correctness/latency metrics; diagnostic unsafe variants are offline negative controls, never live configurations. Use 3–5 years of timestamped contract-level data when available; separate GC/MGC and NQ/MNQ, instrument roll, liquidity and market/session regimes. Chronological 9-month train / 3-month validation / 6-month test with 6-month step; purge overlapping positions and embargo overlapping feature/label horizons. Reserve untouched final holdout. Freeze parameters before each OOS fold. Report trade count, net expectancy, PF, drawdown, Sharpe/Sortino with explicit sampling, MAE/MFE, realized R, turnover, fill rate, reject reason distribution, latency and clustered confidence intervals; portfolio exposures and correlation where applicable. Report inconclusive results when power insufficient, multiplicity-adjust exploratory tests, no optimization on test set. Promotion requires causal/replay parity, acceptable predeclared drawdown and positive robust net expectancy after realistic costs; no automatic live promotion.

| ID | Experimental factor | Evaluation |
|---:|---|---|
| 01 | D1/H1 vs H4/M15 directional | Compare with unchanged baseline; report net results and causal/replay parity. |
| 02 | H1/M5 vs M15/M1 directional | Compare with unchanged baseline; report net results and causal/replay parity. |
| 03 | H1/M15/M1 scalping vs parent control | Compare with unchanged baseline; report net results and causal/replay parity. |
| 04 | D1/H4/M15 nested vs H1/M5 engulfing | Compare with unchanged baseline; report net results and causal/replay parity. |
| 05 | W1/D1 weekly vs native baseline | Compare with unchanged baseline; report net results and causal/replay parity. |
| 06 | M5/M1 Jdub vs native replay | Compare with unchanged baseline; report net results and causal/replay parity. |
| 07 | calendar anchor vs midnight alternative | Compare with unchanged baseline; report net results and causal/replay parity. |
| 08 | session anchored H4 vs wall clock H4 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 09 | completed only vs deliberately leaked diagnostic | Compare with unchanged baseline; report net results and causal/replay parity. |
| 10 | delay 0 vs 2 seconds | Compare with unchanged baseline; report net results and causal/replay parity. |
| 11 | delay 30 seconds | Compare with unchanged baseline; report net results and causal/replay parity. |
| 12 | missing M1 random stress | Compare with unchanged baseline; report net results and causal/replay parity. |
| 13 | missing clustered bars | Compare with unchanged baseline; report net results and causal/replay parity. |
| 14 | truncated rejection vs explicit policy | Compare with unchanged baseline; report net results and causal/replay parity. |
| 15 | cross-market stale tolerance 0 vs 1 bar | Compare with unchanged baseline; report net results and causal/replay parity. |
| 16 | contract roll reset | Compare with unchanged baseline; report net results and causal/replay parity. |
| 17 | DST spring vs fall | Compare with unchanged baseline; report net results and causal/replay parity. |
| 18 | holiday shorter week | Compare with unchanged baseline; report net results and causal/replay parity. |
| 19 | tick replay vs M1 OHLC ambiguity | Compare with unchanged baseline; report net results and causal/replay parity. |
| 20 | batch vs incremental replay parity | Compare with unchanged baseline; report net results and causal/replay parity. |

## 11. Cost model

The component does not own fees or risk sizing (orchestrator delegates to existing portfolio-risk service). Use actual instrument tick q, point value PV, quantity n (integer), dated broker/exchange/regulatory fees and currency conversion. For a long/short with direction s=+1/-1, signed gross P&L = s*(exit-entry)*PV*n; net = gross - commissions - fees - additional financing/roll costs where applicable. Bid/ask, trade-through and modeled slippage belong in executable fill prices; never subtract them twice. Estimated round-trip cost per contract = feeEntry+feeExit + (spreadTicks+entrySlipTicks+exitSlipTicks)*q*PV if estimate uses reference mid prices. Planned risk = abs(entry-stop)*PV + estimated costs; net reward = abs(target-entry)*PV - estimated costs. Reject nonpositive risk/target, off-side stop, missing instrument metadata; gaps may exceed stop risk. Use BigDecimal DECIMAL128, tick snapping toward conservative feasible execution and integer contract flooring. Market orders eligible at next actual open after availability; resting limits must exist before touch, require trade-through/queue-aware fill, partials only with modeled liquidity. OHLC simultaneous stop/target ambiguity defaults STOP_FIRST; tick replay preferred. Stress 0/1/2/4/8 ticks per side, fee doubling, spread widening, halt/reopen gaps, latency and missing data. Document any change to native default (e.g. Jdub 2 ticks vs other profile 1) as experiment, not global override.

## 12. Non-goals

- No modification of existing specifications; no automated live trade, broker configuration, or profit guarantee.
- No duplicate detector where an inherited contract already exists; no future bars, historical hindsight, synthetic fill fabrication or unverified price examples.
- No independent research result is claimed. Component is not universal trade permission; strategy-specific filters and portfolio risk remain separate.
- No hard-coded inference of source presenter thresholds, private rules or exact chart values.

## 13. Source references and limitations

Engineering proposal. Mulham directional https://www.youtube.com/watch?v=maK6qGILWcY 04:50–06:24 four pairs; engulfing https://www.youtube.com/watch?v=aPSgyUgqw64 00:28, 14:53–17:40; TTFM 2027 https://www.youtube.com/watch?v=vAuxN-hcUcc 00:20; TTFM Scalping https://www.youtube.com/watch?v=eywpZT3z6GQ 00:24. Existing FractalModel v0.6, TTFM 2027 v0.7, Scalping v0.3, Weekly, Asia, JadeCap, all Mulham and Jdub profile specifications.

Reviewed current Library specifications for the eleven strategies, latest Fractal Model v0.6, Protected Swing, SMT, PSP, POI, PositionalEntry, SessionVwapDeviation, WickRectangle, DirectionalCandle, FibonacciRetracement, HighProbabilityRange, WeaknessStrength and PricePosition. Source attribution/timestamps are carried forward from those files; original video frames, full captions and exchange/broker/TA4J documentation were not independently reverified for this extraction. Original analyses have varying transcript and chart limitations. All charts here are synthetic. No Java compilation or historical backtests were performed. Engineering defaults remain hypotheses. Existing files are preserved.

