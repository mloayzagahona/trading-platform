# POC Progress

**Current status:** P0 Foundation is archived. P1 Market Data is next. There are no active OpenSpec changes.

## Milestone tracker

| Milestone | Activity | Status | Spec file ready | OpenSpec propose | OpenSpec apply | Verify | Sync | Archive |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P0 | Foundation: Java 25 build, architecture checks, offline synthetic replay | Archived | [Ready](openspec/specs/poc-foundation/spec.md) | [Complete](openspec/changes/archive/2026-12-14-p0-foundation/proposal.md) | [Complete (8/8)](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md) | [Passed](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md#4-integrated-exit-gate) | [Synced](openspec/specs/poc-foundation/spec.md) | [Archived](openspec/changes/archive/2026-12-14-p0-foundation/) |
| P1 | Market data: domain records, CSV validation, session calendar, bar aggregation | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P2 | Analysis providers, plugin SPI, and registry | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P3 | Restricted TTFM strategy and synthetic strategy SPI proof | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P4 | Replay, risk, simulated fills, and reporting | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P5 | JadeCap provider and combined strategy evaluation | Not implemented | Not ready | Pending | Pending | Pending | Pending | Pending |
| P6 | POC evaluation, reproducibility, and architecture review | Not started | Not ready | Pending | Pending | Pending | Pending | Pending |

**Spec file ready** means the milestone has its own OpenSpec requirements; an entry in the [POC roadmap](specifications/TradingPlatform-POC-Specification-v0.1.md#103-implementation-milestones) alone does not count. **Verify** tracks recorded acceptance evidence. Update this table when a milestone advances and link to the corresponding OpenSpec artifact or verification result.

## Next activity

Propose `p1-market-data`. Plan the first slice around a synthetic one-minute CSV flowing through `BarSource` to the existing replay CLI. Record the selected capability-first package layout in the P1 design.
