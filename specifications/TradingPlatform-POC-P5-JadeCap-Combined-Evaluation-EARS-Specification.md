# MELG Trading Platform — P5 JadeCap and Combined Strategy Evaluation EARS Specification

**Status:** Implemented, verified, and [archived](../openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/).

**Parent:** [Trading Platform POC Specification v0.1, §§4.2–5.3 and §10.3](TradingPlatform-POC-Specification-v0.1.md)

**Strategy authority:** [JadeCap Outside Bar Strategy Specification v0.1](Strategies/JadeCapOutsideBarStrategy-Specification.md), restricted by the POC and the P5 decisions recorded here. The reference is draft/research material: its formalizations and the P5 EQ/3R choices are engineering assumptions, not verified source rules or evidence of trading performance.

## 1. Purpose and acceptance boundary

P5 adds a restricted, independent JadeCap H1/M5 strategy profile and evaluates it alongside the existing restricted TTFM profile. The proof covers causal outside-bar and location analysis, profile configuration and capability binding, JadeCap entry and exit intentions, and deterministic same-watermark arbitration.

P5 runs locally in `BACKTEST` mode using synthetic fixtures. Strategy outputs are intentions and requests, not direct orders. P4 remains the owner of risk reservation, order simulation, fills, accounting, and reports. P5 does not change the trading kernel, analysis registry internals, replay, portfolio, or simulator source.

Synthetic outcomes establish behavior and reproducibility only. They are not historical validation, a statistical edge, or investment advice.

## 2. Effective P5 profile and decisions

| Setting | P5 value |
| --- | --- |
| Run and replay | Local `BACKTEST`; one configured contract per run; use the existing one-minute replay and calendar-aware aggregation. |
| Profile | Independent, disabled-by-default JadeCap outside-bar profile. H1 supplies setups, the calendar-aligned M5 grid supplies the session cutoff, and M1 supplies replay and execution observations. No completed-M5 price pattern gates entry. |
| Setup | Strict outside closure across two adjacent, completed H1 bars. |
| Location | Configurable `ROLLING_EXTREME`; 1–120 completed H1 bars, default 12, excluding the setup bar. |
| Entry | Frozen setup-range midpoint (50% EQ) as the limit reference; round long limits down and short limits up to a valid tick. Eligible only in the next eligible H1 interval during the configured instrument session. |
| Stop and target | One tick beyond the setup bar's opposite extreme; fixed gross 3R target based on actual fill-to-stop price risk, conservatively rounded to tick. |
| Management | Two H1 intervals from fill, counting the fill interval as interval one. Earlier configured session cutoff takes precedence. No overnight or weekend carry. |
| Combined evaluation | Existing same-watermark arbitration and exposure rules. Fixed priorities are TTFM 50 and JadeCap 60; lower values win same-direction duplicate entries. Opposing directions reject as a batch. |
| Unsupported variants | FVG, positional, CISD-confirmation entry variants, and hierarchical mode are excluded. |

The 12-bar location default, midpoint limit, stop buffer, fixed 3R target, and holding rule are frozen engineering/research baselines for this POC. They must not be described as independently verified native rules or profitable behavior.

`H1`, `M5`, and `M1` mean one hour, five minutes, and one minute. `EQ` means equilibrium, the midpoint of the frozen outside-bar range. For a bar *i*, `Oi`, `Hi`, `Li`, and `Ci` are its open, high, low, and close.

## 3. EARS requirements

### Configuration, analysis, and capability binding

**P5-R01 — Profile configuration and isolation.** Before replay begins, the platform shall validate the JadeCap profile's enabled state, H1/M5 aggregation settings (M1 is the replay base), location lookback from 1 through 120, contract tick metadata, session calendar, strategy API compatibility, priority, and required analysis bindings. The profile shall be disabled by default. An enabled profile shall receive fresh state per run; a disabled profile shall receive no evaluations and shall not require JadeCap-only capabilities. Invalid or unsupported configuration shall reject the run plan before replay.

**P5-R02 — Declared causal capabilities.** When JadeCap is enabled, the strategy plan shall require declared analysis capabilities for strict outside-bar detection and rolling-extreme/location plus frozen-range EQ evaluation. Providers shall report immutable, causally available results with source-bar identity and availability. The platform shall bind exactly one compatible provider to each required capability using the existing validation and binding behavior. A missing or ambiguous binding, unsupported capability, provider failure, or result unavailable at the decision watermark shall prevent the setup from qualifying; the platform shall not fabricate or infer missing evidence. Capability names, versions, and bindings shall be recorded in effective run configuration/provenance.

**P5-R03 — Completed-bar and calendar integrity.** When evaluating JadeCap evidence, the platform shall use completed bars only and order events by UTC instant. It shall not bridge an unexpected missing active-time bar, a malformed bar, a contract-roll boundary, or a non-adjacent H1 interval to create a pattern or reference window. Scheduled closures in the configured exchange calendar are not data gaps. A truncated or unavailable bar shall not qualify as a completed pattern bar or rolling reference bar.

### Outside-bar detection and location

**P5-R04 — Strict outside closure.** When two adjacent completed H1 bars are available, the platform shall evaluate the immediately preceding bar as B1 and the later setup bar as B2:

| Direction | Required B2 formation |
| --- | --- |
| Bullish | `L2 < L1` and `C2 > H1` |
| Bearish | `H2 > H1` and `C2 < L1` |

Equality shall not qualify for either the sweep or opposite-extreme close. The detector shall reject malformed OHLC, zero-range setup bars, missing expected intervals, and bars that are not yet available. It shall emit stable setup identity, direction, B1/B2 identities, range, confirmation instant, and availability. Outside-bar detection shall be independently testable from location qualification.

**P5-R05 — Rolling-extreme location.** When qualifying a setup with `ROLLING_EXTREME` lookback `N`, the location evaluator shall use exactly the `N` immediately preceding completed H1 bars, including B1 and excluding B2. It shall compute levels only from information available before B2:

- Bullish location qualifies when `L2 <= min(L[t-N] ... L[t-1])`.
- Bearish location qualifies when `H2 >= max(H[t-N] ... H[t-1])`.

Equality qualifies for location only; it does not relax the strict outside-closure predicates in P5-R04. `N` shall be configurable and default to 12. If any required reference bar is missing, invalid, unavailable before B2, or belongs to an invalid contract/data sequence, the setup shall be rejected rather than shortening or bridging the window. Location qualification shall be independently testable from outside-bar detection.

**P5-R06 — Frozen range and EQ.** When B2 qualifies, the platform shall freeze its high, low, and midpoint `EQ = (H2 + L2) / 2` using exact decimal or tick-safe arithmetic. Later bars shall not change the setup range or EQ. A long entry level shall be the 50% retracement `H2 - 0.50 × (H2 - L2)`; a short entry level shall be `L2 + 0.50 × (H2 - L2)`. These levels equal the frozen midpoint. The setup's immutable evidence shall identify the source bars and the effective lookback/configuration.

### Entry, invalidation, and position management

**P5-R07 — EQ limit entry and expiry.** After a valid setup, the strategy shall emit at most one directionally valid resting EQ-limit intention for the next eligible H1 interval. The eligible interval shall be the immediately following scheduled H1 interval and must fall within the configured instrument session. The intention shall expire at the interval's end or earlier session cutoff. It shall not be carried into a later H1 interval, session, or weekend. The strategy shall not claim a fill; P4's existing limit-order simulation semantics determine fills.

**P5-R08 — Pre-fill invalidation.** When a closed replay bar makes a touch or breach of the setup bar's opposite extreme observable (B2 low for a bullish setup or B2 high for a bearish setup), the strategy shall request cancellation if the EQ entry is still pending after processing P4 feedback for that bar. It shall also request cancellation on expiry or session cutoff while the entry remains pending. Requests affect future intervals only and do not acknowledge cancellation or confirm flat exposure.

**P5-R09 — Structural stop, target, and post-fill invalidation.** For a long fill, the protective stop shall be one contract tick below B2 low; for a short fill, one tick above B2 high. On actual fill, the strategy shall calculate initial price risk from actual fill price to the structural stop and request a fixed target three times that risk from actual fill. Round the target away from entry to a valid contract tick. Costs shall be accounted for by P4 and shall not be embedded in or represented as a guaranteed net 3R outcome. When a parent-extreme touch or breach is observable and P4 feedback still leaves an open position, the strategy shall request a next-interval exit. This includes a fill reported on the observation bar. Preserve any fill or protective exit that P4 already processed; never infer intrabar precedence, remove protection, or claim an exit fill.

**P5-R10 — Holding and session exits.** When a fill occurs, its H1 interval shall count as the first holding interval. Request a time exit at the end of interval two, unless session flattening takes precedence. The session flattening deadline is the start of the last scheduled M5 bucket containing an active minute. If that bucket starts at a scheduled reopen with no closed-M1 snapshot at the boundary, use the last active M1 close before the break instead so the exit can fill at the reopen. If the entry window reaches the flattening deadline, use it as the exclusive expiry so a position filled in the minute ending there can still be flattened. Exit requests execute on the next eligible M1 open through P4. No overnight or weekend holding is intended; if replay ends without a confirming fill, preserve unresolved exposure per P4. Use the versioned instrument calendar for boundaries, early closes, and daylight-saving transitions.

**P5-R11 — Single-attempt and exposure behavior.** A setup shall not emit duplicate entry intentions on repeated delivery of the same evidence. Existing pending or open exposure on the contract shall block new entries under the existing exposure contract. A rejection, expiry, invalidation, or cancellation shall be observed explicitly; the strategy shall not infer that an unresolved request is flat or reset unresolved state at a session boundary.

### Combined evaluation and acceptance

**P5-R12 — Same-watermark arbitration.** When TTFM and JadeCap evaluate the same watermark, the platform shall collect both enabled profiles' decisions before arbitrating entry intentions. Opposing long and short intentions for the same contract shall both be rejected as a batch, regardless of priority. Same-direction duplicates shall select at most one winner by configured priority, then stable profile ID and intent ID; the configured priority shall place TTFM ahead of JadeCap. Existing pending/open exposure shall block new entries. Protective cancellation and exit requests shall not compete as entry candidates. Registration order shall not change results.

**P5-R13 — Disabled and independent profile behavior.** When only JadeCap is enabled, it shall evaluate without requiring TTFM state or capabilities. When only TTFM is enabled, its decisions and trace shall be unchanged by the presence of a disabled JadeCap provider. When both profiles are enabled, both shall receive the same eligible watermark and participate in existing arbitration. When both are disabled, there shall be zero strategy evaluations, entry intentions, and arbitration winners. Disabled profiles shall not create orders indirectly through defaults or configuration.

**P5-R14 — Deterministic evidence and failures.** When a fixture runs, the platform shall record ordered evaluation watermark, profile, setup and source-bar identities, effective lookback, capability bindings, gate result/rejection reason, intention side/prices/availability/expiry, arbitration result, and cancellation/exit requests. Equivalent runs with fresh profile instances and reversed provider registration shall produce identical logical outcomes. Appending or perturbing bars strictly after a decision shall not change its earlier evidence, decision, or arbitration. A provider or strategy exception shall fail the run with profile and watermark diagnostics; it shall not publish a successful partial evaluation batch.

**P5-R15 — Synthetic acceptance matrix.** The P5 acceptance suite shall exercise, at minimum:

| Run | Required outcome |
| --- | --- |
| JadeCap only | A known-answer bullish and bearish setup produces the expected location evidence and next-interval EQ intention; named negative fixtures fail at the intended strictness, history, expiry, or invalidation gate. |
| TTFM only | Existing P3 known-answer and negative traces remain unchanged; disabled JadeCap receives no evaluation and imposes no binding requirement. |
| Both enabled | Same-direction duplicate intentions select TTFM by configured priority; opposing intentions are both rejected; existing exposure blocks new entries. Repeat with reversed registration and obtain the same result. |
| Neither enabled | Zero evaluations, intentions, arbitration winners, and order creation. |
| Configuration/binding negatives | Disabled JadeCap needs no JadeCap-only binding; enabled JadeCap with missing or ambiguous required analysis binding rejects before replay. Invalid lookback, bad bars, insufficient lookback, and missing expected active-time bars reject deterministically. |

P5 fixtures shall use synthetic data and assert exact event, direction, prices, availability, expiry, reasons, bindings, and arbitration outcomes. They shall not be represented as historical performance evidence.

## 4. Native-rule coverage and exclusions

| JadeCap reference area | P5 treatment |
| --- | --- |
| §§1–2, 4: independent H1/M5 model and strict outside closure | Implement the restricted independent profile and exact strict predicates in P5-R04. No inference of CISD or intrabar sequence from OHLC alone. |
| §§3, 5.1: configuration and location | Disabled-by-default configurable profile. Implement only `ROLLING_EXTREME`; default 12 preceding completed H1 bars, with exact causal window and equality behavior in P5-R05. Other location policies are excluded. |
| §§4, 5.2: range, EQ, and entry | Freeze B2 range and use the 50% EQ limit proxy for only the next eligible H1 interval. EQ and this entry policy are research assumptions. |
| §5.3: optional confirmation | FVG, positional, and CISD-confirmation entry variants, SMT modes, and protected-swing confirmation are excluded. |
| §5.4: risk and management | One-tick outside-range stop, fixed gross 3R target, parent-extreme exit, two-interval time exit, and earlier calendar session cutoff. These are engineering baselines; no performance or native-source verification is claimed. P4 remains responsible for costs and simulated fills. |
| §§6–8: lifecycle and integration | Strategy emits intentions and requests only. Existing strategy SPI, analysis binding, arbitration, exposure, replay, portfolio, and simulator contracts remain authoritative; no registry internals or execution ownership changes. |
| §§9–13: validation and research | Synthetic known-answer, negative, determinism, and composition tests are required. Historical expectancy, source-audio verification, paper trading, broker connectivity, and live trading are outside the POC. |

## 5. Scope boundaries

P5 may add the JadeCap strategy provider, required outside-bar and location/EQ analysis providers or detectors, profile configuration/composition, synthetic fixtures, tests, and documentation/provenance fields needed to expose effective bindings. It shall not change:

- shared trading kernel behavior, source, or contracts;
- analysis registry internals or generic provider discovery/binding algorithms;
- replay ordering, event clock, market-data publication, or bar aggregation;
- portfolio, risk reservation, simulated execution, simulator policies, or backtesting ownership;
- existing TTFM rules or P3 acceptance outcomes.

If implementation discovers that a prohibited subsystem change is necessary, stop and revise the specification/change for explicit approval rather than expanding scope silently.

## 6. Verification and handoff

Implementation shall follow the repository's Java 25 Maven verification gate and use synthetic fixtures. The implementation evidence shall include the four profile-combination runs in P5-R15, strict/equality and causal-window boundaries, session/expiry/invalidation cases, capability-binding negatives, deterministic arbitration under reversed registration, and unchanged P3 behavior.

This specification must be reviewed and approved before its requirements are copied into a new OpenSpec change. The maintainer creates that OpenSpec change after standalone specification approval; implementation then follows the approved OpenSpec tasks.
