# Tasks

## 1. JadeCap analysis capabilities

- [x] 1.1 Define stable JadeCap outside-bar and rolling-location/EQ capability IDs and provider descriptors in `trading-analysis`; verify descriptor tests assert exact provided capabilities and existing API compatibility without changing `trading-core`.
- [x] 1.2 Implement causal strict H1 B1/B2 outside-closure evidence using completed snapshot bars; verify bullish/bearish predicates, equality rejection, malformed/truncated bars, expected gaps, and non-adjacent intervals in focused provider tests.
- [x] 1.3 Implement configurable rolling-extreme evidence using exactly the preceding N completed H1 bars, default 12, including B1 and excluding B2; verify equality acceptance, prior-window boundaries, insufficient history, invalid bars, missing active intervals, and no window shortening in focused provider tests.
- [x] 1.4 Emit frozen outside-range and EQ evidence with stable identity, source bars, watermark, availability, and effective configuration; verify causal availability and prefix invariance with focused analysis tests.

## 2. JadeCap strategy profile

- [x] 2.1 Add validated JadeCap profile configuration and provider with disabled-by-default behavior, H1/M5/M1 pairing, positive configurable lookback, contract/tick/quantity inputs, calendar, and priority 60; verify configuration boundary and provider descriptor tests.
- [x] 2.2 Implement per-run JadeCap setup state and EQ-limit intentions using required analysis evidence; verify long/short midpoint prices, next-H1 exclusive expiry, no intent without location, and idempotence under repeated evidence in strategy tests.
- [x] 2.3 Implement pre-fill and post-fill parent-extreme invalidation, one-tick structural stop, actual-fill gross 3R target modification, and terminal feedback handling; verify long/short tick rounding, requests, and idempotence with strategy unit tests.
- [x] 2.4 Implement two-H1-interval holding and calendar-session exit/expiry behavior; verify fill-interval counting, early cutoff precedence, early close, session boundary, and no overnight/weekend carry with focused calendar tests.

## 3. Application composition and binding

- [x] 3.1 Extend application provider composition to install JadeCap analysis and strategy providers only when enabled, passing validated instrument facts, backtesting quantity, calendar, and the effective profile configuration; verify disabled profiles add no JadeCap binding or evaluation in composition tests.
- [x] 3.2 Verify existing plan validation rejects missing and ambiguous JadeCap capabilities before replay and accepts exactly one producer per required capability; add composition tests and confirm registry internals and shared kernel sources remain unchanged.
- [x] 3.3 Verify TTFM priority 50 and JadeCap priority 60 flow into the existing ascending-priority arbiter; test same-direction winner, opposing batch rejection, exposed-contract rejection, and reversed registration order without modifying arbiter behavior.

## 4. Synthetic acceptance and regression

- [x] 4.1 Add a dedicated synthetic P5 fixture or in-memory snapshot set without modifying frozen P3/P4 fixtures; verify fixture identities, calendar inputs, source bars, and expected bullish/bearish signal values are deterministic.
- [x] 4.2 Add end-to-end JadeCap-only tests covering known-answer entries, strict/equality boundaries, lookback failures, expiry, invalidation, holding, and session cutoffs; verify exact evidence, reasons, intentions, and requests.
- [x] 4.3 Add TTFM-only, both-enabled, and neither-enabled composition replays; verify unchanged P3 TTFM traces, deterministic same-watermark arbitration/exposure behavior, and zero evaluations/intents/winners/orders when both profiles are disabled.
- [x] 4.4 Run the Java 25 formatting and full verification gate with `./mvnw spotless:apply` and `./mvnw -B verify`; verify the network-disabled offline synthetic replay succeeds and all existing P0–P4 regression tests remain green.
- [x] 4.5 Record implementation evidence for each P5 requirement, resolved capability bindings, the four profile-combination runs, unchanged P3/P4 fixture digests, verification commands/results, and the source diff boundary; verify the evidence file is complete and links to the accepted standalone EARS specification.

## 5. Review findings

- [x] 5.1 Fix JadeCap's session cutoff when the last M5 bucket starts at a scheduled reopen, and prove a position exits in the final active segment.
- [x] 5.2 Trace qualified setups blocked by an unresolved JadeCap trade and enforce a 1–120 H1 lookback at startup.
- [x] 5.3 Replay all three combined arbitration/exposure cases with reversed real provider registration and compare evidence, traces, bindings, and canonical results. Prove an installed but disabled JadeCap strategy leaves the TTFM-only replay unchanged.
- [x] 5.4 Align the EARS requirements, delta specs, and evidence. Clarify M1/H1/M5, priorities, the scripted cancellation proof, and opt-in replay usage; keep the JadeCap setup admission and trade state separate.
- [x] 5.5 Repeat integrated verification, network-disabled replay, and frozen fixture digest checks after the review fixes.

## Workflow follow-up

- Sync the approved `jadecap-analysis` and `strategy-engine` deltas into main specs after implementation acceptance.
- Archive the change after all tasks and specification sync are verified.
