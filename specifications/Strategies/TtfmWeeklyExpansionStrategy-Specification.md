# TTFM Weekly Expansion Strategy – Specification

Draft v0.1 · December 10, 2026 · Java / Spring Boot / TA4J / IBKR · MNQ and MGC research profile

Sources: TTrades, “How to Trade With a 9-5 Job (TTrades Fractal Model Explained)”, October 3, 2026.
Video: https://www.youtube.com/watch?v=cWDnzI3lpUk
Official lesson: https://ttrades.com/how-to-trade-with-a-9-5-job-ttrades-fractal-model-explained/
Slides: https://ttrades.com/wp-content/uploads/2026/10/TTrades-9-5-Model.pdf

**Source status:** Official lesson, presentation and video chapter metadata were located; the complete audio transcript was not verified. Source concepts are distinguished from proposed implementation rules. Every numeric default, formula, execution choice and lifecycle rule below is an engineering proposal unless explicitly attributed. No empirical edge is claimed.

## 1. Purpose and scope

Specify a configurable higher-timeframe strategy profile of the existing FractalModelEngine, not a second independent trading engine. The profile combines weekly directional context, aligned daily swing structure, and hourly entry confirmation to participate in potential daily or weekly expansion.

In scope: weekly aggregation and directional bias; daily swing and running wick confirmation; hourly CISD and continuation; alternative entry policies; protected structural stops; optional SMT; fixed-R and higher-timeframe exits; independent nested lifecycles; deterministic simulation, costs and validation.

Target instruments initially MNQ and MGC, with separate configurations and historical datasets. IBKR execution, account sizing, margin checks and portfolio allocation belong to the existing execution/risk layers. No LLM participates in the signal path.

The source describes a higher-timeframe approach suitable for periodic monitoring during full-time work, not a requirement to trade every day or a guarantee of reduced risk.

## 2. Model overview

1. **Weekly bias (1W):** establish direction using a completed C2/C3 pattern or a separately defined previous-week liquidity objective. The source permits both approaches; the baseline implements closure-based bias only.
2. **Daily alignment (1D):** find a daily swing or qualifying daily closure in the weekly direction. Wait for a potential weekly pullback to end rather than assuming every day follows the weekly bias.
3. **Daily wick confirmation (1H):** identify an aligned hourly protected swing/CISD inside the target daily candle, using only the running extreme available at confirmation.
4. **Entry (1H):** arm a continuation after confirmation. Alternative swing-point, candle-close and positional entries are research policies, not simultaneous triggers.
5. **Manage:** structural stop, target and session policy determined before entry. Subsequent fresh continuation setups may qualify while parent context remains valid.
6. **Exit:** fixed-R benchmark, daily objective, weekly objective or partial exit/runner. Multi-day holding is an independent risk-policy variant.

The author recommends checking around hourly candle closes, and discusses evening-session and New York opportunities, missed initial entries, failed setups and further continuation. Automation evaluates the same causal events without requiring manual chart monitoring.

## 3. Configuration

Extend FractalModelConfig with a WEEKLY_EXPANSION profile. Validate all required fields on startup; reject contradictory values.

| Parameter | Proposed baseline | Notes |
|---|---|---|
| biasTimeframe | 1W | Completed weekly bars |
| reversalTimeframes | [1D] | Closed daily structural context |
| entryPairs | [(1D,1H)] | Hourly confirmation and execution |
| biasMode | CLOSURE_ONLY | LIQUIDITY_NARRATIVE experimental; requires deterministic rules |
| biasClosureTypes | C2,C3 | Same rules as existing model |
| requireDailyPOI | true | Shared FVG/EQ/swing policy |
| requireProtectedSwing | true | Shared ProtectedSwingComponent |
| entryMode | CISD_CONTINUATION | Alternatives disabled initially |
| smtMode | CONTEXT_ONLY | OFF or REQUIRE_DIVERGENCE research variants |
| entryOffsetTicks | 2 | Inherited research assumption |
| stopBufferTicks | 1 | Instrument-specific; not source-derived |
| minRoomR | 2.0 | Apply to net reward/risk |
| rTarget | 2.0 | Research benchmark, not universal rule |
| exitMode | FIXED_R | DAILY_OBJECTIVE, WEEKLY_OBJECTIVE, PARTIAL_RUNNER, END_OF_DAY |
| allowContinuation | true | Fresh setup required |
| maxAttemptsPerDay | 1 | Research baseline |
| maxAttemptsPerWeek | 3 | Research baseline |
| maxOpenPositionsPerInstrument | 1 | No pyramiding initially |
| allowOvernightPosition | false | Separate overnight research arm |
| allowWeekendPosition | false | Separate weekend research arm |
| sessionProfile | configured calendar windows | No universal hours from source |
| entryCutoff | required per session | Must precede mandatory flatten time |
| minStopTicks / maxStopTicks | required per instrument | Calibrate, never silently default |
| maxWickFraction | disabled | Test inherited 0.25 separately; not established by this lesson |
| maxInterleavedCandles | 1 | Shared CISD policy, pending validation |
| barCloseOnly | true | Signals only; risk/exit monitoring may be intrabar |
| targetWeekValidity | next trading week | No automatic carry-forward |
| positionalEntryEnabled | false | Mutually exclusive with continuation policy |
| allowStopRefinement | false | Separate validation arm |

Use exchange-calendar session labels, UTC event timestamps and America/New_York for display. Do not apply the daily model's 11:00/14:00 cutoffs globally to weekly expansion; session policies are explicit. Example configuration:

```yaml
trading:
  fractal-model:
    profiles:
      weekly-expansion:
        enabled: false
        bias-timeframe: 1W
        reversal-timeframes: [1D]
        entry-pairs:
          - { higher: 1D, lower: 1H }
        bias-mode: CLOSURE_ONLY
        bias-closure-types: [C2, C3]
        entry-mode: CISD_CONTINUATION
        require-protected-swing: true
        smt-mode: CONTEXT_ONLY
        allow-continuation: true
        entry-offset-ticks: 2
        stop-buffer-ticks: 1
        max-attempts-per-day: 1
        max-attempts-per-week: 3
        allow-overnight-position: false
        allow-weekend-position: false
        exit-mode: FIXED_R
        r-target: 2.0
        min-room-r: 2.0
```

This is a profile fragment; exchange calendar, risk limits and instrument/session settings must be supplied by the parent system. Enabled remains false until validation and explicit activation.

## 4. Definitions

Let O_i, H_i, L_i, C_i be open, high, low and close of completed candle i. All comparisons use BigDecimal.compareTo and instrument tick grids, never binary floating point.

**C2 bullish:** L2 < L1 AND C2 > L1. **C2 bearish:** H2 > H1 AND C2 < H1. Equality is not a sweep/reclaim. Target expansion is the following candle.

**C3 bullish:** C2 < L1 AND C3 > max(O2,C2). **C3 bearish:** C2 > H1 AND C3 < min(O2,C2). Target expansion is C4. Reuse existing definitions and conflict handling rather than fork them.

**Weekly bias:** direction, closure type, source bar IDs, confirmation time, effective next week, expiry, reference range, EQ and liquidity objective. If both directions qualify, no bias; if C2 and C3 qualify in the same direction prefer C2. An objective is a target, not itself a confirmation.

**PWH/PWL:** highs/lows of the most recent completed trading week. Once swept, mark the level consumed; never recreate it until its reference week changes.

**Daily alignment:** a causally confirmed daily swing/closure in the weekly direction at a valid point of interest. Baseline requires a closed daily C2/C3 and qualifying shared daily POI (swing, FVG or configured opposing candle). That closure enables monitoring the next daily candle; do not use its eventual closure for an earlier hourly entry.

**Weekly swing confirmation:** evidence of daily reversal consistent with the weekly thesis. A daily swing requiring right-side bars becomes actionable only at the last required bar close. A confirmed daily C2/C3 is the baseline proxy; other daily protected swing policies are separate arms.

**Daily wick:** running low for bullish bias or running high for bearish bias during the target daily session. A protected hourly swing must correspond to that running extreme at confirmation. A later breach voids wick confirmation; no promise that the eventual daily extreme is known.

**CISD:** shared opposing-candle-series rule: bullish close above first bearish candle open; bearish close below first bullish candle open. Series grouping, doji and interruptions follow the existing component policy. Intra-candle CISD confirms during the active daily candle; the run may start in the preceding daily candle, but confirmation must occur in the target session.

**Protected swing:** qualified liquidity sweep/FVG context plus close through corresponding opposing series, as defined by ProtectedSwingComponent. Do not confuse a generic pivot with a confirmed protected swing. For this profile baseline combines CISD and protected swing via the shared detector and a common event ID.

**EQ:** shared equilibrium policy from Fractal Model v0.5; full-range midpoint or direction-sensitive C2 subsection as configured. Preserve the policy ID and boundaries. Weekly EQ and daily EQ are different levels.

**Continuation:** fresh aligned hourly CISD/protected swing in ongoing valid daily context, with a trigger beyond confirmation candle extreme. After a stop-out, a new event and new structural basis are mandatory.

**Positional entry:** alternative entry relying on a retracement into predeclared structural context rather than another CISD. Proposed midpoint of the move between protected extreme and CISD confirmation level; source references midpoint/EQ but precise boundaries are unresolved. Disabled until hand-label validation.

**R:** initial monetary risk, based on actual fill to initial stop, quantity and tick value. R denominator never decreases after trailing/partial exits. Net R includes all realized costs.

## 5. Stage requirements

### 5.1 Weekly bias

- Consume closed weekly bars only; use C1/C2/C3 from the same instrument and calendar definition.
- Resolve simultaneous directional conflicts before emitting bias. Validate sufficient history and bar integrity.
- Record qualifying closure, reference range, EQ, previous-week high/low and candidate unswept objectives.
- If no objectively available directional liquidity objective exists, skip entries that require a room-to-objective gate; do not invent a target.
- Activate for the next exchange trading week; expire at its close. No future weekly candle information.
- Proposed weekly invalidation: completed daily close beyond weekly EQ on the wrong side, or a trade beyond the weekly reference swing extreme; test separately and log reason. An hourly stop alone does not cancel weekly bias.
- On consuming the selected weekly objective, prohibit new entries targeting that objective. Default stand down for the week rather than silently reassign target.

### 5.2 Daily context and wick confirmation

- At each closed daily bar evaluate shared C2/C3 and POI rules. Do not accept an opposing daily direction.
- Assign target daily session and reference levels. Keep weekly and daily lifecycle IDs independent.
- Start tracking the running daily extreme from calendar session open. Hourly bars are eligible only while this daily context and weekly parent are valid.
- Require aligned hourly CISD and protected swing evidence after the running extreme forms.
- Check daily EQ according to shared policy. Proposed baseline: wrong-side hourly close invalidates daily context, not weekly context unless separate weekly rule triggers.
- If the running extreme is breached after confirmation, cancel pending orders and require new confirmation. If already filled, follow stop/risk policy.
- Expire daily context at session end; next day requires new daily alignment. The weekly bias may persist.
- Optional alternative daily swing mode can use a confirmed pivot or protected swing; never backdate its availability.

### 5.3 Entry policies

| Mode | Proposed signal condition | Execution research policy |
|---|---|---|
| CISD_CONTINUATION (baseline) | Qualified hourly confirmation and valid parent states | Stop trigger beyond confirmation high/low by offset |
| SWING_POINT | Fresh protected swing and retest/continuation rule | Separate policy; explicit trigger and expiry required |
| CANDLE_CLOSURE | Aligned hourly C2/C3 in valid context | Market at next available bar open |
| POSITIONAL | Valid preexisting structure, EQ and predeclared CISD midpoint | Limit at tick-rounded midpoint; no fresh CISD required |

For a long continuation, trigger = H_confirm + offsetTicks * tickSize. For short, trigger = L_confirm - offsetTicks * tickSize. Round away from confirmation extreme.

- Arm only after completed confirmation candle. Require positive stop distance, configured risk bounds, available liquidity room, session eligibility, fresh data and no conflicting active order.
- SMT default records confluence only. Missing reference data means UNAVAILABLE, not NO_DIVERGENCE; in required mode fail closed until known.
- Cancel unfilled entry on daily/weekly invalidation, wrong-side close through CISD, consumed objective, cutoff, higher-timeframe expiry, data-quality degradation or risk veto.
- validUntil = earliest relevant weekly/daily expiry, entry cutoff, configured order lifetime.
- A missed initial entry does not authorize chasing. Later continuation must have its own fresh confirmation and meet all gates, including remaining attempt budget.
- Positional research arm: freeze midpoint and EQ boundaries at arming, require aligned protected swing, cancel on structural breach/expiry; never move an unfilled limit to chase. Exact candle-body stop variant remains unresolved; default use protected extreme.

### 5.4 Risk, targets and trade management

- Long stop = protected low minus buffer; short stop = protected high plus buffer. Round outward to exchange tick grid. Do not widen after fill.
- Recalculate actual R from fill; reject excessive chasing before execution where possible. If execution reports unexpected price or partial fill, risk layer applies predeclared protective action.
- Fixed-R target = entry ± rTarget * initial stop distance; round conservatively toward entry.
- Daily/weekly objective: nearest configured unswept structural level in trade direction; freeze at arm, recheck at fill. Do not claim objective must be reached.
- Gate reward/risk against available objective room after costs; see section 11. Reject if insufficient.
- Partial runner: choose integer contract allocation before entry. Example two contracts, one at 2R and one at 4R gives 3R gross if both targets hit; if runner hits original -1R stop, combined gross is 0.5R. For one contract, disable partials. Account risk and margin layer must authorize quantity; this strategy does not size trades.
- Stops remain active outside signal hours. No overnight or weekend exposure in baseline; flatten before configured close accounting for halts and holidays. Separate overnight profile must explicitly model session gaps, margin and calendar risk.
- Technical invalidation and broker stop are distinct; stop fills can exceed planned risk during gaps. No guarantee of exit at stop price.
- Fresh daily/weekly contexts cannot reuse stale order IDs. Existing open positions retain protective management even when parent state expires.

## 6. State machine

Three nested lifecycles plus independent execution lifecycle; one aggregate per instrument/profile, not one global state.

| Scope | States |
|---|---|
| Weekly | IDLE, ACTIVE, OBJECTIVE_REACHED, INVALIDATED, EXPIRED |
| Daily | IDLE, ALIGNMENT_SET, WICK_MONITORING, WICK_CONFIRMED, INVALIDATED, EXPIRED |
| Hourly setup | IDLE, MONITORING, ENTRY_ARMED, CANCEL_PENDING, FILLED, REJECTED, EXPIRED |
| Position | FLAT, OPEN, PARTIALLY_EXITED, EXIT_PENDING, CLOSED |

Transitions:

- Weekly IDLE → ACTIVE on qualifying closed weekly bias; ACTIVE → EXPIRED on boundary, INVALIDATED on weekly breach, OBJECTIVE_REACHED on target consumption.
- Active week + aligned closed daily setup → ALIGNMENT_SET; target session open → WICK_MONITORING; valid hourly evidence → WICK_CONFIRMED.
- WICK_CONFIRMED → WICK_MONITORING on wick breach if daily context valid; daily EQ breach → INVALIDATED, session close → EXPIRED.
- Valid wick + fresh entry candidate → ENTRY_ARMED; broker fill → FILLED and position OPEN.
- Cancellation request → CANCEL_PENDING until broker acknowledgment; if fill wins race, manage position and protective order immediately, never treat as flat.
- OPEN → PARTIALLY_EXITED on partial fill, EXIT_PENDING on exit instruction, CLOSED only on confirmed full exit.
- After stop/target, fresh hourly monitoring requires active parents and remaining attempt budget. Count an attempt on first entry fill, not duplicated events.
- Parent expiry cancels pending descendants; filled positions remain under independent exit control. No overnight position in baseline.
- Corrected/missing market data requires reconciliation; never retroactively place live orders.

Process same-timestamp events deterministically: calendar/boundary and finalized parent bars first, invalidation/risk gates before new entries, then lower-timeframe confirmations; execution events ordered by broker sequence. Distinguish completed-bar signal logic from intrabar execution/risk events.

## 7. Implementation outline (TA4J)

- Reuse 1m ingestion and deterministic aggregation for 1W, 1D and 1H, plus remaining Fractal Model timeframes. Anchor weeks to exchange-defined trading sessions, not ISO UTC weeks; weekly open/close and holidays must be calendar-sourced. Handle DST, maintenance gaps, early closes, missing data and contract rollovers.
- Aggregate week from finalized daily bars; running daily OHLC is a separate snapshot, never a completed BarSeries entry. Keep available-at timestamps for all derived indicators.
- Use TA4J BarSeries per instrument/timeframe and a precision-safe numeric implementation backed by BigDecimal; convert at boundary with explicit scale and rounding.
- Shared rules: CandleTwoClosureRule, CandleThreeClosureRule, EquilibriumIndicator, FairValueGapIndicator, SwingPointIndicator, ChangeInStateOfDeliveryRule, ProtectedSwingConfirmationRule, ContinuationTriggerRule.
- New adapters: WeeklyBarAggregator, WeeklyBiasEvaluator, DailyAlignmentEvaluator, NestedBiasStateCoordinator, EntryPolicy, WeeklyObjectiveResolver, SessionExitPolicy, PartialRunnerPolicy.
- Reuse SmtDivergenceEngine with synchronized corresponding closed bars and collection timestamps; no independent TradeSignal from SMT.
- Spring Boot configuration binding with validated per-instrument profile. Keep pure domain engine independent of broker, framework scheduling and persistence.
- Return immutable TradeSignal to existing IBKR adapter. Use stable IDs derived from profile, instrument, parent IDs, confirmation bar ID and policy version. Persist snapshots/event log and replay after restart; use idempotent outbox and broker reconciliation.

Illustrative contracts (adapt to existing Java types; not compiled code):

```java
enum FractalModelProfile {
    TTFM_SCALPING, DAILY_EXPANSION, WEEKLY_EXPANSION
}
enum EntryMode {
    SWING_POINT, CANDLE_CLOSURE, CISD_CONTINUATION, POSITIONAL
}
record WeeklyBias(
    String id, String instrument, Direction direction,
    ClosureType closureType, Instant confirmedAt,
    Instant effectiveFrom, Instant validUntil,
    BigDecimal referenceHigh, BigDecimal referenceLow,
    BigDecimal equilibrium, Optional<BigDecimal> objective
) {}
record DailyContext(
    String id, String weeklyBiasId, Instant effectiveFrom,
    Instant validUntil, BigDecimal equilibrium
) {}
record FractalSetup(
    String id, String profileId, String weeklyBiasId,
    String dailyContextId, Direction direction,
    ProtectedSwing protectedSwing,
    Optional<SmtDivergenceEvent> smt, EntryMode entryMode,
    BigDecimal entry, BigDecimal stop, BigDecimal target,
    Instant confirmedAt, Instant validUntil
) {}
interface EntryPolicy {
    Optional<FractalSetup> evaluate(SetupContext context);
}
```

TradeSignal also carries actual order intent, tick size, risk/target policy, protective conditions, configuration hash, availability timestamp and expiry. Do not send unsupported mutable objects across execution boundary.

**Backtest mechanics:** use 1m execution stream. For baseline continuation, once trigger is touched on a later bar, fill at the next available bar open per inherited conservative execution convention; reject if expiry or cancellation occurred before fill. This is a simulation assumption, not promise of real stop-order behavior. Model native stop fills and gaps as an additional arm. Candle-close market entries fill next available open. Positional limits may fill only after arming on subsequent data; conservative fill at limit when touched, no optimistic price improvement. If stop and target both touched and sequence unknown, stop first. Include gaps and partials; no future-bar invalidation may influence earlier decision. Use causal contract rolls; record actual contract prices and mapped levels.

**Observability:** Micrometer counters for bias conflicts, confirmations, rejected setups by bounded reason, missing bars, invalidations, fill/cancel races; timers for evaluation latency; gauges for open risk/state count. Put individual event IDs/prices in structured logs, not metric tags. Record configuration/version and replay hash.

## 8. Relationship to TTFM

| Profile | Bias | Reversal | Entry |
|---|---|---|---|
| TTFM scalping | 1H | 15m | 1m |
| Daily expansion | 1D | 4H/1H | 15m/5m |
| Weekly expansion | 1W | 1D | 1H |

Share domain rules and signal contracts. Weekly adds parent bias lifecycle, weekly aggregation/objectives, daily alignment, positional policy and potential longer holding. Protected Swing supplies structural confirmation/invalidation. SMT adds optional cross-market evidence; does not override EQ, invalidation or parent direction. Existing profiles remain unchanged by default. Portfolio risk layer arbitrates simultaneous signals across profiles so duplicated exposure is not mistaken for independent trades.

## 9. Decisions and open items

| Item | Proposed decision | Validation |
|---|---|---|
| Weekly closure vs liquidity narrative | Closure-only baseline | Label source slides; derive narrative separately |
| Weekly invalidation | Daily EQ close or weekly reference extreme breach | Compare each rule and combined policy |
| Daily swing | Closed aligned C2/C3 at POI | Compare daily pivot/protected swing variants |
| Wick confirmation | Hourly CISD + associated protected extreme | Hand-label cases, replay running extremes |
| EQ policy | Reuse v0.5 policy, separately identify weekly/daily range | Confirm against author's EQ guide |
| Continuation | 2 tick offset, next-open model | Compare offsets and native stop fill simulation |
| Entry expiry | Earliest parent/session expiry | Test cancellations and boundary races |
| Positional midpoint | Protected extreme to series-open level | Verify chart boundaries; disabled meanwhile |
| Stop refinement | Disabled baseline | Compare body vs wick with net costs |
| Targets | 2R fixed, daily/weekly arms separately | Check unswept objective and net room |
| Attempts | 1/day, 3/week | Compare limited variants on independent periods |
| Overnight/weekend | Disabled baseline | Stress gaps, margin and exits in separate arms |
| Calendar | Instrument-specific exchange calendar | Test DST, holidays and rollovers |
| SMT | Context only | Compare OFF/required without changing baseline labels |
| Missing data | Suppress affected new entries | Replay outages, corrections and late reference bars |
| Partial runner | Integer quantities, predeclared | Test single-contract rejection and partial fills |

All assumptions must be frozen in a versioned experiment manifest before evaluation. No numeric parameter above is represented as a universal author rule.

## 10. Test and validation plan

- Unit tests: bullish/bearish C2/C3, equality, outside-bar conflict, weekly expiry, target consumption, daily POI and EQ, hourly CISD/protected swing, positional midpoint, tick rounding, stop/target net-room validation.
- Mirrored tests for all long/short conditions; BigDecimal scale differences must not affect equality.
- State tests: weekly persists after hourly stop, daily invalidates independently, overnight flatten, new week resets, parent cancel propagates, duplicate events, cancel-fill race, restart reconciliation.
- Calendar tests: Sunday open/session labels, DST changes, holidays, early closes, maintenance gaps, missing bars and rollover. No order during excluded sessions.
- Causality: one-bar-at-a-time replay equals batch; closed weekly/daily bars available only at close, no use of completed daily wick before close, pivot delays respected, SMT availability explicit. Same event stream/config produces same signal hash.
- Fixture tests: independently label author PDF weekly closure slides and daily/hourly examples, including missed continuation and failed setup; do not infer exact chart prices from unlabeled sketches. Two independent annotators, third adjudicator, future bars hidden.
- Integration: Maven/JUnit tests, simulated IBKR adapter, persisted outbox/restart, multiple profiles and instrument isolation. Target at least 80% line/branch coverage for new domain code, with every critical transition tested.

| Research arm | Profile/variation |
|---|---|
| A | Existing 1H/15m/1m scalping |
| B | Daily 1D/1H/5m |
| C | Daily 1D/4H/15m |
| D | Weekly 1W/1D/1H baseline |
| E | D + SMT required; compare against context-only labels |
| F | D with positional entry |
| G | D with continuation disabled vs enabled |
| H | D with daily/weekly objective or partial runner |
| I | D with overnight exposure explicitly enabled |

Run on same eligible historical periods per instrument and cost case; account for different exposure and capital usage. Measure trade frequency, net expectancy/R, win rate, profit factor, maximum drawdown, MAE/MFE, holding duration, overnight/weekend exposure, time to first setup, wick invalidations, objective attainment, performance by session/day and opportunity cost of filters. Report rejected setups and confidence intervals.

Bare-trigger falsification: test hourly continuation trigger alone before adding weekly/daily filters, compare increments on fixed datasets. Use chronologically ordered walk-forward train/validation/untouched holdout, embargo overlapping trades where appropriate, freeze parameters and cap pre-registered variants around 50; correct multiple comparisons or use independent confirmatory periods.

Sample-size planning: for an illustrative independent-trade standard deviation 1.5R, two-sided 95% interval half-width e, n ≈ (1.96 * 1.5/e)^2: about 3,458 trades for 0.05R precision or 865 for 0.10R. These are precision illustrations, not power calculations. At hypothetical 100 trades/year, that is roughly 35 or 9 years; clustering by week and overlapping exposures reduce effective sample size. Use weekly/block bootstrap or dependence-aware inference; do not claim an edge based on a few selected examples.

Paper-trade gate: untouched net expectancy confidence lower bound above zero, sufficient dependence-adjusted sample size for claimed edge, robustness across base and at least one stressed cost case, acceptable drawdown and operational reconciliation. No live activation from this document alone.

## 11. Cost model

Use instrument metadata, actual contract multiplier/tick value and effective-dated fees from the execution layer. Avoid hard-coding older specification's ambiguous point/tick units.

For quantity q, tick size t, monetary tick value v, stop distance d in price units:
- initial monetary risk = q * (d/t) * v.
- round-trip cost = spread/slippage ticks * q * v + sum of commissions/exchange/broker charges across fills.
- cost in R = round-trip cost / initial monetary risk.
- net R = (gross realized P&L - all costs) / initial monetary risk.
- fixed target T and fixed loss 1R, constant cost c in R: breakeven win rate = (1+c)/(T+1). Not applicable unchanged to variable exits or gap losses.
- Net reward-to-risk gate = (gross potential reward - estimated costs)/(gross potential loss + estimated costs). Use positive conservative denominator and reject when below configured minRoomR.

Illustrative research cases only: low one-tick spread with low fees; base observed spread and effective fee schedule; stress wider spread, additional stop slippage, gaps and partial-exit charges. Record exact assumptions by instrument/date. Recompute on actual contract fills rather than adjusted chart prices. Do not double-charge implicit spread if already reflected in fill prices. Charge each partial execution and rollover as incurred. Report cost sensitivity by stop distance and session; overnight gap losses may exceed 1R. No claim of current broker fees or contract specifications.

## 12. Non-goals

- No standalone duplicated NineToFiveTradingEngine.
- No discretionary prediction of the weekly target or exact daily extreme without a causal rule.
- No requirement to trade daily, require SMT, or catch every expansion.
- No production broker routing, position sizing or margin policy in this strategy specification.
- No claim that higher timeframes improve profitability or reduce financial risk.
- No LLM-generated live signals, no guaranteed fills, no look-ahead, no unvalidated positional mode or live enabling.

## 13. Source references

- TTrades official written lesson: https://ttrades.com/how-to-trade-with-a-9-5-job-ttrades-fractal-model-explained/
- Official 11-page presentation: https://ttrades.com/wp-content/uploads/2026/10/TTrades-9-5-Model.pdf
- Video: https://www.youtube.com/watch?v=cWDnzI3lpUk
- Internal references: FractalModelComponent–Specification.md v0.5; ProtectedSwingComponent-Specification.md v0.1; SmtDivergenceComponent-Specification.md v0.1; existing TTFM scalping strategy.

| Video marker | Chapter (metadata, not transcript verification) |
|---|---|
| 00:00 | Intro |
| 00:29 | PDF |
| 02:29 | Example 1 |
| 04:10 | Example 2 |
| 05:18 | Example 3 |
| 06:22 | Example 4 |
| 08:10 | Example 5 |
| 09:30 | Example 6 |
| 11:56 | Outro |

| Presentation PDF page (1-based) | Topic |
|---|---|
| 1 | Cover |
| 2–4 | Weekly bias / C2 closure |
| 5 | Confirm weekly swing point using daily context |
| 6–10 | Daily-to-hourly Fractal Model examples |
| 11 | Resources |

Source-derived concepts: weekly directional context, aligned daily swings, hourly entries and CISD preference, periodic candle-close monitoring, positional alternative, protected invalidation, continuation, and potential daily/weekly targets. Engineering interpretations: all formal thresholds, precedence, calendar rules, exact entry/exit mechanics, midpoint boundaries, risk gates, lifecycle implementation and tests above.

**v0.1 acceptance:** implement shared profile as research-only; validate against source fixtures and causal historical replay before enabling execution. Keep existing scalping/daily profile behavior unchanged.
