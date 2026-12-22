# TP-M1.2 Certify and Publish — Draft Implementation Plan

> **Status: DRAFT — scope and granularity UNCONFIRMED.** This is a milestone-level
> skeleton, not an executable TDD plan. The scope decision (§3) and split decision
> (§6) must be confirmed before per-task detailed plans are written. Nothing here
> has been implemented, and no file has been created from it yet.

| Attribute | Value |
|---|---|
| Date | 2026-12-22 |
| Milestone | TP-M1.2 — Certify and publish (tasks 2.1–2.7); ends at the **G2 flip** |
| Branch | `main` |
| Specification | [TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md](../../specifications/Platform/TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) (TP-M1-R03/07/08/09/11/12; tests T04, T08–T16) |
| Master plan | [2026-12-21-tp-m1-historical-backtesting-plan.md](2026-12-21-tp-m1-historical-backtesting-plan.md) |
| Prepared with | superpowers:writing-plans (draft skeleton; full plans pending scope confirmation) |

## 1. Scope and current state (existing code anchors)

The next milestone on the critical path is **TP-M1.2 — Certify and publish (tasks
2.1–2.7)**, ending at the **G2 flip**. Existing machinery the tasks build on:

- **2.1** `CalendarLoader.loadPinned(Path, String expectedDigest)` already enforces
  SHA-256; the gap is *propagating* the calendar version + digest into the canonical
  manifest/metadata and publication evidence.
- **2.4 / 2.5** `CsvM1Materializer`, `TimescaleM1Stager`, `SessionBarAggregator`,
  `BucketGrid` / `BucketSpec`, `ReferenceBucketReducer` exist (D2/D4 machinery).
- **2.6** `MinuteCoverage.assess(...)`, `MembershipRules` exist.
- **2.7** `TimescaleSnapshotPublisher.publish(profileId, staged, evidence)` +
  `TimescaleSnapshotPublicationTest` (atomicity, idempotency, fault injection) are a
  strong existing model.

## 2. Two concrete gaps the tasks will hit

1. **2.5 — seven frames:** the spec requires `[5m,15m,30m,1h,4h,1d,1w]`, but the
   `Timeframe` enum only has `MINUTE_1/5/15, HOUR_1/4, DAY_1`. **`MINUTE_30` (30m) and
   `WEEK_1` (1w) do not exist anywhere.** Task 2.5 must add them, plus `BucketGrid`
   cases and every `switch` on the enum.
2. **2.6 — documented halt:** the spec requires
   `observed / scheduled closure / documented halt / verified no-trade / unknown gap`,
   but `NoTradeEvidence.Kind` only has `NO_TRADE, SCHEDULED_CLOSURE`.
   **`DOCUMENTED_HALT` is missing.**

Also: `data-quality.json` (2.2) and the warmup-readiness log (2.3) **do not exist
yet** — both are new artifacts.

## 3. ⚠️ Scope decision required (blocking)

TP-M1.2's terminal deliverable is "pinned PUBLISHED generation → **G2 flips**" — a
**certified snapshot**. But this POC is hard-constrained to *BACKTEST-only, synthetic
fixtures, **no licensed acquisition run*** (a licensed run needs an authorized host +
real runtime inputs we do not have).

The good news: every `verify` reference in 2.1–2.7 is a **synthetic/Testcontainers
test** (T04, T08–T16). So the *machinery* is fully synthetic-buildable. Only three
things genuinely require licensed data:

- 2.2's "…and on licensed data" reconciliation run,
- 2.5's "licensed aggregate attestation from the certified generation",
- 2.7's actual certified generation + **G2 flip**.

**Recommendation (mirrors how task 1.7 shipped):** the plan builds + synthetically
verifies the *entire* 2.1–2.7 machinery, and marks the licensed certified-generation /
attestation / G2-flip as a **gated follow-up** requiring an authorized run — not part
of this plan.

**Open question:** is "synthetic machinery now, licensed G2 flip gated" the intended
scope, or should the plan treat a *synthetic* certified snapshot as flipping G2?

## 4. Draft milestone skeleton (not saved as executable steps)

**Goal:** Build and synthetically verify TP-M1's certify-and-publish machinery
(calendar pinning → reconciliation → warmup → staging parity → seven-frame
aggregation → coverage → atomic publication), with licensed execution gated.

**Tech stack:** Java 25, Maven wrapper, JUnit 5, Testcontainers (TimescaleDB),
Spotless / Error Prone / ArchUnit / JaCoCo.

| Task | Primary files | Approach (synthetic unless noted) |
|---|---|---|
| 2.1 calendar pinning | `dataset/CanonicalM1`, `CsvSnapshotManifest`, `instruments/MetadataDocument`, publication evidence | Carry calendar version + SHA-256 through manifest/metadata/evidence; reject missing/tampered. T04, T14 |
| 2.2 reconciliation | new `quality` component + `MassiveScheduleCodec` / `MassiveHistoricalProvider` | Preserve `session_end_date` provenance; emit `data-quality.json`; block unresolved. T08–T10 *(licensed run gated)* |
| 2.3 warmup readiness | new warmup-readiness calc (backtesting/strategies) | Compute lookback from TTFM rules; emit warmup log + limitations. T10, T16 |
| 2.4 staging parity | `CsvM1Materializer`, `TimescaleM1Stager` | CSV→COPY→digest parity + resume + null/decimal exactness. T08, T11 |
| 2.5 seven frames | `Timeframe` (**add M30/W1**), `BucketGrid`, `SessionBarAggregator`, SQL parity | Derive 7 frames from M1; exact SQL/Java parity. T11, T12 *(licensed attestation gated)* |
| 2.6 coverage | `NoTradeEvidence.Kind` (**add DOCUMENTED_HALT**), `MinuteCoverage`, `MembershipRules` | Classify 5 kinds; emit coverage map; block on unresolved. T09, T13 |
| 2.7 publication | `TimescaleSnapshotPublisher`, `PublicationEvidence` | Atomic publish + current pointer + interrupted-stage invisibility. T12–T13 *(real G2 flip gated)* |

## 5. Review focus (candidates to pin per task)

- Tampered / missing calendar fields must be rejected, not defaulted.
- Vendor-label conflicts (Thanksgiving, DST, short sessions) reconcile with evidence;
  unresolved ambiguity blocks aggregation.
- Truncated / partial bars are excluded from strict patterns but retained for risk.
- Staging failure after COPY / before commit leaves the old pinned snapshot intact.
- Pointer change / rights revocation mid-run never switches datasets.

## 6. Granularity and next steps

Seven tasks is too many for one plan (the writing-plans scope check says split).
**Recommendation:** one plan per task (or grouping 2.4 + 2.5), starting with **2.1** —
foundational, self-contained, unambiguously synthetic.

**Before writing full TDD plans, confirm:**

1. **Scope** — synthetic machinery now / licensed G2 flip gated (recommendation), or
   synthetic-snapshot-flips-G2?
2. **Split** — per-task plans OK? Start with 2.1?
3. Once confirmed, draft the first full plan and show it (still not saving) before any
   code.
