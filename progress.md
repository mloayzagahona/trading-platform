# POC Progress

**Current status:** P0 Foundation and P1 Market Data are archived. P2 analysis-provider implementation and verification are complete; review, spec sync, and archive remain.

## Milestone tracker

| Milestone | Activity | Status | Spec file ready | OpenSpec propose | OpenSpec apply | Verify | Sync | Archive |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P0 | Foundation: Java 25 build, architecture checks, offline synthetic replay | Archived | [Ready](openspec/specs/poc-foundation/spec.md) | [Complete](openspec/changes/archive/2026-12-14-p0-foundation/proposal.md) | [Complete (8/8)](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md) | [Passed](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md#4-integrated-exit-gate) | [Synced](openspec/specs/poc-foundation/spec.md) | [Archived](openspec/changes/archive/2026-12-14-p0-foundation/) |
| P1 | Market data: domain records, CSV validation, session calendar, bar aggregation | Archived | [Ready](openspec/specs/market-data/spec.md) | [Complete](openspec/changes/archive/2026-12-15-p1-market-data/proposal.md) | [Complete (21/21)](openspec/changes/archive/2026-12-15-p1-market-data/tasks.md) | [Passed](openspec/changes/archive/2026-12-15-p1-market-data/tasks.md#8-fixtures-and-offline-acceptance-gate) | [Synced](openspec/specs/market-data/spec.md) | [Archived](openspec/changes/archive/2026-12-15-p1-market-data/) |
| P2 | Analysis providers, plugin SPI, and registry | Implemented; review pending | [Ready](specifications/TradingPlatform-POC-P2-Analysis-Providers-EARS-Specification.md) | [Complete](openspec/changes/p2-analysis-providers/proposal.md) | [Implemented](openspec/changes/p2-analysis-providers/tasks.md) | [Passed](openspec/changes/p2-analysis-providers/tasks.md#6-integrated-exit-gate) | Pending review | Pending review |
| P3 | Restricted TTFM strategy and synthetic strategy SPI proof | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P4 | Replay, risk, simulated fills, and reporting | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P5 | JadeCap provider and combined strategy evaluation | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P6 | POC evaluation, reproducibility, and architecture review | Not started | Not ready | Pending | Pending | Pending | Pending | Pending |

## Milestone workflow

For every milestone in this tracker, draft and review a standalone EARS specification under `specifications/` before creating its OpenSpec change. Link the document in **Spec file ready**; the [POC roadmap](specifications/TradingPlatform-POC-Specification-v0.1.md#103-implementation-milestones) alone does not count. P0 and P1 are already archived and link to their accepted main specs.

The maintainer creates OpenSpec objects after the standalone document is ready. Leave OpenSpec unchanged unless the maintainer explicitly requests an OpenSpec action. Update the tracker when a milestone advances, with links to its artifacts and acceptance evidence.

## Next activity

Review the P2 implementation and verification evidence, then sync its specification and archive the change when review requirements are satisfied.
