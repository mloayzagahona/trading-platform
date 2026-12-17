# Fractal Model Component – Specification

Draft v0.6 · December 10, 2026 · Trading bot (Java / Spring Boot / TA4J) · 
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
4. **Exit.** Fixed R target (default 2R) or a time-based exit at the end of the higher timeframe of the entry pair or the end of the trading day.

All timeframes end up pointing the same way, and the trade is effectively a higher low (long) or lower high (short) within an aligned trend.

## 3. Configuration

The engine is driven by a configuration object (proposed name: FractalModelConfig).

- **biasTimeframe**: default 1D.
- **reversalTimeframes**: default 4H and 1H.
- **entryPairs**: ordered list of (higher timeframe, lower timeframe) pairs. Defaults: (4H, 15m) and (1H, 5m). The source slides show the full ladder of (higher, lower) pairs: (1W, 4H), (1D, 1H), (4H, 15m), (1H, 5m), (30m, 3m) and (15m, 1m), so any pair on the ladder should be configurable.
- **sessionProfile**: proposed research defaults in America/New_York: overnight [18:00, 09:30) uses (4H, 15m); New York [09:30, 14:00) uses (1H, 5m). No new entries from 14:00 to session close. Intersect windows with the instrument calendar; these are strategy windows, not exchange session definitions.
- **confirmationMode**: BOTH (4H closure and hourly CISD required) or ANY (either suffices). Default ANY, matching the source checklist (4H closure or 1H CISD); BOTH is the stricter variant the video calls ideal, kept for backtest comparison.
- **rTarget**: default 2.0.
- **exitMode**: FIXED\_R, END\_OF\_HTF\_CANDLE, END\_OF\_DAY, or HTF\_TARGET.
- **stopBufferTicks**: buffer beyond the wick extreme. Default 0 pending backtests.
- **minStopTicks**: proposed initial minimum 8 ticks for MNQ and 8 ticks for MGC, independently configurable and subject to cost sensitivity tests. Reject tighter stops rather than widening them artificially.
- **maxWickInvalidations**: proposed default 2; stand down when reached.
- **stopRefinement**: default false.
- **maxAttemptsPerBias**: default 1, maximum 2 (see section 9).
- **escalateOnNoSetup**: if true, retry with the next larger lower-timeframe (for example 5m to 15m) when the configured pair produces no clean setup. Default true.
- **maxWickFraction**: maximum share of the bias candle’s range that the wick may use, measured from the target-day open to the running extreme. Default 0.25.
- **confirmationCutoff** and **entryCutoff**: latest times (ET) for wick confirmation and for new entries. Defaults 11:00 and 14:00.
- **dayBoundary**: start of the trading day (ET). Default 18:00.
- **tradingCalendar**: use an instrument-specific CME calendar in America/New_York, including DST, weekends, holidays and early closes. Normal session [18:00, 17:00 next day); Monday–Thursday maintenance [17:00, 18:00); Friday close to Sunday open is closed. No synthetic bars during closures. A daily bar ends at the session close; it never bridges the maintenance halt into the next session. Early closes truncate bars and entry windows; cancel pending orders and flatten by the configured session close.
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
- **Point of interest:** require the C2/C3 formation to overlap a previously available directional daily swing level or daily FVG. If neither matches, the opposing-candle fallback is restricted to the most recent completed opposite-color daily candle preceding a confirmed directional structure break within the previous 20 completed daily bars (proposed lookback, configurable as poiLookbackBars). For longs, a later completed candle must have closed above a previously confirmed swing high; for shorts, below a confirmed swing low. The opposing candle body must not have been revisited between that break and the current formation, and the formation must overlap that body. All evidence must be available at the bias close; exclude C2/C3 from the reference search. Record the matched POI and reject/log no-POI days. This fallback is an engineering interpretation, not a verified source rule.
- The bias is valid for one target day only.

### 5.2 Stage 2 – Wick confirmation

- Start monitoring when the target day opens.
- **4H confirmation:** a 4H candle-two closure in the bias direction. It must reach into a 4H FVG; if the 4H candle-two range contains no FVG, the close must instead respect the correct half of that range's EQ (above EQ for a long bias, below for a short bias).
- **1H confirmation:** a 1H CISD in the bias direction that forms after the extreme.
- Satisfaction follows confirmationMode.
- **Timing preference:** confirmation that arrives early in the day is preferred. A configurable cutoff (11:00 ET by default) rejects confirmations that arrive too late to leave enough range. The target day's wick should also be small relative to the bias candle’s range (the source slides label this “Small Wick”), enforced by a configurable maximum wick fraction (25% by default), because a large wick uses up the time and range the expansion needs. Wick size is the distance from the target-day open to the running extreme, so the filter never uses the target candle’s final range, which is unknown until it closes. 
- **Invalidation:** a 1H close strictly below bias EQ for longs or above it for shorts voids the bias for the day; equality is allowed. Cancel pending entries and, if in a trade, request an exit at the next executable price (proposed policy). A wick-only EQ breach is logged but does not void bias. If price trades beyond the confirmed wick extreme, cancel pending entries and return to monitoring only if confirmation cutoff and invalidation limit permit; otherwise stand down. Existing positions retain protective orders until exit; see section 6.
- **Failure to confirm:** price continuing to make new extremes against the bias with no closure is not confirmation. The engine waits. The source describes this as not trusting the wick yet.

### 5.3 Stage 3 – Aligned fractal entry

- Select the entry pair from sessionProfile.
- On the higher timeframe, require a C2 or C3 closure aligned with the bias, forming at or into a point of interest (a higher-timeframe FVG, or the correct half of the EQ of that candle-two range). A closure is into a zone when the candle’s range overlaps the zone.
- On the lower timeframe, require an intra-candle CISD, which marks the higher-timeframe wick as formed.
- Arm entry after the CISD. Trigger on a continuation as defined above.
- **Target check:** the configured R target must fit within the nearest known unswept objective in the trade direction. Reject if room is below minRoomR or stop distance is below minStopTicks. Check at arming using planned entry and again at fill using actual entry; if a resting order fills despite failing the recheck, record the fill and exit at the next executable price rather than deleting it from the backtest.
- **Escalation:** if the configured pair gives no clean setup and escalateOnNoSetup is true, retry with the next larger lower timeframe (e.g. 5m to 15m). The original wick-confirmation gate remains valid according to confirmationMode (ANY or BOTH); escalation must not silently require 4H confirmation under ANY.

### 5.4 Stage 4 – Risk and exit

- **Stop:** beyond the lower-timeframe wick extreme (the protected swing), plus stopBufferTicks. Optional refinement (stopRefinement, off by default): wait for a closer protected swing, or place the stop at the swing candle’s body instead of its wick, provided the refined stop lies beyond the 50% level of the opposing run.
- **Target:** per exitMode. FIXED_R uses rTarget times initial risk measured from actual fill. END_OF_HTF_CANDLE exits at the end of the active higher-timeframe entry candle; END_OF_DAY exits by the actual session close. HTF_TARGET uses the nearest known unswept swing in the bias direction on the higher timeframe of the entry pair, within the last three candles including the current one; only already confirmed swing information is eligible. The target-guide rule remains unverified. Default FIXED_R.
- **Invalidation exit:** an optional rule to exit if price closes back through the wick extreme on the entry timeframe.
- **Trading day boundary:** 18:00 ET by default (see section 9).

## 6. State machine

States: IDLE, BIAS_SET, WICK_MONITORING, WICK_CONFIRMED, ENTRY_ARMED, IN_TRADE, DONE, STOOD_DOWN.

| From | Event / guard | To |
| --- | --- | --- |
| IDLE | Daily close produces valid DailyBias | BIAS_SET |
| BIAS_SET | Target session opens | WICK_MONITORING |
| WICK_MONITORING | Confirmation criteria met at or before confirmationCutoff | WICK_CONFIRMED |
| WICK_CONFIRMED / ENTRY_ARMED | Confirmed wick breached; cancel pending order; fresh confirmation still possible and invalidation limit not reached | WICK_MONITORING |
| WICK_CONFIRMED / ENTRY_ARMED | Confirmed wick breached and fresh confirmation no longer permitted | STOOD_DOWN |
| WICK_CONFIRMED | Aligned HTF closure and LTF CISD, risk gates pass, before entry cutoff | ENTRY_ARMED |
| ENTRY_ARMED | Execution reports fill | IN_TRADE |
| ENTRY_ARMED | CISD close-back or HTF candle expiry; bias and wick remain valid, attempts remain and before entry cutoff | WICK_CONFIRMED |
| ENTRY_ARMED | Entry expiry/cancellation with no further eligible setup | STOOD_DOWN |
| IN_TRADE | Stop-out; attempts remain, bias valid, invalidation limit not reached, fresh confirmation still possible before cutoff | WICK_MONITORING |
| IN_TRADE | Stop-out with retry ineligible, target, time exit or invalidation exit completed | DONE |
| BIAS_SET / WICK_MONITORING | Confirmation cutoff reached without valid confirmation | STOOD_DOWN |
| WICK_CONFIRMED / ENTRY_ARMED | Entry cutoff reached without fill | STOOD_DOWN |
| BIAS_SET / WICK_MONITORING / WICK_CONFIRMED / ENTRY_ARMED | EQ invalidation, session end or applicable limit reached; cancel pending orders | STOOD_DOWN |
| IN_TRADE | EQ invalidation or session end | IN_TRADE until exit fill is reported; then DONE |
| DONE / STOOD_DOWN / IDLE | Next daily close, after prior-session orders and positions are reconciled | IDLE, then evaluate next bias |

One state machine per instrument and bias. Signal decisions use closed bars; execution fills, protective stops and calendar events are separate timestamped events. Count attempts on entry fills, not order submissions. Count distinct confirmed-wick invalidations once each. At a shared timestamp process completed bars and invalidation before arming new orders; confirmation at the cutoff is allowed, but no new order or simulated fill at or after the entry cutoff. Existing resting orders may have filled before a bar-close cancellation becomes observable; never erase such fills. A filled position remains IN_TRADE until an exit is confirmed. Do not reset while an unresolved position or order exists; block new entries and reconcile. A confirmation cutoff does not cancel an already confirmed setup. Retry guards are mutually exclusive with terminal stop-out guards.

## 7. Implementation outline (TA4J)

- **Timeframe aggregation:** build 4H, 1H, 15m, 5m and 1D BarSeries from the base 1m feed. Normal 4H intervals are 18–22, 22–02, 02–06, 06–10, 10–14 and 14–17 ET (final bar is 3 hours). Label the final bar as truncated; proposed default: exclude truncated 4H bars from C2/C3 pattern detection, but retain them for aggregation and risk monitoring. Apply the same rule to holiday-truncated HTF bars. Use actual session boundaries and timezone-aware timestamps; the 14:00 cutoff prevents new entries in the final normal 4H bar.
- **Backtest fill mechanics:** distinguish the CISD confirmation bar from the trigger bar. Arm a resting stop only after the CISD bar closes; first eligible base 1m bar starts at or after arming and before validUntil. The trigger bar is the first eligible bar whose high reaches the buy-stop level or low reaches the sell-stop level. Default resting-stop simulation fills on that bar at the stop price, or at the open if it gaps beyond the stop (buy: max(open, stop); sell: min(open, stop)), plus modeled adverse slippage. A separate research arm uses the next bar open after the trigger bar, provided validity has not expired; this is a delayed execution model, not a resting stop. Protective stop gaps fill at the worse of stop and open; if both stop and target are touched, assume stop first. On entry bars with ambiguous ordering, assume adverse stop if touched and do not credit a target unless its post-entry occurrence is established. Use back-adjusted continuous series for signals and map levels to actual contract prices before execution and cost calculation; never trade across a roll without explicit mapping. Record all fills and reject unavailable data rather than fabricating prices.
- **Indicators and rules:** CandleTwoClosureRule, CandleThreeClosureRule, FairValueGapIndicator, SwingPointIndicator, EquilibriumIndicator, ChangeInStateOfDeliveryRule, ContinuationTriggerRule.
- **Engine:** FractalModelEngine owns the state machine and consumes bar-close events across timeframes in timestamp order. Higher-timeframe bars are only visible once closed, which prevents look-ahead bias.
- **Output:** TradeSignal includes direction, planned entry, stop, target, exit mode, model name, configuration id, validUntil, cancellation conditions and optional maxChaseTicks. validUntil is the earliest of entry cutoff, active HTF candle close and session close; expiry is exclusive. Cancel on CISD close-back, wick breach or EQ invalidation. Match the existing TTFM interface.
- **Determinism:** the signal path is fully rule-based and reproducible, so any backtest result can be replayed bar for bar. Any LLM or agent use stays outside the signal path, for example journaling or explanation.
- **Logging:** each state transition is logged with the bar timestamps and values that caused it, to support review of discretionary-looking decisions.

## 8. Relationship to TTFM

TTFM runs hourly bias, 15m swing and 1m fractal entry. This model runs daily bias, 4H/1H reversal and 4H-15m or 1H-5m entry. The stages map one to one: bias, wick or swing confirmation, aligned fractal entry. The implementation should share the pattern rules, state machine and signal types, differing only in configuration and in the session and time-based-exit logic. This also allows the two to be run together and compared on the same data.

## 9. Decisions and open items

Items 1–3 are chart interpretations; items 4–9 and 11–13 are proposed engineering defaults or research choices. Item 10 describes the normal exchange calendar and requires verification against instrument-specific exchange schedules.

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
| 10 | Maintenance halt | Normal session ends at 17:00 ET; next starts at 18:00 ET Monday–Thursday. No daily bar bridges the halt. Use exchange holiday and early-close schedules. | Replay normal, holiday, DST and early-close weeks; verify no fills in closed intervals. |
| 11 | Minimum stop | 8 ticks per instrument initially; reject tighter stops. | Test cost sensitivity independently for MNQ and MGC. |
| 12 | POI fallback | Restrict opposing candle to the causal, untested structure-break origin defined in section 5.1. | Count no-POI days and compare fallback on/off. |
| 13 | Session and fill policy | Use section 3 windows, truncated HTF handling and section 7 resting-stop fills. | Compare delayed next-open fills and alternative session windows separately. |

## 10. Test and validation plan

- **Unit tests:** hand-labelled fixtures for each rule, including the C2 and C3 closures in both directions, FVG detection, swing strength, CISD and the continuation trigger. The video's silver (short) and oil (long) examples become the first end-to-end fixtures.
- **State machine tests:** every transition including invalidation, order cancellation, stand-down and escalation.
- **No look-ahead check:** replaying a day bar by bar must give the same signals as a batch run.
- **Precedence and causality tests:** outside candles that fire both bullish and bearish closures must give no bias; the wick extreme and the small-wick filter must use only data available at the evaluation time.
- **Backtests:** MNQ and MGC history, split by entry pair, confirmationMode, session profile and exitMode. Metrics: win rate, average R, expectancy, drawdown, trades per day, and results by time of confirmation. Also count no-POI days, fallback matches and conflict days, to show how many signals the precedence rule discards.
- **Walk-forward validation:** tune parameters on one period and test on a later one, to limit overfitting on hand-picked examples. Before the first backtest, fix every default in section 9 and the held-out period by date, and log every parameter sweep that is run, so the number of trials is known.
- **Trial budget:** cap initial research at 50 distinct complete parameter configurations per instrument, including baseline and joint combinations. Begin with one-factor-at-a-time sweeps; reserve remaining trials for pre-registered interactions. Each evaluated configuration counts once; do not run an uncounted Cartesian grid. Log all trials, including failed variants. Correct confirmatory multiple comparisons or use an independent confirmation period; report raw and adjusted significance.
- **Bare-trigger falsification (before the daily-bias implementation epic):** run the bare continuation trigger alone on years of 1m data per instrument and session. Record frequency and net expectancy under section 11 cost cases. Add rule groups incrementally and retain the baseline. The external review sample figures (about 3,270 for 0.05R and 830 for 0.10R) are illustrative, not fixed gates. Estimate achievable precision from actual independent-equivalent sample size as described below.
- **Labelling safeguards:** hide all bars after the decision time. For a solo developer, label randomly selected hours, then relabel blind after a proposed minimum 14-day delay with randomized order and hidden prior labels. Report intra-annotator agreement and adjudicate discrepancies explicitly; this is not independent inter-annotator validation. Use independent reviewers if available.
- **Comparison:** run against TTFM on the same data to see whether the two disagree on direction or entries.
- **Paper-trade gate (paper-trading epic):** pre-register a practically meaningful edge per instrument before examining holdout outcomes. Estimate achievable 95% CI half-width e = 1.96 × sigma / sqrt(n_eff), or required n_eff = (1.96 × sigma / e)^2. With illustrative sigma = 1.46R, 500 independent trades resolve about 0.128R and 1,000 about 0.090R; these are precision estimates, not 80% power calculations. Use actual variance and session/block bootstrap intervals to account for dependence; report effective sample size and do not pool MNQ/MGC. Require positive lower 95% confidence bound for net expectancy on untouched data, precision sufficient for the pre-registered edge, and robustness in base plus at least one other cost case. If history is insufficient, report inconclusive and collect more data; do not relax the gate after seeing results.

The example trades in the source are selected, so they say nothing about expectancy. The backtests decide whether the model is worth trading.

## 11. Cost model

Fills are never assumed to be free. Costs are charged in R so every reported result is net.

- Cost in R per trade: `c = ((s + l)·v + 2f) / (d·v)` where `s` = round-trip spread allowance in ticks, `l` = additional round-trip slippage in ticks, `v` = USD per tick per contract, `f` = per-side commission plus fee in USD, and `d` = initial stop distance in ticks. MNQ: 0.25 index points/tick, $0.50/tick ($2/point). MGC: $0.10 per troy ounce/tick, 10 troy ounces/contract, $1/tick. Avoid double-counting spread/slippage already included in simulated fills.
- Breakeven win rate for a T:1 reward target: `p = (1 + c) / (T + 1)`.
- Cost cases (research assumptions, not verified IBKR fees): low = s=1, l=0, f=$0.25; base = s=1, l=0, f=$0.40; high = s=1, l=1, f=$0.60. Round-trip base cost: $1.30 MNQ and $1.80 MGC. Model extra stop slippage on stop exits in the high case; the formula is the full-cost benchmark. Use realized costs for individual trades.
- Base-case cost in R and breakeven win rate at a 2R target (MNQ; MGC), from the framework review's Table 4:

  | Stop distance | Cost in R (MNQ; MGC) | Breakeven win rate (MNQ; MGC) |
  |---|---|---|
  | 8 ticks | 0.325; 0.225 | 44.2%; 40.8% |
  | 16 ticks | 0.163; 0.113 | 38.8%; 37.1% |
  | 32 ticks | 0.081; 0.056 | 36.0%; 35.2% |
  | 64 ticks | 0.041; 0.028 | 34.7%; 34.3% |
  | 128 ticks | 0.020; 0.014 | 34.0%; 33.8% |

  The no-cost benchmark at T = 2 is 1/(T+1) = 33.3%; the table shows how much of that the stop distance erodes.
- Enforce minStopTicks independently per instrument in addition to the room gate. Report net R and reject stop refinements below the minimum; do not artificially widen a stop just to pass the gate.
- Falsification test for cost sensitivity: run the edge analysis by stop-distance band (the bands above) rather than as a single average; a real edge should survive across bands, an artifact of one stop size should not.
- Reporting rule: all expectancy results state net R with the named cost case, and win rate is shown against the breakeven for that case.

## 12. Non-goals

- Discretionary judgment calls such as "I don't trust this price action" are not reproduced. They are replaced by explicit rules and an invalidation step, which will make the model more rigid than the discretionary version.
- No claim of profitability. This is a specification for a testable implementation.

## 13. Source references

Slide numbers refer to the numbered slides of the “One Model For 2027” PDF; the cover and resources page are unnumbered. The slide mapping below is retained from v0.4/v0.5 and has not been independently reverified. The v0.5 timestamp table was removed because its provenance could not be established; add timestamps only after checking the actual 2027 video or timestamped transcript.

### Rule-to-slide mapping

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

### Revision history

- v0.4 (9 December 2026): precedence, running extremes, state transitions, definitions, signal validity and citation fixes.
- v0.5 (10 December 2026): calendar, cost model, timestamp anchoring, execution assumptions and expanded validation requirements.
- v0.6 (10 December 2026): applies the supplied review; removes unsupported timestamps, corrects tick units, makes validation sample-aware, resolves state transitions and fill semantics, defines session windows and truncated bars, limits scope to MNQ/MGC, adds minimum stop and strict POI fallback, and clarifies trial accounting and solo labelling. Session windows, minimum stop, POI lookback, invalidation limit and truncated-bar policy are proposed engineering defaults, not verified TTrades rules. Exchange calendar, source slides and broker fees remain to be independently verified.
