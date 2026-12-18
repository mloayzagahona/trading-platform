# Design

## Context

See [proposal.md](proposal.md) for motivation and the [evaluation delta](specs/poc-evaluation/spec.md) for acceptance behavior. This is a cross-module evaluation harness and evidence change, so a design is needed even though production behavior remains fixed.

Observed implementation and existing evidence:

- `ReportRenderer` publishes nine artifacts and hashes the canonical manifest, CSV/JSONL records, and a result summary without the self-referential hash field. `ManifestRenderer` excludes input paths and carries semantic configuration, input identities, policies, and bindings. The evidence companion must add source/JAR identities and descriptor versions.
- `P4FixtureReplayTest` supplies the packaged P4 arguments; `P5ReplayFixture` generates JadeCap M1 CSV/calendar inputs in temporary directories. `P5CombinedReplayTest` exercises real providers, opposing/exposure variants, and disabled profiles, but some assertions currently use string containment and compare only events/results.
- `TradingApplication.application()` supports test initializers. Existing listener seams expose strategy/evidence observations without changing runtime reports.
- `BacktestingProperties.rejectUnknownKeys` provides explicit strict checking. Root and strategy property binding do not provide equivalent explicit rejection in the inspected startup path. The standalone specification records accepted market-data/strategy typos; this planning run has not reproduced those CLI executions.
- `README.md` documents Linux `unshare` network isolation, packaged Docker replay, aggregate XML at `trading-app/target/site/jacoco-aggregate/jacoco.xml`, and runtime SBOM at `trading-app/target/bom.json`.
- The accepted backtesting specification explicitly publishes snapshots before interval simulation. Parent §6.1 places finalization later. P6 requires documenting and verifying the existing observer/evaluation distinction rather than changing replay order.

## Goals / Non-Goals

**Goals:**

- Make each evidence row point to a concrete assertion and captured result from an identified revision.
- Separate test-process instrumentation from packaged-executable reproduction; neither alone proves every requirement.
- Keep fixture generation deterministic and make generated JadeCap inputs available to clean-checkout command-line reproduction.
- Preserve full-suite coverage before any focused replay overwrites test outputs.

**Non-Goals:**

- Production fixes, new report fields or serializers, alternate replay sequencing, or new plugin APIs.
- Treating archived outcomes, coverage percentages, or repeatability alone as correctness proof.
- A performance benchmark framework or profitability evaluation.

## Decisions

### 1. Own evaluation behavior in one additive capability

Use `poc-evaluation` for the evidence contract. Reference the existing runtime specs without modifying them. Keep one-to-one P6-R01–R11 identifiers and a parent acceptance table in the delta; split implementation tasks by evidence-producing work.

Alternative: modify every runtime spec to repeat its evaluation checks. Rejected because P6 changes the acceptance evidence, not the runtime semantics.

### 2. Reuse fixtures and add narrowly scoped evaluation helpers

Place app-composition, artifact-join, and provider-failure assertions with `trading-app` tests. Place focused simulator sensitivity assertions with `trading-backtesting` tests. Reuse P3/P4 digest checks and P5 generators, retaining frozen fixture bytes and existing accepted expectations.

Add a test-side fixture export entry point or equivalent deterministic test command that materializes the existing bullish JadeCap fill case under `target/p6-evaluation/fixtures`. Reuse the P5 known-answer overrides rather than creating a different bullish strategy case. Record generator identity and output digests. Copy CSV, metadata, and calendar into both pair locations.

For combined tests, capture the real provider list at the composition seam and assert it is actually reversed before deterministic sorting. Parse CSV/JSON artifacts and join stable intent/order/risk/evidence IDs; substring checks are insufficient proof that a specific rejected intent created no order. Use the existing evidence listener for source-bar identities not serialized into canonical artifacts.

Alternative: make all evidence new end-to-end fixtures. Rejected because it duplicates proven cases and obscures which gaps P6 closes.

### 3. Use an external packaged-replay runner

Add a small evaluation command under `scripts/` that accepts the packaged JAR and prepared fixtures. Perform dependency resolution, build, and fixture export before entering the network-disabled replay phase. The runner wraps each `java -jar` invocation in `unshare --user --map-current-user --net --` and requires that isolation. Missing isolation fails closed with an explicit error and never falls back online or to a container path.

Run packaged replay, configuration probes, and RSS measurement with a pinned minimal child environment (`TZ=UTC`, `LANG`/`LC_ALL=C.UTF-8`, inherited `PATH`/`HOME` only) and record the effective pinned variables plus stripped ambient variable names. Remove ambient `TRADING_*`, `SPRING_*`, `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS`, and `JDK_JAVA_OPTIONS` overrides so ambient state such as `TRADING_MODE=paper` cannot change results or fail startup while recorded arguments stay identical.

Build once for an evaluated run set, record the JAR digest, and reuse it for all six JVMs. Use distinct absolute input paths inside each JVM's namespace, not merely different host mounts mapped to the same container path. Use separate output roots, pre-create an occupied run-directory slot in one root, and record the actual allocated numbers. Require all nine filenames and direct byte comparisons; parse their logical records and summary hashes for diagnostic assertions as well.

Capture stdout/stderr and process exits separately from canonical artifacts. Assert the known-answer behavior in addition to pair equality so two identical failures cannot pass.

Alternative: two Spring contexts or Maven test JVMs only. Rejected because they do not establish packaged-executable reproduction. Do not introduce a second canonical serializer to normalize away differences.

### 4. Keep an independent accounting oracle

Use explicit decimal hand calculations in tests/evidence, not calls back into the production ledger to calculate expected values. Run the P4 cost variants at the same full horizon, with only the three cost inputs changed. Explain zero-cost target rearm and retained exposure versus baseline/stressed management exits.

For ambiguity, use a focused position whose target is already active before the exit bar. Keep metadata, entry, costs, and OHLC values other than the exit low identical. Assert the single-field input difference, both exit prices, event/marker presence or absence, costs, net P&L, and the 40.50 equity difference.

Alternative: change STOP_FIRST to a different policy. Rejected because the accepted runtime supports the fixed policy and P6 changes only the fixture low.

Parent §4.6 lists eight legacy reporting outputs and predates the P4 `fills.csv` addition; the shipped serializer and P4-R10 define the nine-artifact suite used by P6-R02. The evaluation record notes this parent-document drift instead of treating the eight-item list as current.

### 5. Exercise allocated-run failures through the real application

Register a throwing required analysis provider through the test initializer/composition seam, using a valid descriptor and capability so binding succeeds. Trigger its exception during evaluation after run allocation, with a writable sink. Assert actual failure, provider/capability/watermark diagnostic, one FAILED manifest, and absence of every success artifact. Keep this separate from packaged success reproduction.

Alternative: throw directly from a backtesting evaluation-port stub. Useful existing unit coverage, but insufficient for the parent requirement's real-provider application path.

### 6. Treat strict configuration as an external correction dependency

Inventory actual supported namespaces from application binding, initially `trading`, `trading.market-data`, `trading.backtesting`, `trading.strategies`, and `trading.strategies.jadecap`. Include any additional supported namespace in the evaluated revision; do not invent configurable TTFM fields that do not exist.

For every namespace, pair a valid packaged run with a one-field typo mutation, including the two observed typo spellings. Assert nonzero exit, field-specific diagnostic, no snapshot/replay-start output, and no success artifacts in fresh output roots. Corroborate the no-start assertion using an app-level counting source/listener seam where necessary; document exactly what observation establishes pre-replay rejection.

Before a separately approved fix lands, retain the failing probe as blocker evidence. Do not disable it, weaken its expectation, or treat rejection as implemented merely because the plan exists. Independent evaluation work can continue and a truthful NO-GO report can be produced. Verification of a corrected revision requires rebuilding and refreshing the final evidence set against that revision.

Alternative: implement broad strict binding in P6. Rejected by the standalone scope boundary.

### 7. Bind evidence, coverage, and architecture conclusions to the revision

Commit a compact `implementation-evidence.md` beside this change's artifacts. During execution, collect full logs, fixture exports, six run directories, sensitivity outputs, dependency/SBOM evidence, and coverage XML under `target/p6-evaluation/<revision>/<executable-digest>/`. Publish the bundle to a retained build-artifact location (a shared/CI artifact store or committed archive) with a manifest of relative paths, sizes, and hashes, and record its locator and checksum; a disposable local `target` path alone is not the final retention record.

Use a clean committed source revision for final exit evidence. A working-tree trial may aid development but cannot stand in for the identified final build. Record exact invocation/environment identities and descriptor versions from the evaluated providers. Keep effective semantic configuration digests distinct from fixture-file digests and preserve the runtime's existing hash algorithm.

Run `./mvnw spotless:apply` and `./mvnw -B verify` with Java 25. Immediately preserve the full-suite aggregate XML before focused commands. Extract production class BRANCH counters for `ExecutionSimulator`, `RiskManager`, `TradingLedger`, and `BacktestRun`; compute each ratio separately, without package averages or rounding a shortfall up to 90%. Missing counters are NOT VERIFIED. Add meaningful causal/negative-path tests where appropriate; only the maintainer can approve a measured exception. Record explicitly that P6-R08 converts the parent §10.2 *proposed initial* 90% branch gate for critical simulator/risk rules into a binding 90% branch gate for each of these four classes, including `TradingLedger` and `BacktestRun`; the approval reference is the P6 planning decisions and this can be one reason for a `NO-GO` when exceptions are absent.

Review ADRs 0001–0004, architecture test coverage, resolved dependencies/SBOM, observer/evaluation phase evidence, and both native-rule maps. Preserve `b28fa99..97b42f1` as the P5 extension proof, then review `97b42f1..<evaluated-revision>` by affected area with approval references and current checks. Record no-change areas explicitly.

Measure peak RSS of the packaged P4 baseline JVM using `/usr/bin/time -v` around the Java process inside the network namespace, with output redirected to retained files. Record fixture rows/bytes, elapsed runtime, Java identity, and command. Describe current CSV, journal, and report retention; infer no capacity threshold from this single run.

Alternative: cite archived verification and historical P5 diff only. Rejected because those establish historical implementation evidence, not the currently evaluated binary.

### 8. Separate evaluation completion from a successful exit

The evidence matrix contains parent rows and P6 subchecks, with only PASS/FAIL/NOT VERIFIED observations. Coverage exceptions have separate maintainer references; they do not turn a measured percentage into a false passing measurement. The final gate applies the expressly allowed exception disposition.

An evaluation can finish with NO-GO when the evidence identifies blockers. Maintainer acceptance and next-scope authorization are separate records. Do not invent an approval, licensed dataset, research protocol, or successful outcome.

## Risks / Trade-offs

- **Known strict-configuration blocker** → Continue independent evidence work, link the separately approved correction when available, and retain NO-GO until corrected behavior is verified.
- **Generated P5 inputs are temporary today** → Provide a deterministic export command and digest checks before packaged replay.
- **False confidence from reversed lists that never reach composition** → Assert the list at the actual input seam and retain observed order.
- **Coverage overwritten by focused tests** → Copy full-suite XML immediately after verify and tie it to the evaluated revision.
- **Unavailable network namespace or artifact retention facility** → Record missing evidence explicitly and do not execute the packaged replay; the runner requires `unshare` and has no container fallback.
- **Post-P5 source drift** → Review the second source interval and rebuild evidence after runtime corrections.
- **Scope creep from uncovered defects** → Record a finding and a separate approval dependency; do not alter production semantics in this change.

## Migration Plan

There is no runtime deployment or data migration. Add evaluation tests, helpers, commands, and documentation; run them on a clean identified revision; publish the evidence bundle; obtain a separate maintainer exit decision. Rollback removes the additive evaluation assets and documentation without changing runtime behavior or frozen fixtures.
