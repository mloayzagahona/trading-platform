# Engulfing Candle — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Default:** disabled | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, BigDecimal, TTFM 2027 v0.7, IBKR adapter.  
**Notation:** S = source concept as reported in existing analysis; I = inherited specification contract; E = proposed engineering formalization; P = optional research variant. MUST denotes software acceptance requirements, not proven trading edge.

## 1. Purpose and scope

Extract the existing pattern detector, including all four grouping variants and three zone modes. S: opposing candle engulfment in a fresh displacement leg. E: deterministic envelope and ratio tests. Detector emits geometry only, never fresh BOS or order permission.

Existing strategy and component specifications MUST remain unchanged. This independent document is additive; legacy paths are authoritative until adapter parity is demonstrated. No live enablement.

## 2. Model overview

Completed decimal candle series → Engulfing → strategy adapter → FreshStructure/POI validation by strategy. Engulfing does not depend on FreshStructure or POI.

```text
Bull: opposing body [2400,2402]  → rising body [2400,2403]
Bear: opposing body [2400,2402]  → falling body [2399,2402]
      opposing body zone fixed; wick extensions depend on selected mode.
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
    engulfing-candle:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      types: [SINGLE_TO_SINGLE]
      predicate: STRICT_BODY
      zone-mode: BODY_ONLY
      minimum-body-ratio: "1.0"
      maximum-group-size: 3
      allow-doji: false
```

All additions are proposed except explicitly inherited defaults. Bind using validated Spring Boot configuration properties; reject missing required values, invalid enums, contradictory flags, negative tick/duration/count values, unsupported calendars/timeframes and decimal ratios outside their defined domain (do not parse monetary values as double). Component keys are separate from native strategy keys. Consumer activation must be explicit and versioned; enabling the component does not activate a strategy. Orchestrator decision-mode SHADOW is non-executing; component BACKTEST_ONLY limits environment, not decision mode. Avoid silent fallback.

## 4. Definitions and formal rules

For bar i, body lower b=min(O,C), upper a=max(O,C), direction sign(C-O). For contiguous opposing group A and directional group B, define envelope [lA,hA]=[min b,max a], similarly B. All members must share the relevant nonzero sign. Bullish strict: first B open <= lA and last B close > hA; bearish strict: first B open >= hA and last B close < lA. CLOSE_ONLY drops first-open constraint; FULL_RANGE (new experimental predicate) requires B high >= A high and B low <= A low plus directional final close beyond opposing body. Ratio (hB-lB)/(hA-lA) >= configured minimum; zero denominator invalid. SINGLE_TO_SINGLE, SINGLE_TO_MULTIPLE, MULTIPLE_TO_SINGLE, MULTIPLE_TO_MULTIPLE enumerate group lengths (1,1), (1,2..N), (2..N,1), (2..N,2..N) where tuple is (directional count, opposing count). BODY_ONLY=[lA,hA]; BODY_TO_EXTREME long=[min low A,hA], short=[lA,max high A]; FULL_RANGE=[min low A,max high A]. Pattern extremes cover both groups. Example opposing O=2402 C=2400 H=2403 L=2399; bullish O=2400 C=2403 H=2404 L=2399.5 passes ratio 1.5; zones [2400,2402], [2399,2402], [2399,2403]. Mirror by negating prices around a constant.

Common causal convention: bar interval [start,end); end is event time, availableAt is when finalized evidence is received (including all dependencies); use only availableAt <= decisionTime and deterministic event sequence for ties. Validate H>=max(O,C), L<=min(O,C), H>=L, finite decimal values, nonnegative V, positive tick size, identity/contract consistency. Missing is not neutral or false evidence. Historical queries use versioned snapshots, not current mutable state. Prices/ticks use BigDecimal compareTo, not equals or double; exact additions/multiplications, DECIMAL128 for nonterminating division, explicit rounding at execution boundary. Time values use Instant, exchange zone calendar and monotonic sequence.

## 5. Stage requirements

1. Validate complete bars, same instrument/contract/timeframe, adjacency and nonzero body.
2. Enumerate suffix group lengths ending at latest available bar, no future bars.
3. Compute envelopes with BigDecimal, apply predicate and ratio using multiplication to avoid rounded threshold decisions.
4. Freeze evidence and zone, stable ID including type, candle IDs, mode, config revision.
5. Return all matches in stable order, do not select arbitrary winner. Consumer selects one zone per structure by native ranking.
6. Strategy links to confirmed BOS displacement leg and rejects prior mitigation; monitor subsequent touches using existing POI lifecycle; never mutate pattern range.

Persist evidence with contract, timeframe/profile, source IDs, configuration/data/calendar revisions, availableAt, sequence, reason codes and stable ID derived from canonical serialized identity. Distinguish observed event time from availability. When validation fails, produce a typed unavailable/rejected reason rather than pretending evidence exists. Fail closed for required inputs. Do not change existing order eligibility, stops, targets, or risk limits.

## 6. State machine

```mermaid
stateDiagram-v2
 WAITING --> EVALUATING: completed bar
 EVALUATING --> DETECTED: predicate passes
 EVALUATING --> REJECTED: invalid or no match
 DETECTED --> PUBLISHED: immutable evidence
 PUBLISHED --> WAITING: next bar
 REJECTED --> WAITING
```

State partition by contract, profile/anchor and applicable generation; append immutable transitions with monotonic sequence. Terminal evidence is retained for historical audit; processing the same event twice is idempotent. Recovery replays from a checkpoint; prefix invariance forbids retrospectively changing previously emitted decisions. For simultaneous expiry/invalidation and a new intent, invalidation wins; existing working executions follow recorded broker/market sequence.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Illustrative Java 21 contracts use existing shared Direction, Timeframe, MarketContext, Bar and BrokerEvent types; do not create duplicate domain classes. Split public types into files. No repository compilation performed.

```java
public enum EngulfingPatternType {
 SINGLE_TO_SINGLE, SINGLE_TO_MULTIPLE, MULTIPLE_TO_SINGLE, MULTIPLE_TO_MULTIPLE
}
public enum EngulfingZoneMode { BODY_ONLY, BODY_TO_EXTREME, FULL_RANGE }
public record EngulfingPattern(
 String id, String instrument, Timeframe timeframe,
 Instant availableAt, Direction direction, EngulfingPatternType type,
 List<String> engulfedCandleIds, List<String> engulfingCandleIds,
 BigDecimal zoneHigh, BigDecimal zoneLow,
 BigDecimal patternHigh, BigDecimal patternLow) {
 public EngulfingPattern {
  engulfedCandleIds=List.copyOf(engulfedCandleIds);
  engulfingCandleIds=List.copyOf(engulfingCandleIds);
 }
}
public interface EngulfingCandleComponent {
 List<EngulfingPattern> detect(MarketContext context);
}
```

Maven module: `trading-component-engulfing-candle` (or application coordination module for orchestrator); depend on existing domain SPI, never on strategy implementations. Keep pure domain logic independent of Spring. Adapter binds typed configuration via @ConfigurationProperties and validates via Jakarta Validation/custom cross-field validator; inject exchange calendar, clock/event journal and applicable upstream ports. Use immutable records and defensive copies. TA4J BarSeries backed by decimal Num factory pinned to project version; adapter reads exact decimal value without binary floating-point conversion and only up to latest available index. For non-indicator services TA4J is an input adapter only, not a second implementation. Use custom causal indicator/RULE where TA4J lacks required semantics. Existing execution simulator, not a generic TA4J backtest fill assumption, handles orders.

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

Native Gold Engulfing; Directional and JadeCap may log overlapping geometry without replacing strict outside closure; other strategies use optional context only, never duplicate order for the same pattern.

| # | Existing strategy | Native context (non-exhaustive) | Integration contract |
|---:|---|---|---|
| 01 | TTFM 2026 | D1 and native nested fractal | Optional pattern feature |
| 02 | TTFM 2027 v0.7 | D1 and native wick-confirmation hierarchy | Optional setup evidence; no wick override |
| 03 | TTFM Scalping v0.3 | H1/M15/M1; 09:30–12:00 ET research window | Optional LTF confirmation research |
| 04 | TTFM Weekly Expansion | W1/D1 and native refinement | Optional daily candle feature |
| 05 | TTFM Asia Session | D1/H1 or H4/M15; 18:00–00:00 ET research window | Optional H4/M15 evidence |
| 06 | JadeCap Outside Bar | H1/M5 baseline; native next-parent window | Observe overlap, keep outside closure |
| 07 | Jdub EMA VWAP | D1/M5/M1; cash anchor and OR | Optional retest candle feature |
| 08 | Mulham Gold VWAP | M15/M1; exchange VWAP anchor | Optional rejection candle feature only |
| 09 | Mulham Gold Engulfing | H1/M5 baseline; native alternatives | Native detector, zone passed to POI |
| 10 | Mulham Range Scalping | M15/M1; native range and rectangle rules | Optional strength feature |
| 11 | Mulham Directional Candle | D1/H1, H4/M15, H1/M5, M15/M1 | Optional body geometry; no momentum substitute |

All optional features default off; profile-native rules and risk remain authoritative. TTFM 2027 v0.7 and Scalping v0.3 take precedence over their older drafts for their own strategy requirements. Fractal Model v0.6 remains a reusable detector. ProtectedSwing invalidation and POI lifecycle remain independent. SMT and PSP are evidence, not permission; missing correlated data never passes a required filter. PositionalEntry remains a separate entry policy. No circular dependencies: normalize at downstream adapters, not by adding references from upstream detectors to consumers.

## 9. Decisions and open items

- FULL_RANGE predicate is not the same as FULL_RANGE zone; doji disabled; whether patternHigh/Low in legacy implementation covers both groups must be parity-tested before adoption.
- Confirm repository package names and existing interfaces before implementation; these contracts are not a code migration.
- Validate actual exchange schedules, contract metadata, fee versions and market-data completeness per deployment. No hard-coded broker prices.
- Resolve conflicting native settings per profile rather than changing global defaults. Capture decision log and backwards-compatibility fixtures.
- Gate any live activation on separate user approval, broker reconciliation, paper testing and backtesting results; v0.1 is research only.

## 10. Test and validation plan

### 10.1 Unit and integration tests

- long/short mirror: assert exact result and reason code against synthetic fixture.
- close equality fails: assert exact result and reason code against synthetic fixture.
- opening equality passes: assert exact result and reason code against synthetic fixture.
- doji: assert exact result and reason code against synthetic fixture.
- malformed OHLC: assert exact result and reason code against synthetic fixture.
- four group types: assert exact result and reason code against synthetic fixture.
- each zone mode: assert exact result and reason code against synthetic fixture.
- zero denominator: assert exact result and reason code against synthetic fixture.
- ratio equality: assert exact result and reason code against synthetic fixture.
- gaps: assert exact result and reason code against synthetic fixture.
- stable ordering: assert exact result and reason code against synthetic fixture.
- no preactivation POI touch: assert exact result and reason code against synthetic fixture.

- JUnit 5 parameterized tests including exact equality, decimal precision, null/invalid inputs and mirrored direction where meaningful. Assert deterministic evidence IDs and reason codes; property tests for prefix invariance (append or change future observations and compare earlier decisions byte-for-byte).
- Integration: Spring Boot configuration binding and invalid-config startup failure; deterministic clock, in-memory journal plus PostgreSQL/TimescaleDB adapter integration using Testcontainers where available; simulated IBKR event feed only for execution-facing tests. Test concurrent duplicate deliveries, correction and replay after checkpoint.
- TA4J adapter parity against a pure BigDecimal oracle; ensure no series access after as-of maximum index. Run the same domain event handler in batch and incremental replay, compare events, state and decisions. Target >=80% core coverage; branch coverage >=90% for critical boundary/risk code.
- Acceptance: disabled adapter produces zero changes to existing strategy intents; opt-in adapter with equivalent legacy settings must match reference fixture outputs. No source chart invented. Test a synthetic fixture and one licensed reproducible historical sample before promotion.

### 10.2 Twenty backtesting experiments

All experiments are designs, not executed performance claims. Compare one changed factor at a time against the inherited standalone baseline on the same instrument, time interval, capital/risk budget, model and costs. Infrastructure components use downstream strategy results plus correctness/latency metrics; diagnostic unsafe variants are offline negative controls, never live configurations. Use 3–5 years of timestamped contract-level data when available; separate GC/MGC and NQ/MNQ, instrument roll, liquidity and market/session regimes. Chronological 9-month train / 3-month validation / 6-month test with 6-month step; purge overlapping positions and embargo overlapping feature/label horizons. Reserve untouched final holdout. Freeze parameters before each OOS fold. Report trade count, net expectancy, PF, drawdown, Sharpe/Sortino with explicit sampling, MAE/MFE, realized R, turnover, fill rate, reject reason distribution, latency and clustered confidence intervals; portfolio exposures and correlation where applicable. Report inconclusive results when power insufficient, multiplicity-adjust exploratory tests, no optimization on test set. Promotion requires causal/replay parity, acceptable predeclared drawdown and positive robust net expectancy after realistic costs; no automatic live promotion.

| ID | Experimental factor | Evaluation |
|---:|---|---|
| 01 | single vs all groups | Compare with unchanged baseline; report net results and causal/replay parity. |
| 02 | single-to-multiple only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 03 | multiple-to-single only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 04 | multiple-to-multiple only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 05 | strict vs close-only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 06 | strict vs full-range | Compare with unchanged baseline; report net results and causal/replay parity. |
| 07 | ratio 1 vs 1.5 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 08 | ratio 1 vs 2 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 09 | max group 2 vs 3 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 10 | body vs body-to-extreme | Compare with unchanged baseline; report net results and causal/replay parity. |
| 11 | body vs full-range | Compare with unchanged baseline; report net results and causal/replay parity. |
| 12 | origin vs internal location | Compare with unchanged baseline; report net results and causal/replay parity. |
| 13 | fresh BOS required vs geometry only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 14 | first touch vs later touch | Compare with unchanged baseline; report net results and causal/replay parity. |
| 15 | MSS vs LTF engulf confirmation | Compare with unchanged baseline; report net results and causal/replay parity. |
| 16 | H1/M5 vs M15/M1 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 17 | H4/M15 vs H1/M5 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 18 | GC vs MGC | Compare with unchanged baseline; report net results and causal/replay parity. |
| 19 | cost stress by zone width | Compare with unchanged baseline; report net results and causal/replay parity. |
| 20 | walk-forward grouped pattern stability | Compare with unchanged baseline; report net results and causal/replay parity. |

## 11. Cost model

The component does not own fees or risk sizing (orchestrator delegates to existing portfolio-risk service). Use actual instrument tick q, point value PV, quantity n (integer), dated broker/exchange/regulatory fees and currency conversion. For a long/short with direction s=+1/-1, signed gross P&L = s*(exit-entry)*PV*n; net = gross - commissions - fees - additional financing/roll costs where applicable. Bid/ask, trade-through and modeled slippage belong in executable fill prices; never subtract them twice. Estimated round-trip cost per contract = feeEntry+feeExit + (spreadTicks+entrySlipTicks+exitSlipTicks)*q*PV if estimate uses reference mid prices. Planned risk = abs(entry-stop)*PV + estimated costs; net reward = abs(target-entry)*PV - estimated costs. Reject nonpositive risk/target, off-side stop, missing instrument metadata; gaps may exceed stop risk. Use BigDecimal DECIMAL128, tick snapping toward conservative feasible execution and integer contract flooring. Market orders eligible at next actual open after availability; resting limits must exist before touch, require trade-through/queue-aware fill, partials only with modeled liquidity. OHLC simultaneous stop/target ambiguity defaults STOP_FIRST; tick replay preferred. Stress 0/1/2/4/8 ticks per side, fee doubling, spread widening, halt/reopen gaps, latency and missing data. Document any change to native default (e.g. Jdub 2 ticks vs other profile 1) as experiment, not global override.

## 12. Non-goals

- No modification of existing specifications; no automated live trade, broker configuration, or profit guarantee.
- No duplicate detector where an inherited contract already exists; no future bars, historical hindsight, synthetic fill fabrication or unverified price examples.
- No independent research result is claimed. Component is not universal trade permission; strategy-specific filters and portfolio risk remain separate.
- No hard-coded inference of source presenter thresholds, private rules or exact chart values.

## 13. Source references and limitations

Mulham Trading https://www.youtube.com/watch?v=aPSgyUgqw64 — 02:43 engulfing, 09:59 body emphasis, 12:36 wick extension, 13:28–14:53 multi-candle variation. Inherited MulhamGoldEngulfingStrategy-Specification.md §3–7; POI, DirectionalCandle and JadeCap specifications.

Reviewed current Library specifications for the eleven strategies, latest Fractal Model v0.6, Protected Swing, SMT, PSP, POI, PositionalEntry, SessionVwapDeviation, WickRectangle, DirectionalCandle, FibonacciRetracement, HighProbabilityRange, WeaknessStrength and PricePosition. Source attribution/timestamps are carried forward from those files; original video frames, full captions and exchange/broker/TA4J documentation were not independently reverified for this extraction. Original analyses have varying transcript and chart limitations. All charts here are synthetic. No Java compilation or historical backtests were performed. Engineering defaults remain hypotheses. Existing files are preserved.

