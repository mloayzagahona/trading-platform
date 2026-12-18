# Handoff — 2026-12-18T11:46:36-05:00

All claims below were true when this document was written. Check repository state, commit history, and files before acting; things may have moved on.

## Current state

- Repository: `/home/mloayzag/development/trading-platform` (branch `main` when checked).
- Requested deliverable already committed:
  - Plan: `docs/superpowers/plans/2026-12-18-nasdaq-sp500-two-day-test.md`
  - Commit: `7bed283 Add MNQ/MES licensed evaluation plan`
- No evaluation, preflight, build, or licensed-data processing has been run for this plan.
- `specifications/MarketDataPlatform-All-Files-v0.2/` was an unrelated pre-existing untracked directory and was intentionally left untouched.
- `data/licensed/` was present but empty earlier in the session; re-check before relying on it.

## User instructions / constraints

- The user explicitly said: "revert any change, don't run any skill by yourself, ill do it or approve first. create only the plan for what I've asked."
- Do not invoke skills autonomously for this work; wait for user direction/approval before running any skill workflow.
- Do not start the evaluation or read/process licensed inputs until the plan's blocking warm-up acceptance gate is satisfied in writing.
- Do not modify `data/licensed/`, runtime/spec code, or the unrelated untracked directory.
- The only repository change made was the plan file above, which the user then asked to commit.

## What the plan requires (read the plan for exact commands and values)

- Blocking Task 1: written human acceptance that the packaged runtime has no warm-up-only/evaluation-start boundary, so warm-up bars can trade and affect all full-range metrics/artifacts; if not accepted, stop.
- Strict licensed layout: `data/licensed/instruments.yaml`, `data/licensed/calendar.yaml`, `data/licensed/MNQ/bars.csv`, and `data/licensed/MES/bars.csv`.
- Target evaluation: `MNQ` and `MES` for full CME sessions `2026-12-15` and `2026-12-16`, with at least 20 completed warm-up daily sessions derived/validated from supplied `calendar.yaml`.
- Both enabled profiles together per contract: `TTFM_2027_POC_FIXED_H4_M15,JADECAP_POC_H1_M5`, with fixed P4 backtesting configuration and timeframes listed in the plan.
- Tasks 2-7 cover verified packaged build/provenance, throwaway strict preflight validator, paired fresh-JVM isolated runs per contract, nine-artifact determinism checks, full-range observational summary with limitations, and final local-only evidence review.
- All execution artifacts are planned under local gitignored `target/licensed-evaluation/`; licensed data and derived outputs are never committed.

## References

- Plan: `docs/superpowers/plans/2026-12-18-nasdaq-sp500-two-day-test.md` (commit `7bed283`)
- Specs/ADR referenced by plan:
  - `specifications/TradingPlatform-POC-Specification-v0.1.md`
  - `specifications/TradingPlatform-POC-P4-Replay-Risk-Simulator-Reporting-EARS-Specification.md`
  - `specifications/TradingPlatform-POC-P5-JadeCap-Combined-Evaluation-EARS-Specification.md`
  - `architecture/adr/0002-replay-and-new-york-time.md`
  - `docs/p6-evaluation.md`

## Next steps

1. Read the committed plan and check current `git status`/history.
2. Clarify with the user whether they want plan edits/review or execution.
3. If executing, do not access `data/licensed/` until Task 1 written acceptance is supplied; then follow Tasks 2-7 exactly in order.
4. If editing the plan, keep changes limited to the plan document unless the user approves otherwise.

## Suggested skills

Call these with the Skill tool only when the user asks or approves the corresponding work:

- `writing-plans` — if revising or extending the plan document.
- `subagent-driven-development` or `executing-plans` — if the user approves executing the committed plan.
- `verification-before-completion` — before claiming execution/evaluation results complete.
