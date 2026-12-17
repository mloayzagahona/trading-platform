# TTFM Scalping Strategy – Specification

Draft v0.3 · December 10, 2026 · Java / Spring Boot / TA4J / IBKR

Source: TTrades, “TTrades Scalping Model – Simple Day Trading Strategy” — https://www.youtube.com/watch?v=eywpZT3z6GQ

Status: proposed research profile; not approved for live trading. Companion to TTFM 2027 v0.7 and TTFM 2026 v0.1; does not supersede either. Dependencies: Protected Swing v0.1, SMT Divergence v0.1. MUST denotes a normative engineering requirement; PROPOSED denotes an operational interpretation or research default, not a verified source rule. Based on the preceding comprehensive video analysis and inspected project specifications. Original footage and accompanying PDF were not inspected; source fidelity remains a validation task.

**Consolidation precedence:** This v0.3 supersedes the two scalping drafts for proposed implementation only; other strategy/component specifications remain unchanged. Sections 1–13, including the resolution register below, are normative; the appended verbatim external v0.2 is historical evidence, not an alternative active configuration. Where a resolution explicitly overrides an inherited paragraph it controls. Source labels: STATED (reported transcript/deck), SECONDARY (reported author guides), WORKING (unverified interpretation), DESIGN (engineering choice). These labels describe the external agent's evidence claims, not fresh verification.

## 1. Purpose and scope

Implement hourly expansion trading as `TTFM_SCALPING` in the shared `TtfmStrategyEngine`. Daily context, closed 1H bias, aligned 15m swing and 1m continuation are distinct responsibilities. Initial instruments MNQ and MGC, base feed 1m, IBKR execution. Gold and YM lesson examples do not expand deployment scope.

Support independent and hierarchical operation with TTFM 2027, deterministic historical replay, protected structural stops, causal liquidity objectives, fixed-R baseline and experimental alternative entries/exits. No separate duplicate detector or bot. Portfolio sizing and broker routing remain external, but the strategy must honor their permission and reconciliation contracts.

## 2. Model overview

| Stage | Evidence | Output |
|---|---|---|
| Daily context | Available daily bias/structure | Context or directional permission |
| Hourly bias | Completed 1H C2/C3 | Direction and target hour |
| Swing alignment | 15m C2 and associated 1m CISD | Confirmed opposing wick hypothesis |
| Continuation | Fresh 1m protected swing at sweep/FVG | Entry candidate |
| Risk | Unconsumed hourly objective, structural stop, time | Armed order |
| Execution | Actual fills and broker state | Protected position and exit |

```mermaid
flowchart TD
 A[Daily context] --> B[Closed hourly C2 or C3]
 B --> C{Context policy permits?}
 C -- No --> Z[Wait or expire]
 C -- Yes --> D[Monitor target hour and 15m swing]
 D --> E{Aligned C2 and associated CISD?}
 E -- No --> D
 E -- Yes --> F[Fresh 1m protected swing]
 F --> G{Risk objective time permission pass?}
 G -- No --> Z
 G -- Yes --> H[Arm continuation stop]
 H --> I[Fill and protect]
 I --> J[Exit and reconcile]
```

Conceptual bullish sequence (bearish mirror): hourly open → opposing decline → 15m sweep/reclaim → 1m delivery change → fresh pullback and protected low → continuation → objective. Confirmed wick is a hypothesis, not knowledge of final hourly low/high. Valid bias may yield no trade.

| Profile | Bias | Structure | Entry | Expansion |
|---|---|---|---|---|
| TTFM_2026 | 1D | 4H | 15m | Daily |
| TTFM_2027 | 1D | 4H or 1H | 15m or 5m | Daily |
| TTFM_SCALPING | 1H | 15m | 1m | Hourly |

## 3. Configuration

All defaults below are PROPOSED unless inherited explicitly. Immutable validated configuration and hash per run; reject unsupported modes rather than silently substituting behavior.

```yaml
strategy:
  name: TTFM
  profile: TTFM_SCALPING
  version: '0.3'
  instruments: [MNQ, MGC]
  timeframes: {base: 1m, context: 1D, bias: 1H, structure: 15m, entry: 1m}
  integration:
    daily-context-policy: CONTEXT_ONLY
    max-active-positions-per-instrument: 1
    conflict-policy: REJECT_CONFLICTING_CANDIDATES
    same-direction-tie-priority: TTFM_2027
  source-fidelity:
    hourly-poi-required: true
    opposing-poi-lookback-bars: 20
    bias-lifetime-hours: 1
    pivot-policy: STRICT_2_2
    relevance-window-hours: 20
    consolidation-mode: TRACE_ONLY
    consolidation-min-candles: 3
    order-flow-lookback: 3
    swing-grade-minimum: BASIC
    against-swing-c2-policy: STANDARD
    alignment-cisd-timeframe: M1
    fvg-interaction-mode: WICK_TOUCH
    hourly-path-policy: TRACE_ONLY
    max-setup-age-15m-bars: 4
    wait-for-closer-protected-swing: true
    daily-trend-context: LAST_CLOSED_DAILY
  bias:
    c2-enabled: true
    c3-enabled: true
    c4-continuation-enabled: false
    closure-policy: RECLAIM_SWEPT_BOUNDARY
    require-bias-cisd: false
  alignment:
    c2-enabled: true
    c3-enabled: false
    require-associated-cisd: true
    require-fresh-entry-cisd: true
    equilibrium-filter-enabled: true
    equilibrium-policy: FULL_REFERENCE_RANGE
    max-wick-invalidations: 2
    max-interleaved-candles: 0
    doji-policy: CONTINUE
  protected-swing:
    required: true
    context-mode: ANY
    confirmation-mode: CLOSE_THROUGH_FIRST_OPEN
    swing-left-bars: 2
    swing-right-bars: 2
    swing-lookback-bars: 20
    max-series-candles: 20
    allow-anticipatory-entry: false
  smt:
    mode: CONTEXT_ONLY
    references: {MNQ: [ES], MGC: []}
    detection-timeframes: [1H, 15m, 1m]
    min-sweep-ticks: 1
    reference-policy: ANY
    max-bar-arrival-delay-seconds: 5
    missing-data-policy: UNAVAILABLE
  entry:
    mode: CONTINUATION_STOP
    offset-ticks: 2
    max-attempts-per-hourly-bias: 1
    candidate-max-age-entry-bars: 0
    allow-retest: false
    allow-positional: false
    allow-reversal: false
  objective:
    policy: NEAREST_CONFIRMED_HOURLY_SWING
    lookback-bars: 20
    pivot-left-bars: 2
    pivot-right-bars: 2
    reject-consumed-objective: true
  risk:
    target-r: 2.0
    min-room-r: 2.0
    stop-buffer-ticks: 0
    min-stop-ticks: {MNQ: 8, MGC: 8}
    allow-stop-refinement: false
    min-remaining-hour-minutes: 0
  session:
    zone: America/New_York
    session-open: '18:00'
    session-close: '17:00'
    entry-start: '09:30'
    entry-end: '12:00'
    flatten-lead-minutes: 1
  exit:
    mode: FIXED_R
    expire-unfilled-at-hour-end: true
    runner-enabled: false
  execution:
    fill-mode: RESTING_STOP
    allow-lookahead: false
  audit: {enabled: true, persistence: POSTGRESQL}
  observability: {micrometer-enabled: true, structured-logging: true}
```

MGC empty reference list resolves to effective SMT OFF with audit reason NO_VALIDATED_REFERENCE; this is an explicit profile adapter, not an empty enabled SMT component configuration. Mandatory SMT with no validated reference fails startup. No dynamic timeframe fallback. Session window, fresh entry, strict series, zero buffer and minimum stop are research choices. Zero buffer places the stop at the extreme, not beyond it; test one tick beyond as a separate arm. Use actual instrument metadata and validate tick alignment, positive distances, time windows, attempt limits (1 baseline, 2 maximum research), required evidence and supported exits.

## 4. Definitions and formal rules

Use exact ticks or BigDecimal; O,H,L,C are open/high/low/close. C1–C4 are consecutive eligible closed candles. No pattern spans a missing bar, session closure or contract roll by default.

| Formation | Long | Short | Target |
|---|---|---|---|
| C2 reversal | L2 < L1 and C2 > L1 | H2 > H1 and C2 < H1 | C3 |
| C3 reversal | L2 < L1 and C2 < L1 and C3 > max(O2,C2) | H2 > H1 and C2 > H1 and C3 < min(O2,C2) | C4 |
| C4 continuation (research) | Valid bullish C2 and C3 > H2 | Valid bearish C2 and C3 < L2 | C4 |

Strict comparisons; equality is not a sweep/reclaim. Full-range return alternative additionally requires close strictly inside both reference boundaries. Reject opposite-direction conflicts; prefer C2 over C3 in same direction. C4 continuation is distinct from C4 expansion following C3 reversal. C4 research requires a new target-hour setup, not stale evidence.

**Hourly bias:** immutable formation, direction, reference range, availableAt and target interval. Target is immediately following eligible contiguous hour; no carry across exchange closure. Bias formation does not require daily agreement or separate hourly CISD in baseline. Daily context may be unavailable without blocking independent mode.

**Equilibrium:** proposed full midpoint `(H+L)/2` of completed hourly bias candle (C2 or C3). Long 15m alignment close must be at/above EQ; short at/below. A subsequent closed 15m close strictly on wrong side invalidates hourly bias; wick-only breach logged. This is a proposed scalping adaptation, not the special FRACTAL_V06 daily EQ rule. Test filter disabled and inherited special C2 reference separately. No final target-hour OHLC in decision logic.

**Wick:** running low (long) or high (short) from target hour open using observed base bars. Freeze extreme and generation at aligned swing confirmation. Strict subsequent breach invalidates generation; equality is not a new extreme. Stop touch may nevertheless execute. No daily 25% wick fraction inherited by default; optional hourly fraction = max(0, opposing excursion from hourly open)/completed bias candle range, reject zero denominator. Research only.

**CISD and protected swing:** delegate to Protected Swing v0.1. Qualifying low-side sweep or bullish FVG touch for long; mirror for short. Track opposing candle series associated with extreme. Close strictly beyond first opposing candle open confirms; intrabar crossing does not. Baseline contiguous opposing run with doji continuation, no interleaving, max 20 bars (proposed); this avoids unresolved quantitative small-interleaving definition in v0.7. Use component evidence IDs, not duplicate detectors. Test inherited interleaving only after definition frozen. FVG bullish H1 < L3, bearish L1 > H3, available at third close. Context touch cannot use an unavailable zone. Swing pivot (2/2) is distinct from protected extreme; pivot available at second right bar close. Sweep strict one-tick penetration for tick-aligned prices. Context ANY requires at least one qualifying sweep or FVG, BOTH experimental.

**Objective:** PROPOSED adapter pending shared objective contract. Strict confirmed hourly pivot high above entry for long, low below for short; search 20 completed hourly bars. Availability second right close; consumption by touch/cross after availability, including already beyond at availability. Nearest directional unconsumed level wins, ties earliest availability then stable ID. No objective means no entry. Track local and hourly objectives separately; local consumption does not consume unrelated hourly level. Freeze selected objective at arm; do not replace it to rescue an order. Internal FVG, session/day levels and consolidation boundaries are research alternatives.

**Risk:** q=+1 long, -1 short; risk=q*(entry-stop)>0; reward=q*(objective-entry)>0; roomR=reward/risk. Require roomR >= max(minRoomR,targetR) for fixed-R baseline. Remaining entry time = min(target hour end, entry cutoff, actual session close) - decision time; positive and at least configured minimum. All price levels tick aligned. For nonintegral target ticks round away from entry (long ceiling, short floor), then recheck objective room against rounded target.

## 5. Stage requirements

### 5.0 Consolidated source-fidelity gates (normative additions)

- **Hourly POI (SECONDARY / DESIGN):** require overlap of the hourly formation range with a causally available daily pivot or active daily FVG. If neither matches, allow the most recent opposing hourly candle preceding a confirmed directional structure break within 20 closed hourly bars, excluding formation candles; its body must remain unvisited between break and formation and overlap the formation range. Use shared detectors and record level, availability, kind and rejection `NO_POI`. This restricted fallback adapts v0.7; exact source wording remains open. A pivot level is a point interval; FVG/body are closed price intervals. For 15m alignment retain the existing sweep/FVG gate; test hourly POI fallback as a separate research arm, never bypass the entry protected-swing requirement.
- **Bias target (DESIGN):** require at least one causally known unconsumed hourly objective on the directional side of the target-hour open when that open becomes observable. If absent, stand down for that hour. Select nearest eligible objective at arm under §4; the bias-stage candidate is context, not a frozen order target. Record `NO_HTF_TARGET`. One hour baseline; two-hour carry research only, with fresh generation, no carry across gaps and no reset of original attempt budget.
- **Context trace (STATED as reported):** record overlapping FVG, internal/external liquidity, opposing order flow (majority of preceding three closed bias candles), consolidation and daily trend. Daily trend diagnostic: last closed daily close above prior close and its own EQ = bullish, below both = bearish, otherwise neutral; not a substitute for TTFM 2027 permission. Missing context is UNKNOWN. No mandatory daily alignment in baseline.
- **Consolidation (WORKING):** three consecutive closed hourly candles with adjacent overlapping bodies and ranges contained in preceding expansion candle. Freeze range once detected. Record subsequent opposing sweep and target-side local pivot consumption; optional rejection research only after exact sweep direction and range lifecycle approved. If local target consumed before alignment, record next closed 15m classification: close beyond original hourly swept extreme against bias = reversal; otherwise retracement/consolidation diagnostic. A reversal invalidates bias; do not wait for classification to override existing invalidations.
- **Closure grade (SECONDARY / DESIGN):** IDEAL when closing candle itself closes through the associated opposing series at POI; BASIC when valid closure requires later CISD. Both require causal associated evidence; grade does not waive baseline 1m confirmation. Grade IDEAL-only research. Against-swing C2 engulf-and-EQ variant retained as research: next closed candle must engulf C2 body and respect special close-to-extreme EQ by wick; confirmation available only then. Baseline retains standard C2 and full-range close EQ. M15/EITHER CISD alternatives require separately defined association and must not substitute for fresh 1m entry.
- **Path and series:** record hourly open excursion and order of observed extremes, with UNKNOWN when same-bar ordering ambiguous. Never use eventual hourly extremes or reject solely because low did not precede high. One interleaved small candle and 60-bar series search are research alternatives pending exact size definition. Contiguous patterns may cross parent boundaries but not missing data/session breaks/rolls. FVG wick interaction is distinct from complete mitigation; record touch, partial penetration and full traversal separately.
- **Refinement and expiry:** if room fails, wait for a new causally confirmed closer protected swing and recompute candidate before arming; never move an existing stop or reuse stale objective to rescue a working order. Body-stop refinement remains disabled pending 50% opposing-run rule validation. Expire alignment after four completed 15m bars since confirmation or target-hour end, whichever earlier; cancel working order and reconcile. This additional age limit is usually redundant with one-hour bias. All research alternatives fail startup until implemented and approved.


### 5.1 Hourly bias and daily permission

Evaluate completed 1H bars at availability, bind target hour and immutable evidence. Late data cannot backdate eligibility. Monitor only while target hour is active and within actual entry session; a 09:00–10:00 target hour may become eligible at 09:30 if evidence remains valid. Daily context is read as-of decision time from TTFM 2027, not reconstructed from eventual daily close.

| DailyContextPolicy | Required permission |
|---|---|
| CONTEXT_ONLY | Record context; no trade eligibility change |
| REQUIRE_DAILY_BIAS_ALIGNMENT | Active noninvalidated daily bias agrees |
| REQUIRE_CONFIRMED_DAILY_WICK | Above plus valid current wick generation |
| REQUIRE_FULL_TTFM_2027_PERMISSION | Above plus eligible 2027 directional alignment, its EQ/time gates and no stand-down; no separate 2027 order required |

Last mode is experimental and blocked until shared permission API is validated. Missing required evidence waits/rejects; never treated as pass. Recheck on arm and fill; revoke pending entry on permission loss. For hierarchical modes, loss after fill requests exit at next executable price (proposed, separately ablate). Independent mode unaffected by daily state. Permission is read-only and must not mutate daily profile attempt counts.

### 5.2 15m swing alignment

Require closed directional 15m C2 inside target hour, with qualifying sweep/FVG context and associated 1m CISD supporting the same extreme. Associated CISD must close inside that 15m interval; its series may start earlier. Prior 15m reference may precede target hour if contiguous. All evidence must be available before alignment publication; freeze parent hour ID, swing ID, generation and extreme. Require swing extreme equal to observed running opposing extreme at confirmation (proposed). Apply EQ. New extreme before confirmation clears stale candidates; after confirmation invalidates generation once. Retry before expiry below invalidation cap and with remaining attempts. No use of eventual hourly high/low.

### 5.3 1m continuation

Require distinct fresh protected swing confirmation strictly after alignment availability, within target hour, aligned direction and qualifying context. Its extreme must not breach confirmed hourly wick or aligned 15m extreme. Reuse of associated CISD as entry is a research arm, never backdated. No qualifying structure means wait. No descent below 1m or adaptive timeframe switching. Consolidation detection not required baseline; lack of qualifying confirmation suffices to wait.

### 5.4 Entry, risk and cancellation

Buy stop = confirmation bar high + 2 ticks; sell stop = low - 2 ticks. Stop = protected low minus buffer or protected high plus buffer. Reject stop under minimum rather than widen artificially. Freeze objective, planned stop and order ID. Validate room and time at arm and actual fill. Expiry exclusive earliest of target hour end, entry cutoff, actual session close and optional candidate age. Cancel on strict structural breach, CISD close-back (long close below confirmation level, short above), EQ failure, consumed objective, revoked permission or deadline. Count first fill once per logical order; partials not extra attempts. Gap fill failing risk or permission is real exposure: protect then request exit; never erase fill. No chasing missed entries.

| Entry mode | Contract | Status |
|---|---|---|
| CONTINUATION_STOP | Above/below confirmed bar with offset | Baseline |
| RETEST | Return to series open/zone after confirmation; fresh LTF evidence and explicit limit/stop fill contract | Blocked pending definition |
| POSITIONAL | Previously available protected structure at next hour open | Blocked pending order timing and association |
| REVERSAL | Trade forming hourly reversal without completed hourly bias | Blocked; separate provisional model |

### 5.5 Exit management

| Mode | Contract | Status |
|---|---|---|
| FIXED_R | Entire position at 2R from actual weighted entry, rounded as §4; structural stop | Baseline |
| HOURLY_OBJECTIVE | Frozen eligible objective as target | Research |
| END_OF_HOUR | Request exit at target hour end, next executable price | Research |
| END_OF_SESSION | Exit by actual session flatten deadline | Research |
| CONDITIONAL_TIME_EXIT / PARTIAL_AND_RUNNER | Explicit triggers, quantities and stops needed | Blocked |

Baseline open position may survive target-hour end, but no new entry from expired bias. Mandatory session flatten request one minute before actual close; execution not guaranteed. Structural stop remains active, never widen. EQ/permission invalidation requests exit; strict wick/structure invalidation also requests exit if still open. Reconcile broker protection during partial fills and exit races. Optional stop refinement disabled; if later enabled, must use causally confirmed closer swing and never increase risk. New hour cannot reset unresolved position/order.

### 5.6 Illustrative examples and replay fixtures

| Lesson example (preceding analysis) | Required fixture / lesson |
|---|---|
| Gold bullish continuation | Bias without aligned structure waits; later valid setup can qualify |
| YM bearish continuation | Local objective consumed; no chasing; fresh setup may use distinct hourly objective |
| Positional vs continuation | Compare policies on identical available inputs; no hindsight selection |
| Advanced reversal | Provisional direction only; never use future hourly close |

Hypothetical MNQ long: target hour 10:00–11:00 ET, aligned 15m evidence available 10:15, fresh 1m CISD available 10:20, planned entry 21500, stop 21496, hourly objective 21510. Risk 16 ticks/$8, room 2.5R, target 21508. Eligible only if all other gates pass. Mirror short entry 21500, stop 21504, objective 21490, target 21492. These are invented prices, not video trades.

```mermaid
flowchart LR
 A[10:00 target hour opens] --> B[10:15 15m evidence available]
 B --> C[10:20 fresh 1m CISD available]
 C --> D[Next eligible base bar may fill]
 D --> E[11:00 cancel unfilled remainder]
```

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> IDLE
 IDLE --> HOURLY_BIAS_CONFIRMED
 HOURLY_BIAS_CONFIRMED --> WAITING_FOR_15M_SWING
 WAITING_FOR_15M_SWING --> SWING_CONFIRMED
 SWING_CONFIRMED --> WAITING_FOR_1M_ENTRY
 WAITING_FOR_1M_ENTRY --> ENTRY_ARMED
 ENTRY_ARMED --> IN_TRADE: first fill
 ENTRY_ARMED --> CANCEL_PENDING: invalidation or expiry
 CANCEL_PENDING --> IN_TRADE: fill race
 CANCEL_PENDING --> WAITING_FOR_15M_SWING: flat and retry eligible
 CANCEL_PENDING --> DONE: flat and no retry
 WAITING_FOR_1M_ENTRY --> WAITING_FOR_15M_SWING: wick breach and retry
 WAITING_FOR_15M_SWING --> EXPIRED: deadline
 WAITING_FOR_1M_ENTRY --> EXPIRED: deadline or invalid bias
 IN_TRADE --> EXIT_PENDING
 EXIT_PENDING --> DONE: reconciled flat
 EXIT_PENDING --> WAITING_FOR_15M_SWING: stop-out and retry eligible
 DONE --> IDLE: new hour and reconciled
 EXPIRED --> IDLE: new hour and reconciled
```

| From | Event / guard | Action / next state |
|---|---|---|
| IDLE | Valid closed hourly formation | HOURLY_BIAS_CONFIRMED |
| IDLE | No bias/conflict | Stay idle for next eligible hour |
| HOURLY_BIAS_CONFIRMED | Target hour active | WAITING_FOR_15M_SWING |
| WAITING_FOR_15M_SWING | Aligned evidence available | SWING_CONFIRMED |
| SWING_CONFIRMED | Valid generation | WAITING_FOR_1M_ENTRY |
| WAITING_FOR_1M_ENTRY | Fresh continuation and all gates | ENTRY_ARMED; idempotent submit |
| WAITING_FOR_1M_ENTRY | Candidate fails but bias valid | Wait for new candidate |
| Pre-entry without order | Wick breach, retry allowed | Clear generation; WAITING_FOR_15M_SWING |
| Pre-entry without order | Deadline/EQ failure/cap reached | EXPIRED |
| ENTRY_ARMED | First fill | IN_TRADE; count attempt, protect quantity |
| ENTRY_ARMED | Cancellation trigger | CANCEL_PENDING |
| CANCEL_PENDING | Fill race | IN_TRADE; protect and cancel remainder; exit if invalid |
| CANCEL_PENDING | Confirmed flat | Reevaluate; wait fresh structure if eligible else DONE |
| IN_TRADE | Exit trigger | EXIT_PENDING; retain protection |
| IN_TRADE/EXIT_PENDING | Flat after stop-out and retry eligible | WAITING_FOR_15M_SWING; fresh generation |
| IN_TRADE/EXIT_PENDING | Flat otherwise | DONE |
| DONE/EXPIRED | New hour, reconciled flat | IDLE |

Permission absent in hierarchical mode may wait until deadline; explicit daily invalidation expires current hourly candidate. Retry after a fill only on stop-out, fresh confirmation, before expiry and under attempt/invalidation caps. Unfilled cancellation does not consume attempt. All pre-entry states enforce deadlines, including transient states. Execution state separate: NONE, SUBMIT_PENDING, WORKING, PARTIALLY_FILLED, CANCEL_PENDING, FILLED, EXIT_PENDING, CLOSED, RECONCILIATION_REQUIRED. Unknown acknowledgement/rejection is not proof of flat. Late fill must be recorded, protected and exited if invalid. Restart replays audit and reconciles broker before new orders.

## 7. Implementation outline (TA4J)

Use Java/Spring Boot modular monolith; domain modules `fractal-model`, `protected-swing`, `smt-divergence`, `liquidity-objective`, `ttfm-strategy`, `risk-management`, `trade-execution`, `market-data`, `trading-calendar`, `backtesting`, `ibkr-adapter`, `trading-persistence`, `trading-observability`. Shared `ttfm-strategy/profiles/scalping` holds profile-specific orchestration only.

```mermaid
flowchart TD
 A[IBKR or historical replay] --> B[Calendar-aware aggregator]
 B --> C[TA4J series per instrument and timeframe]
 C --> D[Fractal Model and Protected Swing]
 C --> E[SMT synchronizer and detector]
 D --> F[Shared TTFM strategy engine]
 E --> F
 G[2027 daily permission snapshot] --> F
 F --> H[Objective and risk gates]
 H --> I[Portfolio risk coordinator]
 I --> J[Execution adapter]
 F --> K[PostgreSQL audit]
 J --> K
```

| Contract | Responsibility |
|---|---|
| BiasEvaluator | Parameterized C2/C3/C4 evidence, target interval |
| ParentWickConfirmationService | Running extreme and generation; daily adapter preserves v0.7 |
| TimeframeAlignmentEvaluator | Parent/child association and availability |
| ProtectedSwingEngine | Sweep/FVG/CISD and protected extreme |
| SmtDivergenceEngine | Aligned pair evidence, no independent signals |
| LiquidityObjectiveTracker | Causal availability, consumption, expiry |
| EntryPolicy / TradeExitPolicy | Profile-specific order and exit rules |
| DailyPermissionService | Immutable read-only daily permission snapshot |
| PortfolioRiskCoordinator | Atomic instrument reservation and conflict policy |
| SignalAuditStore | Append-only evidence and decision lineage |

Illustrative Java contracts (not compiled; existing domain types assumed):

```java
public enum TtfmProfile { TTFM_2026, TTFM_2027, TTFM_SCALPING }
public enum DailyContextPolicy {
    CONTEXT_ONLY, REQUIRE_DAILY_BIAS_ALIGNMENT,
    REQUIRE_CONFIRMED_DAILY_WICK, REQUIRE_FULL_TTFM_2027_PERMISSION
}
public record TimeframeHierarchy(Timeframe context, Timeframe bias,
                                 Timeframe structure, Timeframe entry) {}
public record BiasEvidence(String id, String instrument, Timeframe timeframe,
    Direction direction, FormationType formation, Instant availableAt,
    Instant targetStart, Instant targetEnd, BigDecimal high,
    BigDecimal low, BigDecimal equilibrium) {}
public record DailyPermission(String evidenceId, Direction direction,
    boolean biasValid, boolean wickValid, boolean alignmentEligible,
    boolean timeEligible, Instant availableAt, Instant validUntil) {}
public interface DailyPermissionService {
    Optional<DailyPermission> asOf(String instrument, Instant decisionTime);
}
public record ScalpingSetup(String id, String instrument, Direction direction,
    BiasEvidence bias, SwingEvidence alignment, ProtectedSwingEvidence entrySwing,
    SmtEvidence smt, LiquidityObjective objective, BigDecimal plannedEntry,
    BigDecimal stop, BigDecimal target, Instant availableAt, Instant validUntil) {}
public interface SignalAuditStore {
    void append(DecisionEvent event);
}
```

Use `CandleTwoClosureRule`, `CandleThreeClosureRule`, `CandleFourContinuationRule`, `FairValueGapIndicator`, `LiquiditySweepRule`, `SwingPointIndicator`, `EquilibriumIndicator`, `ChangeInStateOfDeliveryRule`, `ContinuationTriggerRule` as shared deterministic TA4J building blocks. Multi-series orchestration and broker lifecycle outside single TA4J Strategy. One BarSeries per instrument/timeframe (1m,5m,15m,1H,4H,1D); DecimalNum or exact tick arithmetic, never double price comparisons. Stable IDs include contract, interval, profile/config and evidence generation. Explicit event time, availability and processing time. Inject Clock/calendar; no wall-clock dependence in replay.

Calendar: America/New_York; normal CME 18:00–17:00 next day, maintenance 17–18, weekends/holidays per actual instrument schedule. Hourly bars anchored at whole hours from session open; 15m quarters and 1m intervals share anchor. Exclude incomplete/truncated pattern bars, not risk monitoring; no synthetic closure bars. Historical early closes/DST must be verified. 09:30–12:00 entry window intersects actual schedule, exclusive end. At equal timestamps finalize available bars, evaluate invalidations and deadlines, then eligible signals; execution of already working orders follows recorded market/broker sequence. No newly armed order uses earlier intrabar extremes.

Fill model inherited v0.7: first eligible base bar starts at/after arming and before exclusive expiry. Buy stop touch fills max(open,stop order), sell min(open,stop order), plus modeled adverse slippage. Protective stop gaps at worse of open/stop. Stop-first if both stop and target touched with unknown ordering; ambiguous entry bar charges stop if touched, target only if post-entry ordering established. Separate delayed next-bar-open experiment after trigger; not equivalent to resting stop. Tick/bid-ask replay required for execution validation. Use actual contract prices, explicit roll mapping for adjusted signals. No fabricated fills. Partial fills update weighted entry and protect actual quantity; cancel remainder on invalidation. Broker events authoritative in live mode.

Audit: append-only PostgreSQL event key, profile, config hash, parent IDs, generation, evidence availability, gate/rejection codes, planned/actual risk, objective status, order/fill IDs, permission snapshot, state transition and realized costs. Idempotent append and deterministic replay. SLF4J structured logs; Micrometer counters bias/alignment/entry/rejection/SMT/permission/conflict/fill/invalidation, timers processing and bias-to-entry, distribution realized R and entry minute. Bounded tags instrument/profile/gate/outcome/reason; IDs in logs/audit only.

## 8. Relationship to existing components

| Responsibility | Owner | Integration requirement |
|---|---|---|
| C2/C3/C4, EQ | Shared Fractal Model | Parameterize timeframe; preserve daily semantics |
| CISD, FVG, sweep, protected extreme | Protected Swing v0.1 | Parent IDs and associated/fresh evidence; strategy overrides generic order defaults |
| SMT | SMT Divergence v0.1 | Same intervals, phase snapshots, causal availability |
| Daily permission | TTFM 2027 v0.7 | Read-only snapshot; no mutation of daily lifecycle |
| Objectives | Proposed shared component | Hourly adapter §4 pending contract approval |
| Exits | Proposed shared component | Fixed-R baseline; hourly time policy separate |
| Execution | Shared IBKR layer | Reservation, partials, cancel race, reconciliation |

```mermaid
flowchart TD
 A[TTFM 2027 daily profile] --> R[Portfolio risk coordinator]
 B[TTFM Scalping hourly profile] --> R
 A -. optional daily permission .-> B
 C[Shared Fractal Protected Swing SMT] --> A
 C --> B
 R --> X[Shared execution engine]
```

Independent mode: each profile has separate state, attempt counters and setup IDs. Hierarchical mode: scalping consumes daily permission according to §5.1; no requirement for an actual daily trade. Configurable combination supports both without changing detectors. Atomic reservation permits one active entry/position per instrument across profiles. Existing working order/position retains ownership; reject new competing candidate. Simultaneous opposite candidates reject both; simultaneous same direction choose configured priority (2027 default); record rejected candidate. No automatic netting, pyramiding or reversal. Compare standalone and combined portfolio results separately.

SMT: use aligned closed intervals and parent C1/C2/C3 sequence; low/high sweep XOR, either instrument may sweep. Reversal C1→C2, continuation C2→C3, double only same pair/direction/sequence. Do not use C3 close for an entry during C3. For C3→C4 extension no source-defined SMT classification. Modes OFF, CONTEXT_ONLY, REQUIRE_DIVERGENCE; context-only never waits for or changes entry due to SMT. Missing/late data UNAVAILABLE/PENDING distinct from NONE. MNQ/ES first pairing; YM research; MGC no validated pair, effective OFF. Mandatory mode ANY/ALL and availability as component spec; no stale/forward-filled bars, no cross-roll comparison by default. Record evidence at hourly bias, 15m alignment and 1m entry only when corresponding parent sequence exists; otherwise unavailable, not fabricated.

## 9. Decisions and open items

| ID | Decision | Initial policy / validation |
|---|---|---|
| D01 | C2 reclaim | Swept boundary; compare full range |
| D02 | C3/C4 | Failed C2 reversal enabled; separate C4 continuation research |
| D03 | Daily context | Context only; compare hierarchical policies |
| D04 | Hourly POI | No separate hourly POI gate baseline; 15m and 1m context required |
| D05 | 15m alignment | C2 plus associated CISD; validate source charts |
| D06 | EQ | Full completed bias range; compare off/special C2 |
| D07 | Wick size | No fraction gate baseline; test hourly fraction |
| D08 | CISD series | First open, strict run, doji continues, max20; verify |
| D09 | Fresh entry | Required; compare reuse of associated CISD |
| D10 | Objective | Hourly strict 2/2 pivot, 20 bars; approve shared contract |
| D11 | Stop/offset | 0 buffer, 2 offset, min8 ticks; compare one-tick buffer |
| D12 | Entry window | NY 09:30–12:00; compare frozen alternatives |
| D13 | Expiry | Target hour end; candidate age disabled |
| D14 | Attempts | One fill per hourly bias; compare two |
| D15 | Exits | Fixed 2R; compare hourly objective/hour end |
| D16 | Alternative entries | Retest/positional/reversal blocked until executable |
| D17 | SMT | MNQ/ES context; MGC effective OFF; validate pairing |
| D18 | Execution | Resting stop; tick validation and delayed fill experiment |
| D19 | Portfolio | One active instrument reservation; deterministic conflicts |
| D20 | Source fidelity | Original charts/PDF and exact example prices pending |
| D21 | Consolidation | No dedicated detector baseline; formalize before testing |
| D22 | Daily permission loss | Exit hierarchical position; compare entry-only permission |

D05/D08/D20 source fidelity gaps; D10 shared contract and D18 execution validation are production blockers. Full hierarchical permission, alternative entries and runner modes fail startup until formalized. All proposed choices must be frozen before research, not tuned on holdout.

### 9.1 Explicit consolidation resolution register

| ID | Conflict / unique requirement | v0.3 resolution |
|---|---|---|
| C01 | Separate signal component vs integrated engine | Pure evaluators emit immutable evidence/intent; shared orchestrator and execution adapter own orders. No duplicate engine. |
| C02 | Daily alignment required vs context only | Context only baseline; hierarchical policies retained. External simple daily trend is diagnostic only. |
| C03 | POI mandatory vs optional hourly context | Adopt mandatory hourly POI and restricted opposing-candle fallback (§5.0). |
| C04 | C3 no sweep/open vs failed C2/body | Retain strict failed-C2/full-body predicate; external no-new-sweep/open-only variant research, exact predicate pending. |
| C05 | 1/1 vs 2/2 pivot; 3 vs 20 relevance bars | 2/2 and 20 baseline; compare 1/1 and 3 separately; never count partial bars as confirmed pivots. |
| C06 | M1/M15/EITHER alignment CISD | M1 baseline; alternatives blocked pending causal association. |
| C07 | One interleaved candle/60 bars vs zero/20 | Zero/20 baseline; preserve alternative pending small-candle definition. |
| C08 | EQ special range/wick vs full range/close | Full range/close baseline; special range and wick test separate research. |
| C09 | Hourly low-before-high path gate | Trace only; ambiguous intrabar ordering UNKNOWN. |
| C10 | CISD-only continuation vs fresh protected swing | Fresh protected swing mandatory; CISD-only ablation with executable structural stop. |
| C11 | NEXT_OPEN after signal vs RESTING_STOP | Resting stop baseline; separate next-open immediately after CISD experiment (not delayed after stop trigger). SIGNAL_CLOSE diagnostic only, not executable acceptance evidence. |
| C12 | Positional/retest/second entry | Preserve external definitions as research; disabled until timing, fills and fresh setup rules approved. |
| C13 | Closer swing and body refinement | Wait for new closer swing before arm; body refinement disabled. |
| C14 | Target required at bias vs entry | Both stages required, as §5.0; frozen objective only at arm. |
| C15 | One vs two hour bias | One baseline; two-hour carry research with shared attempt budget. |
| C16 | HYBRID min(2R, objective) | Redundant under 2R room floor; research only if distinct floor/target contract approved. |
| C17 | Consolidation rejection and quality | Trace consolidation, grade BASIC/IDEAL; optional gates research. |
| C18 | SMT excluded vs optional | Context only MNQ, MGC effective OFF; no mandatory gate baseline. |
| C19 | Double vs exact prices | BigDecimal/exact ticks throughout; typed audit values. |
| C20 | Signal-only vs broker lifecycle | Separate strategy and execution state; real fills authoritative. |
| C21 | Session unspecified vs NY morning | 09:30–12:00 ET baseline, research alternatives. |
| C22 | External source settings frozen vs ablation | Preserve reported source-fidelity comparator; preregister engineering variants, never tune on examples or holdout. |
| C23 | Two labellers vs solo fallback | Prefer two independent labels; solo blinded relabel only if unavailable, report limitation. |
| C24 | Against-swing C2 special rule | Research variant, causal next candle confirmation; not baseline. |

## 10. Test and validation plan

Unit/property tests (target ≥90% deterministic core coverage): mirrored C2/C3, equality/conflicts, missing/late bars, causal pivots/FVG, series selection, doji, strict sweep, parent association, wick generation, EQ, fresh vs reused CISD, objective consumption/ties, directional risk/tick rounding, expiry and cutoff boundaries, attempt counting, permission loss, simultaneous profile conflicts, partial fills/cancel races, restart/replay, DST/holidays/rolls, SMT XOR and missing data. Golden fixtures for four lesson examples pending original chart verification; synthetic fixtures explicitly labeled. Solo labeling random hours with hidden future and prior labels; relabel randomized after ≥14 days; report intra-annotator agreement, adjudication and independent reviewers if available.

Additional fidelity tests: pre-register at least 50 hourly setups for annotation (not a profitability sample gate); compare closure bar, pivot price within preregistered tick tolerance, CISD bar and entry timing. Prefer two independent reviewers before adjudication. Golden fixtures: gold continuation/retest and declined C4; YM missed A+ and later continuation; hourly-open positional/continuation; 09:30 advanced reversal must produce no baseline signal; companion NQ bearish and two timeframe-alignment guide examples including reported 1R loss. Dates/contracts unknown; do not fabricate. Add POI availability/fallback, grade, consolidation, target-side classification, hourly path ambiguity and cross-parent pattern tests. Add preregistered experiments S (mandatory hourly POI vs no POI), T (1/1 vs 2/2), U (3 vs 20 relevance), V (grade), W (EQ variants), X (CISD timeframe/interleaving), Y (next-open after CISD), Z (bias lifetime/closer swing/consolidation, separate one-factor arms). Existing ≤50 complete configuration cap includes these; not all variants can run in one budget. Update A–F benchmark: hourly POI and bias-stage target are introduced with B and F respectively (B–E omit target gate for ablation); F includes both target stages. Compare source-fidelity configuration only after unresolved rules are approved.

Data: multiple years 1m OHLCV per MNQ/MGC contract, synchronized ES for SMT, actual exchange calendar, tick metadata, roll mapping, actual fees; bid/ask/tick data for execution validation. No synthetic missing bars. Replay same signal code as live, adapters differ only in data/execution.

```mermaid
flowchart LR
 A[Historical feed] --> B[Chronological replay]
 B --> C[Shared detectors and profile]
 C --> D[Execution simulator]
 D --> E[Net trade ledger]
 E --> F[Walk-forward]
 F --> G[Untouched holdout]
```

| ID | Experiment | Purpose |
|---|---|---|
| A | Bare 1m continuation trigger | Falsify simple benchmark |
| B | A + hourly bias | Bias contribution |
| C | B + 15m alignment | Fractal alignment |
| D | C + fresh Protected Swing | Structural context |
| E | D + EQ | EQ contribution |
| F | E + objective room | Baseline late-entry rejection |
| G | F + daily alignment / wick permission | Hierarchical contribution |
| H | F + SMT context only | Same trade population, evidence audit |
| I | F + mandatory SMT | Filter benefit |
| J | F + C4 continuation | Additional opportunities |
| K | F + retest | Entry efficiency, once defined |
| L | F + positional | Entry timing, once defined |
| M | F fixed2R vs hour-end/objective | Exit policies |
| N | F stop bands/buffer/offset | Cost sensitivity |
| O | F session window / remaining time | Timing |
| P | Separate advanced reversal | Provisional model, once defined |
| Q | F fresh vs associated CISD | Incremental confirmation |
| R | Independent vs combined portfolio | Conflict and exposure impact |

A–C require explicit executable benchmark: A uses strict first-series-open 1m close trigger without POI gate, stop at associated run extreme, same offset/minimum stop/fixed2R/session, one fill per target hour, no objective gate; B adds bias direction; C adds 15m alignment; D adds fresh protected context. E adds EQ, F adds objective. H must not change trades relative to F (F can use SMT OFF for control). Define all other gates consistently, log differences. Block K/L/P until executable rules approved.

Pre-register ≤50 complete configurations per instrument including all parameter variants, start one-factor-at-a-time and reserve budget for interactions. No uncounted Cartesian grid. Chronological walk-forward, freeze holdout dates and defaults before first run; no tuning on holdout. Record failed trials, raw/adjusted significance or independent confirmation. Compare TTFM 2026 and 2027 on identical data/cost/execution assumptions, and combined portfolio separately. Report net expectancy, PF, net R, drawdown, consecutive losses, fill/miss rates, slippage, stop bands, MFE/MAE, bias/structure invalidation, objective consumption, entry minute, no-trade hours/days, permission rejection/conflict, SMT availability, effective sample size and confidence intervals.

Sample-aware gate: approximate margin `e=1.96*sigma_R/sqrt(n_eff)`; use session-level block bootstrap or suitable dependence-aware method. Illustrative sigma=1.5R:

| Effective trades | Approximate 95% margin |
|---:|---:|
| 100 | 0.294R |
| 300 | 0.170R |
| 500 | 0.131R |
| 1000 | 0.093R |
| 3270 | 0.051R |

These are not fixed sample gates. Require positive out-of-sample net expectancy, positive lower 95% confidence bound, precision sufficient for preregistered meaningful edge, robustness under base and another cost case, per instrument (no pooling to rescue failures). Paper trading only after quantitative gate, tick execution validation and broker reconciliation tests. Live deployment requires separate risk approval.

| Milestone | Deliverable / acceptance |
|---|---|
| M1 | Shared calendar, series, detectors and bare trigger falsification |
| M2 | Hourly bias and 15m alignment; causal tests |
| M3 | 1m entry, objectives, fixed-R and replay |
| M4 | Daily permission and portfolio reservation; v0.7 regression parity |
| M5 | SMT and audit/observability; context-only parity |
| M6 | Frozen research matrix, cost and holdout evaluation |
| M7 | IBKR paper validation and reconciliation |

## 11. Cost model

Inherit corrected v0.7 tick units. `costR=((s+l)*v+2*f)/(d*v)` where s round-trip spread ticks, l extra slippage ticks, v USD/tick/contract, f USD/side, d initial stop ticks. MNQ 0.25 points/tick, $0.50/tick ($2/point); MGC $0.10/oz/tick, 10 oz/contract, $1/tick.

| Case | Spread ticks | Extra slippage ticks | Fee/side |
|---|---:|---:|---:|
| Low | 1 | 0 | $0.25 |
| Base | 1 | 0 | $0.40 |
| High | 1 | 1 | $0.60 |

Base $1.30 MNQ and $1.80 MGC round trip; assumptions not verified broker fees. High case additional adverse slippage, including stop-exit sensitivity. Avoid double counting spread/slippage embedded in fills. Normalize by actual initial risk, account for actual partial execution fees. Binary fixed-R expectancy `p*T-(1-p)-costR`; breakeven `p=(1+costR)/(T+1)` for equal normalized costs. Time/runner exits require realized net P&L.

| Stop ticks | MNQ cost R | MNQ BE at 2R | MGC cost R | MGC BE at 2R |
|---:|---:|---:|---:|---:|
| 8 | 0.32500 | 44.17% | 0.22500 | 40.83% |
| 16 | 0.16250 | 38.75% | 0.11250 | 37.08% |
| 32 | 0.08125 | 36.04% | 0.05625 | 35.21% |
| 64 | 0.04063 | 34.69% | 0.02813 | 34.27% |
| 128 | 0.02031 | 34.01% | 0.01406 | 33.80% |

Hypothetical MNQ 16-tick stop, 45% win, 2R: gross .35R, net .1875R, 500 trades at constant $8 risk = 93.75R/$750 net. Not a forecast/backtest. At 8 ticks same assumptions net .025R, showing cost sensitivity. Report named cost cases and stop bands; stress latency, spread and slippage beyond base assumptions. No-cost BE 33.33%.

## 12. Non-goals

- No duplicate strategy engine or CISD detector; no changes to existing specification files.
- No mandatory daily bias or SMT in independent baseline; no LLM in signal path.
- No future candle extremes, retrospective selection, fabricated fills or stale reference data.
- No unsupported reversal/retest/positional/runner activation or unvalidated gold SMT pair.
- No claim of profitability, exact source replication or production readiness.
- No portfolio sizing, automatic hedging or expansion to lesson instruments without separate approval.

## 13. Source references

- Original video: https://www.youtube.com/watch?v=eywpZT3z6GQ
- Official lesson referenced in preceding analysis: https://ttrades.com/ttrades-scalping-model-simple-day-trading-strategy/
- Third-party transcript referenced in preceding analysis: https://youtubetotranscript.com/transcript?current_language_code=en&v=eywpZT3z6GQ
- Project dependencies inspected: `Ttfm2027Strategy-SpecificationV0.7.md`, `ProtectedSwingComponent-Specification.md`, `SmtDivergenceComponent-Specification.md`.
- Companion benchmark: `Ttfm2026Strategy-Specification.md`.

Chapter navigation reported in preceding analysis, not independently reverified in this drafting turn:

| Chapter | Timestamp |
|---|---|
| Introduction | 00:00 |
| PDF explanation | 00:24 |
| Example 1 | 01:49 |
| Example 2 | 05:30 |
| Example 3 | 08:43 |
| Example 4 | 11:52 |
| Outro | 14:18 |

| Concept | Basis |
|---|---|
| Daily context / 1H / 15m / 1m | Preceding lesson/transcript analysis |
| C2/C3 and hourly expansion | Preceding analysis; predicates inherited/proposed |
| Continuation, retest, positional, advanced reversal | Preceding transcript analysis; mechanics proposed |
| Protected swing and SMT | Existing component contracts; SMT optional integration |
| EQ, objectives, risk, execution, integration | Proposed adaptation of project specifications |
| Examples and diagrams | Conceptual reconstructions, not original charts |

Revision history: v0.3 — consolidated v0.1 and external v0.2; adopted hourly POI, source-fidelity traces, closure grading, bias-stage objective and expanded golden tests; explicit conflict register. External v0.2 reports revision after independent review of v0.1 dated December 9, 2026. Both originals preserved.

Revision history: v0.1 — initial scalping profile, formal causal rules, shared architecture, configurable daily permission, research and execution safeguards. Original chart/PDF verification, exact example replay, objective contract approval, broker fees and backtests remain outstanding. No existing specifications superseded or modified.


### 13.1 External source inventory and historical requirements (non-normative)

The following verbatim external draft preserves all unique source references, configuration alternatives, domain model, milestones and open questions. It is included for traceability, not executable requirements. Its reported PDF/guide checks were not independently repeated in this consolidation. Conflicts are resolved in §9.1.

<details>
<summary>External v0.2 original text</summary>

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


</details>
