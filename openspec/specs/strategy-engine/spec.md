# strategy-engine Specification

## Purpose

Define the strategy service-provider interface, profile validation, the restricted TTFM 2027 strategy evaluation rules, deterministic same-watermark intent arbitration, execution-report-driven strategy state, and the independent synthetic strategy plugin proof.

## Requirements

### Requirement: P3-R01 Strategy run plan validation

Before opening the replay source, the platform SHALL validate the immutable `BACKTEST` configuration, contract and tick metadata, calendar revision, enabled profile IDs, strategy API compatibility, priorities, and required capability bindings; invalid, duplicate, missing, ambiguous, or unsupported inputs SHALL reject the plan. Disabled profiles SHALL impose no binding and receive no evaluations; each enabled profile SHALL receive fresh per-run state.

#### Scenario: Reject an invalid strategy run plan

- **GIVEN** a run plan with a duplicate profile ID, an incompatible strategy API version, a missing required capability binding, or an unsupported setting
- **WHEN** the run plan is resolved before the market-data source opens
- **THEN** the platform rejects the plan with one diagnostic identifying the profile, capability, or setting and the reason

#### Scenario: Disabled profiles impose no binding requirement

- **GIVEN** a disabled strategy profile whose declared capability has no registered producer
- **WHEN** the run proceeds with other profiles enabled
- **THEN** the plan resolves without binding that profile and the disabled profile receives zero evaluations

#### Scenario: Fresh per-run strategy state

- **GIVEN** two consecutive replay runs with the same enabled profile
- **WHEN** each run starts
- **THEN** the profile receives fresh state and no decision or intention carries over from the previous run

### Requirement: P3-R02 Strategy evidence delivery and classification

When a watermark is delivered, each enabled strategy SHALL receive the complete snapshot and its declared causal analysis results once, after analysis finishes; zero-dependency strategies SHALL run with no analysis providers installed via an empty result batch. Strategy evidence SHALL distinguish insufficient history, evaluated with no match, and a valid match, classified strategy-side while preserving the P2 binary result contract.

#### Scenario: Zero-dependency strategy runs with no analysis providers

- **GIVEN** an enabled strategy profile with no analysis dependencies and no analysis providers registered
- **WHEN** a replay watermark is delivered
- **THEN** the strategy receives the snapshot plus an empty immutable result batch after analysis and is evaluated for that watermark

#### Scenario: Classify insufficient history, no match, and match

- **GIVEN** an enabled strategy evaluating a detector result at successive watermarks
- **WHEN** fewer than the required bars exist, then enough bars exist without a match, then a qualifying match occurs
- **THEN** the trace records respectively insufficient history, evaluated with no match, and a valid match carrying source bars, original availability, stable identity, parent or generation, and validity

#### Scenario: A failed provider yields no partial strategy batch

- **GIVEN** an enabled strategy with a required analysis capability whose provider throws
- **WHEN** the watermark is processed
- **THEN** replay fails and no partial strategy decision batch is published

### Requirement: P3-R03 Calendar and causal clock

When evaluating a session, the strategy SHALL order events by UTC instant and display New York time with its effective offset; the first real closed M1 snapshot supplies the session-open price and its high and low become observable only at delivery. The 09:30 window change SHALL NOT reset state or change the pair; truncated intraday bars SHALL NOT form patterns or join nonconsecutive bars.

#### Scenario: Observe session open on the first closed M1 snapshot

- **GIVEN** a session opening at 18:00 ET whose first closed M1 snapshot arrives at 18:01 ET
- **WHEN** the strategy evaluates the session
- **THEN** it records the bar's open as the session-open price and exposes its high and low only at that delivery

#### Scenario: Retain state across the 09:30 window change

- **GIVEN** an active bias and wick state before 09:30 ET
- **WHEN** the 09:30 New York window begins
- **THEN** the strategy retains its state and keeps the fixed H4/M15 pair

#### Scenario: Truncated bars excluded from patterns

- **GIVEN** a truncated intraday bar and two full H4 bars separated by it
- **WHEN** the strategy evaluates pattern bars
- **THEN** it excludes the truncated bar, does not join the nonconsecutive H4 bars into a pattern, and still monitors available base prices

### Requirement: P3-R04 Daily bias evaluation

When consecutive eligible daily bars close, the strategy SHALL evaluate native C2 and C3 with strict comparisons, reject conflicting directions, prefer C2 on same-direction overlap, require inclusive overlap with a previously available directional daily swing or FVG (fallback restricted to the most recent qualifying opposite-colour candle whose body precedes a confirmed break), and apply the bias only to the next eligible session.

#### Scenario: Bullish C2 bias with prior swing overlap

- **GIVEN** a daily C2 with its low exactly equal to a previously available daily swing low
- **WHEN** the daily bar closes
- **THEN** the bias records a bullish C2 for the next eligible session with full-range EQ, formation IDs, range, availability, and validity

#### Scenario: Conflicting directions and C2 precedence

- **GIVEN** a closed daily bar satisfying both bullish and bearish formations, and a separate bar satisfying both C2 and C3 in the same direction
- **WHEN** the strategy evaluates the bias
- **THEN** the conflicting bar emits no bias and the same-direction bar emits a single C2 bias

#### Scenario: No POI means no bias

- **GIVEN** a daily C2 or C3 formation with no eligible prior daily swing, FVG, or qualifying fallback candle within the prior 20 completed daily bars
- **WHEN** the daily bar closes
- **THEN** no bias is emitted for the next session

### Requirement: P3-R05 Running wick and daily EQ

While the target session is active, the strategy SHALL track the adverse extreme from session open and require the wick fraction at most 0.25 (zero range fails). It SHALL confirm only on a directional closed H4 C2 reaching a qualifying H4 FVG or closing strictly in the correct half of its range, available by 11:00 ET inclusive, and apply daily EQ independently, voiding the bias on an H1 close strictly through EQ.

#### Scenario: Confirm the wick at the inclusive cutoff

- **GIVEN** a directional closed H4 C2 reaching a qualifying H4 FVG with wick fraction at most 0.25 and evidence available exactly at 11:00 ET
- **WHEN** the confirmation is evaluated
- **THEN** the wick confirms; confirmation available one instant later is rejected

#### Scenario: EQ invalidation versus equality and wick-only breach

- **GIVEN** an active bias at its daily EQ
- **WHEN** an H1 bar closes strictly through EQ, or exactly at EQ, or only wicks through EQ
- **THEN** the strict close voids the bias and requests exit if filled, while equality and wick-only breach hold the bias

#### Scenario: Zero bias range fails

- **GIVEN** a bias formation whose range is zero
- **WHEN** the wick fraction is evaluated
- **THEN** the strategy rejects the bias instead of dividing by zero

### Requirement: P3-R06 Wick generations and retry guards

When a new adverse extreme occurs before confirmation, the strategy SHALL clear stale wick evidence; on confirmation it SHALL freeze the extreme and generation; a subsequent strict breach SHALL invalidate and count that generation once. A pre-entry wick retry SHALL require a valid bias, fewer than two confirmed-wick invalidations, and time strictly before the cutoff; initial confirmation may complete exactly at the cutoff.

#### Scenario: New extreme before confirmation clears stale evidence

- **GIVEN** an active target session with unconfirmed wick evidence
- **WHEN** a new adverse extreme occurs before confirmation
- **THEN** stale evidence is cleared and the running extreme updates

#### Scenario: Retry cutoff asymmetry

- **GIVEN** a confirmed wick whose generation was breached and is eligible to retry
- **WHEN** a retry's reconfirmation is available exactly at 11:00 ET versus one instant earlier
- **THEN** the exactly-at-cutoff retry is rejected and the earlier retry passes, while initial confirmation exactly at 11:00 is allowed

#### Scenario: Count each breach once up to the limit

- **GIVEN** a confirmed wick generation
- **WHEN** price strictly breaches the confirmed extreme and then breaches again without a new confirmation
- **THEN** the generation is invalidated and counted once, and retries stop after two confirmed-wick invalidations

### Requirement: P3-R07 M15 protected-swing context

When evaluating a protected swing, the strategy SHALL require a directional liquidity sweep (most recent unswept strict 2/2 M15 pivot, 20-bar center horizon, one tick beyond) or a fresh directional M15 FVG (three contiguous closed bars, available at third close, untouched by formation, boundary overlap counts, close strictly beyond far edge invalidates), followed by an opposing-series break.

#### Scenario: Sweep qualification beyond the pivot

- **GIVEN** the most recent unswept strict 2/2 M15 pivot within the prior 20 completed M15 bars
- **WHEN** price merely touches the pivot, versus trades one tick beyond it
- **THEN** the touch does not sweep and one tick beyond qualifies

#### Scenario: FVG first-touch and far-edge invalidation

- **GIVEN** an available untouched directional M15 gap
- **WHEN** a later bar overlaps the zone boundary, versus a close strictly beyond the far edge, versus a jump with no completed bar overlapping the zone
- **THEN** boundary overlap is a touch, the strict far-edge close invalidates the gap, and the non-overlapping jump is not a touch and does not qualify

#### Scenario: Both context types qualify

- **GIVEN** a candidate leg that both sweeps a pivot and intersects a fresh FVG
- **WHEN** the opposing-series break confirms the swing
- **THEN** both context IDs are recorded and one protected swing is confirmed

### Requirement: P3-R08 CISD confirmation and same-bar supersession

When evaluating the most recent opposing run at the structural extreme, the strategy SHALL set the CISD level at its first open, confirm on the first strict directional M15 close through it, treat exact dojis as neutral, allow one contrary candle with body at most half the preceding non-doji run candle, and use the confirmed leg extreme as the stop. A closed bar establishing a newer context SHALL supersede the old candidate first.

#### Scenario: Strict close confirmation with equality and doji

- **GIVEN** a bearish run with first open at the CISD level, followed by a bullish M15 close
- **WHEN** the close equals or strictly exceeds the level, and when doji or interrupted bars occur
- **THEN** equality does not confirm, a strict close confirms, dojis are neutral, and half-body interruption passes while a larger or second interruption breaks the run

#### Scenario: One half-body interleaving candle boundary

- **GIVEN** an opposing run interrupted by one contrary candle
- **WHEN** its absolute body equals half the preceding non-doji candle body versus one tick larger
- **THEN** the equal-body interruption is tolerated and the larger interruption breaks the run

#### Scenario: Same-bar supersession blocks confirmation

- **GIVEN** an old unconfirmed candidate and one M15 bar that establishes a newer context and strictly crosses the old CISD level
- **WHEN** the bar closes
- **THEN** the old ID is superseded, no CISD confirms for either ID, zero entry intentions are emitted at that watermark, and only a later qualifying close may confirm the new candidate

### Requirement: P3-R09 Alignment and execution window

When a directional H4 C2/C3 closes, the strategy SHALL require qualifying H4 FVG or correct EQ-half location, associated M15 CISD, and the protected swing. One snapshot may independently satisfy wick and alignment; reuse of the associated CISD SHALL be recorded and never backdated. The completed H4 is the evidence parent and the immediately following scheduled H4 interval is the execution window.

#### Scenario: Same snapshot satisfies wick and alignment

- **GIVEN** a 10:00 ET snapshot delivering a qualifying H4 close and the associated M15 CISD
- **WHEN** the strategy evaluates the snapshot
- **THEN** both gates pass and the intention's execution window is the immediately following scheduled H4 interval, not the completed parent

#### Scenario: Stale trigger touch rejects reuse

- **GIVEN** an associated M15 CISD confirmation high defining the trigger level
- **WHEN** the trigger is touched in an M1 interval completed by arming, versus first touched only in the interval starting at arming
- **THEN** the earlier touch rejects reuse as stale and the later touch leaves the intention valid

#### Scenario: CISD close-back cancels a pending entry

- **GIVEN** a pending entry intention with its CISD level
- **WHEN** an M15 bar closes back through the level
- **THEN** the pending entry is cancelled

### Requirement: P3-R10 Entry geometry and objective selection

When all preceding gates pass, the strategy SHALL propose a resting stop two ticks beyond the CISD confirmation high or low, use the protected extreme with zero buffer, require at least eight MNQ ticks of structural risk, and select the nearest directional unconsumed previous-session or confirmed H4 swing objective (20-H4 pool, ties by earliest availability then stable ID); consumption starts at availability.

#### Scenario: Long entry triggers and stop geometry

- **GIVEN** a passing long setup with CISD confirmation high 21499.50 and confirmed leg low 21498.00
- **WHEN** the entry is computed
- **THEN** the resting stop entry is 21500.00 with a two-tick offset and the structural stop is 21498.00 with zero buffer

#### Scenario: Stop minimum and no widening

- **GIVEN** a structural stop distance of seven ticks versus eight ticks on MNQ
- **WHEN** the risk gate is evaluated
- **THEN** seven ticks is rejected and eight ticks passes, with no widening of a narrow stop

#### Scenario: Objective availability, consumption, and ties

- **GIVEN** previous-session levels and confirmed H4 pivots
- **WHEN** a previous session closes at its high, closes below an earlier high, and price later touches a level
- **THEN** the closing-at-high level is consumed at publication, the earlier high remains eligible and is consumed on later touch, and equal-distance ties select earliest availability then stable ID

#### Scenario: Insufficient objective room rejects

- **GIVEN** an eight-tick structural risk and a 15-tick reward
- **WHEN** the room gate evaluates reward ≥ 2×risk
- **THEN** the setup is rejected for insufficient room; a 16-tick reward passes at equality

### Requirement: P3-R11 Expiry and cancellation

While an entry is pending, expiry SHALL be exclusive at the earliest applicable following-H4 end, 14:00 ET cutoff, or actual session close; remaining time at arming MUST be positive. One minute before actual close the strategy SHALL forbid new entries, cancel pending entries, and request flatten for an open position; a pending entry cancels on the listed invalidation conditions.

#### Scenario: Exclusive expiry at the entry cutoff

- **GIVEN** a pending entry intention expiring at 14:00 ET
- **WHEN** the decision time is just before 14:00 versus exactly 14:00
- **THEN** the intention is eligible before the cutoff and ineligible at exactly the cutoff

#### Scenario: Early close flatten lead

- **GIVEN** a session closing at 13:00 ET with a pending entry
- **WHEN** 12:59 ET is reached
- **THEN** the strategy forbids new entries, cancels the pending entry, and requests flatten for any open position, retaining protection until acknowledgement

#### Scenario: Cancellation on evidence invalidation

- **GIVEN** a pending entry with valid alignment
- **WHEN** a wick breach, invalid alignment, objective consumption, or EQ invalidation occurs
- **THEN** the pending entry is cancelled and the reason is recorded

### Requirement: P3-R12 Feedback, rejection, and idempotency

When a definitive no-order rejection occurs, the strategy SHALL record the reason and consume the setup, not the fill allowance; unchanged evidence at a later watermark SHALL NOT resubmit. On first full fill it SHALL enter IN_TRADE, count one attempt once, recompute room and the whole-position 2R target from the actual fill and structural stop, and retain protection until confirmed flat when actual-fill room fails.

#### Scenario: Rejection does not resubmit unchanged evidence

- **GIVEN** a setup rejected definitively at watermark w while flat
- **WHEN** the same structural evidence is delivered at watermark w+1, and when fresh qualifying continuation evidence later appears
- **THEN** the first evidence is not resubmitted and the fresh evidence may produce a new setup

#### Scenario: Actual-fill room failure requests exit

- **GIVEN** a stop at 21498 and objective at 21504 with an injected full fill at 21500.25
- **WHEN** the fill report is processed
- **THEN** one attempt is counted, room 3.75 below required 4.50 requests exit, protection is retained in EXIT_PENDING, and only a separate flat report confirms flatness

#### Scenario: Actual-fill 2R target recomputation

- **GIVEN** a stop at 21498 and objective at 21504.75 with an injected full fill at 21500.25
- **WHEN** the target is computed from the actual fill
- **THEN** room passes at equality and the 2R target is 21504.75, not the planned-entry target

### Requirement: P3-R13 Same-watermark arbitration

When strategies evaluate the same watermark, the platform SHALL collect all enabled decisions before arbitrating, process known execution feedback and completed-bar invalidations before new arming, reject opposing eligible entries on one contract for both, choose at most one same-direction winner by ascending configured priority, stable strategy ID, then signal ID, and block new entries when exposure exists; a strategy exception SHALL fail the run without a partial batch.

#### Scenario: Opposing entries both rejected

- **GIVEN** two enabled strategies emitting eligible opposing entry intentions for one contract at the same watermark
- **WHEN** arbitration runs
- **THEN** both intentions are rejected regardless of priority and zero entry winners remain

#### Scenario: Same-direction priority and tie-break determinism

- **GIVEN** two enabled strategies emitting same-direction eligible entries at equal priority
- **WHEN** arbitration runs with reversed registration order
- **THEN** exactly one winner is chosen by ascending configured priority, stable strategy ID, then signal ID, independent of registration order

#### Scenario: Protective exits do not compete and exposure blocks entries

- **GIVEN** an existing pending or open exposure on the contract and a strategy emitting a protective cancel or exit request alongside another entry intention
- **WHEN** arbitration runs
- **THEN** the protective request is not treated as an opposing entry and the new entry is blocked by exposure

### Requirement: P3-R14 Observable deterministic strategy trace

When a fixture runs, the platform SHALL record ordered logical delivery time, profile, prior/next state, gate outcome or rejection reason, evidence and generation IDs, and each intention's side, prices, availability, and expiry, preserving every transition at one watermark; equivalent runs SHALL reproduce the same logical outcomes and future perturbations SHALL NOT alter earlier traces.

#### Scenario: Multiple transitions at one watermark remain distinct

- **GIVEN** a single snapshot that confirms the wick and arms an entry in the same delivery
- **WHEN** the decision trace is recorded
- **THEN** the ordered transitions WICK_CONFIRMED, PROFILE_MONITORING, CONTINUATION_CONFIRMED, and ENTRY_ARMED each appear with their evidence IDs

#### Scenario: Repeatability and prefix invariance

- **GIVEN** a fixture replayed twice with fresh instances and once with bars changed strictly after the decision
- **WHEN** the logical traces are compared
- **THEN** the equivalent runs are identical and all earlier transitions, identities, reasons, and intentions remain unchanged

### Requirement: P3-R15 Known-answer TTFM synthetic replay

The synthetic M1 replay fixture (`MNQ-P3-SYNTHETIC-v1`) SHALL produce the documented TTFM decision traces from base bars alone, including the bullish March 9, 2026 10:00 EDT long and its bearish mirror, and each named negative fixture SHALL fail for the specified gate.

#### Scenario: Bullish known-answer long intention

- **GIVEN** the documented synthetic calendar and M1 bars through March 9, 2026 10:00 EDT
- **WHEN** replay reaches 10:00 EDT with the 06:00–10:00 H4 close and the 09:45 M15 CISD
- **THEN** exactly one long intention is emitted with entry 21500, stop 21498, planned target 21504, objective the March 6 session high, and exclusive expiry 14:00 EDT

#### Scenario: Bearish mirror short intention

- **GIVEN** the same bars reflected about 21500
- **WHEN** replay reaches the same instant
- **THEN** exactly one short intention is emitted with entry 21500, stop 21502, and planned target 21496

#### Scenario: Named negative fixtures fail for the stated reason

- **GIVEN** the documented variations (lowered March 6 high, trigger touch before versus after arming, daily gates, sweep and stop, CISD/FVG/pattern boundaries, same-bar supersession, cutoffs/EQ, objective lifecycle, fill, rejection, early close, repeatability)
- **WHEN** each fixture runs
- **THEN** no entry is emitted and the recorded gate outcome or rejection reason matches the named failing condition

### Requirement: P3-R16 Independent synthetic strategy plugin proof

A second independent test-only strategy (long-only M1 threshold cross with no analysis dependency) SHALL be added through provider registration and configuration/composition only, observable across TTFM-only, synthetic-alone with zero analysis providers, both-enabled, and neither-enabled runs; the adding diff SHALL NOT alter core, registry internals, replay, portfolio, or simulator code.

#### Scenario: Synthetic strategy alone emits on a threshold cross

- **GIVEN** no analysis providers registered and the synthetic strategy enabled at threshold 21499.50
- **WHEN** M1 closes deliver 21499.25, then 21499.50, then 21499.75
- **THEN** exactly one long intention is emitted on the second close and no TTFM capability is bound or evaluated

#### Scenario: Disabled and none-enabled runs stay silent

- **GIVEN** TTFM-only replay with the synthetic profile installed but disabled, and a run with neither profile enabled
- **WHEN** replay completes
- **THEN** the TTFM trace is identical to the TTFM-alone trace, the disabled profile receives zero evaluations, and the none-enabled run has zero evaluations, zero intentions, and zero arbitration winners

#### Scenario: Extension diff inspection

- **GIVEN** a recorded first-SPI baseline revision and the change adding the second provider
- **WHEN** the extension diff is inspected with enabled profiles and resolved bindings recorded
- **THEN** core, registry internals, replay, portfolio, and simulator sources are unchanged by that diff

### Requirement: P4-R18a Strategy target modification and rejection feedback

After a valid actual fill the TTFM profile SHALL emit its recomputed whole-position 2R target through the strategy output's additive `TargetModification` request; the simulator validates and applies it without the strategy accessing orders. An armed strategy SHALL accept one idempotent `REJECTED` report carrying the arbitration or risk reason, consume the setup, and not resubmit unchanged evidence. The exact-match strategy API version advances to `2` with in-repo providers updated. When P4 configuration is bound, the installed TTFM profile SHALL use the configured contract ID, tick size, and backtest quantity from validated instrument facts and `trading.backtesting` rather than legacy defaults.

#### Scenario: Actual-fill target recomputation emits a modification request

- **GIVEN** a stop at 21498 and objective at 21504.75 with an injected full fill at 21500.25
- **WHEN** the fill report is processed
- **THEN** room passes at equality, the 2R target is 21504.75 rather than the planned-entry target, and the strategy emits a `TargetModification` carrying 21504.75 for the simulator

#### Scenario: Actual-fill room failure keeps the exit request path

- **GIVEN** a stop at 21498 and objective at 21504 with an injected full fill at 21500.25
- **WHEN** the fill report is processed
- **THEN** one attempt is counted, room 3.75 below required 4.50 requests exit, protection is retained in EXIT_PENDING, and no valid target modification is emitted

#### Scenario: Arbitration or risk rejection clears armed state idempotently

- **GIVEN** an armed setup whose intention loses arbitration or is rejected by risk validation at watermark W
- **WHEN** the queued `REJECTED` report is delivered in the strategy input at the next watermark, including duplicate delivery of that report
- **THEN** the strategy records the stated reason, consumes the setup without consuming the fill allowance, does not resubmit unchanged evidence, and transitions state at most once

#### Scenario: Configured contract tick and quantity flow into emitted intents

- **GIVEN** a P4 run configured with a non-default contract ID, tick size, and quantity
- **WHEN** the TTFM profile arms and emits an intention
- **THEN** the intention carries the configured contract ID, tick-aligned prices for the configured tick, and the configured quantity, and risk validation accepts them

#### Scenario: Exact strategy API version requires 2

- **GIVEN** providers declaring strategy API version `"1"` and `"2"`
- **WHEN** the strategy run plan is validated
- **THEN** version `"1"` is rejected as incompatible and version `"2"` is accepted, with in-repo TTFM and synthetic providers declaring `"2"`

### Requirement: JadeCap profile configuration and binding

The platform SHALL provide an independent JadeCap profile that is disabled by default; when enabled, its configuration and required analysis capabilities SHALL be validated before replay, and each required capability SHALL bind to exactly one compatible provider.

#### Scenario: Supported JadeCap timeframes and lookback

- **GIVEN** JadeCap is enabled
- **WHEN** startup validates the profile
- **THEN** H1 and M5 aggregation are required, M1 is the replay base without explicit configuration, and lookback outside 1 through 120 is rejected before replay

#### Scenario: Disabled JadeCap requires no analysis binding

- **GIVEN** JadeCap is disabled and its declared analysis capabilities have no registered producers
- **WHEN** another enabled profile's run plan is resolved
- **THEN** the plan resolves without JadeCap capability bindings and JadeCap receives no evaluations

#### Scenario: Enabled JadeCap rejects missing or ambiguous capabilities

- **GIVEN** JadeCap is enabled and a required outside-bar, location, or EQ capability has no producer or has multiple producers
- **WHEN** the strategy plan is validated before replay
- **THEN** plan validation rejects it with a diagnostic identifying the missing or ambiguous capability

#### Scenario: JadeCap receives isolated per-run state

- **GIVEN** two consecutive runs with JadeCap enabled and identical inputs
- **WHEN** each run creates its strategy instance
- **THEN** each run receives fresh state and produces identical logical outcomes without state carried between runs

#### Scenario: Effective JadeCap bindings are recorded in provenance

- **GIVEN** a valid enabled JadeCap profile with its outside-bar and location/EQ capabilities bound
- **WHEN** P4 publishes the effective run manifest
- **THEN** it identifies the enabled profile, strategy and analysis API versions, and the selected producer for each versioned capability ID, and the configuration digest includes those bindings and the effective lookback

### Requirement: JadeCap EQ entry intention

When strict outside-bar and rolling-location evidence qualify, JadeCap SHALL preserve the exact frozen midpoint and emit at most one EQ limit intention for the immediately following eligible H1 interval, rounding the executable limit down for longs and up for shorts.

#### Scenario: Bullish setup emits a next-interval EQ limit

- **GIVEN** a bullish setup with valid location evidence and frozen range
- **WHEN** the setup becomes available and its next scheduled H1 interval is within the configured session
- **THEN** JadeCap emits one long limit intention at the frozen midpoint rounded down to tick, with source evidence, availability, and exclusive expiry at the interval end or earlier cutoff

#### Scenario: Bearish setup emits a next-interval EQ limit

- **GIVEN** a bearish setup with valid location evidence and frozen range
- **WHEN** the setup becomes available and its next scheduled H1 interval is within the configured session
- **THEN** JadeCap emits one short limit intention at the frozen midpoint rounded up to tick, with source evidence, availability, and exclusive expiry at the interval end or earlier cutoff

#### Scenario: Setup without location evidence emits no intention

- **GIVEN** an outside closure that does not pass rolling-extreme location qualification
- **WHEN** the strategy evaluates its analysis results
- **THEN** it emits no entry intention and records the location rejection

#### Scenario: Entry expires without a fill in its eligible interval

- **GIVEN** an unfilled EQ limit whose exclusive expiry is the end of the next eligible H1 interval
- **WHEN** that interval ends or the instrument session ends first
- **THEN** the strategy requests cancellation and does not carry the intention into a later interval or session

### Requirement: JadeCap invalidation and protective geometry

When a closed bar shows a touch or breach of the parent extreme, JadeCap SHALL process P4 feedback first, then request cancellation for a still-pending entry or a next-interval exit for a still-open position. It SHALL preserve any fills or protective exits already processed by P4, retain a one-tick-buffered stop, and compute the gross 3R target from the actual fill.

#### Scenario: Pre-fill parent extreme invalidates the limit

- **GIVEN** a pending bullish or bearish EQ intention
- **WHEN** a closed bar shows a touch or breach of B2 low for a bullish setup or B2 high for a bearish setup and feedback leaves the entry pending
- **THEN** JadeCap requests cancellation with the parent-extreme invalidation reason

#### Scenario: Parent invalidation requests an exit for a still-open position

- **GIVEN** an entry already filled or reported filled on the observation bar
- **WHEN** the bar shows a touch or breach of the parent extreme
- **THEN** JadeCap requests a next-interval exit for a still-open position and retains protection, or preserves the completed exit without a new request if the simulator already confirmed flat

#### Scenario: Actual fill defines structural risk and 3R target

- **GIVEN** a long or short fill and its one-tick-buffered outside-range stop
- **WHEN** the strategy processes the actual fill
- **THEN** it requests a target three times actual fill-to-stop price risk from the fill, rounded conservatively to the contract tick, and records gross R separately from costs

### Requirement: JadeCap holding and instrument-session rules

JadeCap SHALL count the fill H1 interval as the first of two holding intervals and SHALL request exit at the earlier of the end of interval two or the actionable decision boundary for the final scheduled M5 bucket.

#### Scenario: Two-interval holding limit counts fill interval

- **GIVEN** a position filled during H1 interval A
- **WHEN** the end of the second H1 interval from fill is reached without an earlier exit
- **THEN** JadeCap requests a time exit

#### Scenario: Session cutoff precedes holding limit

- **GIVEN** an open position whose two-interval holding limit occurs after the configured session cutoff
- **WHEN** the last executable M5 opportunity before cutoff is reached
- **THEN** JadeCap requests an exit for the next eligible M1 open, and any entry expiry is at or before that M5 boundary so a fill reported there can still flatten before close

#### Scenario: Final M5 bucket begins at a reopen without a snapshot

- **GIVEN** the final M5 bucket begins at a scheduled reopen with no closing M1 snapshot at that instant
- **WHEN** the last M1 closes before the break
- **THEN** JadeCap caps entry eligibility at that close and requests session flattening for any remaining open position, so P4 can execute at the reopen

#### Scenario: Calendar controls eligible entry intervals

- **GIVEN** a valid setup whose next scheduled H1 interval lies outside the configured instrument session or is shortened by an early close
- **WHEN** the strategy determines entry eligibility
- **THEN** it does not leave an intention eligible beyond the session cutoff

#### Scenario: End of replay does not manufacture a closing fill

- **GIVEN** JadeCap has requested an exit but replay ends before an eligible closing fill
- **WHEN** P4 finalizes the results
- **THEN** open exposure is reported separately and no closing fill or flat confirmation is invented

### Requirement: Combined TTFM and JadeCap evaluation

When both profiles are enabled, the platform SHALL evaluate them at the same eligible watermark and use existing arbitration and exposure behavior, with TTFM at priority 50 ahead of JadeCap at priority 60 for same-direction duplicates.

#### Scenario: Same-direction intentions select TTFM

- **GIVEN** TTFM and JadeCap emit same-contract, same-direction intentions at one watermark
- **WHEN** arbitration runs with TTFM priority ahead of JadeCap
- **THEN** TTFM is selected and JadeCap loses with a stable arbitration reason

#### Scenario: Opposing intentions reject as a batch

- **GIVEN** TTFM and JadeCap emit opposing intentions for the same contract at one watermark
- **WHEN** arbitration runs
- **THEN** both intentions are rejected regardless of priority

#### Scenario: Existing exposure blocks both profiles' new entries

- **GIVEN** pending or open exposure exists for the contract and either or both profiles emit a new entry
- **WHEN** arbitration runs
- **THEN** the new entry or entries are rejected for existing exposure and protective exit/cancel requests do not compete as entry candidates

#### Scenario: Neither profile enabled produces no evaluation

- **GIVEN** TTFM and JadeCap are both disabled
- **WHEN** replay delivers snapshots
- **THEN** there are zero evaluations, intentions, arbitration winners, and orders

#### Scenario: Disabled JadeCap does not change TTFM behavior

- **GIVEN** TTFM is enabled and JadeCap is installed but disabled
- **WHEN** the synthetic TTFM acceptance replay runs
- **THEN** its decisions and trace match the TTFM-only baseline and JadeCap receives no evaluation

### Requirement: JadeCap gate trace and synthetic replay acceptance

JadeCap SHALL expose its causal setup and source lineage, effective lookback, gate outcome and intention geometry through existing analysis and strategy delivery. Combined acceptance SHALL verify independent activation, unchanged TTFM decisions, and registration-order invariance using synthetic replay.

#### Scenario: An active JadeCap trade blocks a second otherwise qualifying setup

- **GIVEN** a qualified JadeCap setup with a previous JadeCap entry or trade still unresolved after P4 feedback
- **WHEN** the strategy evaluates the setup watermark
- **THEN** it records the active-trade gate reason and the blocked setup's outside and location evidence IDs without submitting an entry or changing the active trade's state

#### Scenario: JadeCap-only known answers and named boundary failures

- **GIVEN** synthetic bullish and bearish setups and fixtures for strictness, insufficient history, expiry, and invalidation
- **WHEN** JadeCap evaluates independently of TTFM
- **THEN** its ordered evidence, entry geometry and eligibility, and gate and protection reasons match the fixture expectations

#### Scenario: Reversed real provider registration produces identical results

- **GIVEN** the combined same-direction, opposing, and existing-exposure fixtures
- **WHEN** each fixture replays with fresh instances and reversed analysis and strategy factory registration
- **THEN** its capability bindings, causal evidence, arbitration decisions, and canonical results are identical

#### Scenario: Future prices do not rewrite an earlier JadeCap decision

- **GIVEN** two replays share the same bars through a JadeCap decision watermark
- **WHEN** prices differ only after that watermark
- **THEN** earlier JadeCap evidence, strategy decisions, and arbitration agree under the existing prefix-invariance contract
