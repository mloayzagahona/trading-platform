# TP-M1.2 task 2.7 atomic publication + current pointer: UML + EARS Specification

## 0. Document metadata

`SPEC-M1-PUB-001` v0.1 **DRAFT**. Task 2.7 proves that the TP-M1 certified generation (STAGED → parity-attested → coverage-gated) flows through the proven D4 publication machinery into atomic transactional publication with a `dataset_current` pointer update, fails closed at every ambiguous state, and carries an immutable, era-self-describing, halt-faithful provenance record. This is a **full restatement** of task 2.7: it absorbs the ratified open decisions OD-1..OD-5 (all Option A, recorded 2026-12-23), the five fold-in rulings F1–F5 (maintainer rulings 2026-12-23), and the sibling-session ledger rulings (A1, R1a–R3, OD-3 constants, POC rights-lookup caveat — the latter superseded by the 2026-12-24 removal ruling, S10). Approval of this draft does not certify a licensed snapshot, flip G2, or authorize a licensed run.

| Attribute | Value |
|---|---|
| Specification ID | `SPEC-M1-PUB-001` |
| Version | 0.1 |
| Date | 2026-12-23 — amended 2026-12-24 (rights-ceremony removal ruling, S10) |
| Status | DRAFT |
| Milestone / task | TP-M1.2 task 2.7 — atomic publication + `dataset_current` pointer for the TP-M1 generation path; milestone exit = **G2** (stays PENDING) |
| Execution mode | Local `BACKTEST`. Synthetic fixtures only in committed tests (OD-5); licensing for the real-data follow-up test is provisionally approved by the operator (2026-12-23) but no licensed run executes without separate explicit authorization (2.2 pattern). |
| Branch | `tp-m1.2-task-2.7-publication`, base `main` (2.6 merged @ `518ef99` history); wave executed by a single `feat(tp-m1)` commit after the landing gates |
| Parent specification | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) |
| Related specifications | [SPEC-M1-STP-001 staging parity](TradingPlatform-M1-Staging-Parity-UML-EARS-Specification-v0.1.md) (EP-M1STP-01 names publication); [D4 snapshot publication UML+EARS spec](../../docs/superpowers/specs/2026-12-19-timescaledb-market-data-d4-snapshot-publication-UML-EARS-Specification.md) (the reused machinery: `REQ-MDP-014..016`, `BR-MDP-008..010`, `EX-MDP-04/07`, `AF-MDP-05/08`); [SPEC-MDS-001 D2 staging](../../docs/superpowers/specs/2026-12-18-timescaledb-market-data-d2-m1-staging-UML-EARS-Specification.md); [calendar identity spec](TradingPlatform-M1-Canonical-M1-Calendar-Identity-UML-EARS-Specification-v0.1.md); [gap-fill spec](TradingPlatform-M1-Databento-Gap-Fill-UML-EARS-Specification-v0.1.md) |
| Implementation plan (superseded) | [2026-12-23 task 2.7 plan](../../docs/plans/2026-12-23-tp-m1.2-task-2.7-publication-implementation.md) — committed, partially executed (Steps 1–3 complete and green — subsequently landed in 9710014); carries a superseded/partially-executed banner riding the landing commit; Steps 4–9 continue under the new plan |
| Implementation plan (new) | To be derived from this specification via the plan-writing workflow; the untracked [evidence doc](../../docs/plans/2026-12-23-tp-m1.2-task-2.7-publication-evidence.md) keeps being filled (Steps 2–9 + fold-in section) and rides the single landing commit |

| Source | Authority and evidence |
|---|---|
| S1 | [TP-M1 execution plan](../../docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md) task 2.7 row (line 115), critical path (line 147: 2.6 → 2.7 (G2) → 3.5), exit criterion (line 177: "pinned PUBLISHED generation, zero unresolved relevant issues → **G2**"). |
| S2 | Master M1 spec: `TP-M1-R07` (line 394: block affected scope with a stable reason), `TP-M1-R11` (line 398: "WHEN generation quality, rights and parity gates pass, the writer SHALL atomically publish the complete generation and current pointer; interrupted stages SHALL remain invisible"), `TP-M1-R12` (line 399: pinned immutable dataset while a run is active), `TP-M1-R13` (line 400: revocation denies/stops/purges); §4.3 (lines 167–173: nullable `trade_count`/`dollar_volume`; duplicate collapse/conflict; the five coverage classes including **documented halt**; "block strict historical publication/replay for unresolved relevant coverage"); §4.5 (lines 183–197: relation table — `dataset_generation / dataset_current` = "PUBLISHED + pinned dataset_id; source, rights, hashes"; pipeline "… → transactional publication and current-pointer update. The previous generation remains immutable and readable only while authorized. No in-place correction; corrections generate a new ID and rerun dependent tests. DB failure leaves incomplete generation invisible; resume/quarantine"); tests T13 (line 481), T14 (line 482); G2 criteria (line 574); gate status (line 8: "G2–G6 PENDING"). |
| S3 | D4 publication spec + its implementation contract: publication requires explicit non-blank profile ID and verified evidence (`BR-MDP-008`); `dataset_generation.state` STAGED/PUBLISHED/QUARANTINED with `PUBLISHED` + current pointer in one serialized transaction, DB pointer sole authority, idempotent retries, no pointer regression (`BR-MDP-009`); failure/interruption/acknowledgement-loss resolves through authoritative inspection (`EX-MDP-04`); same-dataset retry returns the committed ID unchanged (`AF-MDP-05`); landed publication survives derivative CSV pointer failure (`AF-MDP-08`); no in-place mutation of PUBLISHED generations (`EX-MDP-07`). |
| S4 | SPEC-M1-STP-001 (line 173): **EP-M1STP-01 — Publication** (named between steps 9 and 10): "task 2.7 consumes the staged generation; this specification defines no publication obligation." The 2.6 coverage gate (`MD_COVERAGE_UNRESOLVED` before canonicalization) guarantees a blocked run never reaches this specification's seam. |
| S5 | Existing implementation verified on disk 2026-12-23 (branch `tp-m1.2-task-2.7-publication` working tree, then-uncommitted WIP of the sibling session's Steps 1–3 — **historical snapshot: F1/F2 landed in 9710014 (six coverage fields, digest era v2 at both sites), the rights sentinel no longer lives in `TpM1PublicationEvidence` (resolver wave 175fa9b), and the wiring test is now committed; see §11 observations**): `TpM1AcquisitionHost` 3-arg constructor + `collectChecked` tail (parity seam → `publication == null ? TpM1PublicationEvidence.publicationFailed(parity) : publication.applyStaged(request, parity, collected.plan())`; class javadoc: "an un-published STAGED outcome can never escape silently"); `TpM1PublicationEvidence` (constants `PUBLICATION_INVALID`, `SANITIZED_REASON = "Publication failed"`, `PROFILE_ID = "tp-m1"`, `POLICY_VERSION = "tp-m1-roll/v1"`, rights sentinel `9999-12-31T23:59:59Z`; `applyStaged` constructs the publisher **per publish call** from writer-composition collaborators; `publicationFailed` retains datasetId/canonicalDigest/staging/aggregateParityDigest with null `publishedDatasetId`; `policyFor` single-candidate degenerate policy; `assemble` reads `market_data.aggregate_attestation` + `market_data.roll_attestation`, recomputes the calendar digest from `ControlledRollSql.calendars` rows, verifies lineage via `D4LineageVerifier`); `AcquisitionLifecycle` + `PUBLISHED`; `CollectionOutcome` 8 components with trailing nullable `publishedDatasetId` + `withPublishedDatasetId` (sets PUBLISHED, nulls category/reason, retains staging + parity); `TpM1Acquisition.Request.rightsReference` rejected blank in the compact constructor (:98–100, `IllegalArgumentException`); `Collected(outcome, plan)` + `collectWithPlan`; `PublicationRequestValidator` matrix (MD_PROFILE_INVALID / DATA_ACCESS_DENIED / readiness categories / trusted plan / lineage equality / rights window + scope source-account match); `TimescaleSnapshotPublisher.publish` (validate → one transaction: status observation, calendar-rows check, calendar-digest recomputation check, content digest + evidence JSON, `ControlledPublicationSql.publish`, commit; every exception path rolls back and routes through `PublicationInspection.inspect`; fault hooks `beforeCommit`/`afterCommit`/`beforeInspection`); `PublicationPayloads` (`calendarIdentity` composition: rows sorted by root, `root|version|digest|zone` joined `\n`; `evidenceJson` emits the six `m1_coverage` keys including `documentedHalt` + embedded `content_digest`); `PublicationContentDigest` (`EVIDENCE_PREFIX = "d4-snapshot-evidence/v1\n"` :13; hashes **five** coverage fields today — the F1 fold-in target); `SnapshotJsonFields` (both strict decode sites construct `CoverageAssessment` with hardcoded `0L` for the halt component — the F2 fold-in targets); `CoverageAssessment` six components (`documentedHaltMinutes` sixth, trading-core :13); `TpM1AcquisitionConfiguration` (writer detection `trading.profile=timescaledb` + `trading.database.role=WRITER` + unique DataSource; generation + publication built only under writer composition; publication receives the static collaborators). |
| S6 | Existing and WIP tests: `TpM1PublicationWiringTest` (new; committed in 9710014, extended by 175fa9b) — `stagedOutcomeWithParityDigestIsPublished` :111, `publicationFailureReportsPublicationInvalidWithoutLosingStagingInfo` :189, `nonWriterCompositionCannotReachPublicationBranch` :247 (pointer must not move without a publisher), `missingRightsReferenceDeclinesPublication` :295 (blank reference rejected by the request invariant before any host or publication work); 4/4 GREEN 2026-12-23 16:25; line anchors re-verified against the working tree 2026-12-24 after the removal wave (−5 shift from the resolver-era positions). `TpM1AcquisitionHostAggregateWiringTest.publishedOutcomeCarriesAggregateParityDigest` (inherited 2.5 test, modified in WIP per R3) asserts the publication seam carries a STAGED+parity outcome on to PUBLISHED with `publishedDatasetId` and the parity pin retained. `TimescaleSnapshotPublicationTest` 19/19 GREEN 16:28, including `publishIsAtomicAcrossConnectionsAndIdempotent`, `publishSqlRejectsCalendarDigestThatDoesNotMatchStoredIdentity`, `staleRetryAfterSupersedeRejectsWithoutPointerRegression`, `resolvesKnownAndUnknownCommitOutcomes`, `landedThenSupersededDoesNotRegressPointer`, `resolvesDirectJdbcCommitFaultsBeforeAndAfterRealCommit`, `concurrentFirstPublicationsSerializeToOneWinnerAndOneConflict`, `rejectsIncompleteEvidenceWithoutMutation`. |
| S7 | Sibling-session SDD ledger (`.superpowers/sdd/2026-12-23-tp-m1.2-task-2.7-publication-implementation/progress.md`, gitignored — absorbed here so nothing depends on local state): **A1** calendar-identity composition resolved (publisher recomputes from persisted `market_data.roll_calendar` rows); **R1b** per-publish-call publisher construction from writer-composition collaborators (run-scoped validator inputs cannot be a startup bean); **R2** `profileId = "tp-m1"` (no on-disk profile-naming convention exists; free-form per V001/V006); **R3** inherited aggregate-wiring test must wire publication collaborators and assert PUBLISHED; **OD-3** roll-policy constants (root MNQ, contract MNQZ6, expiry 2026-12-18 shape, cutoff OTHER_APPROVED, degenerate attestation); seam constants mirror 2.5's `AGGREGATE_PARITY_INVALID` pattern; **POC rights lookup** (`reference → Rights(reference, "massive", request.account(), metadataAsOf, sentinel-until-revoked)`) is self-consistent for the POC, and an **authoritative rights resolver with real windows is required before any licensed publication** — superseded by S10 (2026-12-24): the resolver requirement is retired. |
| S8 | Ratification records: OD-1..OD-5 all Option A, ratified by the maintainer 2026-12-23 and recorded in the evidence doc Step 1; fold-in rulings F1 (six-field content digest + v2 era prefix), F2 (halt-faithful readback at both decode sites), F3 (five-key `CanonicalM1` manifest stays; one durable asymmetry sentence in the digest javadoc), F4 (dedicated `m1_coverage` tamper test over all six components), F5 (mixed-era fail-closed operator sentence in `README.md`) — maintainer rulings 2026-12-23; wave rulings: single `feat(tp-m1)` commit, independent correctness reviewer over the integrity-path diff, four landing records (evidence doc, `progress.md` supersession, gated Step 8 follow-up, superseded-plan banner), this thread takes over the branch. |
| S9 | Nov 11–12 licensed-window disposition: **CLOSED** as resolved-by-gap-fill (120+60 rows verified in the gitignored gap-fill snapshot) — supersedes the stale "(d) remain blocked" records; it does **not** authorize the gap-fill landing (its OD-5 — separately ratified 2026-12-24) or mixed-source eligibility (its OD-4 — separately ratified 2026-12-24). |
| S10 | **Maintainer removal ruling 2026-12-24 (verbatim):** "if I have an API key, we are allowed to use it, this says everything... CAN we stored? yes we can... This is bullshit we have added and we need to remove it." The maintainer ruled the platform's rights-permission ceremony — manifest loading, authoritative resolver, validity windows, lookup/window/scope-match validation, and the entitlement gate — self-imposed and retired. Decisions taken in the same session: strip window fields from the content digest, the evidence JSON, and the schema (V009 drops `rights_valid_from`/`rights_valid_until`; digest era **v3** at both prefix sites); retire the entitlement-evidence model in the same wave; replace the gate with origin+revocation-only enforcement (`OriginRevocationGate`); keep the non-blank `rightsReference` request invariant as declared-label hygiene (the SQL `NOT NULL` column constraint and the downstream blank checks — Java `characters()` in `CsvSnapshotManifest`, SQL `COALESCE(btrim(...),'')=''` — depend on it); keep `SnapshotMetadata.rightsValidFrom/Until` as capture-side provenance. The ruling alone grounds the change — no external terms-of-service fetch. |

Assumptions: (a) "publication" means the D4 semantics of S3 applied to the TP-M1 generation path — no new publication machinery is specified or allowed here; (b) the synthetic pinned PUBLISHED generation record is the task's exit evidence while G2 stays PENDING (OD-5); (c) the fold-in rulings F1–F5 are ratified obligations whose implementation is **pending** in the working tree — requirements carrying them are labeled "fold-in, implementation pending" so the post-draft codebase pass does not mistake them for drift; (d) the Nov 11–12 window disposition (S9) is context only — it gates neither this task nor the gap-fill landing.

## 1. Use Case Definition

### 1.1 Name and brief description

**UC-M1PUB-001 — Atomically publish a TP-M1 certified generation with pinned provenance.** A TP-M1 collection whose outcome reached STAGED with a non-blank seven-frame parity digest is published through the writer composition: the evidence package is assembled from verified database artifacts and the frozen plan, validated, and committed — generation state `PUBLISHED` plus the profile's current pointer — in one serialized transaction, with an immutable content digest and evidence JSON as the provenance record. The previous pinned generation stays intact and readable while authorized throughout; an un-published STAGED outcome can never escape silently.

### 1.2 Primary actor

The TP-M1 acquisition operator path: `TpM1AcquisitionHost` → `TpM1Acquisition`/`AcquisitionRunner` → `TimescaleM1Stager` (2.4) → `TpM1AggregateParitySeam` (2.5) → **`TpM1PublicationEvidence`** (this task) → `TimescaleSnapshotPublisher` (D4 machinery, reused).

### 1.3 Supporting actors

- Local TimescaleDB in writer role (generation state, current pointer, attestation rows, persisted calendar rows).
- The D4 publication machinery: `PublicationRequestValidator`, `ControlledPublicationSql`, `PublisherErrors`, `PublicationInspection`, `D4LineageVerifier`, `TimescaleRollPreparation`.
- The operator, who supplies per run: the account, the dataset ID, and the declared rights reference label (OD-4; provenance label per S10).
- ~~The POC rights lookup~~ **retired by S10 (2026-12-24 ruling):** no lookup, no resolver, no validity window — the declared label is permanent, self-declared provenance.

### 1.4 System boundary

Inside: the publication seam in `collectChecked`, evidence assembly, pre-transaction validation, the atomic publish + pointer transaction, fail-closed behavior at every ambiguous state, digest-era discipline, halt-faithful readback, tamper rejection, the PUBLISHED outcome shape, and the synthetic exit-evidence record. Outside: staging parity (SPEC-M1-STP-001), aggregate parity (2.5), coverage classification and gate (2.6), reader-side revocation/pinning enforcement (3.5 — seam-level pins only here), gap-fill merge, warmup (2.3), replay (D5), and any licensed execution (gated follow-up, EP-M1PUB-01).

### 1.5 Trigger

WHEN a TP-M1 collection produces a STAGED outcome with a non-blank `aggregateParityDigest`, the platform shall execute UC-M1PUB-001 automatically inside `collectChecked`, chained after the 2.5 parity seam (OD-1 Option A: data-gated — quality/parity/coverage are enforced upstream; lineage/calendar are enforced by the validator — not policy-gated, so synthetic fixtures can prove the path. Rights resolution is retired by S10: the declared rights label flows through without external validation).

### 1.6 In scope / out of scope

**In scope:** T13 publication half and `dataset_current` pointer (master line 481); R11/R12/R13 seam-level obligations; T14 seam-level pin; evidence-tamper rejection including the six-component coverage object (F4); digest-era discipline (F1: six-field content digest; era prefix v3 per S10, superseding the ratified v2); halt-faithful readback (F2); mixed-era fail-closed behavior (F5); the PUBLISHED outcome/lifecycle wave (OD-2); rights-reference request invariant as declared-label hygiene (OD-4; S10); degenerate single-candidate roll attestation (OD-3); the synthetic pinned PUBLISHED generation evidence record with the G2 checklist marked synthetically proven.

**Out of scope:** re-implementation of any D4 machinery (pin convention: a FAIL on an existing-mechanism pin is a divergence finding, not a redesign license); T12 (owned by 2.5's `TpM1FrameVisibilityTest`, re-run only); full reader-side T14/R13 enforcement (3.5); the licensed certified generation and the G2 flip (EP-M1PUB-01); gap-fill landing or mixed-source eligibility (S9).

**Boundary notes:**

- **B1 — Synthetic-only normative scope (OD-5).** Every normative requirement below is verifiable on synthetic fixtures. G2 stays PENDING until a licensed certified generation exists behind separate explicit operator authorization. Licensing for the real-data follow-up test is provisionally approved by the operator (2026-12-23); that approval gates the follow-up's execution, not this specification's obligations.
- **B2 — Gated follow-up prerequisites (EP-M1PUB-01, as amended by S10).** Before any licensed publication: a full-window licensed acquisition with warmup readiness extending to 2026-09-28, and per-run authorization under the 2.2 pattern (env-file key, one attempt, sanitized evidence). The authoritative-resolver prerequisite is **retired by the 2026-12-24 ruling (S10)** — no rights resolver, manifest, or validity window gates publication; the declared rights label is the sole rights evidence. The Nov 11–12 window disposition is CLOSED (S9) and is no longer a blocker; it never authorized a licensed run by itself.
- **B3 — RATIFIED: rights-ceremony removal (2026-12-24 ruling, S10).** The 2026-12-23 direction ("the licensing/acquisition concept will be removed") was ratified and executed by the maintainer's 2026-12-24 removal ruling (S10): the rights-permission ceremony — manifest, authoritative resolver, validity windows, lookup/window/scope-match validation, and the entitlement gate — is retired platform-wide. Obligations in this specification that depended on it are amended herein: REQ-M1PUB-004 carries the declared label as provenance; REQ-M1PUB-005 survives as label hygiene; REQ-M1PUB-006's rights-resolution clause is retired; the evidence/digest/JSON contracts drop the rights-window fields (era v3). Origin-authenticity and revocation enforcement survive via the replacement gate (`OriginRevocationGate` — EP-M1PUB-03).
- **B4 — Upstream/downstream ownership.** T12 belongs to 2.5; warmup certification (2.3) is a TP-M1.5 input, not a publication gate; the 2.5 evidence doc's gated licensed aggregate attestation consumes this task's certified-generation path (recorded there, executed after the licensed follow-up).

### 1.7 Dependencies

Tasks 2.4–2.6 merged on `main` (staging parity, aggregate parity, coverage gate + `coverage-map.json`); the D4 publication machinery and its 19 publisher pins; task 2.1 calendar identity (the publisher's calendar-digest check consumes the persisted calendar rows); pinned calendar; writer-role database migrated and ready; Docker healthy so Testcontainers tests never skip silently; single-reactor build hygiene (no parallel Maven runs; stray `TRADING_MODE` stripped).

## 2. Flow of Events

### 2.1 Basic flow

Requirements in brackets; diagram SEQ-M1PUB-001 (§2.4).

1. The operator's request carries the declared rights reference label (provenance label — S10); a blank reference is rejected at the request invariant before any host or publication work [REQ-M1PUB-005 — label hygiene].
2. The collection proceeds through fetch, canonicalization, the coverage gate, and COPY staging to STAGED (inherited SPEC-M1-STP-001; a coverage-blocked run never reaches this seam — S4).
3. The aggregate-parity seam attaches the seven-frame parity digest or fails closed under `AGGREGATE_PARITY_INVALID` (inherited 2.5).
4. [REQ-M1PUB-001] WHEN the outcome is STAGED with a non-blank parity digest, the platform shall atomically publish the complete generation and the profile's current pointer in one serialized database transaction.
5. [REQ-M1PUB-004] The evidence package is assembled per publish call: attestation digests from the persisted rows, the roll attestation under the single-candidate degenerate policy derived from the frozen plan, the calendar digest recomputed from the persisted calendar rows, lineage verified against the actual frozen plan, and the operator's declared rights reference label (deterministic facts: `source = "massive"`, account from the request/scope — S10).
6. [REQ-M1PUB-006, as amended by S10] Validation runs before any transaction: non-blank profile identity, STORE entitlement for the exact dataset scope, database readiness, trusted frozen plan, lineage recomputation equality. The rights-resolution clause (resolution inside a validity window and scope source/account match) is **retired by the 2026-12-24 ruling** — the declared label requires no external validation.
7. [REQ-M1PUB-001/007] In one transaction: status observation; calendar rows present and digest-matched; the platform shall compute the content digest over all six coverage components under a self-describing era prefix (REQ-M1PUB-012/013) and the evidence JSON; the generation state becomes PUBLISHED and the pointer updates atomically.
8. [REQ-M1PUB-002] The outcome reports lifecycle PUBLISHED carrying the published dataset identity, retaining dataset identity, canonical digest, staging result, and parity digest; the pointer names that dataset.
9. [REQ-M1PUB-010] WHILE a reader run is active across a pointer change, the platform shall keep the pinned generation immutable and readable, and the seam shall never switch datasets under an active run — the reader sees the same authorized dataset identity or an immediate abort. Readers see the published generation through the repository SPI (3.x binding; `BR-MDP-010` inherited — not redefined here).
10. [REQ-M1PUB-017] The evidence record captures the synthetic pinned PUBLISHED generation and the G2 checklist, each item marked synthetically proven; G2 stays PENDING.

### 2.2 Alternative flows

- **AF-M1PUB-01 — Idempotent re-publication.** A retry for a dataset already PUBLISHED and current for the profile with matching persisted evidence returns the committed dataset ID unchanged — no duplicate generation, no new attestation (mirrors `AF-MDP-05`; REQ-M1PUB-001/002).
- **AF-M1PUB-02 — Stale retry after supersede.** A retry naming a generation the pointer has moved past is rejected without pointer regression (mirrors `staleRetryAfterSupersedeRejectsWithoutPointerRegression`; REQ-M1PUB-009; BR-M1PUB-02).
- **AF-M1PUB-03 — Commit-outcome uncertainty.** An ambiguous commit resolves through durable recovery inspection to a confirmed landed dataset ID or an explicit rejection — never a fabricated success (REQ-M1PUB-009).
- **AF-M1PUB-04 — Degenerate roll attestation.** The single-candidate policy derived from the frozen plan selects no roll; the persisted attestation always matches the frozen contract (OD-3; REQ-M1PUB-004).

### 2.3 Unwanted behavior / exception flows

Minimum guarantee in every case: the previous pinned generation stays intact and readable while authorized; no partial generation is visible; no secret, credential, or licensed payload enters logs, outcomes, or evidence; an un-published STAGED outcome never escapes silently.

| ID | Condition | Required response | Requirements |
|---|---|---|---|
| EX-M1PUB-01 | Publication seam absent (any composition shape) | Fail closed under `PUBLICATION_INVALID`; the pointer must not move; nothing published | REQ-003 |
| EX-M1PUB-02 | Publication fails for any runtime reason | Sanitized `PUBLICATION_INVALID` / "Publication failed" outcome retaining datasetId, canonicalDigest, staging, parity digest; `publishedDatasetId` null | REQ-003 |
| EX-M1PUB-03 | Blank rights reference | Request-invariant rejection (stable message naming `rightsReference`) before any host or publication work; nothing published | REQ-005 |
| EX-M1PUB-04 | Persisted calendar rows missing, or evidence calendar digest ≠ recomputed digest | `MD_SNAPSHOT_INVALID`; zero mutation; prior pointer intact | REQ-007 |
| EX-M1PUB-05 | Evidence missing or invalid (lineage mismatch, attestation missing, plan untrusted; the rights-unresolved/out-of-window/scope-mismatched cases are retired by S10) | Stable rejection before the transaction; zero mutation | REQ-006/008 |
| EX-M1PUB-06 | Publication interrupted (between COPY, commit, pointer update) or commit outcome ambiguous | Rollback; prior pointer intact and no partial generation visible; explicit database-category failures reject directly while ambiguous outcomes resolve through recovery inspection — landed commits confirmed without a second generation or mixed pointer; newer current never regressed | REQ-009 (T13) |
| EX-M1PUB-07 | Rights revoked during or after publication | Deny affected access; stop affected replay; no pointer movement (seam-level pin; full enforcement = EP-M1PUB-02) | REQ-011 (R13) |
| EX-M1PUB-08 | Persisted evidence tampered — including any single one of the six `m1_coverage` components | `MD_SNAPSHOT_INVALID`; zero mutation; prior pointer intact | REQ-015/016 (F4; R07) |
| EX-M1PUB-09 | Stored generation's digest not reproducible by the current digest construction (mixed-era or tampered) | Fail closed with a stable rejection; never rewrite a stored digest in place; corrections generate a new dataset ID | REQ-015 (F5; master §4.5) |
| EX-M1PUB-10 | Snapshot metadata predating the documented-halt component is decoded | Halt component defaults to zero; readback stays halt-faithful — never fabricated, never silently dropped | REQ-014 (F2) |

### 2.4 Diagrams

SEQ-M1PUB-001 — basic flow (seam chain, assembly, validation, atomic commit):

```mermaid
sequenceDiagram
    participant HOST as TpM1AcquisitionHost
    participant PAR as TpM1AggregateParitySeam (2.5)
    participant PUB as TpM1PublicationEvidence
    participant RLP as TimescaleRollPreparation
    participant VAL as PublicationRequestValidator
    participant DB as TimescaleSnapshotPublisher + TimescaleDB

    HOST->>PAR: applyStaged(request, sanitized STAGED)
    PAR-->>HOST: STAGED + aggregateParityDigest (or AGGREGATE_PARITY_INVALID)
    alt STAGED with non-blank parity digest
        HOST->>PUB: applyStaged(request, parity, collected.plan())
        PUB->>RLP: prepare(dataset, single-candidate policy)
        PUB->>PUB: assemble (attestations, calendar digest, lineage, declared rights label)
        PUB->>DB: publish("tp-m1", dataset, evidence)
        DB->>VAL: validate (profile, STORE, readiness, plan, lineage)
        DB->>DB: one transaction: status, calendar recompute, digest + evidence JSON, PUBLISHED + pointer
        DB-->>PUB: DatasetId (or stable rejection / inspection-resolved)
        PUB-->>HOST: PUBLISHED outcome with publishedDatasetId
    else publication seam absent (any composition shape)
        HOST->>HOST: publicationFailed → PUBLICATION_INVALID, staging + parity retained
    end
```

SEQ-M1PUB-002 — failure and recovery (alt to the commit step):

```mermaid
sequenceDiagram
    participant PUB as TpM1PublicationEvidence
    participant DB as TimescaleSnapshotPublisher
    participant TX as Transaction (ControlledPublicationSql)
    participant INSP as PublicationInspection

    PUB->>DB: publish(profile, dataset, evidence)
    DB->>TX: begin; status; calendar checks; digest + evidence JSON; publish rows
    alt transaction fails or is interrupted
        TX-->>DB: rollback (SnapshotException / SQLException / RuntimeException)
        DB-->>PUB: stable rejection; prior pointer intact; staged state intact
    else commit outcome ambiguous or afterCommit hook fails
        DB->>INSP: inspect (authoritative state)
        INSP-->>DB: landed → confirm dataset ID; unlanded → rejection; never fabricate success
        DB-->>PUB: resolved outcome
    end
```

STATE-M1PUB-001 — the two lifecycles this task extends:

```mermaid
stateDiagram-v2
    direction LR
    state "Generation (dataset_generation.state)" as G {
        [*] --> STAGED_G
        STAGED_G --> PUBLISHED_G: atomic publish + pointer update
        STAGED_G --> QUARANTINED_G: proven stored corruption
        PUBLISHED_G --> [*]: immutable; corrections generate a new ID
    }
    state "Outcome (AcquisitionLifecycle)" as O {
        [*] --> STAGED_O: staging + parity seams pass
        STAGED_O --> PUBLISHED_O: publication commits (publishedDatasetId)
        STAGED_O --> FAILED_O: publisher absent or failure (PUBLICATION_INVALID)
        PUBLISHED_O --> [*]
        FAILED_O --> [*]
    }
```

## 3. Special requirements

- **NFR-M1PUB-001 — Determinism.** The same persisted evidence and staged dataset reproduce the same content digest: the canonical construction uses a fixed field order, length-prefixed `name=len:value` fields, and SHA-256 (inherited digest construction; REQ-M1PUB-012/013 build on it).
- **NFR-M1PUB-002 — Sanitization.** No credentials, API keys, licensed payloads, or raw provider URLs appear in outcomes, logs, evidence docs, or committed fixtures; every failure carries a stable sanitized category suitable for quality evidence.
- **NFR-M1PUB-003 — Module boundaries.** trading-core stays JDK-only; Spring composition stays in trading-app; dataset logic stays in trading-market-data; TA4J stays outside production paths (ADR 0001/0003).
- **NFR-M1PUB-004 — Synthetic-only verification.** Committed tests use synthetic fixtures with no real prices; licensed execution is gated behind separate explicit operator authorization following the 2.2 pattern.
- **NFR-M1PUB-005 — Fail-closed posture.** Every ambiguous state resolves to an explicit rejection or an inspection-resolved outcome — never a silent skip, never a fabricated success; the pin convention applies: a FAIL on an existing-mechanism pin is a divergence finding.
- Performance targets: **TBD** — none supplied; none invented.

## 4. Preconditions

Runtime-validated (failing closed): the outcome is STAGED with a non-blank parity digest; the declared rights reference label is non-blank (request invariant — EX-M1PUB-03; label hygiene per S10 — no rights resolution sits behind it); STORE entitlement, database readiness, and the writer role hold; the trusted frozen plan, persisted calendar rows, and both attestation rows exist for the dataset. True preconditions: tasks 2.4–2.6 merged; the D4 machinery and its pins intact; Docker up (no silent skips); single-reactor build hygiene.

## 5. Postconditions

- **Success:** lifecycle PUBLISHED with `publishedDatasetId` == the profile's `dataset_current` pointer; the generation row is PUBLISHED; the evidence JSON persists with the embedded content digest reproducing from the persisted fields (INV-M1PUB-03); the previous pinned generation is untouched; readers see the published generation through the repository SPI.
- **Failure (any EX flow):** a sanitized stable category (`PUBLICATION_INVALID` at the seam, or the validator's categories pre-transaction); datasetId, canonicalDigest, staging result, and parity digest retained; prior pointer intact; no partial generation visible; retryable where the machinery allows.
- **Minimum guarantee:** as §2.3's minimum-guarantee row, in every case.
- **Persistent effects:** PUBLISHED state, pointer, evidence JSON, and attestations persist; corrections require a new dataset ID — no in-place correction (master §4.5).

## 6. Extension points

- **EP-M1PUB-01 — Licensed certified generation** (named between steps 8 and 9): the gated follow-up. Prerequisites per B2 (as amended by S10 — the authoritative-resolver prerequisite is retired): full-window licensed acquisition (warmup readiness to 2026-09-28), per-run authorization under the 2.2 pattern. The same publication path then yields the licensed certified generation and the G2 flip is evaluated against master line 574. This specification defines no licensed obligation; licensing is provisionally approved by the operator (2026-12-23) but nothing executes without separate authorization.
- **EP-M1PUB-02 — Reader-side enforcement** (named at step 9): full T14/R13 reader-side pinning, revocation denial, and replay stop land with the production replay composition (3.5). This specification pins seam-level behavior only.
- **EP-M1PUB-03 — Licensing/acquisition concept removal (executed 2026-12-24, per B3/S10):** the removal has landed as the 2026-12-24 ruling wave: the rights-bearing evidence components are replaced by the declared-label + deterministic-facts contract (§8); nothing in this specification survives as a binding rights-resolution obligation beyond that point. Origin-authenticity and revocation enforcement survive via `OriginRevocationGate` (origin + revocation only), which replaces the retired entitlement gate.

## 7. Business rules and invariants

### 7.1 Rules

| ID | Rule | Provenance |
|---|---|---|
| BR-M1PUB-01 | No in-place correction: corrections generate a new dataset ID and rerun dependents; a PUBLISHED generation's rows, attestations, and evidence are never mutated. | Confirmed (S2 §4.5:197; S3 `EX-MDP-07`) |
| BR-M1PUB-02 | The pointer never regresses: `dataset_current` for a profile names at most one current generation, and the database pointer is the sole authority (retry idempotence applies only to the same matching generation). | Confirmed (S3 `BR-MDP-009`; S2 T13:481) |
| BR-M1PUB-03 | Staged ≠ published ≠ reader-visible: interrupted stages remain invisible; only the pointer update makes a generation current. | Confirmed (S2 R11:398; S4 BF-MDS-05) |
| BR-M1PUB-04 | Digest-era discipline: stored content digests are immutable; evidence payloads self-describe their digest algorithm era; a mixed-era or tampered non-reproducible digest fails closed rather than being silently rewritten. | Confirmed (F1/F5 rulings 2026-12-23; S2 §4.5) |
| BR-M1PUB-05 | Halt faithfulness: documented-halt minutes are decoded faithfully where present; an absent component means a pre-2.6 payload (default zero) — halt minutes are never fabricated and never silently dropped. | Confirmed (F2 ruling; S2 §4.3:173 five coverage classes) |
| BR-M1PUB-06 | Single enforcement point: the blank-rights-reference label invariant is enforced at the request (label hygiene — S10); the publication seam does not duplicate it, and no external rights authority validates the label. | Confirmed (S7 ledger; S5 compact constructor + wiring test javadoc; amended per S10, 2026-12-24) |
| BR-M1PUB-07 | Provenance binding: lineage is verified against the actual frozen plan at publication time and must equal the evidence lineage; attestation digests come from persisted rows, never from caller-supplied strings. | Confirmed (S5 validator + assemble; S3 `BR-MDP-008`) |
| BR-M1PUB-08 | Degenerate roll attestation: the single-candidate policy derived from the frozen plan's own candidate selects no roll; the attestation always matches the frozen contract. | Confirmed (OD-3 ratified A; S7 ledger) |

### 7.2 Invariants

- INV-M1PUB-01: At every observable instant, each dataset ID has at most one committed generation state, and each profile's pointer names at most one current dataset (from S3 `BR-MDP-009` behavior).
- INV-M1PUB-02: Throughout any publication failure window, the previous pinned generation is intact and readable while authorized (S2 §4.5; S5 wiring test :252 pointer-does-not-move assertion).
- INV-M1PUB-03: The persisted evidence JSON's embedded `content_digest` equals the digest recomputed from the persisted evidence fields — the round-trip is the tamper detector (S5 `evidenceJson`; REQ-M1PUB-015/016).
- INV-M1PUB-04: A PUBLISHED generation is never mutated; any correction produces a new dataset ID (BR-M1PUB-01).

## 8. Domain and interface contracts

Logical contracts; the D4 machinery stays as it is (this task binds TP-M1 usage and evidence).

- **Outcome contract:** `CollectionOutcome(state, category, reason, datasetId, canonicalDigest, staging, aggregateParityDigest, publishedDatasetId)` — `publishedDatasetId` is the LAST, nullable component; `withPublishedDatasetId` copies into PUBLISHED, nulls category/reason, retains staging + parity. `AcquisitionLifecycle` gains `PUBLISHED` ("An atomic published snapshot generation exists and is pointed at by its profile").
- **Port:** `SnapshotPublisher.publish(String profileId, StagedDataset, PublicationEvidence) -> DatasetId`; `StagedDataset(DatasetId id, String digest, CoverageAssessment coverage)`; `CoverageAssessment` has six components, `documentedHaltMinutes` sixth.
- **Evidence package (ten components — matching the `PublicationEvidence` record, trading-core):** declared rights reference label (provenance label per S10 — the resolved rights attestation is retired: no lookup, no window; `source` is the deterministic in-code fact `"massive"`); lineage (verified against the frozen plan); schedule version; schedule hash; calendar digest (recomputed from persisted rows); mapping digest; parity digest; policy digest; roll-attestation digest; eligibility digest — plus the staged dataset's coverage assessment carried through the digest and the evidence JSON.
- **Content digest construction:** canonical string = era prefix + fixed-order fields (`profileId`, `datasetId`, `m1LogicalDigest`, the six coverage components, the declared rights label, source, and account, lineage fields with `N` sentinels for nulls, schedule/calendar/mapping/parity/policy/roll/eligibility digests), length-prefixed values, SHA-256 hex. The rights-window fields (`rightsValidFrom`/`rightsValidUntil`) are **retired from the digest by S10** — they never enter the post-ruling era. **Fold-in (F1, as amended by S10):** the six coverage components, era prefix **v3** (`d4-snapshot-evidence/v3\n`) at both digest sites, and the window-free rights fields replace the five-field/v1 construction; v2 was never frozen (no PUBLISHED generation ever existed outside ephemeral test containers), so the v1→v3 jump needs no tolerant decoder.
- **Evidence JSON keys:** `profile_id`, rights (`rights_reference/source/account` — `valid_from/valid_until` retired by S10), lineage (14 keys), schedule (`schedule_version`, `schedule_hash`), calendar (`calendar_identity`, `calendar_digest`), `mapping_digest`, `parity_digest`, `policy_digest`, `roll_attestation_digest`, `eligibility_digest`, `m1_logical_digest`, `m1_coverage` (six keys: `expected`, `observed`, `verifiedNoTrade`, `scheduledClosure`, `unknown`, `documentedHalt`), `content_digest`.
- **Rights evidence (post-S10):** the resolved lookup is **retired by the 2026-12-24 ruling**. The declared reference label is permanent, self-declared provenance; `source` is the deterministic in-code fact `"massive"`; the account comes from the request/scope. No validity window exists anywhere in publication, and no external rights authority validates the label. Revocation continues to be enforced at the gate — `OriginRevocationGate` (origin + revocation only) replaces the retired entitlement gate.
- **Profile identity:** `"tp-m1"` (R2 — no on-disk naming convention exists; free-form per V001/V006).
- **Error families:** `PUBLICATION_INVALID` (seam fail-closed), `AGGREGATE_PARITY_INVALID` (2.5, upstream), `MD_SNAPSHOT_INVALID` (evidence/calendar/tamper), `MD_PROFILE_INVALID` (blank profile), `DATA_ACCESS_DENIED` (STORE entitlement), `DB_UNREACHABLE` (database unavailable / readiness failure). Stable sanitized messages feed quality evidence.

## 9. Acceptance scenarios

Status legend: **WIP** = pinned by the wiring test (GREEN 2026-12-23; since committed — 9710014, extended by 175fa9b; label retained for AC-table continuity); **D4** = existing publisher pin on `main` (re-run, do not re-prove); **Planned** = the completion wave adds the test (fold-in or Steps 4–6).

| AC ID | Requirements | Given / When / Then | Method | Status |
|---|---|---|---|---|
| AC-M1PUB-001 | 001, 002, 004, 006 | Given a synthetic STAGED outcome with a non-blank parity digest over the container, when the seam runs, then publication commits, the outcome is PUBLISHED with the published dataset ID, and the pointer names it. | Integration | WIP (:111) + Planned full-path integration |
| AC-M1PUB-002 | 003 | Given a forced denial inside the publication path (e.g., a STORE-gate rejection during roll preparation), when the seam runs, then the outcome is FAILED/`PUBLICATION_INVALID`/"Publication failed" with datasetId, canonicalDigest, staging, and parity digest retained. | Unit | WIP (:189) |
| AC-M1PUB-003 | 003 | Given a host composed without publication collaborators, when a STAGED outcome with a parity digest arrives, then the run fails closed under `PUBLICATION_INVALID`/"Publication failed", staging + parity are retained, nothing is published, and the pointer does not move. | Unit | WIP (:247) |
| AC-M1PUB-004 | 005 | Given a blank rights reference, when the request is constructed, then it is rejected with a stable message naming `rightsReference` and nothing is published. | Unit | WIP (:295) |
| AC-M1PUB-005 | 006, 008 | Given missing lineage, missing attestations, or an untrusted plan, when publication is attempted, then the validator rejects before the transaction with a stable category and zero mutation. (The unresolved/out-of-window rights cases are retired by S10.) | Integration | D4 (`rejectsIncompleteEvidenceWithoutMutation`) + Planned TP-M1 matrix |
| AC-M1PUB-006 | 007 | Given evidence whose calendar digest mismatches the persisted calendar rows (2.1 interaction), when publication is attempted, then `MD_SNAPSHOT_INVALID "calendar digest mismatch"` fires with zero mutation and the prior pointer intact. | Integration | D4 (`publishSqlRejectsCalendarDigestThatDoesNotMatchStoredIdentity`) + Planned TP-M1 pin |
| AC-M1PUB-007 | 009 | Given an interruption between COPY/commit/pointer update, when reading, then the prior pinned generation is unchanged and readable, no partial generation is visible, and recovery resolves authoritatively. | Fault injection | D4 (`resolvesDirectJdbcCommitFaultsBeforeAndAfterRealCommit`) + Planned TP-M1 fault pins |
| AC-M1PUB-008 | 009 | Given an ambiguous commit outcome, when recovery runs, then inspection resolves known/unknown without fabricating success. | Fault injection | D4 (`resolvesKnownAndUnknownCommitOutcomes`) + Planned TP-M1 pin |
| AC-M1PUB-009 | 009, BR-02 | Given a stale retry after the pointer superseded, when publication is attempted, then it is rejected without pointer regression; given a landed-then-superseded sequence, the pointer never regresses. | Integration | D4 (`staleRetryAfterSupersedeRejectsWithoutPointerRegression`, `landedThenSupersededDoesNotRegressPointer`) + Planned TP-M1 pins |
| AC-M1PUB-010 | 001, AF-01 | Given a dataset already PUBLISHED and current with matching evidence, when re-published, then the committed dataset ID returns unchanged with no duplicate generation. | Integration | D4 (`publishIsAtomicAcrossConnectionsAndIdempotent`) + Planned TP-M1 pin |
| AC-M1PUB-011 | 010 | Given a reader pinned to a generation while the pointer changes, when the run advances, then it sees the same authorized ID or an immediate abort — never a dataset switch (seam-level). | Integration | Planned (Step 5; full enforcement = EP-M1PUB-02) |
| AC-M1PUB-012 | 011 | Given revocation during or after publication, when access is attempted, then affected access is denied and the pointer does not move. | Fault injection | Planned (Step 5–6; R13 seam-level) |
| AC-M1PUB-013 | 015, 016 | Given persisted evidence tampered in any single component — including each of the six `m1_coverage` components individually — when the digest round-trip is checked, then rejection fires (`MD_SNAPSHOT_INVALID`), zero mutation occurs, and the prior pointer stays intact. | Integration | Planned (fold-in F4 — dedicated six-component tamper test) |
| AC-M1PUB-014 | 014 | Given snapshot metadata carrying `documentedHalt`, when decoded at either strict site, the halt minutes round-trip faithfully; given a pre-2.6 payload without the component, when decoded, then it defaults to zero — never fabricated, never dropped. | Unit | Planned (fold-in F2 — halt-faithful round-trip pin) |
| AC-M1PUB-015 | 012, 013 | Given the digest construction, when the same persisted evidence is hashed twice, then the digests are equal; and the evidence payload self-describes era **v3** at both prefix sites (S10 amendment: the rights-window fields retire from the digest; v2 was never frozen — no digest string in any era is frozen in the repository, so the bump needs no tolerant decoder). | Unit | Planned (fold-in F1 as amended by S10 — digest-era pin) |
| AC-M1PUB-016 | 017 | Given the completed synthetic wave, when the evidence record is written, then it captures the synthetic pinned PUBLISHED generation (dataset ID, digests, fixture inventory, test names) and the G2 checklist with every item marked synthetically proven; G2 stays PENDING. | Demonstration + evidence doc | Planned (Step 8) |
| AC-M1PUB-017 | BR-01 | Given a correction need after publication, when the platform acts, then a new dataset ID is generated and dependents rerun — no stored generation or digest is mutated in place. | Integration | Planned (Step 4; master §4.5) |

Regression note: Step 7 re-runs the inherited suites (`TimescaleSnapshotPublicationTest`, `TimescaleSnapshotRepositoryTest`, the TP-M1 host/stager/parity/frame/coverage suites, `CanonicalM1ValidationMatrixTest`, `AcquisitionRunnerTest`) — no new tests unless a pin fails.

## 10. Traceability & verification matrix

| Req ID | Source / provenance | Flow / EX | Diagram | AC IDs | Verification method |
|---|---|---|---|---|---|
| REQ-M1PUB-001 | S2 R11:398 + §4.5:197; S3 BR-MDP-009; S8 OD-1 ratified A — Confirmed (WIP seam implemented) | BF-4/7 | SEQ-001 | 001, 010 | Integration test |
| REQ-M1PUB-002 | S8 OD-2 ratified A; S5 lifecycle/outcome wave — Confirmed (implemented in WIP) | BF-8 | STATE-001 | 001 | Unit + integration test |
| REQ-M1PUB-003 | S5 host javadoc + `publicationFailed`; S8 OD-1 guard — Confirmed (implemented in WIP) | EX-01/02 | SEQ-001 | 002, 003 | Unit test |
| REQ-M1PUB-004 | S8 OD-3 ratified A + S7 A1/R2; S5 `applyStaged`/`policyFor`/`assemble` — Confirmed (implemented in WIP); amended by S10 (2026-12-24): declared label as provenance + deterministic facts | BF-5, AF-04 | SEQ-001 | 001, 005 | Integration test + inspection |
| REQ-M1PUB-005 | S8 OD-4 ratified A; S5 Request :98–100 — Confirmed (implemented in WIP); survives S10 as declared-label hygiene | BF-1, EX-03 | N/A (construction-time rejection, no interaction) | 004 | Unit test |
| REQ-M1PUB-006 | S3 BR-MDP-008; S5 validator — Confirmed (inherited machinery); amended by S10 (2026-12-24): rights-resolution clause retired | BF-6, EX-05 | SEQ-001 | 005 | Integration test |
| REQ-M1PUB-007 | S5 publisher calendar checks; S2 2.1 interaction — Confirmed (inherited machinery) | EX-04 | SEQ-001 | 006 | Integration test |
| REQ-M1PUB-008 | S3 BR-MDP-008/`EX-MDP-04`; S5 validator — Confirmed (inherited machinery) | EX-05 | SEQ-002 | 005 | Integration test |
| REQ-M1PUB-009 | S2 T13:481; S3 EX-MDP-04; S5 inspection routing — Confirmed (inherited machinery; TP-M1 pins planned) | AF-02/03, EX-06 | SEQ-002 | 007, 008, 009 | Fault-injection test |
| REQ-M1PUB-010 | S2 R12:399 + T14:482 — Confirmed (seam-level; full enforcement EP-02) | BF-9 | STATE-001 | 011 | Integration test |
| REQ-M1PUB-011 | S2 R13:400 + T14:482 — Confirmed (seam-level; full enforcement EP-02) | EX-07 | N/A (gate denial, no new interaction) | 012 | Fault-injection test |
| REQ-M1PUB-012 | S8 fold-in F1 — Confirmed ruling, **implementation pending**; amended by S10: era prefix v3 at both sites, window-free rights fields | BF-7 | N/A (digest construction) | 013, 015 | Unit test (planned) |
| REQ-M1PUB-013 | S8 fold-in F1 — Confirmed ruling, **implementation pending**; amended by S10 (era v3) | BF-7 | N/A | 015 | Unit test (planned) |
| REQ-M1PUB-014 | S8 fold-in F2 — Confirmed ruling, **implementation pending** | EX-10 | N/A (decoder behavior) | 014 | Unit test (planned) |
| REQ-M1PUB-015 | S2 §4.5:197; S8 fold-in F5 — Confirmed (behavior inherited from digest comparison; operator sentence → README.md) | EX-08/09 | N/A | 013, 017 | Integration test + inspection |
| REQ-M1PUB-016 | S2 R07:394; S8 fold-in F4 — Confirmed ruling, **implementation pending** | EX-08 | N/A | 013 | Integration test (planned) |
| REQ-M1PUB-017 | S2 G2:574 + S1 exit; S8 OD-5 ratified A — Confirmed | BF-10 | N/A (recording step) | 016 | Demonstration + evidence document |

NFR coverage: NFR-001 → REQ-012/013 (AC-015); NFR-002 → §2.3 minimum guarantee + NFR-004 (AC-016 sanitized evidence); NFR-003 → architecture checks in the full verify; NFR-004 → global constraints (AC-016); NFR-005 → EX matrix + pin convention (AC-002/003/007/008).

Baseline cross-references: T13 (publication half) → AC-001/007/008/009/010; T14 → AC-011/012 (seam-level; full reader enforcement = EP-M1PUB-02); T12 → boundary B4 (2.5-owned); `TP-M1-R07` → AC-005/006/013; `TP-M1-R11` → AC-001; `TP-M1-R12/R13` → AC-011/012; master §4.5 pipeline → AC-001/017; G2 line 574 → AC-016 (synthetic checklist; G2 stays PENDING); EP-M1STP-01 (2.4) → this specification consumes the staged generation at its trigger.

## 11. Quality gate

| Check | Result |
|---|---|
| Structure: use case core + supplemental sections | PASS |
| Unique IDs; no orphan references; every REQ has source, provenance, and a verification method | PASS (self-audit 2026-12-23; the operator's post-draft codebase-comparison pass follows separately) |
| Provenance discipline: Confirmed vs pending-implementation distinct; nothing proposed stated as binding | PASS — REQ-M1PUB-012/013/014/016 labeled "implementation pending" (fold-in rulings ratified 2026-12-23); B3 recorded as direction, then **RATIFIED** by the 2026-12-24 removal ruling (S10) — amendments absorbed in §1.3/§1.6/§2/§4/§6/§7/§8/§9/§10 |
| Existing-test citations resolve to real tests | PASS — post-draft codebase comparison pass executed 2026-12-23: all cited tests, line anchors (TpM1Acquisition :55/:64/:98–100; digest/payload prefix sites; CoverageAssessment :13; wiring-test methods), master-spec/plan line references (:8, :115, :147, :167–173, :183–197, :394–400, :481–482, :574), D4 pin names, and surefire counts (4/4 @16:25, 19/19 @16:28) verified against the working tree; 8 wording/status findings (0 Critical, 0 High) found and fixed — no repeat pass required per the operator's rule |
| Diagrams agree with textual flows | PASS (structural review); Mermaid rendering NOT VERIFIED |
| Fold-in coverage: F1–F5 each mapped to a requirement + AC | PASS — F1 → REQ-012/013 + AC-015; F2 → REQ-014 + AC-014; F3 → the digest-javadoc sentence (implementation detail, referenced not duplicated — the five-key `CanonicalM1` manifest is unchanged); F4 → REQ-016 + AC-013; F5 → REQ-015 + EX-09 (operator sentence → README.md) |
| OD ratifications absorbed | PASS — OD-1..OD-5 (all Option A) each map to a requirement: OD-1 → REQ-001/trigger; OD-2 → REQ-002; OD-3 → REQ-004/BR-08/AF-04; OD-4 → REQ-005/BR-06; OD-5 → REQ-017/B1 |
| Ledger rulings absorbed (nothing depends on gitignored local state) | PASS — A1 → REQ-004/§8; R1b → §1.3/§8 per-call construction; R2 → §8 profile identity; R3 → already implemented in WIP (`TpM1AcquisitionHostAggregateWiringTest.publishedOutcomeCarriesAggregateParityDigest` :112 wires the publication seam, asserts PUBLISHED + `publishedDatasetId`, retains the parity pin); POC rights caveat → superseded by S10 (§8 post-ruling rights evidence; EP-01 prerequisites amended) |
| Full-reactor verification | N/A for a specification document; the wave's gates are in the plan |
| Open decisions | None — OD-1..OD-5 ratified; F1–F5 ruled; wave shape settled (single commit, reviewer gate, four landing records) |
| Rights-ceremony-removal wave anchor re-verification | PASS — spec-audit-plan Step 2 pass executed 2026-12-24 (branch `tp-m1-rights-ceremony-removal`): every anchor in SPEC-M1-PUB-001, SPEC-M1-LCG-001, and SPEC-M1-GAP-001 re-verified against the working tree — S1–S10 sources, §8 contracts (including the `SnapshotPublisher`/`StagedDataset` signatures and the evidence-JSON key list), §9 AC/wiring anchors, master-spec R07/R11/R12/R13/T13/T14/§4.3:167–173/§4.5:183–197/gate:8, plan :115/:147/:177, Staging-Parity :173, all 8 S6 pins plus both `incompleteEvidenceCases` sources (`TimescaleSnapshotPublicationTest`: 12 cases at re-verification — 7 standalone + 12 parameterized = the then-19/19 surefire count; the wave retires one case → 11 cases / 18 tests. `TpM1PublicationIntegrationTest`: 6 cases at re-verification, reduced to 2 by the wave as the rights-defect cases retired by S10), `CollectionOutcome` 8 components, and the wave file inventory. 8 Low findings (0 Critical, 0 High), all fixed in spec: S5 historical-snapshot drift clarified (v1→v2, five→six fields, sentinel relocation, uncommitted-WIP framing — S5/S6/§0 plan row/§9 legend), `characters()`-vs-SQL layer conflation corrected (S10 row, LCG rights section, ruling doc), wiring anchors :246/:293 → :252/:300 (resolver-wave shift), §8 digest field list now includes `account`, §11 observations (b)/(c) reworded to remove the internal contradiction. Step 4 gate: PASS — no repeat cycle. New wave edit target recorded: `PublicationDigestEraTest:51` asserts the v2 prefix and must move to v3 alongside both prefix sites. |

Known working-tree observations carried into the post-draft pass (recorded here so they are not mistaken for spec drift; snapshot of the 2026-12-23 pre-landing tree — F1/F2 landed in 9710014 with digest era v2 at both sites, and the S10 ruling supersedes era v2 with **v3**: no digest string of any era is frozen in the repository): (a) `PublicationPayloads.EVIDENCE_PREFIX` (:14) is declared but currently unused within that file — the F1 fold-in must either consume it or remove it at both prefix sites; (b) [pre-landing; superseded by F1] `PublicationContentDigest` hashed five coverage fields with the v1 prefix — landed in 9710014 as six coverage fields at era v2, now superseded by S10 era v3; (c) [pre-landing; superseded by F2] `SnapshotJsonFields` hardcoded `0L` at both halt sites — landed in 9710014 as decode-time `documentedHalt`/`documented_halt_minutes` reads with a pre-halt 0L fallback; (d) the committed 2.7 plan's Task 1 file list places `TpM1Acquisition.java` under `trading-market-data` while the file lives in `trading-app` — the superseded-plan banner covers this; (e) Steps 4–9 artifacts (integration, fault-injection, gate-adjacency, regression, evidence record) are planned, not yet on disk.

This draft makes no stakeholder-approval claim. Structural validity is not semantic proof.