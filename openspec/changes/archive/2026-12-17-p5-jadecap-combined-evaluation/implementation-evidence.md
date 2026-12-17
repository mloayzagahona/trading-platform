# P5 implementation evidence

Acceptance authority: [P5 JadeCap and Combined Strategy Evaluation EARS Specification](../../../../specifications/TradingPlatform-POC-P5-JadeCap-Combined-Evaluation-EARS-Specification.md). The fixtures demonstrate implementation behavior and reproducibility on synthetic data.

## Requirement coverage

| EARS requirements | Evidence |
| --- | --- |
| R01–R02: configuration, isolation, and binding | `P5BindingTest` checks both required bindings, the accepted upper bound of 120 H1 bars, and pre-replay rejection for ambiguous binding, out-of-range lookback, and missing aggregation timeframe. It checks missing binding with the production plan validator. `JadeCapStrategyTest` checks fresh instances and priority 60. `P5JadeCapReplayTest` checks versioned capability IDs, bound producers, API versions, and the effective lookback in manifest provenance. |
| R03–R06: H1 integrity, outside-bar, location, EQ | `JadeCapAnalysisProviderTest` tests strict long/short predicates independently of inclusive location, exact window boundaries, missing and late history, scheduled closure, truncation, original availability, and immutable exact EQ. `P5JadeCapReplayTest` tests qualification from M1 prices and the strict data-gap policy. |
| R07–R11: entry, invalidation, protection, holding | `P5JadeCapReplayTest` checks mirrored entry/stop/3R, touch without trade-through, expiry, exit following causal parent touch, second-H1 deadline, and early-close flattening. The split-session replay verifies the request at the last M1 before the break and the exit fill in the one-minute final segment, with the next session present. `JadeCapStrategyTest` checks still-pending cancellation with scripted feedback; P4's closed-bar replay cannot cancel retroactively when the same bar has already filled the entry. It also checks same-interval stop precedence, fill-based target modification, and idempotent rejection/cancel feedback. |
| R12–R13: arbitration and profile combinations | `P5CombinedReplayTest` compares TTFM-only replay with and without a registered but disabled JadeCap strategy factory, exercises same-direction and opposing intents and open exposure, and verifies the no-profile run. Each combined scenario repeats with reversed real provider registration. The P5 fixture omits explicit M1 aggregation and retains normal M1 replay. |
| R14–R15: trace, determinism, and acceptance | `JadeCapStrategyTest` checks that a qualified setup blocked by active JadeCap exposure records both evidence IDs and the gate reason, once. The combined app runs compare capability bindings, ordered evidence, arbitration, the complete event trace, and the canonical results. The JadeCap-only app suite compares earlier decisions and evidence after a future-only price change and checks that failed market-data replay publishes no successful results. Existing P2/P3/P4 gates cover provider/strategy failure propagation. |

## EARS-to-OpenSpec traceability

| EARS requirement | OpenSpec capability and requirement |
| --- | --- |
| P5-R01 Profile configuration and isolation | `strategy-engine`: JadeCap profile configuration and binding; P3-R01 Strategy run plan validation |
| P5-R02 Declared causal capabilities | `strategy-engine`: JadeCap profile configuration and binding (effective manifest scenario), P3-R02 Strategy evidence delivery and classification; `analysis-providers`: P2-R01, P2-R02, P2-R05, P2-R07 |
| P5-R03 Completed-bar and calendar integrity | `jadecap-analysis`: Strict completed-H1 outside closure, Causal configurable rolling-extreme location; `strategy-engine`: P3-R03 Calendar and causal clock |
| P5-R04 Strict outside closure | `jadecap-analysis`: Strict completed-H1 outside closure |
| P5-R05 Rolling-extreme location | `jadecap-analysis`: Causal configurable rolling-extreme location |
| P5-R06 Frozen range and EQ | `jadecap-analysis`: Frozen outside-range equilibrium |
| P5-R07 EQ limit entry and expiry | `strategy-engine`: JadeCap EQ entry intention, JadeCap holding and instrument-session rules; `backtesting`: P4-R05 Entry order semantics |
| P5-R08 Pre-fill invalidation | `strategy-engine`: JadeCap invalidation and protective geometry, JadeCap EQ entry intention; `backtesting`: P4-R07 Requests, cancellation, and expiry |
| P5-R09 Structural stop, target, and post-fill invalidation | `strategy-engine`: JadeCap invalidation and protective geometry, P4-R18a Strategy target modification and rejection feedback; `backtesting`: P4-R06, P4-R08 |
| P5-R10 Holding and session exits | `strategy-engine`: JadeCap holding and instrument-session rules; `backtesting`: P4-R07, P4-R09 |
| P5-R11 Single-attempt and exposure behavior | `strategy-engine`: JadeCap EQ entry intention, JadeCap gate trace and synthetic replay acceptance; `backtesting`: P4-R03, P4-R04, P4-R07 |
| P5-R12 Same-watermark arbitration | `strategy-engine`: Combined TTFM and JadeCap evaluation, P3-R13 Same-watermark arbitration |
| P5-R13 Disabled and independent profile behavior | `strategy-engine`: JadeCap profile configuration and binding, Combined TTFM and JadeCap evaluation, JadeCap gate trace and synthetic replay acceptance |
| P5-R14 Deterministic evidence and failures | `strategy-engine`: JadeCap gate trace and synthetic replay acceptance, P3-R14 Observable deterministic strategy trace; `backtesting`: P4-R10, P4-R14, P4-R15 |
| P5-R15 Synthetic acceptance matrix | `strategy-engine`: JadeCap gate trace and synthetic replay acceptance, Combined TTFM and JadeCap evaluation, JadeCap profile configuration and binding, P3-R15 Known-answer TTFM synthetic replay |

## Composition results

| Configuration | Observed behavior |
| --- | --- |
| JadeCap only | `jadecap.outside-bar.v1` and `jadecap.location-eq.v1` bind to `jadecap-detectors`; no TTFM binding. The mirrored synthetic setups have exact EQ `100.125` / `99.875`, executable limit `100.00`, stops `96.75` / `103.25`, and gross 3R targets `109.75` / `90.25`. The known-answer variants fill on the second eligible minute and request exit after the parent-extreme touch on the following minute. |
| TTFM only | The P4-derived replay has identical TTFM results with and without a registered, disabled JadeCap strategy. It adds no JadeCap binding or evaluation. The frozen P3 fixtures continue to assert their original acceptance traces. |
| Both | At the 10:00 EDT decision, priority 50 selects TTFM over JadeCap at 60 for matching directions. A derived opposing fixture rejects both. A separate derived fixture fills JadeCap earlier and rejects TTFM for existing exposure. TTFM capability bindings still point to `ttfm-detectors`. |
| Neither | The 60-minute P5 replay has no enabled evaluations, capabilities, intentions, winners, or order rows. |

P5-only M1 bars and the synthetic early-close calendar are generated by `P5ReplayFixture` in temporary test directories. Combined variants use copies of the frozen P4 data with targeted overrides; no P3/P4 fixture files are rewritten.

## Source boundary

The extension adds providers and tests in the analysis/strategy modules, and enablement, configuration validation, and provenance wiring in the application composition module. The tracked source diff from baseline `b28fa99` contains no changes to `trading-core`, `trading-market-data`, `trading-backtesting`, analysis-registry internals, the existing arbiter, or TTFM implementations.

## Verification

- Java 25.0.1: `./mvnw spotless:apply` and `./mvnw -B verify` passed. The reactor ran 333 tests with zero failures, errors, or skips, and passed the architecture and aggregate JaCoCo gates.
- Network-disabled replay: `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=SyntheticReplayTest,P5JadeCapReplayTest,P5CombinedReplayTest -Dsurefire.failIfNoSpecifiedTests=false test` passed all nine tests.
- Packaged Docker replay with `--network none`: the documented both-profile variant completed with four orders and rejected JadeCap at 10:00 EDT for lower priority than TTFM.
- `sha256sum -c digests.sha256` passed in both `data/synthetic/p3-ttfm` and `data/synthetic/p4-replay`, covering both price directions, calendar, and instrument metadata.
- `openspec validate 2026-12-17-p5-jadecap-combined-evaluation --strict` and `git diff --check` passed.
- The main `jadecap-analysis` and `strategy-engine` specs match the approved additions. `openspec validate --specs` passed; strict validation reports the same pre-existing requirement-length warnings as baseline `b28fa99`.
