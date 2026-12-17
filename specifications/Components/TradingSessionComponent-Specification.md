# Trading Session — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Default:** disabled | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, BigDecimal, TTFM 2027 v0.7, IBKR adapter.  
**Notation:** S = source concept as reported in existing analysis; I = inherited specification contract; E = proposed engineering formalization; P = optional research variant. MUST denotes software acceptance requirements, not proven trading edge.

## 1. Purpose and scope

Proposed common exchange-calendar service, extracting session handling already present across the strategies. It distinguishes actual tradable intervals, research windows, trading dates and VWAP anchor IDs. No calendar schedule is asserted as authoritative without a versioned instrument calendar.

Existing strategy and component specifications MUST remain unchanged. This independent document is additive; legacy paths are authoritative until adapter parity is demonstrated. No live enablement.

## 2. Model overview

Versioned exchange calendar and instrument metadata → TradingSession → TimeframeProfile and VWAP. Calendar provider has no dependencies on strategies, indicators or orchestration.

```text
ET: 18:00 [Asia research] 00:00 ─── 09:30 [cash] 16:00 ─ 17:00 [halt] 18:00
      exchange anchor ↑                 cash anchor ↑
Actual tradable intervals are calendar intersections; labels illustrative.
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
    trading-session:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      zone: America/New_York
      calendar-source: VERSIONED_EXCHANGE
      reject-unknown-calendar: true
      windows:
        asia: {start: "18:00", end: "00:00", anchor: EXCHANGE_SESSION}
        cash: {start: "09:30", end: "16:00", anchor: CASH_SESSION}
        scalping: {start: "09:30", end: "12:00", anchor: CASH_SESSION}
        jdub: {start: "09:35", end: "11:30", anchor: CASH_SESSION}
        opening-range: {start: "09:30", end: "09:35", anchor: CASH_SESSION}
      allow-overnight: false
```

All additions are proposed except explicitly inherited defaults. Bind using validated Spring Boot configuration properties; reject missing required values, invalid enums, contradictory flags, negative tick/duration/count values, unsupported calendars/timeframes and decimal ratios outside their defined domain (do not parse monetary values as double). Component keys are separate from native strategy keys. Consumer activation must be explicit and versioned; enabling the component does not activate a strategy. Orchestrator decision-mode SHADOW is non-executing; component BACKTEST_ONLY limits environment, not decision mode. Avoid silent fallback.

## 4. Definitions and formal rules

Represent intervals [start,end) as Instants in UTC and label via IANA zone. Actual tradability T(contract,date) = union of authoritative open intervals minus halts. Research window W = local wall-clock start/end converted using zone rules (end on next local date if <= start), intersect T. Ambiguous DST local time requires explicit offset; nonexistent local time rejects calendar configuration rather than silently shift. Calendar defines tradingDate (e.g. Sunday evening can belong to Monday); do not derive from UTC date. VWAP anchor identity = contract + calendar tradingDate + anchor policy + actual anchor instant + calendar revision. Exchange/cash/Asia anchors have distinct keys. Session high=max available bar highs, low=min lows, close=last available close, volume=sum volumes; prior session levels freeze only after relevant window completed and data available. OR available after completed 5-min range, not simply 09:35 wall clock. Example 09:30 ET is 14:30 UTC in standard time and 13:30 UTC in daylight time; 18:00–00:00 crosses local midnight, ends exclusive.

Common causal convention: bar interval [start,end); end is event time, availableAt is when finalized evidence is received (including all dependencies); use only availableAt <= decisionTime and deterministic event sequence for ties. Validate H>=max(O,C), L<=min(O,C), H>=L, finite decimal values, nonnegative V, positive tick size, identity/contract consistency. Missing is not neutral or false evidence. Historical queries use versioned snapshots, not current mutable state. Prices/ticks use BigDecimal compareTo, not equals or double; exact additions/multiplications, DECIMAL128 for nonterminating division, explicit rounding at execution boundary. Time values use Instant, exchange zone calendar and monotonic sequence.

## 5. Stage requirements

1. Load versioned exchange schedule by contract and date, including holidays, halts, early closes and roll; validate no overlapping or negative intervals.
2. Resolve window and anchor using explicit local date ownership and intersect tradability; do not confuse cash reference with exchange availability.
3. Emit deterministic open/close/anchor-reset events once per identity; schedule boundaries do not imply bar availability.
4. Track running levels only from chronological complete bars fully contained in chosen window; reject partial/gapped levels or flag unavailable.
5. Freeze prior levels upon complete coverage and finalize, keep versions. Distinct windows can overlap without sharing state.
6. On early close clamp entry and flatten policies; risk monitoring remains active while market closed. Missed liquidation reconciled at next executable quote; never fabricate fill.

Persist evidence with contract, timeframe/profile, source IDs, configuration/data/calendar revisions, availableAt, sequence, reason codes and stable ID derived from canonical serialized identity. Distinguish observed event time from availability. When validation fails, produce a typed unavailable/rejected reason rather than pretending evidence exists. Fail closed for required inputs. Do not change existing order eligibility, stops, targets, or risk limits.

## 6. State machine

```mermaid
stateDiagram-v2
 UNKNOWN --> CLOSED: calendar loaded
 CLOSED --> OPEN: actual interval begins
 OPEN --> HALTED: suspension
 HALTED --> OPEN: resume
 OPEN --> CLOSED: interval end
 HALTED --> CLOSED: end
 CLOSED --> UNKNOWN: version unavailable
```

State partition by contract, profile/anchor and applicable generation; append immutable transitions with monotonic sequence. Terminal evidence is retained for historical audit; processing the same event twice is idempotent. Recovery replays from a checkpoint; prefix invariance forbids retrospectively changing previously emitted decisions. For simultaneous expiry/invalidation and a new intent, invalidation wins; existing working executions follow recorded broker/market sequence.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Illustrative Java 21 contracts use existing shared Direction, Timeframe, MarketContext, Bar and BrokerEvent types; do not create duplicate domain classes. Split public types into files. No repository compilation performed.

```java
public record SessionWindow(String id, String contractId, LocalDate tradingDate,
 Instant start, Instant end, String calendarVersion, String anchorPolicy) {}
public record SessionLevels(String windowId, Instant availableAt,
 BigDecimal high, BigDecimal low, BigDecimal close, BigDecimal volume) {}
public interface TradingSessionComponent {
 List<SessionWindow> windows(String contractId, LocalDate tradingDate, String profile);
 boolean tradable(String contractId, Instant asOf);
 Optional<SessionWindow> active(String contractId, String profile, Instant asOf);
 Optional<SessionLevels> previousLevels(String contractId, String profile, Instant asOf);
 Optional<Instant> nextTradableTime(String contractId, Instant asOf);
}
```

Maven module: `trading-component-trading-session` (or application coordination module for orchestrator); depend on existing domain SPI, never on strategy implementations. Keep pure domain logic independent of Spring. Adapter binds typed configuration via @ConfigurationProperties and validates via Jakarta Validation/custom cross-field validator; inject exchange calendar, clock/event journal and applicable upstream ports. Use immutable records and defensive copies. TA4J BarSeries backed by decimal Num factory pinned to project version; adapter reads exact decimal value without binary floating-point conversion and only up to latest available index. For non-indicator services TA4J is an input adapter only, not a second implementation. Use custom causal indicator/RULE where TA4J lacks required semantics. Existing execution simulator, not a generic TA4J backtest fill assumption, handles orders.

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

Native boundary service for all 11, with profile-specific policies unchanged; Jdub cash VWAP, Mulham Gold exchange VWAP, Asia overnight window, TTFM calendar-aware wick and entry cutoffs.

| # | Existing strategy | Native context (non-exhaustive) | Integration contract |
|---:|---|---|---|
| 01 | TTFM 2026 | D1 and native nested fractal | Native trading date/calendar |
| 02 | TTFM 2027 v0.7 | D1 and native wick-confirmation hierarchy | Native daily wick and cutoff |
| 03 | TTFM Scalping v0.3 | H1/M15/M1; 09:30–12:00 ET research window | Native entry window and maintenance |
| 04 | TTFM Weekly Expansion | W1/D1 and native refinement | Native trading week |
| 05 | TTFM Asia Session | D1/H1 or H4/M15; 18:00–00:00 ET research window | Native overnight and two model windows |
| 06 | JadeCap Outside Bar | H1/M5 baseline; native next-parent window | Native next-parent calendar window |
| 07 | Jdub EMA VWAP | D1/M5/M1; cash anchor and OR | Cash anchor, OR, prior cash levels |
| 08 | Mulham Gold VWAP | M15/M1; exchange VWAP anchor | Exchange anchor, stabilized VWAP, native windows |
| 09 | Mulham Gold Engulfing | H1/M5 baseline; native alternatives | Native metals calendar and cutoff |
| 10 | Mulham Range Scalping | M15/M1; native range and rectangle rules | Native window and contract continuity |
| 11 | Mulham Directional Candle | D1/H1, H4/M15, H1/M5, M15/M1 | Native timeframe and expiry boundaries |

All optional features default off; profile-native rules and risk remain authoritative. TTFM 2027 v0.7 and Scalping v0.3 take precedence over their older drafts for their own strategy requirements. Fractal Model v0.6 remains a reusable detector. ProtectedSwing invalidation and POI lifecycle remain independent. SMT and PSP are evidence, not permission; missing correlated data never passes a required filter. PositionalEntry remains a separate entry policy. No circular dependencies: normalize at downstream adapters, not by adding references from upstream detectors to consumers.

## 9. Decisions and open items

- Normal CME times in source specs are illustrative only; load actual instrument-specific calendar. London window is not a synonym for an ET interval. Historical schedule revision must be pinned.
- Confirm repository package names and existing interfaces before implementation; these contracts are not a code migration.
- Validate actual exchange schedules, contract metadata, fee versions and market-data completeness per deployment. No hard-coded broker prices.
- Resolve conflicting native settings per profile rather than changing global defaults. Capture decision log and backwards-compatibility fixtures.
- Gate any live activation on separate user approval, broker reconciliation, paper testing and backtesting results; v0.1 is research only.

## 10. Test and validation plan

### 10.1 Unit and integration tests

- DST spring/fall: assert exact result and reason code against synthetic fixture.
- ambiguous offset: assert exact result and reason code against synthetic fixture.
- Sunday trading date: assert exact result and reason code against synthetic fixture.
- overnight midnight: assert exact result and reason code against synthetic fixture.
- half-open end: assert exact result and reason code against synthetic fixture.
- early close: assert exact result and reason code against synthetic fixture.
- holiday: assert exact result and reason code against synthetic fixture.
- halt: assert exact result and reason code against synthetic fixture.
- cash vs exchange reset: assert exact result and reason code against synthetic fixture.
- zero volume: assert exact result and reason code against synthetic fixture.
- delayed prior levels: assert exact result and reason code against synthetic fixture.
- missing calendar: assert exact result and reason code against synthetic fixture.
- rollover: assert exact result and reason code against synthetic fixture.

- JUnit 5 parameterized tests including exact equality, decimal precision, null/invalid inputs and mirrored direction where meaningful. Assert deterministic evidence IDs and reason codes; property tests for prefix invariance (append or change future observations and compare earlier decisions byte-for-byte).
- Integration: Spring Boot configuration binding and invalid-config startup failure; deterministic clock, in-memory journal plus PostgreSQL/TimescaleDB adapter integration using Testcontainers where available; simulated IBKR event feed only for execution-facing tests. Test concurrent duplicate deliveries, correction and replay after checkpoint.
- TA4J adapter parity against a pure BigDecimal oracle; ensure no series access after as-of maximum index. Run the same domain event handler in batch and incremental replay, compare events, state and decisions. Target >=80% core coverage; branch coverage >=90% for critical boundary/risk code.
- Acceptance: disabled adapter produces zero changes to existing strategy intents; opt-in adapter with equivalent legacy settings must match reference fixture outputs. No source chart invented. Test a synthetic fixture and one licensed reproducible historical sample before promotion.

### 10.2 Twenty backtesting experiments

All experiments are designs, not executed performance claims. Compare one changed factor at a time against the inherited standalone baseline on the same instrument, time interval, capital/risk budget, model and costs. Infrastructure components use downstream strategy results plus correctness/latency metrics; diagnostic unsafe variants are offline negative controls, never live configurations. Use 3–5 years of timestamped contract-level data when available; separate GC/MGC and NQ/MNQ, instrument roll, liquidity and market/session regimes. Chronological 9-month train / 3-month validation / 6-month test with 6-month step; purge overlapping positions and embargo overlapping feature/label horizons. Reserve untouched final holdout. Freeze parameters before each OOS fold. Report trade count, net expectancy, PF, drawdown, Sharpe/Sortino with explicit sampling, MAE/MFE, realized R, turnover, fill rate, reject reason distribution, latency and clustered confidence intervals; portfolio exposures and correlation where applicable. Report inconclusive results when power insufficient, multiplicity-adjust exploratory tests, no optimization on test set. Promotion requires causal/replay parity, acceptable predeclared drawdown and positive robust net expectancy after realistic costs; no automatic live promotion.

| ID | Experimental factor | Evaluation |
|---:|---|---|
| 01 | exchange vs cash VWAP anchor | Compare with unchanged baseline; report net results and causal/replay parity. |
| 02 | Asia vs exchange anchor | Compare with unchanged baseline; report net results and causal/replay parity. |
| 03 | 18:00–00:00 vs alternate Asia | Compare with unchanged baseline; report net results and causal/replay parity. |
| 04 | 09:30–12:00 vs 10:00–12:00 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 05 | 09:35–11:30 vs extended Jdub | Compare with unchanged baseline; report net results and causal/replay parity. |
| 06 | 5-minute vs 15-minute OR | Compare with unchanged baseline; report net results and causal/replay parity. |
| 07 | prior cash vs prior exchange levels | Compare with unchanged baseline; report net results and causal/replay parity. |
| 08 | London-local vs ET research window | Compare with unchanged baseline; report net results and causal/replay parity. |
| 09 | DST week vs ordinary week | Compare with unchanged baseline; report net results and causal/replay parity. |
| 10 | holiday vs normal session | Compare with unchanged baseline; report net results and causal/replay parity. |
| 11 | early-close policy on/off (diagnostic only) | Compare with unchanged baseline; report net results and causal/replay parity. |
| 12 | halt/reopen gap stress | Compare with unchanged baseline; report net results and causal/replay parity. |
| 13 | weekend boundary | Compare with unchanged baseline; report net results and causal/replay parity. |
| 14 | overnight carry vs forced exit | Compare with unchanged baseline; report net results and causal/replay parity. |
| 15 | session-close buffer 5 vs 15 min | Compare with unchanged baseline; report net results and causal/replay parity. |
| 16 | calendar revision replay | Compare with unchanged baseline; report net results and causal/replay parity. |
| 17 | contract roll boundary | Compare with unchanged baseline; report net results and causal/replay parity. |
| 18 | missing bars at anchor | Compare with unchanged baseline; report net results and causal/replay parity. |
| 19 | spread by session | Compare with unchanged baseline; report net results and causal/replay parity. |
| 20 | walk-forward session stratification | Compare with unchanged baseline; report net results and causal/replay parity. |

## 11. Cost model

The component does not own fees or risk sizing (orchestrator delegates to existing portfolio-risk service). Use actual instrument tick q, point value PV, quantity n (integer), dated broker/exchange/regulatory fees and currency conversion. For a long/short with direction s=+1/-1, signed gross P&L = s*(exit-entry)*PV*n; net = gross - commissions - fees - additional financing/roll costs where applicable. Bid/ask, trade-through and modeled slippage belong in executable fill prices; never subtract them twice. Estimated round-trip cost per contract = feeEntry+feeExit + (spreadTicks+entrySlipTicks+exitSlipTicks)*q*PV if estimate uses reference mid prices. Planned risk = abs(entry-stop)*PV + estimated costs; net reward = abs(target-entry)*PV - estimated costs. Reject nonpositive risk/target, off-side stop, missing instrument metadata; gaps may exceed stop risk. Use BigDecimal DECIMAL128, tick snapping toward conservative feasible execution and integer contract flooring. Market orders eligible at next actual open after availability; resting limits must exist before touch, require trade-through/queue-aware fill, partials only with modeled liquidity. OHLC simultaneous stop/target ambiguity defaults STOP_FIRST; tick replay preferred. Stress 0/1/2/4/8 ticks per side, fee doubling, spread widening, halt/reopen gaps, latency and missing data. Document any change to native default (e.g. Jdub 2 ticks vs other profile 1) as experiment, not global override.

## 12. Non-goals

- No modification of existing specifications; no automated live trade, broker configuration, or profit guarantee.
- No duplicate detector where an inherited contract already exists; no future bars, historical hindsight, synthetic fill fabrication or unverified price examples.
- No independent research result is claimed. Component is not universal trade permission; strategy-specific filters and portfolio risk remain separate.
- No hard-coded inference of source presenter thresholds, private rules or exact chart values.

## 13. Source references and limitations

Engineering proposal. Existing TTFM Asia https://www.youtube.com/watch?v=BgVkJf0kMo4 00:26 and examples 02:50–10:58; TTFM 2027 https://www.youtube.com/watch?v=vAuxN-hcUcc 00:20; Mulham VWAP https://www.youtube.com/watch?v=raSy3BvWfWI 10:53–12:01; Jdub https://www.youtube.com/watch?v=WAU3pEeaocM 06:46–08:41. Exact windows are engineering defaults, not source rules. Read TradingSession inputs from TTFM Asia/2027/Scalping, SessionVwapDeviation, Jdub and Mulham Gold specifications.

Reviewed current Library specifications for the eleven strategies, latest Fractal Model v0.6, Protected Swing, SMT, PSP, POI, PositionalEntry, SessionVwapDeviation, WickRectangle, DirectionalCandle, FibonacciRetracement, HighProbabilityRange, WeaknessStrength and PricePosition. Source attribution/timestamps are carried forward from those files; original video frames, full captions and exchange/broker/TA4J documentation were not independently reverified for this extraction. Original analyses have varying transcript and chart limitations. All charts here are synthetic. No Java compilation or historical backtests were performed. Engineering defaults remain hypotheses. Existing files are preserved.

