# Proposal

## Why

The POC has a restricted TTFM profile and a validated strategy-provider seam, but it has not yet demonstrated a second independently composed strategy with its own causal analysis. P5 adds the restricted JadeCap outside-bar profile and proves that both profiles can run independently or together under existing capability binding, exposure, and arbitration rules.

## What Changes

- Add causal outside-bar and configurable rolling-extreme/location/EQ analysis for the restricted JadeCap profile.
- Add a disabled-by-default independent JadeCap H1/M5 profile with the approved strict outside closure, 12-bar default location window, frozen 50% EQ limit proxy, structural stop, fixed gross 3R target, invalidation, holding, and calendar-session rules.
- Compose JadeCap analysis and strategy providers through existing APIs and reject missing or ambiguous required bindings before replay.
- Preserve the existing arbitration contract; configure TTFM ahead of JadeCap for same-direction conflicts, reject opposing same-contract entries as a batch, and continue to block entries on existing exposure.
- Add synthetic known-answer, boundary, isolation, determinism, binding, and four-profile-combination acceptance coverage.
- Keep the kernel, analysis registry internals, replay, portfolio, and simulator source unchanged. TTFM decisions and P3 acceptance behavior remain unchanged.

## Capabilities

### New Capabilities

- `jadecap-analysis`: Causal strict outside-bar detection and configurable rolling-extreme/location plus frozen EQ evidence used by the restricted JadeCap profile.

### Modified Capabilities

- `strategy-engine`: Add the restricted JadeCap profile lifecycle and intent rules, its existing-capability binding requirements, and combined TTFM/JadeCap acceptance while preserving arbitration and exposure semantics.

## Impact

- **Code areas:** `trading-analysis` provider implementations; `trading-strategies` JadeCap provider and profile; `trading-app` configuration/composition; synthetic fixtures and tests.
- **Existing APIs:** Reuse the current analysis-provider and strategy-provider contracts, plan validation, evidence delivery, and same-watermark arbiter. No registry internals or shared kernel changes are planned.
- **Execution:** Continue to use P4 intentions, risk validation, simulated limit fills, protective exits, costs, and reporting without changing replay, portfolio, or simulator source.
- **Compatibility:** JadeCap remains disabled by default; TTFM remains enabled/behaviorally unchanged under its existing configuration. Synthetic fixtures are behavior evidence only, not performance validation.
