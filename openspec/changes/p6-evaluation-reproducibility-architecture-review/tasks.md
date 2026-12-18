# Tasks

Runtime behavior corrections require separate approval and are not implementation tasks in this change. A completed evaluation can recommend NO-GO; a failed check must never be represented as passing to complete this checklist.

## Group 1: Evidence Contract and Deterministic Inputs

**Design Decision:** [1. Own evaluation behavior in one additive capability](design.md#1-own-evaluation-behavior-in-one-additive-capability)
**Spec Requirements:** P6-R01 (acceptance matrix), P6-R03 (provenance fields)
**Modules:** `trading-app` (test scope), `scripts/`
**Dependencies:** None — this group is foundational and feeds all others.

- [x] 1.1 Create the P6 `implementation-evidence.md` matrix with POC-R01–R20 and P6-R01–R11/subchecks. Map each to existing assertions or the additions below; verify all rows have expectation, test/fixture, observed outcome, and evidence-location fields, initially NOT VERIFIED.
- [x] 1.2 Add a deterministic test-side export command for the existing bullish `P5ReplayFixture` fill case, including metadata/calendar copies and digests. Verify two exports have identical bytes and the exported fixture reproduces the existing JadeCap known-answer assertions.
- [x] 1.3 Document fixture preparation and identity-capture commands beside the evaluation instructions. Verify P3/P4 `digests.sha256` checks still pass and no frozen files or accepted trace expectations changed.

**Group acceptance:** The evidence matrix exists in committed Markdown, the fixture export produces deterministic bytes, and frozen digest checks pass unchanged.

## Group 2: Parent Acceptance — Core Constraints

**Design Decision:** [2. Reuse fixtures and add narrowly scoped evaluation helpers](design.md#2-reuse-fixtures-and-add-narrowly-scoped-evaluation-helpers)
**Spec Requirements:** POC-R01–R07 (startup, validation, readiness, identity, dependencies, cycles)
**Modules:** `trading-app`, `trading-core`, `trading-market-data`
**Dependencies:** Group 1 (matrix structure and deterministic inputs)

- [x] 2.1 Run and reference current startup, CSV/schema/tick/sequence, gap/holiday, readiness, provider identity/SPI, and dependency/cycle checks. Add only missing assertions for POC-R01–R07 and verify focused tests establish each row's positive/negative outcome.
- [x] 2.2 Add or strengthen direct published-aggregate comparisons across a future-only input edit and scheduled-truncation exclusion assertions. Verify finalized OHLCV remains equal through the comparison watermark and unfinished buckets are not treated as completed.
- [x] 2.3 Verify parent risk/expiry/capacity, pending/open exposure, next-interval fill, non-gap -22.30 and separate gap assertions. Add missing assertions at their appropriate test levels and record the assertion/test-level mapping for POC-R11–R15.
- [x] 2.4 Strengthen end-of-data evidence to assert entry fill, open mark, no exit fill/flat confirmation/closed trade, and terminal reason for unexecuted management exit. Verify an eligible-session-exit fixture distinguishes a missed exit from a legitimately truncated replay.
- [x] 2.5 Update the matrix with focused-suite commands, assertion names, and artifact/listener evidence for this group. Verify each parent row covered here points to current captured results rather than archived success alone.

**Group acceptance:** All POC-R01–R07 and POC-R11–R16 rows in the evidence matrix have current verification links, and frozen P3/P4 digests remain unchanged.

## Group 3: Strategy Composition and Regression

**Design Decisions:** [2. Reuse fixtures](design.md#2-reuse-fixtures-and-add-narrowly-scoped-evaluation-helpers), [5. Exercise allocated-run failures](design.md#5-exercise-allocated-run-failures-through-the-real-application)
**Spec Requirements:** POC-R08–R10, POC-R17–R18, POC-R19, P6-R04
**Modules:** `trading-app`, `trading-backtesting`
**Dependencies:** Group 2 (core parent acceptance); can run in parallel with Group 4.

- [x] 3.1 Rerun TTFM-only/registered-disabled-JadeCap, JadeCap-only mirrored and different-fill-price cases, split-session exit, and neither-enabled cases. Verify exact standalone §4 outcomes and document current assertions for all four combinations.
- [x] 3.2 Strengthen real-provider combined tests to capture and assert reversed composition input order for same-direction, opposing, and existing-exposure cases. Verify identical evidence, ordered events, canonical results, priority 50/60 behavior, and the existing equal-priority stable-ID regression.
- [x] 3.3 Replace insufficient conflict substring checks with parsed intent-to-rejection/order joins and cover all protective/management order lineage through risk, intent, and evidence. Verify every rejected conflict intent has zero orders and source-bar evidence resolves through the listener.
- [x] 3.4 Add the composed P4 Spring test with a real required throwing analysis provider after allocation and writable sink. Verify failure diagnostics include provider/capability/watermark and the allocated run has exactly one FAILED manifest with no success artifacts.
- [x] 3.5 Update the matrix with composition assertions, artifact joins, and failure-run evidence for this group. Verify each POC-R08–R10, R17–R19 row references current results.

**Group acceptance:** All four profile combinations pass, reversed-order determinism is asserted, parsed artifact joins replace substring checks, and the allocated-run failure produces exactly one FAILED manifest.

## Group 4: Accounting Sensitivities

**Design Decision:** [4. Keep an independent accounting oracle](design.md#4-keep-an-independent-accounting-oracle)
**Spec Requirements:** P6-R05 (cost sensitivity), P6-R06 (intrabar ambiguity)
**Modules:** `trading-backtesting`
**Dependencies:** None — can run in parallel with Groups 2–3 once Group 1 fixture export is available.

- [x] 4.1 Add zero/baseline/doubled-cost P4 evaluation cases holding all non-cost inputs and horizon fixed. Verify exact net/equity outcomes, zero-cost target rearm/open exposure, and independently calculated fill/fee/spread/slippage/realized/unrealized reconciliation.
- [x] 4.2 Add matched active-stop/target fixtures differing only in exit-bar low 19989.00 versus 19990.25. Verify input diff, one exit each, stop/target prices 19989.75/20010.00, net -22.30/18.20, ambiguity event/marker presence versus absence, and equity difference 40.50.
- [x] 4.3 Document both sensitivity calculations, input identities, actual-fill effects on management, and OHLC ordering limits. Verify the expected ledger is independent of production calculation code and slippage is counted only through executable prices.
- [x] 4.4 Update the matrix with sensitivity assertions, hand-calculation references, and fixture identities for P6-R05 and P6-R06.

**Group acceptance:** Costs and ambiguity cases reconcile to hand calculations, the three cost variants produce -2.00 unrealized, -4.30, and -6.60 net, and the ambiguity pair shows 40.50 equity difference with correct event/marker dispositions.

## Group 5: Packaged Offline Reproduction

**Design Decision:** [3. Use an external packaged-replay runner](design.md#3-use-an-external-packaged-replay-runner)
**Spec Requirements:** P6-R02 (independent offline reproduction), P6-R03 (provenance and retention)
**Modules:** `scripts/`, `trading-app`
**Dependencies:** Groups 1 (fixture export), 3 (composition pairs), 4 (sensitivity fixtures)

- [x] 5.1 Add the external packaged-replay command with separated preparation/offline phases, fresh JVM execution, captured exits/logs, three pair definitions, relocated input bytes, separate roots, and distinct allocated run numbers. Verify isolated execution fails explicitly when networking cannot be disabled.
- [x] 5.2 Add nine-artifact inventory, direct file comparison, canonical hash/manifest/ordered-record checks, and known-answer assertions to the runner. Verify all six success runs are required and an altered copied output is detected rather than normalized away.
- [x] 5.3 Capture source revision, JAR digest or resolved image ID, Java/Maven versions, exact arguments, fixture/input/configuration digests, descriptor/API versions, bindings, and policies. Verify all P6-R03 fields are present and file digests are not substituted for configuration identity.
- [x] 5.4 Document clean-checkout fixture export, build, network-disabled pair execution, comparison, and artifact collection commands. Verify commands execute as written and expected exits/assertions match the recorded observations.
- [x] 5.5 Update the matrix with packaged-run evidence, pair-equality results, and provenance capture for P6-R02 and P6-R03.

**Group acceptance:** The runner executes six isolated runs from one built JAR, all nine artifacts match within pairs, canonical hashes agree, and the commands reproduce as documented.

## Group 6: Strict-Configuration Blocker Evidence

**Design Decision:** [6. Treat strict configuration as an external correction dependency](design.md#6-treat-strict-configuration-as-an-external-correction-dependency)
**Spec Requirements:** P6-R11
**Modules:** `trading-app`
**Dependencies:** Group 5 (packaged runner) — uses the same CLI probe infrastructure.

- [x] 6.1 Inventory all actual supported root/nested configuration namespaces and add valid controls plus one-unknown-field packaged probes for each, including the two observed typo spellings. Verify the inventory covers backtesting and JadeCap configuration and any additional supported namespace.
- [x] 6.2 Add field-diagnostic, nonzero-exit, no-success-artifact, and no-replay-start assertions, corroborating startup ordering through a counting source/listener seam as needed. Verify each probe reports the actual pass/fail result and documents its no-start observation.
- [x] 6.3 Record the defect and separately approved correction dependency without editing production behavior. Verify the evidence either links the correction and passing current probes or explicitly retains FAIL/NOT VERIFIED and a NO-GO blocker. Document that corrected runtime code requires rebuilding the final evaluated executable and refreshing evidence.
- [x] 6.4 Update the matrix with namespace inventory, probe results, and blocker disposition for P6-R11.

**Group acceptance:** Every supported namespace has a valid control and a failing typo probe, the observed typo cases are recorded as FAIL/NOT VERIFIED, and the NO-GO blocker is documented with a separately approved correction reference.

## Group 7: Architecture, Native Rules, Coverage, and Memory

**Design Decision:** [7. Bind evidence, coverage, and architecture conclusions to the revision](design.md#7-bind-evidence-coverage-and-architecture-conclusions-to-the-revision)
**Spec Requirements:** P6-R07 (architecture review), P6-R08 (coverage), P6-R09 (memory baseline)
**Modules:** `trading-app`, `trading-backtesting`
**Dependencies:** Groups 2–6 (all prior evidence produced)

- [x] 7.1 Document ADR 0001–0004 findings with automated guard scope and resolved dependency/SBOM evidence. Verify JDK-only core, Spring/TA4J placement, dependency direction, UTC/New York handling, and synchronous complete snapshots against source and assertions.
- [x] 7.2 Add or identify phase-order assertions and document the actual core-port/strategy-engine arbitration path. Verify ordinary observers precede interval execution and analysis/strategy follow execution and feedback, explicitly reconciling parent §6.1 without changing order.
- [x] 7.3 Review both native-rule maps against tests and document JadeCap net-versus-gross reward/risk and rounding direction dispositions. Verify every finding/limitation identifies its affected acceptance requirement.
- [x] 7.4 Capture the P3 synthetic extension proof, `b28fa99..97b42f1` source comparison, and `97b42f1..<evaluated-revision>` follow-on comparison. Verify each affected area has approval reference, impact, and current evidence, with explicit no-relevant-change statements where applicable.
- [x] 7.5 Add a full-suite JaCoCo XML extraction command for `ExecutionSimulator`, `RiskManager`, `TradingLedger`, and `BacktestRun`. Verify covered/missed branch counts and per-class ratios match XML, missing measurements block GO, and below-90% values require explicit maintainer exception references naming untested behaviors.
- [x] 7.6 Address meaningful causal/negative-path coverage gaps with focused tests where possible. Verify those tests pass and document remaining measured exception requests without granting approval on the maintainer's behalf.
- [x] 7.7 Add the packaged P4 peak-RSS measurement command and retention notes. Verify the measured process is the replay JVM and the record includes fixture rows/bytes, runtime, command, and CSV/journal/report memory limitations with no scalability threshold.
- [x] 7.8 Update the matrix with architecture findings, per-class branch counts, coverage dispositions, and memory baseline for P6-R07–R09.

**Group acceptance:** ADR findings are documented with automated guard scope, branch counts for all four critical classes are extracted and dispositioned, the P3→P5→evaluated-revision source trail is recorded, and peak RSS is measured with fixture/runtime metadata.

## Group 8: Integrated Evaluation and Exit Decision

**Design Decision:** [8. Separate evaluation completion from a successful exit](design.md#8-separate-evaluation-completion-from-a-successful-exit)
**Spec Requirements:** P6-R10 (exit decision)
**Modules:** All
**Dependencies:** Groups 1–7 (all evidence must be produced before exit rules are applied)

- [x] 8.1 On the final identified source revision, apply Google Java Format and run Java 25 `./mvnw -B verify`. Retain complete output and full-suite aggregate JaCoCo XML immediately, verify the 80% line gate and per-class branch dispositions, and report any failure without bypassing it.
- [x] 8.2 Using the freshly built executable from that revision, run the documented network-disabled smoke test, all three packaged pairs, strict-configuration probes, sensitivity checks, and RSS measurement. Verify the final matrix references this executable and refreshed results.
- [x] 8.3 Publish the full evidence bundle keyed by source revision and executable digest and finalize the compact evidence record. Verify retrieval location/checksum and clean-checkout reproduction instructions cover every matrix row and generated report.
- [x] 8.4 Apply the P6-R10 exit rules to recommend GO or NO-GO, label synthetic architectural proof only, and identify remaining limits/blockers. Verify every mandatory gap forces NO-GO and coverage exceptions have explicit maintainer references.
- [x] 8.5 Present the evidence for a separate maintainer exit decision and record its actual disposition or pending state, keeping next-scope authorization separate. Verify no evaluation outcome is represented as permission for empirical research or broker/paper/live trading.
- [x] 8.6 Validate the change with `openspec validate p6-evaluation-reproducibility-architecture-review --strict`, check whitespace, and update milestone evidence links. Verify planning/implementation status reflects actual completed work and any unresolved blockers.

**Group acceptance:** The evidence bundle is published and retrievable, the matrix is complete with PASS/FAIL/NOT VERIFIED for every row, the GO/NO-GO recommendation is supported by the evidence, and the maintainer's separate exit decision is recorded.

---

## Execution Order

Run groups in this order to respect dependencies:

```
Group 1 ─┬─→ Group 2 ─┬─→ Group 3 ─┬─→ Group 5 ─┬─→ Group 7 ─┐
         │            │            │            │            │
         └─→ Group 4 ─┘            └─→ Group 6 ─┘            └──→ Group 8
```

- **Groups 1, 2, 4** can start immediately (Group 4 needs Group 1's fixture export).
- **Group 3** follows Group 2.
- **Group 5** (packaged runs) needs Groups 1, 3, and 4.
- **Group 6** (strict-config probes) uses the same runner as Group 5.
- **Group 7** needs all prior evidence.
- **Group 8** is the final gate and requires a clean identified revision.

## Workflow follow-up

- Obtain the maintainer's explicit exit decision; do not manufacture approval to close a task.
- Sync and archive only when requested after the project's review requirements are satisfied.

## Group 9: External Assessment Follow-up

- [x] 9.1 Update the standalone P6 EARS specification status/approval record, P6-R03 environment provenance, P6-R05 wording, P6-R02 parent artifact-list note, and P6-R08 parent-gate escalation note.
- [x] 9.2 Update the OpenSpec change spec/design/evidence for the same recommendations and sync `openspec/specs/poc-evaluation/spec.md`.
- [x] 9.3 Pin and record the child-JVM environment in the packaged replay, configuration-probe, and RSS scripts; add focused tests and update the evaluation guide.
- [x] 9.4 Rerun clean verification, packaged pairs, configuration probes, sensitivity checks, coverage extraction, and RSS measurement; refresh evidence, bundle, and milestone status; validate strict specs and whitespace.
