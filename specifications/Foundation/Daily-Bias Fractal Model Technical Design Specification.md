# Daily-Bias Fractal Model: Technical Design Specification

*Version 0.1 draft. Source strategy: the TTrades video "TTFM Strategy" (https://www.youtube.com/watch?v=v1X8UMWgWmI), working from its transcript. Companion to the EARS requirements document "TTFM Strategy Specification (EARS)". This document is a conventional design spec: goals, model, architecture, configuration, testing and delivery plan.*

**Source video:** [TTFM Strategy (YouTube)](https://www.youtube.com/watch?v=v1X8UMWgWmI)

## 1. Summary

The Daily-Bias Fractal Model (DBFM) is a top-down, multi-timeframe strategy. It anticipates an expansion candle on the daily chart, waits for an intraday swing point that supports it, and then takes a continuation entry on a lower timeframe, so that three timeframes point the same way. It is intended to be built as a **parameterized component** next to the existing TTFM Scalping Model component in the Java trading bot (Spring Boot, TA4J, IBKR, MNQ/MGC), sharing detectors and infrastructure with it.

The design goal is that one implementation covers several timeframe triples (for example daily / 4H / 15m, or 4H / 1H / 5m) by configuration alone.

## 2. Goals and Non-Goals

**Goals**

- Encode the model's rules as deterministic, testable detectors with no discretionary steps.
- Make timeframes, thresholds and risk rules configuration, not code.
- Reuse the same detectors for backtesting and live execution so results are comparable.
- Produce an auditable record of why each signal fired (or did not).

**Non-goals**

- Discretionary judgement, such as the author's "I would rather wait" calls, beyond what can be expressed as a filter.
- Position sizing optimisation, portfolio-level risk, and broker failover (handled elsewhere in the bot).
- Re-implementing the author's proprietary indicator; detectors here are independent interpretations (see Section 12).

## 3. Strategy Overview

### 3.1 Layers

| Layer | Default timeframe | Question answered | Output |
| --- | --- | --- | --- |
| Bias | Daily (D) | Is an expansion candle anticipated, and in which direction? | `BiasState` (LONG, SHORT, NONE) with the bias candle and its type |
| Confirmation | Hourly (1H) | Did the bias candle show a change in the state of delivery? | boolean gate on the next candle |
| Context | 4-hour (4H) | Inside the target daily candle, has a swing point formed to trade away from? | `SwingPoint` (4H) |
| Entry | 15-minute (15m) | Is there a continuation (or allowed reversal) entry? | `EntrySignal` |

Each layer is evaluated only after the layer above has passed. A failed gate produces a recorded "no trade" reason, not a silent skip.

### 3.2 Core concepts

- **Candle 2 closure (bullish):** a candle sweeps the previous candle's low and closes back above it. The next candle (Candle 3) is expected to expand.
- **Candle 3 closure (bullish):** after a candle that swept but did not close back above (so no bias), the next candle closes over the previous candle's body. The following candle (Candle 4) is expected to continue.
- **CISD (change in state of delivery):** find the low, find the series of candles that made it, and confirm the swing point when price closes through the opening level of that series.
- **Protected swing:** a point of interest (a swept low, a fair value gap, or ideally both) followed by a close over the series of down-closed candles into that point of interest.
- **Swing point (4H):** a 4H sweep and Candle 2 closure, confirmed by a CISD and a protected swing.
- **Continuation (15m):** a new protected swing in the bias direction.
- Bearish rules are exact mirrors.

### 3.3 Trading rules in order

1. Detect a daily Candle 2 closure (or Candle 3 closure) in the bias direction.
2. Require an hourly CISD inside the Candle 2 before trusting the bias for Candle 3. For a Candle 3 closure, require a lower-timeframe CISD before trading Candle 4.
3. On the following daily candle, wait for a 4H swing point inside it. If only failure swings form, stand aside for that 4H period.
4. After a 4H swing point exists, look on the 15m chart for a continuation (protected swing) in the bias direction, or an allowed reversal entry at the open.
5. Place the stop beyond the protected swing, take profit at a minimum of 2R, and optionally run the remainder to a higher timeframe objective.

### 3.4 Filters stated in the video

- Do not trade against the daily bias.
- Do not buy after the candle has opened and already taken out the prior high; wait for consolidation or a retracement.
- Prefer a low to be run before entering higher, especially into the New York session.
- A positional entry before the daily open is allowed when a protected swing has already formed.

## 4. State Machine

The model runs one state machine per instrument and per direction. States advance on **closed candles only**.

| State | Entered when | Next states |
| --- | --- | --- |
| `IDLE` | no valid bias | `BIAS_PENDING` |
| `BIAS_PENDING` | daily Candle 2 closure detected | `BIAS_CONFIRMED` (hourly CISD seen) or `IDLE` (bias invalidated) |
| `AWAITING_C3_CLOSURE` | daily candle swept but did not reclaim | `BIAS_PENDING` (Candle 3 closure) or `IDLE` |
| `BIAS_CONFIRMED` | hourly CISD inside bias candle | `DAY_ARMED` at the next daily open |
| `DAY_ARMED` | new daily candle opens with confirmed bias | `SWING_CONFIRMED` or `STAND_ASIDE` |
| `SWING_CONFIRMED` | 4H swing point confirmed inside the day | `ENTRY_WINDOW` |
| `ENTRY_WINDOW` | a 15m continuation or reversal entry is valid | `IN_TRADE` |
| `IN_TRADE` | order filled | `MANAGING`, then `DONE` |
| `STAND_ASIDE` | only failure swings, or filter rejected | `DAY_ARMED` (new 4H candle) or `DONE` |
| `DONE` | day complete or trade closed | `IDLE` or `DAY_ARMED` for a continuation day |

Invalidation: the bias is dropped if the daily candle closes against the expected direction in a way that breaks the bias candle's low (see parameter `bias.invalidation`).

## 5. Parameterization

Every threshold lives in configuration. The default values reproduce the video's examples.

| Group | Parameter | Default | Notes |
| --- | --- | --- | --- |
| Timeframes | `tf.bias` | `D` | alternative: `4H` |
|  | `tf.confirm` | `1H` | alternative: `15m` |
|  | `tf.context` | `4H` | alternative: `1H` |
|  | `tf.entry` | `15m` | alternative: `5m` |
| Candle rules | `c2.reclaimLevel` | `PRIOR_LOW` | open question, see Section 12 |
|  | `c3.engulfLevel` | `PRIOR_BODY_HIGH` | open question |
|  | `c4.requireCloseAboveC2High` | `false` | the video treats a close above C2 high as an extra reason for continuation |
| CISD | `cisd.referenceLevel` | `SERIES_OPEN` | open of first candle in the down-close series |
|  | `cisd.closeBuffer` | `0 ticks` | minimum penetration |
| POI | `fvg.minSizeTicks` | `1` | minimum gap |
|  | `poi.requireBoth` | `false` | video says ideally both sweep and FVG |
| Entry | `entry.allowReversal` | `true` | wider stop |
|  | `entry.allowRetest` | `true` |  |
|  | `entry.maxEntriesPerDay` | `2` | assumption |
|  | `entry.skipIfOpenTookPriorHigh` | `true` |  |
| Risk | `risk.targetR` | `2.0` |  |
|  | `risk.runnerEnabled` | `false` | scale at target, run remainder |
|  | `risk.runnerFraction` | `0.5` |  |
|  | `risk.stopBufferTicks` | `1` | beyond protected swing low |
| Session | `session.timezone` | `America/New_York` |  |
|  | `session.entryStart` | configurable | e.g. New York session open |
| Confluence | `smt.enabled` | `false` | needs a correlated instrument |

### Example configuration

```yaml
dbfm:
  instrument: MNQ
  timeframes: { bias: D, confirm: 1H, context: 4H, entry: 15m }
  candle:
    c2ReclaimLevel: PRIOR_LOW
    c3EngulfLevel: PRIOR_BODY_HIGH
  cisd: { referenceLevel: SERIES_OPEN, closeBufferTicks: 0 }
  entry: { allowReversal: true, allowRetest: true, maxEntriesPerDay: 2, skipIfOpenTookPriorHigh: true }
  risk: { targetR: 2.0, runnerEnabled: false, stopBufferTicks: 1 }
  session: { timezone: America/New_York }
```

## 6. Architecture

DBFM is added to the existing Spring Boot application as a module that sits beside the TTFM scalping component and reuses shared detectors.

### 6.1 Components

| Component | Responsibility |
| --- | --- |
| `MarketDataService` | Supplies closed candles per instrument and timeframe (IBKR live, stored history for backtests). |
| `CandleAggregator` | Builds D, 4H, 1H and 15m candles from the base feed; applies the configured session boundaries for the daily candle. |
| `detectors` package | Stateless, pure functions over a candle series: sweep, Candle 2 and Candle 3 closure, fair value gap, down-close series, CISD, protected swing, SMT. Shared with TTFM. |
| `BiasEngine` | Runs the daily bias and hourly confirmation layers. |
| `ContextEngine` | Finds 4H swing points inside the armed day. |
| `EntryEngine` | Finds 15m continuation, retest and reversal entries; applies filters. |
| `DbfmStateMachine` | Owns state per instrument and direction and routes closed-candle events. |
| `RiskManager` | Computes stop, target, size hand-off and runner rules. |
| `OrderGateway` | Sends orders to IBKR (shared with TTFM). |
| `SignalAuditStore` | Persists every gate decision with inputs and reason codes. |
| `BacktestRunner` | Replays history through the same engines and state machine. |

### 6.2 Technology fit

- **Spring Boot** for wiring, configuration binding (`@ConfigurationProperties` for Section 5) and scheduling.
- **TA4J** for `BarSeries` handling and indicator building blocks; custom `Rule` and `Indicator` implementations for the detectors.
- **IBKR** (via the existing gateway layer) for MNQ and MGC execution.
- **PostgreSQL** for audit records and backtest results (an existing pgvector database can be reused if desired).
- **LangChain4j / Hermes agents** are optional consumers of the audit trail (for example, daily review summaries); they do not sit in the trading decision path.

### 6.3 Data flow

A closed 1m bar enters `CandleAggregator`. Each completed higher timeframe bar is published as an event. `DbfmStateMachine` receives the event for its timeframe, calls the relevant engine, updates state, and, when an `EntrySignal` is produced, hands it to `RiskManager` and then `OrderGateway`. Every transition writes a record to `SignalAuditStore`.

### 6.4 Core interfaces (sketch)

```java
public interface Detector<T> {
    Optional<T> detect(BarSeries series, int endIndex, DetectorConfig cfg);
}

public record BiasState(Direction direction, BiasType type, int biasBarIndex, Instant validFrom) {}
public record SwingPoint(Direction direction, int lowIndex, double level, boolean protectedSwing, Instant confirmedAt) {}
public record EntrySignal(Direction direction, EntryType type, double entry, double stop, double target, String reasonCode) {}

public interface StrategyEngine {
    void onBarClosed(Timeframe tf, Bar bar);
    StrategyState state();
}
```

## 7. Detector Specifications

Each detector is a pure function with a documented input window and unit tests.

| Detector | Input | Output | Rule |
| --- | --- | --- | --- |
| `SweepDetector` | two bars | boolean | current low is below the previous low (bullish) |
| `Candle2Closure` | two bars | boolean | sweep, and close above the configured reclaim level |
| `Candle3Closure` | three bars | boolean | prior bar swept without reclaim, current bar closes over the configured engulf level |
| `FairValueGap` | three bars | gap range or empty | wicks of bars 1 and 3 do not overlap, size at least `fvg.minSizeTicks` |
| `DownCloseSeries` | series, index | start and end indices | consecutive bearish-closing bars ending at a low |
| `Cisd` | series, index | confirmation bar or empty | close beyond the series' reference level |
| `ProtectedSwing` | series, index | swing or empty | POI reached or swept, then a CISD over the series into the POI |
| `Smt` | two series | boolean | divergent swing between correlated instruments (optional) |

Implementation notes: use closed bars only; use tick-size aware comparisons per instrument; tie-breaking (equal highs and lows) must be explicit and tested.

## 8. Risk and Execution

- **Stop:** beyond the low of the protected swing, plus `risk.stopBufferTicks`. A reversal entry uses the wider sweep low.
- **Target:** `risk.targetR` multiples of the stop distance (default 2R).
- **Runner:** when enabled, scale out `risk.runnerFraction` at the target and hold the remainder toward a higher timeframe objective (a prior swing high or key level, supplied by a configurable `ObjectiveProvider`).
- **One direction per day:** a day armed long does not take shorts (the video says not to trade against the daily bias).
- **Daily cap:** `entry.maxEntriesPerDay` limits re-entries; a stop-out requires a new protected swing before another attempt.
- **Instrument handling:** tick size, tick value and session hours are per-instrument (MNQ, MGC) configuration.
- **Order handling:** bracket orders (entry, stop, target) with idempotent client order ids so a replayed event cannot double-enter.

## 9. Observability and Audit

Every state transition and every rejected setup writes an audit row containing: timestamp, instrument, timeframe, from-state, to-state, detector outputs used, config version hash, and a reason code (for example `NO_HOURLY_CISD`, `NO_4H_SWING`, `OPEN_TOOK_PRIOR_HIGH`, `COUNTER_TREND`). Metrics to export: signals per day, gate pass-through rates per layer, time from bias to entry, realised R distribution, and rejection counts by reason.

## 10. Testing and Validation

1. **Detector unit tests:** hand-built bar fixtures for each rule, including bearish mirrors, equal-price ties and gaps at session boundaries.
2. **Golden examples:** encode the video's worked examples (the range-low sweep with daily Candle 2 closure, the Bitcoin Candle 4 continuation day, and the positional entry before the open) as replay tests; the expected output is the sequence of gate decisions, not just the final trade.
3. **Property tests:** the bearish run on mirrored data must produce mirrored signals.
4. **Backtest:** replay several years of MNQ and MGC history through the live engines. Report win rate, expectancy in R, maximum drawdown, trades per month, and gate pass-through rates. The video shows hand-picked examples only, so no performance claim should be assumed before this step.
5. **Parameter sensitivity:** vary the open-question parameters from Section 5 and report how results move.
6. **Paper trading:** run on IBKR paper before any live capital, comparing live decisions to the backtest on the same day's data.
7. **Lookahead check:** a test that confirms no engine reads a bar that has not closed.

## 11. Delivery Plan

| Milestone | Content | Exit criteria |
| --- | --- | --- |
| M1 | Shared detectors (sweep, C2, C3, FVG, down-close series, CISD, protected swing) | unit tests pass, bearish mirrors verified |
| M2 | Bias engine with hourly confirmation | golden bias examples reproduce |
| M3 | 4H context engine | golden swing-point examples reproduce |
| M4 | 15m entry engine and filters | golden entry examples reproduce |
| M5 | State machine, risk manager, audit store | end-to-end replay of video days |
| M6 | Backtest runner and reports | multi-year MNQ and MGC results with sensitivity table |
| M7 | Paper trading with IBKR | live decisions match replay |

## 12. Open Questions and Risks

1. **Level definitions.** The transcript does not state exactly which level a Candle 2 must reclaim, what "engulfs its body" means numerically, or the exact CISD reference level. Defaults are interpretations and should be validated against the author's indicator or further material.
2. **Proprietary indicator.** The video relies on the author's indicator (for example the CISD marker). Matching its output exactly may not be possible; plan for tolerance in the golden tests.
3. **Daily candle definition for futures.** The session boundary for the daily candle (for example 17:00 New York) changes every daily rule and must be chosen and fixed per instrument.
4. **Timeframe fractal equivalence.** The 4H / 1H / 5m triple is assumed to behave like the daily / 4H / 15m triple; this is to be tested, not assumed.
5. **Discretionary elements.** Choices such as taking the retest versus the next continuation are discretionary in the video; the spec maps them to configuration and a daily cap.
6. **Survivorship in examples.** The video's examples are selected winners; expectation must come from backtesting.
7. **Overlap with TTFM Scalping.** Shared detectors must behave identically for both components; any difference in definitions between the two strategies must be explicit parameters, not forks of the code.
8. **Higher timeframe objective source.** Where the runner targets come from (prior swing, previous day high or low, key level) is not specified in the video.

## 13. Traceability to the EARS Document

| Design area | EARS requirements |
| --- | --- |
| Daily bias and hourly gate | DB-1 to DB-9, HC-1 to HC-3 |
| 4H context engine | SP-1 to SP-7 |
| 15m entry engine and filters | EN-1 to EN-12 |
| Risk manager | RM-1 to RM-6 |
| Bearish mirror | BR-1 |
| Audit and data quality | NF-1 to NF-4 |
