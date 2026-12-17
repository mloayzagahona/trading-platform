# TTFM 2026 Strategy – Specification

Draft v0.1 · December 10, 2026 · Java / Spring Boot / TA4J / IBKR

Source: TTrades, “Best Trading Strategy for 2026 (TTFM)” — https://www.youtube.com/watch?v=v1X8UMWgWmI

Supporting lesson: https://ttrades.com/best-trading-strategy-for-2026-ttfm/

Normative project dependencies: Fractal Model Component v0.6, Protected Swing Component v0.1, SMT Divergence Component v0.1.

Status: proposed implementation contract; no demonstrated trading edge. **PROPOSED** identifies engineering decisions, not author-prescribed rules. MUST denotes an implementation requirement, not necessarily a source claim.

## 1. Purpose and scope

Implement the Daily / 4H / 15m TTFM strategy as an orchestration layer over reusable components. Establish daily directional bias, confirm aligned 4H structure, then seek a 15m continuation setup with a structural invalidation reference. The strategy trades anticipated expansion, not every liquidity sweep or divergence.

Initial instruments: MNQ and MGC via the existing IBKR execution layer. These are project choices, not restrictions imposed by the lesson. No order routing, portfolio allocation, position sizing, discretionary LLM decision-making or claims of profitability are in scope.

This profile is distinct from the 2027 daily model and the hourly scalping profile. Existing specifications remain unchanged. Where v0.6 lacks a required capability, expose a dependency gap rather than silently changing its semantics.

## 2. Model overview

| Stage | Timeframe | Output |
| --- | --- | --- |
| Daily formation | 1D | C2 reversal, C3 reversal or C3 continuation candidate |
| Bias-formation confirmation | 1H | Causal CISD evidence associated with the reversal formation |
| Intraday alignment | 4H | Aligned C2 or C3 closure |
| Intraday confirmation | 15m | CISD associated with the 4H formation |
| Entry refinement | 15m | New protected swing at a qualifying POI |
| Risk and execution | Base feed / broker | Armed entry, structural stop, target and expiry |

```mermaid
flowchart TD
 A[Closed daily formation] --> B{Bias and associated CISD valid?}
 B -- No --> X[Wait or reject]
 B -- Yes --> C[Aligned 4H closure]
 C --> D[Associated 15m CISD]
 D --> E[New 15m protected swing at POI]
 E --> F{Objective available and risk acceptable?}
 F -- No --> X
 F -- Yes --> G[Arm continuation entry]
 G --> H[Broker fill and trade management]
```

SMT is optional context throughout; it cannot override invalid structure. A valid bias may produce zero trades. A consumed objective calls for a new valid setup and objective, not chasing the initial move.

## 3. Configuration

Proposed profile; all numerical defaults inherit project research assumptions or are explicitly marked proposed. No universal session or fixed-R policy is attributed to TTrades.

```yaml
strategy:
  name: TTFM_2026
  instruments: [MNQ, MGC]
  timeframes:
    base: 1m
    bias: 1D
    bias-confirmation: 1H
    alignment: 4H
    alignment-confirmation: 15m
    entry: 15m
  bias:
    c2-reversal: true
    c3-reversal: true
    c4-continuation: true
    require-reversal-cisd: true
    closure-policy: RECLAIM_SWEPT_BOUNDARY
  alignment:
    c2-enabled: true
    c3-enabled: true
    require-cisd: true
  protected-swing:
    required: true
    context-mode: ANY
    liquidity-sweep-enabled: true
    fair-value-gap-enabled: true
  smt:
    mode: CONTEXT_ONLY
  entry:
    mode: CONTINUATION_STOP
    entry-offset-ticks: 2
    max-attempts-per-bias: 1
    reject-consumed-objective: true
  risk:
    exit-mode: FIXED_R
    r-target: 2.0
    min-room-r: 2.0
    stop-buffer-ticks: 1
    min-stop-ticks: {MNQ: 8, MGC: 8}
  calendar:
    zone: America/New_York
    confirmation-cutoff: '11:00'
    entry-cutoff: '14:00'
    exclude-truncated-4h-pattern-bars: true
  execution:
    fill-mode: RESTING_STOP
    allow-lookahead: false
```

- Calendar and cutoff defaults are inherited research policies from v0.6, not video rules. Unlike v0.6's session-dependent entry pairs, this profile retains 4H/15m throughout eligible windows. Test the cutoff effect separately.
- `closure-policy`: alternative `RETURN_INSIDE_REFERENCE_RANGE` requires both boundaries; compare with reclaim-only policy. Do not silently switch.
- `entry.mode`: `CONTINUATION_STOP`, `PROTECTED_SWING_RETEST`, `POSITIONAL_ENTRY`. Only continuation-stop is initially enabled; other modes require explicit executable rules before activation.
- `smt.mode`: OFF, CONTEXT_ONLY, REQUIRE_DIVERGENCE (experimental).
- Candidate expiry, maximum attempts, minimum stop, target room and stop buffer are independently configurable. Missing required configuration fails startup validation.

## 4. Definitions and formal rules

Use BigDecimal or exact tick arithmetic. Comparisons are strict unless explicitly stated. C1, C2, C3, C4 are consecutive eligible candles on the same timeframe. A truncated bar breaks a pattern under the default policy; do not skip it and join nonconsecutive bars. Let O,H,L,C denote open, high, low, close.

| Formation | Bullish predicate | Bearish predicate | Target candle |
| --- | --- | --- | --- |
| C2 reversal | L2 < L1 and C2 > L1 | H2 > H1 and C2 < H1 | C3 |
| C3 reversal | C2 < L1 and C3 > max(O2,C2) | C2 > H1 and C3 < min(O2,C2) | C4 |
| C3 continuation | Valid bullish C2 reversal and C3 > H2 | Valid bearish C2 reversal and C3 < L2 | C4 |

Here C2 and C3 in inequalities denote closing prices. The continuation predicate is a proposed mechanical interpretation of a strong close beyond the preceding candle. For C3 reversal, require the failed C2 sweep context. Equal boundary closes do not qualify under strict comparisons. Reversal formation also requires associated CISD evidence. Continuation inherits the confirmed C2 reversal; it must not borrow future CISD. Whether fresh C3 CISD is additionally required is an open research question.

```java
public enum ExpansionType {
    C3_AFTER_C2_REVERSAL,
    C4_AFTER_C3_REVERSAL,
    C4_AFTER_C3_CONTINUATION
}
```

**CISD:** change in state of delivery, using the Protected Swing component's configured opposing candle-series confirmation rule. A bullish close through the relevant down-close series confirms a protected low; bearish is the mirror. The precise series-selection policy is a dependency and must be versioned.

**Causal association (PROPOSED):** each confirmation carries parent formation ID, parent interval, direction, context timestamp, series boundaries and confirmation timestamp. Daily reversal CISD must close within the relevant reversal candle's interval, and be available by its close. The same rule applies to 4H formation and its 15m CISD. A subsequent entry CISD is a distinct event and must follow the aligned 4H confirmation. Do not use one event to satisfy multiple stages by default.

**POI:** qualifying liquidity sweep or FVG interaction, as defined by Protected Swing v0.1. Record SWEEP, FVG or BOTH. Equal highs/lows are a possible liquidity reference, not an independent bypass of the sweep/FVG requirement. No qualifying context means no entry.

**Objective:** a directionally relevant, pre-existing liquidity level known at decision time. Proposed baseline: nearest unswept confirmed swing high for longs or low for shorts, using a configured causal swing detector. No objective means no entry. A level is consumed when price reaches or crosses it after its creation. Track consumption independently of entry decisions.

**EQ and wick:** reuse Fractal Model v0.6 definitions and causal running extremes where enabled. The 2026 lesson does not independently establish the v0.6 EQ calculation, small-wick fraction or time cutoffs. These are inherited profile policies subject to ablation.

## 5. Stage requirements

### 5.1 Daily bias

- Process completed daily bars using the instrument calendar. Generate candidate expansion type and direction using section 4.
- Associate reversal CISD from completed 1H bars with the parent reversal formation. Reject missing, late, wrong-direction or unrelated evidence.
- For C4 continuation, retain the original confirmed C2 lineage and require the completed C3 continuation close.
- If multiple candidates conflict, stand down for the target day (PROPOSED); log ambiguity. Same-direction duplicates collapse to one bias with all qualifying evidence recorded.
- Bias becomes actionable only after all required evidence is available and only for its target session. Set `validUntil` to that session's actual close.

### 5.2 Aligned 4H formation and target-day wick

- During the target day, require an aligned closed 4H C2 or C3 reversal and associated closed 15m CISD. Do not substitute the v0.6 ANY mode (hourly CISD alone) for this profile.
- Track running target-day low/high causally; no final daily extreme is visible intraday.
- The bias-formation CISD and target-day wick confirmation are independent stages.
- Apply configured wick fraction, EQ and confirmation cutoff policies from v0.6 if enabled. Record their rejection reasons separately.
- A 4H formation closing after the confirmation cutoff cannot newly qualify; the cutoff does not cancel an already confirmed setup.
- A breach of the confirmed target-day wick invalidates the alignment. Before fill, cancel pending entries and optionally re-monitor if attempts and wick-invalidation budget remain and the cutoff has not passed. After fill, manage the position under the structural stop and invalidation policy.

### 5.3 Entry-level protected swing

- After aligned 4H confirmation, require a fresh 15m protected swing in the bias direction at a qualifying POI. Confirmation is on bar close only.
- Bullish: low-side sweep or bullish FVG interaction followed by confirmed bullish CISD. Bearish: mirror.
- Record combined sweep/FVG context separately for research; do not require both by default.
- SMT is recorded if available. Missing reference data is UNAVAILABLE, not NONE. In CONTEXT_ONLY mode it does not block a valid setup.
- Reject any setup whose bias, alignment, protected swing or objective is invalidated before entry.

### 5.4 Objective and entry arming

- Freeze the objective ID, level, structural stop and planned entry when arming. Do not move the objective simply to make reward-to-risk pass.
- For a long, planned stop-entry is confirmation candle high plus configured offset; short is low minus offset (PROPOSED, inherited offset default). Order becomes eligible only after confirmation close.
- Initial stop is beyond the entry protected swing by configured buffer. Reject stops below minimum distance rather than artificially widening them.
- Require positive initial risk and sufficient room to the nearest unconsumed objective. Fixed-R target must not lie beyond that objective under baseline policy.
- If the objective is consumed before fill, cancel and wait for a fresh protected swing and newly eligible objective. Never retroactively select a different objective for the same signal.
- Recheck risk on gap fills; record any risk violation and apply configured broker-safe exit policy, not a fictional rejected historical fill.
- No new entries at or after entry cutoff or after session close. Cancel pending orders on cutoff, invalidation or expiry.

### 5.5 Execution and exits

- Resting-stop simulation: first eligible subsequent base bar touching the stop triggers fill; long fill is max(bar open, entry stop), short min(bar open, entry stop), plus adverse slippage. Never fill on the confirmation bar.
- Alternative next-bar-open mode: after a subsequent trigger bar first touches the stop, fill at the following eligible bar open; cancel if expiry occurs before fill. Report separately from resting-stop results.
- Intrabar stop/target ambiguity: use finer data when available, otherwise conservative adverse ordering. Record ambiguous bars. Do not assume favorable sequencing.
- Exit modes: FIXED_R (2R research default), HTF_TARGET, END_OF_HTF_CANDLE, END_OF_DAY. Time exits and actual fees are project policies, not source-prescribed rules.
- No stop widening. Optional stop refinement requires a new confirmed protected swing, valid tick rounding and no increase in initial risk; disabled until tested.
- Flatten by actual session close. Broker acknowledgements and fills, not theoretical state, determine live position status. Handle cancel/fill races and partial fills in execution layer.

## 6. State machine

| From | Event / guard | To | Action |
| --- | --- | --- | --- |
| IDLE | Daily candidate available | DAILY_BIAS_CANDIDATE | Store lineage |
| DAILY_BIAS_CANDIDATE | Associated CISD valid | DAILY_BIAS_CONFIRMED | Freeze bias and expiry |
| DAILY_BIAS_CANDIDATE | Missing/invalid evidence at decision deadline | DONE | Record rejection |
| DAILY_BIAS_CONFIRMED | Target session opens | WAITING_FOR_4H_SWING | Initialize running extremes |
| WAITING_FOR_4H_SWING | Aligned closure and CISD before cutoff | FOUR_H_STRUCTURE_CONFIRMED | Freeze wick reference |
| WAITING_FOR_4H_SWING | Cutoff reached | DONE | Stand down |
| FOUR_H_STRUCTURE_CONFIRMED | Valid alignment | WAITING_FOR_15M_SETUP | Enable entry detector |
| WAITING_FOR_15M_SETUP | Fresh protected swing and risk/objective checks pass | ENTRY_ARMED | Emit order intent |
| ENTRY_ARMED | Broker fill | IN_TRADE | Record actual risk |
| ENTRY_ARMED | Objective consumed or entry swing invalidated; retry allowed | WAITING_FOR_15M_SETUP | Cancel and await fresh setup |
| ENTRY_ARMED / WAITING_FOR_15M_SETUP | Alignment invalidated; retry allowed before confirmation cutoff | WAITING_FOR_4H_SWING | Cancel; increment wick invalidations |
| IN_TRADE | Stop; attempts remain and alignment valid and entry window open | WAITING_FOR_15M_SETUP | Increment attempts; require fresh setup |
| IN_TRADE | Target, time exit, or stop without eligible retry | DONE | Record outcome |
| Any pre-fill state | Bias invalid, expiry, or applicable cutoff | DONE | Cancel pending intent |
| IN_TRADE | Bias invalidation or session expiry | EXIT_PENDING | Request exit |
| EXIT_PENDING | Flat confirmed | DONE | Reconcile fills |
| DONE | Next daily close and flat confirmed | IDLE | Reset session state; process new daily candidate |

PROPOSED: attempts count on first fill of an entry intent, not on signal emission. Default one attempt, so stop-out normally ends the day. Entry cutoff applies only to new entries, not open-position management. At simultaneous events prioritize broker reconciliation and risk/invalidation before new entries. At a daily close, finalize old session then evaluate new bias; do not reset a live position. Cancellation acknowledgement is required before rearming in live mode; pending cancel is an execution substate. Persist state and event IDs for restart recovery.

## 7. Implementation outline (TA4J)

| Component | Responsibility |
| --- | --- |
| TtfmStrategyEngine | Orchestrate state and profile policies |
| FractalModelEngine | Reuse C2/C3, EQ, wick and bias primitives |
| ExpansionContinuationRule | Proposed extension for C4 continuation |
| ProtectedSwingEngine | Shared CISD, context and structural invalidation |
| SmtDivergenceEngine | Optional synchronized cross-market evidence |
| LiquidityObjectiveTracker | Causal objective creation, selection and consumption |
| TimeframeAlignmentRule | Parent interval and direction validation |
| ContinuationEntryRule | Deterministic entry intent |
| TradeRiskEvaluator | Tick arithmetic, room, cost and stop validation |
| TradingCalendar / BarAggregator | Session-aware aggregation |

```java
public record TtfmSetup(
    String setupId, String instrument, Direction direction,
    ExpansionType expansionType, String biasId,
    String alignmentId, String protectedSwingId,
    String objectiveId, BigDecimal objectivePrice,
    BigDecimal plannedEntry, BigDecimal structuralStop,
    Instant availableAt, Instant validUntil,
    String configVersion) {}
```

Use immutable domain events and injected clock/calendar. Maintain independent state per instrument and strategy profile. TA4J indicators and rules must consume only bars closed and available at the evaluation timestamp. For equal close timestamps, aggregate all relevant completed bars before evaluating parent formations; never use a subsequent bar's data. Deduplicate events with stable IDs derived from instrument, profile, parent IDs and event timestamp. Reject out-of-order data or replay explicitly from a checkpoint; no silent mutation of past signals.

Normal ET session is 18:00–17:00 next day; 4H bars start 18:00, 22:00, 02:00, 06:00, 10:00, 14:00. Final 14:00–17:00 bar is truncated and excluded from pattern detection by default. Use instrument-specific exchange calendars for holidays, early closes, maintenance and DST; no synthetic bars across closures. Overnight and NY research windows inherit v0.6 (18:00–09:30, 09:30–14:00), both using 4H/15m in this profile. Calendar verification remains a deployment prerequisite.

Observability: structured SLF4J logs for transitions, formation IDs, evidence timestamps, POI, objective consumption, rejection reason, planned/actual risk and execution reconciliation. Micrometer counters for candidates, confirmed biases, alignment, setups, fills, invalidations, missing data and rejection categories; timers for processing latency. Avoid high-cardinality IDs in metric tags.

## 8. Relationship to existing components

| Responsibility | Owner |
| --- | --- |
| Fractal candle definitions and EQ | Fractal Model v0.6 |
| Opposing series and protected swing | Protected Swing v0.1 |
| SMT detection and classification | SMT Divergence v0.1 |
| Objective lifecycle | Proposed Liquidity Objective component |
| Profile orchestration, eligibility and expiry | TTFM 2026 strategy |
| Order routing and reconciliation | Existing IBKR layer |

Dependency changes proposed for a future Fractal Model revision: explicit C4 continuation path, separate bias-formation and target-day CISD, parent-candle association, 4H C3 alignment support. Do not change v0.6 or its ANY confirmation default globally. Implement adapters or versioned extensions until the shared contract is approved. Keep the 2027 and scalping profiles separately configurable. SMT continuation/double classification must not be used before its actual availability timestamp.

## 9. Decisions and open items

| ID | Decision / ambiguity | Initial policy and validation |
| --- | --- | --- |
| D1 | C2 close semantics | Reclaim swept boundary; compare full-range return |
| D2 | C3 continuation strength | Close beyond C2 extreme; validate against examples |
| D3 | Fresh CISD for C4 continuation | Inherit confirmed C2; test fresh evidence variant |
| D4 | CISD parent association | Within parent interval; hand-label boundary cases |
| D5 | 4H C3 reversal | Enabled; validate examples and precedence |
| D6 | Entry CISD reuse | Fresh event after alignment; test reuse separately |
| D7 | Candle series | Delegate to versioned Protected Swing policy |
| D8 | POI | Sweep or FVG; test BOTH and equal-level references |
| D9 | Objective detector | Nearest causal unswept swing; define lookback and expiry before coding |
| D10 | Objective consumed | Touch/cross; test penetration alternative |
| D11 | Entry modes | Resting continuation stop baseline; retest/positional disabled until formalized |
| D12 | Risk defaults | 8 tick minimum, 1 tick buffer, 2 tick entry offset, 2R target; sensitivity tests |
| D13 | Session cutoffs | Inherit v0.6 research windows; compare no confirmation cutoff |
| D14 | EQ and wick filters | Inherit v0.6 when enabled; ablate separately |
| D15 | SMT | Context only; mandatory mode research arm |
| D16 | Retry | One fill per bias by default; test two separately |
| D17 | Calendar | Verify instrument-specific historical schedules and truncated bars |
| D18 | Source evidence | Verify original charts and exact closure/entry wording before declaring fidelity |

D9 and D11 are explicit blockers for a fully specified objective detector and alternative entry modes. Baseline objective swing policy must be selected and frozen before implementation/backtesting; no arbitrary fallback to a future high/low.

## 10. Test and validation plan

Unit and integration tests: mirrored bullish/bearish predicates, equality boundaries, all three expansion paths, conflicting candidates, missing/late CISD, parent interval boundaries, 4H C3, new 15m protected swing, no POI, consumed objective, insufficient room, gap fills, same-bar ambiguity, cutoff guards, stop retry, daily reset, partial fills and restart recovery. Test holidays, DST, missing bars and truncated final 4H bars. Replay one bar at a time and compare with batch results. No signal may be backdated. Target at least 90% coverage of core deterministic rules (project goal, not source requirement).

Hand-label the three video examples using only information available at each decision point. For solo development, repeat blind labels after 14 days and report disagreement. Original charts have not yet been independently inspected; fixtures are not complete.

| Experiment | Configuration |
| --- | --- |
| A | Daily formation only |
| B | A + associated daily reversal CISD |
| C | B + aligned 4H closure |
| D | C + associated 15m CISD |
| E | D + fresh 15m protected swing |
| F | E + consumed-objective filter (baseline full strategy) |
| G | F + mandatory SMT |
| H | F + SMT recorded only (same trades as F) |
| I | F + validated retest execution policy |
| J | F + alternative validated continuation execution policy |

A–D require pre-registered executable benchmark entries/exits; do not compare non-executable signals to trades. E without objective filtering is an experimental arm with explicit fixed-R target policy. I/J remain blocked until their policies are frozen. Compare C3 vs both C4 paths, C2 vs C3 alignment, sweep vs FVG vs BOTH, EQ/wick filters, sessions and instrument separately. Do not pool MNQ/MGC to claim precision.

Report net expectancy, average R, win rate, profit factor, maximum drawdown, effective sample size, confidence intervals, stop distribution, trade frequency, no-entry bias days, no-POI days, consumed-objective cancellations, and opportunity cost of mandatory SMT. Include fees and slippage. Use chronological walk-forward and untouched final holdout. Limit research to 50 complete parameter configurations per instrument including joint combinations (inherited proposed budget); record every trial and account for multiple testing. Freeze parameters before holdout.

Paper-trading gate: positive out-of-sample net expectancy with dependence-aware uncertainty, robustness to realistic costs and sufficient precision for the claimed edge. Estimate attainable precision from effective sample size rather than imposing an unreachable fixed trade count. Illustrative half-width e = 1.96 × sigma / sqrt(n_eff); at sigma=1.46R, 500 effective trades yield about 0.128R and 1,000 about 0.090R. This is an approximation, not proof of power; use block bootstrap or other appropriate dependence-aware intervals. If precision is inadequate, report inconclusive and do not promote automatically.

## 11. Cost model

Reuse v0.6 tick-based model. Let s = round-trip spread allowance in ticks, l = additional round-trip slippage in ticks, v = dollars per tick, f = fees per side, d = initial risk distance in ticks. Cost in R: c = ((s+l)v+2f)/(dv). Binary fixed-target breakeven win rate p = (1+c)/(T+1). Net expectancy = p_win*T - (1-p_win) - c for the simplified binary model only; actual backtests use realized net P&L including time exits and gaps.

| Instrument | Tick size | Tick value | Assumed base round-trip cost |
| --- | --- | --- | --- |
| MNQ | 0.25 index points | $0.50 | $1.30 |
| MGC | $0.10/oz | $1.00 | $1.80 |

Assumptions: one tick spread, zero extra slippage, $0.40 per-side fees. Not verified IBKR rates. Avoid double-counting spread/slippage if already embedded in simulated fill prices.

| Instrument | Stop ticks | Cost in R | Breakeven at 2R |
| --- | ---: | ---: | ---: |
| MNQ | 8 | 0.3250 | 44.17% |
| MNQ | 16 | 0.1625 | 38.75% |
| MNQ | 32 | 0.08125 | 36.04% |
| MGC | 8 | 0.2250 | 40.83% |
| MGC | 16 | 0.1125 | 37.08% |
| MGC | 32 | 0.05625 | 35.21% |

At 45% assumed win rate, 2R target and 16-tick MNQ stop, simplified net expectancy is 0.1875R. Hypothetical only. Test adverse cost scenarios and report stop-distance bands. Normalize by actual initial risk, not refined stop distance.

## 12. Non-goals

- No standalone SMT strategy, no mandatory SMT in baseline, no LLM signal path.
- No assumption that every daily bias leads to a trade or that every protected swing is executable.
- No claim that 2R, specific offsets, cutoffs or fee assumptions are author-prescribed or profitable.
- No silent revision of shared components, broker implementation, or unsupported retest/positional execution semantics.
- No use of future bars, final daily extremes, future objective selection or hindsight chart labels.

## 13. Source references

- Exact video: https://www.youtube.com/watch?v=v1X8UMWgWmI
- Official lesson: https://ttrades.com/best-trading-strategy-for-2026-ttfm/
- Third-party transcript referenced in preceding analysis: https://tubesum.app/v/best-trading-strategy-for-2026-ttfm
- Project references: FractalModelComponent-SpecificationV6.md; ProtectedSwingComponent-Specification.md; SmtDivergenceComponent-Specification.md.

The preceding analysis reported the following video chapter markers. They are navigation aids, not independently reverified rule-level citations in this draft.

| Chapter | Timestamp |
| --- | --- |
| Introduction | 00:00 |
| PDF explanation | 00:25 |
| Example 1 | 04:28 |
| Example 2 | 08:40 |
| Example 3 | 13:14 |
| Outro | 15:46 |

Source-derived concepts as reported in the preceding analysis: daily C2/C3 directional formation; C4 continuation after strong C3 expansion; lower-timeframe CISD; aligned 4H structure; 15m protected-swing continuation; sweep/FVG context; optional SMT; avoiding late entry after an objective is reached. Exact chart examples and full video stream were not independently inspected. This specification uses the preceding analysis and the existing project specifications; it does not claim fresh transcript verification.

Engineering interpretations: all formal predicates, parent-interval association, conflict precedence, objective lifecycle, execution mechanics, state transitions, calendar defaults, costs and validation gates must be reviewed before production. The chapter markers should be checked against the original video before treating them as verified references.

Version history: v0.1 — initial strategy orchestration contract. Existing component specifications remain unchanged.
