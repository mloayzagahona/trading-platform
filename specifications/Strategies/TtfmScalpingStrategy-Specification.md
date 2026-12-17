# TTFM Scalping Strategy – Specification

Draft v0.1 · December 10, 2026 · Java / Spring Boot / TA4J / IBKR

Source: TTrades, “TTrades Scalping Model – Simple Day Trading Strategy” — https://www.youtube.com/watch?v=eywpZT3z6GQ

Status: proposed research profile; not approved for live trading. Companion to TTFM 2027 v0.7 and TTFM 2026 v0.1; does not supersede either. Dependencies: Protected Swing v0.1, SMT Divergence v0.1. MUST denotes a normative engineering requirement; PROPOSED denotes an operational interpretation or research default, not a verified source rule. Based on the preceding comprehensive video analysis and inspected project specifications. Original footage and accompanying PDF were not inspected; source fidelity remains a validation task.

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
  version: '0.1'
  instruments: [MNQ, MGC]
  timeframes: {base: 1m, context: 1D, bias: 1H, structure: 15m, entry: 1m}
  integration:
    daily-context-policy: CONTEXT_ONLY
    max-active-positions-per-instrument: 1
    conflict-policy: REJECT_CONFLICTING_CANDIDATES
    same-direction-tie-priority: TTFM_2027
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

## 10. Test and validation plan

Unit/property tests (target ≥90% deterministic core coverage): mirrored C2/C3, equality/conflicts, missing/late bars, causal pivots/FVG, series selection, doji, strict sweep, parent association, wick generation, EQ, fresh vs reused CISD, objective consumption/ties, directional risk/tick rounding, expiry and cutoff boundaries, attempt counting, permission loss, simultaneous profile conflicts, partial fills/cancel races, restart/replay, DST/holidays/rolls, SMT XOR and missing data. Golden fixtures for four lesson examples pending original chart verification; synthetic fixtures explicitly labeled. Solo labeling random hours with hidden future and prior labels; relabel randomized after ≥14 days; report intra-annotator agreement, adjudication and independent reviewers if available.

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

Revision history: v0.1 — initial scalping profile, formal causal rules, shared architecture, configurable daily permission, research and execution safeguards. Original chart/PDF verification, exact example replay, objective contract approval, broker fees and backtests remain outstanding. No existing specifications superseded or modified.
