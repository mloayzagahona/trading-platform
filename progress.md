# POC Progress

**Current status:** P0 Foundation, P1 Market Data, P2 Analysis Providers, and P3 Restricted TTFM Strategy are implemented, verified, synced, and archived. The P3 review follow-up completed the strategy SPI, TTFM detector/strategy profile, delivery seam, manifest extension, known-answer fixtures, and independent synthetic plugin proof.

## Milestone tracker

| Milestone | Activity | Status | Spec file ready | OpenSpec propose | OpenSpec apply | Verify | Sync | Archive |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P0 | Foundation: Java 25 build, architecture checks, offline synthetic replay | Archived | [Ready](openspec/specs/poc-foundation/spec.md) | [Complete](openspec/changes/archive/2026-12-14-p0-foundation/proposal.md) | [Complete (8/8)](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md) | [Passed](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md#4-integrated-exit-gate) | [Synced](openspec/specs/poc-foundation/spec.md) | [Archived](openspec/changes/archive/2026-12-14-p0-foundation/) |
| P1 | Market data: domain records, CSV validation, session calendar, bar aggregation | Archived | [Ready](openspec/specs/market-data/spec.md) | [Complete](openspec/changes/archive/2026-12-15-p1-market-data/proposal.md) | [Complete (21/21)](openspec/changes/archive/2026-12-15-p1-market-data/tasks.md) | [Passed](openspec/changes/archive/2026-12-15-p1-market-data/tasks.md#8-fixtures-and-offline-acceptance-gate) | [Synced](openspec/specs/market-data/spec.md) | [Archived](openspec/changes/archive/2026-12-15-p1-market-data/) |
| P2 | Analysis providers, plugin SPI, and registry | Archived | [Ready](specifications/TradingPlatform-POC-P2-Analysis-Providers-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-16-p2-analysis-providers/proposal.md) | [Complete (19/19)](openspec/changes/archive/2026-12-16-p2-analysis-providers/tasks.md) | [Passed](openspec/changes/archive/2026-12-16-p2-analysis-providers/tasks.md#6-integrated-exit-gate) | [Synced](openspec/specs/analysis-providers/spec.md) | [Archived](openspec/changes/archive/2026-12-16-p2-analysis-providers/) |
| P3 | Restricted TTFM strategy and synthetic strategy SPI proof | Archived | [Ready](specifications/TradingPlatform-POC-P3-Restricted-TTFM-Strategy-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/proposal.md) | [Complete (24/24)](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/tasks.md) | [Passed](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/implementation-evidence.md) | [Synced](openspec/specs/strategy-engine/spec.md) | [Archived](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/) |
| P4 | Replay, risk, simulated fills, and reporting | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P5 | JadeCap provider and combined strategy evaluation | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P6 | POC evaluation, reproducibility, and architecture review | Not started | Not ready | Pending | Pending | Pending | Pending | Pending |

## Milestone workflow

For every milestone in this tracker, draft and review a standalone EARS specification under `specifications/` before creating its OpenSpec change. Link the document in **Spec file ready**; the [POC roadmap](specifications/TradingPlatform-POC-Specification-v0.1.md#103-implementation-milestones) alone does not count. P0 and P1 are already archived and link to their accepted main specs.

The maintainer creates OpenSpec objects after the standalone document is ready. Leave OpenSpec unchanged unless the maintainer explicitly requests an OpenSpec action. Update the tracker when a milestone advances, with links to its artifacts and acceptance evidence.

## Next activity

Prepare the standalone EARS specification for P4.
