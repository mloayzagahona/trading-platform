# TTFM 2027 Strategy – Specification

Draft v0.7 · December 10, 2026 · Java / Spring Boot / TA4J / IBKR

Source: TTrades, “The Only Trading Strategy You Need for 2027” — https://www.youtube.com/watch?v=vAuxN-hcUcc&t=35s

Supersedes Fractal Model v0.6 and TTFM 2027 v0.1 for strategy requirements. Dependencies: Protected Swing v0.1, SMT Divergence v0.1; companion TTFM 2026 Strategy v0.1. The Fractal Model detector remains a reusable implementation module, not a separate competing strategy contract.

Status: proposed strategy profile, not a demonstrated trading edge. MUST denotes an engineering contract. PROPOSED identifies choices not established by the lesson. This consolidation uses both original Markdown specifications; original charts and full transcript have not been independently reverified.

## 1. Purpose and scope

Implement the daily-bias, daily-wick, aligned fractal continuation strategy as a profile of a shared TtfmStrategyEngine. Reuse the existing component detectors rather than create competing implementations. Initial instruments: MNQ and MGC via IBKR; base feed 1m. Silver and oil are lesson examples, not additional deployment instruments.

The strategy seeks the expansion body of the target daily candle after evidence of its opposing wick. Bias alone does not authorize entry. Support 4H/15m and 1H/5m pairs, causal escalation to the larger pair, structural stops, objective-room checks and fixed-R or experimental time-based exits. Position sizing, broker routing and portfolio allocation remain external.

## 2. Model overview

| Stage | Evidence | Output |
|---|---|---|
| Daily bias | Closed daily C2 or C3, daily POI | Direction and target session |
| Wick confirmation | 1H CISD and/or 4H C2 closure | Versioned wick hypothesis |
| Alignment | Closed 4H or 1H C2/C3 and associated LTF CISD | Eligible timeframe pair |
| Continuation | Protected swing and qualifying POI | Entry candidate |
| Risk | Unconsumed objective, stop distance, remaining time | Armed order |
| Execution | Broker/base-feed events | Fill, exit and audit |

```mermaid
flowchart TD
 A[Daily C2 or C3] --> B{Daily bias valid?}
 B -- No --> Z[Stand aside]
 B -- Yes --> C[Monitor daily wick]
 C --> D{1H CISD or 4H closure per policy}
 D -- Not yet --> C
 D -- Confirmed --> E[Select aligned timeframe pair]
 E --> F{Fresh continuation and POI?}
 F -- No --> G[Wait or causal escalation]
 G --> E
 F -- Yes --> H{Risk, time and objective gates}
 H -- Fail --> Z
 H -- Pass --> I[Arm resting stop]
 I --> J[Fill and manage exit]
```

A confirmed wick is a hypothesis, not knowledge of the final daily extreme. SMT is context only by default. A valid bias may yield no trade.

The same pattern repeats on every timeframe; the full source ladder is 1W/4H, 1D/1H, 4H/15m, 1H/5m, 30m/3m and 15m/1m. Only the two daily-model entry pairs are enabled initially. The hourly-bias scalping profile uses 1H bias, 15m swing and 1m entry; it shares rules but has separate session and exit settings.

## 3. Configuration

Proposed baseline; numerical values are research assumptions. Configuration must be immutable per run, validated at startup and hashed for audit.

```yaml
strategy:
  name: TTFM
  profile: TTFM_2027
  version: '0.7'
  instruments: [MNQ, MGC]
  base-timeframe: 1m
  bias:
    timeframe: 1D
    c2-enabled: true
    c3-enabled: true
    c4-continuation-enabled: false
    closure-policy: RECLAIM_SWEPT_BOUNDARY
    require-bias-cisd: false
    poi-lookback-bars: 20
  wick:
    confirmation-policy: EITHER
    equilibrium-policy: FRACTAL_V06
    equilibrium-filter-enabled: true
    small-wick-filter-enabled: true
    max-wick-fraction: 0.25
    max-wick-invalidations: 2
  alignment:
    c2-enabled: true
    c3-enabled: true
    require-associated-cisd: true
    max-interleaved-candles: 1
    require-fresh-entry-cisd: false
  timeframe-selection:
    policy: SESSION_PREFERRED_WITH_UPWARD_FALLBACK
    overnight: FOUR_HOUR
    new-york: HOURLY
    supported-ladder: [[1W, 4H], [1D, 1H], [4H, 15m], [1H, 5m], [30m, 3m], [15m, 1m]]
    profiles:
      HOURLY: {structure: 1H, entry: 5m}
      FOUR_HOUR: {structure: 4H, entry: 15m}
    fallback-after-closed-entry-bars: 3
    allow-lower-timeframe-fallback: false
  protected-swing:
    required: true
    context-mode: ANY
  smt:
    mode: CONTEXT_ONLY
  entry:
    mode: CONTINUATION_STOP
    offset-ticks: 2
    max-attempts-per-bias: 1
    candidate-max-age-entry-bars: 0 # disabled; research alternative: 3
    min-remaining-htf-minutes: 0
    reject-consumed-objective: true
  objective:
    policy: NEAREST_DAILY_OR_HTF_OBJECTIVE
    timeframe: ACTIVE_STRUCTURE
    lookback-bars: 20
    htf-target-lookback-bars: 3
    swing-left: 2
    swing-right: 2
  risk:
    r-target: 2.0
    min-room-r: 2.0
    stop-buffer-ticks: 0
    min-stop-ticks: {MNQ: 8, MGC: 8}
    stop-refinement: false
  exit:
    mode: FIXED_R
    runner-enabled: false
    flatten-lead-minutes: 1
  calendar:
    zone: America/New_York
    overnight-start: '18:00'
    new-york-start: '09:30'
    confirmation-cutoff: '11:00'
    entry-cutoff: '14:00'
    exclude-truncated-pattern-bars: true
  execution:
    fill-mode: RESTING_STOP
    allow-lookahead: false
    cost-case: BASE
  audit:
    persistence: POSTGRESQL
    record-rejections: true
  observability:
    micrometer-enabled: true
    structured-logging: true
```

The session-preferred policy preserves v0.6's overnight 4H/15m and NY 1H/5m preferences; the preceding analysis's always-hourly-first policy is a separate experiment. Three-bar fallback is a proposed operational default. Three-bar candidate expiry, one-tick stop buffer, daily bias CISD and distinct fresh entry CISD are research alternatives, disabled in the baseline to preserve v0.6. Zero candidate age disables the extra age limit. Zero minimum remaining time disables the additional time filter, not expiry. EITHER maps to v0.6 ANY. Reject unsupported modes, invalid durations, missing tick metadata, nonpositive risk parameters and attempts outside 1–2.

## 4. Definitions and formal rules

Use BigDecimal or exact ticks for prices, comparisons and risk. C1–C4 are consecutive eligible candles; O,H,L,C are OHLC. All pattern decisions use completed bars.

| Formation | Long | Short | Target |
|---|---|---|---|
| C2 | L2 < L1 and C2 > L1 | H2 > H1 and C2 < H1 | C3 |
| C3 | C2 < L1 and C3 > max(O2,C2) | C2 > H1 and C3 < min(O2,C2) | C4 |

Strict comparisons; equality does not reclaim a boundary. C3 requires failed C2 context. If both directions qualify, reject; if same direction C2 and C3 qualify, prefer C2 (v0.6). C4 continuation from the 2026 profile is disabled here. Full-range return is an alternative closure policy requiring both boundaries.

**Daily POI:** delegate to v0.6 §5.1: pre-existing directional daily swing or FVG overlap; restricted opposing-candle fallback only if its body precedes a confirmed directional structure break, remains unvisited and overlaps the formation. Search previous 20 completed daily bars excluding formation bars. No POI means no bias.

**EQ:** ordinary midpoint `(H+L)/2` of completed bias candle. Under FRACTAL_V06, a C2 closing against the swing uses close-to-extreme range (long: (C2+L2)/2; short: (C2+H2)/2); C2 closing with swing and C3 use full range. The special rule is inherited and not independently verified. A full-range-only alternative is a research arm. Long invalidation is a closed 1H close strictly below EQ; short strictly above. Equality allowed; wick-only breach logged.

**Running wick:** long W(t)=min lows observed since session open, short W(t)=max highs. Wick fraction long=max(0, dailyOpen-W)/biasRange; short=max(0,W-dailyOpen)/biasRange. Reject zero bias range. Freeze confirmed extreme and version at confirmation; strict subsequent breach invalidates it. No final daily range is visible intraday.

**CISD:** delegate opposing-series rule to Protected Swing v0.1; proposed first-series-open crossing on close, with versioned interleaving policy. Record context, series start/end, confirmation time and availableAt. When enabled, daily bias CISD must be available by bias close and associated with the reversal candle. Wick CISD must follow the relevant extreme in target session. Alignment CISD must close within its parent HTF interval; its run may start earlier. When enabled, fresh entry CISD is a distinct event after alignment availability. Otherwise the associated alignment CISD may serve as the continuation trigger if its context and structural stop qualify and the order remains actionable. Record explicit evidence reuse; never backdate an order.

**FVG:** bullish H1 < L3, bearish L1 > H3, available only at third close. POI interaction uses the component's causal zone and sweep rules. Protected swing is the structural extreme confirmed by the opposing-series break; do not confuse it with a pivot requiring future right-hand bars.

**Objective (PROPOSED):** confirmed pivot high above entry for longs, pivot low below entry for shorts, on active structure timeframe. Strict pivot against two bars on either side; availability at second right bar close. Search last 20 completed structure bars; exclude expired or consumed levels. Consumption begins at availability and includes touch/cross thereafter, including price already at/beyond level when it becomes available. Nearest directional level wins; ties use earliest availability then stable ID. No objective means no entry. This is an adapter baseline pending a shared LiquidityObjectiveComponent contract, not a source rule.

**Room and time:** direction q=+1 long, -1 short. `risk=q*(entry-stop)>0`, `reward=q*(objective-entry)>0`, `roomR=reward/risk`. Require roomR >= max(minRoomR,rTarget) for fixed-R baseline. Remaining time = min(active HTF end, entry cutoff, session close) minus decision time. Require positive remaining time and configured minimum. Use actual calendar, not nominal candle duration.

### Additional normative definitions

- A conventional swing low has higher lows on both sides (default strength 2/2); swing high mirrors it. A protected swing is the extreme of the leg breaking structure, not necessarily a confirmed pivot.
- CISD baseline: most recent opposing run ending at the swing extreme; doji continues the run, at most one small interleaving candle tolerated. Level is first candle open; first strict opposing close through it confirms. The quantitative definition of small remains unresolved and must be frozen before research. Run may start in previous HTF candle.
- Daily POI fallback: choose the most recent completed opposite-color candle preceding a confirmed directional structure break within 20 completed daily bars, excluding formation bars. Long break closes above previously confirmed swing high; short below swing low. Body must remain unvisited between break and formation; formation overlaps body. Record match or no-POI rejection.
- Baseline objective policy considers previous session high/low and confirmed directional HTF swings; use nearest known unconsumed level. The 20-bar strict-pivot-only policy in §4 is an alternative, not the baseline. Apply identical availability, consumption and tie-break rules to both. Previous session levels become available at session close. HTF_TARGET exit uses nearest known unswept swing in last three active HTF candles including current, using only confirmed information. Reject if no eligible target. The 20-bar search horizon for the baseline swing pool is a proposed explicit bound.

## 5. Stage requirements

### 5.1 Daily bias

Evaluate at daily close; require C2/C3 and POI. Associated hourly CISD is optional and disabled by default. Bias applies only to next eligible trading session. Persist formation IDs, direction, EQ, reference range, availableAt and validUntil. Failed C2 tracking belongs to Fractal Model detector; no retrospective bias. Missing evidence means wait until deadline or reject, never infer a future close.

### 5.2 Daily wick confirmation

Start at target session open. Monitor 1H CISD and 4H C2 closure independently. 4H confirmation must reach a 4H FVG; if none exists in its C2 range, close in correct half of that range's EQ (v0.6). Evidence must belong to current wick generation and be available by confirmation cutoff. A new extreme before confirmation clears stale evidence; after confirmation it invalidates the generation. For BOTH, both events must support the same running extreme generation.

| Policy | 1H CISD only | 4H closure only | Both | Neither |
|---|---|---|---|---|
| HOURLY_CISD | Pass | Wait | Pass | Wait |
| FOUR_HOUR_CLOSURE | Wait | Pass | Pass | Wait |
| EITHER (baseline) | Pass | Pass | Pass | Wait |
| BOTH | Wait | Wait | Pass | Wait |

Apply small-wick and EQ filters independently. EITHER does not require 4H confirmation merely because a 4H entry pair is later selected. Entry alignment is a separate gate. Confirmation at 11:00 allowed; later confirmation rejected. Cutoff never expires an already confirmed wick. A confirmed-wick breach increments invalidation count once per generation; retry only below limit and before cutoff. EQ close-through voids bias for session and requests exit if filled.

### 5.3 Aligned fractal entry and timeframe selection

Require directional closed C2/C3 on selected structure timeframe at qualifying HTF FVG or correct EQ half, plus associated LTF CISD. Require a qualifying protected swing; the associated alignment CISD may establish it under the baseline. A separate fresh protected swing at sweep or FVG context is required only in the stricter fresh-entry research mode. Entry evidence must be available after wick confirmation; pre-existing alignment may be used only if still valid and explicitly associated. If fresh entry CISD is enabled it must occur after both wick and alignment availability. Otherwise arm only once all gates are available, never at the historical CISD close if alignment was not yet available.

| Selection policy | Behavior |
|---|---|
| FIXED_4H_15M | Only larger pair |
| FIXED_1H_5M | Only hourly pair |
| SESSION_PREFERRED_WITH_UPWARD_FALLBACK | Overnight larger; NY hourly, then larger if eligible |
| PREFER_1H_5M_FALLBACK_4H_15M | Hourly first regardless of session |
| PARALLEL_EVALUATION | Experimental; deterministic priority, one active order |

Proposed fallback: count completed 5m bars strictly after hourly monitoring begins; after three without eligible continuation, or upon structural rejection of hourly alignment, evaluate 4H/15m if bias/wick remain valid. Require its own alignment and a fresh 15m continuation after selection. Never descend to 1m for a signal. Latch escalation for current wick generation; reset on new generation. Session preference changes only when no active order/position and not latched. If an order is active, cancel and await acknowledgement before switching. A fill during cancellation takes precedence. Parallel mode selects earliest available eligible candidate, ties favor larger pair; no retrospective comparison. No fallback may bypass cutoff, EQ, risk or objective gates.

### 5.4 Entry and risk

Arm buy stop at confirmation candle high + offset ticks, sell stop at low - offset ticks. Structural stop beyond protected swing by buffer. Reject tighter than per-instrument minimum, do not widen artificially. Validate directional objective and room at arming and actual fill. Expiry exclusive: earliest of active HTF candle end, enabled candidate age limit, entry cutoff, actual session close. Cancel on CISD close-back, wick breach, invalid alignment, objective consumption or EQ invalidation. Count attempts on first fill per logical entry order, never on submission or stop-out. Partial fills do not increment again. One active entry/position per instrument across profiles.

### 5.5 Exit management

| Mode | Contract | Status |
|---|---|---|
| FIXED_R | Entire position at 2R from actual fill; structural stop remains | Baseline |
| END_OF_HTF_CANDLE | Exit at active entry HTF end or earlier session flatten | Experimental |
| END_OF_DAY | Exit by calendar flatten deadline | Experimental |
| HTF_TARGET | Exit at selected known unswept objective | Experimental |
| CONDITIONAL_TIME_EXIT | At 2R decision, retain position only if additional valid objective exists | Blocked pending policy |
| PARTIAL_AND_RUNNER | Integer contract scale-out, remainder toward objective | Blocked pending policy |

Time-based modes retain protective stops; no fixed 2R limit unless mode specifies it. For conditional mode define trigger observation, stop adjustment and additional target selection before enabling; cannot retrospectively cancel an already executed target. Runner requires >=2 contracts and explicit allocation, bracket reconciliation and cost accounting. Default flatten request one minute before actual close; live execution cannot guarantee fill by close, unresolved positions block new trading. Optional structural close-back exit is a separately versioned policy.

### 5.6 Stop refinement and fill-time controls

Preserve v0.6 optional stop refinement (off): wait for closer protected swing or use swing candle body instead of wick, provided refined stop lies beyond 50% of opposing run and satisfies minimum stop and directional risk. Do not artificially widen. Recompute objective room using actual fill; a failed fill-time gate triggers recorded exit, not erased trade. HTF zone interaction means candle range overlaps zone. EQ wick-only breach is logged without invalidating bias; closed hourly breach voids bias. Existing positions retain protection until exit acknowledgement. A confirmed daily wick breach while in trade is recorded and prevents reuse of that generation; baseline retains protective stop unless another exit condition applies (explicit resolution of unspecified behavior).

## 6. State machine

Separate strategy lifecycle from asynchronous execution lifecycle. One strategy per instrument; bias and wick generations versioned. No simultaneous long/short orders.

| From | Event / guard | To / action |
|---|---|---|
| IDLE | Valid completed daily formation | BIAS_CONFIRMED |
| IDLE | No bias/conflict | STOOD_DOWN |
| BIAS_CONFIRMED | Target session opens | WICK_MONITORING |
| WICK_MONITORING | Policy and filters pass | WICK_CONFIRMED |
| WICK_MONITORING | Confirmation deadline passes | STOOD_DOWN |
| WICK_CONFIRMED | Select profile | PROFILE_MONITORING |
| PROFILE_MONITORING | Fallback guard passes | PROFILE_MONITORING; latch larger pair |
| PROFILE_MONITORING | Fresh continuation | CONTINUATION_CONFIRMED |
| CONTINUATION_CONFIRMED | All entry gates pass | ENTRY_ARMED; submit idempotent order |
| CONTINUATION_CONFIRMED | Candidate fails/expired; time remains | PROFILE_MONITORING |
| ENTRY_ARMED | First fill | IN_TRADE; count attempt once |
| ENTRY_ARMED | Cancellation requested | CANCEL_PENDING |
| CANCEL_PENDING | Fill arrives | IN_TRADE; protect filled quantity, cancel remainder |
| CANCEL_PENDING | Cancel confirmed, flat | Reevaluate guards; PROFILE_MONITORING, WICK_MONITORING or STOOD_DOWN |
| WICK_CONFIRMED / PROFILE_MONITORING / CONTINUATION_CONFIRMED | Wick breached; retry permitted | WICK_MONITORING |
| Same pre-entry states | Wick breached; retry forbidden | STOOD_DOWN |
| Any unfilled state | EQ invalidation / entry deadline | STOOD_DOWN or CANCEL_PENDING if order exists |
| IN_TRADE | Exit condition | EXIT_PENDING; retain protection |
| IN_TRADE / EXIT_PENDING | Flat confirmed after stop, retry permitted | WICK_MONITORING |
| IN_TRADE / EXIT_PENDING | Flat confirmed otherwise | DONE |
| DONE / STOOD_DOWN / IDLE | Next daily close, reconciled flat | IDLE; evaluate new bias |

Execution states: NONE, SUBMIT_PENDING, WORKING, PARTIALLY_FILLED, CANCEL_PENDING, FILLED, EXIT_PENDING, CLOSED, RECONCILIATION_REQUIRED. Reject/timeout requires broker reconciliation before rearming. First partial fill establishes IN_TRADE and protective quantity; subsequent fills update protection and weighted entry. If actual risk/room fails, record fill and request exit, never delete it. No reset while order/position unresolved. Confirmation cutoff only applies before wick confirmation or when retrying it; entry cutoff cancels unfilled orders, not existing positions. Retry requires remaining attempts, valid bias, fresh wick and time before confirmation/entry deadlines. No increment on stop-out.

## 7. Implementation outline (TA4J)

```mermaid
flowchart TD
 P[2026 and 2027 profile configurations] --> S[TtfmStrategyEngine]
 S --> F[FractalModelEngine]
 S --> W[DailyWickConfirmationService]
 S --> PS[ProtectedSwingEngine]
 S --> SMT[SmtDivergenceEngine]
 S --> O[LiquidityObjectiveTracker]
 S --> T[TimeframeSelectionPolicy]
 S --> R[Risk and Exit Evaluators]
 R --> E[Execution Engine / IBKR or replay]
 S --> A[PostgreSQL SignalAuditStore]
 E --> A
```

| Java contract | Responsibility |
|---|---|
| TtfmStrategyProfile | Validated immutable configuration |
| DailyBiasEvaluator | Delegate daily formation and POI |
| DailyWickConfirmationService | Evidence generation, EQ, running extremes |
| TimeframeAlignmentEvaluator | HTF/LTF parent association |
| TimeframeSelectionPolicy | Causal selection and escalation |
| ContinuationEntryEvaluator | Protected swing and entry gates |
| LiquidityObjectiveTracker | Availability, consumption and expiry |
| RemainingCandleTimeRule | Calendar-aware expiry |
| TradeExitPolicy | Fixed and experimental exits |
| SignalAuditStore | Persistent decisions and replay lineage |

```java
public enum WickConfirmationPolicy {
    HOURLY_CISD, FOUR_HOUR_CLOSURE, EITHER, BOTH
}
public record WickConfirmation(
    String biasId, String wickId, Direction direction,
    BigDecimal extreme, Instant extremeAt,
    List<String> evidenceIds, Instant availableAt) {}
public record TtfmSetup(
    String setupId, String instrument, Direction direction,
    String biasId, String wickId, String alignmentId,
    String profileId, String protectedSwingId, String objectiveId,
    BigDecimal objectivePrice, BigDecimal plannedEntry,
    BigDecimal structuralStop, Instant availableAt,
    Instant validUntil, String configHash) {}
public interface SignalAuditStore {
    void append(StrategyDecision decision);
    List<StrategyDecision> findBySetupId(String setupId);
}
```

Use TA4J BarSeries for 1m, 5m, 15m, 1H, 4H, 1D; pure rules receive closed-bar end index and availability time. DecimalNum or exact tick adapter; no double conversion in trade arithmetic. Deterministic IDs derive from instrument, session, evidence and config version. Persist state, processed event IDs and order linkage; replay must reproduce decisions. At equal timestamps process known execution events and completed-bar invalidations before new arming; never erase an intrabar fill because of later close evidence. Missing/out-of-order bars block decisions until repaired/replayed. SMT unavailable is distinct from NONE.

**Calendar:** America/New_York, normal CME session 18:00–17:00 next day; Mon–Thu maintenance 17:00–18:00; weekend closure. Normal 4H intervals 18–22, 22–02, 02–06, 06–10, 10–14, 14–17 (truncated). Exclude truncated bars from pattern detection, not risk monitoring; do not join nonconsecutive bars. Overnight [18:00,09:30), NY [09:30,14:00), intersect with actual instrument schedule. Historical holidays, early closes and DST must be verified. No synthetic closure bars. Clamp cutoffs and flatten to actual session boundaries.

**Fill model:** resting stop first eligible base bar starts at/after arming and before exclusive expiry. Trigger is first bar touching stop order; buy fill max(open,entryStop), sell min(open,entryStop), plus adverse modeled slippage. Separate delayed next-bar-open experiment is not a resting stop. Protective stop gap fills at worse of stop/open; stop-first when both stop and target touched with unknown ordering. Entry bar ambiguous stop is charged if touched; target credited only when post-entry ordering established. Time exit uses next executable price at/after decision, not hindsight close. Use actual contract prices for fills; continuous adjusted signals require explicit roll mapping. No fabricated fills.

**Audit:** PostgreSQL append-only decision events with event/availability timestamps, previous/next state, evidence IDs, config hash, gate results, rejection reason, planned/actual risk, order/fill IDs. Idempotent unique event key. SLF4J structured logs; Micrometer counters for bias, wick, gate outcomes, fallback, rejection, fill and invalidation; timers for bias-to-entry and processing; distribution summary realized R. Bounded tags only (instrument/profile/gate/outcome/reason); IDs remain in audit/logs.

### Additional execution and signal contracts

TradeSignal includes direction, planned entry, stop, target, exit mode, model name, configuration ID, validUntil, cancellation conditions and optional maxChaseTicks. Expose CandleTwoClosureRule, CandleThreeClosureRule, FairValueGapIndicator, SwingPointIndicator, EquilibriumIndicator, ChangeInStateOfDeliveryRule and ContinuationTriggerRule as reusable deterministic rules. No duplicate CISD detector.

At entry cutoff, simulated new fills are prohibited; real fills racing cancellation must be reconciled and protected. Cancel unfilled remainder after invalidation; if a fill arrives after an invalidation or deadline, record it and request exit at next executable price. A broker rejection or unknown acknowledgement cannot be treated as flat without reconciliation. Retry only after stop-out and fresh confirmation, maximum two attempts. Calendar expiry of a candidate or session does not reset unresolved broker state. Normal daily boundary 18:00 ET; compare 00:00 ET as a separately defined research aggregation (never bridge exchange closure with synthetic bars).

## 8. Relationship to existing components

| Responsibility | Owner | Compatibility |
|---|---|---|
| C2/C3, EQ, daily POI, wick evidence | Fractal Model v0.6 | Existing; adapter for policy enum and generation IDs |
| CISD, sweep/FVG, protected swing | Protected Swing v0.1 | Existing; parent association extension |
| Cross-market divergence | SMT v0.1 | Context only; causal availability |
| Objective lifecycle | Proposed shared component | Adapter baseline §4; contract pending |
| Exit management | Proposed shared exit component | Fixed-R baseline; experimental policies |
| Profile selection, orchestration | Shared TTFM engine | New strategy layer |
| Broker lifecycle | Existing IBKR layer | Reconciliation contract required |

| Feature | 2026 profile | 2027 profile |
|---|---|---|
| Expansion | C2/C3 and C4 continuation | C2/C3; C4 continuation disabled |
| Wick gate | Aligned 4H and 15m CISD | 1H CISD and/or 4H closure |
| Entry pairs | Fixed 4H/15m | 4H/15m or 1H/5m |
| EQ/time/range | Inherited research policies | Explicit gates |
| Fallback | Not formalized | Causal upward escalation |
| Exit | Fixed-R baseline | Fixed-R plus time-based research |

Preserve existing component files. The reusable Fractal Model implementation should expose independent evidence, parent IDs and C4 continuation for 2026 without changing the 2027 baseline. This document owns its 2027 strategy-facing contract.

## 9. Decisions and open items

| ID | Decision | Initial policy / validation |
|---|---|---|
| D01 | C2 reclaim | Swept boundary; compare full range |
| D02 | Daily bias CISD | Disabled baseline; compare required |
| D03 | Daily POI | v0.6 restricted fallback; count no-POI days |
| D04 | EQ reference | v0.6 special C2 rule; verify source guide |
| D05 | Wick policy | EITHER; compare single methods and BOTH |
| D06 | Wick fraction | 25% running extreme; compare disabled/15–35% |
| D07 | 4H wick context | v0.6 C2 FVG/EQ; verify charts |
| D08 | Alignment CISD reuse | Associated event baseline; compare fresh entry |
| D09 | Selection | Session preferred; compare fixed and hourly-first |
| D10 | Fallback | Three closed 5m bars; proposed timeout, validate |
| D11 | Objective | Nearest confirmed pivot, 20 bars, 2/2; freeze before testing |
| D12 | Time filter | Disabled extra minimum; test 15/30 minutes |
| D13 | Risk | 8 tick minimum, 0 tick buffer, 2 tick offset, 2R |
| D14 | Expiry | HTF/session/cutoff minimum; optional three entry bars |
| D15 | Retry | One attempt; compare two, max two wick invalidations |
| D16 | Exit | Fixed-R; conditional/runner blocked until executable |
| D17 | Calendar | Verify actual historical schedules and fees |
| D18 | Source fidelity | Original silver/oil fixtures not yet verified |
| D19 | Execution | Resting stop baseline; delayed fill separate |
| D20 | SMT | Context only; mandatory filter research arm |

D04/D07/D18 are source-fidelity gaps. D11 requires shared contract approval before production. Conditional and runner modes fail startup validation until formalized. No source claim is made for numerical defaults.

### Consolidation decision register

| Conflict | Binding v0.7 resolution |
|---|---|
| Strategy ownership | One strategy contract; reusable detectors remain separate Java modules |
| ANY versus EITHER | Alias; default EITHER; single-method and BOTH alternatives |
| Bias and fresh entry CISD | Optional restrictions, off by default; associated LTF CISD still required |
| Stop buffer | Zero baseline, one tick research |
| Fallback | Three completed 5m bars proposed; latch upward; no hindsight |
| Candidate expiry | HTF/cutoff/session baseline; extra three-bar expiry optional |
| Objective universe | Previous session and HTF swings baseline; pivot-only alternative; three-candle HTF exit separate |
| Session close | Request flatten one minute before actual close; no guarantee of live fill |
| State ownership | Asynchronous lifecycle supersedes synchronous v0.6 transitions; broker truth prevails |
| Source attribution | Inherited slide mapping and chapter metadata unverified in this merge |

Retain source v0.6 validation sweeps: offset 0–4 ticks, wick fraction 15–35%, minimum room 1–3R, cutoff hours, one versus two attempts, opposing-candle fallback on/off, alternative day boundary, stop minimum per instrument and alternative session windows. All count against the same trial budget.

## 10. Test and validation plan

Unit tests: mirrored C2/C3, equality, outside-bar conflict, daily POI fallback, EQ special case, zero range, running wick, all four confirmation policies, evidence generation reset, parent boundaries, fresh CISD, fallback timeout/latch, missing bars, objective availability/consumption, directional room, stop minimum, expiry, gap fill, stop-first, partial fill/cancel race, attempt counting, stop retry, daily reset and restart. Include DST, holiday/early close, truncated bars and roll mapping. Compare incremental replay with batch decisions; perturb future bars and assert earlier decisions unchanged. Target >=90% coverage of deterministic core.

Golden fixtures: silver and oil examples, hand-label timestamped gate sequence, direction, prices and evidence IDs using only available data. Repeat blind after 14 days for solo development. Original chart data not yet retrieved; fixtures pending, not fabricated.

| Experiment | Configuration |
|---|---|
| A | Frozen TTFM 2026 baseline |
| B | 2027 hourly CISD only |
| C | 2027 4H closure only |
| D | 2027 EITHER |
| E | 2027 BOTH |
| F | EQ on/off, otherwise D |
| G | Fixed 4H/15m |
| H | Fixed 1H/5m |
| I | Session-preferred upward fallback vs hourly-first |
| J | Fixed 2R |
| K | HTF end vs day-end exits |
| L | Conditional exit, only after policy frozen |
| M | Remaining time filter |
| N | Objective room filter |
| O | Fresh CISD vs reuse; bias CISD on/off |
| P | SMT context-only vs OFF vs mandatory |

Use executable benchmark for every arm; freeze other gates and common cost assumptions. For room-filter-off arm retain directional stop and fixed target, explicitly allow target beyond objective. Context-only SMT must not change trades versus OFF. Pre-register <=50 complete parameter configurations per instrument including joint combinations; record every trial, account for multiple testing. Chronological walk-forward and untouched holdout. No pooling MNQ/MGC for precision.

Report net expectancy, drawdown, profit factor, win rate, effective sample size, confidence intervals, no-trade/no-POI days, wick confirmation and subsequent breach rates, profile selection, fallback frequency and incremental trades, time/room at entry, MFE/MAE, stop bands and costs. False wick confirmation means subsequent strict breach before session end, measured retrospectively for evaluation only.

Paper gate: pre-register meaningful edge per instrument; positive lower 95% confidence bound for net expectancy on untouched data, sufficient precision, robustness in base plus another cost case. Approximate half-width e=1.96*sigma/sqrt(n_eff); at sigma=1.46R, 500 effective trades give 0.128R, 1000 give 0.090R. Not a power calculation. Use dependence-aware block bootstrap and actual variance. Insufficient history means inconclusive, not relaxed gate.

| Milestone | Exit criteria |
|---|---|
| M1 Shared contracts | Component adapters, causal evidence and objective policy approved |
| M2 Bias/wick | All confirmation policies and invalidation tests pass |
| M3 Alignment/selection | Both pairs and fallback replay deterministic |
| M4 Entry/exit | Risk, expiry and execution race tests pass |
| M5 Audit | PostgreSQL replay and Micrometer verified |
| M6 Research | Frozen walk-forward and holdout completed |
| M7 Paper | Quantitative gate and broker reconciliation pass |

### Mandatory research safeguards retained from v0.6

Before the daily-bias implementation epic, falsify the bare continuation trigger alone on years of 1m data per instrument/session; report frequency and net expectancy for each cost case. Add rule groups incrementally. Begin with one-factor-at-a-time trials and reserve budget for preregistered interactions; no uncounted Cartesian grid. Record failed trials and raw/adjusted significance or independent confirmation period. Freeze defaults and holdout dates before first backtest. Solo labels use randomly selected hours, hidden future bars and prior labels, randomized relabel order after at least 14 days; report intra-annotator agreement and adjudication, not independent agreement. Independent reviewers when available. Illustrative sample figures 3,270 for 0.05R and 830 for 0.10R are not fixed gates; compute precision using actual variance and effective sample size. Compare scalping profile on same data as well as 2026. Count conflict days, fallback POI matches, and no-POI days. Selected lesson trades establish no expectancy.

## 11. Cost model

Reuse corrected v0.6 tick units. `c=((s+l)*v+2*f)/(d*v)` where s round-trip spread ticks, l additional slippage ticks, v USD/tick/contract, f USD per side, d initial stop ticks. MNQ 0.25 points/tick, $0.50/tick ($2/point); MGC $0.10/oz/tick, 10 oz/contract, $1/tick.

| Case | Spread ticks | Extra slippage ticks | Fee/side |
|---|---:|---:|---:|
| Low | 1 | 0 | $0.25 |
| Base | 1 | 0 | $0.40 |
| High | 1 | 1 | $0.60 |

Base round-trip $1.30 MNQ, $1.80 MGC. Assumptions, not verified IBKR fees. Avoid double-counting spread/slippage embedded in fills. Binary fixed target T breakeven p=(1+c)/(T+1); actual time/runner exits require realized net P&L rather than binary formula.

| Stop ticks | MNQ cost R | MNQ breakeven 2R | MGC cost R | MGC breakeven 2R |
|---:|---:|---:|---:|---:|
| 8 | 0.32500 | 44.17% | 0.22500 | 40.83% |
| 16 | 0.16250 | 38.75% | 0.11250 | 37.08% |
| 32 | 0.08125 | 36.04% | 0.05625 | 35.21% |
| 64 | 0.04063 | 34.69% | 0.02813 | 34.27% |
| 128 | 0.02031 | 34.01% | 0.01406 | 33.80% |

Example long MNQ entry 21500, stop 21490, objective 21525: 40 ticks, $20 initial risk per contract, 2.5R gross room, 2R target 21520. Base cost 0.065R; no claim of expected return. Compare profiles by net expectancy and stop bands. Normalize by actual initial risk, never later tightened stop. Account for each partial execution's actual fees.

High cost case includes additional adverse stop-exit slippage; record realized costs and avoid double counting. No-cost 2R breakeven is 33.3%. Falsify edge by stop-distance bands rather than a single average; report named cost case and net R for every expectancy result.

## 12. Non-goals

- No independent duplicate TTFM engine, no silent modifications of existing specifications.
- No mandatory SMT or LLM in signal path, no discretionary retrospective timeframe selection.
- No future daily extremes, unconfirmed pivots or hindsight target selection.
- No unsupported positional/reversal entry, runner or conditional exit activation.
- No claim that research defaults are prescribed by TTrades or profitable.
- No expansion of instrument scope based solely on lesson examples.

## 13. Source references

- Exact video: https://www.youtube.com/watch?v=vAuxN-hcUcc&t=35s
- Official lesson referenced in preceding analysis: https://ttrades.com/the-only-trading-strategy-you-need-for-2027/
- Education library: https://ttrades.com/trading-education-center/
- Project files inspected: FractalModelComponent-SpecificationV6.md; Ttfm2026Strategy-Specification.md. ProtectedSwingComponent-Specification.md and SmtDivergenceComponent-Specification.md are referenced dependency contracts.

Chapter navigation reported in preceding analysis (not freshly reverified):

| Chapter | Timestamp |
|---|---|
| Introduction | 00:00 |
| PDF explanation | 00:20 |
| Example 1 | 07:16 |
| Example 2 | 12:53 |
| Outro | 18:36 |

| Concept | Basis |
|---|---|
| Daily C2/C3, wick confirmation, paired timeframes | Preceding lesson analysis; v0.6 |
| EQ and small wick | v0.6 and preceding analysis; special EQ rule unverified |
| Move up from 5m to 15m | Preceding lesson analysis; exact trigger proposed |
| 2R and holding toward day end | Preceding lesson analysis; exit mechanics proposed |
| Time/range awareness | Preceding lesson analysis; numerical gates proposed |
| Causal objective, state machine, audit, cost and validation | Engineering design and existing project contracts |

No exact intrachapter chart prices are asserted. Slide mapping below is inherited, not independently verified. No backtests performed. Both original files remain unchanged.


### Inherited v0.6 slide mapping and revision history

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
- v0.1 (10 December 2026, parallel TTFM 2027 draft): strategy orchestration, evidence generations, fallback, execution lifecycle, audit and milestones.
- v0.7 (10 December 2026): consolidated strategy contract; resolves defaults as §9, retains both original specifications.

### Historical source preservation (non-normative)

The following original tables are retained verbatim for traceability. Where they differ, the binding v0.7 sections above prevail.

#### Fractal Model v0.6 — original tables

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

| Stop distance | Cost in R (MNQ; MGC) | Breakeven win rate (MNQ; MGC) |
|---|---|---|
| 8 ticks | 0.325; 0.225 | 44.2%; 40.8% |
| 16 ticks | 0.163; 0.113 | 38.8%; 37.1% |
| 32 ticks | 0.081; 0.056 | 36.0%; 35.2% |
| 64 ticks | 0.041; 0.028 | 34.7%; 34.3% |
| 128 ticks | 0.020; 0.014 | 34.0%; 33.8% |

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

#### TTFM 2027 v0.1 — original tables

| Stage | Evidence | Output |
|---|---|---|
| Daily bias | Closed daily C2 or C3, daily POI | Direction and target session |
| Wick confirmation | 1H CISD and/or 4H C2 closure | Versioned wick hypothesis |
| Alignment | Closed 4H or 1H C2/C3 and associated LTF CISD | Eligible timeframe pair |
| Continuation | Protected swing and qualifying POI | Entry candidate |
| Risk | Unconsumed objective, stop distance, remaining time | Armed order |
| Execution | Broker/base-feed events | Fill, exit and audit |

| Formation | Long | Short | Target |
|---|---|---|---|
| C2 | L2 < L1 and C2 > L1 | H2 > H1 and C2 < H1 | C3 |
| C3 | C2 < L1 and C3 > max(O2,C2) | C2 > H1 and C3 < min(O2,C2) | C4 |

| Policy | 1H CISD only | 4H closure only | Both | Neither |
|---|---|---|---|---|
| HOURLY_CISD | Pass | Wait | Pass | Wait |
| FOUR_HOUR_CLOSURE | Wait | Pass | Pass | Wait |
| EITHER (baseline) | Pass | Pass | Pass | Wait |
| BOTH | Wait | Wait | Pass | Wait |

| Selection policy | Behavior |
|---|---|
| FIXED_4H_15M | Only larger pair |
| FIXED_1H_5M | Only hourly pair |
| SESSION_PREFERRED_WITH_UPWARD_FALLBACK | Overnight larger; NY hourly, then larger if eligible |
| PREFER_1H_5M_FALLBACK_4H_15M | Hourly first regardless of session |
| PARALLEL_EVALUATION | Experimental; deterministic priority, one active order |

| Mode | Contract | Status |
|---|---|---|
| FIXED_R | Entire position at 2R from actual fill; structural stop remains | Baseline |
| END_OF_HTF_CANDLE | Exit at active entry HTF end or earlier session flatten | Experimental |
| END_OF_DAY | Exit by calendar flatten deadline | Experimental |
| HTF_TARGET | Exit at selected known unswept objective | Experimental |
| CONDITIONAL_TIME_EXIT | At 2R decision, retain position only if additional valid objective exists | Blocked pending policy |
| PARTIAL_AND_RUNNER | Integer contract scale-out, remainder toward objective | Blocked pending policy |

| From | Event / guard | To / action |
|---|---|---|
| IDLE | Valid completed daily formation | BIAS_CONFIRMED |
| IDLE | No bias/conflict | STOOD_DOWN |
| BIAS_CONFIRMED | Target session opens | WICK_MONITORING |
| WICK_MONITORING | Policy and filters pass | WICK_CONFIRMED |
| WICK_MONITORING | Confirmation deadline passes | STOOD_DOWN |
| WICK_CONFIRMED | Select profile | PROFILE_MONITORING |
| PROFILE_MONITORING | Fallback guard passes | PROFILE_MONITORING; latch larger pair |
| PROFILE_MONITORING | Fresh continuation | CONTINUATION_CONFIRMED |
| CONTINUATION_CONFIRMED | All entry gates pass | ENTRY_ARMED; submit idempotent order |
| CONTINUATION_CONFIRMED | Candidate fails/expired; time remains | PROFILE_MONITORING |
| ENTRY_ARMED | First fill | IN_TRADE; count attempt once |
| ENTRY_ARMED | Cancellation requested | CANCEL_PENDING |
| CANCEL_PENDING | Fill arrives | IN_TRADE; protect filled quantity, cancel remainder |
| CANCEL_PENDING | Cancel confirmed, flat | Reevaluate guards; PROFILE_MONITORING, WICK_MONITORING or STOOD_DOWN |
| WICK_CONFIRMED / PROFILE_MONITORING / CONTINUATION_CONFIRMED | Wick breached; retry permitted | WICK_MONITORING |
| Same pre-entry states | Wick breached; retry forbidden | STOOD_DOWN |
| Any unfilled state | EQ invalidation / entry deadline | STOOD_DOWN or CANCEL_PENDING if order exists |
| IN_TRADE | Exit condition | EXIT_PENDING; retain protection |
| IN_TRADE / EXIT_PENDING | Flat confirmed after stop, retry permitted | WICK_MONITORING |
| IN_TRADE / EXIT_PENDING | Flat confirmed otherwise | DONE |
| DONE / STOOD_DOWN / IDLE | Next daily close, reconciled flat | IDLE; evaluate new bias |

| Java contract | Responsibility |
|---|---|
| TtfmStrategyProfile | Validated immutable configuration |
| DailyBiasEvaluator | Delegate daily formation and POI |
| DailyWickConfirmationService | Evidence generation, EQ, running extremes |
| TimeframeAlignmentEvaluator | HTF/LTF parent association |
| TimeframeSelectionPolicy | Causal selection and escalation |
| ContinuationEntryEvaluator | Protected swing and entry gates |
| LiquidityObjectiveTracker | Availability, consumption and expiry |
| RemainingCandleTimeRule | Calendar-aware expiry |
| TradeExitPolicy | Fixed and experimental exits |
| SignalAuditStore | Persistent decisions and replay lineage |

| Responsibility | Owner | Compatibility |
|---|---|---|
| C2/C3, EQ, daily POI, wick evidence | Fractal Model v0.6 | Existing; adapter for policy enum and generation IDs |
| CISD, sweep/FVG, protected swing | Protected Swing v0.1 | Existing; parent association extension |
| Cross-market divergence | SMT v0.1 | Context only; causal availability |
| Objective lifecycle | Proposed shared component | Adapter baseline §4; contract pending |
| Exit management | Proposed shared exit component | Fixed-R baseline; experimental policies |
| Profile selection, orchestration | Shared TTFM engine | New strategy layer |
| Broker lifecycle | Existing IBKR layer | Reconciliation contract required |

| Feature | 2026 profile | 2027 profile |
|---|---|---|
| Expansion | C2/C3 and C4 continuation | C2/C3; C4 continuation disabled |
| Wick gate | Aligned 4H and 15m CISD | 1H CISD and/or 4H closure |
| Entry pairs | Fixed 4H/15m | 4H/15m or 1H/5m |
| EQ/time/range | Inherited research policies | Explicit gates |
| Fallback | Not formalized | Causal upward escalation |
| Exit | Fixed-R baseline | Fixed-R plus time-based research |

| ID | Decision | Initial policy / validation |
|---|---|---|
| D01 | C2 reclaim | Swept boundary; compare full range |
| D02 | Daily bias CISD | Required proposed restriction; ablate |
| D03 | Daily POI | v0.6 restricted fallback; count no-POI days |
| D04 | EQ reference | v0.6 special C2 rule; verify source guide |
| D05 | Wick policy | EITHER; compare single methods and BOTH |
| D06 | Wick fraction | 25% running extreme; compare disabled/15–35% |
| D07 | 4H wick context | v0.6 C2 FVG/EQ; verify charts |
| D08 | Alignment CISD reuse | Fresh entry event; compare reuse |
| D09 | Selection | Session preferred; compare fixed and hourly-first |
| D10 | Fallback | Three closed 5m bars; proposed timeout, validate |
| D11 | Objective | Nearest confirmed pivot, 20 bars, 2/2; freeze before testing |
| D12 | Time filter | Disabled extra minimum; test 15/30 minutes |
| D13 | Risk | 8 tick minimum, 1 tick buffer, 2 tick offset, 2R |
| D14 | Expiry | Three entry bars and HTF/session/cutoff minimum |
| D15 | Retry | One attempt; compare two, max two wick invalidations |
| D16 | Exit | Fixed-R; conditional/runner blocked until executable |
| D17 | Calendar | Verify actual historical schedules and fees |
| D18 | Source fidelity | Original silver/oil fixtures not yet verified |
| D19 | Execution | Resting stop baseline; delayed fill separate |
| D20 | SMT | Context only; mandatory filter research arm |

| Experiment | Configuration |
|---|---|
| A | Frozen TTFM 2026 baseline |
| B | 2027 hourly CISD only |
| C | 2027 4H closure only |
| D | 2027 EITHER |
| E | 2027 BOTH |
| F | EQ on/off, otherwise D |
| G | Fixed 4H/15m |
| H | Fixed 1H/5m |
| I | Session-preferred upward fallback vs hourly-first |
| J | Fixed 2R |
| K | HTF end vs day-end exits |
| L | Conditional exit, only after policy frozen |
| M | Remaining time filter |
| N | Objective room filter |
| O | Fresh CISD vs reuse; bias CISD on/off |
| P | SMT context-only vs OFF vs mandatory |

| Milestone | Exit criteria |
|---|---|
| M1 Shared contracts | Component adapters, causal evidence and objective policy approved |
| M2 Bias/wick | All confirmation policies and invalidation tests pass |
| M3 Alignment/selection | Both pairs and fallback replay deterministic |
| M4 Entry/exit | Risk, expiry and execution race tests pass |
| M5 Audit | PostgreSQL replay and Micrometer verified |
| M6 Research | Frozen walk-forward and holdout completed |
| M7 Paper | Quantitative gate and broker reconciliation pass |

| Case | Spread ticks | Extra slippage ticks | Fee/side |
|---|---:|---:|---:|
| Low | 1 | 0 | $0.25 |
| Base | 1 | 0 | $0.40 |
| High | 1 | 1 | $0.60 |

| Stop ticks | MNQ cost R | MNQ breakeven 2R | MGC cost R | MGC breakeven 2R |
|---:|---:|---:|---:|---:|
| 8 | 0.32500 | 44.17% | 0.22500 | 40.83% |
| 16 | 0.16250 | 38.75% | 0.11250 | 37.08% |
| 32 | 0.08125 | 36.04% | 0.05625 | 35.21% |
| 64 | 0.04063 | 34.69% | 0.02813 | 34.27% |
| 128 | 0.02031 | 34.01% | 0.01406 | 33.80% |

| Chapter | Timestamp |
|---|---|
| Introduction | 00:00 |
| PDF explanation | 00:20 |
| Example 1 | 07:16 |
| Example 2 | 12:53 |
| Outro | 18:36 |

| Concept | Basis |
|---|---|
| Daily C2/C3, wick confirmation, paired timeframes | Preceding lesson analysis; v0.6 |
| EQ and small wick | v0.6 and preceding analysis; special EQ rule unverified |
| Move up from 5m to 15m | Preceding lesson analysis; exact trigger proposed |
| 2R and holding toward day end | Preceding lesson analysis; exit mechanics proposed |
| Time/range awareness | Preceding lesson analysis; numerical gates proposed |
| Causal objective, state machine, audit, cost and validation | Engineering design and existing project contracts |

### Source file integrity

- `FractalModelComponent-SpecificationV6(1).md` SHA-256 `3034106d0ec567308347bfce3e2a3695555f97f0d5fc3d378bd87ea0ea72d85e`
- `Ttfm2027Strategy-Specification.md` SHA-256 `1bd795065709f4fe0b139adc0fa40fa0647a79e3d59ea023e5825d8a3603783a`
