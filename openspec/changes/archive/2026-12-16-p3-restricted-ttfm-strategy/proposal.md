# Proposal

## Why

P2 delivers causal analysis results through an ordered result-listener seam, but no strategy consumes them: there is no strategy SPI, no profile registry, no restricted TTFM profile evaluator, and no same-watermark intent arbitration. P3 delivers the first strategy seam and a restricted TTFM 2027 profile (POC-C04, POC-R05–POC-R10, POC §5.1, §5.3), proven by a known-answer synthetic M1 replay plus a second independent test-only strategy added without kernel changes.

## What Changes

- Add JDK-only strategy contracts in `trading-core`: strategy profile descriptor (stable profile ID, descriptive provider version, exact strategy SPI/API version, configured priority, declared required analysis capabilities), a strategy factory that creates a fresh per-run instance, a strategy input carrying the snapshot plus its complete immutable result batch, observable evidence classification (`INSUFFICIENT_HISTORY`, `NO_MATCH`, `MATCH`), `StrategyState`/`StrategyDecision`/`TradeIntent`/execution report records with reproducible identities, and a core arbitration interface invoked by `trading-backtesting`.
- Add a strategy-side plan validator in `trading-strategies` mirroring the analysis registry's rules over core-typed inputs: composition projects resolved descriptors and capability bindings from `trading-app`; validate profile IDs, configured priorities, exact strategy API compatibility, and required capability bindings; reject invalid plans before the replay source opens; enabled profiles receive fresh per-run state, disabled profiles are not bound or evaluated.
- Add causal analysis detectors in `trading-analysis` (daily C2/C3 bias with POI fallback and EQ, running wick and confirmed-wick generations, H4 closure confirmation, M15 CISD with 50%-body interruption and same-bar supersession, M15 sweep/FVG protected-swing context, H4 alignment, objective selection/consumption) emitting typed evidence through the additive core evidence contract; the profile evaluator consumes delivered results and never imports detector implementations.
- Add the restricted `TTFM_2027_POC_FIXED_H4_M15` profile evaluator in `trading-strategies` (state machine, 2R room, resting-stop entry geometry, expiry and cancellation rules, feedback/idempotency) implementing P3-R01–P3-R16 and the native coverage map.
- Add same-watermark batch arbitration: collect every enabled strategy decision, reject opposing eligible entries on one contract, choose at most one same-direction winner by ascending configured priority, stable strategy ID, then signal ID, block new entries when exposure exists, keep protective cancel/exit requests out of arbitration, and fail the run on a strategy exception without publishing a partial batch.
- Extend the delivery seam in `trading-app`: always run the snapshot-plus-results path after analysis, including under an empty analysis plan (deliver an immutable empty result batch), so zero-dependency strategies observe every watermark post-analysis; ordinary snapshot listeners and the non-empty plan keep their existing behavior.
- Extend the run manifest (`ProvenanceManifest` and its publisher) with structured fields for enabled profile IDs, strategy and provider API versions, and resolved capability bindings; non-breaking additions to the P1 manifest contract.
- Add the synthetic M1 known-answer replay fixture (`MNQ-P3-SYNTHETIC-v1` calendar and bars) for the bullish March 9, 2026 decision at 10:00 EDT and its bearish mirror, plus the negative/state fixtures and the test-only independent synthetic strategy (long-only M1 threshold cross) with the composition runs: TTFM only, synthetic installed-but-disabled, synthetic alone with zero analysis providers, both enabled same-direction and opposing, and neither enabled.
- Out of scope: simulated fills, risk reservation, accounting, and trading reports (P4); JadeCap (P5); live trading, broker connectivity, and external plugin loading.

## Capabilities

### New Capabilities

- `strategy-engine`: The strategy SPI, profile registry/plan validation, restricted TTFM 2027 profile evaluation, same-watermark intent arbitration, execution-report-driven state transitions, and the independent synthetic strategy plugin proof.

### Modified Capabilities

- `analysis-providers`: The result-listener delivery seam must run after analysis for every enabled strategy even when the analysis plan is empty (empty result batch), rather than returning only the snapshot publisher.
- `market-data`: The run provenance manifest gains structured fields for enabled profile IDs, strategy and provider API versions, and resolved capability bindings alongside the existing SHA-256 input identities.

## Impact

- `trading-core`: new JDK-only strategy contracts (profile descriptor/factory, strategy instance, input, additive typed evidence contract, evidence classification, state/decision/intent/report records, arbitration interface). No Spring or TA4J.
- `trading-strategies`: new production content — strategy registry/plan validator, TTFM profile evaluator, arbitration implementation; test-only synthetic strategy and fixtures. Consumes detector results delivered through the core seam; never imports `trading-analysis` implementations.
- `trading-analysis`: causal detector capabilities required by the TTFM profile, emitting typed evidence through the additive core contract alongside the preserved numeric P2 result contract.
- `trading-app`: delivery-seam restructure (empty-plan result path), strategy composition projecting core-typed bindings to the validator, manifest extension; no-strategy runs keep identical configuration hash and manifest shape.
- `trading-market-data`: `ProvenanceManifest` record/publisher extension (new fields present only when strategies or providers are composed).
- `trading-backtesting`: invokes arbitration through the core interface after collecting all enabled strategy decisions at a watermark.
- Tests: TTFM known-answer M1 replay (bullish + mirror), named negative/state fixtures, same-bar supersession, cutoff asymmetry, objective lifecycle, actual-fill 2R, rejection/cancellation/retry, early close, repeatability/prefix invariance, empty-plan seam, plugin-composition runs (TTFM only, synthetic installed-but-disabled, synthetic alone with zero analysis providers, both same/opposite, neither) plus extension diff inspection.
- Build: no new external dependencies; Java 25, Spotless, Error Prone, ArchUnit, aggregate JaCoCo gate.
