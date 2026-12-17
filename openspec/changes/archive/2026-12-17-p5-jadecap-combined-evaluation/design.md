# Design

## Context

See `proposal.md` for motivation and the reviewed standalone EARS contract for behavior. The implementation seams and constraints are:

- `trading-core` already defines JDK-only analysis/strategy provider contracts, `EvidenceResult`, `TradeIntent`, `ProtectiveRequest`, and `TargetModification`; do not change these contracts for P5.
- `trading-analysis` provides the existing detector pattern: one provider descriptor declares capability IDs and each run receives a fresh `AnalysisInstance`. `EvidenceResult` carries source bars, availability, direction, identity, and string attributes.
- `trading-app` composes effective providers from enabled profile IDs. `InstalledProviders` currently installs TTFM analysis and strategy providers; `StrategyConfiguration` resolves analysis providers before validating enabled strategies.
- `StrategyPlanValidator` checks required capabilities only for enabled profiles. It rejects missing and ambiguous producers before replay.
- `StrategyEngine` evaluates every enabled profile before arbitration. `SameWatermarkArbiter` rejects exposed contracts and opposing batches, then chooses same-direction entries by ascending priority, profile ID, and intent ID. TTFM currently has priority 50.
- P4 already owns limit fills, fill feedback, target modification, protective requests, and exit simulation. The Java 25 Maven module boundaries keep `trading-core` JDK-only, engines separated, and Spring composition in `trading-app`.

## Goals / Non-Goals

**Goals:**

- Implement the approved JadeCap analysis and strategy behavior using existing snapshot, evidence, strategy, and execution-report seams.
- Register JadeCap analysis and strategy only when the JadeCap profile is enabled, preserving disabled-profile behavior and avoiding unnecessary provider evaluation.
- Make the existing same-direction priority rule choose TTFM before JadeCap without changing arbitration logic.
- Demonstrate isolated standalone and combined execution with deterministic synthetic fixtures and no changes to existing P3/P4 fixtures.

**Non-Goals:**

- Generalize the plugin registry, add a new shared kernel contract, or change the analysis binding algorithm.
- Alter TTFM rules, P4 replay phases, order/position ownership, simulator semantics, or risk accounting.
- Add historical optimization, performance claims, broker connectivity, paper trading, or live execution.

## Decisions

1. **Implement JadeCap analysis as a `trading-analysis` provider using existing evidence contracts.** Read only completed H1 bars present in each immutable market snapshot. Maintain per-run causal history to detect strict B1/B2 outside closure and evaluate the configured preceding-`N` rolling window. Emit outside-closure and location/EQ evidence with stable IDs, source bars, watermark, availability, effective lookback, and frozen range attributes. The provider may declare the JadeCap capabilities it produces together, so the existing exact-one-producer binding applies without registry changes. Use `NOT_READY`/no match until sufficient history exists; do not encode missing history as a passing or neutral setup. *Alternative rejected:* adding shared domain types or changing `EvidenceResult` in `trading-core` (forbidden by scope and unnecessary for this profile).

2. **Keep entry and lifecycle state in an independent `trading-strategies` profile.** The strategy consumes the required causal H1 evidence and manages trades on closed M1 snapshots. The M5 grid supplies the session cutoff. It creates one deterministic setup/intent identity and emits the existing `TradeIntent`, `ProtectiveRequest`, and `TargetModification` outputs. It uses the frozen midpoint and validated instrument facts for contract/tick/quantity, tracks fill and terminal feedback idempotently, and requests parent invalidation, time, and session exits without claiming fills. *Alternative rejected:* placing strategy lifecycle in the analysis provider (would mix evidence production with intent/execution state and compromise per-profile isolation).

3. **Use the existing profile activation and plan-validation path.** Extend application composition to include JadeCap factories only when its profile ID is enabled. Supply the existing calendar and validated P4 instrument/configuration facts to the installed provider. The existing validator then checks JadeCap’s required capabilities for enabled profiles only; missing or ambiguous producers fail before replay. Disabled JadeCap must not add a capability requirement, evaluation, or trace difference to TTFM-only runs. *Alternative rejected:* adding registry switches or making disabled providers evaluate and suppress output (would change generic registry behavior or introduce hidden execution).

4. **Express TTFM-first preference as configuration, not new arbitration behavior.** The arbiter sorts ascending numeric priority. Retain TTFM’s current priority `50` and configure JadeCap at `60`, so the existing deterministic winner rule selects TTFM for same-direction duplicates. The arbiter continues to reject opposing candidates as a batch and to block entries for exposed contracts. Protective requests remain outside entry arbitration. *Alternative rejected:* editing the arbiter or introducing strategy-specific branches (violates scope and turns a general deterministic policy into strategy logic).

5. **Use the existing P4 simulator as the only execution authority.** Retain exact EQ in evidence; round a long limit down and a short limit up to tick. Emit limit intentions with exclusive eligibility, structural stop, and planned fixed-R target; use the existing target-modification path for actual-fill 3R. Consume closed-bar feedback before requesting cancellation of a still-pending entry or exit of a still-open position; a request cannot undo a same-bar fill or protective exit. Preserve P4 strict limit trade-through, acknowledgements, risk validation, costs, and artifact reporting. *Alternative rejected:* same-bar cancellation precedence or strategy-owned fills (would override P4 or infer intrabar sequence).

6. **Keep P5 verification in additive synthetic fixtures.** Add a dedicated P5 fixture/generator or focused in-memory snapshots without modifying frozen P3/P4 fixture inputs. Cover provider predicates, strategy lifecycle, app composition/binding, same-watermark arbitration and exposure, calendar cutoffs, and prefix invariance. Reuse existing fixture harnesses where possible while asserting new P5 expectations separately. *Alternative rejected:* altering P3/P4 fixture bars or expected traces (would invalidate prior milestone evidence).

## Risks / Trade-offs

- [Generic `EvidenceResult` attributes are less type-safe than a dedicated domain record] → Keep capability IDs, kinds, attribute keys, and decimal rendering stable and validate them at the strategy boundary; do not widen the core API for one profile.
- [H1 bars can be truncated or separated by scheduled closures and data gaps] → Consume only completed snapshot bars, use the versioned calendar to distinguish scheduled closures from missing active-time bars, and reject invalid/non-adjacent windows.
- [A session cutoff request evaluated at the close would only fill after a reopen] → Request flattening at the start of the final scheduled M5 bucket and cap entry expiry at the same boundary. If that bucket begins at a scheduled reopen without a snapshot, use the last M1 close before the break; the queued exit can fill at the reopen. Use the calendar-derived holding deadline if earlier.
- [A wrong priority value could invert the TTFM/JadeCap result] → Assert the effective priorities (TTFM 50, JadeCap 60) in composition tests and verify results under reversed provider registration.
- [P5 changes could accidentally perturb existing TTFM/P4 behavior] → Keep all new providers gated by profile activation, preserve existing fixtures/digests, and run P3/P4 regression and offline verification.
- [3R target geometry may not land exactly on a tick for every instrument] → Round conservatively away from entry using validated tick size, test long/short and fractional tick arithmetic, and report price R separately from fees and spread.

## Migration Plan

No external or persisted data migration is required. JadeCap is opt-in and disabled by default; existing TTFM-only behavior remains unchanged. Rollback is a revert of the P5 change. After implementation and verification, link the accepted standalone EARS specification in `progress.md`, sync approved capability deltas, and archive the change through the maintainer workflow.
