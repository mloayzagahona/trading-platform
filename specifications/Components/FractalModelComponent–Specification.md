# Fractal Model Component – Specification

Draft v0.5 · December 10, 2026 · Trading bot (Java / Spring Boot / TA4J) · 
Sources: TTrades video “The Only Trading Strategy You Need For 2027” (transcript) and its slide PDF · Video: https://www.youtube.com/watch?v=vAuxN-hcUcc · 
Related video (TTFM Strategy): https://www.youtube.com/watch?v=v1X8UMWgWmI

## 1. Purpose and scope

This document specifies a component that implements a multi-timeframe "fractal model": a daily directional bias, a confirmation that the daily wick has formed, and an entry taken on a continuation using the same pattern on a smaller timeframe pair. It targets MNQ and MGC via IBKR and is designed to sit beside the existing TTFM 3-step scalping component (hourly bias, 15m swing, 1m fractal entry).

The core idea is that the same pattern repeats on every timeframe. The component therefore takes the timeframes as configuration instead of hard-coding them, so the daily model and the TTFM model are two configurations of one engine.

In scope: bias detection, wick confirmation, entry detection, stop and target rules, a state machine, TA4J building blocks, and a test plan. Out of scope: order routing (handled by the existing IBKR layer), position sizing policy, and any LLM involvement in the signal path.

## 2. Model overview

1. **Daily bias.** Detect a candle-two or candle-three closure on the daily series. This gives a direction (long or short) for the target day.
2. **Intraday reversal (wick confirmation).** During the target day, wait for evidence that the daily wick has formed: the low of day for a long bias, the high of day for a short bias. Evidence is a 4H candle-two closure, an hourly change in the state of delivery, or both.
3. **Aligned fractal entry.** Run the same pattern again on a smaller pair (4H with 15m, or 1H with 5m). A higher-timeframe closure aligned with the bias, plus an intra-candle change in the state of delivery on the lower timeframe, forms the wick of the higher-timeframe candle. Enter on the continuation after it.
4. **Exit.** Fixed R target (default 2R) or a time-based exit at the end of the entry timeframe candle or the end of the trading day.

All timeframes end up pointing the same way, and the trade is effectively a higher low (long) or lower high (short) within an aligned trend.

## 3. Configuration

The engine is driven by a configuration object (proposed name: FractalModelConfig).

- **biasTimeframe**: default 1D.
- **reversalTimeframes**: default 4H and 1H.
- **entryPairs**: ordered list of (higher timeframe, lower timeframe) pairs. Defaults: (4H, 15m) and (1H, 5m). The source slides show the full ladder of (higher, lower) pairs: (1W, 4H), (1D, 1H), (4H, 15m), (1H, 5m), (30m, 3m) and (15m, 1m), so any pair on the ladder should be configurable.
- **sessionProfile**: maps a time window to an entry pair. Proposed defaults: New York session uses (1H, 5m); overnight uses (4H, 15m). Windows are in US Eastern time.
- **confirmationMode**: BOTH (4H closure and hourly CISD required) or ANY (either suffices). Default ANY, matching the source checklist (4H closure or 1H CISD); BOTH is the stricter variant the video calls ideal, kept for backtest comparison.
- **rTarget**: default 2.0.
- **exitMode**: FIXED\_R, END\_OF\_HTF\_CANDLE, END\_OF\_DAY, or HTF\_TARGET.
- **stopBufferTicks**: buffer beyond the wick extreme. Default 0 pending backtests.
- **maxAttemptsPerBias**: default 1, maximum 2 (see section 9).
- **escalateOnNoSetup**: if true, retry with the next larger lower-timeframe (for example 5m to 15m) when the configured pair produces no clean setup. Default true.
- **maxWickFraction**: maximum share of the bias candle’s range that the wick may use, measured from the target-day open to the running extreme. Default 0.25.
- **confirmationCutoff** and **entryCutoff**: latest times (ET) for wick confirmation and for new entries. Defaults 11:00 and 14:00.
- **dayBoundary**: start of the trading day (ET). Default 18:00.
- **tradingCalendar**: the daily candle spans the CME futures session from the 18:00 ET open to the 17:00 ET close, with no trading Monday through Thursday 17:00 to 18:00 ET (maintenance halt). The engine must not expect bars inside that window, and candle aggregation must bridge it without splitting a session in two.
- **entryOffsetTicks**: offset of the entry stop order beyond the trigger candle's extreme. Default 2.
- **minRoomR**: minimum room to the nearest objective, in R. Default equal to rTarget.
- **maxInterleavedCandles**: number of small interrupting candles tolerated inside a CISD run. Default 1.

The TTFM component can be expressed as the same engine with bias on 1H, reversal on 15m and entry on 1m.

## 4. Definitions

Candles are numbered relative to a reference candle: C1 is the reference, C2 the next, C3 the one after. All rules below are evaluated on closed bars only, never on a forming bar.

**Candle-two closure (bullish).** C2 trades below C1's low and closes back above C1's low. The target day is the candle after C2. Bearish is the mirror: C2 trades above C1's high and closes back below it.

**Candle-three closure (bullish).** C2 closes below C1's low without reclaiming it. C3 then closes above the top of C2's body, meaning the higher of C2's open and close. The expected expansion candle is C4. Bearish is the mirror, with C3 closing below the bottom of C2's body.

**Equilibrium (EQ).** The 50 percent level of a reference candle's range. In the source slides it is the 50 percent level of the bias candle, the candle before the target day: for a long bias the target day's wick should hold above it, and the mirror for a short bias. When C2 closes against the swing (a bearish C2 at a bullish swing), EQ is measured from C2’s close to its extreme; when C2 closes with the swing, and for C3, the full candle range is used. This follows the author’s equilibrium guide as quoted in the external review and is not yet verified against the guide itself. On the 4H reversal timeframe the same level is taken on the 4H candle-two range.

**Fair value gap (FVG).** A three-candle imbalance: for a bullish gap, the high of the first candle is below the low of the third; bearish is the mirror. The gap is the zone between them.

**Swing point and protected swing.** A swing low is a low with a configurable number of higher lows on each side. A protected swing is a swing that formed the leg which broke structure. Left and right strength are parameters, default 2 each.

**Wick.** The extreme of the target candle on the bias side: the low for a long bias, the high for a short bias. While the candle is still forming, the wick extreme is its running extreme at the time of evaluation; a later extreme beyond a confirmed wick voids the confirmation (section 5.2). "The wick has formed" means we have enough evidence that price will not return to that extreme during the candle.

**Change in the state of delivery (CISD).** Proposed working definition, to be validated against the source examples: after a run of consecutive candles in one direction, price closes beyond the open of the first candle of that run, in the opposite direction. Small candles that interrupt the run are ignored up to maxInterleavedCandles (default 1), following the author’s rule to ignore smaller candles within a larger series. An intra-candle CISD is the same event detected on the lower timeframe inside a single higher-timeframe candle. The run may begin before that candle opens, in the previous higher-timeframe candle. As read from the source charts, it is drawn as a level at the top of the last down-leg before the low (long case), and the wick is treated as formed once a candle closes above it. That matches this definition, but the source states no formal rule, so the definition remains an assumption.

**Continuation.** After the wick-forming CISD, entry is a stop order 2 ticks beyond the high (long) or low (short) of the candle that closed through the CISD level (section 9, item 3). The source's 1H/5m and 4H/15m charts show this entry with the stop at the swing low and a 2R target box. This is read from the charts, not stated, so the trigger still needs validation.

## 5. Stage requirements

### 5.1 Stage 1 – Daily bias

- Evaluate at each daily close.
- Emit a DailyBias containing direction, type (C2 or C3 closure), the closure candle's range and EQ, and the target day.
- No bias is emitted when neither closure applies. The engine stays idle for that day.
- **Precedence:** evaluate bullish and bearish C2 and C3 closures together. If both directions hold on the same close (for example an outside candle that sweeps both sides of C1), emit no bias and log a conflict. If one direction holds under both C2 and C3, emit a single bias of type C2.
- **Point of interest:** the closure must form at a daily point of interest: a daily swing high or low, a daily FVG or, when neither is present, an opposing candle. Otherwise no bias is emitted. The kind that matched is recorded on the DailyBias.
- The bias is valid for one target day only.

### 5.2 Stage 2 – Wick confirmation

- Start monitoring when the target day opens.
- **4H confirmation:** a 4H candle-two closure in the bias direction. It must reach into a 4H FVG; if the 4H candle-two range contains no FVG, the close must instead respect the correct half of that range's EQ (above EQ for a long bias, below for a short bias).
- **1H confirmation:** a 1H CISD in the bias direction that forms after the extreme.
- Satisfaction follows confirmationMode.
- **Timing preference:** confirmation that arrives early in the day is preferred. A configurable cutoff (11:00 ET by default) rejects confirmations that arrive too late to leave enough range. The target day's wick should also be small relative to the bias candle’s range (the source slides label this “Small Wick”), enforced by a configurable maximum wick fraction (25% by default), because a large wick uses up the time and range the expansion needs. Wick size is the distance from the target-day open to the running extreme, so the filter never uses the target candle’s final range, which is unknown until it closes. A 1H close on the wrong side of the bias candle's EQ voids the bias for the day.
- **Invalidation:** if price trades beyond the wick extreme after confirmation, the confirmation is voided and the engine returns to monitoring. If this happens a configurable number of times, the engine stands down for the day.
- **Failure to confirm:** price continuing to make new extremes against the bias with no closure is not confirmation. The engine waits. The source describes this as not trusting the wick yet.

### 5.3 Stage 3 – Aligned fractal entry

- Select the entry pair from sessionProfile.
- On the higher timeframe, require a C2 or C3 closure aligned with the bias, forming at or into a point of interest (a higher-timeframe FVG, or the correct half of the EQ of that candle-two range). A closure is into a zone when the candle’s range overlaps the zone.
- On the lower timeframe, require an intra-candle CISD, which marks the higher-timeframe wick as formed.
- Arm entry after the CISD. Trigger on a continuation as defined above.
- **Target check:** the 2R target must lie within the objectives to the left, such as the previous day's high or low. If the nearest objective is closer than minRoomR, skip the trade.
- **Escalation:** if the configured pair gives no clean setup (no usable point of interest or continuation), and escalateOnNoSetup is true, repeat the logic one lower-timeframe step up, for example 5m to 15m. The 4H wick confirmation remains the gate.

### 5.4 Stage 4 – Risk and exit

- **Stop:** beyond the lower-timeframe wick extreme (the protected swing), plus stopBufferTicks. Optional refinement (stopRefinement, off by default): wait for a closer protected swing, or place the stop at the swing candle’s body instead of its wick, provided the refined stop lies beyond the 50% level of the opposing run.
- **Target:** per exitMode. FIXED\_R uses rTarget times initial risk. Time-based exits close at the end of the entry-timeframe candle or at the trading-day end. HTF\_TARGET uses a marked higher-timeframe objective. The objective is the nearest swing in the bias direction that has not been taken out, on the higher timeframe of the entry pair (an hourly swing for a 1H/5m entry), counting only the last three candles of that timeframe including the current one. The default stays FIXED\_R; HTF\_TARGET is kept as a comparison arm. The timeframe rule is as quoted in the external review and is not yet verified against the author’s target guide.
- **Invalidation exit:** an optional rule to exit if price closes back through the wick extreme on the entry timeframe.
- **Trading day boundary:** 18:00 ET by default (see section 9).

## 6. State machine

States: IDLE, BIAS\_SET, WICK\_MONITORING, WICK\_CONFIRMED, ENTRY\_ARMED, IN\_TRADE, DONE, STOOD\_DOWN.

- IDLE to BIAS\_SET: a daily closure produces a DailyBias.
- BIAS\_SET to WICK\_MONITORING: the target day opens.
- WICK\_MONITORING to WICK\_CONFIRMED: confirmation criteria met.
- WICK\_CONFIRMED to WICK\_MONITORING: wick extreme violated (invalidation).
- WICK\_CONFIRMED to ENTRY\_ARMED: higher-timeframe closure and lower-timeframe CISD both present.
- ENTRY\_ARMED to IN\_TRADE: continuation trigger fires and the target check passes.
- IN\_TRADE to DONE: stop, target, or time exit.
- ENTRY\_ARMED to WICK\_CONFIRMED: the entry stop order is cancelled (a lower-timeframe candle closes back through the CISD level, or the higher-timeframe candle closes) while attempts remain and the entry cutoff has not passed.
- ENTRY\_ARMED to STOOD\_DOWN: the entry cutoff passes with no fill.
- IN\_TRADE to WICK\_MONITORING: stopped out with attempts remaining; a fresh confirmation is required before another entry.
- Any state to STOOD\_DOWN: day end, attempt limit reached, or confirmation cutoff passed.

The engine keeps one state machine per bias per instrument. State changes are driven by closed-bar events only.

## 7. Implementation outline (TA4J)

- **Timeframe aggregation:** build the 4H, 1H, 15m, 5m and 1D BarSeries from the base 1m feed so every timeframe shares one source of truth, anchored by timestamp: 4H candles start at the dayBoundary (18:00 ET) and every 4 hours after, and daily bars span the session set in section 9.
- **Backtest fill mechanics:** entry stop orders fill on the open of the bar after the trigger bar, never on the trigger bar itself. On a bar where both the stop and the target are touched, assume the stop is hit first (conservative). Signals are computed on the back-adjusted continuous series; costs are computed on actual contract prices (section 11).
- **Indicators and rules:** CandleTwoClosureRule, CandleThreeClosureRule, FairValueGapIndicator, SwingPointIndicator, EquilibriumIndicator, ChangeInStateOfDeliveryRule, ContinuationTriggerRule.
- **Engine:** FractalModelEngine owns the state machine and consumes bar-close events across timeframes in timestamp order. Higher-timeframe bars are only visible once closed, which prevents look-ahead bias.
- **Output:** a TradeSignal (direction, entry, stop, target, exit mode, model name, configuration id, a validUntil time, cancellation conditions and an optional maxChaseTicks) handed to the existing execution layer. validUntil is the earlier of the entry cutoff and the close of the higher-timeframe candle; the cancellation conditions are those of section 5.3. The interface should match whatever the TTFM component emits.
- **Determinism:** the signal path is fully rule-based and reproducible, so any backtest result can be replayed bar for bar. Any LLM or agent use stays outside the signal path, for example journaling or explanation.
- **Logging:** each state transition is logged with the bar timestamps and values that caused it, to support review of discretionary-looking decisions.

## 8. Relationship to TTFM

TTFM runs hourly bias, 15m swing and 1m fractal entry. This model runs daily bias, 4H/1H reversal and 4H-15m or 1H-5m entry. The stages map one to one: bias, wick or swing confirmation, aligned fractal entry. The implementation should share the pattern rules, state machine and signal types, differing only in configuration and in the session and time-based-exit logic. This also allows the two to be run together and compared on the same data.

## 9. Decisions and open items

The source leaves these points undefined. Items 1 to 3 read the slide charts; items 4 to 9 are starting values chosen for this spec, not taken from the source, and the backtest decides them.

| # | Item | Decision | Validation |
| --- | --- | --- | --- |
| 1 | CISD (long) | Take the most recent run of consecutive bearish candles that ends at the swing low; a doji continues the run. The level is the open of the run's first candle. CISD fires on the first candle that closes above it. Shorts mirror this. | Hand-label the source's silver and oil charts and check the detector agrees. |
| 2 | EQ breach | EQ is 50% of the bias candle's range. It is measured as defined in section 4. A 1H close on the wrong side of it voids the bias for the day. A wick through it that closes back inside is allowed and logged. | Compare wick-through days with close-through days in the backtest. |
| 3 | Continuation entry | After the CISD, place a stop order 2 ticks beyond the high (long) or low (short) of the candle that closed through the CISD level. The stop sits at the swing that formed the wick. Cancel if a candle closes back through the CISD level, or when the higher-timeframe candle closes. | Check against the source's 1H/5m and 4H/15m examples; test offsets of 0 to 4 ticks. |
| 4 | Small wick | The target day's wick may use at most 25% of the bias candle’s range, measured from the target-day open to the running extreme. The figure was read roughly off a completed candle in the source’s example, so it must be re-derived under this definition. | Sweep 15% to 35% in the backtest. |
| 5 | Daily candle boundary | 18:00 ET, the CME futures session open, with 4H candles anchored to the same time. | Backtest against a 00:00 ET boundary, since the source's convention is unknown. |
| 6 | Attempts per bias | One trade per bias. A second attempt only after a stop-out, with a fresh confirmation and a new setup before the entry cutoff. Hard cap of 2. | Compare one attempt with two on expectancy and drawdown. |
| 7 | Time cutoffs | Wick confirmation by 11:00 ET; new entries until 14:00 ET. | Sweep the cutoff hours and keep values that are stable across periods. |
| 8 | Room to objective | Skip the trade if the nearest unswept objective on the left (previous day's high or low, or a higher-timeframe swing) is closer than rTarget in R. | Test minimum room from 1R to 3R. |
| 9 | Instrument behavior | One configuration per instrument (MNQ, MGC); parameters are not shared between them. | Separate backtests and walk-forward runs per instrument. |
| 10 | Maintenance halt | No trades Monday to Thursday 17:00 to 18:00 ET (CME halt); the daily candle bridges the gap. | Replay a week containing the halt and check no signals or orders land inside the window. |

## 10. Test and validation plan

- **Unit tests:** hand-labelled fixtures for each rule, including the C2 and C3 closures in both directions, FVG detection, swing strength, CISD and the continuation trigger. The video's silver (short) and oil (long) examples become the first end-to-end fixtures.
- **State machine tests:** every transition including invalidation, order cancellation, stand-down and escalation.
- **No look-ahead check:** replaying a day bar by bar must give the same signals as a batch run.
- **Precedence and causality tests:** outside candles that fire both bullish and bearish closures must give no bias; the wick extreme and the small-wick filter must use only data available at the evaluation time.
- **Backtests:** MNQ and MGC history, split by entry pair, confirmationMode, session profile and exitMode. Metrics: win rate, average R, expectancy, drawdown, trades per day, and results by time of confirmation. Also count conflict days, to show how many signals the precedence rule discards.
- **Walk-forward validation:** tune parameters on one period and test on a later one, to limit overfitting on hand-picked examples. Before the first backtest, fix every default in section 9 and the held-out period by date, and log every parameter sweep that is run, so the number of trials is known.
- **Trial budget:** cap pre-registered parameter sweeps at roughly 50. Results found after more trials than that get a Bonferroni correction, or a reality check: screen on one period and confirm on another. Report both the raw and the corrected significance so the reader can see how much of the edge could be selection.
- **Bare-trigger falsification (before M2):** before any rule group is added, run the bare continuation trigger alone in a research notebook on years of 1m data, per instrument and session. Record the trigger frequency and the net expectancy (section 11 cost cases). The framework review's Table 5 sets the sample needed to resolve an edge: about 3,270 trades for a 0.05R edge at 95% confidence, about 830 for a 0.10R edge, at roughly 1.5R standard deviation per trade. Add rule groups incrementally from the bare trigger and keep the bare trigger's result as the falsification baseline.
- **Labelling safeguards:** annotators see only the bars that exist at the decision time — the right-hand side of every chart is hidden. Two independent annotators label each fixture set, and a third breaks ties; their agreement rate is the ceiling on label quality and is reported with the fixtures. Label hours are drawn at random from the sample period, not chosen to resemble the author's examples.
- **Comparison:** run against TTFM on the same data to see whether the two disagree on direction or entries.
- **Paper-trade gate (M5):** start paper trading only when all three hold, on data not used for parameter selection: the 95% confidence interval lower bound of net expectancy is above zero; the sample size reaches the framework review's Table 5 for the claimed edge; and the result holds in the base cost case plus at least one other cost case from section 11.

The example trades in the source are selected, so they say nothing about expectancy. The backtests decide whether the model is worth trading.

## 11. Cost model

Fills are never assumed to be free. Costs are charged in R so every reported result is net.

- Cost in R per trade: `c = (s·v + 2f) / (d·v)` where `s` = spread (index points), `v` = value of one index point per contract (USD 0.50 for MNQ and MYM), `f` = per-side commission plus fee, `d` = stop distance in index points.
- Breakeven win rate for a T:1 reward target: `p = (1 + c) / (T + 1)`.
- Cost cases: low = 1-tick spread, `f = $0.25`/side; base = 1-tick spread, `f = $0.40`/side; high = base plus one tick of stop slippage and `f = $0.60`/side. Round-trip base cost: USD 1.30 on MNQ/MYM, USD 1.80 on MGC (10 oz × $0.10 tick = USD 1.00 per 0.10 oz).
- Base-case cost in R and breakeven win rate at a 2R target (MNQ/MYM; MGC), from the framework review's Table 4:

  | Stop distance | Cost in R (MNQ/MYM; MGC) | Breakeven win rate (MNQ/MYM; MGC) |
  |---|---|---|
  | 8 ticks | 0.325; 0.225 | 44.2%; 40.8% |
  | 16 ticks | 0.163; 0.113 | 38.8%; 37.1% |
  | 32 ticks | 0.081; 0.056 | 36.0%; 35.2% |
  | 64 ticks | 0.041; 0.028 | 34.7%; 34.3% |
  | 128 ticks | 0.020; 0.014 | 34.0%; 33.8% |

  The no-cost benchmark at T = 2 is 1/(T+1) = 33.3%; the table shows how much of that the stop distance erodes.
- Because the risk-reward gate (§5.3 target check with minRoomR, §5.4 risk and exit) can be gamed by tightening stops until the ratio looks good, either apply the gate to net R values or set a minimum stop distance per instrument so cost in R cannot be inflated away.
- Falsification test for cost sensitivity: run the edge analysis by stop-distance band (the bands above) rather than as a single average; a real edge should survive across bands, an artifact of one stop size should not.
- Reporting rule: all expectancy results state net R with the named cost case, and win rate is shown against the breakeven for that case.

## 12. Non-goals

- Discretionary judgment calls such as "I don't trust this price action" are not reproduced. They are replaced by explicit rules and an invalidation step, which will make the model more rigid than the discretionary version.
- No claim of profitability. This is a specification for a testable implementation.

## 13. Source references

Slide numbers refer to the numbered slides of the “One Model For 2027” PDF; the cover and the resources page are unnumbered. The video timestamps below cover the lesson segments behind this spec.

| Topic | Video timestamp |
| --- | --- |
| Three-step structure (daily bias, intraday setup, entry) | 00:58–01:37 |
| Entry trigger | 01:37–05:03 |
| Wick confirmation | 05:03–06:53 |
| Stop placement | 18:32–20:52 |
| Session profile | 20:52–21:41 |
| Exits | 21:41–22:37 |
| Target | 24:38–26:38 |
| Trade management | 26:38–29:23 |
| Sizing | 32:38–33:09 |
| Timeframe pair | 39:41–41:01 |

Version 0.5 (10 December 2026) applies the remaining fixes from the external review of the TTFM Scalping Framework specification (9 December 2026): the trading-calendar halt row in section 9, backtest fill mechanics and timestamp anchoring in section 7, a cost model as new section 11 with the review's Table 4 reference numbers, trial budget and bare-trigger falsification and labelling safeguards in section 10, the paper-trade gate for M5, and the video timestamps above. Version 0.4 applied the review's precedence, running-extremes, state-transition, definition, signal-validity and citation fixes; the review's remaining defects (D5, D6, D8) are TTFM-specific and do not apply here.

| Rule | Slide |
| --- | --- |
| Four-step checklist | 1 |
| Candle-two and candle-three closures | 2 |
| Daily EQ, bullish and bearish | 3 and 4 |
| Intraday reversal (1H CISD, 4H closure) | 5 to 7 |
| 4H/15m fractal entry | 8 and 9 |
| 1H/5m fractal entry | 10 to 12 |
| Entry with a +2 tick offset | 11 |
| Small wick (expansion alignment) | 13 |
| Time-based exit | 14 |
| Timeframe ladder (strip under the charts) | 8 to 12 |
