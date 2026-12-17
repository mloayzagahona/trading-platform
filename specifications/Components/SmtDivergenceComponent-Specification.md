# SMT Divergence Component – Specification

Draft v0.1 · December 10, 2026 · Trading bot (Java / Spring Boot / TA4J)  
Video: TTrades, “How To Use SMT Divergence” — https://www.youtube.com/watch?v=-ocfPuD_oqE&t=85s  
Reference: SMT-Divergence-Expanded-Analysis.pdf; Fractal Model Component v0.5; Protected Swing Component v0.1.

**Source status:** The preceding video analysis and expanded PDF are the basis of this draft. The complete video/transcript was not verified, including the linked 1:25 timestamp. Lesson concepts below are attributed to that analysis, not independently verified quotations. All formal algorithms, numeric defaults and integration contracts are proposed engineering decisions pending validation.

## 1. Purpose and scope

Specify a deterministic, reusable cross-instrument divergence component for the existing MNQ/MGC trading framework. SMT is confluence for a valid Fractal Model or Protected Swing setup, not an independent strategy. The default mode records evidence without changing the baseline trade population.

In scope: synchronized OHLCV, corresponding candle comparisons, bullish/bearish divergence, reversal/continuation/double classification, setup association, data-quality handling, event lifecycle, TA4J integration and statistical validation. Out of scope: broker routing (IBKR), sizing, independent directional bias, target selection and LLM involvement in the signal path.

## 2. Model overview

1. Establish the parent model's candle sequence and directional context.
2. Synchronize primary and reference bars on identical closed intervals.
3. Compare corresponding lows for bullish SMT or highs for bearish SMT. Exactly one instrument must sweep its own reference extreme.
4. Classify C1→C2 as reversal SMT and C2→C3 as continuation SMT. Both, for the same pair, direction and sequence, constitute double SMT.
5. Associate available evidence with the parent setup. CISD, equilibrium, protected swing and all parent entry gates remain authoritative.
6. Record the evidence or apply an explicitly configured experimental filter. Never emit a TradeSignal from SMT alone.

## 3. Configuration

Proposed `SmtDivergenceConfig` (immutable, validated at startup, versioned with each run):

| Parameter | Proposed default | Semantics |
|---|---|---|
| mode | CONTEXT_ONLY | OFF, CONTEXT_ONLY, REQUIRE_DIVERGENCE |
| primaryInstrument | MNQ | Parent's traded instrument |
| referenceInstruments | ES | Ordered, explicit instrument identifiers |
| detectionTimeframes | Parent bias/entry HTF | Same timeframe on both instruments |
| comparisonMode | ALIGNED_CANDLES | SWING_POINTS reserved for research |
| minSweepTicks | 1 | Per-instrument minimum strict penetration |
| requiredTypes | REVERSAL, CONTINUATION, DOUBLE | Experimental filter only |
| referencePolicy | ANY | ANY or ALL configured references for required mode |
| correlationDirection | POSITIVE | Inverse mapping unsupported in v0.1 |
| maxBarArrivalDelay | 5 seconds | Proposed live watermark grace; replay must reproduce availability |
| missingDataPolicy | UNAVAILABLE | Never substitute a stale or synthetic bar |
| expiryPolicy | PARENT_SETUP | Evidence cannot outlive its associated setup |
| correlationFilter | OFF | Optional research filter; no default threshold |
| sessionCalendar | Parent calendar | America/New_York for CME session definitions; UTC interval keys |
| allowIntrabarDetection | false | Closed-bar confirmation only |

Use one configuration per instrument and timeframe pair. Reject unsupported correlation direction, duplicate references, primary=reference, nonpositive tick sizes, or empty reference lists when enabled.

| Primary | Reference | Status |
|---|---|---|
| MNQ/NQ | ES | First implementation |
| MNQ/NQ | YM | Secondary research |
| MES/ES | NQ | Research |
| MYM/YM | ES | Research |
| MGC/GC | XAU/EUR, XAU/GBP | Research; FX/session effects |
| USD/CAD | DXY | Research; validate correlation direction |

These mappings are proposals, not mandatory video rules. Do not silently enable gold or FX pairs without validated data and correlation assumptions.

## 4. Definitions

**Corresponding candles.** Bars with identical interval start/end and timeframe on the two instruments, belonging to the same parent C1/C2/C3 sequence. Candle numbering comes from the parent model, not independently detected patterns on the reference instrument.

**Sweep.** A current low at least `minSweepTicks × tickSize` below its reference low, or a current high at least that distance above its reference high. Equality is not a sweep. Compare each instrument to its own prices; never compare NQ prices directly with ES prices.

**Bullish SMT.** Exactly one instrument sweeps its corresponding low. **Bearish SMT:** exactly one sweeps its corresponding high. Either instrument may be the sweeper. Divergence does not choose the traded instrument.

For each instrument i, with reference extreme E1 and current extreme E2:

- `lowSweep(i) = E1 - E2 >= minSweepTicks * tickSize(i)` (use lows).
- `highSweep(i) = E2 - E1 >= minSweepTicks * tickSize(i)` (use highs).
- `bullishSMT = lowSweep(primary) XOR lowSweep(reference)`.
- `bearishSMT = highSweep(primary) XOR highSweep(reference)`.

With valid tick-aligned prices and a one-tick threshold, these are equivalent to the strict inequalities in the analysis. A sub-threshold penetration counts as non-sweep under the configured research definition.

| Primary sweeps | Reference sweeps | Result (for evaluated side) |
|---|---|---|
| No | No | NONE |
| Yes | No | DETECTED; PRIMARY sweeper |
| No | Yes | DETECTED; REFERENCE sweeper |
| Yes | Yes | NONE |
| Unknown | Any | UNAVAILABLE |
| Any | Unknown | UNAVAILABLE |

**Reversal SMT:** divergence on C1→C2. **Continuation SMT:** divergence on C2→C3. **Double SMT:** both detected on the same instrument pair, timeframe, direction and parent sequence. Do not combine reversal on ES with continuation on YM to create double SMT.

**Availability:** DETECTED, NONE, UNAVAILABLE, PENDING or DISABLED. NONE means a complete evaluated comparison found no divergence. PENDING means a required interval has not yet closed or its arrival deadline has not passed. Missing evidence is not negative evidence.

**Detection time:** earliest time both closed bars and the reference bars are available to the engine. Distinct from interval end and event publication time. A C3-close classification cannot be used for an entry during C3.

**Confluence:** evidence attached to a parent setup without changing its validity. **Invalidation:** parent structural or EQ failure, expiry, or data-quality revocation; SMT cannot override these.

## 5. Stage requirements

### 5.1 Stage 1 – Multi-instrument synchronization

- Aggregate from the parent base feed (normally 1m) using the same calendar and timeframe boundaries. Use interval keys `(startUtc, endUtc, timeframe, calendarId)`.
- For CME futures use the parent's 18:00 ET session anchor, 17:00 ET close and maintenance/holiday schedule. Do not create bars across closed intervals; explicitly agree on shortened final intervals and holiday sessions.
- Require finalized bars, valid OHLC, tick metadata, contract identifiers and recorded availability timestamps. Missing, partial, stale or incompatible bars yield UNAVAILABLE after the watermark deadline.
- Never forward-fill a high or low. Reject duplicate conflicting bars; identical duplicates are idempotent. Late corrections are audit events, not retroactive actionable signals.
- Use synchronized roll policies; comparisons spanning a contract change are unavailable by default. Back-adjustment must not introduce artificial sweeps. Record series and contract versions.

### 5.2 Stage 2 – Pairwise divergence detection

- Evaluate the relevant side of each aligned candle pair using section 4. Both sides may be computed for research, but only the parent direction may contribute to a setup.
- Store both instruments' reference/current extremes, tick sizes, penetration in ticks, sweeping instrument, interval keys and availability time.
- A dual-side divergence on an outside bar is not a directional signal. Record both sides separately; the parent resolves bias or rejects its own conflict.
- Both instruments sweeping or neither sweeping produces NONE, not a reversal prediction.
- Detection is independent of CISD and parent validity so evidence can be recorded before a setup becomes eligible. Consumption as entry confluence is gated by the parent.

### 5.3 Stage 3 – Sequence classification

- Bind C1, C2 and C3 to an immutable parent sequence ID and timeframe. Reversal is evaluated after C2 is available; continuation after C3 is available.
- Publish reversal immediately when known. Do not wait for C3 to label it.
- Publish a new classification snapshot when continuation becomes available; DOUBLE is a derived aggregate, not a third independent divergence.
- Preserve individual phase availability. If reversal is detected and continuation is pending/unavailable, retain reversal evidence without claiming a final single-versus-double classification.
- For a trade during C3, use reversal evidence known at entry; continuation and double are retrospective labels only unless an independently specified causal intrabar model is later validated.
- C3-closure bias targeting C4 is supported by the parent, but no C3→C4 SMT classification is claimed by the lesson. Treat any extension as a separate research variant.

### 5.4 Stage 4 – Parent setup association

- Match by instrument, parent sequence ID, direction, configured timeframe and decision time. Evidence must have been available no later than the decision.
- OFF: no SMT filter; CONTEXT_ONLY: record evidence without altering entries, exits or sizing; REQUIRE_DIVERGENCE: require a qualifying type under the configured reference policy.
- ANY passes if at least one reference qualifies; ALL passes only if all qualify. If no definitive pass/fail can be established because data are pending/unavailable, report unknown and do not arm a required-mode entry. Do not delay the baseline in CONTEXT_ONLY.
- Do not wait past the parent's entry cutoff or reinterpret a previously rejected entry after late data arrive.

| Parent condition | SMT | Decision |
|---|---|---|
| No valid bias | Detected | Wait |
| CISD not confirmed | Detected | Wait |
| Protected swing invalidated | Detected | Reject |
| EQ invalidated | Detected | Reject |
| Valid | None/unavailable | Eligible in CONTEXT_ONLY |
| Valid | Qualifying | Eligible with confluence |
| Valid | None/unavailable | No entry in REQUIRE_DIVERGENCE |

### 5.5 Stage 5 – Expiry, risk and exits

- Expire association on parent invalidation, sequence replacement, setup timeout or session boundary as defined by the parent. Retain immutable historical evidence.
- SMT does not set stops, targets, position size, or trailing rules. Parent Protected Swing/Fractal Model rules govern these.
- A later divergence or loss of divergence does not independently exit a filled position. A data correction after fill is logged and escalated to existing risk controls, not used to rewrite the historical trade.

## 6. State machine

Per pair, timeframe, direction and sequence phase: `WAITING_FOR_BARS`, `EVALUATED_NONE`, `DETECTED`, `UNAVAILABLE`, `EXPIRED`. A separate setup association tracks `UNASSOCIATED`, `ASSOCIATED`, `EXPIRED`.

| From | Event | To |
|---|---|---|
| WAITING_FOR_BARS | Both valid finalized intervals available | DETECTED or EVALUATED_NONE |
| WAITING_FOR_BARS | Deadline or invalid data | UNAVAILABLE |
| DETECTED | Parent eligible and evidence timely | DETECTED + ASSOCIATED |
| Any active state | Parent expires / sequence replaced | EXPIRED |
| ASSOCIATED | Parent invalidation or expiry | EXPIRED association |

Each phase is evaluated once per immutable input version. C3 starts a separate phase; it does not mutate the C2 event. Late arrivals after a finalized deadline are recorded for diagnostics, not used to backdate a signal. Parent order lifecycle remains separate. Replay timers/watermarks are driven by recorded event time, not system clock.

## 7. Implementation outline (TA4J)

Use Java, Spring Boot and TA4J with one BarSeries per instrument/timeframe. Do not assume TA4J bar indices correspond across instruments. Resolve timestamp keys before evaluating pure cross-series rules. Use BigDecimal/decimal-backed Num for prices and tick arithmetic; no binary floating-point price comparisons.

| Java component | Responsibility |
|---|---|
| SmtDivergenceConfig | Validated immutable configuration |
| MultiInstrumentBarSynchronizer | Interval alignment, watermark, quality |
| SmtDivergenceIndicator | Pure paired-extreme evaluation |
| BullishSmtRule / BearishSmtRule | Side-specific XOR rules |
| ReversalSmtRule / ContinuationSmtRule | Phase comparisons |
| SmtDivergenceEngine | Event lifecycle and classification |
| SmtConfluenceEvaluator | As-of association and experimental gate |
| TradeSetupEvaluator | Parent-owned final eligibility |

Proposed domain contract (Java records; supporting types supplied by the trading platform):

```java
public enum SmtType { NONE, REVERSAL, CONTINUATION, DOUBLE }
public enum SmtMode { OFF, CONTEXT_ONLY, REQUIRE_DIVERGENCE }
public enum SmtAvailability { PENDING, DETECTED, NONE, UNAVAILABLE, DISABLED }
public enum SmtPhase { REVERSAL, CONTINUATION }
public enum Sweeper { PRIMARY, REFERENCE }

public record SmtDivergenceEvent(
    String eventId, String configId, String sequenceId,
    String primaryInstrument, String referenceInstrument,
    Duration timeframe, Direction direction, SmtPhase phase,
    Instant referenceBarEnd, Instant currentBarEnd,
    Instant detectionTime,
    BigDecimal primaryReferencePrice, BigDecimal primaryCurrentPrice,
    BigDecimal secondaryReferencePrice, BigDecimal secondaryCurrentPrice,
    Sweeper sweeper
) {}
```

Only DETECTED produces a divergence event. A separate `SmtPhaseEvaluation` carries availability, reason codes and optional event; `SmtClassificationSnapshot` carries phase evaluations and an optional known type. Include source contract IDs, tick metadata and data versions in the evaluation provenance. Pending/unavailable must not be encoded as SmtType.NONE.

```mermaid
flowchart TD
    P[Primary OHLCV] --> S[MultiInstrumentBarSynchronizer]
    R[Reference OHLCV] --> S
    S --> M[Fractal Model / Protected Swing]
    S --> D[SMT detector and classifier]
    M --> E[TradeSetupEvaluator]
    D --> E
    E --> T[Parent TradeSignal]
```

- Spring-managed engine consumes timestamp-ordered immutable events. Serialize updates per sequence/pair; bound buffers and expire completed state.
- Deterministic IDs derive from pair, timeframe, sequence, phase, direction, interval and config/data versions. Deduplicate across replay/restart.
- Persist or reconstruct state from event log and checkpoint. On restart do not emit duplicate signals or process old evidence as new.
- Log pair, phase, extremes, sweep flags, availability, reason, decision timestamp and parent association. Micrometer counters for evaluated, detected, unavailable, late, duplicate and rejected events; avoid sequence IDs as metric tags.
- Output only evidence and filter decision. No direct IBKR dependency. Parent TradeSignal interface stays unchanged except optional evidence metadata.
- No LLM in detection or signal path. Same input, availability timeline and configuration must reproduce identical results.

## 8. Relationship to Fractal Model / TTFM / Protected Swing

| Responsibility | Owner |
|---|---|
| Daily/hourly bias, C2/C3, EQ, session | Fractal Model / TTFM |
| Liquidity sweep, FVG, CISD, protected extreme | Shared rules / Protected Swing |
| Cross-market divergence and phase labels | SMT |
| Entry, risk, target, execution | Parent strategy / execution layer |

Reuse a single SMT service for both parent components; do not duplicate divergence rules inside Protected Swing. Its `smtMode` delegates to this service. A valid protected swing remains possible without SMT. The Fractal Model's daily EQ and intraday wick-confirmation gates remain unchanged. A lower-timeframe SMT event is not automatically equivalent to a higher-timeframe C1/C2 event; generic swing-point SMT is deferred until correspondence is specified.

## 9. Decisions and open items

All decisions below are proposed, not verified author rules.

| # | Item | Decision | Validation |
|---|---|---|---|
| 1 | Correspondence | Identical closed candle intervals, parent sequence | Hand-label examples and random periods |
| 2 | Sweep | One tick, equality holds | Compare 1–3 ticks, fixed before holdout |
| 3 | Sweeper | Either instrument | Report each separately |
| 4 | Classification | C1/C2 and C2/C3 only | Verify against lesson examples |
| 5 | C3 timing | Closed C3 only; no retrospective entry filter | Replay entries inside C3 |
| 6 | Default mode | CONTEXT_ONLY | Exact baseline trade parity |
| 7 | Reference | MNQ/ES first | Compare YM independently |
| 8 | Multiple references | ANY vs ALL experimental | Pre-register variants |
| 9 | Missing bars | UNAVAILABLE, no imputation | Drop/delay reference bars |
| 10 | Arrival grace | 5s initial live assumption | Measure feed latency distribution |
| 11 | Rollover | No cross-roll comparison | Replay contract transitions |
| 12 | Correlation | Positive only; filter off | Research rolling correlation and FX pairs |
| 13 | Expiry | Parent sequence lifetime | Test stale evidence rejection |
| 14 | Generic swing SMT | Deferred | Define causal swing matching before enabling |
| 15 | Intrabar SMT | Deferred | Requires synchronized intrabar data and separate tests |
| 16 | Double SMT | Same pair and sequence | Test cross-pair and opposite-direction rejection |

## 10. Test and validation plan

### 10.1 Unit and integration tests

- Four sweep truth-table cases for each direction; equality, one tick, sub-threshold, both instruments sweeping, mirrored sweeper roles.
- C1/C2 reversal, C2/C3 continuation, double, none, partial classification and missing phase. Reject mismatched sequence, direction, timeframe or reference pair.
- Missing/late/duplicate/out-of-order bars, invalid OHLC, different tick sizes, shortened sessions, DST, maintenance halt, holidays and rollover.
- Parent invalidation overrides SMT; CONTEXT_ONLY produces exactly the same trades as OFF; REQUIRE_DIVERGENCE handles ANY/ALL and unknown correctly.
- Replay versus batch as-of parity, restart idempotence, no event before both bars are available, no C3 label used during C3.
- Hand-label bullish/bearish, reversal, continuation, double and failed EQ examples from the original lesson when accessible. Use two independent annotators, adjudication and report agreement. Hide future bars and sample random periods as well as lesson examples.

### 10.2 Backtest experiments

| Arm | Parent | SMT policy |
|---|---|---|
| A | Fractal Model | OFF baseline |
| B | Fractal Model | Require reversal |
| C | Fractal Model | Require continuation when causally available |
| D | Fractal Model | Require double when causally available |
| E | Fractal + Protected Swing | OFF baseline |
| F | Fractal + Protected Swing | Require divergence |
| G | Fractal + Protected Swing | CONTEXT_ONLY |

For C/D, compare only against an equivalent baseline decision schedule; otherwise report as retrospective cohort analysis, not executable strategy performance. Keep unavailable cases separate. Record opportunity cost of excluded winning and losing trades, not only conditional win rate.

Metrics: net expectancy (R), win rate, profit factor, drawdown, total net R, trades/session, confidence intervals, evidence coverage, missing-data rate, phase/type, sweeper role, timeframe, instrument, session, stop-distance band and regime. Compare paired baseline outcomes; account for dependence among trades in the same session using block bootstrap or equivalent clustered inference.

Illustrative arithmetic from analysis (not results): 1,000 trades at 45% wins and fixed 2R yield 0.35R gross expectancy and 350R total; 300 trades at 55% yield 0.65R and 195R. A higher win rate can reduce total return.

### 10.3 Research controls and release gates

- Establish parent baseline before adding SMT. Falsify incremental value using CONTEXT_ONLY cohort analysis before enabling filters.
- Freeze dates, pair mappings, decision timing, costs and trial budget before testing. Follow reference spec's approximate 50 pre-registered trials; correct for multiple testing or confirm on independent data.
- Walk-forward per instrument, with untouched final holdout. No selection using future labels. Report all variants and exclusions.
- Reference spec's illustrative independent-trade sample sizes: about 3,270 for a 0.05R edge or 830 for 0.10R at 95% confidence and 1.5R standard deviation; recalculate for actual variance and dependence. These are precision benchmarks, not guarantees of power.
- Paper-trade gate: parent strategy passes its existing gate; required SMT variant demonstrates positive holdout net expectancy lower confidence bound, sufficient effective sample, robustness to base plus another cost case, and evidence of incremental benefit versus the comparable baseline. No profitability claim.

## 11. Cost model

SMT itself places no orders. Charge costs on parent fills using instrument-specific tick value, commissions, exchange fees, spread and slippage. Use actual contract prices for execution; retain parent next-bar fill and conservative stop-first collision policies. No same-bar fill from a newly closed SMT signal.

For initial risk distance d ticks, tick value v dollars, total spread/slippage s ticks and per-side fee f dollars:

`costR = (s * v + 2 * f) / (d * v)`

For fixed gross target T R and gross loss 1R with constant round-trip cost c R, `breakevenWinRate = (1 + c) / (T + 1)`.

Illustrative research cost cases inherited from the reference approach, not verified broker quotes:

| Case | Spread/slippage | Per-side fee |
|---|---|---|
| Low | 1 tick | $0.25 |
| Base | 1 tick | $0.40 |
| High | 2 ticks total | $0.60 |

At 16 ticks risk and $0.50/tick (MNQ), base cost is $1.30 / $8 = 0.1625R; 2R breakeven is 38.75%. Use instrument metadata rather than copying point-value assumptions from other specifications. MGC requires its own tick value and fees. Report cost sensitivity across 8, 16, 32, 64 and 128 tick risk bands. Do not alter parent stop placement to manufacture an apparent SMT edge.

## 12. Non-goals

- No independent TradeSignal, directional bias, stop, target or sizing rule.
- No claim that double SMT has superior expectancy or that divergence is mandatory.
- No independent arbitrary swing matching, inverse correlation support or intrabar detection in v0.1.
- No future-bar labels used in historical entry decisions.
- No automatic live activation of an unvalidated research filter.

## 13. Source references

| Topic | Basis |
|---|---|
| Bullish/bearish SMT and either instrument sweeping | Expanded analysis §1, illustrative diagrams |
| Model first, SMT second | Expanded analysis §2 |
| Reversal, continuation, double | Expanded analysis §3 |
| Instrument mappings | Expanded analysis §4; proposed |
| Failed setup / EQ invalidation | Expanded analysis §5; not independently verified |
| Java architecture and formulas | Expanded analysis §§6–8; proposed |
| Backtest and integration | Expanded analysis §§9–11; proposed |
| Engineering structure, cost and research controls | Fractal Model v0.5; Protected Swing v0.1 |

Original video: https://www.youtube.com/watch?v=-ocfPuD_oqE&t=85s. The linked 1:25 is a navigation point, not a verified chapter citation. No additional timestamps are asserted without a transcript.

Version 0.1 establishes the initial implementation contract. Before production implementation, validate the lesson classifications and examples, freeze the unresolved parameters in section 9, and agree on parent sequence identifiers and as-of timing. The most important design restriction is that closed-C3 continuation/double evidence cannot qualify an earlier C3 entry.
