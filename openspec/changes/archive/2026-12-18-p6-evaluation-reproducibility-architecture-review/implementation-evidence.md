# P6 Implementation Evidence

**Evaluated revision:** `65a07c9423526befbb85ff0ff05f0590c3bff3f7`
**Executable identity:** `trading-app-0.1.0-SNAPSHOT.jar` SHA-256 `80b420157d780fdf115636f7734d3984712f94b7309db867a9bce1caef315a79`
**Evidence status:** Final evaluation complete for this clean revision; **NO-GO** recommendation pending separate maintainer exit decision.

**Recommendation:** **NO-GO** for this revision because P6-R08 (three classes below the 90% branch-coverage target without maintainer-approved exceptions) and P6-R11 (strict configuration fails four namespaces) remain mandatory blockers. Synthetic architectural proof only; maintainer exit decision remains pending.

Only affirmative evidence from the evaluated revision supports `PASS`. Missing, skipped, or inconclusive checks are `NOT VERIFIED`; contradicted expectations are `FAIL`.

## Parent acceptance matrix

| Parent requirement | Expectation | Test or fixture | Observed outcome | Evidence location |
| --- | --- | --- | --- | --- |
| POC-R01 | Paper/live reject before opening a market-data source; BACKTEST control succeeds. | `TradingApplicationTest.backtestModeAllowsSourceInitialization`, `rejectsUnsupportedModesBeforeSourceInitialization` | PASS | `trading-app/src/test/java/com/melg/trading/app/TradingApplicationTest.java` |
| POC-R02 | CSV schema, OHLC, tick-grid, duplicate, and sequence violations reject. | `CsvBarReaderTest` focused run passed | PASS | `trading-market-data/src/test/java/com/melg/trading/marketdata/csv/CsvBarReaderTest.java` |
| POC-R03 | Missing active minutes fail strict replay; scheduled holiday closure replays successfully. | `CommittedFixtureTest.holidaySpanningFixtureReplaysWithoutMissingMinuteOrGapErrors`, `SessionBarAggregatorTest` gap cases, `P5JadeCapReplayTest` missing-minute case | PASS | `trading-market-data/src/test/java/com/melg/trading/marketdata/fixtures/CommittedFixtureTest.java` |
| POC-R04 | Finalized same-watermark OHLCV is complete and causal; scheduled truncation is excluded from pattern inputs. | `SessionBarAggregatorTest.futureOnlyInputEditDoesNotChangePublishedAggregateOhlcvThroughWatermark`, `withholdsAFormingBucketAtEndOfFile`, `publishesATruncatedBarAtAScheduledBreak`; `JadeCapAnalysisProviderTest.refusesMissingActiveTruncatedAndLateHistoryButAllowsScheduledClosure` | PASS | `trading-market-data/src/test/java/com/melg/trading/marketdata/aggregation/SessionBarAggregatorTest.java` |
| POC-R05 | TTFM requires its confirmed swing; JadeCap requires its history; unready evidence cannot authorize entry. | `TtfmStrategyInstanceTest.missingProtectedSwingContextPreventsEntryAuthorization`, `P5JadeCapReplayTest.namesStrictClosureAndLocationRejectionsAndFailsOnMissingActiveMinute`, `AnalysisConsumerCausalityTest` | PASS | `trading-strategies/src/test/java/com/melg/trading/strategies/TtfmStrategyInstanceTest.java` |
| POC-R06 | Duplicate provider identity and incompatible SPI versions reject before source open. | `AnalysisStartupTest.rejectsInvalidPlansBeforeOpeningSource`, `P3StartupAndManifestTest.invalidStrategyPlansRejectBeforeOpeningTheSource` | PASS | `trading-app/src/test/java/com/melg/trading/app/AnalysisStartupTest.java` |
| POC-R07 | Missing required dependencies and cycles reject the run plan before replay. | `AnalysisStartupTest.rejectsInvalidPlansBeforeOpeningSource`, `P3StartupAndManifestTest.invalidStrategyPlansRejectBeforeOpeningTheSource` | PASS | `trading-app/src/test/java/com/melg/trading/app/AnalysisStartupTest.java` |
| POC-R08 | Disabled profiles evaluate/emit nothing; disabled JadeCap leaves TTFM unchanged. | `P5CombinedReplayTest.realProfilesShareTheWatermarkAndTtfmRetainsPriority` (TTFM-only vs registered-disabled JadeCap), `anEarlierJadeCapFillBlocksTtfmAndNeitherEnabledStaysEmpty` (neither enabled), `P3CompositionTest.ttfmInstalledButDisabledReceivesZeroEvaluationsAndTraceMatchesTtfmAlone` | PASS | `trading-app/src/test/java/com/melg/trading/app/P5CombinedReplayTest.java` |
| POC-R09 | P3 synthetic provider and P5 JadeCap extend existing kernel contracts without core edits. | `P3CompositionTest` (synthetic provider isolation and registration), `P5CombinedReplayTest` (real providers through existing composition); source comparison recorded in Group 7 | PASS | `trading-app/src/test/java/com/melg/trading/app/P3CompositionTest.java` |
| POC-R10 | Stable same-direction winner and opposing-batch rejection under both provider input orders; equal-priority stable-ID tie-break remains checked. | `P5CombinedReplayTest` (same-direction, opposing, occupied cases under captured forward/reversed composition input order, all nine artifacts equal), `P3CompositionTest.bothEnabledSameDirectionUsesPriorityThenStableProfileId` | PASS | `trading-app/src/test/java/com/melg/trading/app/P5CombinedReplayTest.java` |
| POC-R11 | Wrong-side geometry rejects at construction; off-tick, expiry, and capacity reject before simulation. | `TradeIntent` constructor (geometry); `RiskAndLedgerTest.riskRejectionsCoverAllStableReasons` (off-tick, expired, capacity at risk unit level); `BacktestingEngineTest.postEvaluationRiskAndArbitrationRejectionsDeliverNextWatermarkFeedback` (off-tick at replay/feedback level); `BacktestingEngineTest.failurePropagation...` (wrong-side construction) | PASS | `trading-backtesting/src/test/java/com/melg/trading/backtesting/RiskAndLedgerTest.java` |
| POC-R12 | Pending entry and open position each block additional exposure. | `RiskAndLedgerTest.riskRejectionsCoverAllStableReasons` (reservation unit level), `BacktestingEngineTest.pendingEntryBlocksAdditionalExposureAcrossLaterWatermarks` (replay/risk level), `P5CombinedReplayTest.anEarlierJadeCapFillBlocksTtfmAndNeitherEnabledStaysEmpty` (open position real providers) | PASS | `trading-backtesting/src/test/java/com/melg/trading/backtesting/BacktestingEngineTest.java` |
| POC-R13 | Close-derived signal cannot fill in its signal bar and can fill next eligible interval. | `BacktestingEngineTest.noFillInSignalIntervalAndPrefixInvarianceAndEmptyRunArtifacts`, `sameWatermarkFillFeedbackLoopMetricsReportsAndCanonicalRepeatability`, `P4FixtureReplayTest.replaysKnownAnswerEntryExitCostsMetricsAndReports` | PASS | `trading-backtesting/src/test/java/com/melg/trading/backtesting/BacktestingEngineTest.java` |
| POC-R14 | Bar reaching active stop and strict target yields one stop fill and ambiguity reason. | `ExecutionSimulatorTest.sameIntervalProtectionAmbiguityTargetActivationAndGapStop` (current); matched `P6AmbiguitySensitivityTest` (Group 4) | PASS | `trading-backtesting/src/test/java/com/melg/trading/backtesting/ExecutionSimulatorTest.java` |
| POC-R15 | Fills, fees, spread, slippage, and net P&L reconcile; non-gap `-22.30` and separate gap case pass. | `ExecutionSimulatorTest.pocHandCalculationMarketEntryStopExitCostsAndTrade` (non-gap `-22.30`), `sameIntervalProtectionAmbiguityTargetActivationAndGapStop` (separate `STOP_GAP`, net `-32.30`), `P4FixtureReplayTest` | PASS | `trading-backtesting/src/test/java/com/melg/trading/backtesting/ExecutionSimulatorTest.java` |
| POC-R16 | End-of-data exposure stays open with entry mark and no fake exit/close/flat confirmation; unexecuted management exit has terminal reason; eligible session exit still closes. | `P4FixtureReplayTest.endOfDataVariantRetainsOpenPositionWithoutFabricatedClose` (entry fill, mark, no exit/flat/close, `CANCELLED_END_OF_DATA`), `P5JadeCapReplayTest.preservesEqualTouchExpiryAndCalendarHoldingExits` (eligible `SESSION_FLATTEN` exit fills and ends flat) | PASS | `trading-app/src/test/java/com/melg/trading/app/P4FixtureReplayTest.java` |
| POC-R17 | Versioned provenance and cross-artifact joins link every entry, protective, and management order to risk/intent/evidence; listener supplies source bars. | `P6ArtifactLineageTest.knownAnswerRunLinksEveryOrderThroughRiskIntentAndListenerEvidence` (roles ENTRY/EXIT/PROTECTIVE_STOP/PROTECTIVE_TARGET, signal/risk/evidence joins and listener source bars); `P5CombinedReplayTest` parsed rejected-intent joins | PASS | `trading-app/src/test/java/com/melg/trading/app/P6ArtifactLineageTest.java` |
| POC-R18 | Three packaged pairs reproduce canonical hash, manifest identity, ordered records, and all nine artifacts. | `scripts/p6/run_packaged_replays.py` (six isolated runs; TTFM `2e0b44...`, combined `bf44d6...`, JadeCap `042eab...`; all pair artifacts equal) | PASS | `target/p6-evaluation/replay/evidence.json` (SHA-256 `f6bfca0175e93457857f772b330af33186faba6cb4b25cd8c06173a06dcf23db`) |
| POC-R19 | Bound real required provider throwing after allocation fails composed P4 run with diagnostics, one FAILED manifest, no success artifacts. | `P6ComposedFailureTest.boundProviderFailurePublishesOnlyFailedManifestWithComposedDiagnostics`; supporting `AnalysisReplayFailureTest`, `BacktestingEngineTest.failurePropagation...` | PASS | `trading-app/src/test/java/com/melg/trading/app/P6ComposedFailureTest.java` |
| POC-R20 | Packaged synthetic replay succeeds with networking disabled and no external services. | `SyntheticReplayTest`, P4/P5 replay tests, network-disabled smoke 9/9, packaged runner six runs | PASS | `target/p6-evaluation/offline-smoke.log`; `target/p6-evaluation/replay/evidence.json` |

## P6 requirement and subcheck matrix

| P6 requirement | Expectation | Test or fixture | Observed outcome | Evidence location |
| --- | --- | --- | --- | --- |
| P6-R01 | Every parent and P6 row records anchored expectation, evidence, observed outcome, and location. | This evidence record; captured `openspec validate --archived --strict` output | PASS | [openspec-validation.txt](openspec-validation.txt); this file |
| P6-R02 | TTFM-only, combined same-direction, and bullish JadeCap-only each reproduce twice in isolated fresh JVMs with identical nine artifacts and logical records. | `scripts/p6/run_packaged_replays.py replay` (6 runs, run-0001/run-0002 per pair, all nine files direct-compared, logical records/hash/config identity equal); `test_run_packaged_replays.py` altered-copy/isolation tests | PASS | `target/p6-evaluation/replay/evidence.json` (SHA-256 `f6bfca0175e93457857f772b330af33186faba6cb4b25cd8c06173a06dcf23db`) |
| P6-R03 | Companion evidence records revision, executable, toolchain, exact arguments, pinned child-JVM environment, input/config digests, descriptor/API versions, bindings, policies, and retrieval locations. | `prepare` exports fixture and descriptor inventory; `replay` records revision, JAR `80b420157d780fdf115636f7734d3984712f94b7309db867a9bce1caef315a79`, Java/Maven, arguments, pinned child-JVM environment/stripped ambient names, input/config digests, descriptor/API versions, bindings/policies; commands in [evaluation guide](../../../../docs/p6-evaluation.md#environment-pinning-and-provenance) | PASS | `target/p6-evaluation/replay/evidence.json`; [evaluation guide](../../../../docs/p6-evaluation.md#final-evidence-record) |
| P6-R04 | Four profile combinations with real providers; frozen P3/P4 digests/acceptance; composition order captured and reversed for all combined cases; stable-ID regression retained. | `P5JadeCapReplayTest` (5 tests), `P5CombinedReplayTest` (3 tests), `P3CompositionTest` (7 tests), `P3FixtureReplayTest`, `P3FixtureDigestTest`/`P4FixtureDigestTest`, `P4FixtureReplayTest` | PASS | `trading-app/src/test/java/com/melg/trading/app/P5CombinedReplayTest.java` |
| P6-R05 | Zero/baseline/doubled costs on the frozen P4 input fixture/horizon with fixed non-cost inputs reconcile independently; zero-cost target rearm and open exposure; baseline `-4.30`; doubled `-6.60`. | `P6CostSensitivityTest.zeroBaselineAndDoubledCostsReconcileWithoutDoubleCountingSlippage` on frozen `MNQ-P4-SYNTHETIC-v1`; hand calculations in [evaluation guide](../../../../docs/p6-evaluation.md#accounting-sensitivity-calculations) | PASS | `trading-app/src/test/java/com/melg/trading/app/P6CostSensitivityTest.java` |
| P6-R06 | Matched stop/target cases differ only exit-bar low `19989.00` vs `19990.25`; stop/target outcomes, ambiguity marker/event, and `40.50` difference. | `P6AmbiguitySensitivityTest.singleLowEditSwitchesAmbiguousStopToTargetOnlyExit`; matched bar identity `open 20000.00 / high 20011.00 / close 20000.00`, stop `19990.00`, target `20010.00` | PASS | `trading-backtesting/src/test/java/com/melg/trading/backtesting/P6AmbiguitySensitivityTest.java` |
| P6-R07 | ADRs 0001–0004 reviewed with guard scope, dependency/SBOM, phase order, native-map assertions/dispositions, and extension source trail through evaluated revision. | `ArchitectureTest` 5/5, CycloneDX SBOM 31 components/runtime dependency tree, `P6PhaseOrderTest`, ADR/native-rule review and P3→P5→evaluated source trail | PASS | [Architecture review](architecture-review.md) |
| P6-R08 | Java 25 verify, 80% line gate, full-suite XML, per-class branch counts/ratios and explicit disposition for the four critical classes. | Clean `verify` passed 346 tests, 93.05% line coverage (`5058/5436`); coverage script: ExecutionSimulator 179/227 (78.85%, EXCEPTION_REQUIRED), RiskManager 33/34 (97.06%, PASS), TradingLedger 35/42 (83.33%, EXCEPTION_REQUIRED), BacktestRun 40/50 (80.00%, EXCEPTION_REQUIRED); no maintainer exceptions, blocksGo=true. **Scope note:** P6-R08 intentionally hardens parent §10.2's *proposed initial* 90% branch gate into a binding 90% branch gate for each of these four classes, including `TradingLedger` and `BacktestRun`; this approved escalation is one NO-GO contributor. | FAIL | `target/p6-evaluation/coverage.json`; [architecture review](architecture-review.md#coverage-exception-requests-not-approved) |
| P6-R09 | Synthetic architectural proof label, limitations, and packaged P4 peak-RSS baseline with fixture size/runtime/command and no scalability threshold. | `measure_rss.py` measured packaged replay JVM at evaluated revision: `547360 kB` (534.53 MiB), 35,640 rows / 2,102,797 bytes, elapsed `0:04.48`; limitations recorded, no threshold/scalability claim | PASS | `target/p6-evaluation/rss/rss-measurement.json` (SHA-256 `ac369e7c52049d3332eb5d3c3d993b89a3c6bcf5399263b7ccf0e6abc0cbece7`) |
| P6-R10 | Exit recommendation applies all mandatory gates; missing/failing gate forces NO-GO; maintainer decision separate from next-scope authorization. | **NO-GO recommended** because P6-R08 and P6-R11 mandatory gaps remain; all parent POC requirements and other P6 gates pass; maintainer exit decision pending and next-scope authorization not granted | PASS | This file; final evidence bundle below |
| P6-R11 | Packaged unknown-field probes cover every supported namespace with valid controls; observed typo acceptance remains FAIL/NOT VERIFIED blocker until separately approved correction. | `run_configuration_probes.py`: 5/5 valid controls PASS; backtesting negative PASS; `trading`, `trading.market-data` (`timeframess`), `trading.strategies` (`enabled-profile-idss`), `trading.strategies.jadecap` negative FAIL (exit 0, replay ran, run-0001 created); `P6StrictConfigurationTest` corroborates pre-source rejection for passing backtesting namespace | FAIL | `target/p6-evaluation/config-probes/configuration-probes.json` (SHA-256 `65bca5b2e6f6155caa1d414f5125a39c9156855cdd031c6e4049c2e62b9edec8`); no correction approval reference |

## Group 2 focused verification

Run from the repository root with Java 25; `-Dsurefire.failIfNoSpecifiedTests=false` is required because the selected test classes live in different modules. The incremental compiler can retain stale output after a failed compile, so use `clean` when rerunning a focused suite after a compile error.

```sh
./mvnw -B -o -pl trading-app -am \
  -Dtest=CommittedFixtureTest,TtfmStrategyInstanceTest,TradingApplicationTest,AnalysisStartupTest,P3StartupAndManifestTest,CsvBarReaderTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -B -o -pl trading-market-data -am \
  -Dtest=SessionBarAggregatorTest -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -B -o -pl trading-backtesting -am \
  -Dtest=RiskAndLedgerTest,ExecutionSimulatorTest,BacktestingEngineTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -B -o -pl trading-app -am \
  -Dtest=P4FixtureReplayTest,P5JadeCapReplayTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Observed results: 22 tests in the core startup/data/strategy-focused run, 21 `SessionBarAggregatorTest` tests, 27 risk/simulator/engine tests, 5 `P4FixtureReplayTest` tests, and 5 `P5JadeCapReplayTest` tests passed with zero failures.

## Group 3 focused verification

```sh
./mvnw -B -o -pl trading-app -am \
  -Dtest=P5CombinedReplayTest,P5JadeCapReplayTest -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -B -o -pl trading-strategies -am \
  -Dtest=JadeCapStrategyTest -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -B -o -pl trading-app -am \
  -Dtest=P3CompositionTest,P5CombinedReplayTest,P6ArtifactLineageTest,P6ComposedFailureTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -B -o -pl trading-market-data -am \
  -Dtest=P3FixtureDigestTest,P4FixtureDigestTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Observed results: `P5CombinedReplayTest` 3 tests, `P5JadeCapReplayTest` 5 tests, `JadeCapStrategyTest` 6 tests, `P3CompositionTest` 7 tests, `P3FixtureReplayTest` passed, `P6ArtifactLineageTest` passed, `P6ComposedFailureTest` passed, and P3/P4 digest tests passed (4 tests). Combined runs asserted captured registered/effective provider order, all nine artifacts equal under reversed input order, parsed rejected-intent joins with zero orders, and listener evidence source bars.

## Group 4 focused verification

```sh
./mvnw -B -o -pl trading-app -am \
  -Dtest=P6CostSensitivityTest -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -B -o -pl trading-backtesting -am \
  -Dtest=P6AmbiguitySensitivityTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Observed results: `P6CostSensitivityTest` passed with zero-cost open mark `-2.00` / equity `9998.00`, baseline net `-4.30` / equity `9995.70` / planned risk `6.30`, and stressed net `-6.60` / equity `9993.40` / planned risk `8.60`. `P6AmbiguitySensitivityTest` passed with stop `19989.75` / net `-22.30` / ambiguity marker and event versus target `20010.00` / net `18.20` / no ambiguity, equity difference `40.50`.

## Group 5 packaged verification

```sh
python3 scripts/p6/run_packaged_replays.py prepare \
  --artifacts-dir target/p6-evaluation/prepared --skip-build
python3 scripts/p6/run_packaged_replays.py replay \
  --prepared-dir target/p6-evaluation/prepared \
  --output-dir target/p6-evaluation/replay
python3 -m unittest scripts/p6/test_run_packaged_replays.py -v
python3 scripts/p6/run_packaged_replays.py replay \
  --prepared-dir target/p6-evaluation/prepared \
  --output-dir /tmp/opencode/p6-isolation-probe \
  --network-isolator /bin/false
```

Observed results: prepare produced `preparation.json`, the deterministic JadeCap fixture export, and descriptor inventory. Replay passed all six isolated runs with run numbers `run-0001`/`run-0002`, nine artifacts per run, equal canonical hashes and configuration identities, and known-answer assertions for all three cases; the ambient `TRADING_MODE=paper`, `SPRING_PROFILES_ACTIVE=json-logs`, and `JAVA_TOOL_OPTIONS=-Dambient=true` names were recorded as stripped under the pinned minimal environment. The runner unit checks passed 4/4 (altered copy rejected, missing artifact rejected, unavailable isolation fails closed, environment pinning/scrubbing verified). The `/bin/false` isolation probe exited 2 with `refusing online replay` and created no output directory. Expected hashes match the [evaluation guide table](../../../../docs/p6-evaluation.md#packaged-replay-strict-configuration-coverage-and-rss). Final evidence JSON SHA-256: `f6bfca0175e93457857f772b330af33186faba6cb4b25cd8c06173a06dcf23db`.

## Group 6 focused verification

```sh
./mvnw -B -o -pl trading-app -am \
  -Dtest=P6StrictConfigurationTest -Dsurefire.failIfNoSpecifiedTests=false test

python3 scripts/p6/run_configuration_probes.py \
  --prepared-dir target/p6-evaluation/prepared \
  --output-dir target/p6-evaluation/config-probes
```

Observed results: the packaged probe inventory covers all actual supported namespaces: `trading`, `trading.market-data`, `trading.backtesting`, `trading.strategies`, and `trading.strategies.jadecap`. `P6StrictConfigurationTest` passed (unknown backtesting field rejects before the counting source opens); the packaged probe command exited `1`, with 5/5 valid controls passing, only `trading.backtesting` negative passing, and the four other namespace negatives (`trading.unknown-root-field`, `trading.market-data.timeframess`, `trading.strategies.enabled-profile-idss`, and `trading.strategies.jadecap.unknown-jadecap-property`) exiting `0`, starting replay, producing a completed `run-0001` manifest, and emitting snapshot/order output without a field diagnostic. `P6-R11` is therefore **FAIL**, not PASS; this is the recorded `NO-GO` blocker. No runtime behavior was changed and no separately approved correction reference exists. Any approved correction requires rebuilding the final evaluated executable on a new clean revision and refreshing the probes, packaged pairs, and evidence.

## Group 7 focused verification

```sh
./mvnw -B spotless:apply
./mvnw -B clean verify
cp trading-app/target/site/jacoco-aggregate/jacoco.xml target/p6-evaluation/jacoco-full.xml
python3 scripts/p6/coverage.py \
  --xml target/p6-evaluation/jacoco-full.xml --output target/p6-evaluation/coverage.json
python3 scripts/p6/measure_rss.py \
  --prepared-dir target/p6-evaluation/prepared --output-dir target/p6-evaluation/rss
```

Observed results on clean revision `65a07c9423526befbb85ff0ff05f0590c3bff3f7`: Google Java Format clean; `./mvnw -B clean verify` passed 346 tests, architecture checks, 80% aggregate line gate with 93.05% line coverage (`5058/5436`), and CycloneDX runtime SBOM (31 components, no broker/AI/database/TA4J runtime dependency). `ArchitectureTest` 5/5 and `P6PhaseOrderTest` passed. Coverage extraction exited `1` (`blocksGo=true`) with the three shortfalls recorded as `EXCEPTION_REQUIRED`; RiskManager passed at 97.06% after focused tests. Peak-RSS measurement passed for the packaged replay JVM: `547360 kB` (534.53 MiB), 35,640 rows, 2,102,797 bytes, elapsed `0:04.48`; CSV/journal/report in-memory retention and the no-threshold limitation are recorded. Network-disabled smoke passed 9/9 and network-disabled sensitivity tests passed both `P6CostSensitivityTest` and `P6AmbiguitySensitivityTest`.

## Final evidence bundle and exit recommendation

- **Source revision:** `65a07c9423526befbb85ff0ff05f0590c3bff3f7` (working tree clean).
- **Executable:** packaged JAR SHA-256 `80b420157d780fdf115636f7734d3984712f94b7309db867a9bce1caef315a79`; Java 25.0.1; Maven 3.9.11.
- **Retained bundle:** committed at `openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/evidence-bundle.tar.gz` (SHA-256 `985a885971f27ce9e5feee06e0d1b9aa820802c5e1c91eab2031caaedacf6e5b`), itemized by [evidence-bundle-manifest.json](evidence-bundle-manifest.json) with relative paths, sizes, and SHA-256 digests; the original developer-local capture remains at `~/.local/share/melg-trading-platform/p6-evidence/65a07c9423526befbb85ff0ff05f0590c3bff3f7/80b420157d780fdf115636f7734d3984712f94b7309db867a9bce1caef315a79/evidence-bundle.tar.gz`.
- **Retained contents:** `verify.log`, `jacoco-full.xml`, `bom.json`, `coverage.json`, preparation/descriptor inventory/fixture digests, six packaged run directories and logs, configuration probe results, RSS measurement/logs, and offline smoke/sensitivity logs.
- **Environment provenance:** packaged replay, configuration-probe, and RSS scripts pin a minimal child-JVM environment (`HOME`/`PATH`, `TZ=UTC`, `LANG`/`LC_ALL=C.UTF-8`), remove ambient `TRADING_*`, `SPRING_*`, `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS`, `JDK_JAVA_OPTIONS`, `CLASSPATH`, and locale overrides, and record pinned variables plus stripped ambient names in their reports. `test_replay_environment_pins_and_scrubs_ambient_overrides` covers the policy.
- **Parent-document drift:** parent §4.6 lists eight legacy outputs and omits `fills.csv`; P4-R10 and the shipped serializer define the nine-artifact suite verified by P6-R02.
- **Parent requirements:** `POC-R01` through `POC-R20` all `PASS`. **P6 acceptance:** `P6-R01`–`P6-R07`, `P6-R09`, `P6-R10` `PASS`; `P6-R08` and `P6-R11` `FAIL`.
- **Recommendation:** **NO-GO** for this revision under P6-R10 because (1) P6-R11 strict configuration fails four namespaces without a separately approved correction, and (2) P6-R08 has three classes below the 90% branch-coverage target without maintainer-approved exceptions. Corrective work requires separate approval, a new clean revision, rebuild, and refreshed evidence.
- **Maintainer exit decision:** **PENDING** — no exit approval is recorded here. Next-scope authorization remains separate and not granted. The result is **synthetic architectural proof only**; empirical/historical research requires licensed data and an approved protocol, and no paper/live/broker authorization is granted.
