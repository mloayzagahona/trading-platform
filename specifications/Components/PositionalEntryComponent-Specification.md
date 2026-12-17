# Positional Entry Component – Specification

Draft v0.1 · December 10, 2026 · Java / Spring Boot / TA4J / IBKR · MNQ and MGC research

Source: TTrades, “Positional Entries – Enter Before The Expansion”, August 8, 2026.
Video: https://www.youtube.com/watch?v=xMFd_kfmIqI
Official lesson: https://ttrades.com/positional-entries-enter-before-the-expansion/
Presentation: https://ttrades.com/wp-content/uploads/2026/08/TTrades-Positional-Entires.pdf
Third-party transcript: https://sozai.app/transcript/positional-entries-enter-before-expansion/

**Source status:** Official written lesson, presentation text, chapter metadata and a third-party transcript inform this draft. The original video stream was not independently played; transcript timestamps and automatic transcription may be imperfect. All formulas, numeric defaults and execution contracts described below are proposed engineering rules unless expressly identified as source concepts. No empirical trading edge is established.

## 1. Purpose and scope

Specify a reusable entry policy within the existing FractalModelEngine. A positional opening entry participates in a potential expansion immediately after a valid higher-timeframe closure when lower-timeframe CISD and an appropriate protected swing have already formed. It does not require another CISD inside the new expansion candle.

The distinction is essential: prior structural confirmation is mandatory, but confirmation of the new candle's wick is not. A positional trade may be stopped by a normal retracement before the anticipated expansion; entering early does not guarantee improved returns.

In scope: parent-model eligibility, C2/C3 expansion resolution, protected swing selection relative to EQ/FVG, entry timing, execution price validation, structural stops, target room, optional SMT, FVG limit research variant, CISD fallback, state transitions, TA4J integration and validation.

Out of scope: standalone directional strategy, broker routing, position sizing, portfolio allocation and LLM-based decision-making. Initial research targets MNQ and MGC with independent instrument configurations.

## 2. Model overview

1. Establish a valid parent Fractal Model on a configured higher/lower timeframe pair.
2. Confirm a qualifying HTF Candle 2 or Candle 3 closure and a previously completed aligned LTF CISD.
3. Find a still-valid protected swing from the prior HTF candle that provides meaningful structural invalidation, taking EQ and relevant FVG into account.
4. Determine the next expansion candle: C3 after C2 confirmation; C4 after C3 confirmation.
5. Evaluate available target room and structural risk before the opening opportunity. Revalidate with the first executable quote or modeled fill.
6. Enter near the new HTF candle open without waiting for another intra-candle CISD. Do not claim that its wick has formed.
7. Maintain the protective stop and predefined target; optional fresh protected-swing trailing and secondary entries are distinct research policies.
8. If the opening entry is unavailable, rejected or missed, the parent may still support a later independently confirmed continuation. Do not chase a missed opening entry.

The official lesson supports opening entries, prior confirmation, context-sensitive swing selection and secondary entries. The final silver example supports C4 expansion and illustrates that EQ coverage is not always absolute.

## 3. Configuration

Extend the shared EntryPolicy registry with a PositionalEntryConfig. All defaults below are research proposals; feature disabled until validated.

| Parameter | Proposed baseline | Notes |
|---|---|---|
| enabled | false | Explicit activation required |
| allowedClosureTypes | C2,C3 | Resolve expansion candle accordingly |
| timeframePairs | parent configuration | 1W/4H, 1D/1H, 4H/15m, 1H/5m, 30m/3m, 15m/1m |
| requireExistingCisd | true | Mandatory invariant, not an opt-out |
| requireProtectedSwing | true | Mandatory invariant |
| entryMode | POSITIONAL_OPEN | Separate FVG_LIMIT and OPEN_WITH_CISD_FALLBACK |
| swingSelectionPolicy | STRICT_EQ_COVERAGE | EQ_OR_FVG_ALIGNMENT and MOMENTUM_EXCEPTION experimental |
| swingFreshness | prior HTF candle | No stale or invalidated swing |
| maxEntryDelayBars | 2 | Base execution-feed bars; allows a causal next-bar fill |
| maxChaseTicks | 2 | Adverse distance from observed opening reference |
| stopBufferTicks | 1 | Per instrument, validate tick grid |
| minStopTicks / maxStopTicks | required | Instrument-specific risk bounds |
| minNetRewardRisk | 2.0 | Research threshold |
| rTarget | parent policy | Require compatible target policy; use cost-adjusted target research arm for fixed-R |
| smtMode | CONTEXT_ONLY | OFF/REQUIRE_DIVERGENCE variants |
| allowCisdFallback | false | Explicit fallback mode only |
| allowFvgLimitEntry | false | Separate experiment |
| allowMomentumException | false | No validated mechanical definition yet |
| allowStopRefinement | false | Separate structural trailing arm |
| maxAttemptsPerExpansion | 1 | Respect stricter parent and portfolio limits |
| sessionProfile | parent calendar | Explicit entry cutoffs and holidays |
| executionTimeframe | 1m | Existing base replay feed |
| allowOvernightPosition | parent policy | Never override risk controls |

Illustrative configuration fragment:

```yaml
trading:
  positional-entry:
    enabled: false
    allowed-closure-types: [C2, C3]
    entry-mode: POSITIONAL_OPEN
    require-existing-cisd: true
    require-protected-swing: true
    swing-selection-policy: STRICT_EQ_COVERAGE
    max-entry-delay-bars: 2
    max-chase-ticks: 2
    stop-buffer-ticks: 1
    minimum-net-reward-risk: 2.0
    smt-mode: CONTEXT_ONLY
    allow-fvg-limit-entry: false
    allow-momentum-exception: false
    allow-cisd-fallback: false
    allow-stop-refinement: false
    max-attempts-per-expansion: 1
```

For a runnable fixed-R research baseline, explicitly configure a cost-adjusted target (section 11), constrained by the parent objective. If the parent insists on a fixed gross 2R target, use a separately labeled lower net-threshold research arm or expect rejection; do not silently override the parent.

Validate the configuration at startup. Reject unsupported policy combinations, missing calendar or instrument metadata, negative offsets, invalid risk bounds and attempts to disable mandatory parent confirmation.

## 4. Definitions

**HTF/LTF:** higher timeframe identifies closure and expansion interval; lower timeframe supplies causal structural evidence. Execution feed may be smaller than both.

Let O_i, H_i, L_i, C_i be open/high/low/close of completed candle i. Reuse the Fractal Model definitions, not separate competing implementations:

- Bullish C2: L2 < L1 AND C2 > L1; bearish C2: H2 > H1 AND C2 < H1.
- Bullish C3: C2 < L1 AND C3 > max(O2,C2); bearish C3: C2 > H1 AND C3 < min(O2,C2).
- Equality is not a strict sweep/reclaim. Opposing qualifying directions result in conflict/no signal; same-direction C2 takes precedence over C3 on the same close.

**CISD:** shared opposing-candle-series rule; bullish close above first bearish candle open, bearish close below first bullish candle open, with existing grouping/doji policy. Only finalized bars confirm. Prior CISD and protected swing confirmation may be the same event if provenance establishes both roles.

**Expansion candle:** the immediately following HTF interval after the qualifying closure. C2 → C3; C3 → C4. Resolve using actual calendar intervals, not duration arithmetic across a maintenance gap.

**Protected swing:** shared ProtectedSwingComponent event: qualified liquidity sweep or FVG interaction plus opposing-series close-through. Generic pivot alone is insufficient. Record extreme, series, context, confirmation time, availability and invalidation status.

**EQ:** shared reference-specific equilibrium value. Use the Fractal Model v0.5 policy (full range or direction-sensitive C2 subsection where applicable). Freeze policy ID and range at decision time; do not mix daily, weekly and expansion-candle EQ values.

**Strict EQ coverage (PROPOSED):** bullish protected low P <= EQ; bearish protected high P >= EQ. This is a conservative operational interpretation, not a universal author requirement. The objective is room for a retracement to the relevant zone without hitting the chosen structure.

**FVG-aligned alternative (PROPOSED):** a relevant, active, direction-aligned zone identified before opening; bullish protected low at/below zone lower boundary, bearish protected high at/above zone upper boundary. Zone must be associated with the parent setup and its mitigation policy. Require EQ coverage OR this structural test in the experimental mode.

**Momentum exception:** a protected swing that does not fully cover EQ but may allow an anticipated shallow wick. The source illustrates it but does not define a quantitative momentum rule. Disabled; research requires explicit thresholds and validation.

**Positional opening entry:** attempt near the new HTF opening using prior confirmed structure, not a midpoint retracement and not a newly confirmed wick.

**Positional FVG limit:** separate optional limit order at a predeclared FVG level; may miss immediate expansion and cannot be counted as the same opening entry.

**CISD fallback:** fresh confirmation/continuation after opening opportunity expires or is rejected; no duplicate position or reuse of a stopped-out signal.

**R:** initial actual-fill-to-stop monetary risk, held constant for performance accounting. Net reward/risk includes expected costs in numerator and denominator; net realized R uses actual cash flows.

## 5. Stage requirements

### 5.1 Stage 1 – Parent model confirmation

- Consume immutable parent setup, direction, HTF closure ID, LTF CISD event ID, strategy profile, EQ policy and objective context.
- Require closed C2/C3 and aligned LTF confirmation available no later than the decision to arm. Prior LTF event must have formed by the close of the reference HTF candle; a late-arriving event is not backdated.
- Require all parent directional, POI, calendar and risk gates unrelated to the new expansion-candle wick. A fresh expansion-candle CISD gate must be replaced explicitly by the positional policy, not silently bypassed in other entry modes.
- Parent invalidation, stale structure or missing mandatory data prohibits arming. SMT alone cannot establish eligibility.
- Confirm parent lifecycle, session and target availability; resolve expansion interval and expiry.

### 5.2 Stage 2 – Protected swing selection

- Obtain candidate swings from shared detector, instrument/timeframe/direction matched and associated with parent setup.
- Baseline: both swing extreme and confirmation occurred within the reference HTF candle; confirmation available at decision time. Existing CISD sequence may start in earlier candle under parent policy.
- Exclude breached, superseded, unconfirmed, expired or future swings. Maintain all relevant candidates rather than keeping only nearest pivot.
- Evaluate structure before optimizing risk: strict EQ coverage or configured experimental zone alignment. Record rejection reason for each.
- Deterministic proposed ranking: eligible swings by latest confirmation, then closest protected extreme to anticipated entry among equal-time candidates, then stable swing ID. Never select using future returns, and never choose a swing simply because its stop produces the highest reward/risk.
- Freeze selected swing and reference EQ/FVG boundaries when armed. Do not widen to a deeper swing after adverse movement.
- Bullish candidate uses protected low; bearish candidate uses protected high. Select structural level first, then test risk and target room.
- If selected swing fails risk checks, reject opening entry. Optional alternative selection or refined FVG entry requires predetermined policy, not retrospective optimization.

Illustrative bullish example: entry 20,000; EQ 19,970; qualified lows 19,980 and 19,960. Under strict coverage the nearer 19,980 level is rejected; 19,960 qualifies structurally. With a buffer the stop is below 19,960. Actual reward/risk still needs revalidation.

### 5.3 Stage 3 – Opening execution

- Arm a conditional order intent only after all prior confirmations become available. Determine target expansion opening and last permissible entry instant in exchange calendar.
- At boundary, process final parent bars/invalidation before new setups. A market order cannot be filled at a historical price observed before the order existed.
- Opening reference is first eligible observed trade/quote for expansion interval, not known in advance. At submission use executable ask for buys/bid for sells or conservative simulated estimate.
- Opening delay: baseline permit only events in expansion interval through the end of its second eligible base execution bar; expiry exclusive. If source data or computation delays make the order impossible before expiry, skip. Do not fabricate a fill.
- Adverse chase: long executable entry minus opening reference <= maxChaseTicks * tickSize; short opening reference minus executable entry <= same threshold. Also validate structural stop, risk bounds, target distance, parent validity and risk veto.
- The reference open and actual entry differ under gaps/slippage; use actual fill for subsequent R. If the market opens through the stop or target, reject; never widen stop to justify entry.
- In bar-only backtest, when confirmation becomes available at the same timestamp as expansion open, do not assume that open is attainable. Use next causally available base-bar open after decision; if beyond expiry, report missed entry. See section 7 for timing sensitivity variants.
- Live execution belongs to existing IBKR adapter. Price-protected marketable-limit policy can cap adverse chase; do not assume a market order guarantees this cap. Missing or uncertain fill state requires reconciliation.

### 5.4 Stage 4 – Risk and exit

Let direction sign d = +1 for long or -1 for short; tick size t; selected protected extreme P; buffer b ticks.

- Stop S = P - d*b*t, rounded outward on tick grid.
- Risk distance D = d*(E-S) > 0, where E is executable entry reference.
- Reward distance W = d*(T-E) > 0, where T is a predefined target.
- Require instrument min/max stop ticks and net reward/risk as in section 11. Target must fit available unswept liquidity room under parent rule.
- Fixed-R target is a benchmark (e.g., 2R gross); if required net threshold is 2R, a gross 2R target cannot pass with positive costs. Either choose a higher feasible target under a separately configured policy or reject. Never silently relax threshold.
- Stop below protected low or above protected high. Broker stop and structural invalidation are separate concepts; gaps can produce larger-than-planned losses.
- Default no trailing. Experimental trailing only from a newly confirmed aligned protected swing, with stop moved toward profit and never increased risk; acknowledge broker modification before assuming protection.
- Respect parent time exit, daily/weekly objectives, integer-contract partials and overnight restrictions. No new positional order when objective already consumed.

### 5.5 Stage 5 – Alternative and secondary entries

- FVG limit research arm: freeze active zone, chosen boundary/midpoint, side, limit price, structural stop and expiry before submission; use tick rounding and causal touch/fill. No newly observed gap may retroactively justify an order.
- If FVG entry does not fill, cancel and await confirmation of cancellation before fallback can submit.
- CISD fallback arm: wait for opening attempt rejection/expiry and newly confirmed aligned intra-expansion CISD or continuation, with fresh swing and risk checks. If opening order filled, do not submit fallback unless separately authorized pyramiding policy (out of scope).
- Stop-out reentry requires new structure, active parent context and remaining attempts. No automatic retry.
- SMT mode OFF or CONTEXT_ONLY preserves baseline trade population; required-mode experiments use only evidence available at entry. A continuation/double SMT classification cannot be known before required corresponding candles close.

## 6. State machine

Separate candidate lifecycle from parent and position lifecycles.

| State | Meaning |
|---|---|
| IDLE | No eligible parent |
| MODEL_CONFIRMED | HTF closure and prior LTF CISD valid |
| SWING_SELECTED | Causal eligible protected swing frozen |
| RISK_VALIDATED | Preliminary structural/target checks passed |
| WAITING_FOR_EXPANSION_OPEN | Conditional opening intent armed |
| ENTRY_READY | Observed executable price and timing gates valid |
| ORDER_PENDING | Submitted to execution adapter |
| CANCEL_PENDING | Cancellation requested; broker state not final |
| IN_TRADE | Confirmed fill; protective management active |
| FALLBACK_MONITORING | Optional fresh CISD search |
| COMPLETED | Position closed |
| REJECTED / INVALIDATED / EXPIRED | Terminal for current opening candidate |

Transitions:

- IDLE → MODEL_CONFIRMED on valid parent; → SWING_SELECTED on selector pass; → RISK_VALIDATED on preliminary risk pass; → WAITING_FOR_EXPANSION_OPEN.
- Any pre-submit state → INVALIDATED on parent/structure breach; → EXPIRED on missed boundary/session; → REJECTED on mandatory data/risk failure.
- WAITING_FOR_EXPANSION_OPEN → ENTRY_READY once first executable quote/bar satisfies final gates; → ORDER_PENDING only after authorized order intent.
- ORDER_PENDING → IN_TRADE on fill; → CANCEL_PENDING on expiry/invalidation/risk veto; → REJECTED on broker rejection without fill.
- CANCEL_PENDING → terminal only on acknowledged no-fill cancellation; if fill wins race, transition IN_TRADE and manage actual exposure immediately.
- IN_TRADE → COMPLETED only on confirmed full exit; partial exits remain active.
- NO-FILL terminal → FALLBACK_MONITORING only when configured and parent remains valid. Fresh continuation generates a different candidate ID and uses standard policy.
- Parent expiry cancels pending descendants but does not erase existing position or protective orders.

One candidate per instrument/profile/parent/expansion interval/entry policy. Portfolio risk arbitrates competing profiles. Count attempts at first fill, not repeated callbacks. Expiry, duplicate events, replay and restart must be idempotent.

## 7. Implementation outline (TA4J)

Implement as EntryPolicy strategy inside shared FractalModelEngine, not an independent signal generator.

- Aggregate all configured HTF/LTF series from base 1m data using exchange-session calendar; handle DST, maintenance gaps, incomplete intervals, holidays and futures rollover.
- Reuse CandleTwoClosureRule, CandleThreeClosureRule, ChangeInStateOfDeliveryRule, ProtectedSwingConfirmationRule, EquilibriumIndicator and FairValueGapIndicator.
- Add ExpansionCandleResolver, ProtectedSwingSelector, EquilibriumCoverageRule, FairValueGapAlignmentRule, PositionalEntryTimingRule, PositionalRiskRewardRule, PositionalEntryPolicy and optional FvgLimitEntryPolicy.
- Use BigDecimal throughout domain comparisons and risk calculation, explicit instrument scale/tick rounding, precision-safe TA4J Num adapter. Do not use Duration for calendar-defined weeks/months without interval metadata.
- Persist source bar IDs, availability timestamps, contract ID, configuration hash, EQ policy, chosen/rejected swings and reason codes.

Illustrative interfaces (adapt to existing types; not compiled code):

```java
enum EntryPolicyType {
    CISD_CONTINUATION,
    POSITIONAL_OPEN,
    POSITIONAL_FVG_LIMIT,
    POSITIONAL_WITH_CISD_FALLBACK
}
enum ProtectedSwingSelectionPolicy {
    STRICT_EQ_COVERAGE,
    EQ_OR_FVG_ALIGNMENT,
    MOMENTUM_EXCEPTION
}
record PositionalEntryCandidate(
    String id, String instrument, String parentSetupId,
    String profileId, Direction direction,
    String higherTimeframe, String lowerTimeframe,
    ClosureType closureType, String priorCisdId,
    ProtectedSwing protectedSwing,
    BigDecimal equilibrium, String eqPolicyId,
    BigDecimal expectedEntry, BigDecimal stop,
    BigDecimal target, BigDecimal estimatedNetRewardRisk,
    Instant confirmedAt, Instant availableAt,
    Instant expansionCandleOpen, Instant validUntil
) {}
interface PositionalEntryPolicy extends EntryPolicy {
    Optional<PositionalEntryCandidate> evaluateOpening(
        SetupContext context);
}
```

Use proposal/evaluation separation internally: pre-open proposal may not yet have executable entry; only final evaluated candidate contains expected executable entry and risk. Reuse parent TradeSignal with order intent, cancellation conditions, validUntil, maxChaseTicks, policy ID and optional SMT evidence. No direct IBKR dependency in domain component.

```mermaid
flowchart TD
    A[Fractal Model parent] --> B[Prior CISD and protected swings]
    A --> C[EQ, POI, target context]
    B --> D[Protected Swing Selector]
    C --> D
    D --> E[Positional Entry Evaluator]
    F[SMT evidence] --> E
    E --> G[Timing and executable price gate]
    G --> H[Net risk and portfolio gate]
    H --> I[TradeSignal and existing execution adapter]
    G --> J[Reject or optional CISD fallback]
    H --> J
```

**Causal fill model:** distinguish exchange timestamp, arrival, decision, submission and fill. With tick/quote replay use next eligible executable quote after modeled latency; with 1m OHLC use next available bar open strictly after causal decision, not same-timestamp opening price when ordering is unknown. If opening window makes this impossible, report no fill, and compare a pre-registered wider-window arm rather than backdate the trade. A zero-latency exact-open assumption may be reported only as optimistic sensitivity, never baseline. For limit orders use subsequent bars only, conservative touch fill at limit (no assumed price improvement); gaps past stops exit at available price. Same-bar stop/target collision assumes stop first. Respect actual contract execution prices and costs.

**Observability:** Micrometer counters for eligible parents, swing selection/rejection, expiry, opening gaps, chase/risk veto, fallback, missing data and execution races; timers for decision latency; gauges for active candidates. Use bounded tags (profile, instrument, mode, reason); IDs, prices and bar timestamps in structured logs. Persist outbox and reconcile broker state after restart. No future data or LLM use.

## 8. Relationship to TTFM and existing specifications

| Component | Responsibility | Integration |
|---|---|---|
| Fractal Model v0.5 | C2/C3, EQ/FVG, directional and continuation rules | Supplies parent setup, expansion interval and risk/target constraints |
| Protected Swing v0.1 | Sweep/FVG, CISD, structural validity | Supplies eligible swing events; selector does not redefine detection |
| SMT Divergence v0.1 | Cross-instrument evidence and availability | Optional confluence or experimental filter; no independent signal |
| TTFM scalping | 1H/15m/1m profile | Positional policy applied to configured 15m/1m entry pair |
| Daily expansion | 1D bias; 4H/15m or 1H/5m entries | Positional policy on selected entry pair |
| Weekly Expansion v0.1 | 1W/1D/1H nested context | Optional positional opening at next qualifying daily candle |
| Execution/risk layer | Orders, fills, sizing, portfolio and protection | Existing immutable TradeSignal and reconciliation |

**Weekly Expansion compatibility correction:** Its v0.1 currently calls a midpoint retracement policy POSITIONAL. This new source distinguishes the opening entry from any retracement-based alternative. In a future revision of that specification, rename the existing midpoint policy to POSITIONAL_CISD_MIDPOINT_LIMIT (unverified research variant), add POSITIONAL_OPEN as defined here, and separately support POSITIONAL_FVG_LIMIT. Do not silently change behavior of existing configurations. Migration must require explicit choice for legacy POSITIONAL. Replace any requirement for confirmation of the *new* daily wick with the prior confirmation gate only for POSITIONAL_OPEN. The weekly bias and prior daily alignment remain authoritative; opening orders cannot bypass other parent rules. This document does not modify the existing files.

SMT evidence uses phase availability DETECTED/NONE/PENDING/UNAVAILABLE/DISABLED. CONTEXT_ONLY must not delay or reject a baseline entry. Required mode must fail closed when required evidence is unknown. PSP is mentioned in a forex example, but no PSP detector is required by the source; optional future integration only.

## 9. Decisions and open items

| # | Item | Proposed decision | Validation |
|---|---|---|---|
| 1 | Entry identity | Opening entry distinct from retracement | Compare source examples and prior Weekly spec |
| 2 | Prior CISD | Must exist and align before opening decision | Label each example, causal replay |
| 3 | Swing freshness | Prior HTF candle extreme and confirmation | Compare older-swing arm separately |
| 4 | EQ calculation | Shared versioned policy | Verify against author EQ lesson |
| 5 | EQ coverage | Strict inclusive long <= / short >= | Hand-label AUD/USD multiple-swing example |
| 6 | FVG alternative | Active structurally associated zone | Confirm zone boundaries/mitigation |
| 7 | Momentum exception | Disabled | Derive explicit shallow-wick/momentum criteria from silver case |
| 8 | Ranking | Latest eligible confirmation then distance/ID | Validate disagreements with manual labels |
| 9 | Opening window | Two base-bar window; 2 tick chase | Test latency and missed-fill frequency |
| 10 | Stop buffer | 1 tick, instrument specific | Compare 0–4 ticks; no invalid stop tightening |
| 11 | Net gate | 2R minimum | Compare feasible gross targets vs cost-adjusted target |
| 12 | FVG limit | Separate frozen price policy | Touch, trade-through and queue assumptions |
| 13 | Current wick | Unconfirmed when entering | Compare stop-out-before-expansion frequency |
| 14 | Fallback | Explicit policy; no duplicate fills | Compare cancel races and attempt budgets |
| 15 | SMT | Context only | OFF parity and required divergence ablation |
| 16 | Trailing | Disabled initially | Compare fresh protected swing transitions |
| 17 | Calendar/roll | Parent exchange calendar and causal mapping | DST, early close, gaps and contract tests |
| 18 | Legacy POSITIONAL | Explicit migration, never automatic | Configuration compatibility tests |

All numerical choices must be frozen in a versioned experiment manifest; source examples are not training/holdout evidence of profitability.

## 10. Test and validation plan

### 10.1 Unit, state and integration tests

- Mirrored bullish/bearish C2 and C3 closures; equality/conflicts; exact expansion interval C3/C4; prior CISD availability.
- Candidate with closest invalid EQ swing and deeper qualifying swing; equality; multiple eligible swings; missing EQ; expired, breached and late swing; FVG boundary and mitigation; disabled momentum exception.
- Positive stop distance and reward, side-aware tick rounding, gaps beyond stop/target, max chase equality, cost-adjusted threshold, fixed gross target vs net gate.
- Opening boundary, same timestamp closure/open, delayed event, expiry without eligible fill, maintenance gap, DST, holiday and rollover; missing quote or bar; no retroactive opening fill.
- SMT OFF/CONTEXT_ONLY exact trade parity; required-mode pending/unavailable rejection; future double SMT not leaked.
- State transitions, duplicate orders, parent invalidation cascades, fill/cancel races, partial fills, restart/reconciliation, one-position rule, no fallback after fill, fresh reentry after stop-out.
- Maven/JUnit tests with simulated execution adapter; target >=80% line/branch coverage in new domain code and all critical transitions explicitly tested.
- Sequential bar/quote replay must equal batch processing under same availability and configuration; stable signal hashes; inject late messages and corrections.

### 10.2 Source fixtures

| Example | Expected qualitative fixture |
|---|---|
| 1 | Bearish FVG context; prior protected high; opening short eligibility |
| 2 | Bullish FVG/protected low; appropriate EQ coverage |
| 3 | Bearish continuation; prior swing and secondary opportunities |
| 4 | AUD/USD 15m; SMT/PSP context, target room and potential FVG limit alternative |
| 5 | AUD/USD daily/hourly; distinguish too-close protected swing from EQ-protecting swing |
| 6 | Silver daily/hourly; C3 closure → C4, non-strict EQ exception kept disabled in baseline |

Use author presentation and chart examples with independent annotation where accessible. Two independent labelers, third resolves disagreements; hide future bars and report agreement. Do not invent OHLC or exact trade prices from diagrams. Third-party transcript is a guide, not ground-truth market data.

### 10.3 Backtesting experiments

| Arm | Policy |
|---|---|
| A | Standard intra-candle CISD continuation |
| B | Positional open with preexisting swing, EQ policy off (ablation only) |
| C | Positional open strict EQ coverage |
| D | Positional open EQ_OR_FVG_ALIGNMENT |
| E | C + required available SMT |
| F | Positional FVG limit |
| G | C + CISD fallback |
| H | C + fresh protected-swing trailing |
| I | Momentum exception only after quantitative rule approved |

Evaluate on identical eligible parent opportunity cohorts including no-trade outcomes, with policy-specific fills. Separate timeframe pairs and MNQ/MGC; compare net expectancy per trade and per opportunity, trade count, drawdown, profit factor, win rate, MAE/MFE, stop distance, gap/slippage exposure, immediate expansions missed, positional stop-out followed by expansion, opening delay, entry price improvement, time to new CISD, FVG fill rate, fallback share, session/news regime and cost sensitivity.

Hypothetical illustration only: 100 standard trades with 45 wins at 2R and 55 losses at -1R yield 35R gross; 160 positional trades with 64 wins and 96 losses yield 32R gross. More trades need not mean higher expectancy or total return.

Pre-register bare/opening trigger falsification baseline and incremental filters. Use walk-forward chronological training/validation/untouched holdout, purge overlapping exposures as needed, limit pre-registered parameter sweeps (around 50), report multiple-testing adjustment or independent confirmation. Use weekly/block bootstrap for dependence and opportunity-paired comparisons.

Sample-size planning: at hypothetical 1.5R independent standard deviation, two-sided 95% mean interval half-width e requires approximately (1.96*1.5/e)^2 observations (3,458 for 0.05R, 865 for 0.10R). This is precision planning, not power or proof of an edge; dependence reduces effective sample size.

Paper-trade gate: positive lower confidence bound for untouched net expectancy, adequate dependence-adjusted sample, robustness in base and stressed cost case, acceptable drawdown and execution reconciliation. Live activation requires separate risk approval; disabled by default.

## 11. Cost model

Use actual contract metadata and effective-dated costs rather than hard-coded point values. Let q be integer quantity, t tick size, v monetary tick value, D positive initial stop distance in price units, W potential reward distance.

- Risk cash = q*(D/t)*v.
- Reward cash = q*(W/t)*v.
- Estimated round-trip cost K = spread/slippage ticks*q*v + commissions and fees across executions. Use separate estimates for profit and stop scenarios when appropriate.
- Gross reward/risk = W/D.
- Net reward/risk = (Reward cash - K_win)/(Risk cash + K_loss). Reject nonpositive reward or denominator, then compare to threshold. Use BigDecimal with explicit rounding.
- Net realized R = (gross realized P&L - all realized costs)/initial actual-fill risk. Do not double count spread already embedded in actual fill prices.
- For fixed gross target T and fixed gross loss 1R, constant cost c in R on both outcomes, breakeven win rate = (1+c)/(T+1). Not valid unchanged for variable outcomes or gaps.
- Target required for net threshold m with symmetric cost c: T >= m*(1+c)+c. Example m=2, c=0.05R → gross target at least 2.15R if objective room permits. Otherwise reject.
- Example without buffer/fees: E=20,000, S=19,960, T=20,080 gives D=40 points, W=80 points, gross 2R. If entry increases to 20,020, D=60, W=60, gross 1R. Hypothetical only, not live NQ prices.

Model low/base/stressed costs, including opening spread, latency, gap losses, partial fills, commissions, exchange fees and adverse slippage. Report fill assumptions, net R by instrument/session/stop-distance band and sensitivity to opening-latency. Never assume exact open fill or guarantee stop price. Parent risk layer determines size and margin.

## 12. Non-goals

- No standalone strategy or unconfirmed reversal entry.
- No requirement to take opening entries when ordinary confirmation is adequate.
- No assumption every protected swing is suitable for stop placement.
- No unconditional EQ exception, speculative midpoint policy or PSP implementation.
- No guarantee of immediate expansion, improved reward/risk, fill price or profitability.
- No LLM-generated live decisions, order routing, portfolio sizing or unauthorized modification of existing strategy specs.
- No changes to baseline continuation behavior unless explicit profile/entry policy activated.

## 13. Source references

Primary: official lesson and presentation linked at top. Secondary: third-party transcript (automatic, not independently verified against video audio). Chapter markers from original video metadata.

| Video time | Topic |
|---|---|
| 00:00 | Introduction |
| 00:24 | Presentation/model explanation |
| 02:38 | Example 1 |
| 03:53 | Example 2 |
| 05:51 | Example 3 |
| 07:21 | Example 4 |
| 08:59 | Example 5 |
| 10:37 | Example 6 |
| 11:55 | Outro |

| Presentation page (1-based) | Topic |
|---|---|
| 1 | Cover |
| 2 | Reversal formation |
| 3 | New protected swing |
| 4 | Expansion expectation |
| 5–6 | Entry |
| 7 | Secondary entry |
| 8 | Resources |

Related internal references: FractalModelComponent–Specification.md v0.5; ProtectedSwingComponent-Specification.md v0.1; SmtDivergenceComponent-Specification.md v0.1; TtfmWeeklyExpansionStrategy-Specification.md v0.1; existing TTFM scalping strategy.

Source-supported principles: prior Fractal Model confirmation; opening positional entry; protected swing chosen in context of EQ/FVG; sufficient target room; optional later confirmation; C3/C4 expansion; final silver example showing a non-strict EQ case. Proposed engineering choices: exact inequalities, ranking, calendar, timing, chase cap, cost thresholds, order semantics, fallback and validation.

**v0.1 acceptance:** M1 opening entry policy and causal event model; M2 protected swing selector; M3 execution/risk gates; M4 backtest comparison; M5 alternative policies after baseline validation. Deliver research-only with existing profiles unchanged and disabled by default.
