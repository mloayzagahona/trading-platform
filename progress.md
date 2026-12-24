# POC Progress

**Current status:** The original trading-platform POC (P0–P6) is complete and archived. P6 evaluation concluded **GO** at clean revision `7ffbc74a1ce652e2445621a94977fb3e5b7ea124` after the separately approved strict-configuration correction and maintainer-approved coverage exceptions. The follow-on [TimescaleDB market-data POC v0.2](#timescaledb-market-data-poc-v02) has D1–D6 implemented, verified, and accepted; D5 and D6 merged to `main` after their consolidated review repairs; the D6 licensed benchmark remains unverified and outside the `BACKTEST`-only POC.

## Milestone tracker

| Milestone | Activity | Status | Spec file ready | OpenSpec propose | OpenSpec apply | Verify | Sync | Archive |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P0 | Foundation: Java 25 build, architecture checks, offline synthetic replay | Archived | [Ready](openspec/specs/poc-foundation/spec.md) | [Complete](openspec/changes/archive/2026-12-14-p0-foundation/proposal.md) | [Complete (8/8)](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md) | [Passed](openspec/changes/archive/2026-12-14-p0-foundation/tasks.md#4-integrated-exit-gate) | [Synced](openspec/specs/poc-foundation/spec.md) | [Archived](openspec/changes/archive/2026-12-14-p0-foundation/) |
| P1 | Market data: domain records, CSV validation, session calendar, bar aggregation | Archived | [Ready](openspec/specs/market-data/spec.md) | [Complete](openspec/changes/archive/2026-12-15-p1-market-data/proposal.md) | [Complete (21/21)](openspec/changes/archive/2026-12-15-p1-market-data/tasks.md) | [Passed](openspec/changes/archive/2026-12-15-p1-market-data/tasks.md#8-fixtures-and-offline-acceptance-gate) | [Synced](openspec/specs/market-data/spec.md) | [Archived](openspec/changes/archive/2026-12-15-p1-market-data/) |
| P2 | Analysis providers, plugin SPI, and registry | Archived | [Ready](specifications/TradingPlatform-POC-P2-Analysis-Providers-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-16-p2-analysis-providers/proposal.md) | [Complete (19/19)](openspec/changes/archive/2026-12-16-p2-analysis-providers/tasks.md) | [Passed](openspec/changes/archive/2026-12-16-p2-analysis-providers/tasks.md#6-integrated-exit-gate) | [Synced](openspec/specs/analysis-providers/spec.md) | [Archived](openspec/changes/archive/2026-12-16-p2-analysis-providers/) |
| P3 | Restricted TTFM strategy and synthetic strategy SPI proof | Archived | [Ready](specifications/TradingPlatform-POC-P3-Restricted-TTFM-Strategy-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/proposal.md) | [Complete (24/24)](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/tasks.md) | [Passed](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/implementation-evidence.md) | [Synced](openspec/specs/strategy-engine/spec.md) | [Archived](openspec/changes/archive/2026-12-16-p3-restricted-ttfm-strategy/) |
| P4 | Replay, risk, simulated fills, and reporting | Archived | [Ready](specifications/TradingPlatform-POC-P4-Replay-Risk-Simulator-Reporting-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-17-p4-replay-risk-simulator-reporting/proposal.md) | [Complete (27/27)](openspec/changes/archive/2026-12-17-p4-replay-risk-simulator-reporting/tasks.md) | [Passed](openspec/changes/archive/2026-12-17-p4-replay-risk-simulator-reporting/implementation-evidence.md) | [Synced](openspec/specs/backtesting/spec.md) | [Archived](openspec/changes/archive/2026-12-17-p4-replay-risk-simulator-reporting/) |
| P5 | JadeCap provider and combined strategy evaluation | Archived | [Ready](specifications/TradingPlatform-POC-P5-JadeCap-Combined-Evaluation-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/proposal.md) | [Complete (21/21)](openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/tasks.md) | [Passed](openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/implementation-evidence.md) | [JadeCap analysis](openspec/specs/jadecap-analysis/spec.md), [strategy engine](openspec/specs/strategy-engine/spec.md) | [Archived](openspec/changes/archive/2026-12-17-p5-jadecap-combined-evaluation/) |
| P6 | POC evaluation, reproducibility, and architecture review | Archived — **GO** (exit decision recorded) | [Approved specification](specifications/TradingPlatform-POC-P6-Evaluation-Reproducibility-Architecture-Review-EARS-Specification.md) | [Complete](openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/proposal.md) | [Complete (44/44)](openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/tasks.md) | [GO recommendation](openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/implementation-evidence.md) | [Synced](openspec/specs/poc-evaluation/spec.md) | [Archived](openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/) |

P6 follow-up correction: the separately approved strict-configuration fix is tracked in `openspec/changes/archive/2026-12-18-fix-p6-r11-strict-config-rejection/` (commit `1ee02fe6159515b48fa2d7878497a0488abd8519`); it is verified in the refreshed P6 evidence at revision `7ffbc74a1ce652e2445621a94977fb3e5b7ea124`.

## Milestone workflow

For the original P0–P6 tracker, draft and review a standalone EARS specification under `specifications/` before creating an OpenSpec change. Link the document in **Spec file ready**; the [POC roadmap](specifications/TradingPlatform-POC-Specification-v0.1.md#103-implementation-milestones) alone does not count. P0 and P1 are already archived and link to their accepted main specs.

The maintainer creates OpenSpec objects after the standalone document is ready. Leave OpenSpec unchanged unless the maintainer explicitly requests an OpenSpec action. Update the tracker when a milestone advances, with links to its artifacts and acceptance evidence. Archive directory names use the UTC archive date; `.openspec.yaml` `created` is the local creation date, so an evening archive can carry the next UTC date (for example, P6 was created 2026-12-17 and archived 2026-12-18 UTC).

## TimescaleDB market-data POC v0.2

The [draft design and UML use-case catalog](docs/superpowers/specs/2026-12-18-timescaledb-market-data-poc-design.md) cover the full M0–M8 scope. Each deliverable has its own implementation plan. The maintainer prepares the UML + EARS specification with the template, reviews it, then runs Superpowers subagent-driven development (SDD) against the reconciled spec and plan. This follow-on uses no OpenSpec workflow.

| Deliverable | Depends on | Acceptance evidence to produce | Status / plan |
| --- | --- | --- | --- |
| D1 — Local research environment | — | Pinned, migrated local DB; readiness and rights checks fail closed | [UML + EARS spec](specifications/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), [v0.2 copy](specifications/market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md); [plan](docs/superpowers/plans/2026-12-18-timescaledb-d1-local-readiness.md); [deferred minors](docs/superpowers/plans/2026-12-18-timescaledb-d1-deferred-minors.md) — implemented on `main` (commits `a51792c`–`f95001d`, `eac8a9a`) |
| D2 — Exact, recoverable M1 staging | D1 | Exact CSV/DB digest parity, recovery after interrupted COPY, and no staged data visible to readers | [UML + EARS spec](docs/superpowers/specs/2026-12-18-timescaledb-market-data-d2-m1-staging-UML-EARS-Specification.md); [plan](docs/superpowers/plans/2026-12-18-timescaledb-d2-m1-staging.md) — implemented in `76972d1`, merged to `main`; `./mvnw -B verify` green |
| D3 — Resumable four-product collection | D2 | NQ/ES/YM/GC window from a local stub, with paced requests, page checkpoints, and overlap correction detection | [UML + EARS spec](docs/superpowers/specs/2026-12-18-timescaledb-market-data-d3-resumable-collection-UML-EARS-Specification.md); [plan](docs/superpowers/plans/2026-12-19-timescaledb-d3-resumable-collection.md); [review fixes + closeout](docs/superpowers/plans/2026-12-19-d3-review-fixes.md) — implemented in `4e7514d`, review fixes in `288b80e` on `feature/market`; `./mvnw -B verify` green; accepted L1/L4/M14 exceptions recorded; accepted as the D4 baseline |
| D4 — Complete snapshot publication | D3 | Seven SQL aggregates match the Java reducer; causal roll map and atomic generation publication verified | [Curated input](docs/superpowers/specs/2026-12-19-timescaledb-market-data-d4-snapshot-publication-curated-draft.md); [UML + EARS spec](docs/superpowers/specs/2026-12-19-timescaledb-market-data-d4-snapshot-publication-UML-EARS-Specification.md); [plan](docs/superpowers/plans/2026-12-19-timescaledb-market-data-d4-snapshot-publication.md); [implementation evidence](docs/superpowers/plans/2026-12-19-d4-implementation-evidence.md) — accepted and closed in `0eca160` + `908ad5b` on `feat/d4-snapshot-publication` (fast-forwarded to `main`); migrations V003–V006; review follow-up closed all confirmed critical/high findings; `./mvnw -B verify` green (all reactor tests + coverage gate); network-disabled offline `SyntheticReplayTest` green via `unshare --net` |
| D5 — Pinned CSV and TimescaleDB replay | D4 | Equal logical digests, ordered events, and TA4J outputs; existing offline replay passes | [Curated input](docs/superpowers/specs/2026-12-19-timescaledb-market-data-d5-pinned-replay-curated-draft.md); [UML + EARS spec](docs/superpowers/specs/2026-12-20-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md); [architecture decisions](docs/superpowers/specs/2026-12-20-timescaledb-market-data-d5-pinned-replay-architecture-draft.md); [plan](docs/superpowers/plans/2026-12-20-timescaledb-market-data-d5-pinned-replay.md) — implemented, verified, and repaired per the consolidated review on `feat/d5-pinned-replay` (`10ea850`, `681de7e`, `5ac3dbf`); merged to `main` by fast-forward; `./mvnw -B verify` green with 257 trading-app tests and 0 skipped on the repaired tree; network-disabled offline acceptance green |
| D6 — Governance and cold acceptance | D5 | Synthetic revocation and purge drill; cold acceptance harness; separately authorized and measured licensed benchmark | [UML + EARS spec](docs/superpowers/specs/2026-12-20-timescaledb-market-data-d6-governance-acceptance-UML-EARS-Specification.md) (`SPEC-MDG-001`); [plan](docs/superpowers/plans/2026-12-18-timescaledb-d6-governance-acceptance.md); [retention and acceptance runbook](docs/market-data-retention.md) — implemented and review-repaired on `feature/d6` (`145c8a5`, `9cd2811`); merged to `main` by fast-forward; migrations V001–V007; consolidated critical/high/medium and excluded Critical/High findings closed; `./mvnw -B verify` green with 294 trading-app tests and 0 skipped; network-disabled offline smoke green; licensed benchmark remains unverified and requires separate written authorization and measurement outside the `BACKTEST`-only POC |

The follow-on is local and `BACKTEST`-only. Automated checks use synthetic fixtures. Real-data access and the licensed cold benchmark require separate written account-specific rights approval and verified retention controls. The [original P6 exit evidence](openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/implementation-evidence.md) applies to the archived POC.

## TP-M1 Historical Backtesting

First real-data end-to-end backtest milestone: actual MNQZ6, November 2026 evaluation window, Restricted TTFM 2027, `BACKTEST_ONLY`. No OpenSpec objects — requirements are EARS in the standalone spec.

Task 1.7 production wiring is in place and passed synthetic tests. The task 2.2 licensed reconciliation run (2026-12-22) fetched licensed bars and recorded a `data-quality.json` report under the gitignored acquisition root; the coverage gate blocked canonicalization and staging, so nothing was staged to the database or published.

| Item | Artifact | Status |
| --- | --- | --- |
| Specification | [M1 Historical Backtesting v0.1](specifications/Platform/TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) | Proposed (2026-12-20 snapshot) — live gate status in [plan §3.1](docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md#31-gate-status-spec-1011) and [task status](#tp-m1-task-status) |
| Execution plan | [2026-12-21 TP-M1 plan](docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md) | **Ready** — approved 2026-12-21; see [task status](#tp-m1-task-status) |
| TP-M1.0 preflight | [2026-12-21 preflight evidence](docs/plans/2026-12-21-tp-m1-preflight-evidence.md); [G1 readiness evidence](docs/plans/2026-12-21-tp-m1-g1-readiness-evidence.md); [command evidence](docs/plans/2026-12-21-tp-m1-command-evidence.md) | Recorded 2026-12-21 — synthetic smoke PASS, G0 local-REST probes PASS (live `next_url` not followed; continuation stub-tested only), U1–U4 closed, G1 APPROVED (rights approved per D-R5); see [task status](#tp-m1-0-preflight) |
| TP-M1.1 acquire | [Acquisition task status](#tp-m11-acquire) | Implemented and verified with synthetic data — see [task status](#tp-m11-acquire) |
| Gates | G0 **PASS** (connector + local REST probes 2026-12-21); G1 **APPROVED** (2026-12-21, U1–U4 closed); G2–G6 PENDING | See [plan §3](docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md#3-gates-and-blocking-items), [gates](#gates), [preflight evidence](docs/plans/2026-12-21-tp-m1-preflight-evidence.md) |

Sequencing: TP-M1.0 preflight and the TP-M1.1 implementation were recorded on 2026-12-21 on maintainer directive — TP-M1.0 used read-only probes only, no vendor data persisted, and no code changed by preflight itself (later TP-M1.1 code changes are separate). G1 is APPROVED: U1 approved by the maintainer's instruction of 2026-12-21 (account-scoped written vendor authorization and verified storage/backup/purge controls; `MASSIVE-TOS-2026-11-24/2026-11-03`; Massive contracted provider, no direct CME account; no external vendor correspondence attached); licensed acquisition/persistence is unblocked on the rights gate (the earlier production-composition condition is satisfied by task 1.7, implemented synthetically; a licensed reconciliation run was executed 2026-12-22 under task 2.2). U2 pinned CME Sep–Dec 2026 calendar (`data/licensed/calendar.yaml`, SHA-256 `d4dba0e…`, verified against live Massive `/futures/v1/schedules`; reproducibility check `scripts/market-data/verify_tp_m1_calendar.py`; [calendar provenance](docs/plans/2026-12-21-tp-m1-calendar-provenance-evidence.md)), metadata verified via live Massive `/futures/v1/products` ([metadata evidence](docs/plans/2026-12-21-tp-m1-metadata-evidence.md); `scripts/market-data/verify_tp_m1_metadata.py`), and U3 local TimescaleDB migrated through V007 with durable operator script and [runbook](docs/plans/2026-12-21-tp-m1-local-db-runbook.md) are closed. TP-M1.1 `TpM1Acquisition` and its task 1.7 production composition (`TpM1AcquisitionHost` exposed by Spring in every profile over a host-supplied `TpM1AcquisitionComposition` seam) are implemented and verified synthetically; the task 2.2 licensed reconciliation run fetched licensed bars but staged nothing (D3 spec adds no new CLI subcommand). The D6 governance tooling is already on `main` and is reused by TP-M1.2/TP-M1.6.

Task 2.6 closeout (2026-12-23): gate-(c) full verification closed with `./mvnw -B -T 1C clean verify` EXIT=0 — 1033 tests across the modules, 0 failures, 0 errors, 0 skipped — plus the network-disabled `SyntheticReplayTest` smoke on the landed HEAD. Two defects surfaced during gate-(c) were root-caused, fixed, independently reviewed, and landed: the publication-evidence coverage-key mismatch (`MD_SNAPSHOT_INVALID`; one-line alignment in `PublicationPayloads`) and the aggregate-preparation statistics-blindness hang (V008 estimate-independent materialization plus the deterministic regression pin `TpM1AggregatePrepareStatsBlindnessTest`). A transient `ColdBenchmarkPipelineTest` RATE_VIOLATION flake is documented as watch-item W2 with no code change. At maintainer direction the stack `ffab3b6` (test pin) → `16c9df7` (fix V008) → `cbd4c48` (feat 2.6 including the MD003 alignment) → `e8ff0e9` (README sync) merges to `main` by fast-forward; the living READMEs carry the same state.

### TP-M1 Task Status

Status labels used: `not implemented`, `progress`, `reviewed`, `approved`, `implemented`. `approved` is used only where a recorded maintainer or gate decision exists, and `reviewed` only where a review record exists.

#### Gates

| Gate | Status | Evidence |
|---|---|---|
| G0 Connectivity | `approved` | Connector + local REST probes recorded; PASS; live `next_url` not followed (continuation stub-tested only) |
| G1 Rights and readiness | `approved` | U1–U4 closed; G1 APPROVED in `3d09bcf` |
| G2 Certified snapshot | `not implemented` | Pending TP-M1.2 exit |
| G3 Correctness | `not implemented` | Synthetic half covered by 4.1–4.3; real labels blocked by 4.4 |
| G4 Baseline execution | `not implemented` | Pending TP-M1.5 |
| G5 Reproducibility | `not implemented` | Pending TP-M1.6 |
| G6 Operations | `not implemented` | Pending TP-M1.6 |

#### TP-M1.0 Preflight

| Task | Status | Note |
|---|---|---|
| U1 Rights authorization | `approved` | Maintainer approval recorded 2026-12-21; no external vendor correspondence attached |
| U2 Calendar policy | `approved` | Pinned 85-session CME calendar and SHA-256 |
| U3 Local DB readiness | `approved` | Migrated V001–V007; reader/writer readiness pass |
| U4 Preflight record commit | `approved` | Plan marked ready; records committed |
| Preflight tasks 1–7 | `implemented` | Recon, effective config, rights preflight, calendar, metadata, DB, decisions recorded; D05 review tracked under 4.2 |

#### TP-M1.1 Acquire

| Task | Status | Note |
|---|---|---|
| 1.1 Historical contract lookup | `implemented` | Synthetic HTTP tests |
| 1.2 Calendar-resolved UTC bounds | `implemented` | DST/early-close tests |
| 1.3 Paged fetch and continuation allowlist | `implemented` | Contract pagination and sanitization covered |
| 1.4 Pacing and resilience | `implemented` | 429/timeout/401/403 behavior covered |
| 1.5 Durable archive-before-checkpoint ordering | `implemented` | Crash-injection tests exist |
| 1.6 Package close | `implemented` | Full verify and offline smoke green |
| 1.7 Production composition | `implemented` | Spring exposes `TpM1AcquisitionHost` for explicit invocation. Synthetic tests cover fail-closed validation and the `TimescaleM1Stager` `STORE` scope and clock. See the [original implementation plan](docs/superpowers/plans/2026-12-21-tp-m1-production-acquisition-composition.md). |

#### TP-M1.2 Certify and publish

| Task | Status | Note |
|---|---|---|
| 2.1 Pinned calendar plus hash in manifest | `implemented` | Calendar version + SHA-256 recorded as `calendarVersion`/`calendarDigest` in the canonical M1 manifest and verified null-safely on open (SPEC-M1-CAL-001, synthetic verification); publication evidence (`calendar_digest`) and `CalendarLoader.loadPinned` already in place (task 1.7); CSV replay digest pinning recorded as follow-up (OD-4 / SPEC-M1-ACQ-001 §8.4) |
| 2.2 Label reconciliation and `data-quality.json` | `implemented` | Vendor `session_end_date` preserved through parse/fetch and reconciled against the pinned calendar; `data-quality.json` evidence with `MD_LABEL_UNRESOLVED`/`QUALITY_BLOCKED` block before canonicalization/staging (SPEC-M1-LBL-001). Synthetic verify green 2026-12-22 (926 tests, 0 failures/errors/skips, coverage gate passed; offline smoke green); licensed run recorded: report `RECONCILED`, acquisition `QUALITY_BLOCKED`/`MD_COVERAGE_UNRESOLVED` (Nov 11–12 shortfalls persist) — see [evidence](docs/plans/2026-12-22-tp-m1.2-task-2.2-evidence.md) |
| 2.3 Warmup-readiness calculation | `implemented` | Synthetic verification only: TTFM structural lookback from pinned calendar intervals, 22-session/25-bar extension to `2026-09-28` on `2026-11-02`, exclusions, `NOT_READY` behavior, deterministic `warmup-readiness.json` with fixed/conditional limitations, and operator-callable `TpM1WarmupPreflight` (caller supplies validated same-contract history). No licensed warmup run, certified generation, publication, or G2 flip; task 2.2 licensed acquisition remains `QUALITY_BLOCKED`/`MD_COVERAGE_UNRESOLVED`. See [synthetic evidence](docs/plans/2026-12-22-tp-m1.2-task-2.3-warmup-readiness-evidence.md) |
| 2.4 Canonical CSV to COPY staging parity | `implemented` | Synthetic verification only: T08 validation-matrix pins (collapse/conflict/T08 rejection rows), four session-shape fixtures staged end-to-end through the TP-M1 path with artifact↔readback logical-digest parity, null/decimal exactness, durable resume + same-ID convergence + revocation rollback via full-path fault injection, reader isolation, and the AC-M1STP-006 no-artifact adjacency pin. OD-1/OD-2 ratified Option A (orchestrator ruling, maintainer veto window open). No licensed run, no publication, no G2 claim. See [evidence](docs/plans/2026-12-23-tp-m1.2-task-2.4-staging-parity-evidence.md) |
| 2.5 Seven aggregates SQL/Java parity | `implemented` | Synthetic verification only: seven-frame SQL/Java parity wired into the TP-M1 generation path (`TpM1AggregateGeneration` + fail-closed `TpM1AggregateParitySeam` + additive `CollectionOutcome.aggregateParityDigest` migrated across all 11 sites); hull-enrichment ruling (§6.1 collision resolved by complement-derived closed segments from the frozen-schedule authority, identity-catcher test RED-first); H4 NY-grid anchoring/truncation polarity, DST repeated-hour stretch, calendar-strict bucket edges, rollback zero-sweep across five preparation tables, cross-contract mixing ban, T12 visibility data-contract pins. Licensed aggregate attestation remains **gated, not executed** (needs 2.7 certified generation + operator authorization). No publication, no G2 claim. See [evidence](docs/plans/2026-12-23-tp-m1.2-task-2.5-aggregate-parity-evidence.md) |
| 2.6 Coverage classification and coverage map | `implemented` | Synthetic verification only: `DOCUMENTED_HALT` kind + six-component `CoverageAssessment`(halt appended LAST, 40 sites one wave, canonical digests stable); halt classification with strict-contradiction mirror + structural Σ-sessions==totals `assessBySession`; index/membership guards mirroring existing families verbatim; operator-supplied `coverage-evidence.json` loader (allowlist = price/payload ban, proven) merged at the runner with cross-file conflict rejection; sibling `quality/<planId>/<datasetId>/coverage-map.json` writer post-canonicalization (placement confirmed 2026-12-22); T09 five-way matrix (two-leg proof), T13 gate silence + recovery convergence (exactly-one-generation + digest chain), fabrication ban at the reduction layer incl. negative injection; tolerant codecs keep pre-halt frozen payloads readable (compat pin RED→GREEN). Nov 11–12 licensed disposition recorded as **(d) remain blocked** at closeout — mechanism proven synthetically via 120/60-minute shape-replicas; **superseded 2026-12-23:** the disposition is CLOSED as resolved-by-gap-fill (120+60 rows verified) and task 2.7 is implemented synthetically — G2 stays PENDING behind the gated licensed follow-up, and the gap-fill landing (OD-5) plus mixed-source eligibility (OD-4) remain open separate authorizations before TP-M1.5 (see [2.7 evidence](docs/plans/2026-12-23-tp-m1.2-task-2.7-publication-evidence.md)). Licensed data untouched. Gate-(c) full verify closed 2026-12-23 (BUILD SUCCESS, 1033 tests 0F/0E/0S) including two post-closeout defect repairs: publication-evidence coverage key alignment (MD003) and the aggregate-prepare statistics-blindness hang (V008 + deterministic regression pin); one transient cold-benchmark flake recorded as watch-item W2. See [evidence](docs/plans/2026-12-23-tp-m1.2-task-2.6-coverage-classification-evidence.md) |
| 2.7 Atomic publication and pointer | `implemented` | Synthetic verification only: the TP-M1 certified generation (STAGED → parity-attested → coverage-gated) flows through the existing D4 `TimescaleSnapshotPublisher` into atomic transactional publication + `dataset_current` pointer update; fold-in rulings F1–F5 folded in (six-field content digest + v2 era at both prefix sites; halt-faithful readback at both decode sites; manifest/digest asymmetry javadoc; six-component `m1_coverage` tamper pin; mixed-era fail-closed operator note); T13 interruption/uncertainty/revocation + reader-pinned-generation pins green on the TP-M1 path; gate-adjacency pins prove parity/coverage/validator/calendar-digest failures never reach publication; synthetic pinned PUBLISHED generation recorded (dataset `bbbb…b01`, profile `tp-m1`) with the G2 checklist marked synthetically proven. **G2 stays PENDING** — the licensed certified generation is a gated follow-up (recorded, not executed). Independent reviewer verdict: 3 Low, 0 Critical/High/Medium. See [evidence](docs/plans/2026-12-23-tp-m1.2-task-2.7-publication-evidence.md) |

#### TP-M1.3 Bridge and warm

| Task | Status | Note |
|---|---|---|
| 3.1 Snapshot repository SPI binding | `implemented` | Committed in `d27d89d` verification set; existing tests cover T14 |
| 3.2 Profile registry and hashed effective config | `implemented` | `ed61eba`; T15 tests pass |
| 3.3 Warmup lifecycle boundary | `implemented` | `165d863`; T16 tests pass |
| 3.4 CSV↔DB trace equivalence | `implemented` | `d27d89d`; T17/T30 parity tests pass |

Production TimescaleDB replay/CLI composition remains pending; the parity test wires the DB source through a test seam.

#### TP-M1.4 Fixtures and rule coverage

| Task | Status | Note |
|---|---|---|
| 4.1 Synthetic oracle suite | `implemented` | `a04a249`; exact §8.1 numbers asserted |
| 4.2 `native-rule-coverage.csv` | `progress` | `2bab43a` generated 59-row map; D-R8 maintainer review pending |
| 4.3 Rule fixtures T18–T20 and lifecycle T24 | `implemented` | `355a365`; targeted suites pass |
| 4.4 Real-label sourcing | `not implemented` | Blocked on maintainer-provided verified labels; 14-day blind relabel pending |

#### TP-M1.5 November baseline run

| Task | Status | Note |
|---|---|---|
| 5.1 Freeze evaluation dates and dataset plan | `not implemented` | No frozen-config record |
| 5.2 Lifecycle baseline run | `progress` | P3/P4 lifecycle, warmup, and simulator pieces exist; TP-M1 November run not produced |
| 5.3 Full §9 report set and E05/E08 | `progress` | Underlying report plumbing exists; TP-M1 baseline report set not produced |

#### TP-M1.6 Acceptance

| Task | Status | Note |
|---|---|---|
| 6.1 Two-JVM digest equality and causal prefix parity | `not implemented` | Pending TP-M1 acceptance evidence |
| 6.2 Fault-injection and revocation/recovery drill | `not implemented` | Pending TP-M1 drill evidence |
| 6.3 Performance record | `not implemented` | Pending approved-quota run |
| 6.4 Databento `SKIPPED` report line | `not implemented` | Pending acceptance report |
| 6.5 `acceptance-report.md` and gate review | `not implemented` | Pending |

Overall current state: TP-M1.0 is `approved`; TP-M1.1 and TP-M1.3 are `implemented` synthetically; TP-M1.2 tasks 2.1–2.7 are `implemented` with gate-(c) verification closed and merged to `main` — task 2.7 on synthetic verification only, so **G2 stays PENDING** behind the gated licensed follow-up; the Nov 11–12 licensed-window disposition is CLOSED as resolved-by-gap-fill (120+60 rows verified), while the gap-fill landing (OD-5) and mixed-source eligibility (OD-4) remain open separate authorizations before TP-M1.5; TP-M1.4 is `progress`; TP-M1.5 and TP-M1.6 are `not implemented`. No task-level item is marked `reviewed` because no independent task-level re-review is recorded after the ledger repair commit `0e85e19`; separate independent reviewers approved the two gate-(c) defect repairs.
