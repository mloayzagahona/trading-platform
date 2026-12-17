# P3 implementation evidence

## Baseline and extension boundary

- Baseline revision: `git rev-parse HEAD` before the P3 working tree (all P3 files are currently uncommitted). The baseline includes P1/P2 accepted state.
- First-SPI implementation (baseline of the extension proof): core strategy contracts and `EvidenceResult` in `trading-core`, `TtfmDetectorProvider`/rules in `trading-analysis`, `TtfmStrategyProvider`/instance, `StrategyPlanValidator`, `SameWatermarkArbiter`, `StrategyEngine` in `trading-strategies`, and composition/delivery/manifest changes in `trading-app` and `trading-market-data`.
- Second-provider extension (test-only independent synthetic strategy): `trading-app/src/test/java/com/melg/trading/app/SyntheticCrossStrategyProvider.java`, fixture/composition tests (`P3CompositionTest`, `P3ReplayHarness` usage), and `P3FixtureReplayTest`/`P3NegativeFixtureTest` fixtures. No change was made to `trading-core`, strategy registry/plan validator internals, replay orchestration, portfolio, or simulator to add this provider.
- Verification test: `P3CompositionTest.secondProviderIsIsolatedToProviderAndFixturesWithoutKernelChange` checks that the provider source depends only on core/JDK strategy contracts and that kernel/strategy-registry/backtesting main sources contain no reference to `SYNTHETIC_M1_CROSS`.
- Enabled profiles and resolved bindings for the composition runs are recorded in the manifest test (`P3StartupAndManifestTest`): profile `test-profile`, strategy API version `1`, provider API version `1`, binding `output=up`; and in `P3CompositionTest` for `SYNTHETIC_M1_CROSS` with zero analysis capabilities.

## Verification commands and results

- `./mvnw -B spotless:apply` then `./mvnw -B verify` — **BUILD SUCCESS**.
  - Tests: core 34, market-data 105, analysis 26, strategies 21, backtesting 10, app 62 — all passing.
  - ArchUnit module boundaries (JDK-only core, engine isolation, Spring only in app, TA4J internal to analysis) passed; Spotless and Error Prone passed; aggregate JaCoCo line coverage gate (>=80%) passed.
- `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test` — passed (network-disabled offline synthetic replay).
- `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=P3FixtureReplayTest -Dsurefire.failIfNoSpecifiedTests=false test` — passed (network-disabled P3 fixture bullish/mirror replay).
- Packaged CLI replay of the valid-session fixture from `trading-app/target/trading-app-0.1.0-SNAPSHOT.jar` exited `0`, printed five snapshot lines and `ReplayCompleted orders=0`, and wrote a five-field `manifest.json` with the expected input and configuration SHA-256 identities (no-strategy manifest shape unchanged).

## Known boundaries

- P3 produces entry intentions and scripted-report state transitions; it does not simulate fills, risk reservation, accounting, or trading reports (P4).
- Synthetic fixtures are labeled architectural proof, not historical validation.
