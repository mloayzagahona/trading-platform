# Market Data Platform — Architecture Decision Log (Alexandrian Pattern)

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-18  
**Change:** add-csv-market-data-poc | **Stack:** Java 25, Spring Boot 4.x, Maven, com.melg.trading, Apache Commons CSV, Java NIO, Bucket4j, Spring RestClient, TA4J.

This companion decision log covers every milestone M0–M8 of the saved [MarketDataPlatform-CSV-POC-Specification-v0.1.md](https://chatgpt.com/library?file_id=libfile_fde3_f-3a49ab4c25dc8191a64e75e74cc92cb4_6b9002d07f7c81919832d1ee6099710d&account_id=personal). The current specification was read in full. All original specifications and existing ADR-001–007 remain unchanged. New names are namespaced MDP-ADR to avoid collisions; they elaborate existing proposed decisions or add explicit rationale, not approved replacements.

## Template and governance

Each record uses the Alexandrian pattern from the [requested template](https://github.com/architecture-decision-record/architecture-decision-record/tree/main/locales/en-001/templates/decision-record-template-for-alexandrian-pattern), confirmed against the [same-path source mirror](https://tangled.org/joelparkerhenderson.com/architecture-decision-record/blob/main/locales/en-001/templates/decision-record-template-for-alexandrian-pattern/index.md) and [upstream skeleton](https://github.com/architecture-decision-record/architecture-decision-record/blob/main/skills/architecture-decision-record-skill/reference/templates.md). The original GitHub path could not be directly opened by the retrieval tool; the mirror and upstream reference agree on the four sections. The summary expresses context, concern, proposed choice, intended quality and accepted downside. The remaining sections supply alternatives, design implications and expected consequences. Added metadata and evidence traces are project-specific extensions, not template requirements. The conventional phrasing in each summary is proposal language, not proof of approval.

Approval workflow: project owner reviews each record and unresolved questions, marks accepted/rejected in the repository, then implements using its corresponding milestone and EARS delta. Record real outcomes, test evidence and date after implementation; do not mark accepted merely because documentation exists. A changed decision gets a new record with explicit supersession. Revisit at milestone exit and when its trigger occurs.

## Decision index

| Record | Phase | Decision | Baseline |
|---|---|---|---|
| MDP-ADR-001 | M0 | Keep the POC local, modular and synthetic-first | New; supports ADR-001/006 |
| MDP-ADR-002 | M0 | Require entitlement evidence and revocable retention | ADR-006 |
| MDP-ADR-003 | M0 | Constrain credentials, network and observability | ADR-006; expands security |
| MDP-ADR-004 | M1 | Choose partitioned CSV and storage-independent contracts | ADR-001 |
| MDP-ADR-005 | M1 | Commit immutable raw pages and atomic snapshot generations | ADR-005 |
| MDP-ADR-006 | M2 | Use Massive Basic REST for the frozen historical range | ADR-002 |
| MDP-ADR-007 | M2 | Pace all requests and bound transient recovery | ADR-002 |
| MDP-ADR-008 | M2 | Resolve point-in-time contract identity and reference coverage | ADR-003 |
| MDP-ADR-009 | M3 | Make pagination and restart recovery idempotent | ADR-005 |
| MDP-ADR-010 | M3 | Refresh with overlap and version corrections | ADR-005; extends incremental ingestion |
| MDP-ADR-011 | M4 | Enforce strict data quality and classify gaps | New; supports ADR-004/005 |
| MDP-ADR-012 | M5 | Use product-specific exchange sessions and DST-safe boundaries | ADR-004 |
| MDP-ADR-013 | M5 | Reduce directly from M1 into seven completed timeframes | ADR-004 |
| MDP-ADR-014 | M6 | Roll futures causally and reset contract-specific state | ADR-003 |
| MDP-ADR-015 | M7 | Replay pinned snapshots through TA4J and retain database parity | ADR-007 |
| MDP-ADR-016 | M8 | Accept the POC only through measured cold benchmark and review | ADR-002; expands signoff |


## Cross-phase dependencies and open gates

- M0 authorization and foundation precede real-data access; synthetic paths may proceed independently. M1 persistence and M2 planning can develop in parallel using synthetic fixtures; M3 requires both.
- M4 quality precedes strict publication; M5 calendar/aggregation depends on dated reference data from M2 and validated M1. M6 causal mapping relies on validated prior-session volumes and cutoff evidence; M7 consumes only authorized, verified snapshots. M8 is measured acceptance, not an implementation shortcut.
- O1 actual license/eligibility and permitted automated use (M0); O2 authenticated response and entitlement (M2); O3 product delivery cutoff and candidate policy for GC (M2/M6); O4 H4/TradingView and holiday parity (M5/M7); O5 exact dependency versions (M0/M7); O6 cold benchmark (M8); O7 unresolved minutes evidence (M4). Block applicable real-data path until gating question resolved.
- Scope remains NQ, ES, YM, GC research data; not micro-contract execution substitutes. No new strategy logic, production live data, paid upgrade, SQL implementation or Java source in this package.


---

## MDP-ADR-001 — Keep the POC local, modular and synthetic-first

**Phase:** M0 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** New; supports ADR-001/006 | **Related decisions:** MDP-ADR-002, MDP-ADR-003, MDP-ADR-004, MDP-ADR-014  
**EARS trace:** MD-019, MD-026

### Prologue (Summary)

In the context of developing the first version of the C01 market-data capability, facing infrastructure overhead and coupling to trading strategies, we decided for a local Java 25/Spring Boot 4.x Maven application with isolated ports and adapters to achieve fast development, reproducible builds and independent strategy evolution, accepting single-machine capacity and deferred production orchestration.

### Discussion (Context)

The existing TradingPlatform POC is BACKTEST_ONLY and consumes local files. Four active roots for two months represent roughly 232k M1 rows before overlaps; distributed processing is premature. Engineering experience favors Maven, explicit dependency boundaries and deterministic tests. Exact dependency versions still need compatibility testing.

**Alternatives and trade-offs:** TimescaleDB/Spring Batch now provides mature operational infrastructure but adds deployment and migration effort; a Python-only collector is rapid to prototype but introduces a second runtime and decimal/time semantics; a local Java application uses the platform’s existing ecosystem.

### Solution (Decision)

Use com.melg.trading with market-data-api, core, massive, csv and app boundaries; packages in existing Maven modules are acceptable initially. Core and strategy-facing types must not import provider, filesystem, or framework adapters. Pin dependency versions, enforce Java 25 with Maven Enforcer, use JUnit 5/Mockito, ArchUnit and JaCoCo, and isolate clock/network dependencies. No DB, broker, live feed, Spring Batch, distributed messaging or production deployment. Keep synthetic mode available before real-data rights are approved.

### Consequences (Results)

- **Expected benefits:** One build and runtime, easy local testing, future adapter replacement and no infrastructure setup for research.
- **Costs and risks:** Local processes lack high availability and concurrent writers; modularity requires boundary tests. No exact Spring Boot patch or TA4J version has been validated.
- **Verification and acceptance:** M0 review: clean Maven build against pinned versions, Java 25 toolchain, architecture dependency tests, deterministic fixture execution and negative test for outbound real-data access without approval; MD-019-P/N and MD-026-P/N remain pending.
- **Revisit trigger:** Revisit when a second writer, distributed replay or production availability becomes required, or compatibility testing fails.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-019-P/N, MD-026-P/N.


---

## MDP-ADR-002 — Require entitlement evidence and revocable retention

**Phase:** M0 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-006 | **Related decisions:** MDP-ADR-001, MDP-ADR-003, MDP-ADR-005, MDP-ADR-016  
**EARS trace:** MD-002, MD-022

### Prologue (Summary)

In the context of collecting historical futures data for personal research, facing the distinction between a free API entitlement and actual contractual rights, we decided for an explicit fail-closed license gate with governed data lifecycle to achieve compliant use and auditable revocation, accepting synthetic-only testing until written confirmation and possible provider replacement.

### Discussion (Context)

Published Basic pricing and API access do not show that this particular account may automate historical non-display processing, keep derived candles or retain backups. The baseline cites Massive individual and market-data terms and CME source terms; it notes immediate purge for CME data when rights end. No account-specific confirmation has been obtained. Do not treat the user’s employment as professional-trading classification evidence.

**Alternatives and trade-offs:** Assume successful API calls authorize all use (rejected); assume perpetual archive rights (rejected); obtain documented applicable permission and keep synthetic fixtures until then (selected).

### Solution (Decision)

Record account eligibility, dated applicable agreements, authorized products/range, non-display processing, local storage, derivation, backup and expiry/review scope. Deny real download/replay if absent, expired or suspended; require confirmation from Massive/CME as applicable before enabling. Track raw pages, canonical and derived CSV, manifests containing licensed information, logs, temporary copies and backups. On suspension stop affected access; on end of CME rights purge affected copies immediately, with only documented binding exceptions. Immutability applies only while authorized. No redistribution, AI training, synthetic feed export or commercial use. Never auto-upgrade.

### Consequences (Results)

- **Expected benefits:** Licensing risk is visible before acquisition and data can be removed without trusting a strategy application to enforce entitlements.
- **Costs and risks:** May block the free POC or prevent long-term reuse; deletion can invalidate replay snapshots and reproducibility. A flag alone is not evidence of a license.
- **Verification and acceptance:** MD-002-P/N and MD-022-P/N: synthetic allowed; unapproved real access blocked; test revocation on synthetic dataset and inventory all affected copies. Owner must record O1 evidence before real benchmark.
- **Revisit trigger:** Revisit on contract/plan or use change, professional-status change, expiry, source restrictions or new backup/analytics destinations.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-002-P/N, MD-022-P/N.


---

## MDP-ADR-003 — Constrain credentials, network and observability

**Phase:** M0 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-006; expands security | **Related decisions:** MDP-ADR-001, MDP-ADR-002, MDP-ADR-006, MDP-ADR-016  
**EARS trace:** MD-026

### Prologue (Summary)

In the context of operating a local collector that holds an external API key, facing secret leakage, unexpected charges and uncontrolled data exports, we decided for allowlisted REST access, environment-injected secrets and redacted operational metrics to achieve bounded operational visibility without exposure of licensed values, accepting less verbose diagnostics and manual incident investigation.

### Discussion (Context)

Cursor URLs and query strings can carry authentication. Raw body archives need provenance but not credentials. Metrics with request IDs as labels grow cardinality; sharing logs can redistribute prices. Local replay does not need external network.

**Alternatives and trade-offs:** Full debug logging is convenient but risks disclosure; cloud telemetry and managed secret stores add dependencies and data-transfer risk; local minimal metrics and secure configuration fit the POC.

### Solution (Decision)

Read MASSIVE_API_KEY from secret environment/config injection; exclude from git, CSV, manifests and logs. Validate HTTPS host api.massive.com and expected endpoint, reject userinfo and cross-origin redirects, sanitize provenance. No payment operations or automatic upgrades. Restrict file permissions, symlink traversal and writer ownership. Emit Micrometer timings and counts with bounded labels (endpoint, product, result, phase), optional local Grafana; no keys, raw prices or unbounded cursor/request IDs. Replay runs offline.

### Consequences (Results)

- **Expected benefits:** Operational diagnosis of throttling, gaps, progress and latency without uploading vendor data.
- **Costs and risks:** Local telemetry and permissions must be audited. Diagnostic detail may be insufficient without protected local logs; optional dashboards remain deferred.
- **Verification and acceptance:** MD-026-P/N: inspect logs, metrics, manifest and HTTP mock captured requests for secret exposure; reject redirects/off-host links and payment prompts. Verify no external request during replay.
- **Revisit trigger:** Revisit before enabling external monitoring, shared hosts, orchestration or service-account access.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-026-P/N.


---

## MDP-ADR-004 — Choose partitioned CSV and storage-independent contracts

**Phase:** M1 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-001 | **Related decisions:** MDP-ADR-001, MDP-ADR-005, MDP-ADR-015  
**EARS trace:** MD-009, MD-019, MD-024

### Prologue (Summary)

In the context of maintaining a two-month local futures data store, facing database setup cost and future storage migration, we decided for canonical monthly CSV partitions behind a snapshot repository SPI to achieve portability, precise domain values and simple future adapter substitution, accepting single-writer limitations and filesystem query overhead.

### Discussion (Context)

At nominal 231,840 active-contract M1 bars plus aggregates, CSV is a practical local POC. Actual disk needs grow for overlapping contracts, raw JSON and generations. Strategies should not see directories or CSV parsing; future DB storage must not change replay semantics.

**Alternatives and trade-offs:** TimescaleDB now offers indexed query and concurrent writes but adds infrastructure; Parquet yields compressed analytical scans but adds tooling and schema decisions; CSV is easiest to inspect, diff, and import.

### Solution (Decision)

Use UTF-8, fixed header, LF, decimal plain text, ISO UTC instants, empty optional fields only and sorted stable unique key (contractId,timeframe,barStart). Partition by product/contract/timeframe/UTC start month, including W1. Store volume as checked integer, prices as BigDecimal and nullable dollar volume/transactions. Apache Commons CSV for parser/printer; repository exposes closeable snapshot-pinned ordered range queries and metadata. Never leak paths or vendor records into strategies. Equal duplicate rows collapse; conflicts require evidence. Provide metadata CSV for instruments, contracts, sessions and roll maps.

### Consequences (Results)

- **Expected benefits:** Simple local files; reproducible bytes, portable inputs, easy future PostgreSQL COPY import.
- **Costs and risks:** No ad hoc SQL joins, expensive scans for larger history and constrained writer concurrency. Actual storage and performance unmeasured.
- **Verification and acceptance:** MD-009-P/N, MD-019-P/N; verify canonical round-trip, exact precision, unique keys, ordered half-open queries, and corrupt/missing partition failure. MD-024 parity evaluated in M7.
- **Revisit trigger:** Revisit at sustained query/concurrency limits, while preserving all interface, quality and replay invariants.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-009-P/N, MD-019-P/N, MD-024-P/N.


---

## MDP-ADR-005 — Commit immutable raw pages and atomic snapshot generations

**Phase:** M1 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-005 | **Related decisions:** MDP-ADR-002, MDP-ADR-004, MDP-ADR-009, MDP-ADR-010  
**EARS trace:** MD-007, MD-010

### Prologue (Summary)

In the context of publishing market data consumed by backtests, facing process crashes, partial writes and unverifiable revisions, we decided for content-addressed raw bytes plus staged, hashed snapshots and atomic pointer publication to achieve durable recovery, reader consistency and source provenance, accepting additional disk usage and filesystem-specific durability requirements.

### Discussion (Context)

In-place append can expose incomplete or changed files to running replay. Hashing canonical files alone loses proof of raw payload. Licensing requires revocation even if data is logically immutable. A single writer is acceptable for the POC.

**Alternatives and trade-offs:** Append directly to files (unsafe under crash/concurrent reads); use database transactions (strong but deferred); stage a complete generation and publish a pointer last (selected).

### Solution (Decision)

Archive exact response bytes under SHA-256 with redacted request metadata, request ID and receivedAt. Use Java NIO with same-filesystem staging, file force, atomic move, and directory durability where supported and tested. Refuse strict publish if atomic move unsupported. Write verified manifest containing schema, rows, bounds, partition hashes, calendar/roll/config digests, issue counts, provenance and license evidence; switch current.json atomically last. Reader pins one generation; single writer lock, no in-place mutation. Separate logical-content hash from timestamps and execution IDs. Unreferenced staging is recovered or quarantined; authorization overrides archive retention.

### Consequences (Results)

- **Expected benefits:** Readers see complete old or complete new dataset; checksums support integrity and replay traceability.
- **Costs and risks:** Disk duplication and startup verification cost; OS-level force/directory behavior must be verified on Pop!_OS. Hashes do not prove source data correctness or legal permission.
- **Verification and acceptance:** MD-007-P/N and MD-010-P/N; fault-inject after file commit, before manifest switch, disk full and digest tampering; confirm prior snapshot remains visible and corruption blocks use.
- **Revisit trigger:** Revisit for object storage, concurrent writers or unsupported filesystem atomic semantics; preserve commit invariants.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-007-P/N, MD-010-P/N.


---

## MDP-ADR-006 — Use Massive Basic REST for the frozen historical range

**Phase:** M2 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-002 | **Related decisions:** MDP-ADR-002, MDP-ADR-003, MDP-ADR-007, MDP-ADR-008, MDP-ADR-009, MDP-ADR-016  
**EARS trace:** MD-001, MD-005

### Prologue (Summary)

In the context of building a free historical collector for NQ, ES, YM and GC, facing scope drift, delayed entitlement and avoidable API calls, we decided for contract-specific 1-minute REST acquisition over a frozen eligible two-calendar-month window to achieve minimum subscription cost and reproducible scope, accepting historical-only availability and no tick-level execution data.

### Discussion (Context)

Basic documents minute bars, two years of historical access, 5/minute and an eight-hour lag in baseline sources. The POC needs closed historical OHLCV, not live market data. Real account coverage and authorization remain unverified. An embargo-aware window differs from current wall-clock time.

**Alternatives and trade-offs:** Paid flat files are faster for large downloads but violate zero-cost objective; other licensed historical providers are future adapters; fetch every timeframe wastes quota; Basic M1 REST is sufficient only if authorized and complete.

### Solution (Decision)

Freeze UTC asOf and choose last common closed eligible session end at least 8h15m before it (8h plan lag + proposed safety lag). Convert to NY calendar time, subtract two calendar months, expand to relevant session open; record actual bounds. Retrieve additional warmup/overlap without counting as test period. Use GET /futures/v1/aggs/{ticker}, resolution=1min, nanosecond window_start.gte and .lt, ascending time and limit ≤50,000. No live or paid endpoints. Request only M1 data; generate higher timeframes locally. Treat actual authenticated responses as contract verification, not permission proof.

### Consequences (Results)

- **Expected benefits:** Single base dataset to feed all seven aggregates and reproducible historical comparisons.
- **Costs and risks:** Data is delayed; more than 8 baseline pages may be needed due to expired contracts and overlaps. 2 months is not statistical proof of profitability.
- **Verification and acceptance:** MD-001-P/N and MD-005-P/N; validate frozen window, bounds, empty/malformed result and entitlement error using mock client. O1/O2 signed before authenticated smoke test.
- **Revisit trigger:** Revisit if coverage/pricing/limits change, free rights denied, or strategy requires trade/quote data.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-001-P/N, MD-005-P/N.


---

## MDP-ADR-007 — Pace all requests and bound transient recovery

**Phase:** M2 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-002 | **Related decisions:** MDP-ADR-003, MDP-ADR-006, MDP-ADR-008, MDP-ADR-009, MDP-ADR-016  
**EARS trace:** MD-003, MD-006, MD-023

### Prologue (Summary)

In the context of using one free futures quota across all products and endpoints, facing 429s, retries, restart bursts and a ten-minute target, we decided for a single shared paced RestClient with Bucket4j and bounded retries to achieve predictable request compliance and recoverability, accepting a lower maximum throughput than the published limit.

### Discussion (Context)

Published budget is shared by futures, not individual ticker. Reference, aggregation and pagination requests consume time. A burst-based limiter alone can violate a rolling interval; retries can amplify bursts. Other apps using same credentials must be coordinated.

**Alternatives and trade-offs:** Use full 5/minute without slack; parallel workers and independent buckets; conservative 4/minute single permit stream (selected). The first two can exceed entitlement or create avoidable 429s.

### Solution (Decision)

One HTTP attempt start at least 15 seconds apart using monotonic time; at most 4 starts per rolling half-open 60s window. Share limiter across all collector operations and use a lock to exclude a second writer; coordinate with other clients. After unclean restart wait 60s if previous request history unavailable. Honor Retry-After; otherwise ≥65s jitter for 429; bounded 5xx/timeouts backoff, max 5 attempts and remaining-deadline timeout. Stop on 400/401/403; 200 payload errors fail. No key rotation or paid fallback. If deadline expires checkpoint and report target missed.

### Consequences (Results)

- **Expected benefits:** Lower throttling probability and predictable budget, explicit recovery rather than silent truncation.
- **Costs and risks:** At most ~40 attempt starts in 600s with no margin; network delays, extra metadata and 429 waits can exceed target.
- **Verification and acceptance:** MD-003-P/N and MD-006-P/N with fake monotonic clock and mock HTTP; verify all attempts use same limiter and Retry-After. MD-023 measured in M8.
- **Revisit trigger:** Revisit only with verified higher entitlement or actual measurements that justify pacing change; never bypass published limit.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-003-P/N, MD-006-P/N, MD-023-P/N.


---

## MDP-ADR-008 — Resolve point-in-time contract identity and reference coverage

**Phase:** M2 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-003 | **Related decisions:** MDP-ADR-006, MDP-ADR-007, MDP-ADR-012, MDP-ADR-014  
**EARS trace:** MD-004, MD-013, MD-017

### Prologue (Summary)

In the context of collecting futures across quarterly and gold expiration cycles, facing ambiguous root symbols, spreads and future-biased contract choice, we decided for dated outright contract inventory and product/session metadata to achieve accurate coverage and causal rollover decisions, accepting extra reference calls and operator-reviewed cutoff data.

### Discussion (Context)

Root symbols represent many tradable contracts; a one-digit year ticker can be ambiguous across decades. Contracts can list/expire within a range and nearest expiry is not necessarily liquid. Gold delivery risk differs from financial futures. Schedule data is product-specific.

**Alternatives and trade-offs:** Hardcode front contracts (quick, brittle and lookahead-prone); use a continuous or adjusted price symbol (can conceal roll); discover actual dated outright contracts and use a root mapping (selected).

### Solution (Decision)

Query /futures/v1/contracts, /products and /schedules with dated filters, page size ≤1000 for reference list endpoints. Resolve stable identity venue+root+full expiry or stable provider identifier; ticker alias. Check first/last trade dates and effective tick size; exclude spreads/combos even when type metadata is anomalous. Union start/end/intermediate listing/expiry coverage, verify uncovered periods by additional reference evidence, do not infer absence from two endpoint snapshots. Preserve candidate inventory and calendar events. Require approved GC delivery/first-notice cutoff before roll; a last_trade_date alone is insufficient.

### Consequences (Results)

- **Expected benefits:** Actual-contract prices, correct metadata, transparent overlap planning and no reliance on guessed symbol names.
- **Costs and risks:** Discovery can exceed request plan; gold cutoff may need a separate authorized reference; missing metadata blocks affected range.
- **Verification and acceptance:** MD-004-P/N; fixtures include spread, missing metadata, two expiries, intra-range listing. MD-013 calendar and MD-017 roll tested at M5/M6. O2/O3 gate real data.
- **Revisit trigger:** Revisit when historical range, instruments, vendor contract schema or product delivery rules change.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-004-P/N, MD-013-P/N, MD-017-P/N.


---

## MDP-ADR-009 — Make pagination and restart recovery idempotent

**Phase:** M3 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-005 | **Related decisions:** MDP-ADR-005, MDP-ADR-006, MDP-ADR-007, MDP-ADR-010  
**EARS trace:** MD-005, MD-007, MD-008

### Prologue (Summary)

In the context of transferring multi-page historical results, facing cursor expiry, interruption between durable page and checkpoint and partial coverage, we decided for a persisted page journal with validated opaque cursors and idempotent requery to achieve complete ranges and safe restart without duplicated candles, accepting extra disk metadata and occasional repeated requests.

### Discussion (Context)

One page can contain up to 50k records, but result count alone is not proof of completeness. A network failure after response receipt may occur before checkpoint update. Cursor URLs can contain secrets or invalid hosts.

**Alternatives and trade-offs:** Keep cursors only in memory; advance checkpoint before page persistence; durable commit-before-cursor (selected). The first loses progress, the second can skip data.

### Solution (Decision)

Fetch pages in stable timestamp order and follow validated next_url until absent; validate HTTPS host, endpoint, status, request range and contract. Reject cursor loops, malformed pages, unexpected redirects and error statuses. Persist raw page and redacted provenance before durable checkpoint, retaining plan ID, frozen query fingerprint, page hash, last verified key and retry/deadline state. Resume same plan; expired cursor requery verified range with overlap or restart bounded range. Equal duplicates collapse; conflicting values block review. Do not publish exhausted status early.

### Consequences (Results)

- **Expected benefits:** Recovery after crash reuses durable data and protects against silently missing pages.
- **Costs and risks:** Repeated requests and additional staging; cursor state must be protected. Provider corrections can make a requery non-identical.
- **Verification and acceptance:** MD-005-P/N, MD-007-P/N, MD-008-P/N; simulate two pages, short page with next_url, cursor loop, off-host link, failure after raw commit and expired cursor; verify no lost/duplicated keys.
- **Revisit trigger:** Revisit if API cursors or snapshot semantics change, or provider offers a separately licensed bulk endpoint.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-005-P/N, MD-007-P/N, MD-008-P/N.


---

## MDP-ADR-010 — Refresh with overlap and version corrections

**Phase:** M3 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-005; extends incremental ingestion | **Related decisions:** MDP-ADR-004, MDP-ADR-005, MDP-ADR-009, MDP-ADR-011  
**EARS trace:** MD-025, MD-009, MD-010

### Prologue (Summary)

In the context of updating previously acquired historical minute bars, facing late corrections and inconsistent results across reruns, we decided for overlapping incremental downloads with explicit conflict review and new generation publication to achieve idempotent maintenance and reproducible historical experiments, accepting multiple generations and manual correction decisions.

### Discussion (Context)

Incremental updating reduces daily usage; historical vendor data may change. Overwriting published files mutates a backtest’s inputs. A retained prior snapshot is usable only while licensing permits.

**Alternatives and trade-offs:** Append only from last timestamp (misses corrections); overwrite latest file (breaks replay); overlapping re-fetch and immutable versioned publication (selected).

### Solution (Decision)

Default overlap two eligible sessions (proposal), freeze same calendar and eligibility inputs for each run. Requery overlap with same limiter; compare key and exact payload values. Identical rows deduplicate and logical-content hash stays unchanged for equivalent dataset. Conflicting row quarantined, reviewed with provenance; on approved correction rebuild all affected aggregate and roll decision windows, publish new generation and retain authorized pinned old snapshot. Reconcile missing coverage; no forward fill. Support scheduled or on-demand operation without introducing live ingestion.

### Consequences (Results)

- **Expected benefits:** Small daily maintenance workload and traceable revisions with repeatable prior results.
- **Costs and risks:** Requires disk lifecycle policy, correction review and potential downstream rebuild; no hard guarantee of daily duration.
- **Verification and acceptance:** MD-025-P/N, MD-009-P/N, MD-010-P/N; identical overlap yields same logical digest; correction produces new version only after review; active reader sees original snapshot.
- **Revisit trigger:** Revisit overlap size based on observed revision frequency or provider correction notices.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-025-P/N, MD-009-P/N, MD-010-P/N.


---

## MDP-ADR-011 — Enforce strict data quality and classify gaps

**Phase:** M4 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** New; supports ADR-004/005 | **Related decisions:** MDP-ADR-004, MDP-ADR-008, MDP-ADR-009, MDP-ADR-010, MDP-ADR-012, MDP-ADR-013  
**EARS trace:** MD-011, MD-012

### Prologue (Summary)

In the context of using history to detect liquidity sweeps, structure changes and SMT, facing invalid values, duplicates and unknown empty minutes, we decided for a strict validation gate with evidential gap classification to achieve trustworthy candle inputs and transparent backtest limitations, accepting possible blocked datasets when gaps cannot be verified.

### Discussion (Context)

Missing open-market minutes may reflect genuinely no trades or a provider failure; repeated empty lists are not proof. Fabricated prices or false gaps can distort price action. Contract metadata and calendar determine expected observations.

**Alternatives and trade-offs:** Forward-fill missing prices (can create synthetic patterns); accept gaps silently (biased results); explicit gap status and strict rejection (selected).

### Solution (Decision)

Check contract identity and trading validity, minute alignment, expected session membership, effective tick grid, OHLC consistency, nonnegative integral counts, numeric bounds and stable sorting. Validate uniqueness, collapse exact duplicates, quarantine conflicts. Compare expected trading minutes to observed and independently evidenced no-trade minutes; classify scheduled closed, pre/post listing, verified no-trade, unknown open minute or invalid. Never manufacture candles. Unknown required active-range gaps block strict publication/replay; candidate gaps also block dependent volume decisions. Emit quality report with product/session/contract coverage, reason, provenance and repair state.

### Consequences (Results)

- **Expected benefits:** No hidden fabricated observations; strategy inputs carry explicit completeness and issue evidence.
- **Costs and risks:** Real data may be unusable under strict policy without extra permission/evidence; validation consumes time. Does not establish provider correctness beyond available evidence.
- **Verification and acceptance:** MD-011-P/N and MD-012-P/N; test invalid high/low, off-grid price, integer overflow, scheduled break, known no-trade, unexplained hole, duplicate and conflict. Independent authorized comparison optional, not assumed.
- **Revisit trigger:** Revisit strictness only through a new testable research profile; do not silently change default.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-011-P/N, MD-012-P/N.


---

## MDP-ADR-012 — Use product-specific exchange sessions and DST-safe boundaries

**Phase:** M5 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-004 | **Related decisions:** MDP-ADR-008, MDP-ADR-011, MDP-ADR-013, MDP-ADR-014  
**EARS trace:** MD-013, MD-015

### Prologue (Summary)

In the context of aggregating futures sessions spanning midnight and DST, facing UTC calendar buckets that misalign day/week bias and break windows, we decided for versioned exchange UTC intervals plus America/New_York strategy alignment to achieve correct session dates and causal daily/weekly availability, accepting calendar dependencies and explicit holiday/short-session exceptions.

### Discussion (Context)

Futures sessions often begin the evening before trading date. Hours, early close and internal breaks vary by product; Sunday evening belongs to Monday’s trading date. UTC midnight is not D1. Local times can repeat or not exist at DST transitions.

**Alternatives and trade-offs:** Use fixed 18:00–17:00 template for all days (incorrect exceptions); use UTC calendar days/weeks (strategy mismatch); derive from product schedule events and freeze calendar (selected).

### Solution (Decision)

Translate recognized provider open/close/pause/resume UTC schedule events into ordered tradable intervals, validate trading date, reject unknown/missing calendar events until reviewed. Use ISO instants and IANA ZoneRules; repeated local hours have distinct offsets, nonexistent local times skipped. D1 uses exchange trading session, W1 uses Monday-based ISO trading-date week and actual final scheduled close; complete holiday/early-close sessions are valid, incomplete input boundaries are partial. Version and hash calendars; no guessing holidays or widening schedule ranges beyond evidence.

### Consequences (Results)

- **Expected benefits:** Daily bias and weekly expansion use exchange-aligned closes, with no DST shift or artificial midnight bar.
- **Costs and risks:** Requires authoritative dated schedule coverage; calendar corrections imply new snapshots. Chart-vendor H4 conventions need separate signoff.
- **Verification and acceptance:** MD-013-P/N and MD-015-P/N: DST spring/fall, Sunday evening, holiday, early close, internal break, partial last week and missing event fixtures. O4 chart alignment review.
- **Revisit trigger:** Revisit on exchange schedule changes, new products, timezone policy or chart-provider alignment evidence.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-013-P/N, MD-015-P/N.


---

## MDP-ADR-013 — Reduce directly from M1 into seven completed timeframes

**Phase:** M5 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-004 | **Related decisions:** MDP-ADR-004, MDP-ADR-011, MDP-ADR-012, MDP-ADR-014  
**EARS trace:** MD-014, MD-015, MD-016

### Prologue (Summary)

In the context of generating multi-timeframe price-action inputs, facing cross-contract bars, chained rounding and premature visibility, we decided for one direct session-aware M1 reducer with explicit completeness flags to achieve consistent OHLCV, exact VWAP inputs and no extra provider calls, accepting repeated local aggregation work and excluded partial pattern bars.

### Discussion (Context)

All requested timeframes can be constructed from M1 without seven API streams. Some H4 boundaries differ across chart vendors. Scheduled short sessions are not the same as missing history. Optional dollar volume/transactions cannot be reconstructed when absent.

**Alternatives and trade-offs:** Download each timeframe (uses quota, may differ in alignment); chain M1→M5→H1 (dependencies and boundary propagation); directly reduce M1 per timeframe (selected).

### Solution (Decision)

Build M5/M15/M30/H1 on explicit local clock boundaries, H4 proposed 18:00/22:00/02:00/06:00/10:00/14:00 New York, split intraday at breaks and session end. Build D1/W1 per ADR-012. Group by actual contract; O first, H max, L min, C last, V checked sum; nullable sums unknown if any source missing. Store source count, expected/observed/no-trade minutes, quality flags and actual exclusive end. No output price for empty bucket. Exclude unknown, partial range and clipped intraday bars from strict pattern input (e.g. 14–17 ET H4 tail); complete shortened D1/W1 are eligible. VWAP only when sum(dollar_volume) and positive volume available.

### Consequences (Results)

- **Expected benefits:** Exact reusable aggregate semantics, zero extra timeframe API requests, simple independent oracle testing.
- **Costs and risks:** Direct computation repeats scans; H4 strict exclusion may reduce signals relative to a vendor chart. Target timing must be measured, not assumed.
- **Verification and acceptance:** MD-014-P/N, MD-015-P/N, MD-016-P/N; five-row exact reduction, zero/optional volume, clipped H4, partial week, session break and no early emission. O4 signoff before chart parity claims.
- **Revisit trigger:** Revisit when H4 alignment, new timeframe (e.g. 3m), or performance tests require a separately versioned policy.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-014-P/N, MD-015-P/N, MD-016-P/N.


---

## MDP-ADR-014 — Roll futures causally and reset contract-specific state

**Phase:** M6 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-003 | **Related decisions:** MDP-ADR-008, MDP-ADR-011, MDP-ADR-012, MDP-ADR-013, MDP-ADR-015  
**EARS trace:** MD-017, MD-018

### Prologue (Summary)

In the context of comparing multiple futures roots while actual contracts expire, facing roll gaps masquerading as FVG or SMT and future-volume lookahead, we decided for a frozen prior-session-volume root map with expiry/delivery guards and reset/warmup to achieve tradable, causal contract identity and safe strategy state isolation, accepting overlap downloads, discontinuous analysis and missed signals during warmup.

### Discussion (Context)

Individual contracts have distinct price levels and liquidity changes. A continuous adjusted series is not a tradable price. Gold first-notice/delivery risk means a last-trade-only rule may be unsafe. SMT must compare causally aligned roots.

**Alternatives and trade-offs:** Nearest expiry roll (simpler but liquidity mismatch); use full today volume (lookahead); back-adjust prices (changes levels); prior completed session volume with mandatory safe cutoff (selected).

### Solution (Decision)

Preapprove dated eligible outright candidates and safety dates by product. Initial selection from prior completed warmup session. Keep incumbent unless later eligible candidate strictly exceeds prior completed session volume; tie holds. Mandatory switch before cutoff; choose by prior volume, then expiry and stable ID. No backwards roll; missing volume/cutoff/safe successor blocks root. Effective at next session boundary; persist decisionTime, effectiveTime, evidence and policy digest. Do not splice OHLC across contracts or simulate rollover orders. At switch emit event, reset contract-specific indicators/structure, warm from new contract history only; suppress signals until ready.

### Consequences (Results)

- **Expected benefits:** Prevents artificial cross-roll structural signals and reproduces selection per run.
- **Costs and risks:** Overlap and warmup cost HTTP requests/storage; lost continuity and temporary unavailability; not a claim of optimal trading rollover.
- **Verification and acceptance:** MD-017-P/N and MD-018-P/N; prior volume winner/tie, later session volume hidden, mandatory cutoff, missing GC cutoff and price gap reset; O3 approval before real roll.
- **Revisit trigger:** Revisit with product-specific liquidity evidence, delivery policy changes or strategy requests for continuous analysis; keep actual execution prices separate.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-017-P/N, MD-018-P/N.


---

## MDP-ADR-015 — Replay pinned snapshots through TA4J and retain database parity

**Phase:** M7 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-007 | **Related decisions:** MDP-ADR-004, MDP-ADR-005, MDP-ADR-012, MDP-ADR-013, MDP-ADR-014  
**EARS trace:** MD-019, MD-020, MD-021, MD-024

### Prologue (Summary)

In the context of feeding closed market observations to C01/C02 and backtest strategies, facing lookahead, ordering races and storage-specific numeric behavior, we decided for snapshot-pinned event groups and DecimalNum TA4J adapter with repository contract parity to achieve deterministic multi-instrument indicators and future TimescaleDB migration, accepting strict replay coordination, exact numerical overhead and deferred database work.

### Discussion (Context)

Prebuilt aggregates can reveal future highs if exposed early. NQ and ES must both be present at a shared close before SMT evaluation. TA4J can consume exact decimal values, but version-specific builder and context policies must be validated. CSV and future DB adapters must expose equivalent semantics.

**Alternatives and trade-offs:** Strategies read CSV directly (coupling); use wall-clock async streams (nondeterminism); use double by default (precision drift); use repository boundary + deterministic coordinator (selected).

### Solution (Decision)

Pin manifest/config/calendar/roll digests. Read contract/timeframe/start half-open range; independently filter actual end/availableAt ≤ logical clock. Process roll events, group all simultaneous eligible closes, stable tie order product/contract/timeframe/start, build snapshot before evaluation; missing related root remains unavailable, no stale substitution. Historical event-time availability explicitly differs from delayed Basic access. DecimalNum with proposed MathContext 34 HALF_EVEN, no intermediate double, actual end/period and isolated contract series. Warmup excluded from trading. Future TimescaleDB adapter: stage COPY, exact NUMERIC/time keys, preserve already-computed boundaries, compare row keys, hashes, counts, coverage and event digest; no SQL deployment now.

### Consequences (Results)

- **Expected benefits:** Deterministic repeatable replay, precise values and migration without strategy modifications.
- **Costs and risks:** More explicit event scheduling and state management; TA4J compatibility and numeric performance pending. Future DB parity needs a separate change and licensing approval.
- **Verification and acceptance:** MD-019-P/N, MD-020-P/N, MD-021-P/N, MD-024-P/N: simultaneous SMT close, future-bar access rejection, identical repeat digest, incorrect precision alignment rejection, synthetic repository parity fixture. No real migration claimed.
- **Revisit trigger:** Revisit if TA4J API changes, new streaming/live requirements or storage migration begins; use shadow replay and rollback while rights valid.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-019-P/N, MD-020-P/N, MD-021-P/N, MD-024-P/N.


---

## MDP-ADR-016 — Accept the POC only through measured cold benchmark and review

**Phase:** M8 | **Status:** Proposed | **Version:** 0.1 | **Decision owner:** Trading project owner / architect (approval pending)

**Baseline relationship:** ADR-002; expands signoff | **Related decisions:** MDP-ADR-002, MDP-ADR-003, MDP-ADR-005, MDP-ADR-007, MDP-ADR-011, MDP-ADR-013, MDP-ADR-014, MDP-ADR-015  
**EARS trace:** MD-023, MD-022, MD-026

### Prologue (Summary)

In the context of accepting a two-month four-root data pipeline, facing optimistic timing estimates and temptation to bypass quality/rate limits, we decided for an end-to-end cold benchmark with explicit quality, rights and resume gates to achieve evidence-based acceptance without incomplete datasets being passed as successful, accepting potential missed ten-minute SLO and separate synthetic acceptance.

### Discussion (Context)

Nominal 42×1380×4=231,840 M1 bars, ~306k rows with aggregates before overlap. Eight theoretical bar pages omit references/rolls. A planned 36 attempts ×15s≈540s leaves only ~60s for remaining overhead; actual throughput not measured. Hardware: Ryzen 9 3900, 32GB RAM, 1TB NVMe local reference.

**Alternatives and trade-offs:** Measure only network transfer (misleading); ignore discovery or gaps to meet target (rejected); measure entire authorized cold plan and publish evidence (selected).

### Solution (Decision)

Start wall-clock measurement before discovery, no cached vendor dataset; include product/contract/schedules, all pages, limiter waits, parse, disk, validation, aggregation, checksums and publication. Under 600 seconds strictly, all four roots at least two calendar months, M1 plus seven aggregates, no unresolved required gaps or duplicate keys, no budget violation, real rights confirmed. Warmup separate. Record request/byte/bar counts and stage timings. If deadline reached mark miss and checkpoint; resume without claiming cold success. Run synthetic failure drills and repeat same replay digest. Perform rights revocation drill on synthetic dataset, owner review O1–O7 and H4 parity. Synthetic-only engineering acceptance is not real-data benchmark acceptance.

### Consequences (Results)

- **Expected benefits:** Objective readiness determination and reproducible performance evidence; prevents skewed metrics and unlawful shortcuts.
- **Costs and risks:** Free plan may be too slow for all metadata, overlaps and retries; strict gaps may block publication. No guaranteed 10-minute outcome or trading edge.
- **Verification and acceptance:** MD-023-P/N: 540s full valid fixture passes; ≥600s or incomplete coverage fails. Actual authorized cold run pending. MD-022/026 purge and redaction drills; all 26 EARS tests and 52 scenarios require evidence before acceptance.
- **Revisit trigger:** Revisit on measured SLO miss (optimize plan or seek owner approval for different licensed provider/target), material requirements change or production transition.
- **Observed results:** Not implemented or measured; record evidence at milestone exit. Acceptance IDs: MD-023-P/N, MD-022-P/N, MD-026-P/N.


## Requirement-to-decision cross-reference

Every row maps to the existing EARS RTM; no requirement is renumbered. Some requirements affect multiple phases by design.

| EARS ID | Mapped decisions | Acceptance |
|---|---|---|
| MD-001 | MDP-ADR-006 | MD-001-P, MD-001-N |
| MD-002 | MDP-ADR-002 | MD-002-P, MD-002-N |
| MD-003 | MDP-ADR-007 | MD-003-P, MD-003-N |
| MD-004 | MDP-ADR-008 | MD-004-P, MD-004-N |
| MD-005 | MDP-ADR-006, MDP-ADR-009 | MD-005-P, MD-005-N |
| MD-006 | MDP-ADR-007 | MD-006-P, MD-006-N |
| MD-007 | MDP-ADR-005, MDP-ADR-009 | MD-007-P, MD-007-N |
| MD-008 | MDP-ADR-009 | MD-008-P, MD-008-N |
| MD-009 | MDP-ADR-004, MDP-ADR-010 | MD-009-P, MD-009-N |
| MD-010 | MDP-ADR-005, MDP-ADR-010 | MD-010-P, MD-010-N |
| MD-011 | MDP-ADR-011 | MD-011-P, MD-011-N |
| MD-012 | MDP-ADR-011 | MD-012-P, MD-012-N |
| MD-013 | MDP-ADR-008, MDP-ADR-012 | MD-013-P, MD-013-N |
| MD-014 | MDP-ADR-013 | MD-014-P, MD-014-N |
| MD-015 | MDP-ADR-012, MDP-ADR-013 | MD-015-P, MD-015-N |
| MD-016 | MDP-ADR-013 | MD-016-P, MD-016-N |
| MD-017 | MDP-ADR-008, MDP-ADR-014 | MD-017-P, MD-017-N |
| MD-018 | MDP-ADR-014 | MD-018-P, MD-018-N |
| MD-019 | MDP-ADR-001, MDP-ADR-004, MDP-ADR-015 | MD-019-P, MD-019-N |
| MD-020 | MDP-ADR-015 | MD-020-P, MD-020-N |
| MD-021 | MDP-ADR-015 | MD-021-P, MD-021-N |
| MD-022 | MDP-ADR-002, MDP-ADR-016 | MD-022-P, MD-022-N |
| MD-023 | MDP-ADR-007, MDP-ADR-016 | MD-023-P, MD-023-N |
| MD-024 | MDP-ADR-004, MDP-ADR-015 | MD-024-P, MD-024-N |
| MD-025 | MDP-ADR-010 | MD-025-P, MD-025-N |
| MD-026 | MDP-ADR-001, MDP-ADR-003, MDP-ADR-016 | MD-026-P, MD-026-N |

## References and validation status

- Master specification above, v0.1, current Library version 0. Sections 3–7 define configuration, domain and interfaces; §9 contains prior ADRs; §10 contains 26 EARS requirements and 52 planned acceptance scenarios.
- Existing OpenSpec package: [MarketDataPlatform-CSV-POC-OpenSpec-v0.1.zip](https://chatgpt.com/library?file_id=libfile_fde3_f-542ad96e144c8191916466b6c5d4fbf8_6b9002d07f7c81919832d1ee6099710d&account_id=personal), change add-csv-market-data-poc, RTM and M0–M8.
- External API and rights claims are inherited from the master’s documented evidence, checked there on 2026-12-18, not new authenticated verification. [Pricing](https://massive.com/pricing?product=futures), [Aggregates](https://massive.com/docs/rest/futures/aggregates), [Contracts](https://massive.com/docs/rest/futures/contracts), [Schedules](https://massive.com/docs/rest/futures/schedules), [Rate limits](https://massive.com/knowledge-base/article/what-is-the-request-limit-for-massives-restful-apis), [Individuals terms](https://massive.com/legal/individuals-terms-of-service), [Market Data Terms](https://massive.com/legal/market-data-terms-of-service), [CME Subscriber Addendum](https://www.cmegroup.com/market-data/files/ILA-Subscriber-Addendum-june-2026.pdf).
- All decisions proposed; all acceptance scenarios NOT RUN; no benchmark, API calls, licensing determination or implementation performed. Document structure and traceability validated mechanically.
