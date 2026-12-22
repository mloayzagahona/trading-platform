# TP-M1 Plan Conformance Remediation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the five review gaps between the current `feature/tp-m1-plan` branch and the approved TP-M1 plan before starting TP-M1.2 certification.

**Architecture:** This is a small corrective pass: tighten one validation rule, align the approved contract identity and living records, then refresh the verification evidence against the final commit. It does not implement TP-M1.2, task 3.5, task 4.4, TP-M1.5, or TP-M1.6.

**Tech Stack:** Java 25, Spring Boot, Maven Wrapper, JUnit 5, Testcontainers, Markdown evidence records, Python verification scripts.

**Plan and specifications:**
- [TP-M1 Historical Backtesting Execution Plan](2026-12-21-tp-m1-historical-backtesting-plan.md)
- [Production Acquisition Composition Specification](../../specifications/Platform/TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md)
- [G1 Readiness Evidence](2026-12-21-tp-m1-g1-readiness-evidence.md)
- [Command and Verification Evidence](2026-12-21-tp-m1-command-evidence.md)
- [Task 1.7 Implementation Plan](../superpowers/plans/2026-12-21-tp-m1-production-acquisition-composition.md)
- [Coding Guidelines](../code-guidelines.md)

## Global Constraints

- Keep the milestone local and `BACKTEST` only. Automated checks use synthetic fixtures and local stubs; no live provider calls, licensed data, real credentials, broker, paper, or live-order paths.
- Keep the branch local on `feature/tp-m1-plan`; do not merge or push as part of this plan.
- Do not mark TP-M1.2, task 3.5, task 4.4, TP-M1.5, or TP-M1.6 complete. This plan fixes the existing packages and their records only.
- Follow the coding guidelines. Make surgical changes, use imported class names in Java code, keep classes focused, and preserve existing acquisition, replay, and publication contracts.
- Run `./mvnw spotless:apply` before full verification. Use targeted tests during development and reserve `./mvnw -B -T 1C clean verify` for the final checkpoint.
- Because `BacktestingProperties` affects CLI replay/backtesting startup, run the network-disabled offline smoke before final closure.
- Every evidence claim must identify the exact commit and command output it describes. Never write a future commit hash into an evidence file.
- Never record credentials, credential-bearing URLs, raw provider payloads, or secret values in repository files.

## Review Focus

1. Fractional-second `evaluation-start` values such as `2026-03-09T14:00:00.500Z` must be rejected, not accepted as minute-aligned.
2. The canonical MNQZ6 contract identity must agree between code, G1 metadata policy, the task 1.7 specification, and downstream manifest documentation.
3. Gate wording must not claim live pagination verification when only adjacent live slices and stub-tested continuation were recorded.
4. The verified code revision and test totals in evidence must match the commit being closed; the original task 1.7 plan checkboxes must not contradict completed work.
5. Progress and plan statuses must agree: task 2.5 has synthetic D4 parity but still awaits licensed aggregate attestation and the G2 checkpoint.

## File Structure

- Modify `trading-app/src/main/java/com/melg/trading/app/BacktestingProperties.java`: reject evaluation-start values with a fractional-second component.
- Modify `trading-app/src/test/java/com/melg/trading/app/BacktestingPropertiesTest.java`: pin the fractional-second rejection with a failing-first test.
- Modify `docs/plans/2026-12-21-tp-m1-g1-readiness-evidence.md`: record the dated D3 contract identity.
- Modify `specifications/Platform/TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md`: remove resolved open-item claims and align the implementation-acceptance references.
- Modify `docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md`: narrow the G0 gate wording to the recorded evidence.
- Modify `progress.md`: align task 2.5 status with the plan and the licensed-attestation dependency.
- Modify `docs/superpowers/plans/2026-12-21-tp-m1-production-acquisition-composition.md`: check completed task 1.7 steps after final verification.
- Modify `docs/plans/2026-12-21-tp-m1-command-evidence.md`, `docs/plans/evidence/tp-m1-2026-12-21/verify-summary.txt`, `docs/plans/evidence/tp-m1-2026-12-21/offline-smoke.txt`, and `docs/plans/evidence/tp-m1-2026-12-21/manifest.sha256`: refresh verification evidence for the final revision.

---

## Task 1: Reject fractional-second evaluation starts

**Files:**
- Modify: `trading-app/src/main/java/com/melg/trading/app/BacktestingProperties.java`
- Test: `trading-app/src/test/java/com/melg/trading/app/BacktestingPropertiesTest.java`

**Interfaces:**
- `BacktestingProperties.toConfiguration()` returns `BacktestConfiguration` whose `evaluationStart()` is an `Instant` or `null`.
- `requireEvaluationStart(String value)` accepts an offset-bearing ISO-8601 instant only when `Instant.getNano() == 0` and `Instant.getEpochSecond() % 60 == 0`; otherwise it throws `MarketDataInputException.forProperty("trading.backtesting.evaluation-start", ...)`.
- Preserve the existing valid examples `2026-03-09T14:00:00Z` and `2026-11-01T00:00:00-04:00`.

**Steps:**

- [x] **Add the failing regression test.** In `BacktestingPropertiesTest`, add `fractionalSecondEvaluationStartIsRejected` after `nonMinuteAlignedEvaluationStartIsRejected`. Assert that `evaluationStart("2026-03-09T14:00:00.500Z")` throws `MarketDataInputException` and that the message contains `minute-aligned`.
- [x] **Run red.**

Run: `./mvnw -B -pl trading-app -am -Dtest=BacktestingPropertiesTest -Dsurefire.failIfNoSpecifiedTests=false test`

Expected: FAIL because `.500Z` currently passes the epoch-second-only check.

- [x] **Implement the validation change.** In `BacktestingProperties.requireEvaluationStart`, import `java.time.Instant` and `java.time.OffsetDateTime`, replace the fully qualified uses, and change the alignment guard to:

```java
if (instant.getNano() != 0 || instant.getEpochSecond() % 60 != 0) {
  throw MarketDataInputException.forProperty(
      PREFIX + ".evaluation-start", "must be minute-aligned UTC: " + value);
}
```

- [x] **Run green.**

Run: `./mvnw -B -pl trading-app -am -Dtest=BacktestingPropertiesTest -Dsurefire.failIfNoSpecifiedTests=false test`

Expected: `BUILD SUCCESS`; `fractionalSecondEvaluationStartIsRejected` passes, along with the existing offsetless and 30-second rejection tests.

- [x] **Commit.**

```bash
git add trading-app/src/main/java/com/melg/trading/app/BacktestingProperties.java trading-app/src/test/java/com/melg/trading/app/BacktestingPropertiesTest.java
git commit -m "fix(tp-m1): reject fractional evaluation-start seconds"
```

## Task 2: Reconcile contract identity, gate wording, and tracker status

**Files:**
- Modify: `docs/plans/2026-12-21-tp-m1-g1-readiness-evidence.md`
- Modify: `specifications/Platform/TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md`
- Modify: `docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md`
- Modify: `progress.md`

**Interfaces:**
- Canonical MNQZ6 contract ID: `MNQ|XCME|MNQZ6|2026-12-18` (root, venue, ticker, settlement date), matching D3 `BR-MDC-002` and `MassiveContractCodec.resolveResults`. The ticker `MNQZ6` remains the vendor alias.
- Existing provider tests remain the code proof: `MassiveHistoricalProviderTest` asserts `MNQ|XCME|MNQZ6|2026-12-18` in both contract-resolution cases.
- G0 evidence wording must agree with `docs/plans/2026-12-21-tp-m1-preflight-evidence.md:101`: local REST contract, aggregate, and adjacent-slice probes passed; live `next_url` continuation was not followed and is stub-tested only.

**Steps:**

- [x] **Update G1 metadata policy.** In `2026-12-21-tp-m1-g1-readiness-evidence.md`, replace the undated stable contract ID with `MNQ|XCME|MNQZ6|2026-12-18` and state that it is the D3 dated outright identity. Do not change the approval date or claim external vendor correspondence.
- [x] **Remove resolved open items and stale implementation claims from the task 1.7 specification.** In the production-acquisition composition specification:
  - Replace the contract-ID discrepancy bullet in §0 with the resolved dated identity or remove the discrepancy claim.
  - Remove `TimescaleM1Stager.requireAccess` using `Instant.now()` and path-bearing exception propagation from the open-decisions row; the current code uses the injected clock and converts the composition-visible I/O/input failures to sanitized outcomes.
  - Keep the genuinely open items: U1/G1 vendor-correspondence caveat, no fixed runtime account/dataset/dates/deadline/attempt limit, persistent purge/evidence storage out of scope, CSV replay digest pinning in task 2.1, database revocation using the database wall clock, and the `MassiveContractCodec.MULTIPLIERS` fallback.
  - In the quality gate `Implementation acceptance` row, cite the task 1.7 implementation plus its review follow-ups and actual tests (`TpM1AcquisitionCompositionTest`, `TpM1AcquisitionHostTimescaleM1StagerIntegrationTest`, `TimescaleM1StagerAccessTest`, `TimescaleM1StagerIntegrationTest`), not `TpM1ProfileRegistryTest` as host-wiring evidence.
- [x] **Narrow the G0 gate wording.** In `2026-12-21-tp-m1-historical-backtesting-plan.md` §3.1, change the G0 row to state `PASS` for connector, local REST contract/aggregate, and adjacent-slice continuity, with live `next_url` not followed and continuation stub-tested. Do not claim live pagination verification.
- [x] **Align task 2.5 status.** In `progress.md`, change `2.5 Seven aggregates SQL/Java parity` from `implemented` to `progress` and keep the note `D4 synthetic parity tests exist; licensed aggregate attestation pending`. This matches the unchecked plan task and the G2 dependency.
- [x] **Verify the records.**

Run:

```text
rg -n 'MNQ\|XCME\|MNQZ6' docs/plans/2026-12-21-tp-m1-g1-readiness-evidence.md specifications/Platform/TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md
```

Expected: every retained contract-ID line uses `MNQ|XCME|MNQZ6|2026-12-18` or explicitly says the ticker is an alias.

Run:

```text
rg -n 'Instant\.now\(\)|can propagate path-bearing|contract-ID discrepancy|2\.5 Seven aggregates.*implemented' specifications/Platform/TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md progress.md
```

Expected: no matches for the stale claims.

Run the existing provider tests as a sanity check:

```text
./mvnw -B -pl trading-app -am -Dtest=MassiveHistoricalProviderTest,MassiveAcquisitionStubTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: `BUILD SUCCESS`, with zero failures or errors.

- [x] **Commit.**

```bash
git add docs/plans/2026-12-21-tp-m1-g1-readiness-evidence.md specifications/Platform/TradingPlatform-M1-Production-Acquisition-Composition-UML-EARS-Specification-v0.1.md docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md progress.md
git commit -m "docs(tp-m1): align contract identity and plan records"
```

## Task 3: Refresh final verification evidence and close the task 1.7 plan

**Files:**
- Modify: `docs/plans/2026-12-21-tp-m1-command-evidence.md`
- Modify: `docs/plans/evidence/tp-m1-2026-12-21/verify-summary.txt`
- Modify: `docs/plans/evidence/tp-m1-2026-12-21/offline-smoke.txt`
- Modify: `docs/plans/evidence/tp-m1-2026-12-21/manifest.sha256`
- Modify: `docs/superpowers/plans/2026-12-21-tp-m1-production-acquisition-composition.md` (check completed steps only)
- Modify: `progress.md` (link the refreshed evidence if needed)

**Interfaces:**
- Evidence revision is the code/docs commit already in history before the evidence commit. Do not refer to the evidence commit's own future hash.
- `verify-summary.txt` must record module test totals, zero failures/errors/skipped, command, exit code, raw log SHA-256, and raw log byte size from the new run.
- `docs/plans/evidence/tp-m1-2026-12-21/manifest.sha256` must hash the final contents of every changed evidence artifact.

**Steps:**

- [x] **Format and run the final full verification.**

```bash
./mvnw -B spotless:apply
./mvnw -B -T 1C clean verify > /tmp/opencode/tp-m1-final-verify.log 2>&1
```

Expected: exit code `0`, `BUILD SUCCESS`, zero failures, errors, or skipped tests, Spotless clean, Error Prone clean, architecture checks green, and the aggregate JaCoCo gate green.

- [x] **Run the network-disabled offline smoke.**

```bash
unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test > /tmp/opencode/tp-m1-final-smoke.log 2>&1
```

Expected: exit code `0`, `SyntheticReplayTest` passes, and no database or provider connection is opened.

- [x] **Update command evidence and summary artifacts.** Record the actual code revision from `git rev-parse --short HEAD` before this evidence commit, the exact commands above, module test totals, exit codes, and sanitized results in `2026-12-21-tp-m1-command-evidence.md` and `verify-summary.txt`. Replace the offline smoke artifact with the final run result. Keep credentials and raw logs outside the repository.
- [x] **Update the evidence manifest and secret audit.** Recompute SHA-256 for every changed artifact under `docs/plans/evidence/tp-m1-2026-12-21/`, update `manifest.sha256`, and repeat the sanitization scan against any owner-only env files used. Confirm `secret_values_present_in_output=false`.
- [x] **Close the original task 1.7 implementation plan.** Mark its completed steps `[x]` only after the final verify and smoke pass, and leave the historical-plan note pointing to `progress.md` so the checkboxes no longer read as pending work. Update the plan's verification text if it still describes example test counts.
- [x] **Run final checks.**

```bash
git diff --check
git status --short
```

Expected: no whitespace errors and only this task's intended files remain to commit.

- [x] **Commit.**

```bash
git add docs/plans/2026-12-21-tp-m1-command-evidence.md docs/plans/evidence/tp-m1-2026-12-21/verify-summary.txt docs/plans/evidence/tp-m1-2026-12-21/offline-smoke.txt docs/plans/evidence/tp-m1-2026-12-21/manifest.sha256 docs/superpowers/plans/2026-12-21-tp-m1-production-acquisition-composition.md progress.md
git commit -m "docs(tp-m1): refresh verification evidence for plan closure"
```

## Final Acceptance Checklist

- [x] Fractional-second `evaluation-start` is rejected by a regression test.
- [x] The dated contract ID `MNQ|XCME|MNQZ6|2026-12-18` is consistent between code tests, G1 evidence, task 1.7 specification, and downstream plan wording.
- [x] G0 wording accurately states the live-pagination caveat.
- [x] Task 2.5 is `progress` in `progress.md` and remains `[ ]` in the execution plan until licensed attestation and G2.
- [x] The task 1.7 plan has no unchecked completed steps.
- [x] Full `./mvnw -B -T 1C clean verify` and network-disabled `SyntheticReplayTest` exit `0`.
- [x] Command evidence, summary files, and manifest hashes match the final committed revision and show no secret values.
- [x] TP-M1.2, task 3.5, task 4.4, TP-M1.5, and TP-M1.6 remain pending; no licensed data run is claimed.
