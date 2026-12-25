# G2 Execution Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans or superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Execute the operator-authorized licensed run to flip G2 from PENDING to the next state, producing sanitized evidence under `data/licensed/runs/`. This plan governs the single end-to-end G2 run (`tp_m1_g2_run.py` + `LicensedG2Run.java`) from env preparation through exit-code contract conformance, with the open maintainer ruling on whether `POC_UNLICENSED` satisfies the "licensed run" wording documented explicitly.

**Architecture:** The G2 run is a one-shot, fail-closed gate driver (stdlib-only) that reads the rights manifest, validates OD ratification stamps, checks warmup readiness, runs the harness once, and writes sanitized evidence. The Java harness (`LicensedG2Run.java`) makes one `TpM1AcquisitionHost.collect` call with env-only credentials; exit codes map 0→PUBLISHED, 2→validation, 3→exception, 4→non-PUBLISHED. Success flips G2; failure leaves G2 PENDING with evidence for the maintainer ruling.

**Tech Stack:** Java 25, Maven wrapper (`mvnw`), Python/stdlib driver (`tp_m1_g2_run.py`), local TimescaleDB, `trading.tp-m1.rights-manifest` YAML, Massive API key (env `MASSIVE_API_KEY`, per-session, never stored, env-file only), Databento API key (verified GLBX.MDP3 entitlement 2026-12-20, per-session, never stored, env-file only), `data/licensed/runs/` (gitignored output dir). `env -u TRADING_MODE` required for every Maven invocation.

**Spec:** SPEC-M1-LCG-001 Part 2 (gated licensed follow-up); SPEC-M1-GAP-001 (OD-1..OD-5 ratified); the rights-ceremony removal wave completion (`776a0c3`); `docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-implementation.md` (ledger). The plan argues from the spec: G2 flip is Part 2 of the licensed follow-up, behind explicit operator authorization.

**Open Maintainer Ruling:** Whether `POC_UNLICENSED` (the path forced by STRICT gap-fill rejection of gap-fill, skipping in-process entitlement/revocation/readiness assertions) satisfies the "licensed run" wording for G2 is **not decided** — the maintainer must rule on this before G2 can flip. This plan documents the ruling-required state and the execution protocol the operator will evaluate against.

---

## Global Constraints

- `env -u TRADING_MODE` for every Maven run
- `-pl` runs need `-am`
- `clean` mandatory before verify (JDT pollutes target/)
- G2 flip requires explicit operator authorization (not automatic)
- `MASSIVE_API_KEY` and `DATABENTO_API_KEY` env vars must be set (per-session, never stored, env-file only — outside repo); values never in argv/stdout/commits
- Exit-code contract: 0=PUBLISHED (G2 flip), 2=validation failure, 3=exception, 4=non-PUBLISHED (G2 stays PENDING)
- One attempt only — the harness runs once and writes sanitized evidence; no retry loop
- Evidence written under gitignored `data/licensed/runs/`; no persisted price data or API key values
- Local TimescaleDB must be ready (no `TRADING_MODE=paper` stray env var; run with `env -u TRADING_MODE`)
- Wired `trading.tp-m1.rights-manifest` per run (operator-supplied per acquisition request — OD-4 shape)

---

## Review Focus

- **MASSIVE_API_KEY and DATABENTO_API_KEY exposure:** never in argv, never in logs, only in env-file outside repo — any leak aborts the run
- **OD ratification stamps:** all five (OD-1..OD-5) must be present and synthetically verified; missing any → exit 2 (validation failure)
- **Warmup readiness:** exact READY check to 2026-09-28; if the local cache/ledger is stale, the run fails
- **`trading.tp-m1.rights-manifest` validity:** must declare a non-blank `account` and valid windows; blank → stable sanitized category (OD-4 behavior) while retaining staging/parity info
- **Exit-code contract conformance:** the only way G2 flips is exit code 0; any other exit leaves G2 PENDING with evidence for the maintainer ruling
- **No code change during run:** the harness and driver are drafted (shown, not modified since 2026-12-24); this plan exercises the drafted code, does not modify it

---

## Task G2: Execute Licensed Run

- [ ] **Step 1: Verify drafted artifacts match 2026-12-24 snapshots**

Run: `git diff scripts/market-data/tp_m1_g2_run.py data/licensed/runs/harness/LicensedG2Run.java` — confirm no modifications since the show step; if modified, report drift and halt.

- [ ] **Step 2: Set `MASSIVE_API_KEY` and `DATABENTO_API_KEY` env vars**

Create (or verify existence of) env files outside the repo (e.g. `~/.market-data/credentials`) containing only the key values; never commit these files; ensure `MASSIVE_API_KEY` and `DATABENTO_API_KEY` are exported in the shell environment for the session: `export MASSIVE_API_KEY=<key>` and `export DATABENTO_API_KEY=<key>`.

- [ ] **Step 3: Verify `trading.tp-m1.rights-manifest` YAML is well-formed**

Open: `data/licensed/rights-manifest.yaml`
Confirm: non-blank `account` field, valid `validity_windows` (start/end epochs or ISO strings), no API key values or persisted price data. If malformed, repair and re-verify.

- [ ] **Step 4: Verify local TimescaleDB is ready (no `TRADING_MODE=paper`)**

Run: `env -u TRADING_MODE ./mvnw -B clean test -pl timescaledb -am -Dtest=TimescaleReadinessTest -Dsurefire.failIfNoSpecifiedTests=false 2>&1 | tail -5`
Expected: test passes (readiness verified); if fails, fix the DB connection/state and re-verify. Ensure `TRADING_MODE` is unset before proceeding.

- [ ] **Step 5: Run the G2 harness — one attempt only**

Run: `env -u TRADING_MODE ./mvnw -B -T 1C spring-boot:run -pl trading-app 2>&1 &` (background the Spring boot app to warm the context, then immediately):

Run: `env -u TRADING_MODE python scripts/market-data/tp_m1_g2_run.py 2>&1`

Expected output pattern (from the drafted driver):
- OD ratification stamps verified (all five present)
- Pinned-calendar digest matched
- Gap-fill snapshot shape validated
- Rights-manifest validity check passed
- Warmup readiness exact READY (to 2026-09-28)
- Clean main confirmed
- One-attempt ledger written
- Exit code captured in `$?`

- [ ] **Step 6: Capture exit code and verify outcome**

Run: `echo $?`
- Expected: `0` → G2 flip path; proceed to Step 7a
- Expected: `2` → validation failure (missing OD stamp, manifest issue); G2 stays PENDING, proceed to Step 7b
- Expected: `3` → exception (Strata connectivity, harness crash); G2 stays PENDING, proceed to Step 7b
- Expected: `4` → non-PUBLISHED outcome (OD not met, rights check failed); G2 stays PENDING, proceed to Step 7b

- [ ] **Step 7a: G2 FLIP (exit code 0)**

Append to SDD ledger `.superpowers/sdd/2026-12-24-tp-m1-rights-ceremony-removal-implementation/progress.md`:
```
- (resolved) G2 FLIP: licensed run exit code 0; sanitized evidence written under data/licensed/runs/; G2 status updated from PENDING to ACTIVE per operator ruling. API keys referenced as provenance only; never logged or persisted.
```
Update any G2-status files or docs to reflect ACTIVE. Report completion.

- [ ] **Step 7b: G2 stays PENDING (exit code ≠ 0)**

Append to SDD ledger:
```
- (resolved) G2 HOLD: licensed run exited with code $EXIT_CODE; sanitized evidence captured under data/licensed/runs/; maintainer ruling required on whether POC_UNLICENSED path satisfies "licensed run" wording for G2 flip. G2 remains PENDING; no status change. Evidence provided for maintainer evaluation.
```
Report: exit code, brief failure summary, evidence location. The maintainer must rule on the `POC_UNLICENSED` wording before G2 can flip.

- [ ] **Step 8: Push `main` to origin (if G2 flipped)**

If Step 7a succeeded (G2 flipped): `git push origin main`
If Step 7b succeeded (G2 holds): no push required; the maintainer ruling is the next external step.

- [ ] **Step 9: Report G2 execution completion**

Summarize: exit code, G2 status (ACTIVE vs PENDING), evidence location, maintainer ruling status (pending vs granted), main/origin state. If G2 ACTIVE, the real-data batch run goal is unblocked (next: TP-M1.3 → TP-M1.5 sequence). If G2 PENDING, the only remaining open item is the maintainer ruling.

---