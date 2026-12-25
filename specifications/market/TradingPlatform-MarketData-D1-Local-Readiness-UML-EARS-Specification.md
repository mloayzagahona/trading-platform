# D1 — Local research environment: UML + EARS specification

## 0. Document metadata

| Field | Value |
|---|---|
| Specification | `SPEC-MDL-001` |
| Version | `0.2` — plan-derived revision |
| Status | **DRAFT** — proposed choices require stakeholder approval |
| Scope | D1 of the v0.2 market-data POC; local `BACKTEST` only |

| Source | Evidence |
|---|---|
| S1 | [D1 implementation plan](../../docs/superpowers/plans/2026-12-18-timescaledb-d1-local-readiness.md), tasks D1.1 and D1.2 and proposed decisions. |
| S2 | [D1 specification v0.1](../TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), stable IDs, prior obligations, and acceptance scenarios. |
| S3 | [v0.2 design catalog](../../docs/superpowers/specs/2026-12-18-timescaledb-market-data-poc-design.md#use-case-catalog-and-subcases), UC-01.1 and UC-08.1, and [v0.2 addendum](../MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md), MD-027 and the readiness prerequisite in MD-032. |
| S4 | [CSV baseline](../MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-CSV-POC-Specification-v0.1.md), MD-002 and MD-026; [accepted market-data behavior](../../openspec/specs/market-data/spec.md), P1-R01 and P1-R09. |

**Provenance:** Confirmed = stated by a source specification; Derived = necessary to preserve a sourced outcome; Proposed = supplied by the draft plan and awaiting approval. These labels do not assert that the capability is implemented or verified.

**Open decisions:** Confirm the profile selector, endpoint policy, version/schema pins, role grants, effective UTC check, and operator diagnostics proposed in §3. The production entitlement evidence format, approval process, and verified retention/purge controls are deferred real-data gates; per the 2026-12-24 rights-ceremony removal ruling the entitlement-evidence evaluation itself is retired (see the amendment at the end of this document), leaving approval process and retention/purge controls as operator-level concerns. No licensed inputs, real credentials, or vendor contact are needed for D1 verification.

## 1. Use case definition

| Definition | UC-MDL-001 — Start the local database profile | UC-MDL-002 — Authorize a market-data operation |
|---|---|---|
| Primary actor | Data operator | Data operator for acquisition/storage; researcher for replay |
| Supporting actors | Local database operator provisions the service, applies migrations and assigns roles. | Rights administrator supplies written account-specific evidence. |
| System boundary | The Trading Platform selects a startup path and verifies the local database service. Provisioning and schema migration are operator activities outside runtime startup. | The Trading Platform classifies input and decides requested access. Provider calls, protected database operations, and archive access are downstream of the decision. |
| Trigger | Start the Trading Platform with an effective mode and profile. | Request `ACQUIRE`, `STORE`, or `REPLAY` for a source and a dataset or planned range. |
| In scope | Preserve existing offline startup; verify DB compatibility, schema, and role; report readiness or a sanitized failure. | Decide access for trusted synthetic inputs and evaluate scoped test evidence for licensed requests without reaching protected resources. |
| Out of scope | Ingestion, collection, publication, DB replay, and live or paper trading. | Production licensed authorization enablement, provider authentication, revocation of active readers, physical purge, and licensed benchmarks. |
| Dependencies | Selected DB profile uses a pinned local PostgreSQL/TimescaleDB installation and a separately completed schema migration. Offline startup does not depend on it. | Evidence and trusted provenance are required where applicable. An authorized operation that uses the DB also requires a ready DB profile. |

## 2. Flow of events

### 2.1 Basic flows

| Step | Actor or system action | Requirements |
|---|---|---|
| BF-MDL-01 | The operator requests DB startup in `BACKTEST`. The Trading Platform validates mode and selects one unambiguous profile. | REQ-MDL-001, REQ-MDL-015 |
| BF-MDL-02 | The Trading Platform validates locality before connecting, then checks server/extension compatibility, effective UTC session, completed schema revision, and effective role access. | REQ-MDL-002, REQ-MDL-003, REQ-MDL-004, REQ-MDL-005, REQ-MDL-014 |
| BF-MDL-03 | The Trading Platform reports readiness only after validation completes. The D1 DB startup ends without replay or ingestion. | REQ-MDL-006, REQ-MDL-016 |
| BF-MDL-04 | The caller supplies operation, source, and scope. The Trading Platform establishes input origin from trusted metadata, without opening protected data. | REQ-MDL-009, REQ-MDL-012 |
| BF-MDL-05 | For licensed-origin input, the Trading Platform checks that written evidence and retention controls cover the whole scope at the decision instant. | REQ-MDL-010 |
| BF-MDL-06 | The Trading Platform returns authorization for the exact scope when coverage is verified. D1 demonstrates this branch with test evidence only. | REQ-MDL-009, REQ-MDL-010, REQ-MDL-011 |

**SEQ-MDL-001 — Startup and readiness**

```mermaid
sequenceDiagram
    actor O as Data operator
    participant P as Trading Platform
    participant D as Local database service
    O->>P: Start with mode and profile
    alt Unsupported mode or invalid profile selection
        P-->>O: Reject before opening a market-data source
    else Offline path
        P-->>O: Continue existing startup without touching a DB
    else Database path
        alt Endpoint is local
            P->>D: Read infrastructure readiness facts
            alt All readiness checks pass
                D-->>P: Compatibility, session, schema, and access facts
                P-->>O: Ready, no replay or ingestion
            else Readiness fails
                P-->>O: Sanitized failure, no profile substitution
            end
        else Locality cannot be established
            P-->>O: Reject endpoint without connecting
        end
    end
```

**SEQ-MDL-002 — Authorization before protected access**

```mermaid
sequenceDiagram
    actor A as Operator or researcher
    participant P as Trading Platform
    participant E as Trusted entitlement metadata
    A->>P: Request an operation for a source and scope
    P->>P: Establish input origin from trusted metadata
    alt Verified synthetic origin
        P-->>A: Authorize without licensed-data credentials or evidence
    else Licensed origin
        P->>E: Verify full scope at the decision instant
        alt Evidence and retention controls cover the request
            E-->>P: Covered (test evidence only in D1)
            P-->>A: Authorize only the requested scope
        else Evidence does not establish permission
            P-->>A: Deny before protected access
        end
    else Unverified origin
        P-->>A: Deny before protected access
    end
```

### 2.2 Alternative flows

| Flow | Guard and outcome |
|---|---|
| AF-MDL-01 | At BF-MDL-01, no DB profile is selected. Continue the established P0 synthetic or P1 CSV path as appropriate without initializing or connecting to a DB. REQ-MDL-007. |
| AF-MDL-02 | At BF-MDL-04, trusted metadata verifies synthetic origin. Authorize without a vendor credential or licensed-data evidence; continue to BF-MDL-06. This does not waive DB readiness. REQ-MDL-011. |

### 2.3 Unwanted behavior / exception flows

| Flow | Condition, response, and recovery |
|---|---|
| EX-MDL-01 | At BF-MDL-01, reject a mode other than `BACKTEST` or, under the proposed selector, unknown or conflicting profile configuration before opening any source. Correct configuration and restart. REQ-MDL-001, REQ-MDL-015. |
| EX-MDL-02 | At BF-MDL-02, reject a nonlocal or unverifiable endpoint without connecting. On an unreachable service, incompatible server/extension, invalid session, missing or failed migration, or insufficient or elevated operational grants, end DB startup with a sanitized diagnostic and no fallback. Correct the infrastructure and restart. REQ-MDL-008, REQ-MDL-013, REQ-MDL-014. |
| EX-MDL-03 | At BF-MDL-04–05, deny an unverified origin or missing, unreadable, expired, or insufficient evidence before touching any protected resource. Do not silently narrow scope. Correct evidence or submit a new scoped request. REQ-MDL-009, REQ-MDL-010, REQ-MDL-012, REQ-MDL-013. |

### 2.4 Supplementary interaction diagrams

N/A: the two sequence diagrams cover all material D1 interactions. D1 does not mutate a dataset or introduce a persistent lifecycle.

## 3. Special requirements

- **Security and privacy:** Keep the DB local, separate migration authority from operational access, inject credentials externally, and prevent credential or protected-value disclosure in failure output.
- **Verification:** Use a real pinned local TimescaleDB service for compatibility, schema, and effective access checks. Use trusted synthetic fixtures with networking disabled for legacy replay, and synthetic entitlement evidence and side-effect probes for access checks. No D1 latency target is supplied; the cold benchmark belongs to D6.

### Proposed technical parameters from S1

These are testable plan choices for review. They do not become binding by inclusion here.

| Decision | Proposal |
|---|---|
| Profile and endpoint | `trading.profile` accepts `offline` (default) or `timescaledb`. Only the DB path binds `trading.database.host`, `.port`, `.name`, and `.role`. Only `127.0.0.1` and `::1` are accepted endpoint hosts; reject URLs and multiple hosts. Reject DB selection combined with legacy CSV/backtesting configuration. |
| Compatibility and migration | PostgreSQL major `17`, TimescaleDB extension `2.23.1`, and successful packaged migration `001` in `market_data`. Candidate image: `docker.io/timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31`. The existing Spring Boot `4.2.0` BOM pins JDBC `42.7.14`, Flyway Core/PostgreSQL `12.11.0`, and Testcontainers PostgreSQL `2.0.5`. Runtime compatibility is unverified. |
| Effective role and session | Separate `market_data_migrator`, `market_data_reader`, and `market_data_writer`. Reader and writer can connect, use the schema, and inspect migration history; only the writer can insert/update generation metadata. Neither operational role can modify history/current pointers, own or create objects in the protected schema, or act as migrator, including via inherited rights. A non-UTC effective session fails the proposed check; startup does not silently correct it. |
| Operator output | Success marker `DatabaseReady profile=timescaledb`. Failure categories `DB_ENDPOINT_NOT_LOCAL`, `DB_UNREACHABLE`, `DB_INCOMPATIBLE`, `DB_TIMEZONE`, `DB_SCHEMA`, `DB_ROLE`, and `DATA_ACCESS_DENIED`. Do not emit raw URLs, exception causes containing sensitive values, or raw evidence. |
| Evidence integration | An in-process lookup supplies test evidence. D1 exposes no production mechanism for granting licensed access; approval of evidence and retention controls remains separate. |

## 4. Preconditions

The caller can submit a startup request or an operation scope. The normal DB path assumes prior provisioning, but compatibility, schema, grants, locality, and reachability are checked at runtime. Authorization evidence, origin, and scope are likewise inputs to validate, never preconditions presumed true.

## 5. Postconditions

| Outcome | Observable guarantee |
|---|---|
| DB ready | All selected-profile checks passed. The D1 startup ends successfully without reading market-data rows, ingesting data, starting replay, or granting licensed access. |
| Offline startup | The established fixture path continues and makes no DB initialization or connection attempt. |
| Startup rejected | Startup fails; no ingestion, replay, or alternate profile is started. Mode, endpoint, and profile failures are rejected before opening the relevant source or connection. |
| Access authorized | The decision covers only the requested operation and scope; it does not itself acquire, store, or replay data. A DB operation still needs DB readiness. |
| Access denied | No provider call, protected database operation, or archive access occurs for the denied request. A safe diagnostic identifies the reason. |

## 6. Extension points

N/A: no optional extension is defined. Later collection, storage and replay use UC-MDL-002 as a required gate, and DB-backed actions require UC-MDL-001 readiness.

## 7. Business rules and invariants

| ID | Rule | Requirements |
|---|---|---|
| BR-MDL-001 | DB startup is an explicit local `BACKTEST` choice; the DB and offline paths are mutually exclusive. | REQ-MDL-001, REQ-MDL-007, REQ-MDL-008, REQ-MDL-014, REQ-MDL-015 |
| INV-MDL-001 | Infrastructure readiness and permission to handle data are separate. Neither is evidence for the other. | REQ-MDL-006, REQ-MDL-009, REQ-MDL-010, REQ-MDL-016 |
| BR-MDL-002 | Written evidence must cover the account, source, operation, entire dataset or range, and decision instant, with applicable local storage, research, derivation, retention, backup and purge permissions. Expiry is exclusive. | REQ-MDL-010, REQ-MDL-012 |
| INV-MDL-002 | A caller-supplied synthetic label is not evidence of synthetic origin. | REQ-MDL-011, REQ-MDL-012 |

## 8. Domain and interface contracts

| Contract | Inputs and outcomes |
|---|---|
| Startup | Effective mode and profile, plus selected-profile settings. Outcome is legacy offline startup, DB ready, or startup rejected. Readiness probes inspect infrastructure facts and do not read protected market-data rows. |
| Authorization | Operation `ACQUIRE`, `STORE`, or `REPLAY`; input reference; source; account for licensed data; either a dataset identity or nonempty planned range; one decision instant. |
| Evidence | Trusted synthetic provenance or written scope and validity for licensed input with verified retention controls. For licensed evidence, the decision instant must be before expiry, and an overlapping range alone is insufficient. |
| Decision | Permission for the exact scope, or sanitized denial with no protected side effect. An authorization result is not a reusable credential. |

### EARS requirements

| ID | Provenance | Obligation |
|---|---|---|
| REQ-MDL-001 | Confirmed | IF the effective startup mode is other than `BACKTEST`, THEN the Trading Platform shall reject startup before opening any market-data source. |
| REQ-MDL-002 | Confirmed | WHEN the DB profile starts, the Trading Platform shall verify PostgreSQL and TimescaleDB extension compatibility against the declared pin. |
| REQ-MDL-003 | Proposed | WHEN the DB profile starts, the Trading Platform shall verify that the effective application database session timezone is UTC. |
| REQ-MDL-004 | Confirmed | WHEN the DB profile starts, the Trading Platform shall verify that the expected schema migration has completed successfully. |
| REQ-MDL-005 | Confirmed | WHEN the DB profile starts, the Trading Platform shall verify that the effective identity has its required operational grants without direct or inherited migration authority. |
| REQ-MDL-006 | Derived | WHILE required DB readiness checks are incomplete, the Trading Platform shall block DB-profile ingestion. |
| REQ-MDL-007 | Derived | WHERE the DB profile is not selected, the Trading Platform shall preserve existing offline startup without initializing or connecting to a DB. |
| REQ-MDL-008 | Confirmed | IF a required DB readiness check fails, THEN the Trading Platform shall terminate DB startup without selecting another profile. |
| REQ-MDL-009 | Confirmed | WHEN an acquisition, storage, or replay operation is requested, the Trading Platform shall decide entitlement before any protected side effect of that operation. |
| REQ-MDL-010 | Confirmed | WHILE the input is licensed, WHEN deciding entitlement, the Trading Platform shall authorize the request only if current written evidence and verified retention controls cover the entire requested scope. |
| REQ-MDL-011 | Confirmed | WHEN the Trading Platform verifies synthetic origin, the Trading Platform shall authorize the request without requiring vendor credentials or licensed-data evidence. |
| REQ-MDL-012 | Derived | IF origin or applicable licensed scope cannot be verified, THEN the Trading Platform shall deny the requested operation. |
| REQ-MDL-013 | Confirmed | WHEN reporting a readiness failure or access denial, the Trading Platform shall identify the reason without exposing credentials or protected market-data values. |
| REQ-MDL-014 | Derived | IF the configured DB endpoint cannot be established as local, THEN the Trading Platform shall reject it without attempting to connect. |
| REQ-MDL-015 | Proposed | IF startup specifies an unknown profile or combines the DB profile with legacy CSV/backtesting settings, THEN the Trading Platform shall reject startup before opening any market-data source. |
| REQ-MDL-016 | Proposed | WHEN D1 DB startup passes all readiness checks, the Trading Platform shall report readiness and end the startup command without dispatching replay or ingestion. |

## 9. Acceptance scenarios

| ID | Requirements | Given / When / Then |
|---|---|---|
| AC-MDL-001 | REQ-MDL-002, REQ-MDL-003, REQ-MDL-004, REQ-MDL-005, REQ-MDL-006, REQ-MDL-016 | **Given** a pinned local service with compatible versions, a completed migration, UTC session, and a valid reader or writer identity, **when** the DB profile starts, **then** readiness is reported only after the checks and the command ends with zero replay, ingestion, or protected row access. |
| AC-MDL-002 | REQ-MDL-002, REQ-MDL-006, REQ-MDL-008, REQ-MDL-013, REQ-MDL-014 | **Given** independently an unreachable or nonlocal endpoint, wrong server or extension version, or missing extension, **when** DB startup is attempted, **then** it fails with a safe reason, no ingestion, and no fallback. The nonlocal case makes zero connection attempts. |
| AC-MDL-003 | REQ-MDL-003, REQ-MDL-004, REQ-MDL-005, REQ-MDL-006, REQ-MDL-008 | **Given** independently a non-UTC session, pending or failed expected migration, missing grant, or effective access to the migration role, **when** DB startup is attempted, **then** readiness fails before ingestion with no profile substitution. |
| AC-MDL-004 | REQ-MDL-007 | **Given** a valid P0 synthetic or P1 packaged CSV fixture with the DB profile absent, **when** offline replay runs with networking disabled, **then** the expected fixture result is preserved and DB initialization and connection probes both record zero calls. |
| AC-MDL-005 | REQ-MDL-001 | **Given** `LIVE`, `PAPER`, or an unrecognized mode with the DB profile selected, **when** startup is attempted, **then** it fails before opening any market-data source. |
| AC-MDL-006 | REQ-MDL-009, REQ-MDL-010 | **Given** current test evidence covering the exact licensed-origin scope and applicable test retention controls, **when** authorization is evaluated, **then** only that scope is granted and a protected collaborator probe cannot run before the decision. |
| AC-MDL-007 | REQ-MDL-009, REQ-MDL-010, REQ-MDL-012 | **Given** each licensed operation and independently absent or unreadable evidence, wrong account/source/operation/dataset, partial range coverage, expiry at or before the decision instant, or unverified retention controls, **when** authorization is requested, **then** it is denied before any provider, protected DB, or archive action. |
| AC-MDL-008 | REQ-MDL-009, REQ-MDL-011, REQ-MDL-012 | **Given** trusted synthetic data without licensed-data evidence or vendor credentials, **when** access is requested, **then** the gate authorizes it. **Given** a synthetic label attached to unverified or licensed origin without applicable permission, **when** access is requested, **then** the gate denies it before protected access. |
| AC-MDL-009 | REQ-MDL-013 | **Given** failure inputs containing test credential and protected-value sentinels, **when** DB readiness fails or access is denied, **then** the captured diagnostic identifies the failure without emitting the sentinels. |
| AC-MDL-010 | REQ-MDL-015 | **Given** independently an unknown profile value or a selected DB profile combined with legacy CSV/backtesting settings, **when** startup is attempted, **then** no offline or DB source is opened and no connection is attempted. |

## 10. Traceability & verification matrix

| Requirement ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
|---|---|---|---|---|---|
| REQ-MDL-001 | S2; S4 P1-R01 | UC-MDL-001 / BF-MDL-01, EX-MDL-01 | SEQ-MDL-001 | AC-MDL-005 | Application startup regression |
| REQ-MDL-002 | S2; S3 MD-027 | UC-MDL-001 / BF-MDL-02 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-002 | DB compatibility integration test |
| REQ-MDL-003 | S1 D1.1; S2 proposed | UC-MDL-001 / BF-MDL-02 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-003 | Effective session integration test |
| REQ-MDL-004 | S2; S3 MD-027 | UC-MDL-001 / BF-MDL-02 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-003 | Migration-state integration test |
| REQ-MDL-005 | S2; S3 MD-027 | UC-MDL-001 / BF-MDL-02 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-003 | Effective-grant integration test |
| REQ-MDL-006 | S2; derived from S3 MD-027 check-before-ingestion | UC-MDL-001 / BF-MDL-03, EX-MDL-02 | SEQ-MDL-001 | AC-MDL-001, AC-MDL-002, AC-MDL-003 | Startup side-effect probe |
| REQ-MDL-007 | S2; derived from S4 P1-R09 offline independence | UC-MDL-001 / AF-MDL-01 | SEQ-MDL-001 | AC-MDL-004 | Network-disabled fixture replay and DB probe |
| REQ-MDL-008 | S2; S3 MD-027 negative scenario | UC-MDL-001 / EX-MDL-02 | SEQ-MDL-001 | AC-MDL-002, AC-MDL-003 | Startup failure system test |
| REQ-MDL-009 | S2; S4 MD-002 | UC-MDL-002 / BF-MDL-04, EX-MDL-03 | SEQ-MDL-002 | AC-MDL-006, AC-MDL-007, AC-MDL-008 | Access-gate contract test and protected side-effect probes |
| REQ-MDL-010 | S2; S3 MD-032 readiness; S4 MD-002 | UC-MDL-002 / BF-MDL-05, EX-MDL-03 | SEQ-MDL-002 | AC-MDL-006, AC-MDL-007 | Rights scope, expiry and retention contract tests |
| REQ-MDL-011 | S2; S4 MD-002 synthetic exception | UC-MDL-002 / AF-MDL-02 | SEQ-MDL-002 | AC-MDL-008 | Synthetic authorization contract test |
| REQ-MDL-012 | S2; derived from S4 MD-002 because unverifiable origin or scope cannot establish permission | UC-MDL-002 / EX-MDL-03 | SEQ-MDL-002 | AC-MDL-007, AC-MDL-008 | Denial contract tests |
| REQ-MDL-013 | S2; S4 MD-026 | UC-MDL-001 and UC-MDL-002 / EX-MDL-02, EX-MDL-03 | SEQ-MDL-001, SEQ-MDL-002 | AC-MDL-002, AC-MDL-009 | Failure-output sentinel tests |
| REQ-MDL-014 | S2; derived from S3 local-only deployment | UC-MDL-001 / BF-MDL-02, EX-MDL-02 | SEQ-MDL-001 | AC-MDL-002 | Nonlocal endpoint test with connection probe |
| REQ-MDL-015 | S1 D1.1; proposed profile validation | UC-MDL-001 / BF-MDL-01, EX-MDL-01 | SEQ-MDL-001 | AC-MDL-010 | Configuration rejection system test |
| REQ-MDL-016 | S1 D1.1; proposed readiness-only execution | UC-MDL-001 / BF-MDL-03 | SEQ-MDL-001 | AC-MDL-001 | Normal-entry startup test with workload probes |

## 11. Quality gate

| Check | Result | Basis |
|---|---|---|
| Structure, stable IDs and traceability | PASS | Six-section core and supplemental sections present. Existing D1 identifiers are retained; new decisions get new IDs and explicit scenario coverage. |
| Actor/system boundaries and guarantees | PASS | Provisioning is an actor action, validation is a system obligation, and failure outcomes protect both startup and data-access boundaries. |
| Scenario and diagram consistency | PASS | Branches for offline, invalid startup, nonlocal/rejected DB readiness, synthetic access and licensed denial are represented in the flows and diagrams. |
| Mermaid rendering and D1 runtime acceptance | NOT VERIFIED | Diagram rendering and application/database tests were not run for this specification. |
| Approval and real-data readiness | NOT VERIFIED | §0 decisions are open, and no licensed access or retention qualification is asserted. |

## D4 amendment (2026-12-19)

SPEC-MDP-001 extends D1's snapshot-publication boundary and narrows the operational grant model without rewriting the historical D1 acceptance evidence. Operational writer/reader roles no longer hold direct DML/SELECT on the generation registry, M1 staging, D4 aggregate/roll, or publication-evidence relations; V003–V006 expose migrator-owned, search-path-pinned controlled interfaces instead. Readiness validates migrations through V006, effective narrowed grants, function security, and pointer/evidence constraints. The reader may call only the published-only snapshot read functions (`current_snapshot_id`, `snapshot_metadata`, `snapshot_bars`) besides Flyway history reads; `STORE` preparation/publication and `REPLAY` reads remain separate D1 application decisions. REQ-MDL-005/006 are amended in that respect: readiness verifies the role's current required interface grants and blocks DB-profile ingestion while any check is incomplete.

## Rights-ceremony removal ruling amendment (2026-12-24)

Per the maintainer's rights-ceremony removal ruling ([record](../../docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-ruling.md); also recorded as source S10 in SPEC-M1-LCG-001 and SPEC-M1-PUB-001; implemented on branch `tp-m1-rights-ceremony-removal`, commits `590eed5` + remediation `fc0b846`, full gate GREEN with 1057 tests), the platform no longer evaluates written entitlement evidence: access authority is possession of a valid vendor API key, and in-process enforcement narrows to origin-authenticity + revocation (`OriginRevocationGate` replaces `EntitlementGate`; suspension semantics pinned by `DatabaseRevocationAccessTest`).

Superseded surfaces of this draft (historical design preserved above, not rewritten): the REQ-MDL-009 entitlement-decision obligation and the REQ-MDL-010 written-evidence/retention-coverage condition; their dependent licensed-evidence branches — BF-MDL-04/05/06, the EX-MDL-03 evidence-deficiency cases, AC-MDL-006/AC-MDL-007 licensed-evidence scenarios, the BR-MDL-002 evidence-coverage rule, the §8 Evidence contract's licensed-evidence row, and the SEQ-MDL-002 Licensed-origin branch. Retained and unchanged: the origin-establishment obligations (BF-MDL-04 first clause, REQ-MDL-011/012, INV-MDL-001/002), the decide-before-side-effects ordering (now enforced by origin + revocation checks), the sanitized-diagnostics obligation (REQ-MDL-013 / AC-MDL-009 — vocabulary aligned: "entitlement denial" reads as "access denial"), and every DB-readiness obligation (REQ-MDL-001–008, 014–016). Nothing in this amendment authorizes licensed access or asserts retention qualification.
