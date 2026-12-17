# TTFM 2027 Strategy – Specification

Draft v0.1 · December 10, 2026 · Java / Spring Boot / TA4J / IBKR

Source: TTrades, “The Only Trading Strategy You Need for 2027” — https://www.youtube.com/watch?v=vAuxN-hcUcc&t=35s

Dependencies: Fractal Model v0.6, Protected Swing v0.1, SMT Divergence v0.1; companion TTFM 2026 Strategy v0.1.

Status: proposed strategy profile, not a demonstrated trading edge. MUST denotes an engineering contract. PROPOSED identifies choices not established by the lesson. This draft uses the preceding video analysis and existing project files; original charts and full transcript have not been independently reverified.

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

## 3. Configuration

Proposed baseline; numerical values are research assumptions. Configuration must be immutable per run, validated at startup and hashed for audit.

```yaml
strategy:
  name: TTFM
  profile: TTFM_2027
  version: '0.1'
  instruments: [MNQ, MGC]
  base-timeframe: 1m
  bias:
    timeframe: 1D
    c2-enabled: true
    c3-enabled: true
    c4-continuation-enabled: false
    closure-policy: RECLAIM_SWEPT_BOUNDARY
    require-bias-cisd: true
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
    require-fresh-entry-cisd: true
  timeframe-selection:
    policy: SESSION_PREFERRED_WITH_UPWARD_FALLBACK
    overnight: FOUR_HOUR
    new-york: HOURLY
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
    candidate-max-age-entry-bars: 3
    min-remaining-htf-minutes: 0
    reject-consumed-objective: true
  objective:
    policy: NEAREST_CONFIRMED_UNSWEPT_SWING
    timeframe: ACTIVE_STRUCTURE
    lookback-bars: 20
    swing-left: 2
    swing-right: 2
  risk:
    r-target: 2.0
    min-room-r: 2.0
    stop-buffer-ticks: 1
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

The session-preferred policy preserves v0.6's overnight 4H/15m and NY 1H/5m preferences; the preceding analysis's always-hourly-first policy is a separate experiment. Three-bar fallback and candidate expiry, one-tick stop buffer (v0.6 uses zero), daily bias CISD and fresh entry CISD are explicit proposed restrictions. Zero minimum remaining time disables the additional time filter, not expiry. EITHER maps to v0.6 ANY. Reject unsupported modes, invalid durations, missing tick metadata, nonpositive risk parameters and attempts outside 1–2.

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

**CISD:** delegate opposing-series rule to Protected Swing v0.1; proposed first-series-open crossing on close, with versioned interleaving policy. Record context, series start/end, confirmation time and availableAt. Daily bias CISD must be available by bias close and associated with the reversal candle. Wick CISD must follow the relevant extreme in target session. Alignment CISD must close within its parent HTF interval; its run may start earlier. Fresh entry CISD is a distinct event after alignment availability. Do not silently reuse evidence between these stages; test relaxed reuse separately.

**FVG:** bullish H1 < L3, bearish L1 > H3, available only at third close. POI interaction uses the component's causal zone and sweep rules. Protected swing is the structural extreme confirmed by the opposing-series break; do not confuse it with a pivot requiring future right-hand bars.

**Objective (PROPOSED):** confirmed pivot high above entry for longs, pivot low below entry for shorts, on active structure timeframe. Strict pivot against two bars on either side; availability at second right bar close. Search last 20 completed structure bars; exclude expired or consumed levels. Consumption begins at availability and includes touch/cross thereafter, including price already at/beyond level when it becomes available. Nearest directional level wins; ties use earliest availability then stable ID. No objective means no entry. This is an adapter baseline pending a shared LiquidityObjectiveComponent contract, not a source rule.

**Room and time:** direction q=+1 long, -1 short. `risk=q*(entry-stop)>0`, `reward=q*(objective-entry)>0`, `roomR=reward/risk`. Require roomR >= max(minRoomR,rTarget) for fixed-R baseline. Remaining time = min(active HTF end, entry cutoff, session close) minus decision time. Require positive remaining time and configured minimum. Use actual calendar, not nominal candle duration.

## 5. Stage requirements

### 5.1 Daily bias

Evaluate at daily close; require C2/C3, POI and proposed associated hourly CISD. Bias applies only to next eligible trading session. Persist formation IDs, direction, EQ, reference range, availableAt and validUntil. Failed C2 tracking belongs to Fractal Model detector; no retrospective bias. Missing evidence means wait until deadline or reject, never infer a future close.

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

Require directional closed C2/C3 on selected structure timeframe at qualifying HTF FVG or correct EQ half, plus associated LTF CISD. After alignment, seek fresh protected swing at sweep or FVG context. Entry evidence must be available after wick confirmation; pre-existing alignment may be used only if still valid and explicitly associated. Fresh entry CISD must occur after both wick and alignment availability. This stricter policy may exclude source examples; ablate it.

| Selection policy | Behavior |
|---|---|
| FIXED_4H_15M | Only larger pair |
| FIXED_1H_5M | Only hourly pair |
| SESSION_PREFERRED_WITH_UPWARD_FALLBACK | Overnight larger; NY hourly, then larger if eligible |
| PREFER_1H_5M_FALLBACK_4H_15M | Hourly first regardless of session |
| PARALLEL_EVALUATION | Experimental; deterministic priority, one active order |

Proposed fallback: count completed 5m bars strictly after hourly monitoring begins; after three without eligible continuation, or upon structural rejection of hourly alignment, evaluate 4H/15m if bias/wick remain valid. Require its own alignment and a fresh 15m continuation after selection. Never descend to 1m for a signal. Latch escalation for current wick generation; reset on new generation. Session preference changes only when no active order/position and not latched. If an order is active, cancel and await acknowledgement before switching. A fill during cancellation takes precedence. Parallel mode selects earliest available eligible candidate, ties favor larger pair; no retrospective comparison. No fallback may bypass cutoff, EQ, risk or objective gates.

### 5.4 Entry and risk

Arm buy stop at confirmation candle high + offset ticks, sell stop at low - offset ticks. Structural stop beyond protected swing by buffer. Reject tighter than per-instrument minimum, do not widen artificially. Validate directional objective and room at arming and actual fill. Expiry exclusive: earliest of active HTF candle end, candidate age limit, entry cutoff, actual session close. Cancel on CISD close-back, wick breach, invalid alignment, objective consumption or EQ invalidation. Count attempts on first fill per logical entry order, never on submission or stop-out. Partial fills do not increment again. One active entry/position per instrument across profiles.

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

Do not change existing component files. A future Fractal Model v0.7 should expose independent evidence, parent IDs and C4 continuation for 2026 without changing v0.6 semantics globally.

## 9. Decisions and open items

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

D04/D07/D18 are source-fidelity gaps. D11 requires shared contract approval before production. Conditional and runner modes fail startup validation until formalized. No source claim is made for numerical defaults.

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

No exact intrachapter chart prices or slide citations are asserted. No backtests performed. Version history: v0.1 initial 2027 strategy profile; existing files unchanged.
