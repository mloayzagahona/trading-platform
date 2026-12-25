# Trading Platform M1 Licensed Certified Generation — UML + EARS Specification

`SPEC-M1-LCG-001` v0.1 **DRAFT** — amended 2026-12-24 (rights-ceremony removal ruling, S10). This specification formalizes the gated follow-up `EP-M1PUB-01` (SPEC-M1-PUB-001 §6): the work that produces the **licensed certified generation** and evaluates the **G2 flip**. It originally had two parts: (1) the **authoritative rights resolver with real validity windows** (Part 1) — **RETIRED in full by the 2026-12-24 maintainer ruling (S10)**; and (2) the **licensed run** (full-window acquisition → publication → G2 evidence), an operator-gated procedure that this specification does **not** execute (Part 2) — the sole surviving scope, together with the G2-flip evaluation obligation. Post-S10, rights evidence at publication is the declared rights reference label plus deterministic in-code facts (`source = "massive"`, account from the request/scope) per `SPEC-M1-PUB-001` §8 as amended by S10 — no resolver, no manifest, no validity windows anywhere in publication. Status: G2 **PASS** — flipped 2026-12-25 by maintainer ruling on the executed licensed certified generation (dataset `21662925-dca5-4ce8-b615-ae94bebad7b4`; [evidence](../../docs/plans/2026-12-25-tp-m1-g2-certified-snapshot-evidence.md)); OD-M1LCG-01 (the coverage route) was RATIFIED 2026-12-23 — route (a), gap-fill-merged mixed-source dataset — and the `BR-M1LCG-04` ratification precondition was satisfied (gap-fill OD-1 and OD-4 were ratified 2026-12-24); the executed operator-gated licensed run held every G2 criterion on 2026-12-25. Approval of this draft does not certify a licensed snapshot, flip G2, or authorize a licensed run.

## 0. Document metadata

| Field | Value |
| --- | --- |
| Specification ID | `SPEC-M1-LCG-001` |
| Version | v0.1 |
| Status | DRAFT (codebase-audited 2026-12-23 — spec-audit-plan pipeline, System Architect role; anchors re-verified against the post-change tree; amended 2026-12-24 — rights-ceremony removal ruling, S10: Part 1 (the resolver obligation) retired, Part 2 (the licensed run + G2 evaluation) survives) |
| Supersedes | nothing; complements `SPEC-M1-PUB-001` v0.1 (task 2.7 publication) |
| Gate target | G2 — Certified snapshot (master plan `docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md` :48; master M1 spec `specifications/Platform/TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md` :574) |

### 0.1 Sources

| ID | Source | Used for |
| --- | --- | --- |
| S1 | `SPEC-M1-PUB-001` v0.1 — `EP-M1PUB-01` (licensed certified generation, gated follow-up), `B2` (gated follow-up prerequisites), `§0 S7` (POC rights-lookup self-consistency caveat: "an authoritative rights resolver with real windows is required before any licensed publication") | The three run prerequisites (the resolver obligation this source fed is RETIRED by S10; the S7 caveat is superseded by SPEC-M1-PUB-001 §0 S10) |
| S2 | Master M1 spec :574 (G2 criteria) and master plan :48 (G2 row) | The G2 flip evaluation target |
| S3 | `docs/plans/2026-12-23-tp-m1.2-task-2.7-publication-evidence.md` Step 8 (G2 checklist synthetically proven; synthetic pinned PUBLISHED generation dataset `bbbb…b01`/`tp-m1`; gated licensed follow-up recorded, not executed; G2 stays PENDING) | Current state; the synthetic path (preservation survives S10 as a constraint on the removal wave, BR-M1LCG-03) |
| S4 | Operator licensing ruling 2026-12-23, reading (a) confirmed: licensing provisionally approved for now; the real-data batch test is the immediate follow-up run under the 2.2 pattern; "the licensing/acquisition concept will be removed" (`B3`/`EP-M1PUB-03`) recorded as direction, not requirement | The per-run authorization posture and the B3 boundary sentence — the removal direction recorded here was RATIFIED and executed on 2026-12-24 (S10) |
| S5 | `SPEC-M1-GAP-001` v0.1 — `BR-M1GAP-07` (filled dataset claims no G2 eligibility), `REQ-M1GAP-017` (Confirmed — OD-1 ratified 2026-12-24), `OD-1` (R28 baseline alignment, ratified 2026-12-24), `OD-4` (mixed-source eligibility, ratified 2026-12-24), `OD-5` (gap-fill landing authorization, ratified 2026-12-24) | The eligibility decision (OD-4, ratified 2026-12-24) and the G2-eligibility boundary |
| S6 | Codebase anchors verified on disk 2026-12-23 (see §0.2) | The pre-removal enforcement surface (historical — retired by S10) and the reuse/preservation rules |
| S7 | Task 2.3 warmup readiness (extends to `2026-09-28`); task 2.2 licensed-run pattern (env-file API key, one attempt, sanitized evidence) | The run prerequisites |
| S8 | Nov 11–12 licensed-window disposition CLOSED as resolved-by-gap-fill (120+60 rows verified; maintainer ruling 2026-12-23); it never authorized a licensed run by itself | The coverage-route open decision context |
| S9 | Operator non-negotiables (2026-12-23): exactly one commit; Maven tests passing and code formatted before the commit; think before coding, simplicity first, surgical changes, TDD first (goal-oriented execution) | Plan/execution constraints (carried into the plan, recorded here for provenance) |
| S10 | Maintainer rights-ceremony removal ruling 2026-12-24 (verbatim: "if I have an API key, we are allowed to use it, this says everything... CAN we stored? yes we can... This is bullshit we have added and we need to remove it") + the settled decisions: full removal wave; rights window fields stripped from the content digest and evidence JSON (era v2→v3 at both prefix sites); V009 drops `rights_valid_from`/`rights_valid_until`; the entitlement-evidence model retired in the same wave; `OriginRevocationGate` (origin + revocation only) replaces the retired entitlement gate; the declared rights reference label survives as request-invariant label hygiene; `SnapshotMetadata.rightsValidFrom/Until` kept as capture-side provenance; the ruling alone grounds the change | Retires Part 1 (REQ-M1LCG-001..007 and the resolver machinery) of this specification; Part 2 (the licensed run, REQ-M1LCG-010/011) and the G2 evaluation survive |

### 0.2 Verified codebase anchors (S6 detail)

> **S10 note (2026-12-24):** these anchors snapshot the 2026-12-23 tree, *before* the rights-ceremony removal wave landed. Anchors describing resolver machinery (the `rightsResolver` constructor parameter, the validator `rightsLookup` branch, the five-component `PublicationEvidence.Rights`, the manifest-backed tests) record the pre-S10 state and are retired by the ruling; the anchor describing the request-invariant blank-`rightsReference` rejection survives as label hygiene.

| Anchor | On-disk fact (verified 2026-12-23) |
| --- | --- |
| `trading-app/.../marketdata/TpM1PublicationEvidence.java` | `PROFILE_ID = "tp-m1"`; the class takes a sixth constructor parameter `Function<String, Optional<PublicationEvidence.Rights>> rightsResolver` injected by composition (production supplies the manifest-backed resolver; synthetic tests inject a stub); there is no `SOURCE` or `RIGHTS_VALID_UNTIL` sentinel; `applyStaged` publishes through the existing publisher and maps any failure to `publicationFailed` (`PUBLICATION_INVALID`, `"Publication failed"`). The class javadoc states the rights resolver is injected at composition, with production supplying the authoritative manifest-backed resolver. |
| `trading-app/.../marketdata/PublicationRequestValidator.java` | `validate(...)` applies `rightsLookup.apply(evidence.rightsReference())`; empty → `MD_SNAPSHOT_INVALID` "rights evidence missing"; lookup `RuntimeException` → "rights evidence unavailable"; then rejects when `reference`/`source`/`account` mismatch, `source`/`account` blank, `now.isBefore(rights.validFrom())`, `!now.isBefore(rights.validUntil())`, or scope source/account mismatch → "rights evidence invalid". Window is `[validFrom, validUntil)` against `clock.instant()` (the injected composition `Clock`); V006 `publish_snapshot` checks the same window against database `now()` (see §8 / INV-M1LCG-01). **The validator already enforces real windows — it is reused, not changed.** |
| `trading-core/.../marketdata/PublicationEvidence.java:50` | `public record Rights(String reference, String source, String account, Instant validFrom, Instant validUntil)` — five components, all `requireNonNull`. (Distinct from `MarketDataMetadata.Rights` at :118, a three-component manifest identity — not the publication rights type.) |
| `trading-app/.../marketdata/TimescaleSnapshotPublisher.java` | Holds `Function<String, Optional<PublicationEvidence.Rights>> rightsLookup`; the TP-M1 publisher is constructed **per publish call** (R1b ruling: run-scoped validator inputs cannot be a startup bean). |
| `trading-app/.../marketdata/SnapshotComposition.java:23` and `trading-app/.../SnapshotProfileConfiguration.java:85` | The D4/TimescaleDB-profile publisher path takes `rightsLookup` from the host-supplied `SnapshotComposition` (with `failClosed()`). That path's lookup is **already host-supplied** — out of scope; this specification scopes the resolver to the TP-M1 path. |
| `trading-app/src/test/.../TpM1PublicationIntegrationTest.java:149, :980, :1263` | `syntheticGenerationPublishesToPinnedPublishedState` (:149) is the synthetic pinned PUBLISHED generation test (S3); `expiredRightsLookup()` (:980) is an out-of-window matrix case (a lookup whose `tp-m1-expired-rights` entry carries a window that closed before now); `rightsLookup()` (:1263) is the synthetic harness lookup. Fail-closed cases: `unknownRightsReferenceFailsClosedWithoutPublication` (:507), `resolverFailureFailsClosedWithoutPublication` (:568), manifest-backed expired (`manifestBackedExpiredRightsFailsClosedWithoutPublication`, :626), manifest-backed valid (`manifestBackedValidRightsPublishesToPinnedPublishedState`, :700), and publisher-level `incompleteEvidenceRejectsBeforeTransaction` (:835) including `notYetValidRightsLookup()` (:1004) and `throwingRightsLookup()` (:1028). |
| `trading-app/.../marketdata/TpM1Acquisition.java:55–103` | `Request` record carries `account`, `metadataAsOf`, `rightsReference` (plus datasetId/calendar/attempt fields); the compact constructor rejects a blank `rightsReference` at :99–100 (`IllegalArgumentException` naming `rightsReference`) — **request-invariant rejection, before any host or publication work** (SPEC-M1-PUB-001 REQ-M1PUB-005 / EX-M1PUB-03; BR-M1PUB-06 single enforcement at the request). |

### 0.3 Assumptions

- A1: The TP-M1 publication path (staging → parity → coverage → publication) is implemented and verified synthetically (task 2.7, commit `9710014`); this specification adds no new publication machinery.
- A2: **RETIRED by S10 (2026-12-24).** (Original assumption: "Authoritative" means the resolver consults a source of truth independent of the acquisition request — it does not echo the request's own reference with a far-future window; the POC lambda is self-consistent by construction and **cannot fail the window check**; the authoritative resolver must be able to fail.) Post-ruling there is no rights resolution behind the declared label, so the self-consistency concern is moot.
- A3: The D4/TimescaleDB-profile publisher path (`SnapshotComposition.rightsLookup`) is host-supplied and out of scope; only the TP-M1 path's hard-coded lambda is in scope.

### 0.4 Open decisions

| ID | Decision | Owner | Status |
| --- | --- | --- | --- |
| OD-M1LCG-01 | **Coverage route for the certified generation.** The licensed Massive acquisition is missing the Nov 11–12 minutes (180 scheduled-open minutes: Nov 11 = 120, Nov 12 = 60), so a fresh Massive-only full-window acquisition still ends `MD_COVERAGE_UNRESOLVED` (the coverage gate blocks canonicalization/staging on unresolved relevant gaps) and cannot yield a zero-unresolved-gap certified generation. The only data-complete route runs through the Databento gap-fill, which per `BR-M1GAP-07`/`REQ-M1GAP-017` (Confirmed — OD-1 ratified 2026-12-24) makes **no** G2-eligibility/certification claim until the maintainer rules. Candidate routes: (a) certified generation = gap-fill-merged mixed-source dataset, requiring gap-fill OD-1/OD-4 ratification **before** G2 (this would correct the 2.7 evidence doc's "before TP-M1.5" positioning of OD-4); (b) certified generation = Massive-only with the 180 minutes documented as a `DOCUMENTED_HALT` (task 2.6 mechanism) — requires confirming halt documentation is acceptable for minutes missing from the licensed source; (c) G2 remains unreachable until the gap is resolved. | Maintainer | **RATIFIED 2026-12-23 — route (a): certified generation = gap-fill-merged mixed-source dataset; the `BR-M1LCG-04` precondition completed 2026-12-24 (gap-fill OD-1 and OD-4 ratified), so G2 awaits only the executed gated licensed run** |
| OD-M1LCG-02 | Authoritative rights source mechanism (operator-maintained rights manifest mirroring the calendar U2 provenance pattern vs. a vendor entitlement query). | Plan (design) | **SUPERSEDED by the 2026-12-24 ruling (S10):** the rights manifest/resolver mechanism is retired — there is no mechanism left to design. See EP-M1LCG-01 |

## 1. Use Case Definition

### 1.1 Name and Brief Description

**UC-M1LCG-001 — Produce the licensed certified generation and evaluate the G2 flip (gated).** The operator authorizes a licensed run under the 2.2 licensed-run pattern (env-file API key, one attempt, sanitized evidence); the Trading Platform acquires the full window (warmup readiness extending to 2026-09-28), resolves November-window coverage per the ratified route, and publishes the certified generation through the existing TP-M1 path — where the operator-supplied rights reference flows through as a **declared label with deterministic in-code facts** (`source = "massive"`, account from the request/scope) per `SPEC-M1-PUB-001` §8 as amended by S10, with no resolver, no manifest, and no validity-window gate; the G2 flip is evaluated against master M1 spec :574 and recorded. Part 1 (the authoritative rights resolver) was a normative code obligation but is **RETIRED in full by the 2026-12-24 ruling (S10)**. Part 2 (the run) is an operator-gated procedure this specification does not execute — it is the sole surviving scope.

### 1.2 Primary Actor

**Operator** — supplies the per-run authorization and the rights reference; executes the licensed run under the 2.2 pattern (env-file API key, one attempt, sanitized evidence).

### 1.3 Supporting Actors

- **Maintainer** — ratifies OD-M1LCG-01 (coverage route); records the G2 flip decision.
- **Massive vendor API** — licensed historical acquisition (full window).
- ~~**Authoritative rights source**~~ — RETIRED by S10 (2026-12-24): no independent rights source sits behind the declared label (mechanism question OD-M1LCG-02 superseded).

### 1.4 System Boundary

Inside: the TP-M1 publication seam's declared-label rights handling at publication (`TpM1PublicationEvidence` seam → `TimescaleSnapshotPublisher` → `PublicationRequestValidator` — label hygiene plus deterministic in-code facts per S10; the authoritative rights resolver is retired), and (gated) the licensed run's acquisition → staging → parity → coverage → publication flow. Outside: the D4/TimescaleDB-profile publisher path (host-supplied `SnapshotComposition.rightsLookup`), the Databento gap-fill mechanism, TP-M1.5 baseline run, broker/paper/live trading, and any actual licensed network run.

### 1.5 Trigger

Part 1 (retired by S10): the TP-M1 publication seam assembles generation evidence in the production composition (existing trigger; the resolver that was to replace the self-consistent lambda is retired — the declared label flows through without external validation). Part 2: a per-run operator authorization recorded under the 2.2 pattern.

### 1.6 In Scope / Out of Scope

**In scope (post-S10):** the G2-flip evaluation and evidence-recording obligation; recording of the coverage-route open decision. ~~the authoritative rights resolver (real windows, fail-closed, synthetic-preserving, validator enforcement reused)~~ — RETIRED by the 2026-12-24 ruling (S10); the synthetic path's preservation survives as a constraint on the removal wave (BR-M1LCG-03).

**Out of scope:** executing a licensed run (operator-gated; requires separate explicit authorization); the gap-fill landing (gap-fill OD-5); mixed-source eligibility ruling (gap-fill OD-4, owner maintainer); TP-M1.5; any new publication/staging/parity/coverage machinery (all implemented in 2.1–2.7); resolver mechanism design (retired by S10 — nothing left to design, EP-M1LCG-01 superseded).

### 1.7 Dependencies

- Task 2.7 publication path (commit `9710014`) — the publication machinery the resolver feeds.
- Task 2.3 warmup readiness (`2026-09-28`) and task 2.2 licensed-run pattern — run prerequisites (S7).
- `SPEC-M1-GAP-001` OD-4 — the eligibility decision (S5, S8; OD-1 ratified 2026-12-24; OD-4 ratified 2026-12-24).
- ADR-0001 module boundaries (core JDK-only; Spring composition in `trading-app`) and ADR-0003 module topology (`trading-app` composes; contracts shared through `trading-core`).

## 2. Flow of Events

### 2.1 Basic Flow — normative requirements

Each numbered step indexes a requirement; the atomic EARS list below is the single normative statement.

> **S10 amendment (2026-12-24):** numbered steps 1–6 and atomic requirements REQ-M1LCG-001..007 are **RETIRED** — the authoritative-resolver obligation and its validation/enforcement clauses are removed by the ruling. The declared rights reference label flows through as label hygiene with deterministic in-code facts (`source = "massive"`, account from the request/scope) per `SPEC-M1-PUB-001` §8 as amended by S10. Synthetic-path preservation survives as a constraint on the removal wave (BR-M1LCG-03). Steps 7–8 / REQ-M1LCG-010/011 (the gated licensed run and the G2 evaluation) survive unchanged.

1. [REQ-M1LCG-001] Authoritative rights resolution returning real validity windows from a source independent of the acquisition request — never a request echo with a far-future sentinel. See SEQ-M1LCG-001.
2. [REQ-M1LCG-002] Unresolvable reference → reject publication with `MD_SNAPSHOT_INVALID` "rights evidence missing" and produce no publication artifact.
3. [REQ-M1LCG-003] Window mismatch or reference/source/account scope mismatch → reject publication with `MD_SNAPSHOT_INVALID` "rights evidence invalid".
4. [REQ-M1LCG-004] Resolver failure → reject publication with `MD_SNAPSHOT_INVALID` "rights evidence unavailable" and produce no publication artifact.
5. [REQ-M1LCG-005] Synthetic verification preserves the synthetic pinned PUBLISHED generation path; the resolver is injectable through the publication seam.
6. [REQ-M1LCG-006] Rights window, scope, and reference consistency enforced only at the single existing publication request validator.
7. [REQ-M1LCG-010] Licensed run under the 2.2 pattern resolves November-window coverage per the ratified route (OD-M1LCG-01); unratified → no G2-eligibility claim. *(Operator-gated; not executed by this specification.)*
8. [REQ-M1LCG-011] Record the G2-flip evaluation against master plan :48 / master M1 spec :574; G2 remains PENDING until all G2 criteria hold on the licensed certified generation and OD-M1LCG-01 is ratified.

#### Stated requirement text (atomic EARS obligations)

- **REQ-M1LCG-001** (event-driven, **RETIRED — S10**): WHEN the TP-M1 publication seam assembles generation evidence in the production composition, the Trading Platform shall resolve the operator-supplied rights reference through an authoritative rights resolver that returns real validity windows from a source of truth independent of the acquisition request, and shall not resolve it by echoing the request reference with a far-future sentinel. *(Provenance: S1 EP-M1PUB-01/B2/§0 S7; S6 sentinel lambda + javadoc; A2.)*
- **REQ-M1LCG-002** (unwanted behavior, **RETIRED — S10**): IF the authoritative resolver returns no rights for the rights reference, THEN the Trading Platform shall reject publication with `MD_SNAPSHOT_INVALID` "rights evidence missing" and produce no publication artifact. *(Provenance: S6 validator empty-lookup branch; S1 B2.)*
- **REQ-M1LCG-003** (unwanted behavior, **RETIRED — S10**): IF the resolved rights window does not cover the publication clock instant (`now` before `validFrom`, or `now` not before `validUntil`), or the reference/source/account do not match the evidence and the scope's source/account, THEN the Trading Platform shall reject publication with `MD_SNAPSHOT_INVALID` "rights evidence invalid". *(Provenance: S6 validator window + scope checks; INV-M1LCG-01.)*
- **REQ-M1LCG-004** (unwanted behavior, **RETIRED — S10**): IF the authoritative resolver fails, THEN the Trading Platform shall reject publication with `MD_SNAPSHOT_INVALID` "rights evidence unavailable" and produce no publication artifact. *(Provenance: S6 validator RuntimeException branch; S1 B2.)*
- **REQ-M1LCG-005** (state-driven, **RETIRED — S10** — the synthetic-pin preservation it carried survives as BR-M1LCG-03): WHILE the TP-M1 path is composed for synthetic verification, the Trading Platform shall preserve the synthetic pinned PUBLISHED generation behavior — the rights resolver shall be injectable through the publication seam so `syntheticGenerationPublishesToPinnedPublishedState` and the other 2.7 pins remain green, and the authoritative resolver shall be supplied by the production composition. *(Provenance: S3; S6 R1b + test anchors.)*
- **REQ-M1LCG-006** (ubiquitous, **RETIRED — S10**): The Trading Platform shall enforce rights window, scope, and reference consistency at the single existing `PublicationRequestValidator` and shall not duplicate that enforcement in the resolver. *(Provenance: S6 validator; S1 BR-M1PUB-06 single-enforcement analog.)*
- **REQ-M1LCG-007** (optional feature, ~~**Proposed — not binding**~~, **RETIRED — S10**): WHERE the authoritative rights source is a pinned operator-maintained manifest, the Trading Platform shall record its provenance (pinning/digest) mirroring the calendar U2 pattern. *(Provenance: OD-M1LCG-02 design direction; mechanism owned by the plan, EP-M1LCG-01.)*
- **REQ-M1LCG-010** (event-driven, **operator-gated**): WHEN per-run operator authorization is recorded under the 2.2 pattern, the licensed run shall resolve November-window coverage per the ratified route (OD-M1LCG-01); IF OD-M1LCG-01 is unratified, THEN the Trading Platform shall make no G2-eligibility claim and shall record G2 PENDING. *(Provenance: S1 EP-M1PUB-01; S5 BR-M1GAP-07; S8.)*
- **REQ-M1LCG-011** (ubiquitous): The Trading Platform evidence shall record the G2-flip evaluation against master plan :48 / master M1 spec :574; G2 shall remain PENDING until all G2 criteria hold on the licensed certified generation and OD-M1LCG-01 is ratified. *(Provenance: S2; S3.)*

#### SEQ-M1LCG-001 — Rights resolution at publication (TP-M1 path)

> **RETIRED by S10 (2026-12-24):** the resolver participant, the `rightsLookup` validation branch, and the rights window/scope alt-branches no longer exist — publication validates profile, STORE, readiness, plan, and lineage only (see `SPEC-M1-PUB-001` SEQ-M1PUB-001 as amended by S10). The diagram is retained as the historical pre-S10 record.

```mermaid
sequenceDiagram
    participant Host as TpM1AcquisitionHost (run-scoped)
    participant PE as TpM1PublicationEvidence.applyStaged
    participant R as AuthoritativeRightsResolver
    participant P as TimescaleSnapshotPublisher
    participant V as PublicationRequestValidator
    participant DB as TimescaleDB (dataset_current)

    Host->>PE: applyStaged(request, staged, plan)
    PE->>P: publish(PROFILE_ID, dataset, evidence)
    Note over PE: rights lookup built from the<br/>authoritative resolver (production composition)
    P->>V: validate(profileId, staged, evidence, access, ..., rightsLookup, clock)
    V->>R: rightsLookup.apply(evidence.rightsReference())
    alt resolved present and window covers clock
        R-->>V: Rights(reference, source, account, validFrom, validUntil)
        V->>V: reference/source/account match, scope match,<br/>now in [validFrom, validUntil)
        V-->>P: Validated(scope, rights)
        P->>DB: atomic publication + pointer update
        P-->>PE: DatasetId (PUBLISHED)
    else reference unresolvable
        R-->>V: empty Optional
        V-->>P: MD_SNAPSHOT_INVALID "rights evidence missing"
        P-->>PE: publication failure (fail closed)
    else window/scope/reference mismatch
        R-->>V: Rights with stale or mismatched window
        V-->>P: MD_SNAPSHOT_INVALID "rights evidence invalid"
        P-->>PE: publication failure (fail closed)
    else resolver failure
        R-->>V: throws
        V-->>P: MD_SNAPSHOT_INVALID "rights evidence unavailable"
        P-->>PE: publication failure (fail closed)
    end
```

### 2.2 Alternative Flows

- AF-M1LCG-01 (synthetic path preserved — **mechanism retired by S10, preservation survives as BR-M1LCG-03**): ~~WHEN the TP-M1 path is composed for synthetic verification, the resolver is injectable through the publication seam and the synthetic harness supplies its own lookup~~ — the injectable rights lookup no longer exists post-S10; `syntheticGenerationPublishesToPinnedPublishedState` and the 2.7 pins must stay green under the post-S10 contract (REQ-M1LCG-005 retired). Branch point: composition (synthetic harness vs. production).
- AF-M1LCG-02 (expired and not-yet-valid windows): **RETIRED by S10** — the out-of-window rejection and every manifest-backed resolver case (`expiredRightsLookup()`, `notYetValidRightsLookup`, `manifestBackedExpiredRightsFailsClosedWithoutPublication`, `manifestBackedValidRightsPublishesToPinnedPublishedState`) disappear with the rights windows and the manifest (REQ-M1LCG-003/001, AC-M1LCG-003/001 retired).

### 2.3 Unwanted Behavior / Exception Flows

All fail closed under `MD_SNAPSHOT_INVALID` at the validator/publisher with sanitized reasons; the publication produces no artifact and makes no pointer change, and committed staging and parity evidence are retained (existing `publicationFailed` behavior). At the TP-M1 host seam the outcome is `PUBLICATION_INVALID` with the fixed sanitized reason `Publication failed`.

- EX-M1LCG-01 (**RETIRED — S10**): unresolvable reference → the Trading Platform rejects with "rights evidence missing" (REQ-M1LCG-002 retired; the declared label requires no external resolution).
- EX-M1LCG-02 (**RETIRED — S10**): window mismatch (`now` before `validFrom`, or `now` not before `validUntil`) or reference/source/account/scope mismatch → the Trading Platform rejects with "rights evidence invalid" (REQ-M1LCG-003 retired; windows and scope-matching are gone from publication).
- EX-M1LCG-03 (**RETIRED — S10**): resolver throws → the Trading Platform rejects with "rights evidence unavailable" (REQ-M1LCG-004 retired; no resolver exists to fail).

Minimum guarantee for every exception: no publication artifact, no pointer change, staging/parity retained, sanitized evidence only (no credential, URL, path, or row-value leakage in the publication failure outcome or evidence record — the 2.2 pattern). ~~Startup configuration errors follow the manifest loader's fixed-reason diagnostic: the standard loader diagnostic may identify the configured file path, but it never contains manifest content or account values.~~ **RETIRED by S10** — the manifest loader no longer exists; the sanitization discipline for run evidence (2.2 pattern) survives.

### 2.4 Supplementary interaction diagrams

N/A — SEQ-M1LCG-001 covers the material interaction; the run flow (REQ-M1LCG-010/011) is operator-gated and modeled as actor steps + evidence obligations, not a new system diagram.

## 3. Special Requirements

- SR-1 (security/compliance): **RETIRED by S10 (2026-12-24)** — no rights resolution exists that could fail closed; the declared label requires no external validation. (Original: rights resolution fails closed at every ambiguous state (missing, expired, not-yet-valid, mismatched, resolver failure); no fallback to a permissive window.)
- SR-2 (compliance): publication failure outcomes and run evidence records are sanitized — no credential, API key, URL, filesystem path, or row value appears in the publication failure outcome or evidence record (2.2 pattern; existing sanitizer discipline). ~~Startup configuration diagnostics for the rights manifest identify the configured file path through the standard `MarketDataInputException` diagnostic and a fixed reason, but never include manifest content or account values.~~ **RETIRED by S10** — the rights manifest no longer exists.
- SR-3 (module boundaries, confirmed via ADR-0001 and ADR-0003 module topology): trading-core stays JDK-only; per ADR-0003 module topology, `trading-app` composes and contracts are shared through `trading-core`; engines do not import each other's implementations. **Partially retired by S10:** ~~the resolver's production composition lives in `trading-app` (the Spring composition module)~~ and ~~the rights lookup is a functional seam (`Function<String, Optional<Rights>>`), **not** an ADR-0003 SPI~~ — the resolver and its seam no longer exist; the post-S10 replacement (`OriginRevocationGate`) follows the same ADR-0001/ADR-0003 placement rules. (ADR-0003's SPI section governs BarSource/analysis/strategy seams.)
- SR-4 (operator constraint, S9): the implementation is surgical and simple (TDD first, goal-oriented execution). Exactly one commit, with Maven tests passing and code formatted before it; see the plan's Global Constraints.
- SR-5 (determinism): **RETIRED by S10** — run-scoped rights resolution no longer exists; the R1b per-publish-call publisher-construction ruling applied to the rights validator inputs, which are gone. (Original: rights resolution at publication is run-scoped (per-publish-call publisher construction per R1b); no startup bean holds run-scoped validator inputs.)

## 4. Preconditions

**True preconditions (Part 1, code):** **RETIRED by S10** — Part 1 (the resolver) no longer exists. (Original: none beyond a compiling tree — the resolver is implementable and testable synthetically; the synthetic path is preserved by the seam.)

**True preconditions (Part 2, run — all required before a licensed run):**
- Per-run operator authorization recorded under the 2.2 pattern (no standing authorization).
- ~~The authoritative rights source populated with real validity windows for the run's rights reference (mechanism per OD-M1LCG-02).~~ **RETIRED by S10** — no rights source, no windows; the declared label is the entirety of rights evidence.
- The operator-supplied rights reference present on the acquisition request. A blank reference is rejected at the **request invariant, before any host or publication work** — `TpM1Acquisition.Request` compact constructor (:99–100, `IllegalArgumentException` naming `rightsReference`; SPEC-M1-PUB-001 REQ-M1PUB-005 / EX-M1PUB-03); BR-M1PUB-06 makes the request the single enforcement point and the publication seam does not duplicate it. Nothing is published, and there is no staging/parity to retain because the request cannot be constructed. **This invariant survives S10 as label hygiene** — the declared-label contract (`SPEC-M1-PUB-001` §8 as amended) and the downstream blank checks (SQL `NOT NULL` column constraint; Java `characters()` in `CsvSnapshotManifest`; SQL `COALESCE(btrim(...),'')=''`) continue to depend on a non-blank label.
- Warmup readiness extending to `2026-09-28` (task 2.3); local TimescaleDB migrated and ready.
- OD-M1LCG-01 (coverage route) ratified **before** any G2 claim (not before staging/parity — those are route-independent).

**Runtime-validated (NOT preconditions):** **RETIRED by S10** — no rights window or scope consistency is validated at publication (the validator checks profile, STORE, readiness, plan, and lineage), and V009 drops the `rights_valid_from`/`rights_valid_until` columns and their `now()`-window raises from the schema. (Original: the rights window and scope consistency are validated at publication by `PublicationRequestValidator` against the injected composition `Clock`, while V006 SQL checks the window against database `now()` — they must not be assumed as preconditions (S6).)

## 5. Postconditions

**Success (Part 2 run, gated):** a PUBLISHED licensed certified generation under the `dataset_current` pointer; the G2-flip evaluation recorded against master M1 spec :574; G2 flipped **only if** all G2 criteria hold and OD-M1LCG-01 is ratified — otherwise G2 is recorded as PENDING with the reason.

**Failure (any part):** fail closed under `MD_SNAPSHOT_INVALID` with a sanitized reason; no publication artifact; no pointer change; committed staging + parity evidence retained.

**Minimum guarantees:** ~~the production resolver never emits a request echo or a far-future sentinel window (the POC lambda is replaced on the production path)~~ — retired by S10 (no resolver exists); the synthetic path is unaffected (2.7 pins green under the post-S10 contract); the validator remains the single enforcement point for the surviving checks (profile, STORE, readiness, plan, lineage).

**Persistent effects:** ~~rights resolution is run-scoped (no startup bean); any adopted rights manifest is operator-maintained under the gitignored `data/licensed/` root with provenance discipline mirroring the pinned calendar (U2 pattern) — mechanism per OD-M1LCG-02, not binding. The manifest is loaded once at writer-composition startup; edits require a process restart.~~ **RETIRED by S10** — no run-scoped resolution, no rights manifest, no startup load. The only persistent artifacts of a licensed run are the G2-flip evaluation record and the published evidence itself.

## 6. Extension Points

- EP-M1LCG-01 — **Authoritative rights source mechanism** (~~Proposed, OD-M1LCG-02~~, **SUPERSEDED by the 2026-12-24 ruling, S10**): the mechanism question is retired — no rights manifest or resolver exists, so there is nothing left for a plan to design. (Original: an operator-maintained rights manifest mirroring the calendar U2 provenance pattern is the proposed direction; digest pinning (REQ-M1LCG-007) is not wired in composition; the plan owns the mechanism.)
- EP-M1LCG-02 — **Coverage-route resolution** (OD-M1LCG-01, RATIFIED 2026-12-23 — route (a) gap-fill-merged mixed-source): the certified generation's November-window coverage route; the `BR-M1LCG-04` precondition is satisfied (gap-fill OD-1 and OD-4 ratified 2026-12-24), so G2 awaits the executed gated licensed run. Requirements reference the ratified route generically (REQ-M1LCG-010).
- EP-M1LCG-03 — **Rights-concept removal** (direction per `SPEC-M1-PUB-001` B3/EP-03): **REALIZED — RATIFIED and executed by the 2026-12-24 ruling (S10).** The rights-bearing obligations herein (REQ-M1LCG-001..004, 006) are retired by that ruling, exactly as this extension point anticipated; the declared-label + deterministic-facts contract in `SPEC-M1-PUB-001` §8 as amended by S10 is the replacement. (Original: when a future removal task lands, the rights-bearing obligations herein are replaced by that task's design; nothing in this specification survives as a binding rights obligation beyond that point. Recorded as one direction sentence — not a requirement (S4).)

## 7. Business Rules and Invariants

| ID | Rule | Provenance |
| --- | --- | --- |
| BR-M1LCG-01 | **RETIRED — S10 (2026-12-24):** no authoritative rights resolution exists; the declared label is the sole rights evidence. (Original: Licensed rights resolution is **authoritative**: it consults a source of truth independent of the acquisition request; it never echoes the request reference with a far-future sentinel. The POC lambda is self-consistent by construction and cannot fail the window check; the authoritative resolver must be able to fail.) | Confirmed (S1 §0 S7; S6 sentinel lambda + javadoc; A2) — retired by S10 |
| BR-M1LCG-02 | **Partially retired — S10:** fail-closed-at-rights-states is retired (no rights states exist); the existing `PublicationRequestValidator` remains the single enforcement point, reused not duplicated, for the surviving checks (profile, STORE, readiness, plan, lineage). (Original: Fail closed at every ambiguous rights state; the existing `PublicationRequestValidator` is the single enforcement point and is reused, not duplicated.) | Confirmed (S1 B2; S6 validator; S1 BR-M1PUB-06 analog) — amended by S10 |
| BR-M1LCG-03 | **SURVIVES, reframed by S10:** the synthetic verification path must stay green through the removal wave — `syntheticGenerationPublishesToPinnedPublishedState` and the surviving 2.7 pins pass under the post-S10 contract. (Original: The synthetic verification path is preserved: the resolver is injectable through the publication seam so the 2.7 pins (`syntheticGenerationPublishesToPinnedPublishedState`, `expiredRightsLookup`) stay green — the injectable rights lookup is retired by S10.) | Confirmed (S3; S6 R1b + test anchors) — survives, amended by S10 |
| BR-M1LCG-04 | No G2 claim from a gap-filled mixed-source dataset until gap-fill OD-1/OD-4 are ratified (`BR-M1GAP-07`); the certified generation's coverage route is OD-M1LCG-01 and no requirement assumes a coverage route. | Confirmed (S5; S8) |
| BR-M1LCG-05 | **REALIZED — superseded by the 2026-12-24 ruling (S10):** the licensing/acquisition concept removal is ratified and executed; the rights-bearing obligations (REQ-M1LCG-001..004, 006) are retired, and the declared-label + deterministic-facts contract in `SPEC-M1-PUB-001` §8 as amended by S10 is the replacement. (Original: The licensing/acquisition concept removal (B3/EP-03) is direction, not requirement; rights-bearing obligations are provisional until a removal task defines the replacement.) | Confirmed (S4 reading (a); S1 B3) — realized by S10 |
| BR-M1LCG-06 | Per-run authorization: no standing authorization for a licensed run; each run is authorized separately under the 2.2 pattern. | Confirmed (S1 EP-M1PUB-01; S4) |
| INV-M1LCG-01 | **RETIRED — S10 (2026-12-24):** window semantics leave publication entirely — the validator no longer evaluates rights windows, and V009 drops the `rights_valid_from`/`rights_valid_until` columns and their `now()`-window raises. `SnapshotMetadata.rightsValidFrom/Until` survives only as capture-side provenance. (Original: The rights window is valid over `[validFrom, validUntil)`; `validFrom` inclusive, `validUntil` exclusive. `PublicationRequestValidator` evaluates it against the injected composition `Clock`, and V006 `publish_snapshot` checks the same window against database `now()`; the two clocks are assumed synchronized near boundaries.) | Confirmed (S6 validator: `now.isBefore(validFrom) || !now.isBefore(validUntil)` → invalid) — retired by S10 |
| INV-M1LCG-02 | **Amended — S10 (2026-12-24):** post-removal, `PublicationEvidence.Rights` is the three-component publication rights type (`reference, source, account`, all non-null) — the window components are retired; it remains distinct from `MarketDataMetadata.Rights` (three-component dataset manifest identity, capture-side, unchanged). (Original: five-component `reference, source, account, validFrom, validUntil`.) | Confirmed (S6 `PublicationEvidence.java:50`, `MarketDataMetadata.java:118`) — amended by S10 |

## 8. Domain and Interface Contracts

- **Rights reference (label hygiene — survives S10):** operator-supplied per run on the acquisition request (sibling of account/datasetId); format is an operator reference convention recorded as G1 (for example `MASSIVE-TOS-2026-11-24/2026-11-03`). ~~the validator checks non-blank equality against the resolved `Rights.reference`, not a format~~ — no external validation of the label exists post-S10; the label flows through as declared evidence. Blank is rejected at the request invariant (`TpM1Acquisition.Request:99–100`; see §4), which survives as the sole enforcement.
- **Resolver contract (logical, implementation-independent):** **RETIRED — S10 (2026-12-24)** — no resolver exists; the `rightsReference → Optional<Rights>` seam and its fail-closed branches (EX-M1LCG-01..03) are retired with it. (Original: `rightsReference → Optional<Rights>`; empty = unresolvable (fail closed, EX-M1LCG-01); throws = resolver failure (fail closed, EX-M1LCG-03); present = candidate rights the validator window/scope-checks (EX-M1LCG-02).)
- **Window semantics:** **RETIRED — S10 (2026-12-24)** — windows leave publication entirely (validator checks gone; V009 drops the columns; INV-M1LCG-01 retired). (Original: `[validFrom, validUntil)` is validated by `PublicationRequestValidator` against the injected composition `Clock`, and V006 `publish_snapshot` checks the same window against database `now()`; `validFrom` inclusive, `validUntil` exclusive; clocks are assumed synchronized near boundaries (INV-M1LCG-01).)
- **Boundary type note:** do not conflate `PublicationEvidence.Rights` (publication rights evidence — three-component `reference, source, account` post-S10) with `MarketDataMetadata.Rights` (dataset manifest identity, three-component, capture-side, unchanged) (INV-M1LCG-02, amended by S10).

## 9. Acceptance Scenarios

> **S10 amendment (2026-12-24):** AC-M1LCG-001..006 and AC-M1LCG-008 are **RETIRED** — they verify resolver/enforcement behavior that no longer exists. AC-M1LCG-007 (G2-flip evaluation, gated) survives unchanged as this specification's sole acceptance criterion.

| AC ID | Req refs | Given / When / Then | Verification |
| --- | --- | --- | --- |
| AC-M1LCG-001 *(RETIRED — S10)* | 001, 005 | Given the TP-M1 production composition and an authoritative rights source holding a valid reference with a real window covering now, when the publication seam assembles evidence, then the resolver returns that `Rights` and publication proceeds to PUBLISHED. | `TpM1AcquisitionConfigurationTest` + `TpM1AcquisitionCompositionTest.springWriterContextLoadsValidRightsManifestAndStarts` + `manifestBackedValidRightsPublishesToPinnedPublishedState` |
| AC-M1LCG-002 *(RETIRED — S10)* | 002 | Given a rights reference the authoritative source does not resolve, when publication validates, then the Trading Platform rejects with `MD_SNAPSHOT_INVALID` "rights evidence missing" and produces no publication artifact. | Publisher-level `incompleteEvidenceRejectsBeforeTransaction` + host `unknownRightsReferenceFailsClosedWithoutPublication` |
| AC-M1LCG-003 *(RETIRED — S10)* | 003 | Given a resolved window that does not cover the publication clock (expired, or not yet valid), when publication validates, then the Trading Platform rejects with "rights evidence invalid". | `expiredRightsLookup`, `notYetValidRightsLookup`, and `manifestBackedExpiredRightsFailsClosedWithoutPublication` |
| AC-M1LCG-004 *(RETIRED — S10)* | 004 | Given a resolver that throws, when publication validates, then the Trading Platform rejects with "rights evidence unavailable" and fails closed. | Publisher-level `throwingRightsLookup` + host `resolverFailureFailsClosedWithoutPublication` |
| AC-M1LCG-005 *(RETIRED — S10)* | 005 | Given the synthetic harness composition, when `syntheticGenerationPublishesToPinnedPublishedState` runs, then the synthetic pinned PUBLISHED generation stays green (resolver injectable through the publication seam; the production sentinel lambda is not on the synthetic path). | Existing 2.7 regression test (preservation) |
| AC-M1LCG-006 *(RETIRED — S10)* | 006 | Given the resolver and validator, when rights enforcement is inspected, then the window/scope/reference check exists only in `PublicationRequestValidator` (no duplicated enforcement in the resolver). | Inspection + existing validator pins |
| AC-M1LCG-007 | 010, 011 | Given per-run authorization and a ratified coverage route, when the licensed run publishes, then the G2-flip evaluation is recorded against master M1 spec :574; G2 flips only if all criteria hold and OD-M1LCG-01 is ratified, else G2 is recorded as PENDING with the reason. **Gated — operator run, not executed by this specification.** | Inspection (operational evidence; gated) |
| AC-M1LCG-008 *(RETIRED — S10)* | BR-05 | Given this specification, when reviewed, then the B3/EP-03 removal appears as one direction sentence and rights-bearing obligations are labeled provisional — never as a binding requirement. | Inspection (document review) |

Exact validator/publisher reasons are `MD_SNAPSHOT_INVALID` with the quoted reason text above; at the TP-M1 host seam failures surface as `PUBLICATION_INVALID` with the fixed sanitized reason `Publication failed`.

## 10. Traceability & Verification Matrix

| Req ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
| --- | --- | --- | --- | --- | --- |
| REQ-M1LCG-001 *(RETIRED — S10)* | S1 (EP-M1PUB-01/B2/§0 S7), S6 | UC-001 / step 1 | SEQ-M1LCG-001 | AC-001 | Integration test via seam + inspection |
| REQ-M1LCG-002 *(RETIRED — S10)* | S6 (validator), S1 B2 | UC-001 / step 2, EX-01 | SEQ-M1LCG-001 | AC-002 | Unit/integration test (negative) |
| REQ-M1LCG-003 *(RETIRED — S10)* | S6 (validator window), S1 B2 | UC-001 / step 3, EX-02 | SEQ-M1LCG-001 | AC-003 | Unit/integration test (boundary) |
| REQ-M1LCG-004 *(RETIRED — S10)* | S6 (validator), S1 B2 | UC-001 / step 4, EX-03 | SEQ-M1LCG-001 | AC-004 | Unit/integration test (exception) |
| REQ-M1LCG-005 *(RETIRED — S10)* | S3, S6 (R1b + test anchors) | UC-001 / step 5, AF-01 | SEQ-M1LCG-001 | AC-005 | Existing 2.7 regression test |
| REQ-M1LCG-006 *(RETIRED — S10)* | S6 (validator), S1 BR-M1PUB-06 analog | UC-001 / step 6 | SEQ-M1LCG-001 | AC-006 | Inspection + existing validator pins |
| REQ-M1LCG-007 *(RETIRED — S10)* | Proposed (OD-M1LCG-02) | UC-001 / EP-01 | N/A (mechanism, plan-owned) | N/A — Proposed, not binding | Inspection when mechanism chosen |
| REQ-M1LCG-010 | S1 EP-M1PUB-01, S5, S8, S7 | UC-001 / step 7 | N/A (gated run, actor steps) | AC-007 | Inspection (operational; gated) |
| REQ-M1LCG-011 | S2 (master M1 spec :574 / master plan :48), S3 | UC-001 / step 8 | N/A (evidence recording) | AC-007 | Inspection (evidence record) |

## 11. Quality Gate

| Check | Result |
| --- | --- |
| No duplicate IDs, orphan references, or contradictory obligations | PASS (REQ/BR/AC/EP/OD/SEQ namespaces `M1LCG`/`LCG` are distinct from sibling specs; OD numbers prefixed to avoid the cross-spec OD collision) |
| All normative requirements have a named system, EARS pattern, provenance, and verification | PASS — surviving REQ-M1LCG-010, 011 stated as atomic EARS obligations with named system ("the Trading Platform"), pattern, provenance, and verification; REQ-M1LCG-001..006 RETIRED — S10; REQ-M1LCG-007 labeled Proposed (not binding) and now RETIRED — S10 |
| Actor actions not specified as system obligations | PASS — run authorization/acquisition are actor steps; Trading Platform obligations were resolution/enforcement/recording; S10 retires the resolution/enforcement obligations — the surviving obligation is recording (G2-flip evaluation) |
| Exception paths specify minimum guarantees | PASS — §2.3: no artifact, no pointer change, staging/parity retained, sanitized evidence |
| Every normative requirement has acceptance/verification coverage | PASS — §10 matrix; surviving REQ-M1LCG-010/011 → AC-007; REQ-M1LCG-001..007 RETIRED — S10 (AC rows stamped likewise); REQ-M1LCG-007 was N/A (Proposed) with justification |
| Diagrams agree with textual flows | PASS — SEQ-M1LCG-001 retired by S10 (retained as historical record with a retirement note); its alt branches mapped to the now-retired EX-01..03 / step 1; rendering validation NOT performed (Mermaid source only) |
| Invariants/states/permissions/timestamps clear | PASS — INV-01 retired (S10: window columns dropped by V009), INV-02 amended to the three-component boundary (reference, source, account — S10), §4 preconditions vs runtime-validated (rights validation retired) |
| Proposed distinct from approved; material gaps visible | PASS — OD-M1LCG-01 (coverage route) RATIFIED 2026-12-23 route (a) and no requirement hardcodes a coverage route; OD-M1LCG-02 / EP-M1LCG-01 SUPERSEDED by S10, REQ-M1LCG-007 RETIRED — S10; B3 direction sentence realized (EP-M1LCG-03, BR-05) |
| No unrequested technologies or implementation code | PASS — resolver mechanism was left to the plan (EP-M1LCG-01, superseded by S10: mechanism retired, nothing left to design); no framework/storage prescribed |

**Unresolved material questions carried forward:** None — OD-M1LCG-02 (rights source mechanism — plan-owned) is SUPERSEDED by the 2026-12-24 ruling (S10): the mechanism is retired and there is nothing left to design. OD-M1LCG-01 (coverage route) was ratified 2026-12-23 (route (a) gap-fill-merged mixed-source); gap-fill OD-1 and OD-4 were ratified 2026-12-24, satisfying `BR-M1LCG-04`, so G2 now awaits the executed gated licensed run. This draft certifies no licensed snapshot, flips no gate, and authorizes no run.