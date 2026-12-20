# D5 pinned CSV and TimescaleDB replay: UML + EARS

## 0. Document metadata

`SPEC-MDR-001` v0.2 candidate · **READY_FOR_REVIEW** · Local `BACKTEST`, trusted synthetic fixtures only.

| Source | Authority and evidence |
|---|---|
| S1 | [Initial D5 plan](../plans/2026-12-18-timescaledb-d5-pinned-replay.md), D5.1–D5.3; [reconciled plan](../plans/2026-12-19-timescaledb-market-data-d5-pinned-replay.md), D5.1–D5.4. |
| S2 | [v0.2 design](2026-12-18-timescaledb-market-data-poc-design.md#uml-use-case-model), UC-05.1, UC-06.4, UC-07.1–07.3, UC-08.1. |
| S3 | [TimescaleDB addendum](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md), §§1, 4–5, MD-031; [CSV baseline](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-CSV-POC-Specification-v0.1.md), §§4–7, MD-018–021/024. |
| S4 | [D1](../../../specifications/market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), REQ-MDL-007/009–013; [D4](2026-12-19-timescaledb-market-data-d4-snapshot-publication-UML-EARS-Specification.md), REQ-MDP-018–020/023/027/029; [D4 implementation evidence](../plans/2026-12-19-d4-implementation-evidence.md). |
| S5 | [Architecture draft](2026-12-20-timescaledb-market-data-d5-pinned-replay-architecture-draft.md), D5-D01–D5-D10. Contains code anchors, rationale, and proposed choices. |
| S6 | [December 19 specification](2026-12-19-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md). Identifier baseline, not a new source of authority. |

**Source status.** Confirmed means explicit in S1–S4. Derived means required by a sourced contract; the matrix gives the rationale. Proposed choices live in S5 and are not approved requirements. None of the documents grants licensed access.

## 1. Use case definitions

| ID | Primary actor and trigger | Platform responsibility and supporting dependencies |
|---|---|---|
| UC-MDR-001 | Researcher requests current profile or explicit dataset from a named store. | Authorize, verify, and pin an immutable snapshot using D1 and the D4 read contract. |
| UC-MDR-002 | Researcher requests a replay range on the pin. | Deliver causal groups and roll resets to inspection and closed-bar analysis. Consume D4 eligibility; use TA4J for analysis. |
| UC-MDR-003 | Verifier submits matching authorized synthetic fixtures and run settings. | Compare both explicit adapters through one research entry point. |
| UC-MDR-004 | Reconciler requests a derivative CSV pointer update after confirmed DB publication. | Verify committed DB evidence and an existing CSV target; update only the derivative pointer. |

**Exclusions.** D5 does not change D4 DB publication, D6 revocation or purge, production performance, acquisition, licensed export, chart parity, multi-contract execution, or P1 orders and fills. It adds no new public CLI or configuration namespace.

## 2. Flow of events

### 2.1 Basic flows

| Step | Actor and platform interaction | Requirements |
|---|---|---|
| BF-MDR-01 | Caller selects store and profile or dataset. Platform authorizes the protected scope. | REQ-MDR-001, REQ-MDR-020 |
| BF-MDR-02 | Platform verifies the CSV generation or reads published DB metadata, then pins that generation. | REQ-MDR-003, REQ-MDR-004, REQ-MDR-005 |
| BF-MDR-03 | Caller reads ranges from the pin. Platform releases resources at the lifecycle boundaries in §8. | REQ-MDR-006, REQ-MDR-021 |
| BF-MDR-04 | Caller starts replay. Platform emits effective rolls and ordered close groups from the pin. | REQ-MDR-007, REQ-MDR-015, REQ-MDR-023, REQ-MDR-024 |
| BF-MDR-05 | Platform resets and warms a switched root, then selects strict inputs from the complete causal group. | REQ-MDR-008, REQ-MDR-009, REQ-MDR-010, REQ-MDR-011, REQ-MDR-013 |
| BF-MDR-06 | Platform maps frame identity and updates exact closed-bar analysis. | REQ-MDR-012, REQ-MDR-014, REQ-MDR-025 |
| BF-MDR-07 | Verifier compares the same fixture through both adapters and checks the finalized prefix separately. | REQ-MDR-016, REQ-MDR-017, REQ-MDR-018, REQ-MDR-027 |
| BF-MDR-08 | Reconciler requests a derivative update. Platform authorizes each operation, checks committed evidence and the target, then updates only the derivative pointer. | REQ-MDR-019, REQ-MDR-020, REQ-MDR-021, REQ-MDR-026 |

### 2.2 Alternatives and failures

| Branch | Guard and outcome |
|---|---|
| AF-MDR-01 | At BF-MDR-02, an authorized explicit older ID opens without moving current. Continue at BF-MDR-03. |
| AF-MDR-02 | At BF-MDR-05, a switch splits W1. Keep the close inspectable and suppress the root's strict W1 signal for that week. Continue replay. |
| AF-MDR-03 | At BF-MDR-05, roll evidence or warmup is insufficient. Mark the affected strict input unavailable and continue unaffected roots. |
| AF-MDR-04 | At BF-MDR-07, compare a later append-only generation over the same finalized prefix. Do not compare whole-generation digests across that transition. |
| AF-MDR-05 | Before BF-MDR-01, the default offline P0/P1 path is selected. Use the existing path and do not enter research composition. |
| EX-MDR-01 | At BF-MDR-02, the selected generation is missing, corrupt, unavailable, or unpublished. End the open with no handle and no fallback. |
| EX-MDR-02 | At BF-MDR-01 or BF-MDR-08, authority is invalid or incomplete. Deny before the affected protected operation. |
| EX-MDR-03 | At BF-MDR-07, a logical difference remains after decimal normalization. Fail parity. |
| EX-MDR-04 | At BF-MDR-05–06, data is ineligible, absent, early, or belongs to another series. Suppress unavailable strict input or reject an invalid append. Do not replace it. |
| EX-MDR-05 | At BF-MDR-08, the commit or target cannot be confirmed, or the update fails. Report the outcome without changing DB state. Retry only against verified committed evidence. |
| EX-MDR-06 | At BF-MDR-03–06, a read or consumer fails. Close run resources and end the run as failed even if a prefix was delivered. |
| EX-MDR-07 | At AF-MDR-05, no DB is available. Offline replay still uses the existing path. |

### 2.3 UML interaction views

**SEQ-MDR-001. Pin and read (UC-MDR-001)**

```mermaid
sequenceDiagram
    actor R as Researcher
    participant P as Trading Platform
    participant S as Selected store
    R->>P: Open current profile or explicit dataset
    alt Current profile access denied
        P-->>R: Safe denial before pointer read
    else Explicit ID or authorized current profile
        opt Current profile
            P->>S: Resolve pointer once
        end
        alt Dataset access denied or verification failed
            P-->>R: Open failed without fallback
        else Verified
            P-->>R: Pinned handle
            R->>P: Read start-key range on the pin
            P-->>R: Ordered bars or explicit traversal failure
        end
    end
```

**SEQ-MDR-002. Replay (UC-MDR-002)**

```mermaid
sequenceDiagram
    participant H as Pinned handle
    participant P as Trading Platform
    participant I as Inspector
    participant A as Strict analysis
    P->>H: Read frozen metadata and bars
    loop Logical watermark inside replay range
        opt Effective roll
            P-->>I: Roll decision
            P->>A: Reset switched root and seed successor history
        end
        opt Available closes
            P-->>I: One ordered lossless close group
            P->>A: Eligible causal inputs after the group is complete
            A-->>P: Analysis output or unavailable input
        end
    end
    P->>H: Close run-owned streams
```

**SEQ-MDR-003. Parity (UC-MDR-003)**

```mermaid
sequenceDiagram
    actor V as Verifier
    participant P as Research entry point
    participant C as CSV repository
    participant D as DB repository
    V->>P: Compare authorized fixture with frozen settings
    P->>C: Run with explicit CSV pin
    C-->>P: Snapshot inputs or failure
    P->>D: Run with explicit DB pin
    D-->>P: Snapshot inputs or failure
    alt Logical difference or failed run
        P-->>V: Reject parity
    else Match
        P-->>V: Accept matched pair
    end
```

**SEQ-MDR-004. Post-commit reconciliation (UC-MDR-004)**

```mermaid
sequenceDiagram
    actor O as Reconciler
    participant P as Trading Platform
    participant D as Authoritative DB
    participant C as Derivative CSV store
    O->>P: Reconcile named committed generation
    alt DB REPLAY denied
        P-->>O: Rejected before protected DB read
    else DB REPLAY granted
        P->>D: Verify committed evidence
        D-->>P: Current published evidence or failure
        alt Evidence or CSV target invalid, or access denied
            P-->>O: Rejected without derivative write
        else CSV target verified and STORE granted
            P->>C: Publish derivative pointer
            C-->>P: Complete update or failure
            P-->>O: Report result without DB mutation or fallback
        end
    end
```

## 3. Special requirements

Use UTC instants for deterministic replay. Only operator display uses New York time with the effective offset, per [ADR 0002](../../../architecture/adr/0002-replay-and-new-york-time.md). The entitlement decision instant is independent of replay time. Diagnostics may identify a safe failure category, but not credentials, raw URLs, filesystem paths, SQL types, protected values, or unsanitized causes. No latency target is defined for D5.

## 4. Preconditions

D1 access evidence and D4 snapshot contracts are available. Both parity inputs represent the same synthetic fixture and frozen calendar, roll, rights, warmup, and analysis settings. Reconciliation needs a prepared CSV snapshot target and the committed DB generation's evidence identity. The platform validates eligibility for each operation rather than assuming these conditions from caller claims.

## 5. Postconditions

A successful open yields one immutable pin. A successful run yields a complete causal result; failure can leave an observed prefix but no accepted replay or parity result. Reconciliation can leave a complete derivative pointer behind DB current, but cannot alter DB publication. No failed store selects a fallback.

## 6. Extension points

- EP-MDR-001. In UC-MDR-002, effective rolls in BF-MDR-04 precede BF-MDR-05 strict evaluation at that watermark.
- EP-MDR-002. UC-MDR-004 extends the D4 publication handoff after confirmed commit, not the DB transaction.
- EP-MDR-003. UC-MDR-003 reuses UC-MDR-001 and UC-MDR-002 once per explicit store in BF-MDR-07.

## 7. Business rules and invariants

| Rule | Meaning and requirement |
|---|---|
| BR-MDR-001 / INV-MDR-004 | DB is authoritative; a derivative is not fallback. REQ-MDR-002, REQ-MDR-019. |
| BR-MDR-002 / INV-MDR-005 | Current moves, pins do not. REQ-MDR-004. |
| BR-MDR-003 / INV-MDR-001 | Logical order and availability are independent of retrieval timing. REQ-MDR-007, REQ-MDR-010, REQ-MDR-024. |
| BR-MDR-004 / INV-MDR-002 | Roll resets and warmup never mix contract prices or expose warmup signals. REQ-MDR-008, REQ-MDR-009, REQ-MDR-011. |
| BR-MDR-005 | Non-strict is inspectable, not an analysis input. REQ-MDR-011, REQ-MDR-013. |
| BR-MDR-006 | Exact value and actual period are separate from frame identity. REQ-MDR-012, REQ-MDR-014. |
| BR-MDR-007 | Compare logical equality, not storage representation. REQ-MDR-016, REQ-MDR-018, REQ-MDR-027. |
| BR-MDR-008 / INV-MDR-003 | Report failures explicitly; no partial result or pointer is accepted as complete. REQ-MDR-006, REQ-MDR-021, REQ-MDR-026. |
| INV-MDR-006 | A materialized snapshot is not P1 aggregator input. REQ-MDR-023. |

## 8. Domain contracts and EARS requirements

- **Pin and range.** Authorize the profile before reading current, then authorize the resolved dataset before protected generation reads. Explicit opens authorize the dataset without reading current. The D4 handle exposes identity, immutable metadata, and closeable ordered reads by contract and frame. Reads filter starts in `[from,to)`; replay delivers closes and effective rolls in `(start,end]`. A bucket may start before replay starts. Roll state at `start` initializes replay without an output event. Authority covers all protected reads, including preflight and warmup. The entry point owns the handle; replay owns the streams it opens.
- **Group and strict state.** At an equal UTC watermark, rolls follow D4 root order and precede closes. D4 availability is the actual exclusive end. Ties between bars use product, contract ID, ascending frame duration, then start. A group retains actual timestamps, labels, exact OHLCV, nullable optional sums, coverage, quality, and eligibility. Evidenced empty buckets have metadata, never a price row. Only the eligible, available closes of the selected contract can be published as strict inputs. Contract-local warmup is not a published strict input. S5 D5-D05 proposes how to seed a previously inactive successor without weakening D4 root eligibility.
- **Comparison.** Compare canonical logical M1 for a matched pair. Compare grouped closes, covered finalized empty-bucket summaries, unavailability, and TA4J values under the same settings. Include logical event time and ordered roll fields: root, prior and selected contracts, decision and effective instants, observed volumes, reason, and policy identity. Exclude physical store and generation IDs, file paths, evidence locators, and processing times. DB `contentDigest` verifies DB evidence, not cross-store equality. Decimal scales may normalize only if values do not change; null is not zero. Append-stability compares the previously finalized prefix, not the whole-generation digest of the appended input.
- **Derivative.** Reconcile a named committed DB generation and its evidence against a prepared synthetic CSV target. A separate D1 `STORE` decision covers that target and bound coverage; `REPLAY` cannot grant it. S5 proposes layout, lossless sink shape, timeframe labels, numeric policy, retry mechanics, and an internal invocation. Those choices await review, not additional business input for synthetic D5.

| ID | EARS obligation |
|---|---|
| REQ-MDR-001 | WHEN a caller requests a snapshot from an explicit store, the Trading Platform shall resolve the requested profile once or use the explicit dataset ID and return the common pinned handle on success. |
| REQ-MDR-002 | IF the selected store or generation cannot be opened, THEN the Trading Platform shall return a sanitized failure without trying another store, generation, or path. |
| REQ-MDR-003 | WHEN opening CSV, the Trading Platform shall verify the generation manifest, frozen metadata, and required partition hashes before returning a handle. |
| REQ-MDR-004 | WHILE a handle is open, the Trading Platform shall preserve its pinned inputs across pointer changes. |
| REQ-MDR-005 | WHEN serving an explicit CSV generation, the Trading Platform shall derive the eight-frame snapshot from verified M1 using D4 calendar, reduction, causal roll, and eligibility semantics. |
| REQ-MDR-006 | WHEN a caller reads a pinned range, the Trading Platform shall return exact, ordered, immutable bars filtered by the half-open start-key range or fail the read explicitly. |
| REQ-MDR-007 | WHEN causal closes share a logical watermark, the Trading Platform shall emit one lossless ordered group as defined in §8. |
| REQ-MDR-008 | WHEN a roll becomes effective, the Trading Platform shall reset the affected contract context and warm it only from causally available successor history under the frozen rule. |
| REQ-MDR-009 | IF required roll evidence or warmup is insufficient, THEN the Trading Platform shall mark the affected strict input unavailable and suppress its signals. |
| REQ-MDR-010 | IF a correlation is missing, not yet available, or from the wrong contract, THEN the Trading Platform shall report it unavailable rather than supply a future, stale, or cross-contract value. |
| REQ-MDR-011 | WHEN delivering strict strategy or TA4J input, the Trading Platform shall enforce D4 roll-aware eligibility, including exclusion of roll-partial W1, ineligible quality, and unavailable roots. |
| REQ-MDR-012 | WHEN adapting an accepted bar to TA4J, the Trading Platform shall preserve numerical OHLCV, actual period, and chronological series index. |
| REQ-MDR-013 | WHEN a causal close group is ready, the Trading Platform shall make the full group inspectable before strict evaluation. |
| REQ-MDR-014 | WHEN mapping a research bar, the Trading Platform shall preserve its identity among M1, M5, M15, M30, H1, H4, D1, and W1 without extending P1's accepted frame set. |
| REQ-MDR-015 | WHEN a roll and closes share a replay watermark, the Trading Platform shall deliver the effective roll before the close group. |
| REQ-MDR-016 | WHEN comparing matched CSV and DB runs, the Trading Platform shall accept parity only if the logical M1 digest, lossless replay trace, and TA4J outputs match independently under §8. |
| REQ-MDR-017 | WHEN a caller submits an explicit research run, the Trading Platform shall use the named repository at the common research entry point. |
| REQ-MDR-018 | WHEN replaying the same finalized prefix from an append-only generation with unchanged rules and earlier coverage, the Trading Platform shall produce the same finalized trace and analysis outputs. |
| REQ-MDR-019 | WHEN reconciling a derivative CSV pointer, the Trading Platform shall bind any update to verified committed DB evidence without mutating DB publication or current state. |
| REQ-MDR-020 | WHEN a request crosses a protected boundary, the Trading Platform shall authorize the exact scope for `REPLAY` before reading or `STORE` before writing and deny uncovered operations with sanitized diagnostics. |
| REQ-MDR-021 | WHEN a read or run completes, is closed early, or fails, the Trading Platform shall release its owned resources without reporting a failed prefix as complete. |
| REQ-MDR-022 | WHERE the default offline P0/P1 path is selected, the Trading Platform shall preserve existing configuration and output with no DB initialization, DB connection, or vendor request. |
| REQ-MDR-023 | WHEN replaying research snapshots, the Trading Platform shall consume materialized bars at the snapshot boundary without reaggregating them through P1 or fabricating missing bars. |
| REQ-MDR-024 | WHEN replaying a pinned range, the Trading Platform shall deliver only logical roll and close events in `(start,end]`, with no bar delivery before its availability. |
| REQ-MDR-025 | IF a strict append is ineligible, unavailable, out of sequence, mismatched to its contract/frame, or cannot preserve the input value, THEN the Trading Platform shall reject the append. |
| REQ-MDR-026 | WHILE a derivative pointer is updated or retried, the Trading Platform shall expose only complete pointer states bound to verified targets. |
| REQ-MDR-027 | IF a matched-pair run fails or differs in H4 timing, logical value, event order, coverage, eligibility, availability, or TA4J output, THEN the Trading Platform shall reject parity. |

## 9. Acceptance scenarios

| ID | Given / When / Then |
|---|---|
| AC-MDR-001 | Given two authorized generations per store, when current changes after opening and a caller reads both range endpoints, then the old pin stays fixed, a new open sees new current, and an explicit old ID still opens. Reads preserve all eight frame identities, metadata, and exact values. Exhaustion and early close release resources. |
| AC-MDR-002 | Given a missing/tampered CSV partition, unpublished DB generation, forged/expired scope, uncovered preflight or warmup range, or DB traversal fault, when opening or consuming the selected store, then CSV preflight exposes no handle, each denial precedes the affected pointer, metadata, or row access, and traversal failure closes resources without accepted partial output. No case falls back. |
| AC-MDR-003 | Given simultaneous NQ and ES closes and an effective roll, when replay advances, then the roll arrives first, both closes appear in one deterministic group before strict evaluation, and no P1 aggregator runs. A roll with no close still arrives. |
| AC-MDR-004 | Given a mid-week roll, eligible successor history, insufficient-history and unavailable-roll variants, when replay crosses the switch, then no price state or warmup signal crosses it, unavailable inputs are explicit, the roll-partial W1 never enters strict analysis, and strict W1 resumes after the first complete successor week. P1 still rejects M30 and W1 labels. |
| AC-MDR-005 | Given a closed eligible short session, a late bar, missing correlation, and invalid appends (cross-contract, wrong frame, duplicate/out-of-order, or value-changing conversion), when the run evaluates or appends, then actual period and exact values survive on valid bars and invalid input is rejected or marked unavailable. |
| AC-MDR-006 | Given D4 COMPLETE, TRUNCATED, PARTIAL_RANGE, UNKNOWN_GAP, INVALID and roll-ineligible closes plus an evidenced empty bucket, when replay inspects and evaluates them, then available closes retain their metadata, the empty bucket has no price row, and only available eligible closes go into strict analysis. |
| AC-MDR-007 | Given a matched synthetic pair and separate changes to H4 end, price, order, coverage, eligibility, visibility, or analysis output, when parity runs through the same explicit entry point, then only the equal pair and a scale-only equivalent pass. Separately, later append-only rows preserve a finalized prefix without requiring equal full-generation digests. |
| AC-MDR-008 | Given a verified committed generation and matching CSV target, and separately a missing commit, denied scope for each protected operation, stale request, or interrupted replacement, when reconciling, then valid retries converge to the same binding, readers see a complete old or new pointer, rejected operations have no protected side effect, and DB state and fallback policy do not change. The stale-request and same-binding mechanics are proposed checks from S5. |
| AC-MDR-009 | Given the existing offline fixture with networking disabled and DB/provider probes, when default offline replay runs, then output is unchanged and every probe records zero calls. |
| AC-MDR-010 | Given a bucket that starts before run start and closes inside the range, closes and rolls at each boundary, and pre-start history, when reading and replaying, then start-key reads and close-time delivery differ as defined in §8. Bootstrap initializes state without emitting a start event, and nothing after `end` is delivered. |

## 10. Traceability and verification matrix

| Requirement | Source / provenance | Use case / flow | Diagram | Acceptance | Verification method |
|---|---|---|---|---|---|
| REQ-MDR-001 | Confirmed S2 UC-07.1, S4 D4 §8.5 | UC-MDR-001 / BF-MDR-01 | SEQ-MDR-001 | AC-MDR-001 | Repository contract |
| REQ-MDR-002 | Confirmed S2 UC-07.1, S3 §4 | UC-MDR-001 / EX-MDR-01 | SEQ-MDR-001 | AC-MDR-002 | Failure probe |
| REQ-MDR-003 | Confirmed S1 D5.1 | UC-MDR-001 / BF-MDR-02 | SEQ-MDR-001 | AC-MDR-002 | Manifest and partition tamper |
| REQ-MDR-004 | Confirmed S4 REQ-MDP-018 | UC-MDR-001 / AF-MDR-01 | SEQ-MDR-001 | AC-MDR-001 | Concurrent pointer update |
| REQ-MDR-005 | Confirmed S1 D5.1, S4 REQ-MDP-029 | UC-MDR-001 / BF-MDR-02 | SEQ-MDR-001 | AC-MDR-001, AC-MDR-006 | Eight-frame adapter contract |
| REQ-MDR-006 | Confirmed S4 REQ-MDP-020 | UC-MDR-001 / BF-MDR-03, EX-MDR-06 | SEQ-MDR-001 | AC-MDR-001, AC-MDR-002, AC-MDR-010 | Boundaries and fault injection |
| REQ-MDR-007 | Confirmed S1 D5.2, S3 MD-020 | UC-MDR-002 / BF-MDR-04 | SEQ-MDR-002 | AC-MDR-003, AC-MDR-006 | Group and tie order |
| REQ-MDR-008 | Confirmed S2 UC-07.2, S3 MD-018 | UC-MDR-002 / BF-MDR-05, AF-MDR-02 | SEQ-MDR-002 | AC-MDR-004 | Roll reset and warmup |
| REQ-MDR-009 | Confirmed S3 MD-018, S4 REQ-MDP-029 | UC-MDR-002 / AF-MDR-03 | SEQ-MDR-002 | AC-MDR-004 | Insufficient-history fixture |
| REQ-MDR-010 | Confirmed S3 MD-020 | UC-MDR-002 / EX-MDR-04 | SEQ-MDR-002 | AC-MDR-005 | Causality and correlation |
| REQ-MDR-011 | Confirmed S4 REQ-MDP-029 | UC-MDR-002 / BF-MDR-05 | SEQ-MDR-002 | AC-MDR-004, AC-MDR-006 | Quality and eligibility matrix |
| REQ-MDR-012 | Confirmed S3 MD-021 | UC-MDR-002 / BF-MDR-06 | SEQ-MDR-002 | AC-MDR-005 | Exact numeric and actual-period contract |
| REQ-MDR-013 | Confirmed S2 UC-07.2, S3 MD-020 | UC-MDR-002 / BF-MDR-05 | SEQ-MDR-002 | AC-MDR-003, AC-MDR-006 | Inspection before strict evaluation |
| REQ-MDR-014 | Confirmed S1 D5.2 and S4 REQ-MDP-020 | UC-MDR-002 / BF-MDR-06 | SEQ-MDR-002 | AC-MDR-001, AC-MDR-004 | Frame coverage and P1 configuration |
| REQ-MDR-015 | Confirmed S2 UC-07.2 | UC-MDR-002 / BF-MDR-04 | SEQ-MDR-002 | AC-MDR-003 | Equal-watermark ordering |
| REQ-MDR-016 | Confirmed S1 D5.3, S3 MD-024/031 | UC-MDR-003 / BF-MDR-07, EX-MDR-03 | SEQ-MDR-003 | AC-MDR-007 | Paired entry-point replay |
| REQ-MDR-017 | Confirmed S1 D5.3, S2 UC-07.1 | UC-MDR-003 / BF-MDR-07 | SEQ-MDR-003 | AC-MDR-007 | Entry-point adapter selection |
| REQ-MDR-018 | Confirmed S1 D5.3 | UC-MDR-003 / AF-MDR-04 | SEQ-MDR-003 | AC-MDR-007 | Append-only prefix replay |
| REQ-MDR-019 | Confirmed S4 REQ-MDP-023 | UC-MDR-004 / BF-MDR-08, EX-MDR-05 | SEQ-MDR-004 | AC-MDR-008 | Post-commit recovery and write isolation |
| REQ-MDR-020 | Confirmed S4 D1 REQ-MDL-009–013 | UC-MDR-001, UC-MDR-004 / BF-MDR-01, BF-MDR-08, EX-MDR-02 | SEQ-MDR-001, SEQ-MDR-004 | AC-MDR-002, AC-MDR-008 | Scope and side-effect probes |
| REQ-MDR-021 | Derived S4 REQ-MDP-020; replay owns the opened streams | UC-MDR-001, UC-MDR-002, UC-MDR-004 / BF-MDR-03, BF-MDR-08, EX-MDR-06 | SEQ-MDR-001, SEQ-MDR-002, SEQ-MDR-004 | AC-MDR-001, AC-MDR-002, AC-MDR-008 | Early close and fault injection |
| REQ-MDR-022 | Confirmed S1 D5.3, S4 REQ-MDL-007 | AF-MDR-05, EX-MDR-07 | N/A: bypasses research entry point | AC-MDR-009 | Network-disabled offline smoke |
| REQ-MDR-023 | Confirmed S1 D5.2, S2 aggregation design | UC-MDR-002 / BF-MDR-04 | SEQ-MDR-002 | AC-MDR-003, AC-MDR-006 | End-to-end snapshot input |
| REQ-MDR-024 | Derived S4 REQ-MDP-020 plus S5 D5-D03; repository selection is not delivery eligibility | UC-MDR-002 / BF-MDR-04 | SEQ-MDR-002 | AC-MDR-005, AC-MDR-010 | Boundary and availability fixtures |
| REQ-MDR-025 | Confirmed S1 D5.2, S3 MD-021 | UC-MDR-002 / BF-MDR-06, EX-MDR-04 | SEQ-MDR-002 | AC-MDR-005, AC-MDR-006 | Invalid append contract |
| REQ-MDR-026 | Derived S4 REQ-MDP-023; derivative reconciliation must not expose a mixed or incomplete target | UC-MDR-004 / BF-MDR-08, EX-MDR-05 | SEQ-MDR-004 | AC-MDR-008 | Concurrent read and interrupted update |
| REQ-MDR-027 | Confirmed S3 MD-031, S1 D5.3 | UC-MDR-003 / BF-MDR-07, EX-MDR-03 | SEQ-MDR-003 | AC-MDR-007 | Independent parity mutations |

## 11. Quality gate

| Check | Status | Scope |
|---|---|---|
| Source and scope reconciliation | PASS | D4 owns DB publication and strict eligibility; D5 owns replay and derivative reconciliation; D6 and licensed export remain excluded. |
| Document structure and traceability | PASS | Requirements map to verification methods and acceptance scenarios; retained IDs carry their original concerns. |
| Mermaid rendering and implementation acceptance | NOT VERIFIED | Diagrams describe intended interactions. No JVM, TimescaleDB, or offline replay acceptance run was performed for this document. |
| Maintainer approval | NOT VERIFIED | Proposed choices in S5 and this candidate still need review before implementation. |
