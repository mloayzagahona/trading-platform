# TimescaleDB market-data POC design

**Status:** Draft for approval. **Scope:** Full v0.2 implementation, M0–M8, local `BACKTEST` only.

## Intent and requirements

Deliver repeatable historical futures research for NQ, ES, YM, and GC: collect at least two calendar months of eligible M1 history, build seven higher timeframes, publish an immutable TimescaleDB snapshot, and replay it through the trading platform. Keep exact raw pages and canonical M1 CSV as recovery and interchange artifacts. The implementation must be verifiable without vendor access using synthetic fixtures, a local HTTP stub, and a real TimescaleDB test container.

Use MD-001–026 from `MarketDataPlatform-CSV-POC-Specification-v0.1.md` and MD-027–033 from `MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md`. The addendum takes precedence where it activates TimescaleDB, requires cross-adapter parity, or changes publication and benchmark boundaries. MDP-ADR-017 and MDP-ADR-018 guide the design. Existing offline replay and strategy requirements continue to apply to their existing profiles.

Paid service, live or paper trading, provider mixing, and a Databento implementation are outside the required delivery. M7 delivers research snapshots, TA4J analysis, and strategy evaluation; it does not extend the P4 simulator to multi-contract orders, fills, positions, or P&L across rolls. Real-data operations and claims about live vendor behavior, licensing, chart parity, and measured cold performance require the applicable evidence.

## Approaches

- **Storage parity first.** A synthetic M1-only release would validate persistence and recovery early, but would defer the SQL aggregation, roll, and replay guarantees that make the whole POC useful. Use storage parity as an internal checkpoint.
- **Full pipeline as an opt-in profile — selected.** Implement the full scope in dependency order and accept the profile only after end-to-end parity. This lets existing offline fixtures keep their accepted behavior while v0.2 uses its versioned calendar and completeness rules.
- **Replace the existing CSV path.** One default profile would reduce configuration choices but change accepted behavior for current callers. The v0.2 spec already keeps explicit CSV replay for recovery and parity.

## Design

### Acquisition and quality

Freeze an eligible, common UTC window plus configured warmup, the product schedule and dated outright coverage, effective metadata, and the applicable rights evidence. The Massive Basic REST adapter implements discovery, schedule retrieval, and ascending M1 pagination. A single acquisition process owns the shared budget; every HTTP attempt, including retries, is at least 15 seconds apart and there are at most four attempts per rolling 60 seconds. Respect `Retry-After`, the retry budget, and the deadline; fail closed on entitlement failures or invalid continuations.

Archive exact response bytes and redacted lineage before advancing the durable checkpoint. Resume against the frozen plan and verified hashes; replay an uncheckpointed page idempotently. Validate UTC minute alignment, range, session and contract membership, tick-grid OHLC, exact decimals, and nonnegative integral counts. Classify closed intervals, verified no-trade minutes, and unknown gaps separately. Unknown gaps fail strict coverage and are never filled. Preserve equal duplicates once; conflicting source rows or overlap revisions require review before publication.

Accept affirmative no-trade evidence only from an authorized, provenance-tracked source keyed to the exact contract and minute; support a reviewed local evidence input and a synthetic equivalent. Repeated empty responses are insufficient. The cold run does not assume an extra vendor lookup is available. Freeze a new target window and warmup on each refresh (a rolling two-calendar-month minimum by default), reuse verified eligible history inside that window, and re-fetch the configured overlap. Older published generations remain pinned and subject to rights.

### Storage and publication

Use a pinned, localhost-only TimescaleDB/PostgreSQL Compose service, Flyway, distinct migration/writer/reader permissions, and externally supplied credentials. The database profile verifies server and extension versions, migrated schema, and its role before work starts. Keep DB and provider types behind adapters.

Write a verified canonical generation on disk, stream M1 through PostgreSQL COPY staging, and compare canonical logical digests across CSV and the database. Use unrestricted PostgreSQL `NUMERIC`, checked `BIGINT` counts, nullable optional sums, and UTC instants. Partition the two hypertables on bar start and include it in the unique keys alongside dataset and contract identity, plus timeframe for aggregates.

Validate staged M1, calendar and bucket metadata, aggregates, roll map, and rights before committing `PUBLISHED` plus the current pointer in one DB transaction. A generation can be durably staged across transactions but remains unreadable through the published interface until commit. Restart reconciles by frozen plan and verified hashes; it resumes or quarantines the same staged generation. A pinned reader keeps its generation across publication and loses access if rights are suspended. CSV remains an explicit mode; DB failure is an error.

### Aggregation, roll, and replay

Generate one versioned bucket mapping from product-specific exchange intervals. Use local clock boundaries for M5/M15/M30/H1, the proposed New York 18:00 grid for H4, and exchange trading date and Monday-based trading week for D1 and W1. Preserve distinct UTC instants through DST, clip at intraday breaks and session ends, and persist coverage counts, quality, actual close, and availability. SQL materializes all seven frames directly from each contract's M1; a Java reducer independently checks results using the same calendar and policy. Strict strategy input excludes ineligible bars; verified no-trade evidence never produces a price.

Persist the causal roll map using only completed prior-session data and approved delivery cutoffs. Reset contract-specific state before new-contract bars and warm up only from eligible history. A successor's complete pre-roll W1 can serve as contract-specific warmup if it was already available, but a week split by the roll cannot produce an eligible root W1 signal. Resume strict root W1 inputs when the first full scheduled week under the new mapping closes. A missing cutoff or insufficient warmup makes the affected root unavailable.

Add the proposed snapshot repository and writer ports as an extension of market data. Adapt each snapshot backend to the existing replay publication boundary, preserving exact values, actual intervals, and deterministic ordering. The current `BarSource`/`BarAggregation` path assumes an ordered single-contract M1 stream and requires scheduled minutes to have rows; the v0.2 integration must explicitly support multi-contract closes, evidenced no-trade, and precomputed aggregates. Reuse the shared snapshot and evaluation contracts without feeding materialized bars back into the M1 aggregator. Group simultaneous eligible closes, emit roll events before the affected new-contract bars, and restrict TA4J to causally available bars. Verify DB and CSV match in logical content, ordered events, and TA4J outputs under the same v0.2 policy.

### Rights, acceptance, and delivery order

Deny unauthorized real-data access before download or replay. On suspension, deny new affected reads, cancel affected in-flight reads and jobs, and stop delivering buffered events from invalidated handles. Do not grant readers bypass access to base tables. Disconnect the relevant reader sessions or temporarily disable the shared reader role if affected DB consumers cannot be isolated immediately. Termination must account for the archive, DB and WAL, backups, and reconstructible derived artifacts; verify the operator/provider-approved retention and purge mechanism before enabling real data. A synthetic drill verifies application behavior without substituting for physical-retention approval.

Use the deliverables below as acceptance checkpoints within M0–M8. Run the existing network-disabled CSV smoke test when the replay profile is integrated. Exercise the licensed benchmark contract synthetically; once authorized, measure from cold discovery through DB commit of all eight timeframes, require complete strict coverage, and report a miss at 600 seconds or longer.

Exact compatible dependency and image versions, CLI naming, and schema/index tuning are implementation choices. The unverified Massive account contract, GC delivery cutoff, chart alignment, and physical purge controls are explicit evidence gates for their respective acceptance claims.

## Deliverables and acceptance order

Each deliverable has a runnable demonstration and a defined completion gate. The milestones in the source specs identify where requirements originated; the grouping below orders work by what can be demonstrated. All six deliverables are part of the current scope.

| Deliverable | Depends on | Use cases | Demonstration and completion gate |
|---|---|---|---|
| D1. Ready local research environment | — | UC-01, UC-08.1 | Start a pinned, migrated DB with separated roles. Demonstrate the synthetic path, a fail-closed DB startup, and denial before touching unapproved data. |
| D2. Exact, recoverable M1 staging | D1 | UC-03, UC-05.2, UC-06.1 | Import a synthetic canonical CSV with exact decimals and nulls, compare digests, then recover a broken COPY or quarantine a corrupt stage. Verify staged rows are invisible. This is an internal checkpoint; **nothing becomes current at D2**. |
| D3. Resumable four-product collection | D2 | UC-02, UC-06.2–06.3 | Use a local Massive stub and a controlled clock to acquire a complete synthetic window, archive every page, resume after interruption, and detect an overlap correction. Demonstrate shared pacing and fail-closed coverage. |
| D4. Publish a complete futures snapshot | D3 | UC-04, UC-05.1, UC-06.4 | Build all seven SQL aggregates and the causal roll map, verify Java/SQL parity, then publish in one transaction. A pinned reader keeps the old snapshot while a fresh reader sees the entire new snapshot. |
| D5. Replay the same research through either store | D4 | UC-07 | Compare CSV and DB runs under the same v0.2 policy: ordered snapshot and roll events, logical digests, and TA4J outputs. Run the existing offline replay smoke test. |
| D6. Prove governance and end-to-end readiness | D5 | UC-08.2–08.4, UC-09 | Demonstrate revocation and purge inventory with synthetic data, and run the synthetic cold acceptance harness. A licensed run and a measured `<600 s` result remain separate evidence gates. |

## UML use-case model

**Actors:** The data operator manages the local environment and datasets; the researcher replays snapshots; the rights administrator supplies entitlement scope and revocation decisions; Massive Basic supplies historical data; the verifier runs parity, failure, governance, and benchmark checks. In tests, a local stub plays Massive Basic. TimescaleDB, CSV, the calendar service, and TA4J are inside the system boundary.

`«include»` denotes required behavior within a use case; `«extend»` denotes behavior triggered by a named condition. The diagram shows system interactions; the deliverable table carries implementation dependencies.

```plantuml
@startuml
left to right direction
actor "Data operator" as Operator
actor Researcher
actor "Rights administrator" as Rights
actor "Massive Basic" as Massive
actor Verifier

rectangle "Local market-data POC (BACKTEST)" {
  usecase "UC-01 Start the database profile" as Start
  usecase "UC-02 Collect historical M1" as Collect
  usecase "UC-03 Stage and validate M1" as Stage
  usecase "UC-04 Prepare replay-ready data" as Prepare
  usecase "UC-05 Publish a generation" as Publish
  usecase "UC-06 Recover or refresh a generation" as Recover
  usecase "UC-07 Replay a pinned snapshot" as Replay
  usecase "UC-08 Enforce data rights" as Govern
  usecase "UC-08.1 Check applicable rights" as Check
  usecase "UC-09 Verify cold acceptance" as Verify
}

Operator -- Start
Operator -- Collect
Operator -- Stage
Operator -- Publish
Operator -- Recover
Researcher -- Replay
Rights -- Govern
Massive -- Collect
Verifier -- Verify
Verifier -- Govern

Collect ..> Check : <<include>>
Stage ..> Check : <<include>>
Publish ..> Check : <<include>>
Replay ..> Check : <<include>>
Publish ..> Prepare : <<include>>
Verify ..> Collect : <<include>>
Verify ..> Stage : <<include>>
Verify ..> Publish : <<include>>
@enduml
```

### Use-case catalog and subcases

The success column states the normal flow and observable result. The alternate column records expected behavior when the flow cannot complete normally. IDs such as `UC-02.1` identify subcases of the actor goal `UC-02`; they are not new requirements.

| Use case / actor goal | Subcase | Success flow and result | Alternate or failure flow | EARS trace |
|---|---|---|---|---|
| UC-01 Start the database profile | UC-01.1 Verify local readiness | Check pinned versions, extension, timezone, migrated schema, and permissions before opening ingestion. Expose a ready repository. | Unreachable DB, incompatible extension, failed migration, or insufficient role: fail with a diagnostic; do not select CSV. | MD-027 |
| UC-02 Collect historical M1 | UC-02.1 Freeze scope and discover contracts | Freeze the common eligible NQ/ES/YM/GC window and warmup; resolve dated outright contracts, ticks, expiry, and product sessions. | Boundary violates recency, metadata is unknown, or required coverage is unresolved: record a permitted adjustment or block the plan. | MD-001, MD-004, MD-013 |
| | UC-02.2 Fetch with the shared attempt budget | Request ordered M1 pages of at most 50,000 rows under a single budget: starts at least 15 seconds apart and at most four per rolling 60 seconds. Honor `Retry-After`. | Reject invalid continuations and unauthorized requests; transient retries need a new permit; checkpoint at the deadline without bypassing the limit. | MD-003, MD-005, MD-006, MD-026 |
| | UC-02.3 Archive and checkpoint each page | Verify the response, durably archive exact bytes and redacted provenance, then advance the cursor checkpoint. | Archive write or validation fails: leave the checkpoint at the last verified page. A tampered archive is quarantined. | MD-007, MD-008 |
| UC-03 Stage and validate M1 | UC-03.1 Normalize and import exact rows | Produce ordered canonical M1 CSV; validate time, session, contract, tick, OHLC, and counts. COPY to staging, deduplicate equal rows, and match the exact CSV/DB digest. | Conflicting key, overflow, invalid price, or digest mismatch: block the staged attempt and preserve the current generation. | MD-009, MD-011, MD-028 |
| | UC-03.2 Resolve scheduled-minute coverage | Separate scheduled closures, observed rows, proven no-trade minutes, and unexplained gaps. Store evidence and counts without fabricating prices. | An absent eligible minute without affirmative evidence stays unknown and blocks strict affected coverage, including roll decisions that depend on it. | MD-012, MD-030 |
| UC-04 Prepare replay-ready data | UC-04.1 Build calendar buckets and materialize aggregates | Build versioned calendar and bucket mappings. Materialize M5/M15/M30/H1/H4/D1/W1 directly from M1 per contract; verify SQL against the independent Java reducer. | Unclosed, partial, clipped intraday, or unresolved buckets are excluded from strict input as applicable; wrong DST, break, exact values, coverage, or close fails parity. Unknown optional sums remain null. | MD-013, MD-014, MD-015, MD-016, MD-030 |
| | UC-04.2 Build a causal roll map | Pick eligible outrights using completed prior-session volumes and approved product cutoffs; persist inputs, policy, reason, and effective boundary. | Future volume cannot influence the roll. If history, GC cutoff, or an eligible successor is missing, mark the affected root unavailable. | MD-017 |
| UC-05 Publish a generation | UC-05.1 Commit verified publication | After coverage, lineage, roll, and aggregate parity pass, commit `PUBLISHED` and the DB current pointer together. Existing pins keep their prior authorized snapshot. | A failed commit or incomplete generation leaves the old current snapshot intact. Reconcile a derivative CSV pointer only after DB commit. | MD-010, MD-019, MD-029 |
| | UC-05.2 Hide incomplete generations | A repository read resolves only a published, authorized snapshot. Seed staged rows during the test and verify they are invisible. | A requested staged, corrupt, or unavailable generation fails explicitly; no mixed generation or automatic alternate store. | MD-019, MD-028, MD-029 |
| UC-06 Recover or refresh a generation | UC-06.1 Resume interrupted DB staging | On restart, verify canonical and DB staging evidence; resume the frozen import idempotently or quarantine an orphan. | Missing or mismatched hashes prohibit publication; retry does not create duplicate logical rows. | MD-008, MD-028, MD-029 |
| | UC-06.2 Resume interrupted collection | Restart at the last durable checkpoint; use bounded overlap or requery when the cursor expires. | Never skip an unverified range. Stop for repair if required evidence cannot be verified. | MD-005, MD-007, MD-008 |
| | UC-06.3 Refresh an overlapping window | Freeze a new target and warmup, recheck the overlap, and compare the logical digest. Record revisions for review. | A correction cannot overwrite published rows. If approved, recompute affected aggregates and roll mappings for a new generation. | MD-025, MD-029 |
| | UC-06.4 Reconcile an uncertain publication commit | After losing the commit acknowledgement, read the authoritative DB state to determine if the pointer switched. Verify both pre-commit and post-commit failure paths. | Recover or quarantine unpublished staging; if the commit landed, preserve the published generation and reconcile derivative artifacts. | MD-010, MD-029 |
| UC-07 Replay a pinned snapshot | UC-07.1 Open and read an immutable snapshot | Explicitly choose CSV or DB and pin the generation, calendar, and policy. Read ordered contract/timeframe ranges through the common port. | Reject a missing, corrupt, or revoked pin; a concurrent publication cannot change an in-progress replay's inputs. | MD-019, MD-024, MD-029, MD-031 |
| | UC-07.2 Deliver closes and roll resets | Emit the roll event before successor bars, reset and warm up successor state, group simultaneous closes, and expose only causally available TA4J bars. | Insufficient warmup suppresses signals; no cross-contract candle, future or stale substituted input, or strict W1 signal for a roll-partial week. | MD-018, MD-020, MD-021 |
| | UC-07.3 Compare CSV and DB results | For the same synthetic input and policy, match logical digests, ordered events, exact candle values, and TA4J output. | A different numeric representation that changes results, wrong alignment, or future visibility fails acceptance. | MD-021, MD-024, MD-031 |
| UC-08 Enforce data rights | UC-08.1 Authorize data operations | Check source, account, scope, and expiry for acquisition, storage, or replay; permit synthetic use. Keep credentials out of files, diagnostics, metrics, and archives. | Missing or expired authorization denies real-data operations before access. No paid fallback or unauthorized export. | MD-002, MD-026 |
| | UC-08.2 Suspend access | Deny new affected reads immediately, invalidate pins, stop buffered replay and affected jobs, and block direct DB consumers. | If individual sessions cannot be isolated immediately, disable the relevant role until affected reads are stopped. | MD-022, MD-032 |
| | UC-08.3 Purge on termination | Inventory and purge required DB, archive, WAL/backup and reconstructible derived copies. Record evidence and any binding exception. | If revoked data can be restored or required purge cannot be demonstrated, block real-data use; SQL deletion alone is insufficient. | MD-022, MD-032 |
| | UC-08.4 Approve real-data readiness | Record written account-specific rights and verified storage/retention permissions. Validate the vendor contract and rollout prerequisites under separately authorized access. | Keep development and validation synthetic wherever approvals or applicable evidence are missing. | MD-002, MD-022, MD-026, MD-032 |
| UC-09 Verify cold acceptance | UC-09.1 Measure the full cold path | Measure discovery through DB commit of all eight timeframes, with no cached provider data, at least two calendar months for all four products, strict coverage and compliant pacing. A complete 540 s fixture passes the timing rule. | At 600 s or more, or with incomplete scope, missing frames, or rate violation: record failure and checkpoint; synthetic timing is not licensed benchmark evidence. | MD-001, MD-003, MD-006, MD-023, MD-033 |
