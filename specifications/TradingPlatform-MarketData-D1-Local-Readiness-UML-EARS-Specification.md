# D1 — Local research environment: UML + EARS specification

## 0. Document metadata

| Field | Value |
|---|---|
| Specification | `SPEC-MDL-001` |
| Version | `0.1` |
| Status | DRAFT — open decisions pending |
| Scope | Market-data POC v0.2, D1; local `BACKTEST` only |

| Source | Evidence used |
|---|---|
| S1 | [D1 draft plan](../docs/superpowers/plans/2026-12-18-timescaledb-d1-local-readiness.md): opt-in profile, readiness checks, entitlement before side effects, regression scenarios. Plan-specific refinements remain draft. |
| S2 | [v0.2 addendum](MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md), §§1–2, §4 item 6, MD-027 and the real-data readiness prerequisite in MD-032. |
| S3 | [CSV POC baseline](MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-CSV-POC-Specification-v0.1.md), §5.5, MD-002 and MD-026. |
| S4 | [v0.2 design and use cases](../docs/superpowers/specs/2026-12-18-timescaledb-market-data-poc-design.md#use-case-catalog-and-subcases) (from repo root: `docs/superpowers/specs/…`), D1, UC-01/UC-01.1 and UC-08.1. The design is a draft. |
| S5 | [Accepted market-data spec](../openspec/specs/market-data/spec.md), P1-R01 and P1-R09; existing behavior inspected using CodeGraph: [`TradingApplication.application()`](../trading-app/src/main/java/com/melg/trading/app/TradingApplication.java#L48), [`TradingProperties`](../trading-app/src/main/java/com/melg/trading/app/TradingProperties.java#L8), [`MarketDataProperties`](../trading-app/src/main/java/com/melg/trading/app/MarketDataProperties.java#L16), and [`ReplayConfiguration.replay()`](../trading-app/src/main/java/com/melg/trading/app/ReplayConfiguration.java#L46). |

**Provenance:** *Confirmed* means explicitly stated in a source specification or accepted baseline. *Derived* means required to preserve a sourced outcome, with the derivation recorded. *Proposed* means a refinement from the draft design or plan for review here. This document does not approve real-data use.

**Open decisions:** Exact supported PostgreSQL/TimescaleDB versions, migration revision, grant matrix, runtime profile selector, and operator diagnostic labels are to be fixed before implementation and acceptance. The evidence approval process, input format, and verified retention and purge controls for real data must be established before enabling real-data operations. No real credentials or licensed records are needed for D1 acceptance.

**Codebase baseline (P0–P6):** The following behavior exists and is tested in the current repository (`trading-platform` clean revision). Everything else in this specification is forward-looking and requires D1 implementation.

| What exists today | Evidence |
|---|---|
| `BACKTEST` mode enforced at startup; any other mode rejects with `MarketDataInputException` before opening a market-data source. | `TradingProperties` (mode field, `BACKTEST` default), `TradingApplicationTest`, `P6StrictConfigurationTest` |
| CSV-only market-data input; no datasource, JDBC, or database dependency. | `MarketDataProperties` (9 CSV/offline fields), all module `pom.xml` files (zero database artifacts), POC specification v0.1 §9 decision D03: "CSV only; no database" |
| Strict configuration validation with `rejectUnknownKeys` for root and nested namespaces. | `TradingApplication.application()` initializer: `trading`, `trading.market-data`, `trading.backtesting`, `trading.strategies`, `trading.strategies.jadecap` |
| Synthetic replay without credentials; all P0–P6 acceptance tests run offline with network disabled. | `SyntheticReplayTest`, `P4FixtureReplayTest`, `P5JadeCapReplayTest`, `P5CombinedReplayTest`; the P6 packaged replay runner executes under enforced network isolation per `docs/p6-evaluation.md` |
| Existing reporting produces nine deterministic run artifacts — six CSV, one JSONL, and two JSON including the canonical `run-manifest.json` — composed by `ReportRenderer` and published by `BacktestingEngine` during `ReplayConfiguration.replay()`. | `ReplayConfiguration.replay()`, `BacktestingEngine.execute()`, `ReportRenderer.successArtifacts()` |

**What D1 adds (not yet present):** `DatabaseProfileConfiguration`, `DatabaseReadiness`, `DataAccessGate`, `EntitlementGate`, `AccessScope`, PostgreSQL/TimescaleDB dependencies, Flyway migrations, Testcontainers tests, and a `profile` selector in `TradingProperties`. These are specified in the [D1 draft plan](../docs/superpowers/plans/2026-12-18-timescaledb-d1-local-readiness.md) and the class names are proposals, not committed interfaces. Ruling update (2026-12-24): `EntitlementGate` was implemented and later replaced by `OriginRevocationGate` (origin authenticity + revocation only) per the rights-ceremony removal ruling ([record](../docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-ruling.md)); the entitlement-evidence obligations elsewhere in this draft are superseded accordingly — see the ruling note at the end of this document. The spec-to-codebase mapping (validated against `TradingApplication`, `TradingProperties`, `MarketDataProperties`, `BacktestingProperties`, `ReplayConfiguration`, and every `pom.xml`) identified two critical gaps: **F-CRIT-1** — none of the D1 runtime components above exists, and `TradingProperties` has no `profile` selector; **F-CRIT-2** — no database, JDBC, Flyway, or Testcontainers dependency is declared in any module (see the dependency inventory gap in §3).

## 1. Use case definition

| Definition | UC-MDL-001 — Start the local database profile | UC-MDL-002 — Authorize a market-data operation |
|---|---|---|
| Catalog mapping | UC-01 / UC-01.1 | UC-08.1, part of UC-08 |
| Primary actor | Data operator | Data operator for acquisition and storage; researcher for replay |
| Supporting actors | Local database operator provisions the service, migrations, and access roles. | Rights administrator provides written account-specific evidence and its validity and retention scope. |
| System boundary | Trading application, including profile selection and DB readiness verification. The local TimescaleDB service supplies readiness facts at this boundary. | Trading application, including the entitlement decision. Downstream provider calls, protected DB access, and archive access occur only after that decision. |
| Trigger | The data operator starts the application. | A caller requests acquisition, storage, or replay for a source and dataset or planned range. |
| In scope | Explicit profile selection, local compatibility and permissions, fail-closed startup, and preservation of the offline path. | Distinguishing trusted synthetic inputs from licensed data; deciding scoped access before touching protected resources; sanitized denial. |
| Out of scope | M1 import, snapshot publication, provider discovery, and live or paper trading. | Provider authentication, acquisition pacing, paid requests, physical purge, revocation of active sessions, and licensed benchmark execution. |
| Dependencies | The DB profile depends on local TimescaleDB/PostgreSQL, a declared supported schema, and separate migration and least-privilege operational access. The offline profile does not depend on the DB. | Licensed operations depend on current applicable written rights and verified retention and purge controls. A DB-backed operation also depends on UC-MDL-001 reaching ready. |

## 2. Flow of events

### 2.1 Basic flows

| Step | Actor or system action | Associated requirements |
|---|---|---|
| BF-MDL-01 | The data operator starts in `BACKTEST` and explicitly selects the DB profile. The Trading Platform validates mode before DB work and selects the requested profile. | REQ-MDL-001 |
| BF-MDL-02 | The Trading Platform verifies that the configured service is local before using it. It obtains readiness facts, then checks compatibility, UTC, migrations, and the effective identity's grants. | REQ-MDL-002, REQ-MDL-003, REQ-MDL-004, REQ-MDL-005, REQ-MDL-014 |
| BF-MDL-03 | Once the checks pass, the Trading Platform reports DB readiness. Readiness does not grant rights for an operation or start ingestion. | REQ-MDL-006 |
| BF-MDL-04 | The caller requests an operation for a stated source, access scope, and input classification. The Trading Platform evaluates the request at its decision instant before any protected side effect. | REQ-MDL-009 |
| BF-MDL-05 | For a licensed request, the Trading Platform verifies that evidence and retention controls cover the operation and requested scope. It authorizes only that operation and scope. | REQ-MDL-010 |
| BF-MDL-06 | The Trading Platform returns the decision so the caller can proceed within the authorized scope, subject to any separate readiness prerequisite. | REQ-MDL-006, REQ-MDL-010, REQ-MDL-011 |

**SEQ-MDL-001 — Startup and profile selection.** The incompatible branch represents any failed readiness check.

```mermaid
sequenceDiagram
    actor O as Data operator
    participant P as Trading Platform
    participant D as Local database
    O->>P: Start with mode and profile
    alt Mode is not BACKTEST
        P-->>O: Reject startup before opening a market-data source
    else Offline profile selected or DB profile absent
        P-->>O: Continue existing offline startup without DB access
    else DB profile explicitly selected
        alt Endpoint is local
            P->>D: Obtain compatibility and readiness facts
            alt Database and effective role pass validation
                D-->>P: Readiness facts
                P-->>O: DB profile ready
            else Unreachable or a readiness check fails
                P-->>O: Startup blocked with sanitized reason
            end
        else Endpoint is not local
            P-->>O: Startup blocked before connecting
        end
    end
```

**SEQ-MDL-002 — Entitlement decision.** The authorized real-data branch is verified with synthetic evidence and guarded collaborator doubles; its depiction does not authorize a real-data run.

```mermaid
sequenceDiagram
    actor A as Operator or researcher
    participant P as Trading Platform
    participant E as Local entitlement evidence
    A->>P: Request acquisition, storage, or replay
    P->>P: Determine trusted input classification and scope
    alt Trusted synthetic input
        P-->>A: Authorize without vendor credentials
    else Licensed input with verifiable classification
        P->>E: Check rights and retention coverage at decision instant
        E-->>P: Evidence or missing coverage
        alt Entire operation and scope covered
            P-->>A: Authorize requested scope only
        else Invalid, expired, incomplete, or unreadable evidence
            P-->>A: Deny before protected access
        end
    else Input provenance cannot be established
        P-->>A: Deny before protected access
    end
```

### 2.2 Alternative flows

| Flow | Branch and guard | Outcome |
|---|---|---|
| AF-MDL-01 | At BF-MDL-01, the DB profile is not selected. | Continue existing offline startup with no DB connection or DB initialization. End UC-MDL-001 on the offline path. REQ-MDL-007. |
| AF-MDL-02 | At BF-MDL-04, input is verifiably synthetic. | Authorize without vendor credentials or real-data evidence; resume at BF-MDL-06. This does not bypass DB readiness when the DB profile is selected. REQ-MDL-011. |

### 2.3 Unwanted behavior / exception flows

| Flow | Branch and condition | Response, outcome, and recovery |
|---|---|---|
| EX-MDL-01 | BF-MDL-01: mode is not `BACKTEST`. | Reject startup before opening any market-data source. Correct the mode and start again. REQ-MDL-001. |
| EX-MDL-02 | BF-MDL-02: service is unreachable or nonlocal, version or extension is unsupported, effective DB timezone is wrong, migration state is incomplete/failed, or effective grants are wrong. | Report a sanitized startup failure identifying the failed readiness category. Terminate the selected DB startup before ingestion; do not fall back to CSV or synthetic replay. For a nonlocal service, reject before connecting. Correct the flagged infrastructure or configuration, then start again. REQ-MDL-008, REQ-MDL-013, REQ-MDL-014. |
| EX-MDL-03 | BF-MDL-04 or BF-MDL-05: input classification is unverified, or required evidence is missing, unreadable, expired, or narrower than the request. | Deny the requested operation before any provider call, protected DB operation, or archive open/write. Do not silently narrow the request or substitute another dataset. Submit a new, properly scoped request after correcting the evidence. REQ-MDL-009, REQ-MDL-010, REQ-MDL-012, REQ-MDL-013. |

### 2.4 Supplementary interaction diagrams

N/A: SEQ-MDL-001 and SEQ-MDL-002 show all material D1 interaction branches. No persistent dataset lifecycle transition is in scope.

## 3. Special requirements

- **Isolation and privilege:** local database only, least-privilege operational roles, and migration authority separate from application roles. Deployment uses a protected local volume. The app receives credentials externally; readiness and denial diagnostics must remain safe to inspect. See REQ-MDL-002, REQ-MDL-005, and REQ-MDL-013.
- **Compatibility:** test a pinned supported PostgreSQL/TimescaleDB combination before declaring readiness. Verify the unchanged offline smoke path with networking disabled. No latency objective is specified for D1; the full licensed cold-run target belongs to D6.
- **Dependency inventory gap:** The `pom.xml` and `trading-app/pom.xml` contain zero database, JDBC, Flyway, or Testcontainers dependencies as of the P6 baseline. D1 requires the following Maven coordinates to be pinned before implementation: PostgreSQL JDBC driver, Flyway Core, Testcontainers (PostgreSQL module), and the TimescaleDB Docker image digest. These are not yet in the dependency management section.
- **Verification environment:** use a real local TimescaleDB instance for DB readiness and trusted synthetic fixtures, local evidence doubles, and side-effect probes for rights checks. The D1 plan's Compose, Flyway, and Testcontainers choices are implementation guidance.

## 4. Preconditions

- The caller has a local Trading Platform installation and can request startup or present an operation scope.
- The normal DB path assumes the operator has provisioned the service and run migrations. Their correctness and availability are runtime checks, not prerequisites that may be presumed true by the application. Likewise, input provenance, rights evidence, evidence validity, and scope are evaluated at runtime.

## 5. Postconditions

| Outcome | Guarantee |
|---|---|
| DB ready | The declared local DB profile has passed all readiness checks. No ingestion, publication, or licensed access is implied by the readiness result. |
| Offline path | Existing offline startup proceeds without initializing or connecting to a DB. |
| Startup rejected | The operator receives a diagnostic; no ingestion starts and no alternate profile is chosen as a fallback. Unsupported mode opens no market-data source. |
| Access authorized | The caller receives permission for the requested operation and covered scope only, subject to separate readiness controls. The check itself does not fetch, store, or replay data. |
| Access denied | The caller receives a sanitized reason, and no provider call, protected DB operation, or archive read/write occurs for that request. Infrastructure readiness probes and access to local evidence metadata are not protected market-data operations. |

## 6. Extension points

N/A: no optional D1 use-case extension is defined. Later collection, staging, and replay use cases invoke UC-MDL-002 as a mandatory gate. Database-backed use cases also require the ready state from UC-MDL-001.

## 7. Business rules and invariants

| ID | Rule | Requirement references |
|---|---|---|
| BR-MDL-001 | The DB profile is an explicit local `BACKTEST` choice. Only a selected profile can initiate its startup checks. | REQ-MDL-001, REQ-MDL-007, REQ-MDL-008, REQ-MDL-014 |
| INV-MDL-001 | Infrastructure readiness and authorization to handle licensed data are independent. Neither decision grants the other. | REQ-MDL-006, REQ-MDL-009, REQ-MDL-010 |
| BR-MDL-002 | Written evidence must cover the account, source, operation, dataset or full planned range, and decision instant, with compatible permissions for the intended local storage, non-display research, derivation, retention, backups, and purge as applicable. | REQ-MDL-010, REQ-MDL-012 |
| INV-MDL-002 | An unverified input cannot use the synthetic exception merely because a caller labels it synthetic. | REQ-MDL-011, REQ-MDL-012 |

## 8. Domain and interface contracts

### 8.1 Logical inputs and outcomes

| Contract | Semantics |
|---|---|
| Startup request | Effective mode and profile selection. Results: existing offline path, ready DB profile, or rejected startup. No public CLI flag name is required by this spec. |
| Readiness facts | Local connection, pinned server and extension compatibility, effective UTC timezone, expected completed migration revision, and effective grants for the selected role. The selected application role needs its operational grants but not migration authority. |
| Entitlement request | Operation `ACQUIRE`, `STORE`, or `REPLAY`; input origin; source identity; dataset identity or planned range; account identity where licensed; one decision instant. Time is compared as UTC instants. Scope checks cover the whole request. |
| Entitlement evidence | Written approval reference, scope, and validity, plus evidence of applicable retention controls. At or after a documented expiry instant the evidence is expired; a different source, account, operation, dataset, or range does not satisfy the request. |
| Entitlement decision | Authorization for the exact requested scope, or denial with a sanitized reason. It is not a transferable credential. |

### 8.2 EARS requirements

"Trading Platform" names the system in each requirement. Requirements are split into two tables by implementation status: §8.2.1 lists requirements whose behavior already exists and is tested in the P0–P6 codebase; §8.2.2 lists D1-only behavior that does not yet exist and requires implementation. The Provenance column in both tables follows §0: *Confirmed* means the obligation is explicitly stated in a source specification or accepted baseline — it does not assert that current code implements the obligation; *Derived* and *Proposed* carry their §0 meanings.

#### 8.2.1 Existing behavior — maps to the P0–P6 codebase

| ID | Provenance | Requirement | Existing evidence |
|---|---|---|---|
| REQ-MDL-001 | Confirmed | IF the effective startup mode is other than `BACKTEST`, THEN the Trading Platform shall reject startup before opening any market-data source. | `TradingProperties` record; `TradingApplicationTest`; `P6StrictConfigurationTest` |
| REQ-MDL-007 | Derived | WHERE the DB profile is not selected, the Trading Platform shall continue the existing offline startup without initializing or connecting to a DB. | `ReplayConfiguration.replay()` CSV path; `SyntheticReplayTest`; `P4FixtureReplayTest` |
| REQ-MDL-011 | Confirmed | WHEN a market-data request is verified as synthetic, the Trading Platform shall authorize it without requiring vendor credentials or licensed-data evidence. | All P0–P6 synthetic fixtures run without credentials; `MarketDataInputException` for config errors only |
| REQ-MDL-013 | Confirmed | WHEN the Trading Platform reports a readiness failure or entitlement denial, the Trading Platform shall emit a diagnostic identifying the reason without exposing credentials or protected market-data values. | `MarketDataInputException.forProperty()` emits property-name diagnostics that never carry a file path (file is null for configuration failures); `P6StrictConfigurationTest` asserts strict-configuration rejection diagnostics |

#### 8.2.2 D1-only behavior — requires implementation (provenance per §0)

| ID | Provenance | Requirement | Implementation plan reference |
|---|---|---|---|
| REQ-MDL-002 | Confirmed | WHEN the DB profile starts, the Trading Platform shall verify that the selected local PostgreSQL server and TimescaleDB extension match the declared pinned compatibility requirements. | D1.1: `DatabaseReadiness.verify()`; `DatabaseReadinessTest.compatibleMigratedDbIsReady` |
| REQ-MDL-003 | Proposed | WHEN the DB profile starts, the Trading Platform shall verify that the effective application database session timezone is UTC. | D1.1: Session configuration integration test |
| REQ-MDL-004 | Confirmed | WHEN the DB profile starts, the Trading Platform shall verify the expected schema migration revision has completed successfully. | D1.1: Flyway migration verification |
| REQ-MDL-005 | Confirmed | WHEN the DB profile starts, the Trading Platform shall verify that the effective application identity has the grants required by its selected operational role without migration authority. | D1.1: Permission integration tests |
| REQ-MDL-006 | Derived | WHILE any required DB readiness check is incomplete, the Trading Platform shall block DB-profile ingestion. | D1.1: Startup integration test with ingestion probe |
| REQ-MDL-008 | Confirmed | IF a required DB readiness check fails, THEN the Trading Platform shall terminate that DB-profile startup without selecting a substitute profile. | D1.1: `selectedDbProfileUnreachableFailsWithoutFallback` |
| REQ-MDL-009 | Confirmed | WHEN a market-data acquisition, storage, or replay operation is requested, the Trading Platform shall resolve its entitlement decision before any protected side effect of that operation. | D1.2: `DataAccessGate.require(AccessScope, Instant)` |
| REQ-MDL-010 | Confirmed | WHILE the input is licensed, WHEN an entitlement decision is made, the Trading Platform shall authorize the request only if current written evidence and verified retention controls cover the full requested scope. | D1.2: `EntitlementGate` scope and retention checks |
| REQ-MDL-012 | Derived | IF input provenance or the applicable licensed scope cannot be verified, THEN the Trading Platform shall deny the requested operation. | D1.2: `EntitlementGateTest.missingExpiredOrWrongScopeDeniedBeforeAccess` |
| REQ-MDL-014 | Derived | IF the configured DB endpoint cannot be established as local, THEN the Trading Platform shall reject the endpoint without attempting to connect. | D1.1: `DatabaseReadinessTest` nonlocal endpoint case |

## 9. Acceptance scenarios

| ID | Requirements | Given / When / Then |
|---|---|---|
| AC-MDL-001 | REQ-MDL-002–006 | **Given** a supported local service with its extension, UTC session, completed migration, and proper operational role, **when** the DB profile starts, **then** it reaches ready; an ingestion probe is blocked until all checks pass. |
| AC-MDL-002 | REQ-MDL-002, REQ-MDL-006, REQ-MDL-008, REQ-MDL-013, REQ-MDL-014 | **Given** an unreachable or nonlocal service, an unsupported server or extension, or an absent extension (independent cases), **when** DB startup is attempted, **then** it fails with the corresponding safe reason, zero ingestion calls, and no offline fallback. For the nonlocal case, assert zero DB connection attempts. |
| AC-MDL-003 | REQ-MDL-003–006, REQ-MDL-008 | **Given** a non-UTC DB session, an unapplied or failed expected migration, a missing operational grant, or an operational role with migration authority (independent cases), **when** DB startup is attempted, **then** readiness is rejected before ingestion without profile substitution. The timezone case verifies the proposed refinement. |
| AC-MDL-004 | REQ-MDL-007 | **Given** a valid existing P0 synthetic or P1 CSV fixture and no DB profile, **when** the packaged replay runs with networking disabled, **then** it completes with its existing fixture result and a startup probe observes zero DB initializations or connection attempts. |
| AC-MDL-005 | REQ-MDL-001 | **Given** an explicit DB profile and `LIVE`, `PAPER`, or an unrecognized mode, **when** startup is attempted, **then** it is rejected before any market-data source opens. |
| AC-MDL-006 | REQ-MDL-009, REQ-MDL-010 | **Given** test evidence marked current for one licensed source, eligible account, operation and dataset or range with verified test retention controls, **when** the scoped authorization check is invoked, **then** it authorizes only that scope, and no protected collaborator is reached before the decision. No licensed records or vendor connection are used. |
| AC-MDL-007 | REQ-MDL-009–010, REQ-MDL-012 | **Given** each of absent, unreadable, expired, wrong account/source, wrong operation, wrong dataset, partly overlapping range, or unverified retention controls, **when** the applicable acquire, store, or replay request is evaluated, **then** it is denied with zero provider, protected DB, and archive calls. Include the exact expiry instant as a boundary case. |
| AC-MDL-008 | REQ-MDL-009, REQ-MDL-011, REQ-MDL-012 | **Given** trusted synthetic fixtures and no vendor credentials or licensed evidence, **when** access is requested, **then** authorization succeeds. **Given instead** unknown or licensed-origin content with a synthetic label and no applicable license, **when** access is requested, **then** the request is denied before protected access. |
| AC-MDL-009 | REQ-MDL-013 | **Given** failing DB connection metadata and failing entitlement evidence that contain test credential sentinels, **when** readiness and access errors are reported, **then** each diagnostic identifies the failure category without the sentinels or a protected-data value. |

## 10. Traceability & verification matrix

| Requirement ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
|---|---|---|---|---|---|
| REQ-MDL-001 | S5 P1-R01, confirmed | UC-MDL-001 / BF-MDL-01, EX-MDL-01 | SEQ-MDL-001 | AC-MDL-005 | Packaged application startup test |
| REQ-MDL-002 | S2 §2, MD-027; confirmed | UC-MDL-001 / BF-MDL-02, EX-MDL-02 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-002 | `DatabaseReadinessTest.compatibleMigratedDbIsReady` (to be created) |
| REQ-MDL-003 | S1 D1.1 and S2 §2 timezone check; proposed UTC session criterion | UC-MDL-001 / BF-MDL-02, EX-MDL-02 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-003 | `DatabaseReadinessTest` session configuration case (to be created) |
| REQ-MDL-004 | S2 MD-027; confirmed | UC-MDL-001 / BF-MDL-02, EX-MDL-02 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-003 | Flyway migration verification test (to be created) |
| REQ-MDL-005 | S2 §2, MD-027; confirmed least-privilege operational roles | UC-MDL-001 / BF-MDL-02, EX-MDL-02 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-003 | `DatabaseReadinessTest` permission case (to be created) |
| REQ-MDL-006 | S2 MD-027, derived from readiness before ingestion | UC-MDL-001 / BF-MDL-03 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-002, AC-MDL-003 | `DatabaseReadinessTest` startup with ingestion probe (to be created) |
| REQ-MDL-007 | S2 §1 and S5 P1-R09: derived to keep offline use independent of DB outage | UC-MDL-001 / AF-MDL-01 | SEQ-MDL-001 | AC-MDL-004 | Offline system smoke test and connection probe |
| REQ-MDL-008 | S2 MD-027 negative case; confirmed | UC-MDL-001 / EX-MDL-02 | SEQ-MDL-001 | AC-MDL-002, AC-MDL-003 | `DatabaseReadinessTest.missingExtensionWrongVersionOrGrantsFail` (to be created) |
| REQ-MDL-009 | S2 §1 and S3 MD-002; confirmed | UC-MDL-002 / BF-MDL-04, EX-MDL-03 | SEQ-MDL-002 | AC-MDL-006, AC-MDL-007, AC-MDL-008 | `EntitlementGateTest` authorization contract with side-effect probes (to be created) |
| REQ-MDL-010 | S2 §1, §4 item 6 and S3 §5.5, MD-002; confirmed | UC-MDL-002 / BF-MDL-05, EX-MDL-03 | SEQ-MDL-002 | AC-MDL-006, AC-MDL-007 | `EntitlementGateTest` scope, expiry, and retention-control cases (to be created) |
| REQ-MDL-011 | S2 §1 and S3 MD-002 positive/negative scope; confirmed | UC-MDL-002 / AF-MDL-02 | SEQ-MDL-002 | AC-MDL-008 | Synthetic input authorization contract test |
| REQ-MDL-012 | S2 §1 and S3 MD-002; derived because unknown provenance or insufficient evidence cannot establish permission | UC-MDL-002 / EX-MDL-03 | SEQ-MDL-002 | AC-MDL-007, AC-MDL-008 | `EntitlementGateTest.missingExpiredOrWrongScopeDeniedBeforeAccess` (never created under that name; post-ruling equivalent coverage: `OriginRevocationGateTest` denial paths + `DatabaseRevocationAccessTest`) |
| REQ-MDL-013 | S3 MD-026 and S5 startup diagnostics; confirmed sanitized-diagnostic precedent | UC-MDL-001 and UC-MDL-002 / EX-MDL-02, EX-MDL-03 | SEQ-MDL-001, SEQ-MDL-002 | AC-MDL-002, AC-MDL-009 | Diagnostic and secret-sentinel tests |
| REQ-MDL-014 | S2 §2; derived because local-only deployment cannot rely on first contacting a nonlocal service | UC-MDL-001 / BF-MDL-02, EX-MDL-02 | SEQ-MDL-001 | AC-MDL-002 | `DatabaseReadinessTest` nonlocal endpoint case (to be created) |

## 11. Quality gate

| Check | Result | Basis |
|---|---|---|
| Six-section core and supplemental structure | PASS | Two defined use cases, numbered paths, exceptions, and outcomes under sections 1–6; requirements and acceptance under sections 8–10. |
| Atomicity and provenance | PASS | Every requirement has one named subject, a bounded obligation, a source and provenance, and an observable verification method. The UTC criterion is still proposed. |
| Traceability and references | PASS | Each requirement has an acceptance and verification mapping; each acceptance scenario identifies its requirements. |
| Flows and diagram consistency | CONDITIONAL PASS | Spec internal consistency only: diagram branches match text descriptions. No codebase mapping was verified during this structural inspection. |
| Spec-to-codebase mapping | PASS | Validated against `TradingApplication`, `TradingProperties`, `MarketDataProperties`, `BacktestingProperties`, `ReplayConfiguration`, and `pom.xml`. Two critical gaps identified (F-CRIT-1, F-CRIT-2) and documented in the Codebase Baseline (§0). |
| Diagram rendering | NOT VERIFIED | Mermaid source is included; rendering is separate from structural inspection. |
| Runtime acceptance and licensed-data readiness | NOT VERIFIED | This is a specification; D1 checks have not run, and no actual licensed evidence or retention qualification is asserted. |
| Stakeholder approval | NOT VERIFIED | Draft status. Open implementation and real-data decisions are listed in §0. Status advances to READY_FOR_REVIEW only after open decisions are resolved. |

## D4 amendment (2026-12-19)

SPEC-MDP-001 extends D1's snapshot-publication boundary and narrows the operational grant model without rewriting the historical D1 acceptance evidence. Operational writer/reader roles no longer hold direct DML/SELECT on the generation registry, M1 staging, D4 aggregate/roll, or publication-evidence relations; V003–V006 expose migrator-owned, search-path-pinned controlled interfaces instead. Readiness validates migrations through V006, effective narrowed grants, function security, and pointer/evidence constraints. The reader may call only the published-only snapshot read functions (`current_snapshot_id`, `snapshot_metadata`, `snapshot_bars`) besides Flyway history reads; `STORE` preparation/publication and `REPLAY` reads remain separate D1 application decisions. REQ-MDL-005/006 are amended in that respect: readiness verifies the role's current required interface grants and blocks DB-profile ingestion while any check is incomplete.

## Rights-ceremony removal ruling note (2026-12-24)

The governance classes proposed in this draft have since evolved: `EntitlementGate` was implemented and later replaced by `OriginRevocationGate` (origin authenticity + revocation only) per the maintainer's rights-ceremony removal ruling ([record](../docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-ruling.md); branch `tp-m1-rights-ceremony-removal`, commits `590eed5` + remediation `fc0b846`, full gate GREEN). The [v0.2 draft](market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md) carries the full supersession amendment; summary: the written entitlement-evidence obligations (the REQ-MDL-009/010 lineage in both drafts) are superseded — access authority is possession of a valid vendor API key, and in-process enforcement narrows to origin-authenticity + revocation checks before protected side effects. The `EntitlementGateTest` verification citations in the traceability matrix were never realized under that name; post-ruling equivalent coverage lives in `OriginRevocationGateTest` and `DatabaseRevocationAccessTest`. Sanitized-diagnostic obligations (the REQ-MDL-013 lineage) and all DB-readiness obligations are unchanged.
