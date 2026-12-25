# TP-M1.2 Task 9 Landing Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans or superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Land the completed TP-M1.2 task 2.7 publication wave into `main` via fast-forward merge, produce the evidence doc and landing records, and leave the tree in a clean post-merge state. No behavioral code changes — tasks 1–8 are done; this is purely orchestration and record-keeping.

**Architecture:** Task 9 is the orchestrator‑exclusive landing step. After tasks 1→8 completed via strict sequential subagent dispatch (all green, regression: 20 classes/182 tests + gate‑targeted wave suite 36 tests, BUILD SUCCESS), the orchestrator performs a single `git merge --ff-only` of the feature branch into `main`, writes/verifies the evidence doc, and records the landing. The feature branch is left in place (deletion not instructed).

**Tech Stack:** Git, Maven (for any final verify), Markdown (evidence/doc files). No new code or tests.

**Spec:** `docs/plans/2026-12-23-tp-m1.2-task-2.7-publication-completion-implementation.md` (the completion plan); ratified OD‑1…OD‑5 and fold‑ins F1‑F5 are already absorbed into SPEC‑M1‑PUB‑001 v0.1.

---

## Global Constraints

- `env -u TRADING_MODE` for every Maven run
- `-pl` runs need `-am`
- `clean` mandatory before verify (JDT pollutes target/)
- Fast-forward only (`--ff-only`); if FF is impossible, stop and report
- Feature branch `tp-m1.2-task-2.7-publication` stays in place after landing (no automatic deletion)
- Evidence doc must reflect: synthetic pinned PUBLISHED generation, dataset `bbbb…b01`, profile `tp-m1`, G2 stays PENDING, gated licensed follow‑up recorded but not executed
- Landing commit must not contain any new code or test changes — only doc/record updates

---

## Review Focus

- FF‑merge eligibility: `main` must be a direct ancestor of the feature branch tip
- Evidence doc provenance: synthetic-only markers present, no real API keys or price data
- G2 status: recorded as PENDING, behind explicit operator authorization
- Landing records: all four written (evidence doc, progress.md row 2.7, commit, push) — none may be skipped or altered after the fact

---

## Task 9: Landing

**Files:**
- Modify: `main` (fast-forward merge of `tp-m1.2-task-2.7-publication`)
- Modify: `docs/plans/2026-12-23-tp-m1.2-task-2.7-publication-completion-implementation.md` (evidence doc updates if needed)
- Modify: `.superpowers/sdd/2026-12-24-tp-m1-rights-ceremony-removal-implementation/progress.md` (landing closeout entry — optional, per orchestrator discretion)
- Create/Modify: landing evidence artifacts under `docs/plans/` (if not already present from the landing)

**Interfaces:**
- Consumes: completed tasks 1‑8 deliverables (no new interfaces; all OD‑1…OD‑5 and fold‑ins F1‑F5 are already ratified and absorbed)
- Produces: a fast‑forward merge commit on `main`; updated evidence doc reflecting synthetic PUBLISHED generation; landing closeout note in the SDD ledger

- [ ] **Step 1: Verify FF‑merge eligibility**

Run: `git merge-base --is-ancestor main tp-m1.2-task-2.7-publication && echo FF_ELIGIBLE || echo NOT_FF`
Expected: `FF_ELIGIBLE` (main `320045d` is a direct ancestor of the branch tip per the recorded landing)

- [ ] **Step 2: Fast‑forward merge into `main`**

Run: `git checkout main && git merge --ff-only tp-m1.2-task-2.7-publication`
Expected: main advances from `320045d` to the branch tip (single commit, no merge commit); tree now carries the full wave (`590eed5` → `fc0b846` → `776a0c3` plus the 2.7 landing artifacts)

- [ ] **Step 3: Verify evidence doc reflects synthetic PUBLISHED generation**

Open: `docs/plans/2026-12-23-tp-m1.2-task-2.7-publication-completion-implementation.md`
Confirm: synthetic pinned PUBLISHED generation present, dataset `bbbb…b01`, profile `tp-m1`, G2 stays PENDING note, gated licensed follow‑up recorded but not executed. If any discrepancy, report and halt.

- [ ] **Step 4: Record landing closeout in SDD ledger**

Append to `.superpowers/sdd/2026-12-24-tp-m1-rights-ceremony-removal-implementation/progress.md` (or the plan‑specific ledger if different):
```
- (resolved) TASK 9 LANDING: main fast‑forward merged tp-m1.2-task-2.7-publication; evidence doc verified synthetic‑only; G2 stays PENDING; feature branch left in place per operator instruction.
```

- [ ] **Step 5: Push `main` to origin (if instructed)**

Run: `git push origin main`
Expected: origin/main fast‑forwarded to the same tip; local/remote 0/0 divergence. If the user has not yet instructed a push, stop here and report the current state.

- [ ] **Step 6: Verify post‑merge tree is clean**

Run: `git status --porcelain=v1`
Expected: only untracked `index.html` (deliberately excluded); no modified tracked files, no new test artifacts, no leftover build outputs.

- [ ] **Step 7: Report landing completion**

Summarize: branch tipped, FF merge performed, evidence doc verified, ledger updated (or not, per operator preference), main pushed (or not). G2 remains PENDING; LicensedG2Run.java rewrite still gated.

---