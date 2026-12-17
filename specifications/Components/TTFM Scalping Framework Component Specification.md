# TTFM Scalping Framework Component: Specification

Draft v0.2. Status: for review before implementation. Revised after an independent review of v0.1 dated 9 December 2026.

Source video: [TTrades Scalping Model - Simple Day Trading Strategy](https://www.youtube.com/watch?v=eywpZT3z6GQ)

## 1. Purpose

Build a self-contained component that evaluates market data against the 3-Step Framework from the TTrades TTFM Scalping Model and emits explainable trade signals:

1. **Hourly bias**: anticipate the direction of the next hourly candle.
2. **15m swing point**: find the 15m swing that forms the hourly candle's extreme (its wick) and confirm expansion is expected.
3. **15m/1m fractal entry**: find a 1m entry that aligns with the 15m and hourly candle, in the direction of the bias.

The core idea from the source material is to trade the *body* of the hourly candle by letting lower timeframes form its wick, then entering in the direction of the expansion.

The component produces signals only. It does not place orders. A separate execution layer (for example the existing IBKR integration) consumes the signals.

## 2. Non-goals

- Order routing, position sizing, account risk limits, or broker connectivity.
- Proving the strategy has an edge. The author publishes no performance statistics, and the video's examples illustrate the method rather than measure it. This component's job is to encode the rules faithfully so they can be measured (see section 11).
- Discretionary judgment calls the source leaves undefined. These are made explicit, configurable, and tracked in section 12 rather than silently hard-coded.
- The advanced hourly "candle 2 reversal" setup. Deferred to a later version (section 13). The video's fourth example, the 9:30 advanced case, is this setup.

## 3. Source Material and Confidence

The rules below come from three kinds of material: the video transcript, the TTrades lesson deck linked from the video's page on ttrades.com (a nine-page PDF with a title page, seven numbered slides and a resources page), and, for terms those two leave undefined, the author's written guides on ttrades.com and other TTrades videos as transcribed by third-party sites. Each rule is tagged:

- **\[Stated\]**: said directly in the transcript or shown on the lesson-deck slides.
- **\[Stated, secondary source\]**: taken from the author's guides on ttrades.com or from other TTrades videos as transcribed by third-party sites. The sources list below records the check against the guides.
- **\[Working definition\]**: no source defines the term. The definition here is a best reading, must be validated, and is configurable.
- **\[Design decision\]**: added to make the rule machine-checkable. Not from the source.

**Sources**

- **Video**: "TTrades Scalping Model - Simple Day Trading Strategy", TTrades, https://www.youtube.com/watch?v=eywpZT3z6GQ. The transcript was supplied by the spec owner. The video itself was not available to automated tools.
- **Companion page** (7 February 2026): https://ttrades.com/ttrades-scalping-model-simple-day-trading-strategy
- **Lesson deck** (PDF, nine pages): https://ttrades.com/wp-content/uploads/2026/02/TTrades-Scalping-Model-2.pdf. Slide 1: hourly bias. Slide 2: 15m swing. Slides 3 to 6: the 15m and 1m fractal sequence. Slide 7: the 1m, 15m and 1h charts together.
- **Third-party material**: transcripts of TTrades videos on sozai.app and recapio.com, and one unofficial study sheet on Scribd. Rules that relied on them were checked against the guides below.

**Guides on ttrades.com** (19 pages, 30 July 2025 to 17 October 2026)

- Understanding Candle 2 Closures in the Fractal Model (15 Nov 2025): https://ttrades.com/understanding-candle-2-closures-within-the-fractal-model/
- Candle 3 Closure Guide (3 Dec 2025): https://ttrades.com/candle-3-closure-a-complete-guide-to-identifying-continuations-and-reversals/
- How CISD Confirms Swing Points (10 Jan 2026): https://ttrades.com/how-change-in-the-state-of-delivery-cisd-confirms-swing-points/
- Protected Swings in Trading (6 Aug 2025): https://ttrades.com/protected-swings-understanding-trends-and-invalidations/
- Stop Loss Mastery, Using Protected Swings (7 Aug 2025): https://ttrades.com/stop-loss-mastery-using-protected-swings-for-precise-invalidations/
- How to Have Better Stop Losses (17 Oct 2026): https://ttrades.com/how-to-have-better-stop-losses-for-trading-ttfm/
- Ideal Formation (27 Jun 2026): https://ttrades.com/ttrades-ideal-formation-high-probability-swing-points/
- How To Use Equilibrium (10 Oct 2026): https://ttrades.com/how-to-use-equilibrium-eq-ttrades-fractal-model/
- How to Set Price Targets (23 May 2026): https://ttrades.com/how-to-set-price-targets-using-the-fractal-model/
- Internal and External Liquidity (22 Aug 2026): https://ttrades.com/internal-external-liquidity-using-the-ttrades-fractal-model/
- Relevant Swings (21 Mar 2026): https://ttrades.com/relevant-swings-which-swing-highs-and-lows-matter-in-trading/
- How to Trade Candle 2 (16 Aug 2025): https://ttrades.com/how-to-trade-candle-2-ttrades-fractal-model/
- Using Order Blocks for Continuations (1 Aug 2025): https://ttrades.com/using-order-blocks-for-continuations/
- Why Your Continuations Fail (14 Feb 2026): https://ttrades.com/why-your-continuations-fail-order-blocks-cisd-explained/
- Fractal Model, Candle 4 (4 Aug 2025): https://ttrades.com/ttrades-fractal-model-candle-4/
- Let The Wick Form, Trade The Body (29 Aug 2026): https://ttrades.com/let-the-wick-form-trade-the-body-stop-getting-stopped-out/
- Using Equilibrium in Continuations (2 Aug 2025): https://ttrades.com/using-equilibrium-in-continuations/
- Top-Down Analysis in Trading (31 Jul 2025): https://ttrades.com/mastering-top-down-analysis-aligning-multiple-timeframes-for-expansion-trading/
- Time Frame Alignment (30 Jul 2025): https://ttrades.com/timeframe-alignment-how-to-align-higher-and-lower-time-frames-for-precision-entries/

**Guide check.** An independent review of v0.1 found the closure, series of opposing candles, CISD, protected swing, ideal closure, closure grade and stop refinement definitions consistent with the guides. It also found that the guides use "swing point" for a pivot (section 4 now does the same), that they define the fair value gap, and that they require a point of interest for every closure. Page titles, dates and addresses above are as listed by that review. A few guide quotations could not be re-verified when v0.2 was written. They are listed in section 12, item 2.

## 4. Terminology

- **Candle 1 / 2 / 3**: positions in a three-candle sequence on one timeframe. Candle 2 sweeps candle 1's extreme. Candle 3 is the expected expansion.
- **Swing pivot** \[Stated, secondary source\]: a swing low is a low with a higher low on each side, and a swing high is a high with a lower high on each side, on one timeframe. Wicks set the price. A pivot is known only once the candle to its right has closed. This is how the author's guides use the term "swing point".
- **Confirmed swing** \[Stated, secondary source\]: a swing pivot at which a candle 2 or candle 3 closure forms at a point of interest, followed by a CISD on the lower timeframe. A pivot is not valid just because liquidity was swept. Pivots are used for targets, series and locating the 15m swing. Confirmed swings are used for entries and stops. In the rules below "swing" means a confirmed swing unless "pivot" is said.
- **Point of interest (POI)** \[Stated, secondary source\]: a higher-timeframe level at which a closure must form: a swing pivot, a fair value gap or, when neither is present, an opposing candle. A closure without a POI is ignored. The test for an opposing candle is an open question (section 12).
- **Relevance window** \[Stated, secondary source\]: a pivot counts as a relevant level only if it lies within the last `relevanceWindowCandles` (default 3) higher-timeframe candles, including the current one.
- **Candle 2 closure** \[Stated\]: candle 2 sweeps candle 1's extreme and closes back inside candle 1's range (bullish: low below candle 1's low and close back above it; mirror for bearish). Slides 1 and 2 show this pattern. It counts only at a POI.
- **Candle 3 closure** \[Stated, secondary source\]: used when there is no candle 2 closure. Candle 3 does not sweep, but closes over the body of candle 2 (bullish: above candle 2's open; mirror for bearish). The expansion is then traded from candle 4. It counts only at a POI.
- **Expansion candle**: the candle expected to travel directionally after candle 2 closure (candle 3, sometimes candle 4).
- **Fair value gap (FVG)** \[Stated, secondary source\]: bullish when the wick of candle 1 does not overlap the wick of candle 3 (candle 1's high is below candle 3's low). Mirror for bearish. A gap is filled as set by `fvgFillMode`.
- **Series of opposing candles** \[Stated, secondary source\]: the consecutive candles that closed in one direction and formed a swing extreme: down-close candles for a swing low, up-close candles for a swing high. The reference level is the open of the first candle in the series.
- **Change in state of delivery (CISD)** \[Stated, secondary source\]: a candle closes beyond the reference level of the series of opposing candles that made the swept swing. A wick through the level does not count. The author ignores a single small interrupting candle in one example, so the series tolerates interruptions up to `maxInterleavedCandles` (default 1).
- **Protected swing** \[Stated, secondary source\]: a swing low (high) that was swept, or that formed as price reached into an FVG, followed by a close through the series of opposing candles that made it. In other words, a swing pivot plus a CISD on its series. It is expected to hold while the trend continues, and breaking it invalidates the bias. The spec acts only on a protected swing that has formed, not one the author anticipates. The SMT variant that uses a correlated asset is out of scope for v1.
- **Ideal closure** \[Stated, secondary source\]: a candle 2 or candle 3 closure at a POI whose close also passes through the whole series of opposing candles, creating a protected swing. Clearing only candle 1's body is not ideal.
- **Equilibrium (EQ)** \[Stated, secondary source\]: the midpoint of a range. At a bullish swing point where candle 2 closes bearish, the range runs from candle 2's close to its low. Where candle 2 closes bullish, it is the whole candle. For candle 3 it is the whole candle. Mirror for bearish. A candle respects the EQ when, for a bullish setup, its low stays at or above the EQ (mirror for bearish) \[Design decision\].
- **Open-low-high-close (bullish) / open-high-low-close (bearish)**: the expected path of a candle. The 15m and 1m are expected to follow the path of the hourly candle.
- **HTF target** \[Stated, secondary source\]: the nearest pivot in the bias direction, inside the relevance window, that price has not yet taken out. Its timeframe is `targetTimeframe` (default H1). A level that has been taken out is no longer a valid target.

### Testable definitions

Each term below is used as a rule condition. All are \[Design decision\] unless stated, with a test on closed bars.

- **Consolidation**: at least `consolidationMinCandles` (default 3) consecutive closed candles on the bias timeframe whose bodies each overlap the previous candle's body and whose highs and lows lie inside the range of the expansion candle before them.
- **Opposing sweep** (replaces "confidence"): a sweep against the bias direction inside a consolidation rejects the bias with `OPPOSING_CONSOLIDATION_SWEEP`. With `rejectOpposingSweep=false` it is recorded as a trace factor instead.
- **Reversal**: a closed 15m candle closes beyond the extreme swept by the hourly closure, on the side opposite the bias (below the sweep low for a bullish bias). Anything else after price takes the target-side extreme is a retracement or a consolidation.
- **Target-side extreme**: the nearest pivot on the bias side of the hourly open, inside the relevance window. It is taken when a closed 15m candle's high (bullish) or low (bearish) passes it. It is not the HTF target, which is the external objective.
- **Close-through that fails**: a closed 1m candle whose wick passes the CISD reference level but whose close does not. No entry is taken and the next closed candle is evaluated.
- **Fills a fair value gap**: a later candle's wick enters the gap (`fvgFillMode = WICK`, default) or closes inside it (`CLOSE`). The trace records which was used.
- **Hourly open is respected** (interim, see section 12): for a bullish bias the hourly low printed before the hourly high, evaluated on closed 1m bars. Mirror for bearish. A violation rejects the setup with `HOURLY_OPEN_VIOLATED`.
- **EQ, "the range EQ"**: as defined in the equilibrium term above. For the positional entry it is the EQ of the hourly candle that produced the bias.
- **The most recent 1m level**: the CISD reference level of the series of opposing 1m candles that ended at the lowest low (bullish) or highest high (bearish) inside the 15m closing candle. The search goes back at most `maxSeriesSearchBars` (default 60) 1m candles and crosses parent-candle boundaries.
- **Nearest external liquidity**: the HTF target defined above.
- **Sweep opposes recent order flow**: most of the last `orderFlowLookback` (default 3) closed candles before candle 1 closed against the bias direction.
- **Daily EQ**: the midpoint of the last closed daily candle's range, using the session template in section 5.

## 5. Architecture

The component is a pipeline of three evaluators driven by a single engine that owns state. It consumes closed 1m bars and aggregates them to 15m and 1h internally.

```
1m bar feed -> TimeframeAggregator -> ScalpingEngine
                                       |- BiasEvaluator (1h)   -> HourlyBias
                                       |- SwingEvaluator (15m) -> SwingSetup
                                       |- EntryEvaluator (1m)  -> TradeSignal
```

Design rules:

- **Closed bars only.** All pattern detection runs on completed candles. The currently forming candle of a higher timeframe is exposed as a partial candle (open, running high, running low) for context, never for confirmation. This prevents look-ahead and repainting.
- **Pure evaluators.** Each evaluator is a pure function of its inputs plus configuration. The engine holds the state machine.
- **Explainability.** Every decision, including every rejection, records which rules passed or failed and the bar timestamps involved. Validating against a human reading of the chart is the main way this component will be verified.
- **Deterministic replay.** Given the same bar sequence and configuration, the engine produces the same signals.

Suggested stack, consistent with the existing Java redesign: Java 21, Spring Boot for wiring and configuration properties, TA4J `BarSeries` for storage and indicator math where useful. The pattern logic (candle closures, FVGs, swing pivots, CISD) is custom code. TA4J does not provide these. The package layout is a suggestion and should be adjusted to the existing project.

**Time and sessions** \[Design decision\]: all timestamps use the exchange time zone, America/New\_York. Hourly candles align to clock hours in that zone and 15m candles to quarter hours (the video refers to a candle opening at noon and to the 9:30 open). The daily bar comes from a per-instrument `SessionTemplate`. The default is the CME Globex trading day starting at 18:00 New York time. Step 1 uses only the last closed daily candle, never the current day's forming one.

**Windows by pattern** \[Design decision\]: detectors load candles by pattern, not by parent candle. To test a closure the detector loads back to the start of candle 1, even when candle 1 belongs to the previous hourly or 15m candle. Series of opposing candles are searched back at most `maxSeriesSearchBars` 1m candles and cross parent boundaries.

## 6. Domain Model

```java
enum Timeframe { M1, M15, H1, D1 }
enum Direction { BULLISH, BEARISH }
enum EntryType { CONTINUATION, RETEST, PROTECTED_SWING_OPEN }
enum SwingGrade { BASIC, IDEAL }
enum PoiKind { SWING_PIVOT, FAIR_VALUE_GAP, OPPOSING_CANDLE }
enum ContextFactor { FVG_OVERLAP, LIQUIDITY_AT_SWEEP, SWEEP_OPPOSES_ORDER_FLOW }
enum EngineState { IDLE, BIAS_ACTIVE, SWING_CONFIRMED, ENTRY_ARMED, SIGNALLED, EXPIRED }
enum RejectionReason {
    NO_CLOSURE, NO_POI, DAILY_CONFLICT, OPPOSING_CONSOLIDATION_SWEEP, NO_HTF_TARGET,
    NO_VALID_SWING, REVERSAL, NO_CISD, HOURLY_OPEN_VIOLATED, MIN_RR_NOT_MET,
    TARGET_REACHED, STOP_TAKEN, SETUP_EXPIRED
}

record Instrument(String symbol, double tickSize, ZoneId zone, SessionTemplate session) {}

record Candle(Instrument instrument, Timeframe tf, Instant openTime, double open,
              double high, double low, double close, boolean closed) {}

record FairValueGap(Timeframe tf, Direction dir, double low, double high, Instant formedAt) {}

// dir is BULLISH for a swing low (price expected to rise from it), BEARISH for a swing high.
record SwingPivot(Timeframe tf, Direction dir, double price, Instant time) {}

record ProtectedSwing(SwingPivot pivot, double cisdLevel, Instant confirmedAt) {}

sealed interface RuleValue permits Price, Time, Count, Flag {}
record Price(double value) implements RuleValue {}
record Time(Instant value) implements RuleValue {}
record Count(int value) implements RuleValue {}
record Flag(boolean value) implements RuleValue {}
record RuleResult(String ruleId, boolean passed, RuleValue value, Instant barTime) {}

record HourlyBias(Direction dir, Instant forCandleOpen, BiasBasis basis, PoiKind poi,
                  Set<ContextFactor> contextFactors, double targetPrice,
                  List<RuleResult> trace) {}

record SwingSetup(HourlyBias bias, SwingPivot pivot, Candle closure, SwingGrade grade,
                  ProtectedSwing protectedSwing, List<FairValueGap> fvgsFilled,
                  List<RuleResult> trace) {}

record TradeSignal(String id, Instrument instrument, Direction dir, EntryType type,
                   Instant signalTime, double entry, double stop, double target, double rr,
                   HourlyBias bias, SwingSetup setup, List<RuleResult> trace) {}

record EngineEvent(Instant time, EngineState from, EngineState to,
                   Optional<RejectionReason> reason, List<RuleResult> trace) {}
```

`BiasBasis` is either `CANDLE_2_CLOSURE` or `CANDLE_3_CLOSURE`. `SessionTemplate` holds the session start time and length. `RuleResult.barTime` is the closed bar on which the rule was evaluated, and its value is typed, so the annotation comparison can compare levels and timestamps instead of free text.

## 7. Step 1: Hourly Bias

**Goal**: decide, once per hourly candle open, whether to expect a bullish expansion, a bearish expansion, or nothing.

**Inputs**: closed 1h candles, closed daily candles for trend context, configuration.

**Rules**

1. **Trigger** \[Stated\]: the most recent closed hourly candle is a candle 2 closure or a candle 3 closure that forms at a POI (rule 2). A closure in one direction produces a bias in that direction for the next hourly candle. `biasLifetimeHourlyCandles` (default 1, maximum 2) lets the bias also cover the following candle, as in example 1, where the author says the move can come in "this next candle and even the next candle".
2. **Point of interest** \[Stated, secondary source\]: the closure must form at a daily POI: a daily swing pivot, a daily fair value gap or, when neither is present, an opposing hourly candle. With no POI there is no bias (`NO_POI`). The matched kind is recorded in the trace.
3. **Daily alignment** \[Design decision\]: the transcript opens example 1 with "daily bullish trend on gold" and says scalping should align with a higher timeframe candle. The daily direction comes from a configurable strategy (default: the last closed daily candle closed above the prior daily close and above the daily EQ). A bias that conflicts is rejected (`DAILY_CONFLICT`) unless `requireDailyAlignment=false`.
4. **Context factors** \[Stated\]: record each as present or absent in the trace. They do not gate the bias, because the POI does (`minContextFactors` defaults to 0):
   - A fair value gap overlapping the area the candle swept or closed from.
   - Internal and external liquidity at the sweep (for example equal lows resting below, as in the YM example).
   - The sweep opposes recent order flow, as defined in section 4 (example 1: "an hourly sweep opposing the order flow").
5. **Consolidation continuation rule** \[Stated\]: if price has expanded into a consolidation (defined in section 4), the consolidation is a continuation signature. A sweep of the consolidation low is favored in a bullish context and a sweep of the high in a bearish one. A sweep in the opposite direction rejects the bias (`OPPOSING_CONSOLIDATION_SWEEP`) unless `rejectOpposingSweep=false`.
6. **Required HTF target** \[Stated, secondary source\]: the transcript says the author would not have looked for the YM trade without a higher timeframe target. The bias must carry the HTF target defined in section 4. If none exists the bias is `NONE` (`NO_HTF_TARGET`).

**Output**: `HourlyBias` or `NONE` with a trace of every failed rule.

## 8. Step 2: 15m Swing Point

**Goal**: find the 15m swing that forms the hourly candle's wick and confirm that expansion is expected from it.

**Inputs**: an active `HourlyBias`, closed 15m candles loaded by pattern (back to the start of candle 1, including candles of the previous hourly candle), the partial current hourly candle, configuration.

**Rules**

1. **Swing location** \[Stated\]: for a bullish bias, find the 15m swing pivot (a low with a higher low on each side) that forms, or is at, the current hourly candle's low. Mirror for bearish. A pivot is known once the 15m candle to its right has closed.
2. **15m closure at the swing, at a POI** \[Stated\]: a 15m candle 2 closure at that pivot, forming at an hourly POI (swing pivot, fair value gap or opposing candle). Without a POI the pivot is ignored (`NO_POI`). Slide 2 shows two bearish 15m candles, the second sweeping the first's low, followed by an expansion up.
3. **Alignment with the hourly path** \[Stated\]: the 15m swing should be forming the hourly wick. A swing that is not at the hourly extreme is not valid.
4. **CISD required** \[Stated, secondary source; confirm against the video\]: the swing becomes a confirmed swing only after a CISD, either on the 1m inside the closing 15m candle or on a later 15m candle (`cisdTimeframe = M1 | M15 | EITHER`, default `EITHER`). The author's guides say a setup with no CISD is ignored. Without one the engine stays in `BIAS_ACTIVE` (`NO_CISD`).
5. **No forced trade** \[Stated\]: if no valid 15m swing exists, there is no setup. The author declined a technically tradable candle 4 in example 1 and waited for a valid swing. The engine stays in `BIAS_ACTIVE`.
6. **Reversal vs. retracement vs. consolidation check** \[Stated\]: when price takes the target-side extreme before a valid swing forms (example 1), the engine waits one additional 15m candle and classifies the move. A reversal (defined in section 4) expires the setup (`REVERSAL`). A retracement or a consolidation keeps the bias alive.
7. **FVG confirmation** \[Stated\]: record whether the swing fills fair value gaps (example 1 filled two), as set by `fvgFillMode`. A supporting factor only.
8. **Candle 2 that closes against the swing** \[Stated, example 3\]: a swing candle that closes against the swing (for example a bearish candle 2 at a bullish swing) is not trusted alone. It is trusted once the next candle engulfs it and respects the EQ, measured from the candle's close to its extreme as defined in section 4. Controlled by `allowAgainstSwingCandle2` (default true).

**Closure quality** \[Stated, secondary source\]: grade a swing `IDEAL` when its closing candle itself closes through the whole series of opposing candles at the POI, creating a protected swing. Grade it `BASIC` when the closure is valid at a POI but the CISD comes later (rule 4). Clearing only candle 1's body is `BASIC`. A `BASIC` swing still needs the CISD of rule 4 before any entry. `minSwingGrade` defaults to `BASIC`. Raising it to `IDEAL` restricts setups to the formation the author calls ideal and yields fewer of them.

**Output**: `SwingSetup` or `NONE` with a trace.

## 9. Step 3: 15m and 1m Fractal Entry

**Goal**: find an entry on the 1m that continues in the bias direction once the 15m candle has formed its wick. The 1m move against the bias forms the wick, and the 1m CISD confirms that it has formed.

**Inputs**: an active `SwingSetup`, closed 1m candles, configuration.

**Preconditions** \[Stated\]

- A 15m candle 2 closure at a POI is present and confirmed by a CISD (Step 2, rule 4), followed by continuation. On the 1m the model repeats: the author describes a 1m continuation that forms the wick of the 15m candle.
- The hourly open is respected (test in section 4). The hourly and 15m candles are expected to follow open-low-high-close (bullish) or open-high-low-close (bearish). Entries that would require price to violate the hourly open are rejected.
- Trace only: record whether the 1m shows fair value gap interaction, a CISD and protected swing formation, the three continuation behaviours the companion page lists. Only the CISD is required for a CONTINUATION entry. Whether the other two should be required is an open question.

**Entry types**

1. **CONTINUATION** \[Stated\]: a 1m candle closes beyond the CISD reference level of the most recent 1m series (the blue-line level on slides 3 to 6, defined in section 4). The signal is emitted at that close. A close-through that fails (section 4) is skipped and the engine waits for the next candle, as in example 1. The stop goes beyond the protected swing. An unprotected swing is never used.
2. **RETEST** \[Stated\]: after a continuation break, entry on a retest of the broken level (definition open, section 12). Better R, but may never fill. A retest entry on the same setup as a continuation entry needs `allowSecondEntry`.
3. **PROTECTED\_SWING\_OPEN** \[Stated, examples 3 and 4\]: at the open of a new HTF candle, if a protected swing already exists below the EQ (bullish) or above it (bearish), enter at the open with the stop beyond the protected swing. The signal is emitted on the last closed 1m bar before the hourly open, and the assumed fill is the next bar's open, which is the hourly open. This is a branch from `BIAS_ACTIVE` in section 10.

**Stop** \[Stated\]: the protected swing (the swing low for a bullish setup, the swing high for a bearish one). The transcript says "stop on the low". A buffer in ticks is an open question (section 12).

**Stop refinement** \[Stated, secondary source\]: the stop goes on a protected swing that has already formed. If the nearest one sits too far to meet `minRiskReward` (default 2) against the HTF target (distance to the target divided by distance to the stop), the engine waits for a new protected swing to form closer to price and uses that as the invalidation, instead of entering against the distant one. In the author's silver example, price reached into an FVG, closed through the series of opposing candles, and he entered with the stop on that new swing. Controlled by `waitForCloserProtectedSwing` (default true). A second refinement, stopOnSwingCandleBody (default false), moves the stop to the body of the swing candle instead of its wick. It is valid only if the refined stop lies beyond the 50% level of the opposing run. This comes from the author's guides on stop losses and was not re-verified (section 12, item 2).

**Target** \[Stated\]: the default is `targetMode = FIXED_R` at 2R, because in the transcript the author puts the stop on the low and looks for 2R in examples 1 and 3, and for 2R or the other side of the consolidation in example 4. The HTF target from Step 1 stays required. The distance from entry to it must be at least `minRiskReward` (default 2) times the distance to the stop, otherwise the setup is rejected (`MIN_RR_NOT_MET`). The author's written guides describe targets as higher-timeframe objectives, so `HTF_TARGET` (take profit at the HTF target) is available and the backtest reports it beside `FIXED_R`. `HYBRID` takes profit at the lower of 2R and the HTF target, with the same `minRiskReward` floor. The opposite side of a consolidation (example 4) counts as an HTF target candidate. Which mode matches the author's intent is an open question (section 12).

**Rejections**

- Price reaches the HTF target before entry: no trade (`TARGET_REACHED`).
- Price takes the stop level before entry: setup invalid (`STOP_TAKEN`).
- The HTF target is closer than `minRiskReward` allows: no trade (`MIN_RR_NOT_MET`).
- Setup older than `maxSetupAgeBars` 15m candles (default 4, counted from the swing's confirmation) or past the bias lifetime: expire (`SETUP_EXPIRED`).

**Output**: `TradeSignal` with entry, stop, target, R multiple and a full trace.

## 10. Engine State Machine

States: `IDLE` -> `BIAS_ACTIVE` -> `SWING_CONFIRMED` -> `ENTRY_ARMED` -> `SIGNALLED` -> `EXPIRED`.

- `IDLE`: no valid hourly bias. Re-evaluated at each hourly close.
- `BIAS_ACTIVE`: waiting for a valid 15m swing (step 2).
- `SWING_CONFIRMED`: waiting for a 1m entry trigger (step 3).
- `ENTRY_ARMED`: continuation or retest levels are defined and being watched.
- `SIGNALLED`: signal emitted; the engine does not emit further signals for this setup unless `allowSecondEntry` is true (example 2 notes a possible second entry).
- `EXPIRED`: the bias lifetime ended, the setup was invalidated, or max age was reached.

Transitions run only on closed-bar events. Each closed 1m bar is processed in this order: (1) update the partial 15m and hourly candles and close any that completed; (2) check invalidations: the stop level or protected swing taken, the HTF target reached, the bias lifetime or `maxSetupAgeBars` exceeded; (3) evaluate the transitions below, hourly events first, then 15m, then 1m; (4) emit events. Every price condition is a test on the high and low of the closed bar. If the hourly low moves below a confirmed bullish swing, the setup is invalidated and the engine returns to `BIAS_ACTIVE` to look for a new swing while the bias lasts (mirror for bearish). The engine emits state changes and rejection reasons as `EngineEvent`s, not only signals.

| State | Event | Condition | Next state | Output |
| --- | --- | --- | --- | --- |
| IDLE | Hourly candle closed | Closure at a daily POI, daily alignment, HTF target found, no opposing consolidation sweep | BIAS\_ACTIVE | Bias event |
| IDLE | Hourly candle closed | Any condition fails | IDLE | Rejection event with reason |
| BIAS\_ACTIVE | Hourly candle closed (bar before the new hourly open) | A protected swing already lies beyond the EQ and the R test passes | SIGNALLED | PROTECTED\_SWING\_OPEN signal, filled at the next bar's open |
| BIAS\_ACTIVE | 15m candle closed | Valid pivot and closure at an hourly POI, with a CISD per Step 2 rule 4 | SWING\_CONFIRMED | Swing event |
| BIAS\_ACTIVE | 15m candle closed | Target-side extreme taken and no valid swing | BIAS\_ACTIVE after one more 15m candle, or EXPIRED if that candle is a reversal | Classification event |
| SWING\_CONFIRMED | 1m candle closed | A 1m reference level exists, a protected stop exists and the R test passes | ENTRY\_ARMED | Armed levels event |
| SWING\_CONFIRMED | 1m candle closed | R test fails and `waitForCloserProtectedSwing` is on | SWING\_CONFIRMED | Wait event |
| ENTRY\_ARMED | 1m candle closed | Closes beyond the reference level | SIGNALLED | CONTINUATION signal |
| ENTRY\_ARMED | 1m candle closed | Wick passes the level but the close does not | ENTRY\_ARMED | None (close-through failed) |
| ENTRY\_ARMED | 1m candle closed | Retest per the retest definition, and no continuation was taken or `allowSecondEntry` is on | SIGNALLED | RETEST signal |
| SIGNALLED | 1m candle closed | `allowSecondEntry` is on and a new level is armed | ENTRY\_ARMED | None |
| Any | Invalidation or end of the bias lifetime | Rule violated or time ran out | EXPIRED | Rejection event with reason |

**Fill convention** \[Design decision\]: a signal is emitted at the close of a 1m bar and the assumed fill is the open of the next 1m bar (`fillModel = NEXT_OPEN`). `SIGNAL_CLOSE` is available for comparison. The backtest and the paper-trading harness use the same convention.

## 11. Testing and Validation

1. **Unit tests** for every primitive: candle 2/3 closure, FVG, swing pivot, confirmed swing, POI, CISD, series of opposing candles, protected swing, closure grading, EQ, consolidation, each in both directions. Include a closure whose candle 1 lies in the previous hourly candle (straddling an hour boundary) and a series that crosses a 15m boundary.
2. **Golden scenarios** from the video's examples and the author's published examples. Each records the instrument and contract, the session date, the time zone, the times of the bias candle, the swing and the expected or declined entry, and the expected trace. Scenarios: gold (continuation and retest); YM (the missed A+ entry and the later continuation); the hourly gap with a protected swing (positional entry and continuation); the 9:30 advanced case, which is expected to produce no signal under these rules because it is the deferred candle 2 reversal setup; the NQ bearish example on the companion page; and the two examples in the time frame alignment guide, one of which lost 1R. The expected outcomes include negatives: example 1's declined candle 4 and example 2's missed entry must produce no signal. The transcript gives no dates for the video's examples, so they must be identified from the video before these tests can be built.
3. **Annotation comparison** \[Design decision\]: fix the sample size before labelling (proposed minimum: 50 hourly setups), use at least two labellers and resolve disagreements by discussion. Report agreement per component instead of counting signals: whether the closure was found on the same candle, whether the swing was placed at the same price within a tolerance of a few ticks, whether the CISD was found on the same bar, and whether the entry fell within a stated number of bars of the labelled one. This is the main fidelity metric.
4. **Backtest harness** that replays historical 1m data through the engine with no look-ahead, records every signal and every rejection, and reports win rate, expectancy in R after costs, trade count and max drawdown, plus sensitivity to the settings in section 15. It uses the fill convention of section 10 and includes spread and slippage assumptions for MNQ and MGC. It compares the result with a baseline: entries in the bias direction with the same stop and target but no pattern conditions. The pass thresholds for M4 and M5 are written down before the first backtest.
5. **Tuning protocol**: do not tune on the examples. Fix the held-out period by date before any setting changes. Settings tagged Stated or Stated, secondary source stay at their stated values. Settings tagged Design decision are varied only in the sensitivity analysis, on the tuning period.

## 12. Open Questions

These must be answered before the rules are treated as final. Each is a config parameter or a pluggable strategy in the meantime. Rules tagged \[Stated, secondary source\] come from the author's guides and third-party transcripts. The independent review of v0.1 checked them against the guides, but a few guide statements could not be re-verified when v0.2 was written (item 2).

1. **Confirm against the video**: the swing point as a pivot confirmed by a closure (section 4); whether a CISD must follow the 15m closure and on which timeframe (Step 2, rule 4); what example 3 shows for a candle 2 that closes against the swing; whether a bias lasts one hourly candle or two; what slide 7 is used for.
2. **Guide statements not re-verified in v0.2**: the three-candle relevance window, the EQ ranges, the pairing of target timeframes, the candle-body stop refinement with its 50% test, and the point-of-interest wording. Check each against the guides listed in section 3 before relying on it.
3. **Target mode**: the transcript supports a 2R target, while the written guides describe higher-timeframe objectives. Which does the author treat as the rule? The backtest reports both.
4. **CISD series interruptions**: how many interleaved opposite-direction candles to ignore. The author ignores one small candle in one example. Default `maxInterleavedCandles = 1`.
5. **FVG-based protected swings**: which gaps qualify (timeframe, minimum size) for the second protected-swing form.
6. **Opposing candle**: the exact test for the third kind of POI.
7. **Candle 3 closure strictness**: closing beyond candle 2's open versus beyond its full range. Sources word it as the open and as the body.
8. **Sweep tolerance**: must a sweep exceed candle 1's extreme by at least one tick, and do equal highs or lows count?
9. **Daily bias method**: what counts as a daily bullish trend? The default in Step 1 is a design decision.
10. **Hourly open respected**: the interim path test (low before high for a bullish bias) needs confirming.
11. **Required 1m behaviours**: should fair value gap interaction or protected swing formation be required on the 1m, beyond the CISD?
12. **Stop buffer**: exactly at the protected swing or with a buffer in ticks?
13. **Session filter**: should the component restrict trading to the 9:30 open or other windows?
14. **Retest definition**: touch, wick-through, or close back into the level?
15. **Golden scenario dates**: the video's examples must be identified by instrument, contract and date.

## 13. Milestones

1. **M1: Primitives and aggregation.** Bar aggregator (1m to 15m and 1h, with partial candles), candle closure, FVG, swing pivots, confirmed swing, CISD, series of opposing candles, protected swing, EQ, time zone and session template, windows by pattern. Full unit tests, including a closure that straddles an hour boundary.
2. **M2: Step 1 and Step 2.** Bias and swing evaluators with traces. Golden scenarios 1 and 2 passing, including the negative cases.
3. **M3: Step 3 and the engine.** Entry evaluator, state machine, signal output. Golden scenarios 1 to 3 and the published NQ and time frame alignment examples, once their dates are fixed. The 9:30 advanced case must produce no signal under these rules.
4. **M4: Replay and backtest harness.** Annotation comparison and sensitivity reports. The fill convention, baseline, acceptance criteria and tuning protocol are fixed in writing before the first backtest.
5. **M5: Integration.** Publish signals to the execution layer in paper-trading mode only, and only after the M4 acceptance criteria are met.
6. **Later**: the advanced hourly candle 2 reversal setup (the 9:30 advanced case), which the author describes as harder and not recommended for most traders.

## 14. Risks

- **Ambiguity risk**: several core terms are undefined in the source, so the component encodes an interpretation, not the author's exact rules.
- **Evidence risk**: the author publishes no performance statistics for this model. Do not connect signals to live execution until the backtest and paper-trading results justify it.
- **Data risk**: 1m models depend on clean tick-aligned data, correct session boundaries and realistic fills. Poor data will invalidate the results.

## 15. Configuration Reference

Every setting that changes signals, with its default and the evidence behind the default.

| Setting | Default | Evidence | Affects |
| --- | --- | --- | --- |
| `maxInterleavedCandles` | 1 | Design decision (example 1 ignores one candle) | CISD series |
| `biasLifetimeHourlyCandles` | 1 (max 2) | Design decision (the transcript allows two) | Bias, expiry |
| `maxSetupAgeBars` | 4 | Design decision | Setup expiry |
| `minContextFactors` | 0 | Design decision | Step 1, trace only |
| `requireDailyAlignment` | true | Design decision | Step 1 |
| `dailyDirectionStrategy` | last closed daily above the prior close and the daily EQ | Design decision | Step 1 |
| `rejectOpposingSweep` | true | Stated | Step 1 |
| `consolidationMinCandles` | 3 | Design decision | Steps 1 and 2 |
| `orderFlowLookback` | 3 | Design decision | Step 1 trace |
| `relevanceWindowCandles` | 3 | Stated, secondary source | Targets, POI |
| `targetTimeframe` | H1 | Stated, secondary source | HTF target |
| `cisdTimeframe` | EITHER | Stated, secondary source | Step 2 |
| `minSwingGrade` | BASIC | Design decision | Step 2 |
| `allowAgainstSwingCandle2` | true | Stated (example 3) | Step 2 |
| `fvgFillMode` | WICK | Design decision | FVG fill trace |
| `maxSeriesSearchBars` | 60 | Design decision | CISD level search |
| `targetMode` | FIXED\_R | Stated (2R in the transcript) | Target |
| `minRiskReward` | 2 | Stated | Acceptance test, stop refinement |
| `waitForCloserProtectedSwing` | true | Stated, secondary source | Stop refinement |
| `stopOnSwingCandleBody` | false | Stated, secondary source (not re-verified) | Stop refinement |
| `allowSecondEntry` | false | Stated (example 2) | State machine, retest after a continuation |
| `fillModel` | NEXT\_OPEN | Design decision | Fills |

Settings with no default yet are listed in section 12: the stop buffer in ticks, the session filter, the retest definition, the sweep tolerance, which gaps qualify for a protected swing, the opposing candle test and the daily bias method.

Settings tagged Stated or Stated, secondary source stay at the listed value. Settings tagged Design decision are varied only in the sensitivity analysis, as set out in the tuning protocol in section 11.
