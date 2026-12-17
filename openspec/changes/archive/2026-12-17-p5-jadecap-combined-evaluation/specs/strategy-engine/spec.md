# Spec Delta

## ADDED Requirements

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
