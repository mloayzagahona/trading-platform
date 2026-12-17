# TTFM Entry Checklist Component – Specification

Draft v0.1 · December 15, 2026 · Java 25 / Spring Boot 4.x / TA4J / Maven · MNQ and MGC research

Source: TTrades, “A+ Entry Checklist – TTrades Fractal Model”, December 12, 2026.
Video: https://www.youtube.com/watch?v=1JfdwTu-XUI
Official lesson: https://ttrades.com/a-entry-checklist-ttrades-fractal-model/
Presentation: https://ttrades.com/wp-content/uploads/2026/12/TTrades-A-Checklist.pdf

**Status:** Proposed / research-only / BACKTEST_ONLY for the POC. The preceding analysis inspected the complete timestamped YouTube transcript, official lesson and presentation text. The original moving chart examples were not independently played or visually verified. Source concepts (S) describe the educational method; engineering requirements (E) are proposed, testable contracts. Numeric defaults and execution policies are research hypotheses, not source-prescribed thresholds. No empirical edge is established.

**Dependencies:** TTFM 2027 v0.7, Fractal Model, Protected Swing v0.1, Point of Interest v0.1, optional SMT Divergence v0.1, Timeframe Profile, existing calendar/objective/risk/execution services. Integration target: Trading Platform POC v0.1. This is additive; no existing file or strategy baseline is superseded.

## 1. Purpose and scope

Specify a reusable entry policy that converts an eligible TTFM framework into an actionable, causally confirmed continuation candidate. The initial reversal CISD and the subsequent continuation CISD are distinct evidence events. The latter establishes the structural stop reference for the preferred A+ entry.

The framework owns directional bias, intraday reversal and a daily wick hypothesis. The entry component owns validation of aligned closure, initial CISD, new continuation, entry timing and candidate-level risk/room gates. It does not independently discover a daily bias, route orders or manage portfolios.

In scope: HTF C2/C3 alignment, causal LTF CISD association, fresh protected swing, POI interaction, optional SMT alternative, C4 continuation handling, displacement/timing quality, gap-open reference experiment, structural stop, objective room, Java contracts, state machine, risk handoff, replay and validation. The baseline uses fixed gross 2R; actual outcomes can differ.

Out of scope: separate directional strategy, live trading, broker connectivity in POC, position sizing, portfolio allocation, trailing exits, independent relative-strength strategy, LLM decisions, tuning against selected winning examples.

The restricted POC is one actual MNQ contract/run, local closed 1m OHLCV CSV, 4H/15m alignment, 4H wick confirmation, SMT OFF and simulator execution. Full-profile integration can later use MNQ/MGC, 1H/5m and optional other pairs subject to parent rules. No POC changes are mandatory merely because this spec exists.

## 2. Model overview

| Stage | Input | Output |
|---|---|---|
| Framework precondition | Valid daily bias, intraday reversal, confirmed wick generation | Eligible directional framework |
| 1. Alignment | Closed HTF C2 (C3 experimental), POI and EQ | Versioned closure plus expansion interval |
| 2. Initial CISD | Aligned LTF bars associated with closure extreme | Initial directional confirmation |
| 3. Fresh continuation | New LTF retracement, qualifying POI, new opposing-series break | Distinct continuation CISD and protected swing |
| 4. Entry evaluation | Fresh swing, time, executable reference, objective | Candidate with stop, 2R target and exclusive expiry |
| 5. Management handoff | Accepted intention and execution/risk events | Parent-managed bracket, fill and audit |

Source principle: prefer confirmation of a subsequent continuation, early within the expansion interval. A late C3 is not justification for chasing; a fresh C4 opportunity may be considered if context remains intact. Selected examples describe gap-open CISD and SMT alternatives, not a universal definition or mandatory filters.

```mermaid
flowchart TD
 A[Parent framework valid] --> B[Closed HTF alignment]
 B --> C[Initial LTF CISD associated with C2 extreme]
 C --> D[Observe expansion interval]
 D --> E{Qualifying continuation context?}
 E -->|No| D
 E -->|Yes| F[Fresh directional CISD and protected swing]
 F --> G{Time, EQ, objective and risk pass?}
 G -->|No| H[Reject or wait within eligible interval]
 G -->|Yes| I[Publish immutable entry candidate]
 I --> J[Parent risk and simulator]
 J --> K[Parent manages fill, stop and target]
 H --> L{Explicit C4 policy and valid parent?}
 L -->|Yes| D
 L -->|No| M[Expire]
```

Illustrative timeline (not historical prices):

```text
HTF:        | C1 |       C2          |              C3               |
LTF:                      low -> CISD-1    pullback to POI -> CISD-2
                         reversal swing                       new swing
Availability:                         ^ C2 close              ^ decision
Action:                                                         -> arm
```

A fresh entry is not a positional opening entry: the latter can rely on prior confirmation and enter without a new expansion-candle CISD. Both use the same detectors; neither can simultaneously own an entry order for the same instrument.

## 3. Configuration

Register a versioned STRICT_A_PLUS entry policy. Defaults below are proposed POC settings; the existing v0.7 continuation behavior remains untouched unless the new policy is explicitly selected. Global component enabled and parent policy selection must both be true.

| Parameter | Proposed baseline | Notes |
|---|---|---|
| enabled | false | Research opt-in |
| allowedClosureTypes | C2 | C3-only and C2/C3 variants |
| allowedPairs | 4H/15m for POC | Parent-approved pairs only |
| continuationWindow | C3_ONLY | C4-after-C2 and C4-after-C3 tested separately |
| requireFreshEntryCisd | true | Invariant for strict profile |
| requireProtectedSwing | true | Invariant |
| initialContext | PARENT_ALIGNED_POI_OR_EQ | Parent prerequisites not weakened |
| continuationContext | FVG_ONLY | Shared POI component; ANY_ELIGIBLE_POI experimental |
| smtMode | OFF | POC; CONTEXT_ONLY or POI_OR_SMT research |
| displacementPolicy | OBSERVE_ONLY | No numeric threshold in lesson |
| entryMode | CONTINUATION_STOP | Parent resting-stop semantics |
| maxElapsedFraction | 0.50 | Hypothesis; 0.25/0.75/disabled comparison |
| maxCandidateAgeBars | 0 | Disabled additional age cap; interval expiry always required |
| gapCisdMode | STANDARD | GAP_OPEN alternative disabled |
| relativeStrengthMode | OFF | Research adapter only |
| entryOffsetTicks | inherit parent (2 in POC) | Tick grid |
| stopBufferTicks | inherit parent (0 in v0.7) | At extreme with zero buffer; positive buffer variant |
| targetR / minRoomR | 2.0 / 2.0 gross | Parent may impose stricter gates |
| minimumStopTicks | parent instrument config | No arbitrary widening |
| maxAttempts | inherit parent | No extra attempts from C4 or policy switching |
| exitMode | FIXED_R | No runner or trailing baseline |

Illustrative configuration fragment (adapt property names to actual registry contracts; merge with parent, do not duplicate broker/simulator settings):

```yaml
trading:
  components:
    ttfm-entry-checklist:
      enabled: false
      specification-version: '0.1'
      policy: STRICT_A_PLUS
      allowed-closure-types: [C2]
      continuation-window: C3_ONLY
      require-fresh-entry-cisd: true
      require-protected-swing: true
      continuation-context: FVG_ONLY
      smt-mode: OFF
      displacement:
        mode: OBSERVE_ONLY
        atr-period: 14
      timing:
        max-elapsed-fraction: '0.50'
        max-candidate-age-bars: 0
      gap-cisd-mode: STANDARD
      relative-strength-mode: OFF
      entry:
        mode: CONTINUATION_STOP
        offset-ticks: INHERIT
      risk:
        stop-buffer-ticks: INHERIT
        target-r: '2.0'
        min-room-r: '2.0'
        room-basis: GROSS_PRICE
      management:
        mode: FIXED_R
  strategies:
    ttfm-2027:
      entry-policy: STRICT_A_PLUS
      profile: TTFM_2027_POC_FIXED_H4_M15
```

The fragment is intentionally inactive until enabled; a selected but disabled required provider is a startup error, not a silent fallback. For legacy runs keep the existing parent entry policy selection. Parent alignment configuration must agree with fresh-entry enforcement; incompatible C3/continuation combinations, SMT without synchronized feeds, gap modes without approved data/threshold policy, nonpositive risk, invalid tick metadata, unsupported timeframes or invalid decimal probabilities MUST fail validation. All parameters are immutable for a run and hashed with dependency versions and calendar version. One strategy policy owns an instrument/run; no automatic switch on rejection.

## 4. Definitions

Let closed eligible bar i have O_i,H_i,L_i,C_i, start/end, actual availableAt and stable ID. Decimal/tick arithmetic only. Define q=+1 for long and -1 for short; tick size t>0. Use the owning Fractal/Protected Swing/POI implementations rather than redefining their canonical evidence.

### 4.1 Framework, closure, EQ and expansion

Framework F = (instrument, sessionId, biasId, wickGenerationId, direction, validUntil, availableAt). A confirmed wick is provisional: do not infer the final session high/low.

| Formation | Long | Short | Expansion |
|---|---|---|---|
| C2 | L2 < L1 and C2.close > L1 | H2 > H1 and C2.close < H1 | C3 |
| C3 after failed C2 | C2.close < L1 and C3.close > max(O2,C2.close) | C2.close > H1 and C3.close < min(O2,C2.close) | C4 |

Notation C2.close avoids ambiguity between candle ID and close price. Strict comparisons follow v0.7 RECLAIM_SWEPT_BOUNDARY. Reject simultaneous opposing formations; parent resolves same-direction selection. C3 is an alternative, not a new definition.

Full-range EQ=(H+L)/2; the parent v0.7 FRACTAL_V06 policy includes special close-to-extreme handling for certain C2 candles. Do not silently change it; store EQ policy and reference candle. Use parent invalidation rules (closed hourly breach, equality allowed, wick-only breach logged), plus any separately approved local alignment validity rule. A C4-after-C2 window refers to continuation of the original alignment; C4-after-C3 refers to a newly confirmed C3 alignment. Never label either as a C4 daily-bias formation.

Timeframe ladder: 1W/4H, 1D/1H, 4H/15m, 1H/5m, 30m/3m, 15m/1m. Source also mentions monthly/daily; deferred until calendar and data support. Use only parent-supported pairs; POC fixed 4H/15m. Calendar interval boundaries determine candle membership, including DST and early closes.

### 4.2 Initial CISD

A directional close beyond the opposing series associated with the HTF alignment extreme. Delegate detection to Protected Swing component. Existing proposed rule: first opposite-series open is the reference; long close strictly above, short close strictly below. Equality and intrabar touch do not confirm. Series may start earlier than HTF alignment but associated confirmation MUST belong to that interval; association uses stable IDs and extreme occurrence time.

Record initialCisdId, series start/end, reference type, reference price, extreme bar IDs, direction, occurredAt, availableAt and alignmentId. Initial evidence may precede HTF close but must be available by decision. The setup is eligible only at max(parent readiness, alignment availability, initial CISD availability). No retrospective fill. If a late transport event changes the ordering, use availability timestamps rather than bar labels.

### 4.3 Fresh continuation and protected swing

Define expansion interval [start,end). Fresh evidence belongs to the same alignment and wick generation; its POI interaction starts at or after expansion start, after the context was selected/known, and no earlier than framework readiness in this strict baseline. Distinct continuation CISD must confirm after readiness, within the expansion interval, direction-matched, and strictly after initial CISD (logical event ordering if timestamps tie). It must be associated with the post-alignment retracement, not a duplicate of the initial opposing run.

Protected swing = confirmed extreme of that continuation leg, not a pivot requiring future bars. Long: minimum observed low of qualifying leg; short: maximum high. Component returns exact extreme and confirmation identity. Reject reuse of initial swing ID, initial CISD ID, unchanged opposing series or stale/invalidated context. A fresh swing need not be a higher low/lower high by an arbitrary extra threshold; inherited structure validity still applies. Strict newer extreme relationship is an optional test, not a source rule.

### 4.4 POI and SMT

Initial location uses the parent alignment FVG/EQ policy. Continuation location uses a separate causal selection from PointOfInterestComponent. Baseline FVG_ONLY accepts only directional known FVG with valid interaction and associated continuation confirmation. Bullish FVG [H1,L3] if H1<L3; bearish [H3,L1] if H3<L1, available at third close. Never use a partially formed gap to validate an earlier retracement.

ANY_ELIGIBLE_POI may use the component ranking FVG, internal swing, CISD retest; do not make these equally reliable by assumption. The POI provider may confirm the same fresh CISD as the protected swing; evidence reuse across providers is allowed and explicitly audited, not a third CISD requirement. If POI lifecycle refreshes on new protected swing, first freeze the confirmed interaction/association in the candidate under the prior context generation; refresh is for future candidates. Do not discard a just-confirmed candidate solely because its own confirmation created a new generation. Parent invalidation and consumed context still cancel it as specified.

The transcript describes waiting for POI or valid SMT. Implement OFF/CONTEXT_ONLY/POI_OR_SMT as distinct policies. In POI_OR_SMT, valid matched divergence can supply alternative retracement context, not substitute for continuation CISD or protected swing. SMT must be directional, causal, associated with matched retracement extremes, within configured staleness and available by evaluation. Distinguish PRESENT, NONE, UNAVAILABLE and NOT_EVALUATED; missing required correlation data fails closed, except a valid independent POI suffices in OR mode. The SMT example at 9:55–10:13 is context-specific; do not infer universal divergence polarity from it. Delegate to SMT v0.1.

### 4.5 Displacement, consolidation, timing and gap reference

Source prefers strong reversal/displacement and cautious timing; no calibrated quantitative rule is given. Baseline OBSERVE_ONLY records features without blocking.

- Displacement body = q*(C-O); normalized by prior closed ATR(14) if positive and warmed up. Research threshold body/ATR >= 1.0.
- V-shape latency = count of completed LTF intervals from extreme bar to confirming close; proposed <=3 bars. Measure causally, no future leg.
- Consolidation = (max H - min L) over prior N=5 closed LTF bars divided by prior ATR, and mean adjacent range overlap / min(range_i,range_j) for positive ranges. Research rule low range ratio and high overlap; freeze thresholds before holdout (e.g. <1.5 and >=0.6). Undefined features are missing, not zeros.
- Elapsed fraction = (decisionTime-expansionStart)/(expansionEnd-expansionStart), calendar-aware and nonnegative. Compare <= maxElapsedFraction, but always require decisionTime<end. For a resting order, actual fill must occur before exclusive expiry; baseline time cutoff is also included in expiry as described in §5.4. Open distance = abs(plannedEntry-expansionOpen)/prior ATR; log only. Expansion open becomes available only on first observed base bar/quote; no knowledge before then.
- Gap-open CISD: reference original transcript at 6:40. STANDARD uses ordinary first-series-open. GAP_OPEN experimental takes the opening price of first eligible bar after a real session boundary gap, provided direction-compatible break and relevance to the alignment extreme are explicitly established. Proposed gap size >= prior ATR (one ATR), calculated from preceding tradable close versus actual next open. Missing bars are never deemed gaps. Do not activate until exact gap semantics and association fixtures reviewed; record both references.
- Relative strength: OFF in POC. Later research compares synchronized, direction-normalized return over frozen closed-bar window on preselected correlated instruments, e.g. MNQ/MES/MYM proxies with validated contracts. Rank weaker for shorts / stronger for longs, deterministic tie-break and missing-feed policy; not a source-derived formula. Selection must occur before entry and respect the parent portfolio policy.

### 4.6 Risk and objective room

Let entry E, protected extreme P, stop S=P-q*b*t for buffer b>=0. Resting stop entry E is confirmation high + offset*t for long, confirmation low - offset*t for short. Round entries outward (buy ceil/sell floor) and structural stops outward (long floor/short ceil); validated OHLC already tick aligned.

D=q*(E-S)>0; W=q*(O-E)>0 for nearest eligible unconsumed objective O; roomR=W/D. Require W >= max(targetR,minRoomR)*D before rounding. Gross target T=E+q*targetR*D, rounded away from entry to tick grid; require rounded target not beyond objective. Reject missing/nonpositive objective, risk outside parent bounds or any parent veto. Use multiplication for exact threshold comparisons, display ratio with explicit rounding. Recompute target and actual risk at fill; never rewrite history to avoid a losing trade.

## 5. Stage requirements

All EARS requirements below are proposed normative software contracts. S labels in references identify educational motivation, not endorsement of implementation details.

### 5.1 Stage 1 – Parent framework and HTF alignment

- AEC-001 (ubiquitous): The component MUST consume, not independently override, parent bias, intraday reversal, wick generation, calendar and directional validity. No eligible framework means WAIT or EXPIRED.
- AEC-002 (event-driven): WHEN a completed aligned HTF closure becomes available, IF the framework is valid and closure type/POI-or-EQ policy qualifies, the component SHALL bind immutable alignment, EQ and expansion interval. No incomplete/truncated pattern bars.
- AEC-003 (unwanted): IF evidence is missing, cross-instrument, stale, contradictory or unknown to logical time, the component SHALL reject that event and record the reason; if recoverable, wait without advancing state.
- AEC-004: The component SHALL observe the active pair selected by parent. Pair escalation or wick-generation invalidation cancels outstanding unfilled candidate and requires new alignment evidence; no transfer of a stale continuation.

### 5.2 Stage 2 – Initial confirmation

- AEC-005: WHEN an eligible directional LTF CISD is associated with the alignment extreme and available, the component SHALL attach the initial evidence and derive readiness=max(framework,alignment,CISD availability). Buffer causal prior evidence; never backdate readiness.
- AEC-006: IF the initial CISD is absent, direction-mismatched or invalidated, the component SHALL not emit a continuation candidate. A wick through the reference is not a completed close.
- AEC-007: WHERE the experimental gap policy is enabled and all configured session gap guards pass, the detector SHALL emit a gap-reference CISD distinct from standard reference; same initial evidence validity still applies. This variant is blocked pending fixture approval and cannot silently override standard CISD.

### 5.3 Stage 3 – Fresh continuation

- AEC-008: WHILE readiness is valid within the permitted expansion interval, the component SHALL await a qualifying retracement into a selected POI (or SMT alternative when enabled) and a new directional LTF CISD linked to that interaction.
- AEC-009: WHEN a fresh continuation CISD confirms a new protected swing, the component SHALL bind new event/swing IDs, associated context, leg/series IDs and generation, verifying they are distinct from initial evidence.
- AEC-010: IF the new swing breaches invalidation, POI is incompatible/expired, or initial swing/series is reused, the component SHALL reject the candidate. No optional context waives fresh-entry evidence.
- AEC-011: WHERE quality filters are enabled, the component SHALL apply only versioned thresholds based on causal closed bars. With OBSERVE_ONLY, record feature values or unavailability without changing decisions.
- AEC-012: IF a C3 candidate is too late or expires, the component SHALL not chase it. WHERE C4_AFTER_C2 is explicitly enabled, parent approves and no fill has occurred, reevaluate in the immediately following consecutive eligible C4 with fresh context and CISD. Prior alignment and original objective/EQ must remain valid; no new attempts entitlement. Where C3 closure alignment is enabled, its own C4 interval follows that closure, not a recycled candidate. These policies are independently tested.

### 5.4 Stage 4 – Entry, risk, expiry

- AEC-013: WHEN continuation evidence passes, the component SHALL compute directionally correct tick-aligned entry, stop and gross fixed-R target, validate minimum/maximum risk and nearest unconsumed parent objective-room; reject if any gate fails.
- AEC-014: The component SHALL compute validUntil as the earliest of expansion end, parent expiry, entry cutoff, actual session close, additional candidate-age expiry (if enabled) and configured timing deadline. For max fraction f, deadline=start+f*(end-start). A decision exactly at deadline is allowed only if an executable order can exist before expiry; strict POC requires decisionTime<validUntil, so equality rejects. With f disabled, ignore the additional deadline. No live order after expiry.
- AEC-015: WHEN all gates pass, the component SHALL publish one immutable CandidateReady event with stable setup ID and expiry. Duplicate input/event or replay restart SHALL not duplicate intentions. Parent risk and simulator own whether an order is accepted.
- AEC-016: IF objective is consumed, context invalidates, parent generation changes, deadline expires or parent veto arrives before fill, the component SHALL emit a cancellation/invalidation intent as applicable. Existing fills take precedence over later close-based cancellation and remain in audit history.
- AEC-017: WHEN actual fill is reported, parent SHALL recompute actual-fill risk, rounded target and objective-room. Failed fill-time validation is a recorded trade and controlled flatten request, not a deleted entry. Maintain protection until flat; component never submits broker orders.
- AEC-018: One pending entry/position per instrument across policies; attempts increment once on first fill, not candidate creation or submission. Parent limits, retry/cutoff and reconciliation guards cannot be relaxed by this policy.

### 5.5 Stage 5 – Exit and observability

- AEC-019: WHERE fixed-R management is selected, the owning strategy SHALL retain structural initial stop and target based on actual fill, while maintaining calendar exits and higher-priority safety controls. No trailing/runner/live logic in baseline.
- AEC-020: The component SHALL expose decision outcome, ordered reasons, evidence IDs, timestamps, configuration hash, source-event lineage and measured quality features. In replay the same immutable input/config MUST produce identical candidate IDs and decisions.
- AEC-021: IF warm-up history, calendar metadata, data quality or required provider is invalid, the component SHALL fail closed; do not synthesize bars, silently infer objectives or bypass unavailable evidence.
- AEC-022: WHERE the feature is disabled or another parent policy is selected, integration SHALL preserve old policy decisions and results on the same data/configuration. Do not change v0.7 behavior or positional semantics.

## 6. State machine

State is keyed by instrument, session, bias/wick/alignment generation, parent profile and config hash. Candidate lifecycle is separate from execution lifecycle.

| From | Event / guard | To / output |
|---|---|---|
| IDLE | valid framework | WAIT_ALIGNMENT |
| WAIT_ALIGNMENT | eligible closed alignment | WAIT_INITIAL_CISD |
| WAIT_INITIAL_CISD | matching initial event available | WAIT_CONTINUATION |
| WAIT_CONTINUATION | valid fresh context and swing | EVALUATE_CANDIDATE |
| EVALUATE_CANDIDATE | risk/time/quality gate passes | CANDIDATE_READY |
| EVALUATE_CANDIDATE | recoverable failure with time remaining | WAIT_CONTINUATION; log rejection |
| EVALUATE_CANDIDATE | terminal failure | EXPIRED |
| CANDIDATE_READY | parent accepts or declines | ORDER_PENDING or WAIT_CONTINUATION/EXPIRED |
| ORDER_PENDING | first fill | FILLED; parent owns trade management |
| ORDER_PENDING | invalidation/expiry | CANCEL_PENDING; emit one cancel |
| CANCEL_PENDING | fill before cancel acknowledgement | FILLED; protect and reconcile |
| CANCEL_PENDING | cancel acknowledged, flat | WAIT_CONTINUATION or EXPIRED per parent |
| WAIT_CONTINUATION | C3 expires; permitted C4 retry | WAIT_CONTINUATION with new interval ID |
| Any unfilled state | parent invalidated/session ended | EXPIRED or CANCEL_PENDING if pending order |
| FILLED | parent reports flat | DONE (parent decides retry) |
| DONE / EXPIRED | new eligible parent generation, reconciled flat | IDLE |

Any stale/out-of-order event is rejected or buffered under shared replay policy. An order rejection/timeout does not authorize immediate resubmission; reconciliation is required. A candidateId includes interval and distinct evidence IDs; order idempotency key is parent-owned. Same-timestamp order: resolve earlier executable fills and protection first, then closure-based invalidations and completed-bar detector output, then new candidate evaluation. Same-time ambiguity in bar-only model follows simulator conservatism; never retroactively arm against a bar whose high/low is already known.

## 7. Implementation outline (TA4J)

```mermaid
flowchart LR
 P[TtfmStrategyEngine] --> A[EntryPolicy registry]
 A --> E[TtfmEntryChecklistComponent]
 F[FractalModel detector] --> E
 W[Parent wick and bias service] --> E
 S[ProtectedSwing detector] --> E
 Z[POI provider] --> E
 M[Optional SMT context] --> E
 T[Timeframe/calendar provider] --> E
 O[Liquidity objective service] --> E
 E --> R[Risk evaluator]
 R --> X[Execution simulator]
 E --> J[Decision journal]
 X --> J
```

Component is a strategy-side entry evaluator (POC-C04), not another TA detector. POC-C02 supplies immutable closed-bar evidence, C03 validates plugin dependencies, C05 owns event time and simulation, C06 consumes decisions. No direct dependency from detector to strategy or simulator. Proposed module package: com.melg.trading.strategy.ttfm.entry; shared event/value contracts in existing trading-core; adapter for selected TA4J version. Java 25/Spring Boot 4.x/Maven; do not introduce a second indicator stack.

| Contract | Responsibility |
|---|---|
| TtfmEntryChecklistConfig | Immutable validated policy |
| EntryChecklistContext | Parent context, causal evidence and event clock |
| InitialCisdBinder | Match aligned extreme and initial confirmation |
| ContinuationEvidenceBinder | Match retracement + new CISD + protected swing |
| EntryTimingRule | Actual phase window and expiry |
| DisplacementQualityEvaluator | Causal optional features |
| EntryCandidateFactory | Tick-aligned reference and risk handoff |
| EntryChecklistDecision | Immutable audit result |
| TtfmEntryChecklistComponent | EntryPolicy implementation and deterministic state |
| Existing Risk/Execution adapters | Acceptance, fill, protective bracket, reconciliation |

Illustrative Java signatures (not compiled production code; adapt existing shared domain types, avoid parallel event classes):

```java
public enum EntryChecklistState {
    IDLE, WAIT_ALIGNMENT, WAIT_INITIAL_CISD, WAIT_CONTINUATION,
    EVALUATE_CANDIDATE, CANDIDATE_READY, ORDER_PENDING,
    CANCEL_PENDING, FILLED, DONE, EXPIRED
}
public enum ChecklistOutcome { WAIT, READY, REJECTED, EXPIRED, INVALIDATED }
public enum ReferenceType { SERIES_FIRST_OPEN, SESSION_GAP_OPEN }
public record ChecklistEvidence(
    String biasId, String wickGenerationId, String alignmentId,
    String initialCisdId, String continuationCisdId,
    String protectedSwingId, String contextId, String objectiveId,
    String expansionIntervalId, Instant availableAt) {}
public record ChecklistCandidate(
    String candidateId, String instrument, Direction direction,
    TimeframePair pair, ChecklistEvidence evidence,
    BigDecimal proposedEntry, BigDecimal structuralStop,
    BigDecimal grossTarget, BigDecimal availableRoomR,
    Instant decisionAt, Instant validUntil, String configHash) {}
public record EntryChecklistDecision(
    String decisionId, EntryChecklistState previousState,
    EntryChecklistState nextState, ChecklistOutcome outcome,
    Optional<ChecklistCandidate> candidate,
    List<String> reasonCodes, Instant decisionAt) {
    public EntryChecklistDecision {
        reasonCodes = List.copyOf(reasonCodes);
    }
}
public interface TtfmEntryChecklistPolicy {
    EntryChecklistDecision onEvent(EntryChecklistContext context,
                                    EntryChecklistStateSnapshot state);
}
```

Pure decision function returns next-state snapshot or deterministic transition event via existing parent contract; caller persists and applies transitions atomically. Rejected/wait outcomes never contain new entry intentions; previously emitted candidate ID may appear in audit as reference. Use immutable defensive copies, explicit nullability and validated records. Map reason codes to shared decision taxonomy: NO_FRAMEWORK, ALIGNMENT_NOT_READY, INITIAL_CISD_MISSING, INITIAL_CISD_UNASSOCIATED, POI_NOT_AVAILABLE, POI_NOT_TOUCHED, SMT_UNAVAILABLE, NO_FRESH_CISD, REUSED_SWING, INVALID_SWING, DISPLACEMENT_FILTER, LATE_ENTRY, OBJECTIVE_MISSING, OBJECTIVE_CONSUMED, INSUFFICIENT_ROOM, RISK_OUT_OF_BOUNDS, EXPIRED, PARENT_VETO, DUPLICATE_EVENT, DATA_GAP.

TA4J: use closed BarSeries aggregations from replay coordinator for 1m/15m/4H and parent daily/1H; DecimalNum or exact tick adapter. ATR implementation/version/warm-up frozen in manifest; no double conversion for pricing. Evaluate against explicit availableAt, not system wall-clock. Deterministic ID hash includes instrument, contract, session, strategy/profile, alignment, interval, initial and continuation evidence IDs, swing/context/objective IDs, config hash. Store canonical event order and distinguish occurrence/availability timestamps. When input is missing, invalidate dependent features; no forward fill of actual tradable prices. Version state/schema for restart/replay.

POC uses local immutable JSON/CSV journal and in-memory state; full engine may persist PostgreSQL with idempotent keys. Observability: counters for observed alignment, initial CISD, fresh swing, reasons, timing buckets, candidate, fill, cancellation, invalidation; timers for evaluation; no high-cardinality instrument+setup ID labels (IDs only in structured journal); optional Grafana later. No production runtime/API changes required in this document.

## 8. Relationship to TTFM and existing specifications

| Existing contract | Integration |
|---|---|
| TTFM 2027 v0.7 | Parent owns daily bias/wick, pair selection, objective/risk; new policy opts into distinct fresh continuation evidence |
| FractalModelComponent | C2/C3 detector and EQ reference; no reimplementation |
| ProtectedSwingComponent | Initial vs fresh continuation role on existing events; same detector and invalidation semantics |
| PointOfInterestComponent | Context selection/interaction, confirmation lifecycle; FVG-only strict arm |
| SmtDivergenceComponent | Optional context alternative after synchronized data validation; not required by strict POC |
| PositionalEntryComponent | Independent opening policy; mutually exclusive order ownership; comparison experiment only |
| TimeframeProfileComponent / TradingSessionComponent | Parent calendar/pair eligibility, truncated intervals, deadline |
| StrategyOrchestrator | Policy binding, candidate conflict/risk arbitration |
| TradingPlatform-POC v0.1 | Backtest-only, fixed H4/M15, SMT OFF, local CSV; opt-in stricter profile |

Suggested future TTFM v0.8 integration is a new versioned profile, not a silent edit: requireFreshEntryCisd=true, require fresh swing and FVG interaction; keep other v0.7 controls. C2-only, early timing and gross 2R baseline are a deliberately narrower experiment. Compare against unchanged v0.7, then separately against positional entry on overlapping opportunities. Wider 1H/5m pair inherits parent selection and causal upward fallback; no downward fallback to 1m solely to obtain a signal. C4 in this document is local HTF continuation, not permission to enable daily C4 bias. A gap reference requires a Protected Swing adapter/contract change reviewed separately, and relative strength belongs to optional parent selection. No existing specs were modified.

## 9. Decisions and open items

| ID | Decision / uncertainty | Initial resolution |
|---|---|---|
| D01 | Fresh CISD vs reused alignment CISD | Require fresh for strict policy, preserve legacy |
| D02 | Series boundary/doji/interleaving | Inherit versioned Protected Swing policy; freeze unresolved small-interleave definition before any result |
| D03 | C2/C3 closure | C2-only baseline; C3-to-C4 arm |
| D04 | C4 continuation of C2 | Disabled; explicit immediate next interval arm with parent authorization |
| D05 | Initial HTF location | Parent POI/EQ gate; source POI preference not mandatory universal |
| D06 | New continuation context | FVG-only; POI hierarchy and SMT alternatives separate |
| D07 | Entry near open | 50% time cutoff proposed; compare 25%, 75%, none |
| D08 | Displacement/V-shape | Observe; thresholds and consolidation filter research |
| D09 | Large gap opening | Standard reference; gap-open arm blocked until labeled fixtures/threshold frozen |
| D10 | Relative strength | OFF; later synchronized feed and selection policy |
| D11 | Structural stop | Parent buffer and min/max bounds; no arbitrary tightening |
| D12 | Objective | Parent nearest valid objective; determine whether daily FVG edge target is approved candidate type; do not expand objective pool silently |
| D13 | Reward/risk | Gross 2R, net realized metrics; cost-adjusted target only separate arm |
| D14 | Entry mechanics | Resting stop parent baseline; market-next-open separate arm |
| D15 | Timing expiry | Exclusive earliest deadline and actual fill guard |
| D16 | Data | POC one actual MNQ contract; MGC and matched feeds deferred |
| D17 | Evidence lineage | Separate initial/continuation/POI IDs with causal availability; same fresh CISD can confirm both POI and swing |
| D18 | Deployment | Disabled by default; POC simulator only, no live implementation |

Open source questions: exact CISD grouping in discretionary consolidations; gap threshold and gap open association; whether POI-free continuation with absent lower FVG is genuinely acceptable in strict checklist; precise EQ rule for C4; timing threshold for “early”; relative-strength comparison window; target equality handling at liquidity objectives. Resolve through annotated examples and preregistered contracts. Do not infer thresholds or all outcomes from presenter-selected examples.

## 10. Test and validation plan

### 10.1 Deterministic fixtures and EARS acceptance

All fixtures synthetic unless annotated source data is independently obtained. Given/When/Then cases below map requirements to acceptance checks. Unit tests with JUnit 5, parameterized long/short mirrors, Mockito only at integration boundaries; no mock data in empirical backtests.

| Test | Given / When / Then | Requirement |
|---|---|---|
| TC01 | No valid framework / valid-looking pattern / no candidate | AEC-001 |
| TC02 | Eligible C2 at closed boundary / initial pattern arrives / bind alignment only after close | AEC-002 |
| TC03 | Sweep with equal reclaim close / detector evaluates / no C2 | AEC-002,003 |
| TC04 | Opposite or late evidence / evaluate / reject with reason | AEC-003,005 |
| TC05 | Pair escalation / stale 5m candidate exists / cancel and rebind on new pair | AEC-004 |
| TC06 | Initial CISD before C2 close / close becomes available / readiness at later time, no historical order | AEC-005 |
| TC07 | Initial reference wick cross without close / evaluate / WAIT | AEC-006 |
| TC08 | Gap-open mode selected without approved fixture policy / startup / fail validation | AEC-007,021 |
| TC09 | FVG not available until third close / earlier retracement / no retrospective qualification | AEC-008 |
| TC10 | Matching directional new continuation in C3 / all gates pass / candidate with distinct IDs | AEC-008,009,013,015 |
| TC11 | Same initial CISD/swing reused / attempt / reject REUSED_SWING or NO_FRESH_CISD | AEC-009,010 |
| TC12 | Valid SMT but no new swing / attempt / no entry | AEC-008,010 |
| TC13 | SMT feed unavailable and no POI in OR mode / evaluate / wait or reject, not confirmed | AEC-008 |
| TC14 | POI refresh caused by its confirming swing / fresh evidence valid / one candidate, not self-invalidated | AEC-009,010 |
| TC15 | Missing ATR in OBSERVE_ONLY / valid setup / no quality veto, record missing | AEC-011 |
| TC16 | Quality gate enabled but ATR missing / evaluate / fail closed for required feature | AEC-011,021 |
| TC17 | Late C3 / strict mode / reject; C4 disabled | AEC-012,014 |
| TC18 | C4-after-C2 enabled, parent valid, no fill / new valid C4 continuation / fresh candidate only | AEC-012 |
| TC19 | C3 closure alternative / C4 fresh event / valid only if distinct alignment permitted | AEC-012 |
| TC20 | Stop on wrong side or below minimum risk / evaluate / rejection, no widening | AEC-013 |
| TC21 | Objective room exactly 2R, tick-aligned target / evaluate / pass subject to other gates | AEC-013 |
| TC22 | Nonaligned rounded target exceeds objective / evaluate / reject | AEC-013 |
| TC23 | Decision at exclusive deadline / evaluate / reject | AEC-014 |
| TC24 | Pending entry expires or objective touched pre-fill / parent cancel / no new order | AEC-016 |
| TC25 | Fill arrives before cancel acknowledgement / process / protective bracket and actual fill retained | AEC-016,017 |
| TC26 | Gap/slippage makes actual room insufficient / fill report / log actual trade and flatten request | AEC-017 |
| TC27 | Repeat identical evidence/restart / replay / same candidate ID, no duplicate | AEC-015,020 |
| TC28 | Parent already has pending positional entry / candidate ready / parent veto | AEC-018 |
| TC29 | Fixed 2R and structural stop / same bar ambiguous / simulator stop-first | AEC-019 |
| TC30 | Missing base bar, early close/truncated HTF / replay / fail or exclude according to parent | AEC-021 |
| TC31 | Legacy profile selected / run same fixture / identical old decisions | AEC-022 |
| TC32 | Mirrored short setup / valid continuation / symmetric risk and target math | AEC-008,013 |
| TC33 | Parent wick generation invalidated / pending order / cancel and never reuse generation | AEC-004,016 |
| TC34 | Fresh continuation evidence exists before readiness / late aligned event / strict mode does not reuse earlier continuation | AEC-005,008 |

Fixture example (hypothetical tick size 0.25, offsets inherited: 2 ticks, buffer 0): bullish completed H4 C1 L=24970; C2 L=24960 and close=24995 reclaims C1. Initial 15m CISD aligned with C2; C3 opening occurs after C2 close. Prior known bullish FVG [24984,24990] is selected; C3 retracement reaches 24986. Fresh opposing-series break confirms a new protected low 24986, confirmation high 25000. Planned buy stop 25000.50; stop 24986; risk 14.50; gross target 25029.50; objective 25040; room 39.50/14.50 ≈2.724. Gates pass only when the parent, timing and provider evidence pass. Objective 25025 rejects. If actual fill 25010, risk 24 and objective room 30/24=1.25; record fill then request exit per parent. Short mirror around fixed price anchor yields identical distances. These are synthetic values, not trading signals.

### 10.2 Source fixtures and conformance

| Fixture | Video segment | Annotation task |
|---|---|---|
| SF01 | 0:20–2:52 | HTF closure, initial CISD, fresh continuation, stop and target |
| SF02 | 3:03–5:46 | Late 4H C3; next-candle continuation, record phase and EQ |
| SF03 | 5:47–8:50 | Bearish relative weakness, gap-open reference, standard alternative |
| SF04 | 8:55–11:11 | 15m/1m, no trusted SMT or POI then FVG interaction |
| SF05 | 11:15–13:05 | Daily/1H, consolidation and equal-high uncertainty, later continuation |
| SF06 | 13:14 | C3 closure alignment variant |

Acquire independently verified instrument, contract, calendar, date and actual OHLCV chart data before asserting fixture reproduction. Annotate IDs, exact close boundaries, POI ranges and timestamps by two reviewers; record disagreement/unknowns. Transcript does not supply complete chart prices or trade dates; no invented historical bars. Treat examples as semantic conformance, not performance observations. Source diagrams are reference material and are not reproduced here.

### 10.3 Backtesting experiments

All arms compare with EXP-01 or strict reference EXP-02 as stated; change one variable at a time. Same data, session rules, cost model and eligibility definitions except named factor. If variant needs additional data use matched sample and label separately. Do not optimize a selected holdout.

| ID | Experiment | Hypothesis |
|---|---|---|
| EXP-01 | Existing v0.7 POC baseline | Control, no strict new policy |
| EXP-02 | Strict A+ fresh CISD + FVG, fixed pair, 50% cutoff | Preferred continuation hypothesis |
| EXP-03 | EXP-02 but allow reuse of initial CISD via legacy policy | Isolate confirmation effect; not strict A+ |
| EXP-04 | EXP-02 with ANY_ELIGIBLE_POI | Broader contexts change frequency/quality |
| EXP-05 | EXP-02 with displacement threshold >=1 ATR | Stronger reversal feature |
| EXP-06 | EXP-02 with V-shape <=3 bars | Faster reversal |
| EXP-07 | EXP-02 with 25% maximum phase | Earlier timing |
| EXP-08 | EXP-02 with 75% / separately disabled cutoff | Timing sensitivity |
| EXP-09 | EXP-02 with C4_AFTER_C2 permissive | Salvage late C3 without chasing |
| EXP-10 | EXP-02 with C3 alignment targeting C4 | Alternative formation |
| EXP-11 | EXP-02 with POI_OR_SMT | Context alternative on matched feeds |
| EXP-12 | EXP-02 with context-only SMT stratification | Diagnostic, not gating |
| EXP-13 | EXP-02 with approved gap-open CISD reference | Gap-specific effect, blocked pending fixture approval |
| EXP-14 | EXP-02 with relative-strength selection | Selection effect, deferred multi-instrument |
| EXP-15 | Fixed 1H/5m versus fixed 4H/15m | Fractal pair comparison with identical eligible periods |
| EXP-16 | Next-eligible-open market entry vs resting stop | Fill sensitivity, no same-bar fill |
| EXP-17 | Positional opening policy versus strict continuation | Earlier exposure vs confirmation |
| EXP-18 | EXP-02 with HTF objective exit rather than fixed 2R | Exit hypothesis |
| EXP-19 | EXP-02 with consolidation filter (frozen) | Avoid low-quality ranges |
| EXP-20 | EXP-02 with positive stop buffer and separately cost-stressed assumptions | Robustness to execution |

For EXP-03 legacy comparison retain same temporal/risk gates where feasible and disclose any behavior that cannot be isolated. EXP-08 and EXP-20 subarms must be registered separately. The displacement, consolidation and V-shape rules are proposals. Full multi-instrument experiments are blocked in restricted single-contract POC.

### 10.4 Metrics and statistical safeguards

- Report candidate count, eligible framework opportunities, conversions per stage, rejection distribution, initial-to-continuation latency, phase of fill, overlap with baseline, MAE/MFE, exposure, stop distance, target room, trades/session, gross/net R, expectancy, profit factor, win/loss/timed-exit distribution, drawdown and risk-adjusted measures.
- Use all eligible opportunities including no-trade days and rejected candidates; do not compare only winning examples. Pair by session, instrument and parent generation to measure selection effects. Separate exposure/turnover effects from per-trade expectancy.
- Sequential train/validation/untouched test, at least one rolling or expanding walk-forward split; purge overlap of trade/feature windows and embargo as appropriate. Calendar-aware expiry, exact actual contracts; no adjusted-price fills. Freeze parameters before holdout, keep versioned manifests and report tested universe and every attempted arm. Account for multiple comparisons using preregistered primary comparisons and independent replication or adjusted inference.
- Dependency-aware session/week block bootstrap confidence intervals, regime/time-of-day strata and instrument-specific cost sensitivity. Small samples are inconclusive. Estimate effective sample size rather than treating correlated trades as independent.
- Example precision planning only: hypothetical independent standard deviation 1.5R, 95% mean CI half-width 0.10R requires about 865 observations; dependence increases need. No profitability claim from four demos.
- Unit/integration architecture tests (JUnit 5, Mockito where appropriate, ArchUnit, Maven Enforcer, JaCoCo >=80% coverage target; all critical gate branches tested). Deterministic SHA-256 result/manifest comparison on repeated immutable inputs. Regression baseline independent of feature opt-in.
- POC acceptance: reproducible local single-contract run, all safety fixtures pass, exact order/decision audit, zero unresolved critical lookahead/order defects. Experimental results may be negative; report them. Future paper gate requires positive untouched OOS net expectancy with dependence-aware uncertainty, sufficient independent opportunities, cost stress robustness and reconciled simulator/real feed. Live enablement outside POC and requires separate authorization/risk approval.

## 11. Cost model

Shared simulator cost model; no additional execution service in the component. For positive initial risk distance D, reward distance W, tick size t, cash tick value v, quantity Q integer:

```text
RiskCash        = Q * (D / t) * v
RewardCash      = Q * (W / t) * v
GrossRoomR      = W / D
EstimatedNetRR  = (RewardCash - K_win) / (RiskCash + K_loss)
RealizedNetR    = (signed realized gross P&L - actual costs) / initial actual-fill risk cash
BreakEvenP      = (1 + c) / 3  # only fixed +2R/-1R, constant cost c in R
```

Use effective-dated actual contract metadata, exchange/regulatory/commission fees, estimated spread and slippage. Avoid double counting costs already embedded in executable fills. Base, low/stressed scenarios; report results by risk ticks and session. For gross 2R with equal 0.05R costs: breakeven 35% and nominal net reward/risk (2-0.05)/(1+0.05)≈1.857. Gross 2R cannot satisfy a net 2R threshold when costs are positive; separate cost-adjusted target arm (2.15R gross at symmetric 0.05R, subject to objective), never adjust stop to manufacture room. Actual stop losses may exceed -1R, timed exits may produce other outcomes, so use realized distribution.

Simulation: causal resting stop armed only after decision. First eligible base bar starts at/after available order time and before exclusive expiry; buy fill max(open,stopTrigger), sell min(open,stopTrigger) on touch plus configured adverse slippage. For next-open market experiment fill next eligible base open strictly after decision (or same timestamp boundary only if event sequence proves it starts after decision; use simulator contract). No historical confirmation-bar fill. Protective stop gap fills first executable price, not guaranteed stop; same-bar stop/target ambiguity stop-first unless finer data resolves; entry bar target credited only with established post-entry ordering, stop charged conservatively if touched. Existing POC trade-price proxy spread model and latency assumptions documented in manifest. Use actual contract prices, no hidden future roll data; truncated bars excluded from pattern detection but risk monitoring continues. At session end, parent flatten/calendar policy; unclosed position at end-of-data flagged, not fabricated exit. No live orders in POC.

## 12. Non-goals

- No standalone trading strategy or replacement of existing Fractal Model, CISD, Protected Swing, POI, SMT or Positional Entry detectors.
- No guaranteed trend continuation, exact stop fill, win rate or profitability.
- No assumption all reversals are actionable or initial CISD suffices for strict continuation policy.
- No discretionary overrides, late entry chase, retroactive orders, fake missing bars, future extrema or stop tightening to improve reported R.
- No automatic C4 retry, gap handling, relative-strength selection, alternate timeframe or SMT requirement when disabled.
- No mandatory migration of existing TTFM v0.7 configuration; no spec v0.8 file created here.
- No live trading, IBKR connection, LLM runtime, portfolio decisions, additional database or cloud dependency in restricted POC.
- No production Java implementation included; proposed signatures require compilation against shared contracts and chosen TA4J version.

## 13. Source references

Primary source: TTrades video [A+ Entry Checklist](https://youtu.be/1JfdwTu-XUI), official written [lesson](https://ttrades.com/a-entry-checklist-ttrades-fractal-model/) and [presentation PDF](https://ttrades.com/wp-content/uploads/2026/12/TTrades-A-Checklist.pdf). Prior turn retrieved complete YouTube transcript directly through Show transcript. Exact chart frames were not independently verified. Timestamps are approximate auto-caption positions.

| Source time | Topic |
|---|---|
| [0:20](https://youtu.be/1JfdwTu-XUI?t=20) | Entry checklist |
| [0:35](https://youtu.be/1JfdwTu-XUI?t=35) | C2 and EQ |
| [0:51](https://youtu.be/1JfdwTu-XUI?t=51) | Initial CISD and displacement |
| [1:22](https://youtu.be/1JfdwTu-XUI?t=82) | New continuation protected swing |
| [1:39](https://youtu.be/1JfdwTu-XUI?t=99) | Stop and 2R |
| [2:06](https://youtu.be/1JfdwTu-XUI?t=126) | Framework prerequisites |
| [3:03](https://youtu.be/1JfdwTu-XUI?t=183) | Example 1 |
| [4:25](https://youtu.be/1JfdwTu-XUI?t=265) | Avoid entry after expansion |
| [5:21](https://youtu.be/1JfdwTu-XUI?t=321) | C4 exception |
| [5:47](https://youtu.be/1JfdwTu-XUI?t=347) | Example 2 |
| [6:40](https://youtu.be/1JfdwTu-XUI?t=400) | Opening-gap reference |
| [8:55](https://youtu.be/1JfdwTu-XUI?t=535) | Example 3 |
| [10:23](https://youtu.be/1JfdwTu-XUI?t=623) | POI or SMT context |
| [11:15](https://youtu.be/1JfdwTu-XUI?t=675) | Example 4 |
| [12:28](https://youtu.be/1JfdwTu-XUI?t=748) | Available target room |
| [13:14](https://youtu.be/1JfdwTu-XUI?t=794) | C3 alternative |

| Presentation page (1-based) | Topic |
|---|---|
| 1 | Cover |
| 2 | Checklist and timeframe pairs |
| 3 | Framework stages |
| 4 | Checklist overview |
| 5–9 | Closure, CISD, fresh continuation, entry, management |
| 10 | Resources |

Source-supported concepts: framework before entry; aligned C2 with preferred location; reversal confirmation; distinct continuation; structural stop and fixed 2R approach; early-expansion preference; possible C4/C3 alternatives; discretionary context/SMT, gap and strength observations. Engineering interpretations: exact inequalities from v0.7, immutable IDs, timing cutoff, strict FVG policy, fresh-event ordering, simulation order, numerical thresholds, acceptance tests and statistical gates.

Related internal references inspected: [TTFM 2027 v0.7](https://chatgpt.com/library?file_id=libfile_fde3_f-de30bb3973b48191ab987a94e6df78da_6b9002d07f7c81919832d1ee6099710d&account_id=personal), ProtectedSwingComponent-Specification.md v0.1, PositionalEntryComponent-Specification.md v0.1, PointOfInterestComponent-Specification.md v0.1 and TradingPlatform-POC-Specification-v0.1.md. Other named dependencies are integration targets, not independently re-reviewed API contracts.

**v0.1 implementation milestones:** M1 policy registration and EARS requirements/RTM (AEC to TC above); M2 causal closure/initial/continuation binding and deterministic state machine; M3 objective/timing and simulator integration; M4 synthetic fixtures/regression and registered baseline comparison; M5 optional variant experiments after baseline review. Use OpenSpec SDD proposal/design/tasks/spec per milestone when implementing. Research-only, disabled by default, no existing files modified.
