# POC Progress

**Current status:** P0 through P5 are implemented, verified, synced, and archived.

## Milestone tracker

| Milestone | Activity | Status | Spec file ready | OpenSpec propose | OpenSpec apply | Verify | Sync | Archive |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P0 | Foundation: Java 25 build, architecture checks, offline synthetic replay | Archived | [Ready](openspec/specs/poc-foundation/spec.md) | [Complete](openspec/changes/archive/2026-12-14-p0-foundation/proposal.md) | [Complete (8/8)](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md) | [Passed](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md#4-integrated-exit-gate) | [Synced](openspec/specs/poc-foundation/spec.md) | [Archived](openspec/changes/archive/2026-12-14-p0-foundation/) |
| P1 | Market data: domain records, CSV validation, session calendar, bar aggregation | Archived | [Ready](openspec/specs/market-data/spec.md) | [Complete](openspec/changes/archive/2026-12-15-p1-market-data/proposal.md) | [Complete (21/21)](openspec/changes/archive/2026-12-15-p1-market-data/tasks.md) | [Passed](openspec/changes/archive/2026-12-15-p1-market-data/tasks.md#8-fixtures-and-offline-acceptance-gate) | [Synced](openspec/specs/market-data/spec.md) | [Archived](openspec/changes/archive/2026-12-15-p1-market-data/) |
| P2 | Analysis providers, plugin SPI, and registry | Archived | [Ready](specifications/TradingPlatform-POC-P2-Analysis-Providers-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-16-p2-analysis-providers/proposal.md) | [Complete (19/19)](openspec/changes/archive/2026-12-16-p2-analysis-providers/tasks.md) | [Passed](openspec/changes/archive/2026-12-16-p2-analysis-providers/tasks.md#6-integrated-exit-gate) | [Synced](openspec/specs/analysis-providers/spec.md) | [Archived](openspec/changes/archive/2026-12-16-p2-analysis-providers/) |
| P3 | Restricted TTFM strategy and synthetic strategy SPI proof | Archived | [Ready](specifications/TradingPlatform-POC-P3-Restricted-TTFM-Strategy-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/proposal.md) | [Complete (24/24)](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/tasks.md) | [Passed](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/implementation-evidence.md) | [Synced](openspec/specs/strategy-engine/spec.md) | [Archived](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/) |
| P4 | Replay, risk, simulated fills, and reporting | Archived | [Ready](specifications/TradingPlatform-POC-P4-Replay-Risk-Simulator-Reporting-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-17-p4-replay-risk-simulator-reporting/proposal.md) | [Complete (27/27)](openspec/changes/archive/2026-12-17-p4-replay-risk-simulator-reporting/tasks.md) | [Passed](openspec/changes/archive/2026-12-17-p4-replay-risk-simulator-reporting/implementation-evidence.md) | [Synced](openspec/specs/backtesting/spec.md) | [Archived](openspec/changes/archive/2026-12-17-p4-replay-risk-simulator-reporting/) |
| P5 | JadeCap provider and combined strategy evaluation | Archived | [Ready](specifications/TradingPlatform-POC-P5-JadeCap-Combined-Evaluation-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/proposal.md) | [Complete (21/21)](openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/tasks.md) | [Passed](openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/implementation-evidence.md) | [JadeCap analysis](openspec/specs/jadecap-analysis/spec.md), [strategy engine](openspec/specs/strategy-engine/spec.md) | [Archived](openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/) |
| P6 | POC evaluation, reproducibility, and architecture review | Not started | Not ready | Pending | Pending | Pending | Pending | Pending |

## Milestone workflow

For every milestone in this tracker, draft and review a standalone EARS specification under `specifications/` before creating its OpenSpec change. Link the document in **Spec file ready**; the [POC roadmap](specifications/TradingPlatform-POC-Specification-v0.1.md#103-implementation-milestones) alone does not count. P0 and P1 are already archived and link to their accepted main specs.

The maintainer creates OpenSpec objects after the standalone document is ready. Leave OpenSpec unchanged unless the maintainer explicitly requests an OpenSpec action. Update the tracker when a milestone advances, with links to its artifacts and acceptance evidence.

## Next activity

Draft and review the standalone P6 EARS specification for POC evaluation, reproducibility, and architecture review.
