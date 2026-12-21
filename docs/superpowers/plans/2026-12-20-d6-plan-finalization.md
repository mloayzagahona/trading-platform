# D6 Plan Finalization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bring the December 18 D6 governance and cold-acceptance draft plan to a reviewed, implementation-ready state by reconciling it against the maintainer-approved use-case baseline and the merged D5 codebase. Docs-only: no production or test code changes.

**Architecture:** One task with nine checkable steps: preflight fact verification against the working tree, then in-place edits to the draft (stale D5 link, extension-point claims, the omitted V007 verifier step, the host-composition contract, the UC-to-test mapping, licensed-gate separation, baseline approval plus status), then the `progress.md` tracker update, then a docs-only diff review and commit. The draft is finalized in place — no superseded banner — and remains the D6 implementation plan. D6.1–D6.3 stay at task level.

**Tech Stack:** Markdown, git, grep/diff verification. The Java 25 repository is consulted for fact checks only; no Java edits.

**Spec:** [Design and use cases](../specs/2026-12-18-timescaledb-market-data-poc-design.md) §UML use-case model — UC-08.2 (suspend access), UC-08.3 (purge on termination), UC-08.4 (approve real-data readiness), UC-09 (verify cold acceptance). **Baseline approval:** the maintainer approved these four use cases as D6's working spec baseline on 2026-12-20. The design document itself remains "Draft for approval" for the broader M0–M8 scope; that approval is out of scope here.

## Global Constraints

- Finalize the December 18 draft **in place**; no superseded banner; the draft remains the D6 plan.
- Docs-only: no changes under any `src/` tree; no OpenSpec action (the v0.2 follow-on uses no OpenSpec workflow).
- D6.1–D6.3 remain task-level; do not expand implementation tasks into step-level detail.
- Record findings as constraints and review-focus notes only; make no design decisions beyond what spec and code facts force (for example, revocation hook placement stays a D6.1 design decision).
- Preserve the `BACKTEST`-only POC posture: the licensed cold benchmark stays a separate, unverified evidence gate.
- The `SnapshotRepository` and `SnapshotHandle` contracts must not change.
- Commits land directly on `main` with Conventional Commits messages.
- The execution method is TBD at the maintainer handoff; this plan selects no executor.

## Review Focus

- Finalization silently decides a design question, such as writing a chosen revocation hook placement into the draft as if settled. Pinned by step 3: findings appear as notes and constraints, never as decisions.
- Finalization overwrites maintainer intent: review-focus items or task bodies get dropped during reconciliation. Pinned by step 9's diff review: only the named edit regions change.
- A stale reference survives: a link, class name, or migration number that no longer matches the tree. Pinned by each step's grep or diff check.
- BACKTEST-only posture drifts, such as wording that implies a licensed run is in scope. Pinned by step 7's check.
- The tracker and the draft status disagree after the update. Pinned by step 8's checks.

---

### Task 1: Reconcile and finalize the D6 governance plan

**Files:**
- Modify: `docs/superpowers/plans/2026-12-18-timescaledb-d6-governance-acceptance.md`
- Modify: `progress.md` (D6 row only)
- Test: none — docs-only; verification is grep/diff based

**Interfaces:**
- Consumes: the approved UC baseline (Spec header above); facts verified at `main` @ `501ce53` and re-verified in step 1.
- Produces: the finalized D6 plan (status "Reviewed 2026-12-20 — ready for implementation") and an updated `progress.md` D6 row.

- [ ] **Step 1: Preflight — re-verify the baseline facts against the working tree**

Execute on `main` — step 9 commits directly there (Global Constraints). If the current checkout is a working branch at the same revision as `main` (as of 2026-12-20, `feature/d6` points at `main`), run `git switch main` first; the check below expects `main`.

Run from the repository root and require each result:

```sh
git branch --show-current    # expect: main
git status --porcelain       # expect: empty output
ls trading-app/src/main/resources/db/marketdata/V00*.sql
# expect: V001..V006 only; no V007
grep -n 'DatabaseReadinessMigrationVerifier' trading-app/src/main/java/com/melg/trading/app/DatabaseReadinessMigrationVerifier.java | head -1
# expect: the verifier exists and pins completed migrations 001-006
grep -rln 'class Revocation\|class Purge\|class ColdBenchmark\|class RealDataReadiness' trading-*/src/ || echo ABSENT
# expect: ABSENT
grep -n 'class EntitlementGate' trading-market-data/src/main/java/com/melg/trading/marketdata/governance/EntitlementGate.java
# expect: the gate exists
# --- facts step 3 cites: open-time gating only, and the post-split CSV seams ---
grep -n 'requireProfile\|requireDataset' trading-app/src/main/java/com/melg/trading/app/marketdata/SnapshotAccess.java
# expect: both open-time gating methods exist
grep -n 'void require' trading-core/src/main/java/com/melg/trading/core/marketdata/DataAccessGate.java
# expect: the entitlement gate interface exists
grep -n 'AccessGate\|EntitlementGate\|Revocation\|Entitlement' trading-app/src/main/java/com/melg/trading/app/marketdata/TimescaleSnapshotHandle.java || echo NO_GATE
# expect: NO_GATE — find() checks range/contract only; no per-read entitlement check
ls trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CsvRepositoryAuthorization.java trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CsvGenerationVerifier.java
# expect: both post-split seams exist
```

If any fact has drifted, stop and re-derive the affected step before editing; do not edit on stale facts.

- [ ] **Step 2: Fix the stale D5 dependency link**

In the draft's **Global Constraints**, replace `[D5](2026-12-18-timescaledb-d5-pinned-replay.md)` with the December 20 lineage: the [D5 UML + EARS specification](../specs/2026-12-20-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md) and the [D5 plan](2026-12-20-timescaledb-market-data-d5-pinned-replay.md), noting that D5 is merged to `main` (D5 lineage `10ea850`–`5ac3dbf`, tracker closeout `182960e`). Keep the D1 link unchanged; it is still valid.

Check: `grep -c '2026-12-18-timescaledb-d5-pinned-replay.md' <draft>` is `0`; `grep -c '2026-12-20-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md' <draft>` is `1`.

- [ ] **Step 3: Correct D6.1 extension-point claims and record the hook findings**

In D6.1's **Files** and **Interface**, name the post-split seams: authorization lives in `CsvRepositoryAuthorization` and verification in `CsvGenerationVerifier` (extracted from `CanonicalCsvSnapshotRepository` by the D5 review repairs); revocation gates must consult those seams rather than the repository body. Add two review-focus notes — notes, not decisions:

1. No per-read entitlement check exists today: gating is open-time only (`SnapshotAccess.requireProfile` / `requireDataset` → `DataAccessGate.require`), and `TimescaleSnapshotHandle.find` checks range and contract only. UC-08.2's "deny new affected reads immediately" therefore requires D6.1 to add hooks at the open gate, handle reads, and replay delivery; placement is a D6.1 design decision.
2. `EntitlementGate` passes `SYNTHETIC` origins unconditionally; revocation and purge must not break the synthetic `BACKTEST` path.

Check: `grep -c 'CsvRepositoryAuthorization' <draft>` is ≥ 1; `grep -c 'SYNTHETIC' <draft>` is ≥ 1.

- [ ] **Step 4: Add the omitted V007 migration-verifier step**

In D6.1's **Files**, add `trading-app/src/main/java/com/melg/trading/app/DatabaseReadinessMigrationVerifier.java` to the modify list: it hardcodes the completed SQL migrations 001–006 and must be extended when `V007__revocable_access.sql` lands.

Check: `grep -c 'DatabaseReadinessMigrationVerifier' <draft>` is ≥ 1.

- [ ] **Step 5: Add the D5→D6 host-composition contract section**

Insert a short section before D6.1 stating that the D5→D6 host-composition contract — the `ResearchReplayRunner` constructor's `Map<Store, Supplier<SnapshotRepository>>` stores and `BiFunction<Store, DatasetId, PlannedRange> trustedCoverage`, the `Inputs` authorization callbacks supplied to `CanonicalCsvSnapshotRepository` through those store suppliers, and the single-writer-per-profile assumption — is currently specified only by test fixtures. D6.1's revocation gates must compose against a real host composition; this section pins the contract D6 inherits.

Check: `grep -c 'ResearchReplayRunner' <draft>` is ≥ 1.

- [ ] **Step 6: Map the UC acceptance points to named tests**

Add a mapping note tying each approved use case to the draft's named tests:

- UC-08.2 → `suspensionStopsBufferedReplayAndNewReads`, `suspensionTerminatesAffectedDatabaseSession`, `sharedRoleIsDisabledWhenAffectedReadersCannotBeIsolated` (D6.1)
- UC-08.3 → `terminationRemovesAffectedLogicalCopies`, `sharedArtifactsAreEvaluatedForRemainingAuthorizedReferences`, `recoverableWalOrBackupBlocksRealData`, `repeatedPurgeDoesNotReviveAccess` (D6.2)
- UC-08.4 → the `RealDataReadiness.require` denial paths plus the restore-denial drill (D6.2); **flag:** written rights and retention approval is external evidence, not a synthetic test
- UC-09 → `completeRunAt540SecondsPasses`, `exactly600SecondsFailsAndReportsCheckpoint`, `missingFrameOrRateViolationFailsBeforeAcceptance`, `syntheticResultCannotSatisfyLicensedGate` (D6.3)

Check: every UC id (08.2, 08.3, 08.4, 09) appears in the mapping; any acceptance point without a test is listed as a flagged gap, never silently dropped.

- [ ] **Step 7: Keep the licensed-benchmark gate explicitly separate**

Confirm D6.3 retains "Keep the licensed benchmark marked unverified until separately authorized and measured; never substitute stub results", and add one explicit sentence: the licensed run and the measured `<600 s` result are separate evidence gates outside the `BACKTEST`-only POC scope.

Check: the D6.3 region (the draft's last section) contains the separation sentence and at least one `BACKTEST` mention: `sed -n '/### D6.3/,$p' <draft> | grep -c 'BACKTEST'` is ≥ 1.

- [ ] **Step 8: Record the baseline approval, update the status, and update the tracker**

1. In the draft's **Spec** line, record: UC-08.2–08.4 and UC-09 approved as D6's working spec baseline by the maintainer on 2026-12-20; the design document remains "Draft for approval" for the broader scope, which is out of scope.
2. Replace the draft's **Status** line ("Draft for review...") with: "Reviewed 2026-12-20 — ready for implementation; reconciled against the merged D5 codebase (`501ce53`). Execution method TBD at maintainer handoff."
3. In `progress.md`, change the D6 row's `[Draft for review](docs/superpowers/plans/2026-12-18-timescaledb-d6-governance-acceptance.md)` to `[Ready for implementation](docs/superpowers/plans/2026-12-18-timescaledb-d6-governance-acceptance.md)`; change nothing else in the row.
4. In the same file's **Current status** paragraph, replace the trailing clause "D6 remains a draft implementation plan for review" with "D6's implementation plan is reviewed and ready for implementation" so the paragraph cannot contradict the updated row.

Check: `grep -c 'Reviewed 2026-12-20' <draft>` is `1`; `grep -c 'Ready for implementation' progress.md` is `1`; `grep -c 'D6 remains a draft' progress.md` is `0`.

- [ ] **Step 9: Review the docs-only diff and commit**

```sh
git diff --stat
# expect: exactly docs/superpowers/plans/2026-12-18-timescaledb-d6-governance-acceptance.md
#         and progress.md; no src/ paths
git add docs/superpowers/plans/2026-12-18-timescaledb-d6-governance-acceptance.md progress.md
git commit -m "docs: finalize D6 governance plan for implementation"
```

Expected: the commit succeeds on `main`; the working tree is clean afterwards. No Java gate is required — the diff is docs-only.