# D6 governance and cold acceptance: UML + EARS

## 0. Document metadata

`SPEC-MDG-001` v0.1 candidate · **READY_FOR_REVIEW** · Local `BACKTEST`, synthetic fixtures only; the licensed run remains outside the POC evidence claim.

| Source | Authority and evidence |
|---|---|
| S1 | [Finalized D6 plan](../plans/2026-12-18-timescaledb-d6-governance-acceptance.md) and [D6 plan finalization](../plans/2026-12-20-d6-plan-finalization.md), D6.1–D6.3, UC-to-test mapping, and host-composition contract. |
| S2 | [v0.2 design](2026-12-18-timescaledb-market-data-poc-design.md#uml-use-case-model), UC-08.2 (suspend access), UC-08.3 (purge on termination), UC-08.4 (approve real-data readiness), and UC-09 (verify cold acceptance). The maintainer approved these four use cases as D6's working baseline on 2026-12-20; the design document remains "Draft for approval" for the broader M0–M8 scope. |
| S3 | [TimescaleDB addendum](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md), §§1, 4, 7, MD-022/023/026/032/033; [CSV baseline](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-CSV-POC-Specification-v0.1.md), §§1, 4–7, MD-002/003/006/022/023/026/032/033. |
| S4 | [D1 specification](../../../specifications/market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), REQ-MDL-007/009–013; [D4 specification](2026-12-19-timescaledb-market-data-d4-snapshot-publication-UML-EARS-Specification.md), REQ-MDP-016–019/021–027; [D5 specification](2026-12-20-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md), REQ-MDR-002/020/022 and the D5 host-composition contract in S1. |

**Source status.** Confirmed means explicit in S1–S4. Derived means required by a sourced contract; the matrix gives the rationale. Proposed implementation choices, including revocation hook placement, exact scope/schema shapes, migration layout, and host wiring, remain reviewable and are not binding `shall` obligations. None of the documents grants licensed access or real-data approval.

**Open decisions.** The specification leaves to D6.1/D6.2 review: the internal shape of the revocation scope, where open/read/delivery hooks live, how the D5 host-composition contract is wired into production composition, and the persistence/atomic-write layout for purge evidence. External written rights, operator/provider retention approval, and the licensed benchmark result are evidence gates, not implementation choices.

## 1. Use case definitions

| ID | Primary actor and trigger | Platform responsibility and supporting dependencies |
|---|---|---|
| UC-MDG-001 | Rights administrator records suspension of an affected entitlement scope at an effective instant; a reader, replay, job, or direct database consumer is using or requests affected data. | Authorize the governance operation, record authoritative revocation, deny new affected access, invalidate pins, cancel affected work, stop buffered delivery, and block direct database consumers. Dependencies: D1 access gate, D4/D5 handles and replay, database roles/sessions. |
| UC-MDG-002 | Data operator records termination of applicable rights after suspension and initiates purge. | Inventory tracked copies, evaluate shared artifacts, purge required locations or record a binding exception with dated evidence, keep affected access blocked, and block real-data readiness if revoked data remains recoverable. Dependencies: UC-MDG-001 suspension, storage/archive inventory, database/WAL/backup controls. |
| UC-MDG-003 | Data operator or verifier requests real-data readiness approval for a scope. | Verify current written account-specific rights, verified storage/retention/backup/purge permissions, and purge evidence under separately authorized access; deny and keep development synthetic when evidence is incomplete, expired, or unverifiable. |
| UC-MDG-004 | Verifier starts a synthetic or separately authorized cold acceptance benchmark. | Measure the full cold path from discovery through authoritative database publication of all eight frames, enforce coverage, timing, cache, and pacing rules, report a discriminated result with checkpoint/commit disposition, and keep synthetic and licensed evidence gates separate. |

**Exclusions.** D6 does not change D4 publication authority, roll/eligibility semantics, or the D5 `SnapshotRepository`/`SnapshotHandle` contracts and replay behavior. It does not add production-performance claims, chart/TradingView parity, broker/live trading, multi-contract execution, provider-mixing, or a public CLI/configuration namespace. The licensed run and a measured `<600 s` licensed result remain separate evidence gates outside the `BACKTEST`-only POC scope.

## 2. Flow of events

### 2.1 Basic flows

| Step | Actor and platform interaction | Requirements |
|---|---|---|
| BF-MDG-01 | Rights administrator records suspension for the affected scope at an effective instant. The Trading Platform decides applicable authorization and records the revocation as authoritative. | REQ-MDG-001, REQ-MDG-026 |
| BF-MDG-02 | The Trading Platform denies new affected reads, downloads, replays, and database queries, blocks direct base-table bypass, invalidates affected pins, cancels affected in-flight reads/jobs, and stops buffered delivery from invalidated handles. | REQ-MDG-002, REQ-MDG-003, REQ-MDG-004, REQ-MDG-008, REQ-MDG-009 |
| BF-MDG-03 | The Trading Platform terminates affected database sessions, or disables the relevant shared reader role when sessions cannot be isolated, and restores unaffected access only after the affected path is blocked. | REQ-MDG-005, REQ-MDG-006, REQ-MDG-007 |
| BF-MDG-04 | At UC-MDG-002, after suspension, the data operator records termination. The Trading Platform inventories every tracked location containing affected data and evaluates shared artifacts against remaining authorized references. | REQ-MDG-010, REQ-MDG-013 |
| BF-MDG-05 | The Trading Platform removes required affected copies or records a binding exception, records dated purge evidence without revoked payload values, keeps affected access blocked, and treats repeated purge as safe. | REQ-MDG-011, REQ-MDG-012, REQ-MDG-015 |
| BF-MDG-06 | At UC-MDG-003, the operator or verifier requests real-data readiness. Under separately authorized access, the Trading Platform validates current written account-specific rights, verified storage/retention/backup/purge permissions, and purge evidence for the exact scope. | REQ-MDG-016, REQ-MDG-018, REQ-MDG-026 |
| BF-MDG-07 | The Trading Platform grants real-data readiness only when the evidence is complete and no recoverable copy would defeat revocation; otherwise it denies and keeps development/validation synthetic. | REQ-MDG-014, REQ-MDG-017 |
| BF-MDG-08 | At UC-MDG-004, the verifier starts a cold benchmark. The Trading Platform starts timing immediately before discovery, uses no prior provider cache, and drives the real collection, staging, validation, aggregation, and publication path under the frozen pacing policy. | REQ-MDG-019, REQ-MDG-021, REQ-MDG-026 |
| BF-MDG-09 | The Trading Platform stops timing after the authoritative database commit is acknowledged or reconciled, checks timing, scope, frame coverage, strict coverage, and pacing, then reports the discriminated result with committed-generation or checkpoint disposition. | REQ-MDG-019, REQ-MDG-020, REQ-MDG-022, REQ-MDG-023 |
| BF-MDG-10 | The Trading Platform keeps the licensed gate unverified until separately authorized and measured; a synthetic or stub result cannot satisfy it. | REQ-MDG-024 |

### 2.2 Alternative flows

| Branch | Guard and outcome |
|---|---|
| AF-MDG-001 | At BF-MDG-02–03, suspension affects only a subset and affected readers can be isolated. Unaffected access remains available or resumes only after the affected path is blocked. Continue at BF-MDG-04 or the caller's next action. |
| AF-MDG-002 | At BF-MDG-04–05, a shared artifact also serves remaining authorized references. The Trading Platform evaluates those references before purge handling and records evidence or a binding exception; it does not claim purge completion while affected data remains recoverable. Continue at BF-MDG-06. |
| AF-MDG-003 | At BF-MDG-05, purge or evidence recording is retried after completion or interruption. The Trading Platform preserves blocked access and the recorded evidence without reviving access. End the retry. |
| AF-MDG-004 | At BF-MDG-08–09, a complete synthetic fixture with compliant pacing and complete strict coverage finishes at 540 seconds. It passes the timing rule as a synthetic result and continues at BF-MDG-10 without becoming licensed evidence. |
| AF-MDG-005 | Before any D6 use case, the default offline/P0–P1 path is selected. The Trading Platform preserves existing behavior with zero DB initialization, DB connection, or vendor request and does not enter D6 composition. End. |

### 2.3 Unwanted behavior and exception flows

| Branch | Guard and outcome |
|---|---|
| EX-MDG-001 | At BF-MDG-03, affected database sessions cannot be isolated immediately. Disable the relevant shared reader role until affected reads are stopped, then restore unaffected access per AF-MDG-001. |
| EX-MDG-002 | At BF-MDG-02, an affected reader, replay, or job is buffered or in flight. Invalidate the pin, stop further delivery, cancel the work, and report a sanitized outcome; no affected event is delivered after suspension. End the affected work. |
| EX-MDG-003 | At BF-MDG-01 or BF-MDG-06–08, a protected operation is unverified, expired, or outside the authorized D1 scope. Deny before the protected side effect without fallback and return a safe category. Correct scope/evidence and retry. |
| EX-MDG-004 | At BF-MDG-04–05, a required copy cannot be purged, remains recoverable from WAL/backup, or cannot be demonstrated as deleted. Record the evidence/binding exception, keep access blocked, and block real-data readiness until remediation. |
| EX-MDG-005 | At BF-MDG-06–07, written rights, retention/restore controls, or purge evidence are missing, incomplete, expired, or unverified. Deny real-data readiness and keep development/validation synthetic. |
| EX-MDG-006 | At BF-MDG-09, the benchmark takes 600 seconds or more, lacks a required product/timeframe/two-month strict scope, violates pacing, uses cached provider data, attempts truncation or bypass, or cannot confirm the authoritative commit. Report failure with checkpoint or committed-generation disposition; do not accept the run or bypass limits. |
| EX-MDG-007 | At BF-MDG-10, a synthetic or stub result is offered as licensed evidence. Keep the licensed gate unverified; do not substitute the synthetic result for separate authorization and measurement. |
| EX-MDG-008 | While recording any D6 failure or denial, sanitize diagnostics so they identify the safe category without credentials, filesystem paths, raw URLs, protected values, or unsanitized causes. |

### 2.4 UML interaction views

**SEQ-MDG-001. Suspend access (UC-MDG-001)**

```mermaid
sequenceDiagram
    actor A as Rights administrator
    participant P as Trading Platform
    participant R as Reader / replay / job
    participant D as Database
    A->>P: Suspend affected scope at effective instant
    alt Unauthorized or invalid request
        P-->>A: Deny with safe category (no state change)
    else Authorized suspension recorded
        P->>P: Record authoritative revocation
        P-->>R: Deny new affected access and invalidate pins
        P-->>R: Stop buffered replay and cancel in-flight work
        alt Affected sessions isolatable
            P->>D: Terminate affected sessions
        else Sessions not immediately isolatable
            P->>D: Disable relevant shared reader role
        end
        P-->>R: No fallback or base-table bypass
    end
```

**SEQ-MDG-002. Purge and evidence (UC-MDG-002)**

```mermaid
sequenceDiagram
    actor O as Data operator
    participant P as Trading Platform
    participant I as Tracked location inventory
    O->>P: Record termination for affected scope
    P->>P: Ensure suspension is effective first
    P->>I: Inventory DB, aggregates, archives, caches, derived and recovery copies
    I-->>P: Locations, shared-artifact references, recoverability facts
    alt Required purge or restore control unresolved
        P->>P: Record binding exception and dated evidence
        P-->>O: Affected access stays blocked; real-data readiness blocked
    else Required copies removed
        P->>P: Record dated evidence without revoked payload values
        P-->>O: Sanitized purge outcome; access stays blocked
    end
```

**SEQ-MDG-003. Real-data readiness (UC-MDG-003)**

```mermaid
sequenceDiagram
    actor O as Operator / verifier
    participant P as Trading Platform
    participant E as External rights and retention evidence
    O->>P: Request real-data readiness for exact scope
    alt D1 scope denied
        P-->>O: Deny before protected validation
    else Scope authorized
        P->>E: Validate written rights, storage/retention/backup/purge controls, purge evidence
        E-->>P: Current complete evidence or gap
        alt Evidence missing, incomplete, expired, or recoverable copy remains
            P-->>O: Deny readiness; keep development and validation synthetic
        else Evidence complete for scope
            P-->>O: Permit real-data readiness only for covered scope
        end
    end
```

**SEQ-MDG-004. Cold benchmark (UC-MDG-004)**

```mermaid
sequenceDiagram
    actor V as Verifier
    participant P as Trading Platform
    participant S as Local stub or authorized provider
    participant D as Authoritative DB
    V->>P: Start cold benchmark
    P->>P: Start timing immediately before discovery
    P->>S: Execute cold discovery and paced collection without prior cache
    S-->>P: Frozen pages, schedules, and source evidence
    P->>D: Stage, validate, aggregate, and publish through the real path
    D-->>P: Commit acknowledgement or authoritative reconciliation
    P->>P: Stop timing after authoritative commit is confirmed
    alt Complete scope, strict coverage, pacing, and elapsed < 600 s
        P-->>V: Pass with elapsed, attempts, coverage, disposition, and discriminator
    else Timeout, scope gap, pacing violation, or unconfirmed commit
        P-->>V: Fail with checkpoint or committed-generation disposition and discriminator
    end
    opt No separate licensed authorization and measurement
        P-->>V: Licensed gate remains unverified; synthetic result cannot satisfy it
    end
```

**SM-MDG-001. Access and purge lifecycle**

```mermaid
stateDiagram-v2
    [*] --> ACTIVE
    ACTIVE --> SUSPENDED: suspension recorded
    SUSPENDED --> PURGE_INVENTORY: termination recorded
    PURGE_INVENTORY --> PURGED: required copies removed and evidence recorded
    PURGE_INVENTORY --> BLOCKED: required purge or restore control unresolved
    BLOCKED --> PURGE_INVENTORY: retry after remediation
    PURGED --> PURGED: repeated purge keeps access denied
```

The state names are logical governance states, not prescribed database enum values. `SUSPENDED`, `PURGED`, and `BLOCKED` continue to deny affected access until a valid authorization/readiness decision says otherwise.

## 3. Special requirements

- **Time semantics.** Revocation effective instants, target dates, and readiness decision instants use UTC instants; operator-facing display follows [ADR 0002](../../../architecture/adr/0002-replay-and-new-york-time.md) in `America/New_York` with the effective offset. Cold elapsed duration is measured from immediately before discovery to confirmed authoritative publication; replay decisions remain logical-time based.
- **Security and observability.** Failure and denial diagnostics expose only a safe category and bounded metadata such as counts, timing, status, and hashes. They do not include credentials, filesystem paths, raw URLs, protected market-data values, or unsanitized causes.
- **Fail-closed governance.** No synthetic fixture, local stub result, or caller-supplied label proves real-data approval or physical purge. Missing or unverifiable evidence blocks real-data readiness.
- **Cold performance target.** A complete cold run succeeds only with elapsed time strictly less than 600 seconds, complete strict coverage for all eight frames and all four products over at least two calendar months, and compliant pacing. No additional numeric latency target is defined for suspension or purge; "immediately" means before further affected protected access or event delivery.
- **Physical purge boundary.** SQL deletion alone does not establish removal from physical storage, WAL, or backups. Operator/provider-approved retention and purge controls are external evidence; the synthetic drill verifies application behavior without substituting for that approval.
- **Scope and preservation.** Automated checks use synthetic fixtures and a local stub. The default offline/P1 path remains DB- and vendor-free. `SnapshotRepository` and `SnapshotHandle` contracts do not change.

## 4. Preconditions

- D1 access/readiness contracts, D4 publication authority, and D5 pinned replay contracts are available. D4 and D5 remain the owners of publication, eligibility, ordering, and store selection.
- The D5 host-composition contract is available for D6 integration: explicit store suppliers, trusted coverage lookup, dataset authorization callbacks, and the single-writer-per-profile assumption. S1 records that this contract is currently exercised only by test fixtures; D6 must compose against a real host composition before relying on it.
- A caller's claimed scope, origin, approval, purge status, or elapsed time is not trusted without validation. External rights and retention approvals are absent unless explicitly supplied and current.
- Automated tests have a synthetic entitlement scope, synthetic snapshots and purge targets, a local source stub, and a controllable timer. A licensed benchmark additionally requires separate written authorization and real-provider access outside the POC.

## 5. Postconditions

- **Suspension success.** Authoritative revocation is recorded; affected new access, buffered delivery, and in-flight work are blocked or cancelled; affected handles are invalidated; direct DB consumers cannot bypass the denial; no fallback store or path is selected. If a shared role was disabled, unaffected access returns only after the affected path is blocked.
- **Purge success.** Every tracked location is inventoried; required affected copies are removed or covered by a recorded binding exception; dated evidence excludes revoked payload values; access remains blocked even after retries. Any unresolved recovery path leaves real-data readiness blocked.
- **Readiness success.** Real-data operations are permitted only for a scope with current, verified written rights and retention/restore/purge controls and complete purge evidence; absence or expiry denies the operation and preserves synthetic-only development.
- **Cold benchmark success.** A complete, compliant run finishes in strictly less than 600 seconds and reports its elapsed time, attempts, coverage, committed generation, and synthetic/licensed discriminator. Failure does not undo a landed authoritative publication; it reports the checkpoint or committed-generation disposition and never claims acceptance.
- **Failure guarantees.** Revocation, purge, readiness denial, or benchmark failure leaves authoritative D4/D5 state unchanged, reports only sanitized information, and never activates CSV/DB fallback or a newer/older pointer.

## 6. Extension points

- EP-MDG-001. UC-MDG-001 extends D1 entitlement gates, D4/D5 open/read boundaries, and D5 replay delivery with revocation checks. Hook placement remains a D6.1 design decision.
- EP-MDG-002. UC-MDG-002 follows UC-MDG-001 suspension; UC-MDG-003 consumes its purge evidence. Termination never starts purge before suspension is effective.
- EP-MDG-003. UC-MDG-004 drives the existing D3 collection through D4 staging, aggregation, and publication path. It does not use a parallel benchmark-only publication shortcut.
- EP-MDG-004. The D5 host-composition contract in S1 is an extension seam for D6.1 revocation/purge hooks and must be satisfied by a real composition, not test-only wiring.

## 7. Business rules and invariants

| Rule | Meaning and requirements |
|---|---|
| BR-MDG-001 / INV-MDG-001 | A suspension is authoritative for its scope from the effective instant: affected new reads, direct DB access, buffered delivery, in-flight work, and fallback paths stop or are denied. Hook placement is open, but the observable denial is not. REQ-MDG-001–REQ-MDG-009. |
| BR-MDG-002 | Termination requires a tracked inventory and evidence; SQL deletion alone is insufficient. Shared artifacts are evaluated against remaining authorized references, binding exceptions keep use blocked, and repeated purge cannot revive access. REQ-MDG-010–REQ-MDG-015. |
| INV-MDG-002 | Revoked data recoverable from WAL, backup, or another recovery path blocks real-data readiness until a compliant purge or retention control is demonstrated. REQ-MDG-014, REQ-MDG-017. |
| BR-MDG-003 | Real-data readiness requires current written account-specific rights plus verified storage, retention, backup, and purge controls for the exact scope. Synthetic execution or stub results never substitute for that evidence. REQ-MDG-016–REQ-MDG-018. |
| BR-MDG-004 / INV-MDG-003 | Cold acceptance requires strictly less than 600 seconds, complete strict coverage for all eight frames/four products/two-month minimum, compliant pacing, no prior cache, and no truncation or bypass. Synthetic timing is not licensed evidence. REQ-MDG-019–REQ-MDG-024. |
| INV-MDG-004 | D4 publication authority and D5 snapshot/replay contracts remain unchanged. D6 denial, purge, readiness, or benchmark failure never rolls back a landed DB publication or activates fallback. REQ-MDG-009, REQ-MDG-030. |
| INV-MDG-005 | D6 controls preserve permitted synthetic `BACKTEST` behavior, including `SYNTHETIC` origins, and the default offline/P0–P1 path keeps zero DB and vendor activity. REQ-MDG-027, REQ-MDG-029. |
| BR-MDG-005 | Authorization is decided before protected side effects, and every diagnostic sanitizes credentials, paths, raw URLs, and protected values. REQ-MDG-025, REQ-MDG-026. |

## 8. Domain contracts and EARS requirements

- **Revocation contract.** `RevocationScope` identifies the entitlement/data affected by a suspension and the effective instant; its exact shape and persistence layout are D6.1 design decisions. The authoritative revocation decision is consulted before affected open, read, replay-delivery, and direct DB access. Existing D1/D4/D5 contracts already expose open-time `SnapshotAccess` gating and D5 store selection; S1 records that `TimescaleSnapshotHandle.find` currently checks range and contract only and that revocation hook placement across the open gate, handle reads, and replay delivery is a D6.1 decision. `EntitlementGate` continues to authorize verified `SYNTHETIC` origins so revocation does not break the synthetic `BACKTEST` path.
- **Host composition.** S1 pins the inherited D5 host contract: the `ResearchReplayRunner` constructor's `Map<Store, Supplier<SnapshotRepository>>` stores and `BiFunction<Store, DatasetId, PlannedRange> trustedCoverage`, the `Inputs` authorization callbacks supplied to `CanonicalCsvSnapshotRepository` through those store suppliers, and the single-writer-per-profile assumption. D6 controls must compose against a real host composition rather than only test fixtures.
- **Purge and evidence.** Inventory covers database rows, aggregate materializations, archive/files, caches, derived/reconstructible results, and WAL/backup/recovery artifacts. Shared artifacts require evaluation of remaining authorized references. Evidence is dated, per inventoried location, free of revoked payload values, and distinguishes deletion from a binding exception. Physical retention and restore-control approval is external evidence; the synthetic drill proves only application behavior.
- **Readiness contract.** Real-data readiness is separate from per-request D1 entitlement. Readiness requires current written account-specific rights and verified storage/retention/backup/purge controls for the exact scope, checked under separately authorized access at the decision instant. Expiry is exclusive, consistent with D1. Any unresolved recoverability blocks readiness and real-data use.
- **Benchmark contract.** The cold benchmark uses the frozen D3/D4 path with no prior provider cache. Timing begins immediately before discovery and ends only after the authoritative DB commit of all eight frames is acknowledged or reconciled. Coverage requires all eight frames for NQ, ES, YM, and GC over at least two calendar months plus configured warmup with strict coverage and frozen pacing compliance (at least 15 seconds between attempt starts and at most four attempts per rolling 60 seconds, honoring `Retry-After` and the frozen deadline). Results carry status, elapsed time, attempt metrics, coverage, disposition, and a synthetic/licensed discriminator. Failure records a checkpoint or committed-generation disposition; a landed commit remains authoritative. The licensed run and measured `<600 s` result are separate evidence gates outside the `BACKTEST`-only POC scope.
- **Proposed implementation shape (not binding).** The D6 plan proposes `RevocationCoordinator.suspend`, `DatasetPurgeCommand.terminate`, `RealDataReadiness.require`, `ColdBenchmarkRunner.run`, and `V007__revocable_access.sql`, with `DatabaseReadinessMigrationVerifier` extended for V007. The specification binds the observable obligations below, not those names or signatures.

| ID | EARS obligation |
|---|---|
| REQ-MDG-001 | WHEN the rights administrator records a suspension for an affected scope at an effective instant, the Trading Platform shall make that revocation authoritative for the scope from that instant. |
| REQ-MDG-002 | WHEN a caller requests a new affected read, download, replay, or database query after suspension is effective, the Trading Platform shall deny it before protected access and before returning any data. |
| REQ-MDG-003 | WHILE a suspension is effective, the Trading Platform shall invalidate affected pins and cancel affected in-flight reads and jobs. |
| REQ-MDG-004 | WHEN buffered replay uses an invalidated affected handle after suspension, the Trading Platform shall stop delivering further events before the next event. |
| REQ-MDG-005 | WHEN suspension affects active database sessions, the Trading Platform shall terminate the affected sessions before serving further affected reads. |
| REQ-MDG-006 | IF affected database sessions cannot be isolated immediately, THEN the Trading Platform shall disable the relevant shared reader role until affected reads are stopped. |
| REQ-MDG-007 | WHEN a shared role is disabled for suspension isolation, the Trading Platform shall restore unaffected access only after the affected path is blocked. |
| REQ-MDG-008 | WHILE a scope is suspended or terminated, the Trading Platform shall block direct database consumers from bypassing the denial through base tables or alternate paths. |
| REQ-MDG-009 | WHEN an affected read or replay is denied, the Trading Platform shall not substitute another store, generation, or cached path. |
| REQ-MDG-010 | WHEN termination is recorded for an affected scope, the Trading Platform shall ensure suspension is effective first and inventory all tracked locations containing affected data, including database rows, aggregates, archives, caches, derived results, and recovery artifacts. |
| REQ-MDG-011 | WHEN purging an inventoried location, the Trading Platform shall remove the required affected copies or record a binding exception and shall record dated purge evidence without revoked payload values. |
| REQ-MDG-012 | IF a binding exception prevents deletion, THEN the Trading Platform shall keep affected use blocked and shall not treat the exception as readiness approval or access permission. |
| REQ-MDG-013 | WHEN an artifact contains both affected and unaffected data, the Trading Platform shall evaluate remaining authorized references before purge handling and shall not claim purge completion while affected data remains recoverable. |
| REQ-MDG-014 | IF affected data remains recoverable from WAL, backup, or another recovery path, THEN the Trading Platform shall block real-data readiness until a compliant purge or retention control is demonstrated. |
| REQ-MDG-015 | WHEN termination purge is retried or repeated, the Trading Platform shall preserve blocked access and recorded evidence without reviving access. |
| REQ-MDG-016 | WHEN a real-data operation or readiness check is requested, the Trading Platform shall require current written account-specific rights and verified storage, retention, backup, and purge permissions covering the exact scope at the decision instant. |
| REQ-MDG-017 | IF required rights, permissions, purge evidence, or restore-control evidence is missing, incomplete, expired, or unverified, THEN the Trading Platform shall deny real-data readiness and keep development and validation synthetic. |
| REQ-MDG-018 | WHEN validating real-data readiness prerequisites, the Trading Platform shall perform validation under separately authorized access and shall not treat synthetic results or caller claims as written rights or retention approval. |
| REQ-MDG-019 | WHEN starting a cold benchmark, the Trading Platform shall start elapsed-time measurement immediately before discovery and stop it only after the authoritative database commit of all eight frames is acknowledged or reconciled. |
| REQ-MDG-020 | WHEN evaluating a cold benchmark, the Trading Platform shall accept success only if elapsed time is strictly less than 600 seconds, all eight frames for NQ, ES, YM, and GC cover at least two calendar months with strict coverage, and request pacing complies with the frozen rate policy. |
| REQ-MDG-021 | WHEN running a cold benchmark, the Trading Platform shall use no prior provider cache and shall not truncate input or bypass rate limits or deadlines to meet the target. |
| REQ-MDG-022 | IF a cold benchmark reaches 600 seconds or more, lacks a required product, frame, range, or strict coverage, violates pacing, or cannot confirm the authoritative commit, THEN the Trading Platform shall report failure with a checkpoint or committed-generation disposition and shall not accept the run. |
| REQ-MDG-023 | WHEN reporting a cold benchmark result, the Trading Platform shall include status, elapsed time, attempt metrics, product and timeframe coverage, committed-generation or checkpoint disposition, and a synthetic/licensed discriminator. |
| REQ-MDG-024 | WHILE licensed authorization and measurement are absent, the Trading Platform shall mark the licensed benchmark unverified and shall not let a synthetic or stub result satisfy the licensed acceptance gate. |
| REQ-MDG-025 | WHEN reporting a revocation, purge, readiness, or benchmark outcome, the Trading Platform shall emit sanitized diagnostics with safe categories, counts, timing, status, and hashes without credentials, filesystem paths, raw URLs, protected market-data values, or unsanitized causes. |
| REQ-MDG-026 | WHEN a revocation, purge, readiness, or benchmark operation crosses a protected boundary, the Trading Platform shall decide applicable D1 scope authorization before its protected side effect and deny uncovered operations without fallback. |
| REQ-MDG-027 | WHERE the default offline/P0–P1 path is selected, the Trading Platform shall preserve existing configuration and output with no database initialization, database connection, or vendor request. |
| REQ-MDG-028 | WHEN composing D6 controls with D5 research replay and snapshot access, the Trading Platform shall apply them through the real host composition, including explicit store suppliers, trusted coverage, authorization callbacks, and the single-writer-per-profile assumption, rather than relying only on test fixtures. |
| REQ-MDG-029 | WHILE a revocation or purge is applied, the Trading Platform shall preserve permitted synthetic `BACKTEST` operation outside the affected scope, including `SYNTHETIC` origins authorized by the entitlement gate. |
| REQ-MDG-030 | WHEN implementing D6 governance or benchmark behavior, the Trading Platform shall preserve D4 publication authority and the D5 `SnapshotRepository` and `SnapshotHandle` contracts without changing them. |

## 9. Acceptance scenarios

| ID | Requirements | Given / When / Then |
|---|---|---|
| AC-MDG-001 | REQ-MDG-001, REQ-MDG-002, REQ-MDG-008, REQ-MDG-009 | Given an active synthetic scope with CSV/DB readers and a direct database consumer, when suspension is recorded at an effective instant, then new affected reads, replays, and DB queries are denied before protected access, base tables cannot bypass the denial, and no alternate store, generation, cached path, or fallback is used. |
| AC-MDG-002 | REQ-MDG-003, REQ-MDG-004, REQ-MDG-005 | Given an open handle, a buffered replay, an in-flight job, and an active affected DB session, when suspension becomes effective, then the pin is invalidated, jobs and reads are cancelled, buffered events stop before delivery, and affected sessions terminate. |
| AC-MDG-003 | REQ-MDG-006, REQ-MDG-007 | Given affected DB sessions cannot be isolated immediately, when suspension is applied, then the shared reader role is disabled until affected reads stop and unaffected access resumes only after the affected path is blocked. |
| AC-MDG-004 | REQ-MDG-010, REQ-MDG-011, REQ-MDG-012, REQ-MDG-013, REQ-MDG-015 | Given a terminated scope with affected copies in DB rows, aggregates, archives, caches, derived results, and recovery artifacts, plus a shared artifact carrying authorized references and a binding exception, when purge runs and is retried, then all tracked locations are inventoried, required copies are removed or the exception is recorded, evidence is dated and contains no revoked values, shared references are evaluated, access stays blocked, and repeated purge does not revive access. |
| AC-MDG-005 | REQ-MDG-014, REQ-MDG-016, REQ-MDG-017, REQ-MDG-018 | Given readiness requests with complete current written rights and retention controls, versus missing, expired, wrong-scope, or unverified evidence or a WAL/backup recovery path that could restore revoked data, when readiness is checked under separately authorized access, then only the complete non-recoverable scope is permitted; all other cases are denied and development/validation stays synthetic. |
| AC-MDG-006 | REQ-MDG-019, REQ-MDG-020, REQ-MDG-021, REQ-MDG-023 | Given a cold local-stub benchmark with no prior cache, complete coverage for NQ/ES/YM/GC across all eight frames over at least two months, compliant pacing, and an authoritative commit acknowledged or reconciled at 540 seconds, when evaluated, then timing spans pre-discovery to confirmed commit and the result passes with elapsed time, attempt metrics, coverage, committed generation, and synthetic discriminator. |
| AC-MDG-007 | REQ-MDG-020, REQ-MDG-021, REQ-MDG-022, REQ-MDG-023 | Given a benchmark at exactly 600 seconds, a missing product/frame/range/strict-coverage defect, a pacing violation, an attempt to use cache or truncate/bypass limits, or an unconfirmed commit, when evaluated, then the run fails with checkpoint or committed-generation disposition and discriminator, never claims acceptance, and does not truncate or bypass limits. |
| AC-MDG-008 | REQ-MDG-024, REQ-MDG-027, REQ-MDG-029 | Given a synthetic/stub result without separate licensed authorization and measurement, and separately the default offline/P0–P1 path with networking disabled, when acceptance and replay run, then the licensed gate stays unverified, synthetic evidence does not satisfy it, permitted synthetic `BACKTEST` behavior is preserved, and the offline path shows unchanged output with zero DB/vendor activity. |
| AC-MDG-009 | REQ-MDG-025, REQ-MDG-026, REQ-MDG-028 | Given revocation, purge, readiness, and benchmark operations with unauthorized/out-of-scope requests, failures containing secret/path/value sentinels, and a real D5 host composition, when executed, then D1 authorization precedes protected side effects, denial has no fallback, diagnostics contain no sentinels, and controls compose through real store suppliers, trusted coverage, callbacks, and single-writer-per-profile wiring rather than test fixtures. |
| AC-MDG-010 | REQ-MDG-030 | Given the D4/D5 contracts and existing suites, when D6 governance and benchmark behavior are composed, then `SnapshotRepository` and `SnapshotHandle` signatures and D4 publication authority/D5 replay behavior remain unchanged, and D6 failures never roll back a landed publication or enable fallback. |

## 10. Traceability and verification matrix

| Requirement | Source / provenance | Use case / flow | Diagram | Acceptance | Verification method |
|---|---|---|---|---|---|
| REQ-MDG-001 | Confirmed S2 UC-08.2, S3 MD-022/032, S1 D6.1 | UC-MDG-001 / BF-MDG-01 | SEQ-MDG-001 | AC-MDG-001 | `suspensionStopsBufferedReplayAndNewReads` |
| REQ-MDG-002 | Confirmed S2 UC-08.2, S3 MD-022/032, S1 D6.1 | UC-MDG-001 / BF-MDG-02, EP-MDG-001 | SEQ-MDG-001 | AC-MDG-001 | `suspensionStopsBufferedReplayAndNewReads` |
| REQ-MDG-003 | Confirmed S2 UC-08.2, S1 D6.1 | UC-MDG-001 / BF-MDG-02 | SEQ-MDG-001 | AC-MDG-002 | `suspensionStopsBufferedReplayAndNewReads` |
| REQ-MDG-004 | Confirmed S2 UC-08.2 rights guidance, S1 D6.1 | UC-MDG-001 / BF-MDG-02, EX-MDG-002 | SEQ-MDG-001 | AC-MDG-002 | `suspensionStopsBufferedReplayAndNewReads` |
| REQ-MDG-005 | Confirmed S2 UC-08.2, S1 D6.1 | UC-MDG-001 / BF-MDG-03 | SEQ-MDG-001 | AC-MDG-002 | `suspensionTerminatesAffectedDatabaseSession` |
| REQ-MDG-006 | Confirmed S2 UC-08.2, S3 MD-032, S1 D6.1 | UC-MDG-001 / BF-MDG-03, EX-MDG-001 | SEQ-MDG-001, SM-MDG-001 | AC-MDG-003 | `sharedRoleIsDisabledWhenAffectedReadersCannotBeIsolated` |
| REQ-MDG-007 | Derived from S1 D6.1 unaffected-access assertion and S2 UC-08.2 isolation rule | UC-MDG-001 / BF-MDG-03, EX-MDG-001 | SEQ-MDG-001 | AC-MDG-003 | `sharedRoleIsDisabledWhenAffectedReadersCannotBeIsolated` |
| REQ-MDG-008 | Confirmed S2 UC-08.2, S3 MD-032, S4 D4 REQ-MDP-021 | UC-MDG-001 / BF-MDG-02 | SEQ-MDG-001 | AC-MDG-001 | Direct base-table denial probe |
| REQ-MDG-009 | Derived from S3 addendum §§1/4 no-fallback and S4 D5 REQ-MDR-002 | UC-MDG-001 / BF-MDG-02, EX-MDG-003 | SEQ-MDG-001 | AC-MDG-001 | Store and cache fallback probes |
| REQ-MDG-010 | Confirmed S2 UC-08.3, S3 MD-022/032, S1 D6.2 | UC-MDG-002 / BF-MDG-04, EP-MDG-002 | SEQ-MDG-002 | AC-MDG-004 | `terminationRemovesAffectedLogicalCopies` |
| REQ-MDG-011 | Confirmed S2 UC-08.3, S3 MD-022, S1 D6.2 | UC-MDG-002 / BF-MDG-05 | SEQ-MDG-002 | AC-MDG-004 | `terminationRemovesAffectedLogicalCopies`; evidence inspection |
| REQ-MDG-012 | Confirmed S3 CSV §5.5 binding-exception rule, S2 UC-08.3 | UC-MDG-002 / BF-MDG-05, EX-MDG-004 | SEQ-MDG-002 | AC-MDG-004 | Binding-exception fixture and evidence inspection |
| REQ-MDG-013 | Confirmed S1 D6.2, derived from S2 UC-08.3 inventory scope | UC-MDG-002 / BF-MDG-04, AF-MDG-002 | SEQ-MDG-002 | AC-MDG-004 | `sharedArtifactsAreEvaluatedForRemainingAuthorizedReferences` |
| REQ-MDG-014 | Confirmed S2 UC-08.3, S3 MD-022/032, S1 D6.2 | UC-MDG-003 / BF-MDG-07, EX-MDG-004 | SEQ-MDG-003, SM-MDG-001 | AC-MDG-005 | `recoverableWalOrBackupBlocksRealData` |
| REQ-MDG-015 | Confirmed S1 D6.2 repeated-purge test, S3 CSV §6 lifecycle | UC-MDG-002 / BF-MDG-05, AF-MDG-003 | SM-MDG-001 | AC-MDG-004 | `repeatedPurgeDoesNotReviveAccess` |
| REQ-MDG-016 | Confirmed S2 UC-08.4, S3 MD-002/026/032, S1 D6.2 | UC-MDG-003 / BF-MDG-06 | SEQ-MDG-003 | AC-MDG-005 | `RealDataReadiness.require` positive-path contract |
| REQ-MDG-017 | Confirmed S2 UC-08.4, S3 MD-002/022/026/032, S1 D6.2 | UC-MDG-003 / BF-MDG-07, EX-MDG-005 | SEQ-MDG-003 | AC-MDG-005 | `RealDataReadiness.require` denial paths and restore-denial drill |
| REQ-MDG-018 | Confirmed S2 UC-08.4, S4 D1 REQ-MDL-009–013, S1 D6.2 | UC-MDG-003 / BF-MDG-06 | SEQ-MDG-003 | AC-MDG-005 | Authorization-before-evidence probe and synthetic drill review |
| REQ-MDG-019 | Confirmed S2 UC-09.1, S3 MD-023/033, S1 D6.3 | UC-MDG-004 / BF-MDG-08–09, EP-MDG-003 | SEQ-MDG-004 | AC-MDG-006 | `completeRunAt540SecondsPasses` |
| REQ-MDG-020 | Confirmed S2 UC-09.1, S3 MD-033, S1 D6.3 | UC-MDG-004 / BF-MDG-09, AF-MDG-004 | SEQ-MDG-004 | AC-MDG-006, AC-MDG-007 | `completeRunAt540SecondsPasses`; `missingFrameOrRateViolationFailsBeforeAcceptance` |
| REQ-MDG-021 | Confirmed S2 UC-09.1, S3 MD-003/006/023/033, S1 D6.3 | UC-MDG-004 / BF-MDG-08, EX-MDG-006 | SEQ-MDG-004 | AC-MDG-006, AC-MDG-007 | `missingFrameOrRateViolationFailsBeforeAcceptance`; request-budget inspection |
| REQ-MDG-022 | Confirmed S2 UC-09.1, S3 MD-023/033, S1 D6.3 | UC-MDG-004 / EX-MDG-006 | SEQ-MDG-004 | AC-MDG-007 | `exactly600SecondsFailsAndReportsCheckpoint`; `missingFrameOrRateViolationFailsBeforeAcceptance` |
| REQ-MDG-023 | Confirmed S1 D6.3 interface, S2 UC-09.1, S3 MD-026 | UC-MDG-004 / BF-MDG-09, EX-MDG-006 | SEQ-MDG-004 | AC-MDG-006, AC-MDG-007 | `completeRunAt540SecondsPasses`; `exactly600SecondsFailsAndReportsCheckpoint` |
| REQ-MDG-024 | Confirmed S2 UC-09.1 and D6 scope, S3 MD-023/033, S1 D6.3 | UC-MDG-004 / BF-MDG-10, EX-MDG-007 | N/A: separate evidence gate, not benchmark flow | AC-MDG-008 | `syntheticResultCannotSatisfyLicensedGate` |
| REQ-MDG-025 | Confirmed S3 MD-026, S4 D1 REQ-MDL-013/D4 REQ-MDP-025, S1 global constraints | All / EX-MDG-008 | SEQ-MDG-001–004 | AC-MDG-009 | Sentinel diagnostic tests |
| REQ-MDG-026 | Confirmed S4 D1 REQ-MDL-009–013, D4 REQ-MDP-019, D5 REQ-MDR-020 | All / BF-MDG-01, 06, 08, EX-MDG-003 | SEQ-MDG-001–004 | AC-MDG-009 | Denial-before-side-effect probes |
| REQ-MDG-027 | Confirmed S4 D1 REQ-MDL-007, D4 REQ-MDP-026, D5 REQ-MDR-022, S1 D6.3 | AF-MDG-005 | N/A: bypasses D6 flows | AC-MDG-008 | Network-disabled offline smoke test |
| REQ-MDG-028 | Confirmed S1 host-composition contract, S4 D5 plan/host facts | All / BF-MDG-02–08, EP-MDG-004 | N/A: composition precondition | AC-MDG-009 | Host-composition integration test and wiring review |
| REQ-MDG-029 | Confirmed S1 review focus, S4 D1 REQ-MDL-011, S3 MD-002 | All / BF-MDG-03, AF-MDG-001 | SEQ-MDG-001 | AC-MDG-008 | Synthetic submission/replay regression |
| REQ-MDG-030 | Confirmed S1 global constraints, S4 D4/D5 contracts | All | N/A: cross-cutting invariant | AC-MDG-010 | D4/D5 contract-signature inspection and regression suites |

## 11. Quality gate

| Check | Status | Scope |
|---|---|---|
| Source and scope reconciliation | PASS | D6 owns suspension, purge, readiness, and cold acceptance; D4/D5 semantics and the licensed benchmark remain separate. |
| Document structure and traceability | PASS | Every requirement has a named system, EARS pattern, provenance, acceptance scenario, and verification method; IDs are unique. |
| Flow and requirement consistency | PASS | Sequence and state diagrams agree with the textual branches; implementation-specific hook placement and data shapes remain open. |
| Mermaid rendering | NOT VERIFIED | Diagrams were reviewed as source text and were not rendered by a Mermaid tool. |
| Implementation acceptance | NOT VERIFIED | This is a specification candidate; no D6 production or test code was implemented or run for it. |
| Maintainer approval | NOT VERIFIED | UC-08.2–08.4 and UC-09 are the approved baseline, but `SPEC-MDG-001` itself remains `READY_FOR_REVIEW`. External written rights/retention approval and licensed benchmark measurement remain absent. |
