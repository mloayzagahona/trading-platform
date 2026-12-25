# TP-M1 production acquisition composition: UML + EARS

## 0. Document metadata

`SPEC-M1-ACQ-001` v0.1 **APPROVED** · Production composition for TP-M1 task 1.7 · Local `BACKTEST_ONLY`; synthetic verification only; this document does not authorize or claim a licensed run.

| Attribute | Value |
|---|---|
| Specification ID | `SPEC-M1-ACQ-001` |
| Version | 0.1 |
| Date | 2026-12-21 |
| Status | APPROVED |
| Milestone / task | TP-M1.1 / task 1.7 production composition for the licensed acquisition host |
| Execution mode | `BACKTEST_ONLY` |
| Primary instrument | Actual MNQ December 2026 contract, Massive ticker `MNQZ6` |
| Parent specification | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) |
| Plan | [2026-12-21 TP-M1 execution plan](../../docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md) §5.0 task 1.7 |

| Source | Authority and evidence |
|---|---|
| S1 | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) §3–§5, §7 (TP-M1-R01–R31), §8 (T02, T03, T04, T14, T15, T30, T31), §10–§11. |
| S2 | [2026-12-21 TP-M1 execution plan](../../docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md) task 1.7, decision register D-R5/D-R10/D-R11/D-R12, package sequencing, and gate status. |
| S3 | [G1 readiness evidence](../../docs/plans/2026-12-21-tp-m1-g1-readiness-evidence.md), [preflight evidence](../../docs/plans/2026-12-21-tp-m1-preflight-evidence.md), and [metadata evidence](../../docs/plans/2026-12-21-tp-m1-metadata-evidence.md), recorded 2026-12-21. |
| S4 | [D3 resumable collection UML + EARS specification](../../docs/superpowers/specs/2026-12-18-timescaledb-market-data-d3-resumable-collection-UML-EARS-Specification.md) §0, §3, §8.2–§8.5 (no new public CLI/configuration namespace; fixed provider origin; acquisition invariants). |
| S5 | [D6 governance and cold acceptance UML + EARS specification](../../docs/superpowers/specs/2026-12-20-timescaledb-market-data-d6-governance-acceptance-UML-EARS-Specification.md) REQ-MDG-001–003, REQ-MDG-016–018, REQ-MDG-025–029 (host composition, rights/readiness, purge, revocation, sanitized diagnostics). |
| S6 | [TP-M1 critical/high ledger](../../prreview/archive/tp-m1-critical-high-ledger.md) and [all-lenses review](../../prreview/archive/tp-m1-review-all-lenses.md), especially H1/H3/C1/C2/C4/A13 and the production-composition gap. |
| S7 | Approved design decisions recorded during the task 1.7 grilling on 2026-12-21: host-supplied fail-closed composition, no new CLI/property namespace, explicit runtime inputs, host-supplied governance evidence, and synthetic test seams. |
| S8 | Existing implementation anchors: [TradingApplication](../../trading-app/src/main/java/com/melg/trading/app/TradingApplication.java), [SnapshotProfileConfiguration](../../trading-app/src/main/java/com/melg/trading/app/SnapshotProfileConfiguration.java), [SnapshotComposition](../../trading-app/src/main/java/com/melg/trading/app/marketdata/SnapshotComposition.java), [TpM1Acquisition](../../trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1Acquisition.java), [MassiveHistoricalProvider](../../trading-app/src/main/java/com/melg/trading/app/marketdata/MassiveHistoricalProvider.java), [TimescaleM1Stager](../../trading-app/src/main/java/com/melg/trading/app/marketdata/TimescaleM1Stager.java), and the existing synthetic integration tests. |
| S9 | [Rights-ceremony removal ruling record](../../docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-ruling.md) — maintainer ruling 2026-12-24, implemented on branch `tp-m1-rights-ceremony-removal` (commits `590eed5` + remediation `fc0b846`; full gate GREEN, 1057 tests): the platform's self-imposed rights/permission ceremony is removed — `EntitlementGate`/`EntitlementEvidence`/`EntitlementLookup` deleted and replaced by `OriginRevocationGate` (origin authenticity + revocation only); possession of a valid vendor API key is the access authority; the declared rights reference survives as label hygiene. Authority: **Confirmed — maintainer ruling**; supersedes the entitlement-evidence obligations recorded herein where they conflict (see the amendment section at the end of this document). |

**Source status.** Confirmed means explicit in S1–S5 or approved in S7. Derived means logically required by a confirmed obligation; the traceability matrix explains the derivation. Proposed items are engineering choices awaiting review; TBD items remain open and are not binding `shall` obligations. This specification does not claim that a licensed acquisition has been executed.

**Open decisions and assumptions.**
- U1/G1 is recorded as approved by maintainer instruction on 2026-12-21; no external vendor correspondence or control-verification document is attached. The production composition propagates the caller-supplied rights reference and account with the fixed source `massive`, but the specification does not claim provider-side correspondence is verified in code.
- Production account value, dataset ID (`DatasetId`, with UUID syntax required by the production `TimescaleM1Stager`), trading dates, metadata as-of instant, deadline, and attempt limit are not fixed constants in this specification; they are caller-supplied runtime inputs validated before side effects.
- The dated contract identity is `MNQ|XCME|MNQZ6|2026-12-18` (D3 `BR-MDC-002` and `MassiveContractCodec.resolveResults`); the ticker `MNQZ6` remains the vendor alias. The hardcoded `MassiveContractCodec.MULTIPLIERS` fallback remains a parent-task open item, not resolved by task 1.7.
- CSV replay calendar digest pinning (`CalendarLoader.loadPinned` in the replay path) is task 2.1 scope. Persistent purge/evidence storage is outside task 1.7; the composition consumes host-supplied evidence.
- `TpM1AcquisitionHost` translates composition-visible `IOException`/`UncheckedIOException`/`MarketDataInputException` failures from pacing, archive/checkpoint I/O, canonicalization, and pinned-calendar loading into sanitized fail-closed outcomes without path-bearing diagnostics. `TimescaleM1Stager` stages with its injected clock; database revocation gating uses the database `clock_timestamp()` wall clock, so decision-time alignment between the injected and database clock for licensed use remains an open parent-task item.

## 1. Use case definitions

| ID | Primary actor and trigger | Platform responsibility and supporting dependencies |
|---|---|---|
| UC-M1ACQ-001 | A host application or operator composes the production `TpM1Acquisition` host with trusted collaborators and explicitly invokes a licensed MNQZ6 acquisition request. | Expose the host through the existing production application composition without a new CLI/property namespace, validate the request and evidence before side effects, run the existing acquisition path, stage only with the licensed rights scope, and return the existing collection outcome without publishing. Dependencies: Massive provider, pinned calendar, entitlement/purge/revocation collaborators, archive/checkpoint root, TimescaleDB stager, caller clock. |
| UC-M1ACQ-002 | No complete acquisition composition is supplied, a request is invalid or unauthorized, evidence is incomplete/revoked, or the pinned calendar/configuration is invalid. | Remain fail-closed: do not construct a provider, database connection, archive, or checkpoint, do not start acquisition at startup, return a sanitized denial/failure outcome where applicable, and preserve existing synthetic/offline behavior. Dependencies: fail-closed composition defaults, access gate, revocation gate, calendar loader, startup composition. |

**Exclusions.** Task 1.7 does not implement a new acquisition engine, a new public CLI subcommand, a new public Spring property namespace, a new persistent evidence store, CSV replay calendar digest pinning, multi-symbol or alternate-provider configuration, Databento comparison, manual real-label sourcing, or publication/replay changes. Existing `TpM1Acquisition` request/collection semantics, D3 pacing/archive/checkpoint invariants, D4 publication authority, and D5 snapshot/replay contracts remain unchanged.

## 2. Flow of events

### 2.1 Basic flows

| Step | Actor and platform interaction | Requirements |
|---|---|---|
| BF-M1ACQ-01 | The host supplies a complete `TpM1AcquisitionComposition` collaborator set to the production application context, including provider/transport configuration, trusted governance collaborators, stager factory, acquisition root, and clock. | REQ-M1ACQ-001, REQ-M1ACQ-004 |
| BF-M1ACQ-02 | The host explicitly invokes the acquisition host with a `TpM1Acquisition.Request` and `PurgeEvidence`. Startup does not invoke the host. | REQ-M1ACQ-003, REQ-M1ACQ-015 |
| BF-M1ACQ-03 | The Trading Platform validates the request inputs and required host collaborators, obtains API/database credentials only from the approved environment variables, constructs the non-side-effecting entitlement gate from trusted collaborators, and lazily constructs the side-effecting provider, stager, archive, checkpoint, and acquisition host only when validation succeeds. | REQ-M1ACQ-005, REQ-M1ACQ-007, REQ-M1ACQ-015 |
| BF-M1ACQ-04 | The Trading Platform checks the `STORE` readiness scope with the supplied purge evidence, loads and verifies the pinned calendar with `CalendarLoader.loadPinned`, and checks `ACQUIRE` entitlement for the planned range and dataset scope. | REQ-M1ACQ-009, REQ-M1ACQ-010, REQ-M1ACQ-014 |
| BF-M1ACQ-05 | The Trading Platform resolves the historical MNQZ6 contract through the configured provider, plans the single-contract range, and collects through the existing archive-before-checkpoint and pacing path with authorization rechecked before every planning request, retry, and continuation. | REQ-M1ACQ-006, REQ-M1ACQ-016 |
| BF-M1ACQ-06 | The Trading Platform builds frozen metadata with the caller-supplied rights reference and account and fixed source `massive`, stages through the host-supplied stager, and the stager's licensed access scope uses the frozen metadata rights source/account. | REQ-M1ACQ-017, REQ-M1ACQ-018 |
| BF-M1ACQ-07 | The Trading Platform returns the existing `CollectionOutcome`/failure result. It never marks a generation `PUBLISHED` or writes the current pointer; staging remains unpublished. | REQ-M1ACQ-022 |
| BF-M1ACQ-08 | When no complete composition is supplied, or a reader/offline context cannot supply a writer stager, the fail-closed composition returns a sanitized denial without constructing protected collaborators or performing side effects. | REQ-M1ACQ-002, REQ-M1ACQ-004, REQ-M1ACQ-019 |

### 2.2 Alternative flows

| Branch | Guard and outcome |
|---|---|
| AF-M1ACQ-001 | At BF-M1ACQ-01–04, the host supplies real TimescaleDB writer collaborators in a `timescaledb` writer-role context. The composition uses the host-supplied writer `DataSource`, `DatabaseReadiness`, and `TimescaleM1Stager`; reader-role and offline contexts do not construct an acquisition stager. |
| AF-M1ACQ-002 | At BF-M1ACQ-03–06, the synthetic integration test supplies a host composition with a concrete `MassiveHistoricalProvider` built through its package-private stub constructor against a local HTTP stub (same-package test seam), or a host-supplied concrete provider, synthetic entitlement/purge/revocation evidence, a controlled clock, and a stub or in-memory stager. The production Spring composition path runs without live network calls or production origin override. |
| AF-M1ACQ-003 | At BF-M1ACQ-05, the run resumes from an existing archive/checkpoint under the same acquisition root. Existing D3 archive-before-checkpoint, budget, deadline, and idempotent resume behavior is preserved. |
| AF-M1ACQ-004 | At BF-M1ACQ-01–02, the composition is supplied but the host does not invoke it. The application remains available without automatic acquisition, provider requests, archive writes, or database staging. |

### 2.3 Unwanted behavior and exception flows

| Branch | Guard and outcome |
|---|---|
| EX-M1ACQ-001 | A request has a blank/invalid account, dataset ID, rights reference, calendar path/digest, trading dates, metadata as-of, deadline, or max attempts below three, or invalid acquisition root. Fail closed with a sanitized outcome before constructing the provider/stager or writing archive/checkpoint data. |
| EX-M1ACQ-002 | Entitlement origin is unknown, entitlement evidence is missing, expired, wrong-scoped, lacks required operations/account/range, or has unverified retention controls. Deny before any provider request, database staging, archive write, or checkpoint advance; use a safe reason and no fallback. |
| EX-M1ACQ-003 | Purge evidence is missing, belongs to another dataset, is recorded in the future, or is incomplete for any `PurgeInventory.Kind`. Deny `STORE` readiness before protected side effects with a sanitized `AUTH_BLOCKED` outcome. |
| EX-M1ACQ-004 | Revocation or suspension becomes effective before or during planning, provider request, retry, continuation, or staging. Stop affected work immediately, deny further access, do not switch datasets/generations/stores, and return a sanitized blocked outcome. |
| EX-M1ACQ-005 | The pinned calendar file is missing, unreadable, or its SHA-256 does not match the configured digest. Fail closed before provider resolution, database staging, or archive/checkpoint side effects. |
| EX-M1ACQ-006 | Required environment credentials are absent/blank, a production provider origin override is attempted, or a test-only seam is requested from production configuration. Fail closed before protected calls; never log or persist credential values. |
| EX-M1ACQ-007 | A failure or denial crosses diagnostics. Emit only safe categories, bounded counts/status/hashes, and sanitized reasons without credentials, filesystem paths, raw URLs, protected market-data values, or unsanitized causes. |
| EX-M1ACQ-008 | A provider, archive, checkpoint, canonicalization, or stager failure occurs after authorization, including propagated `IOException`, `UncheckedIOException`, or `MarketDataInputException`. Return the existing safe failure/deadline/quality/archive outcome or a sanitized fail-closed outcome without path-bearing diagnostics, and preserve no partial publication or current-pointer write. |

### 2.4 UML interaction views

**SEQ-M1ACQ-001. Enabled composition and explicit acquisition**

```mermaid
sequenceDiagram
    actor H as Host application / operator
    participant C as Production acquisition composition
    participant G as Entitlement / purge / revocation collaborators
    participant P as Massive provider
    participant K as Pinned calendar and archive/checkpoint
    participant S as TimescaleDB stager

    H->>C: Supply complete TpM1AcquisitionComposition
    C->>C: Validate configuration and request; construct lazily
    H->>C: collect(Request, PurgeEvidence)
    C->>G: Check STORE readiness and purge evidence
    C->>K: loadPinned(calendar file, SHA-256 digest)
    alt Invalid request, evidence, or calendar
        C-->>H: Sanitized fail-closed outcome; no side effects
    else Authorized
        C->>G: Check ACQUIRE entitlement for planned range and dataset
        C->>P: Resolve MNQZ6 metadata with authorization rechecks
        C->>G: Recheck authorization before each request, retry, and continuation
        P-->>C: Provider pages and response lineage
        C->>K: Archive page then advance checkpoint (archive-before-checkpoint)
        C->>S: Stage canonical artifact with frozen rights source/account
        S-->>C: Staging outcome (never PUBLISHED or dataset_current)
        C-->>H: Existing CollectionOutcome
    end
```

**SEQ-M1ACQ-002. Disabled or unauthorized fail-closed path**

```mermaid
sequenceDiagram
    actor H as Host application / caller
    participant C as Production acquisition composition
    participant R as Revocation / entitlement gate
    participant X as Provider, database, archive, checkpoint

    alt Composition absent or incomplete
        H->>C: Explicit invocation or host lookup
        C-->>H: Sanitized AUTH_BLOCKED/disabled outcome
        Note over C,X: No provider, DB, archive, or checkpoint construction
    else Evidence invalid or revocation effective
        H->>C: collect(Request, PurgeEvidence)
        C->>R: Validate entitlement/purge/revocation
        R-->>C: Denied or revoked
        C-->>H: Sanitized AUTH_BLOCKED outcome
        Note over C,X: No protected side effect; no fallback or dataset switch
    end
```

## 3. Special requirements

- **Security and privacy:** Production credentials come only from environment variables such as `MASSIVE_API_KEY` and `MARKET_DATA_DB_PASSWORD`; values are never persisted, logged, embedded in URLs, or written to manifests. The production provider origin remains fixed to Massive; test stubs are injectable only through test or host-supplied composition seams. Diagnostics are sanitized.
- **Fail-closed composition:** Missing, disabled, incomplete, reader-role, or invalid composition fails closed without constructing an acquisition provider, acquisition stager, archive, or checkpoint and without failing application startup. The default offline/TimescaleDB readiness behavior remains unchanged, and no licensed acquisition runs automatically at startup.
- **Authorization and governance:** Rights, entitlement, purge, and revocation evidence are host-supplied trusted collaborators. The `STORE` and `ACQUIRE` checks precede protected side effects. Revocation is wired through the host-supplied revocation gate and is rechecked across planning/request/retry/continuation and staging.
- **Data integrity and boundaries:** The existing `TpM1Acquisition`/`AcquisitionRunner` behavior, fixed origin, D3 pacing/deadline, archive-before-checkpoint, canonicalization, and `STAGE`-only boundary remain unchanged. Frozen metadata carries the caller-supplied rights reference and account with fixed source `massive`, and the stager uses that source/account for its `STORE` access scope.
- **Verification:** Synthetic tests exercise the real production Spring composition with a host-supplied synthetic composition, package-private provider against a local HTTP stub or injected provider, synthetic evidence, injected clock, and stub/in-memory stager; a writer/TimescaleDB test covers the real `TimescaleM1Stager` licensed rights scope. No live network or real credentials are required.
- **Compatibility:** No new public CLI subcommand or property namespace; existing offline/synthetic capability, `TpM1Acquisition` request/collect contracts, and D4/D5 publication/replay boundaries remain intact. Task 2.1 owns CSV replay digest pinning; parent open metadata discrepancies remain visible.

## 4. Preconditions

- **True preconditions:** The host has access to the existing production application composition and can supply trusted collaborator objects for the desired enabled path; the approved calendar file and its digest exist for a real run; the writer-role database and readiness collaborators exist when a real stager is supplied; the host explicitly invokes acquisition.
- **Runtime validation obligations:** The composition validates request fields, complete composition, credentials presence, pinned calendar digest, entitlement/retention evidence, purge evidence, revocation state, and writer/stager availability before protected side effects. Missing or invalid runtime conditions are handled by §2.3, not assumed true.

## 5. Postconditions

- **Success:** The existing acquisition path completes under the validated request and evidence, archive/checkpoint artifacts are written only under the caller-supplied root, the canonical artifact and frozen metadata carry the caller-supplied rights fields, the stager is invoked with the licensed rights scope, and the outcome is returned without publication or current-pointer mutation.
- **Authorization or configuration denial:** No provider request, database connection/staging, archive write, or checkpoint advance occurs; the caller receives a sanitized fail-closed/blocked outcome; no fallback dataset, store, or provider is tried; synthetic/offline capability remains available.
- **Failure after authorization:** The existing safe failure/deadline/quality/archive/staging outcome or sanitized fail-closed outcome is returned; composition-visible I/O or validation failures are translated into sanitized outcomes without path-bearing diagnostics; no partial generation is published and no current pointer is written.
- **Minimum guarantee:** No credential, secret-bearing URL, filesystem path, protected market-data value, or unsanitized cause appears in diagnostics or manifests.

## 6. Extension points

| ID | Extension point |
|---|---|
| EP-M1ACQ-001 | A host may supply the trusted provider/collaborator/stager composition through the production composition seam; future store implementations or test doubles enter here without changing the acquisition host contract. |
| EP-M1ACQ-002 | Future production TimescaleDB replay composition (plan task 3.5) is separate from this acquisition composition and must not alter its fail-closed boundaries. |
| EP-M1ACQ-003 | Future persistent purge/evidence storage or operator workflow may supply the trusted `PurgeEvidence`/entitlement inputs without changing this composition's request contract; persistence layout is not specified here. |

## 7. Business rules and invariants

| Rule / invariant | Statement | Requirements |
|---|---|---|
| BR-M1ACQ-001 | Production acquisition composition is host-supplied, profile-agnostic at the bean boundary, lazy, and fail-closed; no new public CLI/property namespace and no automatic startup run. | REQ-M1ACQ-001–004, REQ-M1ACQ-019 |
| BR-M1ACQ-002 | Every protected operation requires current validated authority and evidence before its side effect; denial is sanitized and never falls back. | REQ-M1ACQ-009–014, REQ-M1ACQ-020 |
| BR-M1ACQ-003 | Task 1.7 is limited to fixed source `massive` and ticker `MNQZ6`; runtime values are explicit caller inputs and credentials come only from environment variables. | REQ-M1ACQ-006, REQ-M1ACQ-007, REQ-M1ACQ-015 |
| BR-M1ACQ-004 | Licensed staging uses frozen metadata rights source/account; manifests carry and validate rights reference/source/account. | REQ-M1ACQ-017–018 |
| BR-M1ACQ-005 | Test verification uses host-composition/stub seams only; production origin remains fixed, existing acquisition/publication boundaries remain unchanged, and synthetic/offline behavior is preserved. | REQ-M1ACQ-008, REQ-M1ACQ-016, REQ-M1ACQ-019, REQ-M1ACQ-021–022 |
| INV-M1ACQ-001 | No acquisition provider, acquisition stager, archive, or checkpoint is constructed or touched when composition is disabled/invalid/unauthorized or before request/evidence/calendar validation passes; existing offline/TimescaleDB readiness startup behavior is unaffected. | REQ-M1ACQ-002, REQ-M1ACQ-005, REQ-M1ACQ-011, REQ-M1ACQ-014, REQ-M1ACQ-019 |
| INV-M1ACQ-002 | No credential or protected value is persisted, logged, placed in manifests, or leaked in diagnostics. | REQ-M1ACQ-007, REQ-M1ACQ-020 |
| INV-M1ACQ-003 | This task never marks a generation `PUBLISHED` or writes `dataset_current`; only the existing staging boundary is used. | REQ-M1ACQ-022 |
| INV-M1ACQ-004 | Existing `TpM1Acquisition`/`AcquisitionRunner` pacing, archive/checkpoint, deadline, authorization, and outcome semantics are preserved by the composition. | REQ-M1ACQ-016, REQ-M1ACQ-022 |

## 8. Domain and interface contracts

### 8.1 Logical terms

- **Production acquisition composition:** the host-supplied set of trusted collaborators that enables the licensed acquisition host in the production application composition. It is absent by default and has a fail-closed form.
- **Host-supplied collaborator:** a provider/transport configuration, `InputOriginVerifier`, `RevocationGate` (the former `EntitlementLookup`/entitlement-evidence collaborator was retired by the 2026-12-24 ruling — see S9 and the amendment section at the end of this document), stager factory or stager, acquisition root, clock, or per-call `PurgeEvidence` supplied by the host rather than parsed from a new public property namespace.
- **Disabled / fail-closed composition:** absent, incomplete, disabled, reader-role, or invalid composition. It returns a sanitized blocked/disabled outcome and constructs no protected resources.
- **Caller-supplied request:** the existing `TpM1Acquisition.Request` plus per-call `PurgeEvidence`; values include dataset ID, account, calendar path/digest, trading dates, metadata as-of, deadline, max attempts, and rights reference.
- **Collection outcome:** the existing `CollectionOutcome` lifecycle/status result and sanitized failure behavior produced by `TpM1Acquisition`/`AcquisitionRunner`; it does not publish.

### 8.2 Composition contract

| Contract | Inputs and observable outcomes |
|---|---|
| Host composition supply | The production application composition exposes an acquisition host when the host supplies a complete composition object; absence or incomplete configuration resolves to the fail-closed form. No new CLI subcommand or public property namespace is introduced. |
| Profile/role boundary | The composition seam is usable independently of the offline/timescaledb profile when a host supplies it. Real acquisition storage collaborators come only from a host writer-role TimescaleDB composition; reader-role and offline contexts must not construct an acquisition stager. |
| Lazy construction | The composition validates request inputs and host collaborators first, constructs the non-side-effecting entitlement gate from trusted collaborators to evaluate authorization, and constructs the side-effecting provider, stager, archive, and checkpoint lazily only after request, evidence, and calendar validation pass. Disabled or denied paths construct no provider, database resource, stager, archive, or checkpoint. |
| Explicit invocation | The composition never schedules or starts acquisition during application startup; the host must explicitly invoke `collect`. Existing offline runner and `timescaledb` readiness behavior remain unchanged. |

### 8.3 Request and collection contract

| Contract | Inputs and observable outcomes |
|---|---|
| Runtime inputs | Dataset ID (`DatasetId`; UUID syntax required by the production `TimescaleM1Stager`), account, calendar path, calendar SHA-256 digest, trading dates, metadata as-of, deadline, max attempts (`>= 3`), and rights reference are caller-supplied. Existing `TpM1Acquisition.Request` construction rejects null required fields, max attempts below three, and blank rights reference with its existing exceptions; the production composition validates the remaining inputs (blank account, blank/non-UUID dataset ID for the production stager, calendar path/digest, trading dates, metadata as-of, deadline, and acquisition root) and returns sanitized fail-closed outcomes before side effects. No production account/dataset/date/deadline/attempt limit is hardcoded. |
| Target scope | Source is fixed to `massive` and ticker to `MNQZ6`; no multi-symbol, alternate-provider, Databento, or ticker configuration surface is exposed. |
| Governance inputs | Host supplies the origin verifier, entitlement lookup/evidence, revocation gate, and per-call purge evidence. Entitlement evidence carries approval reference, account, source, operations, dataset/range, validity, and verified retention controls; purge evidence matches the dataset, is not future-dated, and is complete for every purge location kind. |
| Collection execution | The composition delegates to the existing `TpM1Acquisition`/`AcquisitionRunner` behavior: contract resolution/validation, single-contract planning, pacing/deadline/retry/continuation checks, archive-before-checkpoint, canonicalization, and staging. Authorization is re-checked before planning requests, retries, continuations, and staging. |
| Collection outcomes | Success returns the existing staged/collection outcome; denial returns sanitized `AUTH_BLOCKED`/fail-closed outcomes; provider/archive/quality/staging failures preserve the existing safe categories and never publish or write the current pointer. Pre-host validation failures and composition-visible `IOException`/`UncheckedIOException`/`MarketDataInputException` failures from pacing, archive/checkpoint I/O, canonicalization, or calendar loading are translated to sanitized outcomes without path-bearing diagnostics. |

### 8.4 Storage, rights, and diagnostic contract

| Contract | Inputs and observable outcomes |
|---|---|
| Calendar pinning | Acquisition loads the calendar with SHA-256 verification from the caller-supplied path and digest before provider/DB/archive side effects; mismatch/missing fails closed. CSV replay pinning remains task 2.1 scope. |
| Frozen rights | Frozen metadata carries caller-supplied rights reference, source `massive`, and account. The canonical M1 manifest records `rights_reference`, `rights_source`, and `rights_account`, and verification rejects missing or mismatched fields. |
| Stager access scope | `TimescaleM1Stager` derives its `STORE` access scope source/account from the frozen metadata rights rather than hardcoded `synthetic-m1`/`null`; the host-supplied licensed gate must authorize that exact scope. |
| Secrets and diagnostics | API key and database password come from environment variables only. Outcomes, logs, manifests, and exceptions contain no credentials, filesystem paths, raw URLs, protected market-data values, or unsanitized causes. |
| Fixed origin and test seam | Production provider origin is fixed and not caller-overridable. Synthetic tests inject a package-private provider/stub server, synthetic evidence, injected clock, and stub/in-memory stager through the host composition seam; no production origin override is introduced. |

### 8.5 EARS requirements

| ID | Provenance | Obligation |
|---|---|---|
| REQ-M1ACQ-001 | Confirmed S2 task 1.7, S6 H3, S7 Q3/Q4 | WHERE a host supplies a complete acquisition composition, the Trading Platform shall expose the production acquisition host through the existing application composition without adding a public CLI subcommand or a new public Spring property namespace. |
| REQ-M1ACQ-002 | Confirmed S2 task 1.7, S4 REQ-MDC-023, S6 H3, S7 Q2/Q3 | IF the acquisition composition is absent, disabled, incomplete, reader-role, or invalid, THEN the Trading Platform shall return a sanitized fail-closed outcome without constructing an acquisition provider, acquisition stager, archive, or checkpoint and without failing application startup or changing existing offline/TimescaleDB readiness startup behavior. |
| REQ-M1ACQ-003 | Confirmed S2 task 1.7, S7 Q4 | The Trading Platform shall require explicit host invocation for acquisition and shall not start a licensed acquisition automatically during application startup, preserving existing offline and TimescaleDB readiness startup behavior. |
| REQ-M1ACQ-004 | Confirmed S2 task 1.7, S5 REQ-MDG-028, S7 Q3 | WHILE a host supplies a real composition in any application profile, the Trading Platform shall expose the composition seam, and it shall permit acquisition stager construction only when host-supplied writer-role TimescaleDB collaborators are present; reader-role and offline contexts shall not construct an acquisition stager. |
| REQ-M1ACQ-005 | Confirmed S2 task 1.7, S7 Q6 | WHEN acquisition is invoked, the Trading Platform shall validate the nonblank account, dataset ID (with UUID syntax enforced before protected side effects when using the production TimescaleDB stager), calendar path and SHA-256 digest, trading dates, metadata as-of, deadline, acquisition root, and other inputs not already enforced by `TpM1Acquisition.Request` construction, and shall return a sanitized fail-closed outcome before constructing protected resources or performing provider, database, archive, or checkpoint side effects when validation fails. |
| REQ-M1ACQ-006 | Confirmed S1 §4.2/R03, S2 task 1.7, S7 Q4 | The Trading Platform shall scope the production composition to source `massive` and ticker `MNQZ6` and shall not expose multi-symbol, alternate-provider, Databento, or arbitrary-ticker configuration in this task. |
| REQ-M1ACQ-007 | Confirmed S1 §4.1, S4 REQ-MDC-023, S7 Q3/Q7 | The Trading Platform shall obtain the Massive API key and database password only from the approved environment variables, shall fail closed before protected calls when they are absent or blank, and shall never persist, log, place in URLs, or write credentials to manifests. |
| REQ-M1ACQ-008 | Confirmed S4 REQ-MDC-023, S7 Q6 | The Trading Platform shall keep the production Massive provider origin fixed and not caller-overridable; synthetic stub providers shall be injectable only through host composition or test seams, and automated verification shall make no live provider calls. |
| REQ-M1ACQ-009 | Confirmed S1 R02/R12, S4 REQ-MDC-006/007, S5 REQ-MDG-016/018, S7 Q5 | WHEN the host supplies the origin verifier, entitlement lookup/evidence, and revocation collaborator, the Trading Platform shall require current account-scoped entitlement evidence covering the source, account, operations, dataset or planned range, validity window, approval reference, and verified retention controls before authorizing acquisition. |
| REQ-M1ACQ-010 | Confirmed S1 R02/R11, S5 REQ-MDG-016/017, S7 Q5 | WHEN acquisition is invoked, the Trading Platform shall require caller-supplied purge evidence for the same dataset ID, not future-dated relative to the decision instant, complete, and covering every purge location kind with all locations removed before any protected side effect. |
| REQ-M1ACQ-011 | Derived from S1 R02/R12, S4 REQ-MDC-006/007, S5 REQ-MDG-017, S7 Q5 | IF origin verification fails, entitlement or retention evidence is missing, expired, wrong-scoped, or unverified, or purge evidence is absent or incomplete, THEN the Trading Platform shall deny before any provider, database, archive, or checkpoint side effect with a sanitized reason and no fallback. |
| REQ-M1ACQ-012 | Confirmed S1 R13/T14, S5 REQ-MDG-001–003/009, S4 REQ-MDC-015 | WHEN a suspension or revocation becomes effective before or during planning, a provider request, retry, continuation, or staging, the Trading Platform shall stop the affected work and deny further protected access immediately without switching datasets, generations, stores, or providers. |
| REQ-M1ACQ-013 | Confirmed S1 R13, S5 REQ-MDG-001/016, S7 Q1 | The Trading Platform shall require a host-supplied non-`NONE` revocation gate for an enabled production acquisition composition and shall fail closed when the revocation collaborator is missing, is `RevocationGate.NONE`, or denies a suspended or revoked scope. |
| REQ-M1ACQ-014 | Confirmed S1 §4.1/R03, S2 task 2.1, S6 H1, S7 Q1 | WHEN enabled acquisition loads its calendar, the Trading Platform shall verify the caller-supplied calendar path and SHA-256 digest via `CalendarLoader.loadPinned` before provider, database, archive, or checkpoint side effects and shall fail closed on a missing or mismatched calendar. |
| REQ-M1ACQ-015 | Confirmed S2 task 1.7, S7 Q6 | The Trading Platform shall treat account, dataset ID (UUID syntax where required by the production TimescaleDB stager), trading dates, metadata as-of, deadline, max attempts, rights reference, calendar path/digest, and acquisition root as caller-supplied runtime inputs and shall not supply hardcoded production defaults for them. |
| REQ-M1ACQ-016 | Confirmed S1 R03/R04/R06, S4 REQ-MDC-006–020, S2 task 1.7, S7 Q1/Q2 | The Trading Platform shall preserve the existing `TpM1Acquisition` contract-resolution, single-contract planning, pacing, deadline, authorization-recheck, archive-before-checkpoint, canonicalization, and staging behavior in the production composition. |
| REQ-M1ACQ-017 | Derived from S6 H3/C2, S1 §4.3/R11, S7 Q1 | WHEN the production stager stages an acquisition, the Trading Platform shall build its `STORE` access scope from the frozen metadata rights source and account rather than `synthetic-m1` or a null account, and the licensed gate shall authorize that scope. |
| REQ-M1ACQ-018 | Confirmed S1 §4.3/R11, S2 D-R5, S6 C2, S7 Q7 | The Trading Platform shall propagate the caller-supplied rights reference and account with fixed source `massive` into frozen metadata and the canonical M1 manifest, and shall reject missing or mismatched manifest rights fields. |
| REQ-M1ACQ-019 | Confirmed S1 R02/R13/T02, S4 REQ-MDC-007/023, S5 REQ-MDG-027/029, S7 Q2/Q4 | WHEN composition is disabled or an acquisition is denied/revoked/fails before side effects, the Trading Platform shall perform zero provider requests, database connections/staging, archive writes, and checkpoint advances while preserving existing synthetic and offline capability. |
| REQ-M1ACQ-020 | Confirmed S1 §4.2, S4 REQ-MDC-022, S5 REQ-MDG-025, S7 Q6 | WHEN reporting acquisition, composition, denial, or failure outcomes, including propagated I/O or validation failures from provider, pacing, archive, checkpoint, canonicalization, or calendar paths, the Trading Platform shall emit sanitized diagnostics with safe categories, counts, status, and hashes without credentials, filesystem paths, raw URLs, protected market-data values, or unsanitized causes. |
| REQ-M1ACQ-021 | Confirmed S1 T02/T03/T14, S4 REQ-MDC-023, S7 Q6 | WHEN the synthetic integration suite runs the production composition, the Trading Platform shall exercise the real composition seam with a host-supplied synthetic composition, a concrete `MassiveHistoricalProvider` constructed through its package-private stub constructor against a local HTTP stub or a host-supplied concrete provider, synthetic authorization/purge/revocation evidence, an injected clock, and a stub or in-memory stager, with no live network calls. |
| REQ-M1ACQ-022 | Confirmed S1 R11/R12/R30, S2 task 1.7, S7 Q2 | The Trading Platform shall preserve existing `TpM1Acquisition.Request`/`collect` outcome semantics and the staging-only boundary; the production composition shall never mark a generation `PUBLISHED` or write `dataset_current`, and failed acquisition/staging shall not publish partial data. |
| REQ-M1ACQ-023 | Confirmed S1/S2 existing `TpM1Acquisition.Request` contract, S7 Q6 | WHEN a caller constructs `TpM1Acquisition.Request` with a null required field, max attempts below three, or a blank rights reference, the Trading Platform shall reject it with the existing request-construction exception behavior; the production composition shall preserve that request contract. |

## 9. Acceptance scenarios

| ID | Requirements | Given / When / Then |
|---|---|---|
| AC-M1ACQ-001 | REQ-M1ACQ-001, REQ-M1ACQ-003, REQ-M1ACQ-006, REQ-M1ACQ-015, REQ-M1ACQ-016, REQ-M1ACQ-017, REQ-M1ACQ-018, REQ-M1ACQ-022 | **Given** a production application context with a host-supplied synthetic composition, approved calendar fixture/digest, synthetic entitlement/purge/revocation evidence, injected clock, stub provider, and in-memory stager, **when** the host explicitly invokes `collect` with valid caller-supplied inputs, **then** the real production composition runs the existing acquisition path, uses the frozen rights source/account for staging, writes valid manifest rights fields, returns the existing outcome, never publishes or writes the current pointer, and performs no automatic startup run. |
| AC-M1ACQ-002 | REQ-M1ACQ-002, REQ-M1ACQ-003, REQ-M1ACQ-004, REQ-M1ACQ-019 | **Given** an application context with no composition, an incomplete/disabled composition, or a reader-role/offline context without writer collaborators, **when** the application starts or the host requests acquisition, **then** startup remains unchanged, the request returns a sanitized fail-closed outcome, no acquisition provider/stager/archive/checkpoint is constructed or called, and existing offline/synthetic behavior remains available. |
| AC-M1ACQ-003 | REQ-M1ACQ-005, REQ-M1ACQ-015, REQ-M1ACQ-023 | **Given** separately a `TpM1Acquisition.Request` constructed with null required fields, max attempts below three, or blank rights reference, and requests with blank account, missing/blank dataset ID (or non-UUID dataset ID for the production stager), missing calendar/digest, invalid dates, missing/zero deadline, or invalid acquisition root, **when** request construction or acquisition validation runs, **then** request construction rejects its invalid fields with the existing exceptions, composition validation fails closed with sanitized diagnostics before any protected resource construction or side effect for the remaining invalid inputs, and no hardcoded production defaults are used. |
| AC-M1ACQ-004 | REQ-M1ACQ-009, REQ-M1ACQ-010, REQ-M1ACQ-011, REQ-M1ACQ-013 | **Given** separately unknown origin, missing/expired/wrong-scope entitlement evidence, unverified retention controls, missing/absent revocation gate, and missing, future-dated, wrong-dataset, or incomplete purge evidence, **when** acquisition is invoked, **then** each case returns a sanitized blocked result before provider/database/archive/checkpoint side effects, with no fallback. |
| AC-M1ACQ-005 | REQ-M1ACQ-014 | **Given** a missing calendar file and separately a calendar whose bytes do not match the configured SHA-256 digest, **when** enabled acquisition runs, **then** the composition fails closed before provider resolution, database staging, archive writes, or checkpoint advances. |
| AC-M1ACQ-006 | REQ-M1ACQ-007, REQ-M1ACQ-020 | **Given** absent/blank API key or database password environment variables and separately failure inputs containing credential, URL, path, market-data-value, exception sentinels, and propagated I/O failures from provider, pacing, archive/checkpoint, canonicalization, or calendar loading, **when** composition/acquisition reports outcomes, **then** missing credentials fail closed before protected calls and no outcome, log, manifest, or diagnostic contains any sentinel credential, path, URL, value, or unsanitized cause. |
| AC-M1ACQ-007 | REQ-M1ACQ-008, REQ-M1ACQ-021 | **Given** the production Spring composition and a host-supplied concrete `MassiveHistoricalProvider` built through its package-private stub constructor against `StubMarketDataServer` or supplied by the host, synthetic evidence, injected clock, and stub/in-memory stager, **when** the T02/T03/T14 composition tests run, **then** the real production composition executes without live network calls, the production origin remains fixed, and no production origin override exists. |
| AC-M1ACQ-008 | REQ-M1ACQ-012, REQ-M1ACQ-019 | **Given** an authorized acquisition and a suspension/revocation effective before planning, before a provider request, during retry, during continuation, or before staging, **when** the next step executes, **then** the affected work stops immediately, protected access is denied with a sanitized outcome, no other dataset/generation/store/provider is used, and permitted synthetic behavior outside the affected scope remains available. |
| AC-M1ACQ-009 | REQ-M1ACQ-004, REQ-M1ACQ-016, REQ-M1ACQ-017, REQ-M1ACQ-018, REQ-M1ACQ-022 | **Given** a writer-role TimescaleDB stager test with frozen metadata carrying licensed rights reference/source/account, and separately missing/mismatched manifest rights or a staging failure, **when** staging runs, **then** the stager's `STORE` scope uses the frozen source/account, manifest rights are verified, existing acquisition outcome semantics are preserved, and no `PUBLISHED` state, current-pointer write, or partial publication occurs. |

## 10. Traceability & verification matrix

| Requirement ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
|---|---|---|---|---|---|
| REQ-M1ACQ-001 | Confirmed S2 task 1.7, S6 H3, S7 Q3/Q4 | UC-M1ACQ-001 / BF-M1ACQ-01 | SEQ-M1ACQ-001 | AC-M1ACQ-001 | Application composition inspection and synthetic integration test; T02 |
| REQ-M1ACQ-002 | Confirmed S2 task 1.7, S4 REQ-MDC-023, S6 H3, S7 Q2/Q3 | UC-M1ACQ-002 / BF-M1ACQ-08 | SEQ-M1ACQ-002 | AC-M1ACQ-002 | Disabled/missing composition test; startup regression; T02 |
| REQ-M1ACQ-003 | Confirmed S2 task 1.7, S7 Q4 | UC-M1ACQ-001/002 / BF-M1ACQ-02, BF-M1ACQ-08 | SEQ-M1ACQ-001, SEQ-M1ACQ-002 | AC-M1ACQ-001, AC-M1ACQ-002 | Startup and explicit-invocation test; offline smoke regression |
| REQ-M1ACQ-004 | Confirmed S2 task 1.7, S5 REQ-MDG-028, S7 Q3 | UC-M1ACQ-001 / AF-M1ACQ-001, BF-M1ACQ-08 | SEQ-M1ACQ-001 | AC-M1ACQ-002, AC-M1ACQ-009 | Profile/role context test and wiring inspection |
| REQ-M1ACQ-005 | Confirmed S2 task 1.7, S7 Q6 | UC-M1ACQ-001 / BF-M1ACQ-02–03, EX-M1ACQ-001 | SEQ-M1ACQ-001 | AC-M1ACQ-003 | Request/input validation table test |
| REQ-M1ACQ-006 | Confirmed S1 §4.2/R03, S2 task 1.7, S7 Q4 | UC-M1ACQ-001 / BF-M1ACQ-02 | SEQ-M1ACQ-001 | AC-M1ACQ-001 | Scope inspection and T03 metadata path test |
| REQ-M1ACQ-007 | Confirmed S1 §4.1, S4 REQ-MDC-023, S7 Q3/Q7 | UC-M1ACQ-001 / BF-M1ACQ-03, EX-M1ACQ-006 | SEQ-M1ACQ-001 | AC-M1ACQ-006 | Env credential presence and sentinel leak tests |
| REQ-M1ACQ-008 | Confirmed S4 REQ-MDC-023, S7 Q6 | UC-M1ACQ-001 / AF-M1ACQ-002 | SEQ-M1ACQ-001 | AC-M1ACQ-007 | Fixed-origin inspection and StubMarketDataServer test |
| REQ-M1ACQ-009 | Confirmed S1 R02/R12, S4 REQ-MDC-006/007, S5 REQ-MDG-016/018, S7 Q5 | UC-M1ACQ-001 / BF-M1ACQ-04, EX-M1ACQ-002 | SEQ-M1ACQ-002 | AC-M1ACQ-004 | Entitlement/evidence integration denial tests; T02 |
| REQ-M1ACQ-010 | Confirmed S1 R02/R11, S5 REQ-MDG-016/017, S7 Q5 | UC-M1ACQ-001 / BF-M1ACQ-04, EX-M1ACQ-003 | SEQ-M1ACQ-001 | AC-M1ACQ-004 | Purge evidence completeness/identity/time tests |
| REQ-M1ACQ-011 | Derived from S1 R02/R12, S4 REQ-MDC-006/007, S5 REQ-MDG-017, S7 Q5 | UC-M1ACQ-002 / EX-M1ACQ-002, EX-M1ACQ-003 | SEQ-M1ACQ-002 | AC-M1ACQ-004 | Denial-before-side-effect probes |
| REQ-M1ACQ-012 | Confirmed S1 R13/T14, S5 REQ-MDG-001–003/009, S4 REQ-MDC-015 | UC-M1ACQ-001 / BF-M1ACQ-05, EX-M1ACQ-004 | SEQ-M1ACQ-001, SEQ-M1ACQ-002 | AC-M1ACQ-008 | Revocation before/during request, retry, continuation, and staging tests; T14 |
| REQ-M1ACQ-013 | Confirmed S1 R13, S5 REQ-MDG-001/016, S7 Q1 | UC-M1ACQ-001 / BF-M1ACQ-04, EX-M1ACQ-004 | SEQ-M1ACQ-002 | AC-M1ACQ-004 | Missing/disabled revocation collaborator test |
| REQ-M1ACQ-014 | Confirmed S1 §4.1/R03, S2 task 2.1, S6 H1, S7 Q1 | UC-M1ACQ-001 / BF-M1ACQ-04, EX-M1ACQ-005 | SEQ-M1ACQ-001 | AC-M1ACQ-005 | Calendar digest match/mismatch/missing tests |
| REQ-M1ACQ-015 | Confirmed S2 task 1.7, S7 Q6 | UC-M1ACQ-001 / BF-M1ACQ-02–03 | SEQ-M1ACQ-001 | AC-M1ACQ-001, AC-M1ACQ-003 | Caller-input validation and no-hardcoded-default inspection |
| REQ-M1ACQ-016 | Confirmed S1 R03/R04/R06, S4 REQ-MDC-006–020, S2 task 1.7, S7 Q1/Q2 | UC-M1ACQ-001 / BF-M1ACQ-05–07 | SEQ-M1ACQ-001 | AC-M1ACQ-001, AC-M1ACQ-009 | Existing provider/planner/runner regression suites; T03 |
| REQ-M1ACQ-017 | Derived from S6 H3/C2, S1 §4.3/R11, S7 Q1 | UC-M1ACQ-001 / BF-M1ACQ-06 | SEQ-M1ACQ-001 | AC-M1ACQ-001, AC-M1ACQ-009 | TimescaleM1Stager licensed-scope test and wiring inspection |
| REQ-M1ACQ-018 | Confirmed S1 §4.3/R11, S2 D-R5, S6 C2, S7 Q7 | UC-M1ACQ-001 / BF-M1ACQ-06 | SEQ-M1ACQ-001 | AC-M1ACQ-001, AC-M1ACQ-009 | Canonical manifest rights-field and tamper tests |
| REQ-M1ACQ-019 | Confirmed S1 R02/R13/T02, S4 REQ-MDC-007/023, S5 REQ-MDG-027/029, S7 Q2/Q4 | UC-M1ACQ-002 / BF-M1ACQ-08, EX-M1ACQ-001–004 | SEQ-M1ACQ-002 | AC-M1ACQ-002, AC-M1ACQ-008 | Zero-side-effect probes and offline/synthetic regression; T02 |
| REQ-M1ACQ-020 | Confirmed S1 §4.2, S4 REQ-MDC-022, S5 REQ-MDG-025, S7 Q6 | All / EX-M1ACQ-007 | SEQ-M1ACQ-001, SEQ-M1ACQ-002 | AC-M1ACQ-006 | Sentinel diagnostics tests |
| REQ-M1ACQ-021 | Confirmed S1 T02/T03/T14, S4 REQ-MDC-023, S7 Q6 | UC-M1ACQ-001 / AF-M1ACQ-002 | SEQ-M1ACQ-001 | AC-M1ACQ-007 | Host-composition integration test with stub provider/evidence/clock/stager |
| REQ-M1ACQ-022 | Confirmed S1 R11/R12/R30, S2 task 1.7, S7 Q2 | UC-M1ACQ-001 / BF-M1ACQ-07, EX-M1ACQ-008 | SEQ-M1ACQ-001 | AC-M1ACQ-001, AC-M1ACQ-009 | Staging-only boundary, no-PUBLISHED/current-pointer, failure publication test |
| REQ-M1ACQ-023 | Confirmed S1/S2 existing `TpM1Acquisition.Request` contract, S7 Q6 | UC-M1ACQ-001 / BF-M1ACQ-02, EX-M1ACQ-001 | N/A: request-construction guard precedes flow | AC-M1ACQ-003 | Existing Request-constructor validation tests |

## 11. Quality gate

| Check | Status | Basis |
|---|---|---|
| Source and scope reconciliation | PASS | Task 1.7 scope aligns with S1–S6; fixed `massive`/`MNQZ6` target, fail-closed composition, and out-of-scope items are explicit. |
| Structure, stable IDs, and traceability | PASS | One document metadata section, two use cases, 8 basic steps, 4 alternative flows, 8 exception flows, 3 extension points, 23 EARS requirements, 9 acceptance scenarios, 5 business rules, 4 invariants, and every requirement maps to an acceptance scenario and verification method; no duplicate IDs. |
| Flow and requirement consistency | PASS | Sequence diagrams agree with textual basic, alternative, and exception flows; no flow path lacks an outcome. |
| Planned implementation boundary | PASS | REQ-M1ACQ-016 superposes the existing acquisition path and REQ-M1ACQ-022 preserves the staging-only boundary; no D4/D5 publication or D3 core contract is changed. |
| Mermaid rendering | NOT VERIFIED | Diagrams were reviewed as source text only and were not rendered with a Mermaid tool. |
| Implementation acceptance | PASS (synthetic) | Implemented in commit `4e9ed11` ("feat(tp-m1): wire production acquisition composition"): `TpM1AcquisitionHost` is exposed via Spring over a host-supplied `TpM1AcquisitionComposition` seam, and the host/configuration wiring is verified by `TpM1AcquisitionCompositionTest`, `TpM1AcquisitionHostTimescaleM1StagerIntegrationTest`, `TimescaleM1StagerAccessTest`, and `TimescaleM1StagerIntegrationTest`. No licensed live-data run has been executed; the open items in the Open decisions row below remain unverified. |
| Maintainer approval | APPROVED | `SPEC-M1-ACQ-001` approved 2026-12-21 with the task 1.7 implementation (commit `4e9ed11`) and the G1 approval; the S7 grilling decisions are accepted. Point-in-time: the U1/G1 external-vendor-correspondence caveat remains (see §0 Open decisions); no licensed run has been authorized or executed. |
| Open decisions / assumptions | OPEN | Vendor correspondence caveat for U1/G1; no fixed production account/dataset/date/deadline/max-attempt values (caller-supplied at runtime; production stager requires UUID dataset syntax); hardcoded `MassiveContractCodec.MULTIPLIERS` fallback out of 1.7 scope; persistent purge/evidence storage out of scope; CSV replay digest pinning belongs to task 2.1; database revocation gating uses the database `clock_timestamp()` wall clock, so decision-time alignment with the stager's injected clock is required before licensed use; `TpM1AcquisitionHost` already translates composition-visible I/O/input failures to sanitized outcomes without path-bearing diagnostics. |

## Rights-Ceremony Removal Ruling Amendment (2026-12-24)

The maintainer ruling recorded as source S9 removed the platform's self-imposed rights/permission ceremony (implemented on branch `tp-m1-rights-ceremony-removal`, commits `590eed5` + remediation `fc0b846`, full gate GREEN, 1057 tests). Possession of a valid vendor API key is the access authority. This amendment preserves the approved body of `SPEC-M1-ACQ-001` — fail-closed composition, sanitized diagnostics, staging-only boundary, lazy-construction mechanics, environment-only credentials, the fixed `massive`/`MNQZ6` target, and caller-supplied rights label/account/source propagation (§8.4 frozen rights) — and supersedes only the entitlement-evidence surface:

- **Retired collaborators:** `EntitlementGate`, `EntitlementEvidence`, and `EntitlementLookup` no longer exist; `OriginRevocationGate` (origin authenticity + revocation only) replaces them at the host gate sites. Statements about constructing or checking an "entitlement gate" — BF-M1ACQ-03/04, AF-M1ACQ-002, the SEQ-M1ACQ-001/002 participants and messages, the §3 Authorization-and-governance bullet, the §4 runtime-validation obligations, the §8.2 Lazy-construction and Governance-inputs rows, and EP-M1ACQ-003 — read as origin verification + revocation checks under the STRICT policy seam; the §8.1 Host-supplied-collaborator definition is amended accordingly.
- **Superseded obligation fragments:** REQ-M1ACQ-009's entitlement-evidence collaborator and coverage elements (validity window, approval reference, verified retention controls, operations/dataset-range matrix); REQ-M1ACQ-011's entitlement/retention-evidence denial clauses (its origin-verification and purge-evidence clauses survive); EX-M1ACQ-002's entitlement-evidence cases (unknown-origin denial behavior survives via origin verification); AC-M1ACQ-004's expired/wrong-scope-entitlement and unverified-retention given-cases (unknown-origin, missing-revocation-gate, and purge cases survive); BR-M1ACQ-002's "current validated authority" reads as verified origin + non-revoked state + complete purge evidence.
- **Unchanged survivors:** purge-evidence obligations (REQ-M1ACQ-010, EX-M1ACQ-003), revocation obligations (REQ-M1ACQ-012/013, EX-M1ACQ-004), the stager's frozen-metadata-derived `STORE` scope authorization (REQ-M1ACQ-017 — the downstream licensed-access gate persists under its post-ruling origin/revocation semantics), request-construction guards including the blank-rights-reference rejection (REQ-M1ACQ-023), and every sanitization/fail-closed guarantee. Nothing in this amendment authorizes a licensed run or confers G2 eligibility.
