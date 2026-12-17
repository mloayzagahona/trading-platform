# Fresh Structure — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Default:** disabled | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, BigDecimal, TTFM 2027 v0.7, IBKR adapter.  
**Notation:** S = source concept as reported in existing analysis; I = inherited specification contract; E = proposed engineering formalization; P = optional research variant. MUST denotes software acceptance requirements, not proven trading edge.

## 1. Purpose and scope

Extract the Mulham Gold Engulfing embedded contract. S: a fresh BOS, immediate retracement and no stale setup. I: confirm structure using the existing causal swing service, not a new swing algorithm. E: immutable generation journal and explicit expiry. Fresh evidence is not a protected swing, POI, or order permission.

Existing strategy and component specifications MUST remain unchanged. This independent document is additive; legacy paths are authoritative until adapter parity is demonstrated. No live enablement.

## 2. Model overview

Confirmed swing/BOS event port → FreshStructure → WeaknessStrength, DirectionalCandle and strategy adapters. Do not call POI or Engulfing from this component; POI mitigation can be supplied as an independent fact to the consumer.

```text
Bull: swing H ──────┐     C1 ↑ C2 ↑  → FRESH → first retest → accept
Bear: swing L ──────┘     C1 ↓ C2 ↓  → FRESH → first retest → accept
           equality to B ± epsilon fails; expiry or new BOS retires evidence.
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
    fresh-structure:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      minimum-break-ticks: 1
      consecutive-closes: 2
      max-setup-bars: 5
      invalidate-on-new-bos: true
      invalidate-on-opposite-mss: true
      consume-on: ENTRY_ACCEPTED
      allow-reentry: false
```

All additions are proposed except explicitly inherited defaults. Bind using validated Spring Boot configuration properties; reject missing required values, invalid enums, contradictory flags, negative tick/duration/count values, unsupported calendars/timeframes and decimal ratios outside their defined domain (do not parse monetary values as double). Component keys are separate from native strategy keys. Consumer activation must be explicit and versioned; enabling the component does not activate a strategy. Orchestrator decision-mode SHADOW is non-executing; component BACKTEST_ONLY limits environment, not decision mode. Avoid silent fallback.

## 4. Definitions and formal rules

Let B be a confirmed swing level available before the first breaking bar begins; tick q > 0, epsilon = q * minimum-break-ticks. For long require C > B + epsilon on k consecutive complete setup bars, short C < B - epsilon. Strict inequality is inherited from the engulfing specification: with grid-aligned prices and one tick epsilon, the smallest passing break is two ticks. Do not silently replace with >=. Freeze B and swing ID across the run; reset on failure or missing bar. BOS availableAt = max(received times of swing and k closes). A generation increments on each distinct confirmed BOS, scoped to contract/profile/structure stream. Expiry is the end of the fifth subsequent scheduled eligible setup bar (calendar-aware); first bar after confirmation counts as one. Fresh(t) iff availableAt <= t < expiresAt, generation current at t, and no consumption/invalidation known by t. Superseding BOS and opposite confirmed MSS invalidate before new acceptance. Zone visits belong to POI/strategy (continuous overlap counts once), not BOS. Example q=.1, B=2400, closes 2400.1 fail, 2400.2 and 2400.3 confirm; short B=2400, 2399.8 then 2399.7 confirm.

Common causal convention: bar interval [start,end); end is event time, availableAt is when finalized evidence is received (including all dependencies); use only availableAt <= decisionTime and deterministic event sequence for ties. Validate H>=max(O,C), L<=min(O,C), H>=L, finite decimal values, nonnegative V, positive tick size, identity/contract consistency. Missing is not neutral or false evidence. Historical queries use versioned snapshots, not current mutable state. Prices/ticks use BigDecimal compareTo, not equals or double; exact additions/multiplications, DECIMAL128 for nonterminating division, explicit rounding at execution boundary. Time values use Instant, exchange zone calendar and monotonic sequence.

## 5. Stage requirements

1. Read immutable swing event with causal confirmation and verify lineage, session and contract.
2. Freeze target; count consecutive directional closes; emit BOS only on kth close.
3. Register generation and future calendar expiry; do not arm earlier engulfment retroactively.
4. Evaluate as-of journal for supersession, expiry, opposite MSS and explicit invalidation.
5. On accepted entry consume atomically by structure ID; duplicate accept is idempotent. Reject later requests. Failed risk approval does not consume; consumer controls zone visits. A fill/cancel cannot retroactively undo consumption; re-entry is separate policy.
6. Preserve terminal history for historical queries. Late events replay from checkpoint into a new revision, never rewrite already submitted orders.

Persist evidence with contract, timeframe/profile, source IDs, configuration/data/calendar revisions, availableAt, sequence, reason codes and stable ID derived from canonical serialized identity. Distinguish observed event time from availability. When validation fails, produce a typed unavailable/rejected reason rather than pretending evidence exists. Fail closed for required inputs. Do not change existing order eligibility, stops, targets, or risk limits.

## 6. State machine

```mermaid
stateDiagram-v2
 WAITING --> BREAK_PENDING: first close
 BREAK_PENDING --> FRESH: kth close
 BREAK_PENDING --> WAITING: failure
 FRESH --> CONSUMED: acceptance
 FRESH --> INVALIDATED: new BOS or MSS
 FRESH --> EXPIRED: deadline
```

State partition by contract, profile/anchor and applicable generation; append immutable transitions with monotonic sequence. Terminal evidence is retained for historical audit; processing the same event twice is idempotent. Recovery replays from a checkpoint; prefix invariance forbids retrospectively changing previously emitted decisions. For simultaneous expiry/invalidation and a new intent, invalidation wins; existing working executions follow recorded broker/market sequence.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Illustrative Java 21 contracts use existing shared Direction, Timeframe, MarketContext, Bar and BrokerEvent types; do not create duplicate domain classes. Split public types into files. No repository compilation performed.

```java
public record FreshStructureEvidence(
 String structureId, Direction direction, Instant availableAt,
 Instant expiresAt, BigDecimal brokenLevel, int generation) {}
public interface FreshStructureComponent {
 Optional<FreshStructureEvidence> evaluate(MarketContext context);
 boolean isFresh(FreshStructureEvidence evidence, Instant decisionTime);
}
public interface StructureJournal {
 Optional<FreshStructureEvidence> current(String streamId, Instant asOf);
 boolean consume(String structureId, String intentId, Instant availableAt);
}
// Stream identity is looked up by globally unique structureId;
// preserve the inherited record unchanged. Journal query must be historical.
```

Maven module: `trading-component-fresh-structure` (or application coordination module for orchestrator); depend on existing domain SPI, never on strategy implementations. Keep pure domain logic independent of Spring. Adapter binds typed configuration via @ConfigurationProperties and validates via Jakarta Validation/custom cross-field validator; inject exchange calendar, clock/event journal and applicable upstream ports. Use immutable records and defensive copies. TA4J BarSeries backed by decimal Num factory pinned to project version; adapter reads exact decimal value without binary floating-point conversion and only up to latest available index. For non-indicator services TA4J is an input adapter only, not a second implementation. Use custom causal indicator/RULE where TA4J lacks required semantics. Existing execution simulator, not a generic TA4J backtest fill assumption, handles orders.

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

Native for Engulfing; Directional uses isFresh only when authentic BOS; Range uses authentic evidence through WeaknessStrength; TTFM profiles and JadeCap use optional context without substituting protected swings; Jdub and Gold VWAP log BOS only.

| # | Existing strategy | Native context (non-exhaustive) | Integration contract |
|---:|---|---|---|
| 01 | TTFM 2026 | D1 and native nested fractal | Observe native BOS if authentic; never replace CISD |
| 02 | TTFM 2027 v0.7 | D1 and native wick-confirmation hierarchy | Observe native structure; keep daily permission |
| 03 | TTFM Scalping v0.3 | H1/M15/M1; 09:30–12:00 ET research window | Optional native LTF BOS evidence |
| 04 | TTFM Weekly Expansion | W1/D1 and native refinement | Optional daily BOS freshness |
| 05 | TTFM Asia Session | D1/H1 or H4/M15; 18:00–00:00 ET research window | Optional H4/M15 BOS; keep two models |
| 06 | JadeCap Outside Bar | H1/M5 baseline; native next-parent window | Optional native MSS/BOS evidence |
| 07 | Jdub EMA VWAP | D1/M5/M1; cash anchor and OR | Optional structure freshness filter |
| 08 | Mulham Gold VWAP | M15/M1; exchange VWAP anchor | Optional rejection context, not required |
| 09 | Mulham Gold Engulfing | H1/M5 baseline; native alternatives | Native embedded BOS contract; first retest remains strategy-owned |
| 10 | Mulham Range Scalping | M15/M1; native range and rectangle rules | Use authenticated BOS via WeaknessStrength |
| 11 | Mulham Directional Candle | D1/H1, H4/M15, H1/M5, M15/M1 | Consume authentic freshness when configured |

All optional features default off; profile-native rules and risk remain authoritative. TTFM 2027 v0.7 and Scalping v0.3 take precedence over their older drafts for their own strategy requirements. Fractal Model v0.6 remains a reusable detector. ProtectedSwing invalidation and POI lifecycle remain independent. SMT and PSP are evidence, not permission; missing correlated data never passes a required filter. PositionalEntry remains a separate entry policy. No circular dependencies: normalize at downstream adapters, not by adding references from upstream detectors to consumers.

## 9. Decisions and open items

- Strict epsilon and consumption timing require owner sign-off before changing legacy semantics; generation mapping across existing structure streams is an adapter decision.
- Confirm repository package names and existing interfaces before implementation; these contracts are not a code migration.
- Validate actual exchange schedules, contract metadata, fee versions and market-data completeness per deployment. No hard-coded broker prices.
- Resolve conflicting native settings per profile rather than changing global defaults. Capture decision log and backwards-compatibility fixtures.
- Gate any live activation on separate user approval, broker reconciliation, paper testing and backtesting results; v0.1 is research only.

## 10. Test and validation plan

### 10.1 Unit and integration tests

- strict epsilon equality: assert exact result and reason code against synthetic fixture.
- 1/2/3 closes: assert exact result and reason code against synthetic fixture.
- reset on intervening failure: assert exact result and reason code against synthetic fixture.
- prior swing availability: assert exact result and reason code against synthetic fixture.
- mirrored BOS: assert exact result and reason code against synthetic fixture.
- generation rollover: assert exact result and reason code against synthetic fixture.
- expiry boundary: assert exact result and reason code against synthetic fixture.
- consume twice: assert exact result and reason code against synthetic fixture.
- stale MSS: assert exact result and reason code against synthetic fixture.
- pre-BOS pattern: assert exact result and reason code against synthetic fixture.
- concurrent consumption: assert exact result and reason code against synthetic fixture.
- restart journal: assert exact result and reason code against synthetic fixture.

- JUnit 5 parameterized tests including exact equality, decimal precision, null/invalid inputs and mirrored direction where meaningful. Assert deterministic evidence IDs and reason codes; property tests for prefix invariance (append or change future observations and compare earlier decisions byte-for-byte).
- Integration: Spring Boot configuration binding and invalid-config startup failure; deterministic clock, in-memory journal plus PostgreSQL/TimescaleDB adapter integration using Testcontainers where available; simulated IBKR event feed only for execution-facing tests. Test concurrent duplicate deliveries, correction and replay after checkpoint.
- TA4J adapter parity against a pure BigDecimal oracle; ensure no series access after as-of maximum index. Run the same domain event handler in batch and incremental replay, compare events, state and decisions. Target >=80% core coverage; branch coverage >=90% for critical boundary/risk code.
- Acceptance: disabled adapter produces zero changes to existing strategy intents; opt-in adapter with equivalent legacy settings must match reference fixture outputs. No source chart invented. Test a synthetic fixture and one licensed reproducible historical sample before promotion.

### 10.2 Twenty backtesting experiments

All experiments are designs, not executed performance claims. Compare one changed factor at a time against the inherited standalone baseline on the same instrument, time interval, capital/risk budget, model and costs. Infrastructure components use downstream strategy results plus correctness/latency metrics; diagnostic unsafe variants are offline negative controls, never live configurations. Use 3–5 years of timestamped contract-level data when available; separate GC/MGC and NQ/MNQ, instrument roll, liquidity and market/session regimes. Chronological 9-month train / 3-month validation / 6-month test with 6-month step; purge overlapping positions and embargo overlapping feature/label horizons. Reserve untouched final holdout. Freeze parameters before each OOS fold. Report trade count, net expectancy, PF, drawdown, Sharpe/Sortino with explicit sampling, MAE/MFE, realized R, turnover, fill rate, reject reason distribution, latency and clustered confidence intervals; portfolio exposures and correlation where applicable. Report inconclusive results when power insufficient, multiplicity-adjust exploratory tests, no optimization on test set. Promotion requires causal/replay parity, acceptable predeclared drawdown and positive robust net expectancy after realistic costs; no automatic live promotion.

| ID | Experimental factor | Evaluation |
|---:|---|---|
| 01 | k=1 vs k=2 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 02 | k=3 vs k=2 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 03 | epsilon=0 vs 1 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 04 | epsilon=2 vs 1 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 05 | expiry 2 vs 5 bars | Compare with unchanged baseline; report net results and causal/replay parity. |
| 06 | expiry 10 vs 5 | Compare with unchanged baseline; report net results and causal/replay parity. |
| 07 | new BOS supersedes vs keep | Compare with unchanged baseline; report net results and causal/replay parity. |
| 08 | opposite MSS invalidation off/on | Compare with unchanged baseline; report net results and causal/replay parity. |
| 09 | entry acceptance vs first fill consumption | Compare with unchanged baseline; report net results and causal/replay parity. |
| 10 | first visit vs second visit (consumer) | Compare with unchanged baseline; report net results and causal/replay parity. |
| 11 | pre-BOS pattern indexing vs after BOS only | Compare with unchanged baseline; report net results and causal/replay parity. |
| 12 | close break vs wick break | Compare with unchanged baseline; report net results and causal/replay parity. |
| 13 | prior swing confirmation latency | Compare with unchanged baseline; report net results and causal/replay parity. |
| 14 | session-boundary expiry vs carry | Compare with unchanged baseline; report net results and causal/replay parity. |
| 15 | GC vs MGC | Compare with unchanged baseline; report net results and causal/replay parity. |
| 16 | NQ vs MNQ | Compare with unchanged baseline; report net results and causal/replay parity. |
| 17 | long vs short | Compare with unchanged baseline; report net results and causal/replay parity. |
| 18 | slippage 1 vs 4 ticks | Compare with unchanged baseline; report net results and causal/replay parity. |
| 19 | gap/missing sequence stress | Compare with unchanged baseline; report net results and causal/replay parity. |
| 20 | walk-forward fixed vs tuned freshness | Compare with unchanged baseline; report net results and causal/replay parity. |

## 11. Cost model

The component does not own fees or risk sizing (orchestrator delegates to existing portfolio-risk service). Use actual instrument tick q, point value PV, quantity n (integer), dated broker/exchange/regulatory fees and currency conversion. For a long/short with direction s=+1/-1, signed gross P&L = s*(exit-entry)*PV*n; net = gross - commissions - fees - additional financing/roll costs where applicable. Bid/ask, trade-through and modeled slippage belong in executable fill prices; never subtract them twice. Estimated round-trip cost per contract = feeEntry+feeExit + (spreadTicks+entrySlipTicks+exitSlipTicks)*q*PV if estimate uses reference mid prices. Planned risk = abs(entry-stop)*PV + estimated costs; net reward = abs(target-entry)*PV - estimated costs. Reject nonpositive risk/target, off-side stop, missing instrument metadata; gaps may exceed stop risk. Use BigDecimal DECIMAL128, tick snapping toward conservative feasible execution and integer contract flooring. Market orders eligible at next actual open after availability; resting limits must exist before touch, require trade-through/queue-aware fill, partials only with modeled liquidity. OHLC simultaneous stop/target ambiguity defaults STOP_FIRST; tick replay preferred. Stress 0/1/2/4/8 ticks per side, fee doubling, spread widening, halt/reopen gaps, latency and missing data. Document any change to native default (e.g. Jdub 2 ticks vs other profile 1) as experiment, not global override.

## 12. Non-goals

- No modification of existing specifications; no automated live trade, broker configuration, or profit guarantee.
- No duplicate detector where an inherited contract already exists; no future bars, historical hindsight, synthetic fill fabrication or unverified price examples.
- No independent research result is claimed. Component is not universal trade permission; strategy-specific filters and portfolio risk remain separate.
- No hard-coded inference of source presenter thresholds, private rules or exact chart values.

## 13. Source references and limitations

Mulham Trading, BEST Gold Scalping Strategy (1 Candle), https://www.youtube.com/watch?v=aPSgyUgqw64 — 01:12 fresh BOS; 05:04 immediate retracement; 05:21 LTF confirmation; 16:02–17:40 nested refinement. Mulham directional https://www.youtube.com/watch?v=maK6qGILWcY 15:43–17:16 stale setups. Inherited: MulhamGoldEngulfingStrategy-Specification.md §3–7; DirectionalCandle, WeaknessStrength, ProtectedSwing and POI specifications.

Reviewed current Library specifications for the eleven strategies, latest Fractal Model v0.6, Protected Swing, SMT, PSP, POI, PositionalEntry, SessionVwapDeviation, WickRectangle, DirectionalCandle, FibonacciRetracement, HighProbabilityRange, WeaknessStrength and PricePosition. Source attribution/timestamps are carried forward from those files; original video frames, full captions and exchange/broker/TA4J documentation were not independently reverified for this extraction. Original analyses have varying transcript and chart limitations. All charts here are synthetic. No Java compilation or historical backtests were performed. Engineering defaults remain hypotheses. Existing files are preserved.

