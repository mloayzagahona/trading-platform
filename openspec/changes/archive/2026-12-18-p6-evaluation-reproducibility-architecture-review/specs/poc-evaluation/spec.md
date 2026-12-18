# POC Evaluation Spec Delta

## Purpose

Define reproducible evidence and decision rules for evaluating the local, single-contract, synthetic BACKTEST POC without changing accepted runtime behavior.

## ADDED Requirements

### Requirement: P6-R01 Acceptance matrix

The evaluation report SHALL record a verdict for all parent requirements POC-R01–POC-R20 and every P6 exit check against the evaluated revision, identifying expected behavior, test or fixture, observed outcome, and evidence location. Only affirmative evidence SHALL support PASS; missing, skipped, or inconclusive checks SHALL be NOT VERIFIED and contradicted expectations SHALL be FAIL.

#### Scenario: Minimum parent evidence is assessed

- **WHEN** the evaluator prepares the parent acceptance matrix
- **THEN** each row includes current evidence for the following checks

| Parent ID | Required evidence |
| --- | --- |
| POC-R01 | Paper and live modes reject before opening a market-data source. |
| POC-R02 | Invalid CSV schema, invalid or off-tick prices, and duplicate or out-of-order timestamps reject. |
| POC-R03 | Missing active minutes fail strict replay; scheduled holiday closure succeeds. |
| POC-R04 | Same-watermark finalized OHLCV is compared directly before and after a future-only input edit; scheduled truncation is distinguished from unfinished buckets and excluded from pattern inputs. |
| POC-R05 | TTFM cannot enter without its required confirmed swing; JadeCap cannot enter without required history. |
| POC-R06 | Duplicate provider identity and incompatible SPI versions reject. |
| POC-R07 | Missing required dependencies and cycles each reject the plan before replay. |
| POC-R08 | Disabled profiles contribute no evaluations, intentions, or orders; registered-but-disabled JadeCap contributes no binding and leaves TTFM unchanged. |
| POC-R09 | Source and composition evidence demonstrate the P3 synthetic provider and P5 JadeCap extension through existing kernel contracts. |
| POC-R10 | Both provider input orders yield the same same-direction winner and opposing-batch rejection; equal-priority stable-ID tie-breaking remains checked. |
| POC-R11 | Wrong-side stops fail at construction; off-tick prices, expiry, and exhausted capacity reject before simulation, with the assertion and test level identified. |
| POC-R12 | A pending entry and an open position each prevent additional exposure for the contract. |
| POC-R13 | A close-derived signal cannot fill in its signal bar and can fill in the next eligible interval. |
| POC-R14 | A bar reaching both stop and strict target produces one stop fill and an ambiguity reason. |
| POC-R15 | Feedback, fills, fees, spread, and net P&L reconcile; the non-gap protective-stop example produces -22.30 net and the separate gap case has the expected reason. |
| POC-R16 | An entry remains open at end of data with no exit fill, flat confirmation, or closed trade; any unexecuted management exit has a terminal reason. |
| POC-R17 | Versioned provenance and parsed cross-artifact joins link every order, including protection and management, to risk, intention, and evidence; listener evidence supplies source bars where reports carry references only. |
| POC-R18 | All three independent replay pairs satisfy P6-R02. |
| POC-R19 | A real required analysis provider injected into the composed backtesting application throws after run allocation; a writable sink retains exactly one FAILED run-manifest.json with provider/capability/watermark diagnostics and no success artifacts. |
| POC-R20 | Packaged synthetic replay succeeds with networking disabled and no external services or sidecars. |

#### Scenario: Archived success does not replace current verification

- **WHEN** a check has archived evidence but has not been verified against the evaluated revision
- **THEN** the report marks it NOT VERIFIED and identifies the current evidence needed

### Requirement: P6-R02 Independent offline reproduction

The evaluator SHALL run TTFM-only, combined same-direction, and bullish JadeCap-only fill cases twice each in fresh JVMs with networking disabled, using one freshly built packaged executable. Each pair SHALL use equal semantic configuration and identical CSV, metadata, and calendar bytes at different JVM-visible paths, separate output roots, and different run-directory numbers.

#### Scenario: Three packaged pairs reproduce complete artifacts

- **WHEN** the six packaged runs complete
- **THEN** each exits successfully and publishes exactly run-manifest.json, signals.csv, rejected-signals.csv, orders.csv, fills.csv, trades.csv, equity-curve.csv, events.jsonl, and backtest-results.json
- **AND** each pair matches canonical SHA-256, result JSON bytes, canonical manifest identity, and ordered logical records
- **AND** the nine files are directly compared using current serialization, excluding legacy manifest.json, operational logs, and run-directory names from the comparison

### Requirement: P6-R03 Reproduction provenance and retention

Published evaluation evidence SHALL identify the source revision, executable, toolchain, arguments, pinned child-JVM environment, fixtures, input and effective configuration digests, descriptor/API versions, bindings, and policies. It SHALL provide clean-checkout reproduction commands with preparation separated from offline execution, and retain retrievable full artifacts keyed by source revision and executable digest alongside a compact committed evidence record.

#### Scenario: Another maintainer reproduces an evaluation

- **WHEN** the evaluator publishes the evidence record
- **THEN** it includes the JAR SHA-256 or resolved container image ID, build/runtime Java versions, Maven version, exact arguments, fixture IDs, CSV/metadata/calendar SHA-256 values, effective configuration and its SHA-256, provider and strategy descriptor versions, API versions, bindings, and execution policies
- **AND** configuration digests remain distinct from frozen fixture-file digests
- **AND** packaged replay, configuration-probe, and RSS commands pin the child-JVM environment, record effective pinned variables and stripped ambient variable names, and remove ambient `TRADING_*`, `SPRING_*`, `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS`, and `JDK_JAVA_OPTIONS` overrides
- **AND** commands separate dependency/image preparation from offline replay and specify expected exits, assertions, and canonical hashes
- **AND** tests, fixtures, source comparisons, generated reports, and verification outputs have retrieval or reproduction locations
- **AND** companion provenance supplies revision, executable, and implementation identities not established by the runtime manifest

### Requirement: P6-R04 Strategy composition and regression

The acceptance suite SHALL verify all four profile combinations with real enabled providers, rerun frozen P3/P4 digest and acceptance checks, and preserve P4 accounting assertions. Combined cases SHALL retain evidence, ordered events, and canonical results under reversed provider input order; the observed composition input order and the equal-priority stable-ID check SHALL be verified.

#### Scenario: TTFM-only baseline and disabled plugin remain unchanged

- **WHEN** the frozen P4 fixture runs with only TTFM, with and without registered-but-disabled JadeCap
- **THEN** TTFM outcomes remain unchanged, with entry 21500.25, exit 21498.75, net P&L -4.30, planned risk 6.30, and final equity 9995.70
- **AND** frozen P3/P4 file digests and accepted traces remain unchanged

#### Scenario: JadeCap is independent and fill-aware

- **WHEN** mirrored JadeCap-only known-answer cases and different-fill-price cases run
- **THEN** EQ, tick-rounded entry, and structural stop match the accepted cases, gross 3R is recalculated from actual fill, and no TTFM-only binding is required
- **AND** the bullish packaged fixture asserts its fill, subsequent target modification or protective target, and management outcome
- **AND** the split-session fixture confirms exit before the next session

#### Scenario: Real-provider arbitration is stable

- **WHEN** same-direction, opposing, and existing-exposure combined cases run under both real-provider input orders
- **THEN** TTFM priority 50 beats JadeCap priority 60 for same-direction entries, opposing intentions reject together, and existing exposure rejects a new entry
- **AND** conflicting and rejected intent IDs join to artifact rows proving those intentions created no orders
- **AND** ordered evidence, events, and canonical results agree under the reversed order actually presented to composition

#### Scenario: Neither profile evaluates or trades

- **WHEN** both profiles are disabled
- **THEN** there are no profile evaluations, entry intentions, arbitration winners, or orders

### Requirement: P6-R05 Cost sensitivity

The evaluator SHALL compare zero, baseline, and doubled baseline fees, spread, and slippage on the frozen P4 input fixture and replay horizon while holding inputs, horizon, profiles, capital, quantity, and execution policies fixed. Actual fills, cost attribution, realized gross/net P&L, marked exposure, and ending equity SHALL reconcile to hand calculations or a checked ledger calculation without counting executable-price slippage twice.

#### Scenario: Costs change both execution and the exit decision

- **WHEN** the three cost variants run
- **THEN** zero costs rearm the TTFM target, leave no closed trade, and mark -2.00 unrealized with equity 9998.00
- **AND** baseline realizes -4.30 net with equity 9995.70 and doubled costs realize -6.60 net with equity 9993.40
- **AND** the evidence reconciles fills, fees, spread, slippage attribution, gross/net P&L, and exposure, explains the actual-entry-fill effect on the exit decision, and preserves open exposure at the boundary

### Requirement: P6-R06 Intrabar ambiguity sensitivity

The evaluator SHALL compare a synthetic long position reaching both active stop and strict target with a matched target-only variant, changing only the exit bar's low while preserving entry, costs, and STOP_FIRST. The evidence SHALL identify both inputs, reconcile the equity difference, and state that OHLC cannot determine threshold order in the ambiguous bar.

#### Scenario: A single low-price edit removes ambiguity

- **GIVEN** stop 19990.00 and target 20010.00 are active before the exit bar
- **WHEN** the ambiguous exit-bar low 19989.00 is raised to 19990.25 in the target-only variant
- **THEN** the ambiguous case has one stop exit at 19989.75, net P&L -22.30, no target fill, and an ambiguity event and marker
- **AND** the target-only case has one target-limit exit at 20010.00, net P&L 18.20, and no ambiguity
- **AND** the equity difference is 40.50

### Requirement: P6-R07 Architecture and extension review

The evaluation SHALL combine automated boundary and dependency results with source/dependency review against ADRs 0001–0004, native-rule assertions, and extension evidence. The conclusion SHALL apply to the evaluated revision, using the original P5 comparison as historical evidence and explicitly dispositioning subsequent relevant changes, limitations, and affected acceptance requirements.

#### Scenario: Automated guards are supplemented by source and dependency evidence

- **WHEN** the architecture review is recorded
- **THEN** it verifies JDK-only core contracts, Spring composition in trading-app, TA4J isolation to analysis, engine dependency direction, UTC ordering/New York display, and complete synchronous snapshots
- **AND** it identifies automated guard coverage and examines the resolved dependency graph or runtime SBOM for dependencies beyond that coverage
- **AND** it records the actual arbitration path through the core evaluation port and strategy engine

#### Scenario: Publication order and restricted native rules are dispositioned

- **WHEN** the reviewer reconciles parent event ordering and both native-rule coverage maps with assertions
- **THEN** evidence verifies ordinary snapshot observers run before interval execution while analysis and strategy run after execution and feedback, without changing replay order
- **AND** it explicitly dispositions JadeCap native minimum net reward/risk and rounding toward entry against approved gross 3R and rounding away from entry
- **AND** every finding and remaining limitation identifies affected acceptance requirements

#### Scenario: Historical extension proof reaches the evaluated revision

- **WHEN** the evaluator assesses provider extensibility
- **THEN** P3 synthetic provider evidence and the b28fa99-to-97b42f1 source comparison demonstrate adding providers through existing contracts without trading-core edits
- **AND** the 97b42f1-to-evaluated-revision comparison dispositions later changes affecting kernel contracts, provider installation, replay, registry, and simulator behavior, including separate defect corrections
- **AND** each affected area records the change, approval reference, impact on architecture/extension claims, and current verification evidence, or explicitly records no relevant changes

### Requirement: P6-R08 Verification and coverage

The evaluation SHALL record Java 25 Maven-wrapper verification, the existing 80% aggregate production line-coverage gate, network-disabled replay, and full-suite JaCoCo XML. It SHALL report covered/(covered+missed) branches separately for each of the four critical production classes designated by the standalone P6 specification, applying an 85% target per class and explicit maintainer exceptions for measured shortfalls.

#### Scenario: Coverage supports an auditable disposition

- **WHEN** the full verification suite finishes
- **THEN** each critical class has covered and missed branch counts, its computed percentage, and a target disposition from the full-suite report
- **AND** a measured shortfall requires a maintainer-approved exception naming untested behaviors
- **AND** a missing measurement blocks GO and coverage never replaces causal or negative-path assertions

### Requirement: P6-R09 Evidence limits and memory baseline

The report SHALL label the outcome synthetic architectural proof only, identify restricted profiles and engineering assumptions, lack of historical validation, OHLC/cost-model limits, and the fixed-size single-contract boundary. It SHALL include packaged P4 peak resident memory with fixture size, runtime, and measurement command, without a scalability claim or memory acceptance threshold.

#### Scenario: Limits accompany the measured baseline

- **WHEN** the evaluator publishes results
- **THEN** the report names JadeCap EQ and gross 3R assumptions, describes in-memory CSV, journal, and report retention, and records the peak-RSS measurement
- **AND** it distinguishes correctly marked end-of-data exposure from a missed required exit despite eligible intervals
- **AND** no profitability metric is used as an exit threshold

### Requirement: P6-R10 Exit decision

The report SHALL recommend GO only when all parent requirements and mandatory P6 checks pass, with the specified coverage disposition; otherwise it SHALL recommend NO-GO and identify needed corrections or evidence. The maintainer SHALL record the exit decision separately from next-scope authorization. An empirical evaluation SHALL require licensed historical data and an approved research protocol.

#### Scenario: Complete affirmative evidence supports synthetic exit

- **WHEN** all 20 parent requirements, strict configuration, provenance, three offline pairs, four-way composition, frozen regressions, both sensitivities, architecture/native-rule review, memory baseline, and verification/coverage disposition pass
- **THEN** the report recommends GO for the synthetic POC with supporting evidence and remaining limits
- **AND** the maintainer's separate decision does not authorize broker connectivity, paper trading, or live trading

#### Scenario: A mandatory gap blocks exit

- **WHEN** any mandatory check is FAIL or NOT VERIFIED, or a coverage shortfall lacks required approval
- **THEN** the report recommends NO-GO and identifies the correction or evidence needed
- **AND** any runtime behavior correction is handled by a separately approved change before the affected check can pass

### Requirement: P6-R11 Strict configuration acceptance

The evaluation SHALL verify packaged-CLI unknown-field rejection before replay across every supported trading configuration namespace, including root and nested profile configuration. Each namespace SHALL have a passing valid control and a representative single-unknown-field negative case. The known defect SHALL remain a blocker until a separately approved correction is verified.

#### Scenario: Every supported namespace has a rejection check

- **WHEN** the evaluator runs the configuration inventory's cases
- **THEN** the inventory covers root, market-data, strategies, backtesting, and each supported profile-specific namespace
- **AND** each negative adds only one unknown field to otherwise valid configuration and asserts nonzero exit, a diagnostic identifying the field, no replay start, and no success artifacts
- **AND** evidence identifies the assertion proving replay did not start and the successful valid control

#### Scenario: Observed typo acceptance cannot be counted as success

- **WHEN** trading.market-data.timeframess or trading.strategies.enabled-profile-idss is accepted in an otherwise valid packaged run
- **THEN** the check is FAIL and the report records the defect as a blocker
- **AND** PASS requires the separately approved correction reference and current verification of the complete namespace inventory
