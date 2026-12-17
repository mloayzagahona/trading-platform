# backtesting Specification

## Purpose

Define deterministic local `BACKTEST` replay execution: risk validation and reservation, all-or-nothing OHLC order simulation, costs and ledger accounting, equity and metrics reporting, canonical result hashing, atomic unique-run publication, failure propagation, and the P4 synthetic acceptance fixtures.

## Requirements

### Requirement: P4-R01 Plan and configuration validation

Before opening the replay source, the platform SHALL validate `trading.backtesting`, contract metadata and tick and effective point-value facts, calendar revision, enabled profiles, provider bindings, and P4 policy compatibility; missing, unknown, malformed, unsupported, or contradictory values SHALL reject the plan with one structured diagnostic.

#### Scenario: Reject invalid backtesting configuration

- **GIVEN** a P4 run with a missing `trading.backtesting` field, an unknown field, a malformed decimal, a negative cost, an unsupported policy token, or `initial-capital` that is not positive
- **WHEN** the run plan is resolved before the market-data source opens
- **THEN** startup fails with one structured diagnostic identifying the configuration property and reason and opens no source

#### Scenario: Reject invalid instrument facts

- **GIVEN** contract metadata with a nonpositive tick size, a nonpositive effective point value, conflicting `pointValue` and `multiplier` values, or no currency
- **WHEN** the P4 run plan is validated
- **THEN** the plan is rejected before the source opens with a diagnostic naming the contract and cause

#### Scenario: Record effective identities in the run manifest

- **GIVEN** a valid P4 configuration and validated inputs
- **WHEN** the run succeeds
- **THEN** the run manifest records the effective semantic configuration identity, instrument facts, enabled profiles, provider versions and bindings, cost and policy versions, and input digest identities

### Requirement: P4-R02 Deterministic watermark phases

For each closing interval, the platform SHALL run fixed phases: publish the unchanged P1 snapshot; simulate eligible orders on that interval's `1m` OHLC; queue feedback and update ledger and exposure; evaluate analysis; evaluate strategies with queued feedback; arbitrate, validate, and reserve; submit next-interval orders and queue post-evaluation feedback; journal and mark equity. Post-evaluation feedback SHALL reach strategies at the next watermark. When a snapshot's `publishedAt` is later than its watermark, phases 6–7 SHALL use `snapshot.publishedAt()` as the decision/submission/request timestamp, so orders and requests never become eligible before publication or act retroactively on an interval starting earlier.

#### Scenario: Same-watermark fill reaches the strategy at that watermark

- **GIVEN** an entry order that fills on the `1m` interval ending at watermark W
- **WHEN** W is processed
- **THEN** the simulation result is in the report queue delivered to strategies at W and ledger exposure already reflects the position before strategy evaluation

#### Scenario: A close-derived intention cannot fill in its signal interval

- **GIVEN** a strategy emits an intention while evaluating snapshot W
- **WHEN** orders are submitted after evaluation at W
- **THEN** the earliest eligible fill interval ends after W and no fill or order mutation occurs inside the already processed interval

#### Scenario: Post-evaluation feedback waits for the next watermark

- **GIVEN** an intention is rejected by arbitration or risk validation at watermark W
- **WHEN** strategy feedback is queued at W
- **THEN** its idempotent `REJECTED` report is delivered in the strategy input at the next watermark and never triggers a retroactive order at W

#### Scenario: Delayed publication never fills retroactively

- **GIVEN** an intention submitted from a snapshot whose `publishedAt` is later than its watermark
- **WHEN** simulator processes intervals that start before that publication timestamp
- **THEN** the order cannot fill on those intervals, availability/expiry validation uses the publication timestamp, and any exit/target request cannot activate before that timestamp

#### Scenario: Closures cannot fill orders

- **GIVEN** a resting order whose expiry spans a scheduled market closure
- **WHEN** replay crosses that closure without scheduled trading minutes
- **THEN** no fill occurs during the closure and the order is only evaluated on eligible scheduled intervals

### Requirement: P4-R03 Risk capacity and reservation

After arbitration, the platform SHALL reserve one pending entry's frozen planned risk before placing its simulated order, enforce one pending entry or position per contract, and reject entries exceeding available risk or `max-risk-per-trade`, when equity is nonpositive, or when exposure exists. Reservations SHALL release exactly once on rejection, cancellation, or expiry and transfer once on fill; risk-reducing requests SHALL never be blocked. When rounded two-decimal frozen planned risk is zero, the entry SHALL be rejected with `PLANNED_RISK_TOO_SMALL` and SHALL not construct an accepted decision.

#### Scenario: Reserve before placement and block a second entry

- **GIVEN** an accepted entry intent for a contract with available capital
- **WHEN** the intent is risk-validated and a second intent for the same contract arrives while the first is pending or open
- **THEN** the first reserves its planned risk before its order is submitted and the second is rejected for existing exposure

#### Scenario: Reject insufficient risk capacity or cap

- **GIVEN** a selected intent whose frozen planned risk exceeds available risk, exceeds the configured `max-risk-per-trade` cap, or arrives while equity is nonpositive
- **WHEN** risk validation runs
- **THEN** the intent is rejected with a stable reason and no order is created

#### Scenario: Release or transfer a reservation exactly once

- **GIVEN** a pending entry with a reserved risk amount
- **WHEN** it is rejected, cancelled, or expired, or when duplicate acknowledgements arrive; alternatively when its order fills
- **THEN** cancellation, rejection, or expiry releases the reservation exactly once and a fill transfers it to the open position without double counting

#### Scenario: Sub-cent planned risk rejects instead of throwing

- **GIVEN** a valid tick-aligned intent whose computed positive planned risk rounds to `0.00` at two decimal places
- **WHEN** risk validation runs
- **THEN** the decision is `REJECTED` with `PLANNED_RISK_TOO_SMALL`, zero approved quantity, no reservation, no order, and no constructor failure

#### Scenario: Risk-reducing requests bypass capacity blocks

- **GIVEN** a pending entry cancel request or an open-position exit request
- **WHEN** available risk or exposure capacity would block new entries
- **THEN** the cancellation and exit requests are still applied

### Requirement: P4-R04 Intent validation, rejection, and feedback

After arbitration, the platform SHALL validate supported entry policy, tick-aligned prices, configured contract and quantity, unique intent identity within the run, availability not after the decision/publication timestamp, positive exclusive expiry at that timestamp, compatible risk settings, and capacity. Invalid and every arbitration-rejected intent SHALL create no order, appear in `rejected-signals.csv`, and queue one idempotent `REJECTED` report with its stable reason for the next watermark.

#### Scenario: Risk validation rejects an invalid selected intent

- **GIVEN** a selected intent with an off-tick price, unsupported entry policy, wrong quantity or contract, duplicate intent ID, availability after the decision timestamp, or expiry not strictly after the decision timestamp
- **WHEN** the intent is risk-validated
- **THEN** a `RiskDecision` records rejection with a stable reason, zero orders are created, the signal appears in `rejected-signals.csv`, and one `REJECTED` report is queued for the next watermark

#### Scenario: Arbitration losers and opposing batches receive rejection feedback

- **GIVEN** two enabled profiles where one intent loses by priority, both constitute an opposing batch, or an intent is blocked by existing exposure
- **WHEN** arbitration completes at watermark W
- **THEN** every rejected candidate appears in `rejected-signals.csv` and receives one idempotent `REJECTED` report carrying the arbitration reason at the next watermark so its profile clears its armed state

#### Scenario: Duplicate intent identity never creates a second order

- **GIVEN** an intent identity that was already processed in the run
- **WHEN** the same identity is presented again
- **THEN** the duplicate is rejected without creating a second order and repeat report delivery does not transition strategy state twice

### Requirement: P4-R05 Entry order semantics

Accepted entries SHALL fill all-or-nothing on the tick grid: market at next eligible open with adverse slippage; stop at trigger or worse gap open plus slippage; limit only on strict trade-through at the limit with no slippage or improvement. Fills respect availability, publication/submission time, and closures, never filling in an interval that starts before order availability; with exclusive expiry only intervals `[s,e)` where `e <= expiresAt` qualify, expiry across an interval cancels `INTRA_BAR_EXPIRY`, and expiry at or before start expires first.

#### Scenario: Market entry fills at next eligible open

- **GIVEN** an accepted market entry submitted after watermark W
- **WHEN** the next eligible interval opens at price P
- **THEN** the entry fills all-or-nothing at P adjusted adversely by one configured slippage tick, not inside the signal interval

#### Scenario: Resting stop and gap-through behavior

- **GIVEN** a long resting stop at trigger T and a short resting stop at trigger T
- **WHEN** the bar trades through T, or opens beyond T in the adverse direction
- **THEN** the trigger fill is T with adverse slippage in the first case and the worse opening price with adverse slippage in the gap case

#### Scenario: Limit touch is not a fill but strict trade-through is

- **GIVEN** a resting buy limit or sell limit
- **WHEN** price merely equals the limit versus trades strictly beyond it
- **THEN** equality produces no fill and strict trade-through fills at the limit price with no slippage or price improvement

#### Scenario: Expiry interval boundaries are conservative

- **GIVEN** a pending entry expiring at instant E
- **WHEN** an interval ends exactly at E, lies strictly across E, or starts at or after E
- **THEN** the ending-at-E interval remains eligible, the interval spanning E produces no fill and an `INTRA_BAR_EXPIRY` cancellation, and the at-or-after-E interval is cancelled as expired before processing

#### Scenario: Availability and closure gates prevent fills

- **GIVEN** an order whose availability or delayed-publication submission timestamp is later than an interval start, or an interval in a scheduled closure
- **WHEN** the simulator considers the order
- **THEN** no fill occurs before availability or during a closure

### Requirement: P4-R06 Protective exits and ambiguity

On entry fill the platform SHALL attach protective stop and target. Stop protection is active on the entry interval; target becomes active from the following interval after fill feedback and any target modification; a modification received at decision timestamp T never activates for an interval starting before T. Stop fills at stop or worse gap open plus adverse slippage; target requires strict trade-through at target without improvement. If both are reachable in one interval, `STOP_FIRST` fills only the stop and records ambiguity; at most one exit fill per position.

#### Scenario: Same-interval stop protection on the entry bar

- **GIVEN** an entry that fills during an interval whose range also reaches the protective stop
- **WHEN** the entry interval is simulated
- **THEN** the stop exit occurs after the entry fill at the stop with adverse slippage, is marked as same-interval protection, and the target is not active

#### Scenario: Target becomes active after fill feedback and target modification

- **GIVEN** an entry fill at watermark W and a strategy target modification delivered at W
- **WHEN** the next interval is processed
- **THEN** the modified target is active; without a modification the original intent target is active from that next interval

#### Scenario: Stop-first ambiguity within one OHLC bar

- **GIVEN** an open position whose stop and strict target are both reachable within one interval's OHLC
- **WHEN** the interval is simulated
- **THEN** only the stop exit fills under `STOP_FIRST` with an ambiguity reason and no target fill occurs

#### Scenario: Target strict trade-through and gap stop

- **GIVEN** an open position with a target limit and protective stop
- **WHEN** the bar touches but does not strictly exceed the target, or gaps through the stop
- **THEN** the target touch does not fill, while a strictly traded target fills at the target without improvement and a gapped stop fills at the worse opening price with adverse slippage

### Requirement: P4-R07 Requests, cancellation, and expiry

On `CANCEL_ENTRY`, the platform SHALL cancel the matching pending entry before the next eligible interval, prevent its fill, and emit `CANCEL_ACKNOWLEDGED` at the next watermark. On `EXIT_POSITION`, it SHALL submit a next-interval market exit and emit `FLAT_CONFIRMED` only after the closing fill. Requests SHALL match profile ID, contract ID, and target intent or position; mismatched or unknown requests are ignored without mutating another profile's or contract's order or position. Requests timestamped at `snapshot.publishedAt()` SHALL not act retroactively. An already-terminal cancel target is acknowledged `ALREADY_TERMINAL` once without changing fills; repeated requests for the same terminal order produce no further feedback or report-counter change; at most one terminal acknowledgement is issued per order.

#### Scenario: Cancel request prevents the next-interval fill

- **GIVEN** a pending entry and a `CANCEL_ENTRY` request evaluated at watermark W
- **WHEN** the next eligible interval is processed
- **THEN** the entry is cancelled before the interval, cannot fill, and the strategy receives a `CANCEL_ACKNOWLEDGED` report at that next watermark

#### Scenario: Exit request fills next open and confirms flat only on fill

- **GIVEN** an open position and an `EXIT_POSITION` request at watermark W
- **WHEN** the next eligible interval opens
- **THEN** a market exit fills at that open with adverse slippage and `FLAT_CONFIRMED` with the fixed reason token is delivered only after the fill closes the position; the request alone is not reported as flat

#### Scenario: Requests do not act retroactively

- **GIVEN** an entry fill processed in the interval ending at watermark W and a cancel or exit request evaluated at W
- **WHEN** phase processing runs at W
- **THEN** the fill is applied once before the request, which affects only later intervals

#### Scenario: Cancellation ownership is enforced

- **GIVEN** a pending entry or open position owned by one profile and contract
- **WHEN** a cancel or exit request arrives with a different profile ID or contract ID
- **THEN** the request is ignored without cancelling the entry, creating an exit order, or releasing reservation

#### Scenario: Terminal and expiry acknowledgements are deduplicated

- **GIVEN** a cancel request for an already-terminal order, repeated cancel requests, or the restricted profile's expiry cancellation racing the simulator's own expiry termination in one phase
- **WHEN** the requests are processed
- **THEN** the first terminal acknowledgement is authoritative, one redundant request receives one `ALREADY_TERMINAL` acknowledgement, further repeats produce no feedback or report-ID counter change, fills are unchanged, and capacity is not released twice

### Requirement: P4-R08 Costs, P&L, and risk denominator

The platform SHALL compute gross price P&L from side, entry and exit prices, effective point value, and quantity; deduct fees once per fill side and separately accounted spread whose entry and exit shares sum exactly to the rounded full configured spread (entry half rounded `HALF_UP` to two decimals, exit the remainder) without double-counting slippage; never violate or improve a limit fill. It SHALL round, freeze, and use planned risk at the risk decision as the R denominator, rejecting rounded zero risk with `PLANNED_RISK_TOO_SMALL`, and mark cash, realized, unrealized, and equity at each watermark. Executable prices retain exact tick-grid precision while monetary values round to two decimals.

#### Scenario: Hand-calculated costs match the POC example

- **GIVEN** planned entry 20000, stop 19990, one contract, point value 2.00, tick 0.25, fee 0.40 per side, one slippage tick, and one spread tick
- **WHEN** market entry fills at 20000.25 and the protective stop fills at 19989.75
- **THEN** gross P&L is -21.00, fees total 0.80, separately accounted spread is 0.50, net P&L is -22.30, and frozen planned risk is 22.30

#### Scenario: Planned risk formula and frozen R denominator

- **GIVEN** an accepted entry intent with planned entry, stop, quantity, effective point value, configured fees, spread, and slippage
- **WHEN** the risk decision is accepted
- **THEN** planned risk equals the stop distance in currency plus round-trip fees plus round-trip spread plus estimated adverse slippage for a non-limit entry leg and the protective stop leg, and that positive amount is frozen as the R denominator even when gap loss exceeds R

#### Scenario: Equity marks open positions without double counting costs

- **GIVEN** an open position after entry costs were deducted and a watermark whose `1m` close is the mark price
- **WHEN** equity is marked for that watermark
- **THEN** equity equals cash plus open-position gross unrealized P&L, costs are not deducted again at mark time, and exit realizes gross P&L net of exit costs

#### Scenario: Odd-cent spread and fine-tick prices remain exact

- **GIVEN** a full configured spread that rounds to an odd cent and tick-grid prices with more than two decimal places
- **WHEN** entry and exit fills are applied
- **THEN** entry plus exit spread cost equals the rounded full spread exactly without overcharge, fill/position/trade prices keep tick precision, and monetary P&L/equity still round to two decimals

#### Scenario: Limit fills receive no slippage

- **GIVEN** a limit fill at its limit price
- **WHEN** costs are applied
- **THEN** the executable price equals the limit price with zero slippage and the separate spread and fee ledger entries still apply

### Requirement: P4-R09 End of data

When replay ends, the platform SHALL cancel every pending entry as `CANCELLED_END_OF_DATA`, retain any open position marked at the final available `1m` close, and report open exposure and unrealized P&L separately from closed trades. It SHALL never fabricate a closing fill or `FLAT_CONFIRMED`, never reset unresolved exposure to flat, and SHALL exclude still-open positions from `trades.csv`.

#### Scenario: Cancel pending entries at end of data

- **GIVEN** a pending entry order when the replay stream ends
- **WHEN** finalization runs
- **THEN** the order is marked `CANCELLED_END_OF_DATA` with no fabricated fill and no fabricated flat confirmation

#### Scenario: Mark open exposure without inventing a close

- **GIVEN** an open position at end of data with a final available `1m` close
- **WHEN** reports are published
- **THEN** the position remains open, is marked at that close, appears in open exposure with unrealized P&L separate from closed-trade metrics, and does not appear in `trades.csv`

### Requirement: P4-R10 Result artifacts and ordering

When a P4 run succeeds, it SHALL publish a versioned artifact suite: `run-manifest.json`, `signals.csv`, `rejected-signals.csv`, `orders.csv`, `fills.csv`, `trades.csv`, `equity-curve.csv`, `events.jsonl`, and `backtest-results.json` with schema versions and units. Records SHALL be deterministically ordered by watermark, phase, profile ID, and stable IDs as applicable; empty, zero-order, zero-trade, and open-position runs SHALL still publish all artifacts with headers and explicit zero or null values.

#### Scenario: Publish the complete linked artifact suite

- **GIVEN** a successful P4 backtest run with at least one signal and trade
- **WHEN** publication completes
- **THEN** all nine artifacts exist with documented schemas and units, signals contain every pre-arbitration intention with arbitration, risk, and order linkage, rejected signals carry reasons, orders include attached protective orders and terminal status, fills contain complete fill linkage/prices/costs/interval data, trades contain only closed trades, the equity curve has one marked point per watermark, and events form the ordered logical journal

#### Scenario: Empty and zero-order runs still publish every artifact

- **GIVEN** a P4 run with no strategy enabled or no signal emitted
- **WHEN** publication completes
- **THEN** all nine artifacts exist with headers and explicit zero counts or null metrics and no fabricated trades or orders

#### Scenario: Open positions stay out of closed trades

- **GIVEN** a run ending with an open position
- **WHEN** artifacts are published
- **THEN** `trades.csv` excludes the open position and `backtest-results.json` reports the open exposure separately

### Requirement: P4-R11 Metrics and traceability

The platform SHALL compute gross and net P&L, closed-trade count, win rate, profit factor, net expectancy R, maximum drawdown in currency and percentage against prior peak, cost attribution for fees, spread, and slippage, and separate open exposure. Undefined metrics SHALL be null with an explicit reason. Orders SHALL link to risk decision, intent, and evidence lineage; run manifest SHALL include input digests, configuration identity, instrument facts, versions, profiles, and bindings.

#### Scenario: Hand-calculated metrics and cost attribution

- **GIVEN** one closed long trade with net P&L -4.30 and frozen planned risk 6.30 from initial equity 10000.00
- **WHEN** results are computed
- **THEN** trade count is 1, win rate is 0.000000, profit factor is 0.00, net expectancy R is -0.682540, maximum drawdown is 4.30 and 0.0430% of peak equity, and fees, spread, and slippage attribution match the hand calculation

#### Scenario: Undefined metrics are null with reasons

- **GIVEN** a run with no closed trades, and separately a run with closed winners but no losing trades
- **WHEN** metrics are computed
- **THEN** expectancy and win rate are null with `NO_CLOSED_TRADES` in the first case, and profit factor is null with `NO_LOSING_TRADES` in the second, without dividing by zero or manufacturing a trade

#### Scenario: Orders carry complete lineage

- **GIVEN** a simulated order created from an accepted intent with evidence IDs
- **WHEN** `orders.csv` and `events.jsonl` are published
- **THEN** the order links through stable IDs to its risk decision, intent, and evidence lineage, and the run manifest copies the core-typed input digests and instrument facts supplied by the application

### Requirement: P4-R12 Canonical result hash

On completion, the platform SHALL compute one SHA-256 canonical result hash over the canonical serialization of the ordered manifest identity, signals, rejected signals, orders, fills, trades, equity curve, events, and result summary. The hash SHALL exclude run identifier, output directory, wall-clock times, process duration, operational log text, and all host-specific paths while retaining logical timestamps, ordered decisions, fills, effective configuration, and input digests.

#### Scenario: Equivalent runs in separate JVMs produce equal hashes

- **GIVEN** the same canonical inputs, effective configuration, and executable replayed in two independent JVMs using different output directories and mount paths
- **WHEN** both runs complete
- **THEN** their canonical result hashes are identical, fill rows participate in the hash, and their unique run-directory names and operational reservation/staging names are absent from hashed artifacts

#### Scenario: Canonical semantic configuration excludes paths

- **GIVEN** a P4 semantic configuration validated from different absolute paths
- **WHEN** its canonical rendering and hash are computed
- **THEN** absolute data-file paths, the results parent, and per-run directories are excluded, while input file identity enters only through the recorded file digests

#### Scenario: Operational metadata does not participate

- **GIVEN** a completed P4 run
- **WHEN** run identifier, wall-clock timing, duration, or operational log text is changed without changing logical inputs or events
- **THEN** the canonical result hash is unchanged

### Requirement: P4-R13 Atomic publication and failure

Each P4 run SHALL atomically reserve a fresh unique `run-NNNN` directory under the results parent, write into a uniquely named temporary sibling owned by that run, and publish atomically only after complete success; concurrent runs SHALL never share an identifier or staging path, no prior run SHALL be overwritten, and a publisher SHALL never delete another run's staging directory. A failed run SHALL publish no success manifest or partial artifacts, and an allocated failed directory SHALL contain only `run-manifest.json` marked `FAILED` with a structured diagnostic. CLI success SHALL print actual `ReplayCompleted orders=<count>` and the run directory; non-P4 runs keep legacy behavior.

#### Scenario: Concurrent or repeated runs never overwrite prior output

- **GIVEN** two successful or failing P4 runs using the same results parent concurrently
- **WHEN** both reserve and publish
- **THEN** each claims a distinct unique run directory, uses its own staging directory, publication is atomic, and neither overwrites or deletes the other's artifacts or staging

#### Scenario: Failed allocated run publishes only a failed manifest

- **GIVEN** a P4 run that fails after its run directory was allocated, such as an injected provider, strategy, renderer, or publication failure
- **WHEN** the run terminates
- **THEN** the CLI exits nonzero without printing `ReplayCompleted`, no success artifacts or hashes exist, and the allocated directory contains only `run-manifest.json` marked `FAILED` with a structured diagnostic

#### Scenario: Successful P4 CLI reports actual orders and run directory

- **GIVEN** a successful P4-mode CLI replay with a known simulated order count
- **WHEN** the CLI completes
- **THEN** stdout contains `ReplayCompleted orders=<count>` with the actual count and identifies the published run directory, and no legacy `manifest.json` is written

#### Scenario: Non-P4 runs keep legacy behavior

- **GIVEN** a replay without bound `trading.backtesting`
- **WHEN** the CLI completes
- **THEN** the existing listener chain, path-inclusive `manifest.json`, and `ReplayCompleted orders=0` behavior remain unchanged

### Requirement: P4-R14 Determinism and prefix invariance

The platform SHALL use no wall clock, random generator, host timezone, filesystem ordering, hash-map iteration order, or mutable cross-run state in logical decisions, fills, reports, or canonical hashing. Future data perturbation after a prefix SHALL leave earlier decisions, risk decisions, orders, fills, closed trades, events, and marked equity unchanged; fresh-instance equivalent runs with reversed registration SHALL reproduce outcomes and hashes.

#### Scenario: Prefix invariance under future data changes

- **GIVEN** a replay processed through watermark W and a copy with later bars appended or perturbed
- **WHEN** both runs replay from the start
- **THEN** all decisions, risk decisions, orders, fills, closed trades, events, and marked equity points through W are unchanged

#### Scenario: Reversed registration order and fresh instances

- **GIVEN** two equivalent runs with fresh instances and reversed provider registration order
- **WHEN** both complete
- **THEN** their logical outcomes and canonical hashes are identical

### Requirement: P4-R15 Failure propagation

If a required analysis provider, strategy, risk rule, simulator invariant, ledger rule, renderer, or publication step throws or detects an inconsistency, the platform SHALL fail the run with one diagnostic identifying the applicable watermark, profile, contract, and cause where available. It SHALL not publish a success artifact, report unresolved exposure as flat, or continue with a partial result batch; a malformed constructed intent SHALL fail the run rather than become a rejected signal.

#### Scenario: Provider or strategy failure fails closed

- **GIVEN** a required provider, strategy, ledger rule, or renderer throws during processing
- **WHEN** the error is raised at a watermark or publication step
- **THEN** the run fails with one diagnostic carrying available watermark, profile, contract, and cause context, and no success artifact or partial batch is published

#### Scenario: Malformed intent construction fails the run

- **GIVEN** a strategy attempts to construct a `TradeIntent` with wrong-side geometry, nonpositive prices, or `availableAt` not before `expiresAt`
- **WHEN** the unchanged core constructor rejects the value
- **THEN** the run fails under failure propagation instead of emitting a rejected signal or creating an order

### Requirement: P4-R16 End-to-end known-answer replay

The committed `data/synthetic/p4-replay` fixture, derived from the frozen P3 generator and calendar with exact calendar revision `MNQ-P4-SYNTHETIC-v1`, frozen digests, and only the documented March 9 10:01 and 10:02 EDT M1 overrides, SHALL reproduce the documented TTFM entry, fill feedback, exit request, simulated exit, costs, equity, metrics, report rows, and canonical hash from base bars alone without altering the P3 fixture.

#### Scenario: Documented P4 trace and reports

- **GIVEN** the `MNQ-P4-SYNTHETIC-v1` fixture and baseline backtesting configuration
- **WHEN** the replay runs from base bars through the March 9 10:02 EDT watermark
- **THEN** the TTFM 10:00 EDT long intention produces a 10:01 EDT stop entry at 21500.25, an actual-fill room-failure exit request, and a 10:02 EDT market exit at 21498.75, with net P&L -4.30, final equity 9995.70, planned risk 6.30, one closed trade, and the documented report rows and canonical hash

#### Scenario: End-of-data variant retains open exposure

- **GIVEN** the same fixture replayed only through the 10:01 EDT watermark without the exit interval
- **WHEN** the run finalizes
- **THEN** the open position remains marked at the final `1m` close, is reported as open exposure with unrealized P&L, and no closing fill or fabricated flat confirmation is produced

#### Scenario: P3 fixture and decisions remain unchanged

- **GIVEN** the frozen P3 fixture and its digests
- **WHEN** the P4 fixture is added and P4 acceptance runs
- **THEN** the P3 fixture files and digests are unchanged and the P3 known-answer decisions remain identical

### Requirement: P4-R17 Focused simulator and reporting scenarios

Focused hand-calculated scenarios SHALL pass for risk rejection and reservation, market, stop, and limit entry semantics (long and short), gaps, expiry boundaries, same-interval protection and ambiguity, target rearm, protective request ownership/deduplication, delayed publication, fine-tick and odd-cent spread precision, end-of-data exposure, metric nullability, failure publication, concurrent allocation/publication, reversed provider registration, and canonical hash repeatability, including the POC section 11 hand calculation.

#### Scenario: Risk and expiry boundary scenarios pass

- **GIVEN** focused fixtures for off-tick prices, unsupported policy, quantity and contract mismatch, duplicate intent, expiry boundaries, limit touch versus trade-through, gap stops, and occupied exposure
- **WHEN** each focused scenario runs
- **THEN** each produces its documented rejection reason or fill outcome with zero unexpected orders

#### Scenario: Protective request and target rearm scenarios pass

- **GIVEN** focused fixtures for `CANCEL_ENTRY`, `EXIT_POSITION`, same-interval stop protection, `STOP_FIRST` ambiguity, and TTFM fill at 21500.25 with objective 21504.75
- **WHEN** each scenario runs
- **THEN** cancels and exits affect only future intervals, same-bar protection and ambiguity match the documented prices, and TTFM emits target modification 21504.75 before the next interval while objective 21504 requests exit instead

#### Scenario: Reporting and publication scenarios pass

- **GIVEN** focused fixtures for no closed trades, no losing trades, hand-calculated equity and metrics, failure publication, and two runs into one results parent
- **WHEN** each scenario runs
- **THEN** metrics are null with the documented reasons where undefined, hand calculations match, failed runs publish only the failed manifest when allocated, and runs get distinct directories with equal canonical hashes across independent JVMs

### Requirement: P4-R18 Regression and offline composition

Adding P4 SHALL preserve P1 snapshot ordering and provenance, P2 causal analysis and empty-plan delivery, P3 strategy decisions, arbitration, and plugin proof, and zero-order behavior with no strategy enabled. The packaged CLI SHALL replay the P4 fixture offline with networking disabled and no AI, broker, database, or observability sidecar. P4 production code SHALL not import strategy implementations or broker libraries, and `trading-core` SHALL stay JDK-only.

#### Scenario: Packaged offline P4 CLI replay succeeds

- **GIVEN** the packaged CLI, the committed P4 fixture, and networking disabled
- **WHEN** the CLI replays with the P4 configuration
- **THEN** it exits 0, publishes the complete artifact suite and canonical hash, and creates no dependency on external services

#### Scenario: P0 through P3 behavior remains intact

- **GIVEN** the existing P0 smoke fixture, P1 valid-session fixture, P2 analysis seams, and P3 TTFM and synthetic plugin replay tests
- **WHEN** the P4 composition is added
- **THEN** existing snapshots, analysis results, strategy decisions, arbitration outcomes, plugin separation, and legacy manifest and zero-order behavior remain unchanged

#### Scenario: Architecture boundaries remain enforced

- **GIVEN** the production classes of `trading-core` and `trading-backtesting`
- **WHEN** architecture checks run
- **THEN** `trading-core` depends only on JDK types, `trading-backtesting` imports no strategy or market-data implementation or broker library, and no live or broker network path is composed
