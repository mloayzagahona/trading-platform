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

Use M0–M4 for foundations, persistence, acquisition, resume, and quality; M5–M6 for SQL/Java parity and roll; M7 for replay; and M8 for end-to-end, revocation, and benchmark evidence. Acceptance includes startup failures, exact digest and nullable-field parity, publication fault injection with pinned readers, DST and shortened sessions, rollover and no-lookahead cases, and the existing network-disabled CSV smoke test. Exercise the licensed benchmark contract synthetically; once authorized, measure from cold discovery through DB commit of all eight timeframes, require complete strict coverage, and report a miss at 600 seconds or longer.

Exact compatible dependency and image versions, CLI naming, and schema/index tuning are implementation choices. The unverified Massive account contract, GC delivery cutoff, chart alignment, and physical purge controls are explicit evidence gates for their respective acceptance claims.
