# P6 Architecture, Native-Rule, and Extension Review

**Evaluated revision:** `65a07c9423526befbb85ff0ff05f0590c3bff3f7`

**Executable identity:** `trading-app-0.1.0-SNAPSHOT.jar` SHA-256 `80b420157d780fdf115636f7734d3984712f94b7309db867a9bce1caef315a79`

**Review status:** Final for this clean revision.

## ADR 0001 — Java build and module boundaries

Source and build review:

- `trading-core/pom.xml` declares only test-scoped JUnit; its compile classpath is JDK-only. The Enforcer boundary rule rejects non-test dependencies.
- `trading-market-data`, `trading-analysis`, `trading-strategies`, and `trading-backtesting` declare `trading-core` as their only reactor compile dependency. `trading-analysis` declares TA4J as **test-scoped** only, not a production adapter.
- `trading-app` is the composition root and the only module with Spring Boot/starter dependencies. Its runtime dependency tree contains core, market-data (Jackson/YAML), analysis, strategies, backtesting, Spring Boot/Logging/SnakeYAML, and SLF4J; no broker, AI, database, or TA4J runtime dependency was observed. The final `trading-app/target/bom.json` SBOM and dependency-tree output are the revision-bound complement to this source review.
- `ArchitectureTest` imports production classes only (`DO_NOT_INCLUDE_TESTS`). It enforces JDK/core-only core references, engine-to-engine isolation, Spring outside `trading-app`, TA4J outside `trading-analysis`, and a specific ban on `com.ib.client..`. Several rules use `allowEmptyShould(true)`; explicit presence assertions cover the application entry point and selected core contracts, not every engine package. Enforcer checks Java/Maven minimums, dependency convergence, release dependencies, two legacy logging bans, and reactor dependency boundaries, but does not generally ban every broker/AI/database artifact or independently enforce Spring/TA4J artifact placement. The source/dependency/SBOM review above is therefore required evidence rather than reliance on package rules alone.

Observed focused verification: `ArchitectureTest` passed 5/5 and Maven Enforcer ran on every reactor module. Affected acceptance: POC-R09, POC-R20, P6-R07.

## ADR 0002 — Replay and New York time

- `ReplayCoordinator` consumes source-ordered closed bars, advances logical replay time from `availableAt`, and invokes the snapshot listener synchronously. `ReplayCoordinatorTest` verifies batch grouping, availability without time reversal, rejection of mixed close instants, and synchronous source → aggregation → delivery order.
- Event ordering and journal watermarks use UTC `Instant` values. `NewYorkReplayTimeTest` verifies the New York CLI display offsets across winter, summer, and both repeated fall-back 01:30 occurrences while UTC fixture order remains monotonic.
- `ReplayConfiguration` formats operator timestamps in `America/New_York` with `ISO_OFFSET_DATE_TIME`; it does not change the logical replay clock.

Affected acceptance: POC-R04, POC-R18, P6-R07.

## ADR 0003 — Arbitration, SPI, and module topology

Actual arbitration path in the composed application:

1. `BacktestingEngine` runs `ReplayCoordinator` with `BacktestRun`.
2. `BacktestRun` calls the core-owned `BacktestEvaluationPort`; `ReplaySnapshotConfiguration` adapts that port without backtesting depending on strategy implementations.
3. `ReplaySnapshotConfiguration.evaluateStrategies` constructs a `StrategyInput` and delegates through `StrategyDelivery`.
4. `StrategyDelivery` invokes `StrategyEngine`, which evaluates enabled profiles in stable plan order and calls `SameWatermarkArbiter` in `trading-strategies`.
5. `BacktestRun` consumes the returned arbitration batch, validates risk, and submits simulator orders; protective requests and target modifications are applied separately.

Phase-order reconciliation with parent §6.1 is an explicit disposition, not a replay-order change: ordinary `MarketSnapshotListener` observers receive the finalized snapshot before interval execution in `BacktestRun.onSnapshot`, while analysis and strategy evaluation run after execution and feedback. `P6PhaseOrderTest` verifies the actual composed order: ordinary observer → analysis observer → strategy observer at the fill watermark, and journal events `ENTRY_FILLED` (phase 2) → `EXECUTION_FEEDBACK` (phase 3) → `STRATEGY_DECISION` (phase 5, including `FILL_RECORDED`) → `EQUITY_MARK` (phase 8). The accepted P4/P5 specification and this P6 disposition document the observer-before-execution distinction without changing replay order.

Affected acceptance: POC-R10, POC-R13, POC-R17–R18, P6-R07.

## ADR 0004 — Market-data publication and same-watermark snapshots

- `SessionBarAggregator` publishes finalized base and aggregate bars together; `SessionBarAggregatorTest.futureOnlyInputEditDoesNotChangePublishedAggregateOhlcvThroughWatermark` directly compares published `CandleBar` records through a future-edit watermark.
- `ReplayCoordinatorTest` verifies complete grouped snapshots, availability ordering, and synchronous delivery.
- Scheduled truncation is marked `truncated` and unfinished buckets are withheld (`withholdsAFormingBucketAtEndOfFile`); pattern providers exclude truncated bars (`JadeCapAnalysisProviderTest` and `TtfmDetectorProvider` review).

Affected acceptance: POC-R03–R04, P6-R07.

## Reproducibility environment and parent-document drift

Packaged replay, configuration-probe, and RSS commands run child JVMs with a pinned minimal environment (`HOME`/`PATH` plus `TZ=UTC`, `LANG=C.UTF-8`, `LC_ALL=C.UTF-8`) and record effective pinned variables plus stripped ambient names. Ambient `TRADING_*`, `SPRING_*`, `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS`, `JDK_JAVA_OPTIONS`, `CLASSPATH`, and locale variables cannot alter packaged evaluation outcomes. The final packaged replay, probe run, and RSS measurement were executed with ambient `TRADING_MODE=paper`, `SPRING_PROFILES_ACTIVE=json-logs`, and `JAVA_TOOL_OPTIONS=-Dambient=true`; all three passed as expected and recorded those names as stripped. The regression test `test_replay_environment_pins_and_scrubs_ambient_overrides` checks this policy.

Parent §4.6 lists eight legacy reporting outputs and omits `fills.csv`; P4-R10 and the shipped serializer define the nine-artifact suite used by P6-R02.

## Native-rule coverage review

- **P3 TTFM map:** The archived P3 evidence maps native TTFM areas to implemented restricted rules and explicit exclusions (fixed H4/M15 pairing, M15 CISD/protected swing, daily bias/EQ, objectives, fixed 2R, no escalation/hourly-only/runner variants). `P3FixtureReplayTest`, `P3NegativeFixtureTest`, `TtfmDetectorProviderTest`, and `TtfmStrategyInstanceTest` provide current assertions; the map remains obligations-not-full-parity evidence. Affected acceptance: POC-R05, POC-R09–R13, P6-R04.
- **P5 JadeCap map:** Strict outside closure, exact rolling-extreme location with equality, frozen EQ, next-interval limit entry, one-tick structural stop, two-H1/session flattening, and disabled-by-default behavior map to P5-R04–R13 and current `JadeCapAnalysisProviderTest`/`JadeCapStrategyTest`/`P5JadeCapReplayTest` assertions. The JadeCap reference's native **minimum net reward/risk** requirement and target rounding **toward entry** differ from the approved P5 fixed **gross 3R** target and rounding **away from entry** (P5-R09). This is an explicitly restricted engineering baseline, not native-rule parity or a performance claim; covered by `JadeCapStrategyTest` different-fill-price target assertions and the P6 packaged JadeCap fill case. Affected acceptance: POC-R05, POC-R09, P6-R04–R06, P6-R09.
- **Limitations and affected rows:** OHLC bars cannot establish intrabar threshold order (POC-R14, P6-R06); synthetic fixtures do not establish historical validation (P6-R09); strict configuration acceptance is currently a defect blocker (P6-R11, P6-R10); any coverage shortfall below 85% must be dispositioned by maintainer exception (P6-R08, P6-R10).

## Extension source trail

- **P3 synthetic extension proof:** `SyntheticCrossStrategyProvider` is test-scope and implements the existing strategy SPI; `P3CompositionTest.secondProviderIsIsolatedToProviderAndFixturesWithoutKernelChange` scans production source for absence of the synthetic profile and verifies source/composition isolation. Approval reference: archived P3 change `openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/`. Impact: proves a second provider can be added through existing core contracts/test registration; current P3 tests pass.
- **`b28fa99..97b42f1` (P5 JadeCap extension):** The P5 diff adds JadeCap analysis and strategy packages plus application installation/configuration/provenance wiring, tests, specifications, and evidence. It changes no files in `trading-core`, `trading-market-data`, `trading-backtesting`, analysis registry internals, existing TTFM implementations, or `SameWatermarkArbiter`, and preserves frozen P3/P4 inputs. Approval reference: archived P5 change `openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/`. Impact: proves the second production-style strategy extension required no kernel rewrite; current P5 tests and packaged combined replay verify it.
- **`97b42f1..65a07c9423526befbb85ff0ff05f0590c3bff3f7` (P6 follow-on):** `git diff --name-only 97b42f1 65a07c9 -- ':(glob)trading-*/src/main/**'` is empty; the P6 interval modifies only test, evaluation-script, specification, and documentation assets. No kernel, provider-installation, replay, registry, or simulator production behavior changed. Approval reference: this P6 change `p6-evaluation-reproducibility-architecture-review` (planning/implementation evidence). Impact: evaluation harness and evidence only. Current evidence: clean verify and packaged replay bundle. Any separately approved defect correction would require its own approval reference, clean rebuild, and full evidence refresh.

## SBOM and dependency evidence

`./mvnw -B clean verify` at `65a07c9423526befbb85ff0ff05f0590c3bff3f7` generated `trading-app/target/bom.json` (CycloneDX 1.6, 31 components; retained in the evidence bundle as `bom.json`). The runtime SBOM reports Spring Boot 4.2.0/Spring Framework 7.1.0, Jackson 3.1.8, Logback 1.6.6, SnakeYAML, SLF4J, Micrometer, and the reactor modules; it contains no broker, database, AI, or TA4J production dependency. `./mvnw -B -o -pl trading-app -am dependency:tree -Dscope=runtime` agrees. This complements, rather than replaces, the source/dependency review above. The clean verify passed 346 tests and the 80% line gate with 93.05% aggregate line coverage (`5058/5436`).

## Coverage exception requests (not approved)

The full-suite JaCoCo XML at revision `65a07c9423526befbb85ff0ff05f0590c3bff3f7` measured:

| Critical class | Covered / total branches | Ratio | Disposition | Untested behaviors requiring maintainer exception |
| --- | ---: | ---: | --- | --- |
| `ExecutionSimulator` | 179 / 227 | 78.85% | `EXCEPTION_REQUIRED` | Short-side stop/gap branches, exit-order availability and protective-cancellation edge branches, entry expiry/availability edge branches, target-rejection/validation/error guard branches |
| `RiskManager` | 33 / 34 | 97.06% | `PASS` | Target met after focused off-tick stop/target and below-cap tests |
| `TradingLedger` | 35 / 42 | 83.33% | `EXCEPTION_REQUIRED` | Exposure/position null/different-contract combinations and ledger fill/trade guard branches |
| `BacktestRun` | 40 / 50 | 80.00% | `EXCEPTION_REQUIRED` | Snapshot-single-minute guard, runtime failure/partial-publication guards, future protective request, unknown arbitration intent, and duplicate-feedback branches |

No maintainer exception reference has been supplied for the three shortfalls; they remain `EXCEPTION_REQUIRED` and block `GO` under P6-R08/P6-R10. This is a binding escalation of the parent §10.2 *proposed initial* gate and extends it to `TradingLedger` and `BacktestRun` beyond the parent's "simulator/risk rules" wording; the P6 planning decision made this explicit, and it is one of the two recorded NO-GO contributors. `RiskManager` passes but does not offset the other dispositions. Focused tests added in P6 include `P6AmbiguitySensitivityTest`, `P6CostSensitivityTest`, `P6ArtifactLineageTest`, `P6PhaseOrderTest`, `P6ComposedFailureTest`, and `RiskAndLedgerTest.riskRejectsOffTickStopOrTargetAndAcceptsRiskBelowConfiguredCap`.

**Status update (2026-12-18):** superseded. The three exception requests above were approved by maintainer Manuel Loayza on 2026-12-18 and are recorded in [coverage-exceptions.json](coverage-exceptions.json) (`p6-coverage-exceptions-v1`, revision pinned to `7ffbc74a1ce652e2445621a94977fb3e5b7ea124`), the revision on which the strict-configuration correction also landed. The coverage gate now exits `0` (`blocksGo=false`) with three `APPROVED_EXCEPTION` dispositions; see [implementation-evidence.md](implementation-evidence.md) for the refreshed final evaluation. The heading is retained for link stability.
