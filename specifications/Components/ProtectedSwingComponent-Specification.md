# Protected Swing Component – Specification

Draft v0.1 · December 10, 2026 · Trading bot (Java / Spring Boot / TA4J)  
Sources: TTrades video “Protected Swings – Understanding Trend and Invalidations” and its lesson page/PDF  
Video: https://www.youtube.com/watch?v=-wr4xATE37g  
Lesson: https://ttrades.com/protected-swings-understanding-trends-and-invalidations/

## 1. Purpose and scope

This document specifies a deterministic component for detecting and using protected highs and protected lows as market-structure confirmation, directional filters, entry-refinement levels, and trade invalidation points.

A protected swing is a high or low expected to remain intact while the associated trend continues. In bullish conditions, the protected low should hold; in bearish conditions, the protected high should hold. The source describes two formation contexts:

1. A liquidity sweep of a short-term high or low, followed by a close through the opposing candle series that formed that extreme.
2. A move into a fair value gap (FVG), followed by a close through the candle series that formed the relevant high or low.

The component must distinguish an anticipated swing from a confirmed protected swing. A candidate is not confirmed until a bar closes through the relevant candle series.

In scope: protected-swing detection, liquidity-sweep and FVG contexts, optional SMT context, reversal and continuation classification, higher-/lower-timeframe alignment, retest monitoring, entry-signal formation, stop/invalidation levels, state management, TA4J building blocks, and validation.

Out of scope: order routing (handled by the existing IBKR layer), position sizing policy, discretionary chart interpretation, claims of profitability, and any LLM involvement in the signal path.

The source lesson is educational and does not fully formalize every implementation detail. Where this specification supplies a machine-readable interpretation not explicitly defined by TTrades, it is marked **PROPOSED** and must be validated before production use.

## 2. Model overview

1. **Context detection.** Determine whether price has reached a qualifying context: a short-term high/low liquidity sweep or a fair value gap. The context is directional: a bullish protected low forms at/after a low-side event; a bearish protected high forms at/after a high-side event.
2. **Candle-series identification.** Identify the consecutive down-close candle series associated with a candidate low (bullish case), or up-close candle series associated with a candidate high (bearish case).
3. **Protected-swing confirmation.** Confirm only when a completed candle closes beyond the relevant series. For a bullish protected low, the close must be above the opening price of the first down-close candle in the series. For a bearish protected high, the close must be below the opening price of the first up-close candle in the series. This first-candle-open interpretation is supported by the lesson's lower-timeframe example; the exact general series-boundary rule remains a validation item.
4. **Directional use.** In bullish conditions, prefer longs from protected lows; in bearish conditions, prefer shorts from protected highs. A confirmed protected swing may mark a reversal/market-direction change or serve as a continuation “stepping stone” after price reaches another important level and confirms another protected swing.
5. **Entry refinement.** After a higher-timeframe protected swing is confirmed, optionally wait for price to retest the opening price of its candle series. On a lower timeframe, look for a lower-timeframe protected swing (described in the lesson as CISD) and enter on continuation.
6. **Risk and invalidation.** Place the structural stop beyond the protected swing. A closer protected swing formed after the lower-timeframe CISD may be used to refine the stop, subject to explicit risk constraints.
7. **SMT context.** Record SMT divergence between correlated instruments as optional supporting context. The PDF illustrates a protected swing with SMT, but the written lesson does not make SMT a required formation condition or standalone entry signal.

The component emits a setup/signal to the existing execution layer. It does not submit orders itself.

## 3. Configuration

The engine is driven by a configuration object (proposed name: `ProtectedSwingConfig`).

- **instrument**: instrument identifier. Parameters and tick arithmetic are instrument-specific.
- **detectionTimeframe**: timeframe on which the primary protected swing is detected. No universal default is specified by the source.
- **entryTimeframe**: optional lower timeframe used to refine an entry after the higher-timeframe setup. The lesson gives 1H context with 5m refinement as an example.
- **contextTypes**: `LIQUIDITY_SWEEP`, `FAIR_VALUE_GAP`; default both enabled.
- **directionMode**: `BULLISH`, `BEARISH`, or `BOTH`; default `BOTH`.
- **swingLookback**: lookback used to identify short-term highs/lows eligible for a sweep. **PROPOSED**; default must be calibrated per timeframe.
- **candleSeriesPolicy**: policy for selecting the down-close/up-close series associated with the extreme. **PROPOSED**; see section 9.
- **maxSeriesCandles**: maximum number of candles in a qualifying series. **PROPOSED**; no value is specified by the source.
- **dojiPolicy**: whether a doji continues, interrupts, or is ignored within a candle series. **PROPOSED**; no value is specified by the source.
- **confirmationMode**: `CLOSE_THROUGH_FIRST_OPEN` (proposed operational interpretation) or `CLOSE_THROUGH_FULL_SERIES`; default `CLOSE_THROUGH_FIRST_OPEN`, pending chart validation.
- **retestMode**: `NONE`, `SERIES_OPEN_RETEST`, or `ZONE_RETEST`; default `SERIES_OPEN_RETEST` when lower-timeframe refinement is enabled.
- **retestToleranceTicks**: allowable distance from the series opening price for a retest. **PROPOSED**; default 0 pending testing.
- **requireLowerTimeframeConfirmation**: whether a lower-timeframe protected swing is required before a signal. Default false for the basic model; true for the refined-entry mode.
- **allowAnticipatoryEntry**: allow a lower-timeframe setup before the higher-timeframe protected swing is confirmed. Default false; this is explicitly identified by the source as higher risk.
- **smtMode**: `OFF`, `CONTEXT_ONLY`, or `REQUIRE_DIVERGENCE`. Default `CONTEXT_ONLY`; requiring SMT is an experimental variant, not a source requirement.
- **correlatedInstrument**: optional paired instrument used for SMT comparison.
- **stopBufferTicks**: buffer beyond the protected swing extreme. **PROPOSED**; default 1 tick for initial simulation, then instrument-specific calibration.
- **allowStopRefinement**: permit a closer protected swing after lower-timeframe CISD to replace the initial structural stop. Default true only after validation; source describes this refinement as an option.
- **entryMode**: `CONTINUATION_MARKET`, `CONTINUATION_STOP`, or `CLOSE_CONFIRMATION`. The source says “enter on a continuation” but does not define order mechanics. Default `CLOSE_CONFIRMATION` for signal generation; execution mapping remains open.
- **rTarget**: optional fixed-R comparison target. The lesson example reports 2R, but does not establish 2R as a universal rule. Default 2.0 for research comparison only.
- **maxSetupsPerSwing**: maximum entries associated with one confirmed swing. **PROPOSED**; default 1.
- **barCloseOnly**: true. All confirmation logic must use closed bars.
- **sessionProfile**: optional session/timeframe selection. No session-specific rule is stated in this lesson; leave unset unless configured by the calling strategy.
- **minimumRoomR**: minimum room to the next objective in R. **PROPOSED**; default 1.0 for research only, not source-derived.

The same engine should support a higher-timeframe protected swing and a lower-timeframe protected swing using separate configurations. The lesson's concrete refinement example is 1H to 5m; it does not prescribe a universal timeframe ladder.

## 4. Definitions

All signal confirmation is evaluated on closed bars. A forming bar may update a candidate extreme or context-touch flag, but cannot confirm a protected swing.

**Bullish protected low.** A low expected to remain intact while bullish price action continues. It forms when price reaches a qualifying low-side context (a short-term low sweep or a bullish FVG), then closes above the relevant series of down-close candles associated with that low. The confirmed low is the structural invalidation reference.

**Bearish protected high.** The mirror of a bullish protected low. Price reaches a qualifying high-side context (a short-term high sweep or a bearish FVG), then closes below the relevant series of up-close candles associated with that high.

**Down-close candle.** A candle whose close is below its open (`close < open`). The bullish candle series consists of the down-close candles associated with the low being protected.

**Up-close candle.** A candle whose close is above its open (`close > open`). The bearish candle series consists of the up-close candles associated with the high being protected.

**Doji.** A candle whose open and close are equal within a configurable tick tolerance. The source lesson does not define doji treatment. Its handling is a configuration/open item, not a source fact.

**Candle series.** The consecutive down-close candles associated with a candidate low, or consecutive up-close candles associated with a candidate high. In the lower-timeframe example, the confirmation level is the opening price of the first candle in the series. The exact start/end selection when there are multiple runs is not fully formalized by the lesson.

**Series confirmation level.** For a bullish setup, proposed as the open of the first candle in the selected down-close series. For a bearish setup, proposed as the open of the first candle in the selected up-close series. A bullish confirmation occurs on a completed close above this level; bearish confirmation occurs on a completed close below it.

**Liquidity sweep.** Price trades beyond a previously identified short-term low (bullish candidate) or short-term high (bearish candidate). A sweep alone is not a protected swing. Confirmation requires the subsequent close through the relevant candle series.

**Fair value gap (FVG).** A three-candle imbalance. A bullish FVG exists when the high of the first candle is below the low of the third; a bearish FVG is the mirror. The source lesson says price must trade into the FVG and then close through the relevant candle series. The exact FVG selection/mitigation rules are not defined in this lesson.

**SMT divergence.** A divergence between correlated instruments in which one instrument makes a corresponding high/low while the other does not. The lesson PDF includes an SMT-labelled protected-swing illustration. SMT is recorded as contextual evidence only unless an experimental configuration explicitly requires it.

**Retest.** After a higher-timeframe protected swing is confirmed, price returns to the opening price of the candle series that formed the swing. The source describes waiting for this retest before dropping to a lower timeframe in its 1H/5m example.

**Lower-timeframe protected swing / CISD.** A lower-timeframe instance of the same protected-swing logic. In the lesson's short example, after a 1H protected high and retest, the 5m chart must reach an FVG or sweep a high, then close below the opening price of the up-close candle series that made the high.

**Continuation entry.** An entry taken after a confirmed protected swing when price resumes in the direction of the protected structure. The source does not define a universal order type, exact trigger price, or tick offset. Those are execution-policy decisions.

**Protected swing invalidation.** For a bullish protected low, a trade thesis is invalidated when price violates the protected low according to the configured invalidation rule. For a bearish protected high, the mirror applies. The source identifies the swing as the invalidation/stop reference but does not formalize whether a wick breach or a close beyond the extreme is required. This must be configurable and tested.

**Anticipation vs. confirmation.** A candidate can be anticipated at a key level and a lower-timeframe entry can be attempted before the higher-timeframe swing is confirmed. The source explicitly characterizes this as riskier because the higher-timeframe trend has not yet shifted. The default implementation must wait for higher-timeframe confirmation.

## 5. Stage requirements

### 5.1 Stage 1 – Context detection

- Evaluate short-term highs/lows and configured FVGs on the detection timeframe.
- Bullish candidate context:
  - Price trades below a qualifying short-term low; or
  - Price trades into a bullish FVG.
- Bearish candidate context:
  - Price trades above a qualifying short-term high; or
  - Price trades into a bearish FVG.
- A context touch/sweep creates a candidate only. It must not emit a confirmed protected swing.
- Record the context type, reference level/zone, candidate extreme, timestamp, and candle identifiers.
- The lesson's reversal example demonstrates that an initial sweep that does not close through the relevant candle series does not form a protected swing. A later sweep followed by the required close does.

### 5.2 Stage 2 – Candle-series tracking and confirmation

- After a bullish candidate context, identify the down-close candle series associated with the candidate low.
- After a bearish candidate context, identify the up-close candle series associated with the candidate high.
- Track the extreme of the candidate swing while the setup is forming.
- Bullish confirmation: a completed candle closes above the selected series confirmation level.
- Bearish confirmation: a completed candle closes below the selected series confirmation level.
- Do not confirm on an intrabar cross. The close is mandatory.
- If price reaches the context but does not close through the correct series, retain the candidate only while its configured validity conditions remain true. The first failed sweep in the lesson's reversal example is explicitly not a protected swing.
- On confirmation, emit a `ProtectedSwing` containing direction, swing extreme, confirmation level, context type, source timeframe, series start/end, confirmation timestamp, and status.
- A confirmed bullish protected low is the directional structure reference for bullish continuation; a confirmed bearish protected high is the equivalent bearish reference.

### 5.3 Stage 3 – Reversal and continuation classification

- **Reversal:** when a newly confirmed protected swing establishes the opposite directional structure relative to the preceding market state. The source's bearish example shows a prior-high sweep that fails to confirm, followed by a later high sweep and a close below the up-close series; the later event confirms a protected high and flips the market bearish.
- **Continuation:** once a protected high/low is in place, a subsequent reach into an important level followed by another close through the corresponding opposing candle series may create a new protected swing in the same direction. The source describes these repeated protected highs as “stepping stones” for continuation; the bullish case is the mirror.
- A protected swing is not automatically an entry. It establishes directional structure and an invalidation reference. Entry selection is a separate stage.
- Do not infer a reversal solely from a liquidity sweep, FVG touch, SMT divergence, or an unclosed candle.

### 5.4 Stage 4 – Retest and lower-timeframe refinement

- After a higher-timeframe protected swing is confirmed, optionally wait for price to retest the opening price of the candle series that formed the swing.
- On retest, activate the configured lower-timeframe detector.
- Require a lower-timeframe qualifying context: an FVG touch or a liquidity sweep in the direction that supports the higher-timeframe bias.
- Require a lower-timeframe protected swing/CISD: a close through the relevant lower-timeframe candle series in the direction of the higher-timeframe bias.
- Emit an aligned continuation setup only after the lower-timeframe close confirms.
- The source's explicit example is a 1H protected high, a retest of the series opening price, then a 5m high-side FVG touch or high sweep, followed by a close below the up-close series. The short is taken on continuation, with the stop above the protected high.
- If price does not retest, the system may either wait, use a separately configured lower-timeframe entry model, or expire the setup. The source suggests lower-timeframe refinement when a retracement entry is unlikely but does not define a complete no-retest trigger.
- **Anticipatory mode:** if enabled, allow a lower-timeframe protected swing before higher-timeframe confirmation, but tag the setup as `ANTICIPATORY` and apply separate risk controls. Disabled by default.

### 5.5 Stage 5 – Risk, stop, and exit

- **Initial structural stop:** beyond the protected swing extreme. For a short, beyond the protected high; for a long, beyond the protected low.
- **Buffer:** apply `stopBufferTicks` beyond the extreme. The source says stops go beyond the protected swing but does not specify a tick buffer.
- **Stop refinement:** after the lower-timeframe CISD/protected swing, a closer protected swing may provide a tighter stop. The refined stop must still sit beyond the selected protected swing and must not increase initial risk. Record both original and refined stop levels.
- **Invalidation:** the protected swing is the level that defines when the directional thesis is wrong. The exact breach semantics (wick through vs. bar close through) are an open item.
- **Target:** the lesson does not prescribe a universal target algorithm. A 2R outcome is shown in the 1H/5m example; use a configurable R target only as a research option. A production strategy may instead supply a higher-timeframe objective from its parent model.
- **Entry mechanics:** the lesson says to enter on continuation but does not define market/stop/limit order placement, trigger candle, or offset. The signal component must expose the confirmed continuation condition and leave order mechanics to a separately validated execution policy.
- **Trade management:** no trailing schedule or partial-exit rule is specified in this lesson. Do not infer one from the protected-swing concept alone.

## 6. State machine

States: `IDLE`, `CONTEXT_FOUND`, `CANDIDATE_TRACKING`, `PROTECTED_CONFIRMED`, `WAITING_FOR_RETEST`, `LOWER_TIMEFRAME_MONITORING`, `ENTRY_READY`, `IN_TRADE`, `INVALIDATED`, `EXPIRED`.

- `IDLE` to `CONTEXT_FOUND`: a qualifying liquidity sweep or FVG touch occurs.
- `CONTEXT_FOUND` to `CANDIDATE_TRACKING`: the relevant opposing candle series and candidate extreme are identified.
- `CANDIDATE_TRACKING` to `PROTECTED_CONFIRMED`: a completed candle closes through the configured series confirmation level.
- `CANDIDATE_TRACKING` to `IDLE` or `EXPIRED`: candidate context expires or is superseded without confirmation.
- `PROTECTED_CONFIRMED` to `WAITING_FOR_RETEST`: retest refinement is enabled.
- `PROTECTED_CONFIRMED` to `ENTRY_READY`: no retest/lower-timeframe refinement is required and a valid continuation trigger is observed.
- `WAITING_FOR_RETEST` to `LOWER_TIMEFRAME_MONITORING`: price retests the series opening level within tolerance.
- `LOWER_TIMEFRAME_MONITORING` to `ENTRY_READY`: a lower-timeframe protected swing confirms in alignment with the higher-timeframe direction.
- `ENTRY_READY` to `IN_TRADE`: the execution layer reports a fill.
- `ENTRY_READY` to `PROTECTED_CONFIRMED` or `EXPIRED`: setup is cancelled, invalidated, or times out before fill.
- `IN_TRADE` to `INVALIDATED`: configured protected-swing invalidation condition is met.
- `IN_TRADE` to `IDLE`/`EXPIRED`: the parent execution/strategy layer reports target or time-based exit.
- Any non-terminal state to `EXPIRED`: session/day boundary or configured validity timeout is reached.

The engine keeps independent state per instrument, timeframe, direction, and candidate context. State changes are driven by timestamp-ordered bar-close events. A forming bar may update candidate extremes but cannot trigger confirmation.

## 7. Implementation outline (TA4J)

- **Timeframe aggregation:** consume a single base feed and aggregate higher timeframes with explicit timestamp boundaries. The source lesson does not prescribe session boundaries; use the parent trading system's calendar configuration. Do not hard-code a CME boundary into this component.
- **Bar-close processing:** higher-timeframe bars become visible only after close. Lower-timeframe bars must be processed in timestamp order so a lower-timeframe confirmation cannot use future higher-timeframe information.
- **Indicators and rules:**
  - `ShortTermSwingHighLowIndicator`
  - `FairValueGapIndicator`
  - `LiquiditySweepRule`
  - `OpposingCandleSeriesDetector`
  - `ProtectedSwingConfirmationRule`
  - `SeriesOpenRetestRule`
  - `SmtDivergenceContextIndicator` (optional)
  - `AlignedLowerTimeframeProtectedSwingRule`
  - `ProtectedSwingInvalidationRule`
  - `ContinuationSignalRule` (execution-neutral)
- **Domain objects:** `ProtectedSwingCandidate`, `ProtectedSwing`, `CandleSeries`, `MarketContext`, `SmtContext`, `ProtectedSwingSetup`, and `TradeSignal`.
- **Engine:** `ProtectedSwingEngine` owns the state machine and consumes bar-close events across configured timeframes. The detector and confirmation rules must be pure/deterministic functions of bars and configuration.
- **Output:** emit a `ProtectedSwingEvent` on candidate/confirmation/invalidation and a `TradeSignal` only when the parent strategy's continuation conditions are met. Include direction, context type, timeframe, swing extreme, series confirmation level, entry condition, structural stop, optional target, model/configuration id, timestamp, validity deadline, and cancellation conditions.
- **Execution boundary:** order type, trigger offset, partial fills, slippage, and broker-specific behavior belong to the existing IBKR execution layer. Do not encode undocumented order mechanics as if they came from the lesson.
- **Determinism:** replaying the same ordered bars and configuration must produce the same candidate, confirmation, invalidation, and signal events.
- **Logging:** log every state transition with instrument, timeframe, bar timestamp, context type, series boundaries, candidate extreme, confirmation level, and the exact close that confirmed or invalidated the swing.
- **No look-ahead:** swing/context references must be based only on bars available at the decision time. If a swing-high/low algorithm requires right-side bars for confirmation, its confirmation delay must be explicit and must not backdate an actionable signal.

## 8. Relationship to the Fractal Model / TTFM

The protected-swing detector is a reusable market-structure primitive that can be composed with the existing Fractal Model and TTFM components.

- The Fractal Model component can provide higher-timeframe directional context, points of interest, and time-window constraints.
- The Protected Swing component can confirm a swing at a liquidity sweep or FVG, establish an invalidation level, and optionally refine an entry on a lower timeframe.
- TTFM's lower-timeframe CISD/continuation logic can reuse the same protected-swing confirmation rule, provided the candle-series definition is shared and tested.
- The component must not independently invent daily bias, candle-two/candle-three bias rules, session windows, or targets that belong to the parent strategy.
- A protected swing can be used for both reversal confirmation and continuation entries. It is not limited to catching turning points.
- The same rule engine should operate on any supported timeframe; the source's explicit 1H-to-5m example is a configuration, not a hard-coded requirement.

## 9. Decisions and open items

The source explains the trading concept and gives chart examples, but leaves several implementation details undefined. The proposed defaults below are engineering starting points, not TTrades rules.

| # | Item | Proposed decision | Validation |
| --- | --- | --- | --- |
| 1 | Candle-series start | Select the most recent contiguous run of down-close candles associated with the candidate low (bullish), or up-close candles associated with the candidate high (bearish). | Hand-label video/PDF examples and compare detector output. |
| 2 | Confirmation level | Use the open of the first candle in the selected series; bullish close above, bearish close below. The lesson's 1H/5m example explicitly describes this level. | Compare `CLOSE_THROUGH_FIRST_OPEN` with close-through-full-series interpretations on all examples. |
| 3 | Series end | End the series at the candle immediately preceding the displacement/confirmation candle; determine how intervening opposite-color candles affect grouping. | Label multiple-run and interrupted-run examples; avoid look-ahead. |
| 4 | Doji handling | Treat dojis within tolerance as neutral and allow them inside a series without resetting it. | Sweep doji tolerance and compare labels. This is not specified by the source. |
| 5 | Maximum series length | Configure a maximum number of candles; no source value. | Compare lengths across timeframes and instruments; avoid tuning only to source examples. |
| 6 | Short-term swing definition | Use configurable left/right strength or a rolling prior high/low. | Compare causal definitions; ensure no future bars are used for live signals. |
| 7 | Liquidity sweep semantics | A trade beyond the reference high/low creates the sweep candidate; no minimum penetration is specified. | Test touch, one-tick penetration, and ATR-normalized penetration. |
| 8 | FVG selection | Use the most recent unmitigated FVG intersected by price; source does not define mitigation or selection. | Compare first-touch and any-overlap policies. |
| 9 | Candidate expiry | Expire after a configurable number of bars or when a new opposing context supersedes it. | Sweep expiry by timeframe; report false candidate persistence. |
| 10 | Invalidation semantics | Default to a trade beyond the protected extreme as immediate structural breach; separately test close-through invalidation. | Compare wick-breach vs close-breach outcomes. |
| 11 | Retest tolerance | Retest the series first-candle open within a configurable tick/point tolerance. | Test exact touch and tolerance bands. |
| 12 | Lower-timeframe entry | Require a lower-timeframe protected swing after retest; expose continuation condition without assuming a broker order type. | Compare confirmation-close and next-bar continuation fills. |
| 13 | Anticipatory entry | Disabled by default; label any pre-confirmation lower-timeframe setup as higher risk. | Compare only on separate, pre-registered research arm. |
| 14 | SMT | Record divergence as context; do not require it by default. | Compare protected-swing outcomes with/without SMT, using a fixed correlated-instrument mapping. |
| 15 | Stop refinement | Permit a closer lower-timeframe protected swing only if it remains structurally valid and does not increase initial risk. | Compare initial vs refined stop distributions and net expectancy. |
| 16 | Target | No universal target in the lesson; use parent-strategy target or test a 2R benchmark separately. | Report results by target policy; do not infer edge from the illustrative 2R example. |
| 17 | Session/timeframe | No fixed session or universal timeframe pair in this lesson. | Validate 1H/5m first because it is the explicit example, then test other pairs independently. |
| 18 | Multiple entries | One entry per confirmed protected swing by default. | Compare one vs multiple entries without double-counting correlated setups. |

## 10. Test and validation plan

- **Unit tests:** bullish/bearish liquidity sweep candidates; bullish/bearish FVG candidates; series detection; close-through confirmation; failed sweep without confirmation; reversal classification; continuation protected-swing sequence; retest; lower-timeframe confirmation; invalidation; optional SMT context.
- **Symmetry tests:** every bullish rule must have a mirrored bearish test, including price comparisons and stop placement.
- **State-machine tests:** every transition, including candidate expiry, unconfirmed sweep, retest timeout, lower-timeframe confirmation, cancellation, and invalidation.
- **Causality/no-look-ahead tests:** replay bars one at a time and compare with batch processing. No signal may appear before the confirmation candle closes. If swing detection uses right-side bars, the event timestamp must reflect when those bars became available.
- **Fixture tests:** convert the PDF's protected-swing diagrams and the lesson's reversal/continuation examples into hand-labelled fixtures. Include the example where the first sweep fails to confirm and the later sweep confirms a bearish protected high.
- **Lower-timeframe fixture:** reproduce the documented 1H protected-high → retest of series open → 5m FVG touch/high sweep → close below up-close series → short continuation sequence.
- **SMT tests:** verify divergence detection independently from protected-swing confirmation. A valid protected swing must still be possible with SMT disabled.
- **Backtests:** test each instrument and timeframe pair separately. Report win rate, average R, net expectancy, profit factor, maximum drawdown, trade frequency, stop distance, time-to-confirmation, and performance by context type (sweep vs FVG), direction, reversal/continuation, retest/no-retest, and SMT status.
- **Ablation tests:** compare (a) protected swing only, (b) sweep context vs FVG context, (c) higher-timeframe only vs HTF+LTF confirmation, (d) retest enabled/disabled, (e) SMT context on/off, and (f) initial vs refined stop.
- **Execution assumptions:** test next-bar fills and conservative intrabar stop/target ordering. Include commissions, spread, and slippage; never report gross results as net performance.
- **Walk-forward validation:** tune parameters on an earlier period and evaluate on a later untouched period. Freeze the candle-series policy and the invalidation rule before the final holdout.
- **Trial budget:** pre-register parameter sweeps and report the number of variants tested. Apply an appropriate multiple-testing correction or independent confirmation period when many variants are tried.
- **Labeling safeguards:** annotators must see only bars available at the decision time. Use independent labels for the candle series, context, confirmation, and invalidation; report inter-annotator agreement.
- **Comparison:** compare the component's signals with the existing TTFM/Fractal Model signals on identical data. Record agreement, disagreement, and whether protected-swing confirmation improves entry location or invalidation clarity.
- **Paper-trade gate:** require positive out-of-sample net expectancy with uncertainty bounds, a sufficient sample size for the claimed edge, and robustness across realistic cost assumptions before paper trading.
- The video and PDF examples are illustrative and selected. They do not establish expectancy or profitability.

## 11. Cost model

All performance results must be reported net of spread, commissions, exchange fees, and slippage.

- Use the existing trading platform's instrument-specific cost model rather than copying fixed dollar assumptions into this component.
- For a futures contract, calculate round-trip cost in currency from spread/slippage and per-side fees, then normalize by initial trade risk to obtain cost in R.
- Report gross R and net R separately, and identify the cost case used.
- Report results by stop-distance band. A protected-swing model may produce different stop distances across timeframes; a single average cost can hide the impact of very tight stops.
- If a fixed-R target is used for comparison, report the corresponding breakeven win rate after costs.
- Do not tighten a stop solely to improve the apparent reward-to-risk ratio. A refined stop must remain beyond a valid protected swing and pass the same execution-cost analysis.

## 12. Non-goals

- No discretionary judgment such as “this looks like a strong swing” is reproduced unless converted into an explicit, testable rule.
- No assumption that every liquidity sweep or FVG touch creates a protected swing.
- No assumption that SMT divergence is mandatory or sufficient.
- No universal entry order type, trigger offset, session window, or profit target is claimed by the source lesson.
- No claim of profitability. This is a specification for a testable implementation.
- No order routing, position sizing, portfolio allocation, or broker integration is implemented here.

## 13. Source references

The video page identifies the lesson as “Protected Swings – Understanding Trend and Invalidations.” Its chapter markers are used below. The accompanying TTrades lesson page and PDF are used to clarify the written definitions and chart examples.

| Topic | Video timestamp / source |
| --- | --- |
| Introduction and lesson PDF | 00:00–02:51 |
| Example 1 | 02:52–05:48 |
| Example 2 | 05:49–12:39 |
| Example 3 | 12:40–16:35 |
| Outro | 16:36–end |
| Definition and two formation contexts | TTrades lesson page, “What is a Protected Swing?” |
| Failed sweep vs confirmed protected high | TTrades lesson page, “Reversal to Bearish Trend” |
| Continuation protected highs | TTrades lesson page, “Continuation Using Protected High” |
| 1H-to-5m lower-timeframe refinement | TTrades lesson page, “Refining on Lower Timeframes” |
| SMT illustration | TTrades lesson PDF, page 2 |
| Protected swing illustration | TTrades lesson PDF, page 1 |

### Source-derived rules vs. engineering interpretations

Source-derived:
- A protected low/high is expected to hold while the corresponding bullish/bearish trend continues.
- Two formation contexts are described: liquidity sweep of a short-term high/low and FVG interaction.
- A close through the associated opposing candle series is required; a sweep alone is insufficient.
- Protected swings provide directional structure and invalidation/stop references.
- Protected swings can support reversals and continuation setups.
- A higher-timeframe series-open retest can be followed by lower-timeframe protected-swing/CISD confirmation and continuation entry.
- Stops are placed beyond the protected swing; a closer protected swing after CISD can refine the stop.
- Anticipatory lower-timeframe entries before higher-timeframe confirmation are riskier.
- SMT appears in the supporting PDF, but is not stated as a mandatory condition in the written lesson.

Engineering interpretations requiring validation:
- Exact short-term swing algorithm and sweep penetration threshold.
- Exact candle-series grouping, doji handling, and maximum series length.
- Using the first candle's open as the universal confirmation level.
- Candidate expiry, retest tolerance, and wick-vs-close invalidation semantics.
- Continuation order mechanics and target policy.
- Any numeric defaults in section 3 or 9.

Version 0.1 establishes the initial implementation contract while explicitly separating the lesson's stated concepts from assumptions that must be validated against the video/PDF examples and historical data.
