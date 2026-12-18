# P6 Implementation Evidence

**Evaluated revision:** `7ffbc74a1ce652e2445621a94977fb3e5b7ea124`
**Executable identity:** `trading-app-0.1.0-SNAPSHOT.jar` SHA-256 `a9aefbb82d4666df9cd5e3c4d06ee7b28ba9b3adb86fa42480c0f6fd271903e7`
**Evidence status:** Final evaluation complete for this clean revision; **GO** recommendation; maintainer exit decision recorded **GO** on 2026-12-18.

**Recommendation:** **GO** for this revision. The P6-R11 strict-configuration blocker is resolved by the separately approved correction (commit `1ee02fe6159515b48fa2d7878497a0488abd8519`, change `fix-p6-r11-strict-config-rejection`, archived at closeout under `openspec/changes/archive/2026-12-18-fix-p6-r11-strict-config-rejection/`) and verified by 5/5 namespace probes on the rebuilt final executable; the P6-R08 coverage blocker is resolved by three maintainer-approved exceptions recorded in [coverage-exceptions.json](coverage-exceptions.json), which make the branch-coverage gate non-blocking. Synthetic architectural proof only; this is an exit decision, not next-scope authorization.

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
| POC-R18 | Three packaged pairs reproduce canonical hash, manifest identity, ordered records, and all nine artifacts. | `scripts/p6/run_packaged_replays.py` (six isolated runs; TTFM `2e0b44...`, combined `bf44d6...`, JadeCap `042eab...`; all pair artifacts equal) | PASS | `target/p6-evaluation/replay/evidence.json` (SHA-256 `52088bbeaa68edfbbfca8f8f701ce26394e2c0933ad18ee29430abb80d2eeff5`) |
| POC-R19 | Bound real required provider throwing after allocation fails composed P4 run with diagnostics, one FAILED manifest, no success artifacts. | `P6ComposedFailureTest.boundProviderFailurePublishesOnlyFailedManifestWithComposedDiagnostics`; supporting `AnalysisReplayFailureTest`, `BacktestingEngineTest.failurePropagation...` | PASS | `trading-app/src/test/java/com/melg/trading/app/P6ComposedFailureTest.java` |
| POC-R20 | Packaged synthetic replay succeeds with networking disabled and no external services. | `SyntheticReplayTest`, P4/P5 replay tests, network-disabled smoke 9/9, packaged runner six runs | PASS | `target/p6-evaluation/offline-smoke.log`; `target/p6-evaluation/replay/evidence.json` |

## P6 requirement and subcheck matrix

| P6 requirement | Expectation | Test or fixture | Observed outcome | Evidence location |
| --- | --- | --- | --- | --- |
| P6-R01 | Every parent and P6 row records anchored expectation, evidence, observed outcome, and location. | This evidence record; captured `openspec validate --archived --strict` output | PASS | [openspec-validation.txt](openspec-validation.txt); this file |
| P6-R02 | TTFM-only, combined same-direction, and bullish JadeCap-only each reproduce twice in isolated fresh JVMs with identical nine artifacts and logical records. | `scripts/p6/run_packaged_replays.py replay` (6 runs, run-0001/run-0002 per pair, all nine files direct-compared, logical records/hash/config identity equal); `test_run_packaged_replays.py` altered-copy/isolation tests | PASS | `target/p6-evaluation/replay/evidence.json` (SHA-256 `52088bbeaa68edfbbfca8f8f701ce26394e2c0933ad18ee29430abb80d2eeff5`) |
| P6-R03 | Companion evidence records revision, executable, toolchain, exact arguments, pinned child-JVM environment, input/config digests, descriptor/API versions, bindings, policies, and retrieval locations. | `prepare` exports fixture and descriptor inventory; `replay` records revision, JAR `a9aefbb82d4666df9cd5e3c4d06ee7b28ba9b3adb86fa42480c0f6fd271903e7`, Java/Maven, arguments, pinned child-JVM environment/stripped ambient names, input/config digests, descriptor/API versions, bindings/policies; commands in [evaluation guide](../../../../docs/p6-evaluation.md#environment-pinning-and-provenance) | PASS | `target/p6-evaluation/replay/evidence.json`; [evaluation guide](../../../../docs/p6-evaluation.md#final-evidence-record) |
| P6-R04 | Four profile combinations with real providers; frozen P3/P4 digests/acceptance; composition order captured and reversed for all combined cases; stable-ID regression retained. | `P5JadeCapReplayTest` (5 tests), `P5CombinedReplayTest` (3 tests), `P3CompositionTest` (7 tests), `P3FixtureReplayTest`, `P3FixtureDigestTest`/`P4FixtureDigestTest`, `P4FixtureReplayTest` | PASS | `trading-app/src/test/java/com/melg/trading/app/P5CombinedReplayTest.java` |
| P6-R05 | Zero/baseline/doubled costs on the frozen P4 input fixture/horizon with fixed non-cost inputs reconcile independently; zero-cost target rearm and open exposure; baseline `-4.30`; doubled `-6.60`. | `P6CostSensitivityTest.zeroBaselineAndDoubledCostsReconcileWithoutDoubleCountingSlippage` on frozen `MNQ-P4-SYNTHETIC-v1`; hand calculations in [evaluation guide](../../../../docs/p6-evaluation.md#accounting-sensitivity-calculations) | PASS | `trading-app/src/test/java/com/melg/trading/app/P6CostSensitivityTest.java` |
| P6-R06 | Matched stop/target cases differ only exit-bar low `19989.00` vs `19990.25`; stop/target outcomes, ambiguity marker/event, and `40.50` difference. | `P6AmbiguitySensitivityTest.singleLowEditSwitchesAmbiguousStopToTargetOnlyExit`; matched bar identity `open 20000.00 / high 20011.00 / close 20000.00`, stop `19990.00`, target `20010.00` | PASS | `trading-backtesting/src/test/java/com/melg/trading/backtesting/P6AmbiguitySensitivityTest.java` |
| P6-R07 | ADRs 0001–0004 reviewed with guard scope, dependency/SBOM, phase order, native-map assertions/dispositions, and extension source trail through evaluated revision. | `ArchitectureTest` 5/5, CycloneDX SBOM 31 components/runtime dependency tree, `P6PhaseOrderTest`, ADR/native-rule review and P3→P5→evaluated source trail | PASS | [Architecture review](architecture-review.md) |
| P6-R08 | Java 25 verify, 80% line gate, full-suite XML, per-class branch counts/ratios and explicit disposition for the four critical classes. | Clean `verify` on the evaluated revision passed 356 tests, 93.13% aggregate line coverage (`5086/5461`). Coverage gate without exceptions exited `1` (`blocksGo=true`): ExecutionSimulator 179/227 (78.85%, EXCEPTION_REQUIRED), RiskManager 33/34 (97.06%, PASS), TradingLedger 35/42 (83.33%, EXCEPTION_REQUIRED), BacktestRun 40/50 (80.00%, EXCEPTION_REQUIRED). With the maintainer-approved [coverage-exceptions.json](coverage-exceptions.json) (revision pinned to `7ffbc74a1ce652e2445621a94977fb3e5b7ea124`, approver Manuel Loayza, 2026-12-18) the gate exited `0` (`blocksGo=false`): three `APPROVED_EXCEPTION` dispositions plus RiskManager `PASS`. **Scope note:** P6-R08 intentionally hardens parent §10.2's *proposed initial* 90% branch gate into a binding 90% branch gate for each of these four classes, including `TradingLedger` and `BacktestRun`; this approved escalation was one NO-GO contributor and is now resolved by the recorded maintainer exceptions. | PASS | `target/p6-evaluation/coverage.json`; `target/p6-evaluation/coverage-no-exceptions.log`; `target/p6-evaluation/coverage.log`; [coverage-exceptions.json](coverage-exceptions.json); [architecture review](architecture-review.md#coverage-exception-requests-not-approved) |
| P6-R09 | Synthetic architectural proof label, limitations, and packaged P4 peak-RSS baseline with fixture size/runtime/command and no scalability threshold. | `measure_rss.py` measured packaged replay JVM at evaluated revision: `544596 kB` (531.83 MiB), 35,640 rows / 2,102,797 bytes, elapsed `0:02.95`; limitations recorded, no threshold/scalability claim | PASS | `target/p6-evaluation/rss/rss-measurement.json` (SHA-256 `587f70f21f53e85268228c62f30d9eefc0e95d2f0081dbe7439fce9f43717fde`) |
| P6-R10 | Exit recommendation applies all mandatory gates; missing/failing gate forces NO-GO; maintainer decision separate from next-scope authorization. | **GO recommended**: all mandatory gates pass on the evaluated revision (P6-R08 resolved by approved exceptions, P6-R11 verified on the rebuilt corrected executable); maintainer exit decision recorded separately as **GO** on 2026-12-18; next-scope authorization not granted | PASS | This file; final evidence bundle below |
| P6-R11 | Packaged unknown-field probes cover every supported namespace with valid controls; observed typo acceptance remains FAIL/NOT VERIFIED blocker until separately approved correction. | `run_configuration_probes.py` on the rebuilt final executable: `allNamespacesPassed=true`, 5/5 namespaces PASS (`trading`, `trading.market-data`, `trading.backtesting`, `trading.strategies`, `trading.strategies.jadecap`); every valid control exits 0 and replays; every negative (`unknown-root-field`, `timeframess`, `unknown-backtesting-property`, `enabled-profile-idss`, `unknown-jadecap-property`) exits `1` with a field-identifying diagnostic, no replay start, no success artifacts, zero completed run directories; correction commit `1ee02fe6159515b48fa2d7878497a0488abd8519` with `P6StrictConfigurationTest` and CLI rejection tests passing in the full suite | PASS | `target/p6-evaluation/config-probes/configuration-probes.json` (SHA-256 `aaf5a6195f5896c5b7dff7163128c21583cf9ac0fa1607b09640218ca8faae76`); correction archived under `openspec/changes/archive/2026-12-18-fix-p6-r11-strict-config-rejection/` |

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

Observed results: 22 tests in the core startup/data/strategy-focused run, 21 `SessionBarAggregatorTest` tests, 27 risk/simulator/engine tests, 5 `P4FixtureReplayTest` tests, and 5 `P5JadeCapReplayTest` tests passed with zero failures. Every selected class re-ran and passed inside the full `./mvnw -B verify` suite (356/356 tests) on evaluated revision `7ffbc74a1ce652e2445621a94977fb3e5b7ea124`.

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

Observed results: `P5CombinedReplayTest` 3 tests, `P5JadeCapReplayTest` 5 tests, `JadeCapStrategyTest` 6 tests, `P3CompositionTest` 7 tests, `P3FixtureReplayTest` passed, `P6ArtifactLineageTest` passed, `P6ComposedFailureTest` passed, and P3/P4 digest tests passed (4 tests). Combined runs asserted captured registered/effective provider order, all nine artifacts equal under reversed input order, parsed rejected-intent joins with zero orders, and listener evidence source bars. All selected classes re-ran and passed inside the full `./mvnw -B verify` suite on the evaluated revision.

## Group 4 focused verification

```sh
./mvnw -B -o -pl trading-app -am \
  -Dtest=P6CostSensitivityTest -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -B -o -pl trading-backtesting -am \
  -Dtest=P6AmbiguitySensitivityTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Observed results: `P6CostSensitivityTest` passed with zero-cost open mark `-2.00` / equity `9998.00`, baseline net `-4.30` / equity `9995.70` / planned risk `6.30`, and stressed net `-6.60` / equity `9993.40` / planned risk `8.60`. `P6AmbiguitySensitivityTest` passed with stop `19989.75` / net `-22.30` / ambiguity marker and event versus target `20010.00` / net `18.20` / no ambiguity, equity difference `40.50`. Both tests re-ran and passed inside the full suite on the evaluated revision and were additionally reproduced offline on the evaluated revision (`target/p6-evaluation/offline-sensitivity.log`).

## Group 5 packaged verification

```sh
python3 scripts/p6/run_packaged_replays.py prepare \
  --artifacts-dir target/p6-evaluation/prepared --skip-build
python3 scripts/p6/run_packaged_replays.py replay \
  --prepared-dir target/p6-evaluation/prepared \
  --output-dir target/p6-evaluation/replay
python3 -m unittest discover -s scripts/p6 -p 'test_*.py'
python3 scripts/p6/run_packaged_replays.py replay \
  --prepared-dir target/p6-evaluation/prepared \
  --output-dir /tmp/opencode/p6-isolation-probe \
  --network-isolator /bin/false
```

Observed results on the evaluated revision with a clean working tree and no `--allow-dirty`: `prepare --skip-build` passed against the rebuilt final JAR (digest `a9aefbb82d4666df9cd5e3c4d06ee7b28ba9b3adb86fa42480c0f6fd271903e7` matches the packaged executable) and produced `preparation.json`, the deterministic JadeCap fixture export, and descriptor inventory (SHA-256 `2fec69e6153fe780e20982b44d075c047f3f1e7dcccd755f9e17910bd7bf7088`). Replay passed all six isolated runs with run numbers `run-0001`/`run-0002`, nine artifacts per run, equal canonical hashes and configuration identities, and known-answer assertions for all three cases; the ambient `TRADING_MODE=paper`, `SPRING_PROFILES_ACTIVE=json-logs`, and `JAVA_TOOL_OPTIONS=-Dambient=true` names were recorded as stripped under the pinned minimal environment. The canonical hashes match the evaluation guide: TTFM-only `2e0b44f92b2185d2779db177677b98f9ea80617b2d6544b69f5558d3e63dab92`, combined same-direction `bf44d6fdbe10046dd35e50492b920dfa6a9ee32c3030c1663aba57d1f9560776`, JadeCap bullish `042eab59fa767e0ddaf613937f066b111257f9ed2d280a1f8612fd2e4332bd70`. The P6 script unit checks passed 18/18 (altered copy rejected, missing artifact rejected, unavailable isolation fails closed, environment pinning/scrubbing verified). The `/bin/false` isolation probe exited 2 with `refusing online replay`, executed no Java, and created no output directory. Final evidence JSON SHA-256: `52088bbeaa68edfbbfca8f8f701ce26394e2c0933ad18ee29430abb80d2eeff5`.

## Group 6 focused verification

```sh
./mvnw -B -o -pl trading-app -am \
  -Dtest=P6StrictConfigurationTest -Dsurefire.failIfNoSpecifiedTests=false test

python3 scripts/p6/run_configuration_probes.py \
  --prepared-dir target/p6-evaluation/prepared \
  --output-dir target/p6-evaluation/config-probes
```

Observed results: the packaged probe inventory covers all actual supported namespaces: `trading`, `trading.market-data`, `trading.backtesting`, `trading.strategies`, and `trading.strategies.jadecap`. On the rebuilt final executable of evaluated revision `7ffbc74a1ce652e2445621a94977fb3e5b7ea124` (clean tree, not a development trial), the packaged probe command exited `0` with `allNamespacesPassed=true`: 5/5 valid controls passed, and every namespace negative exited `1` with a diagnostic identifying the offending field, no replay start, no success artifacts, and zero completed run directories (`unknown-root-field`, `timeframess`, `unknown-backtesting-property`, `enabled-profile-idss`, `unknown-jadecap-property`). `P6StrictConfigurationTest` passed in the full suite (unknown fields reject before the counting source opens for every namespace). This verifies the separately approved correction `1ee02fe6159515b48fa2d7878497a0488abd8519`; P6-R11 is **PASS** on this revision. The earlier failing probe run on revision `65a07c9423526befbb85ff0ff05f0590c3bff3f7` (four namespaces accepted typos, replay ran, `run-0001` completed) is retained in git history as the recorded blocker.

## Group 7 focused verification

```sh
./mvnw -B spotless:apply
./mvnw -B clean verify
cp trading-app/target/site/jacoco-aggregate/jacoco.xml target/p6-evaluation/jacoco-full.xml
python3 scripts/p6/coverage.py \
  --xml target/p6-evaluation/jacoco-full.xml --output target/p6-evaluation/coverage.json \
  --exceptions openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/coverage-exceptions.json
python3 scripts/p6/measure_rss.py \
  --prepared-dir target/p6-evaluation/prepared --output-dir target/p6-evaluation/rss
```

Observed results on clean revision `7ffbc74a1ce652e2445621a94977fb3e5b7ea124`: Google Java Format clean; `./mvnw -B clean verify` passed 356 tests, architecture checks, the 80% aggregate line gate with 93.13% line coverage (`5086/5461`), and the CycloneDX runtime SBOM (31 components, no broker/AI/database/TA4J runtime dependency). `ArchitectureTest` 5/5 and `P6PhaseOrderTest` passed. The coverage gate without exceptions exited `1` (`blocksGo=true`) with the three shortfalls recorded as `EXCEPTION_REQUIRED`; with the committed maintainer-approved exceptions it exited `0` (`blocksGo=false`, three `APPROVED_EXCEPTION` plus RiskManager `PASS` at 97.06%). Peak-RSS measurement passed for the packaged replay JVM: `544596 kB` (531.83 MiB), 35,640 rows, 2,102,797 bytes, elapsed `0:02.95`; CSV/journal/report in-memory retention and the no-threshold limitation are recorded. The network-disabled smoke suite passed 9/9 (`SyntheticReplayTest`, `P5JadeCapReplayTest`, `P5CombinedReplayTest`) and the network-disabled sensitivity run passed `P6CostSensitivityTest` and `P6AmbiguitySensitivityTest`, both reproduced on the evaluated revision under `unshare --user --map-current-user --net` with Maven offline mode.

## Final evidence bundle and exit recommendation

- **Source revision:** `7ffbc74a1ce652e2445621a94977fb3e5b7ea124` (working tree clean at evaluation).
- **Executable:** packaged JAR SHA-256 `a9aefbb82d4666df9cd5e3c4d06ee7b28ba9b3adb86fa42480c0f6fd271903e7`; Java 25.0.5.1 (Temurin); Maven 3.9.11.
- **Retained bundle:** committed at `openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/evidence-bundle.tar.gz` (SHA-256 `020cb690d4ae6695b14cc5f795d6efade3e850adcd5512a4546389634b16e2e6`, 227 files), itemized by [evidence-bundle-manifest.json](evidence-bundle-manifest.json) with relative paths, sizes, and SHA-256 digests; the original developer-local capture remains at `~/.local/share/melg-trading-platform/p6-evidence/7ffbc74a1ce652e2445621a94977fb3e5b7ea124/a9aefbb82d4666df9cd5e3c4d06ee7b28ba9b3adb86fa42480c0f6fd271903e7/evidence-bundle.tar.gz`.
- **Retained contents:** `verify.log`, `jacoco-full.xml`, `bom.json`, `coverage.json`, both coverage-gate logs, `coverage-exceptions.json`, preparation/descriptor inventory/fixture digests, six packaged run directories and logs, configuration probe results, RSS measurement/logs, and offline smoke/sensitivity logs.
- **Environment provenance:** packaged replay, configuration-probe, and RSS scripts pin a minimal child-JVM environment (`HOME`/`PATH`, `TZ=UTC`, `LANG`/`LC_ALL=C.UTF-8`), remove ambient `TRADING_*`, `SPRING_*`, `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS`, `JDK_JAVA_OPTIONS`, `CLASSPATH`, and locale overrides, and record pinned variables plus stripped ambient names in their reports. `test_replay_environment_pins_and_scrubs_ambient_overrides` covers the policy.
- **Parent-document drift:** parent §4.6 lists eight legacy outputs and omits `fills.csv`; P4-R10 and the shipped serializer define the nine-artifact suite verified by P6-R02.
- **Parent requirements:** `POC-R01` through `POC-R20` all `PASS`. **P6 acceptance:** `P6-R01` through `P6-R11` all `PASS`.
- **Coverage-exception disposition (P6-R08):** the three exception requests recorded in [architecture-review.md](architecture-review.md#coverage-exception-requests-not-approved) were approved by maintainer Manuel Loayza on 2026-12-18 and are committed as [coverage-exceptions.json](coverage-exceptions.json) (`p6-coverage-exceptions-v1`, revision pinned to `7ffbc74a1ce652e2445621a94977fb3e5b7ea124`). Each entry carries a nonblank reference and the specific untested behaviors: `ExecutionSimulator` (short-side stop/gap branches; exit-order availability and protective-cancellation edge branches; entry expiry/availability edge branches; target-rejection/validation/error guard branches), `TradingLedger` (exposure/position null/different-contract combinations; ledger fill/trade guard branches), `BacktestRun` (snapshot-single-minute guard; runtime failure/partial-publication guards; future protective request; unknown arbitration intent; duplicate-feedback branches). `RiskManager` passes the gate without an exception. The script itself never grants exceptions; the gate result flips from `blocksGo=true` (exit 1) to `blocksGo=false` (exit 0) only through this reviewed file.
- **Strict-configuration correction (P6-R11):** separately approved correction commit `1ee02fe6159515b48fa2d7878497a0488abd8519` (`fix: reject unknown trading config keys before binding`) rejects unknown keys per namespace before typed binding, with `P6StrictConfigurationTest` namespace negatives and CLI rejection tests. The final evaluated executable was rebuilt on clean revision `7ffbc74a1ce652e2445621a94977fb3e5b7ea124` and the probes, packaged pairs, and evidence refreshed on that revision, as required.
- **Recommendation:** **GO** for this revision under P6-R10: all mandatory gates pass, every parent POC requirement and every P6 requirement is `PASS`, and the two former blockers are resolved (P6-R08 by the recorded maintainer exceptions, P6-R11 by the verified correction).
- **Maintainer exit decision:** **GO**, recorded by maintainer Manuel Loayza on 2026-12-18 for revision `7ffbc74a1ce652e2445621a94977fb3e5b7ea124`. The decision is an exit decision only: next-scope authorization remains separate and is not granted. The result is **synthetic architectural proof only**; paper/live/broker operation remains unauthorized, and empirical/historical research requires licensed data and an approved protocol.