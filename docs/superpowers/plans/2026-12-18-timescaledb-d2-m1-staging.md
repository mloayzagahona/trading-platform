# D2 — Exact, Recoverable M1 Staging Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task after review. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Stage synthetic canonical M1 in TimescaleDB with exact CSV/DB parity and reproducible restart behavior.

**Architecture:** D2 is an internal staging capability built on the D1 readiness/entitlement gate — not an operator command. trading-market-data writes and re-verifies the typed canonical artifact (fixed v0.1 21-column layout, monthly UTC partitions, SHA-256 logical digest); trading-app re-verifies it, checks STORE entitlement, confirms V002 readiness, and copies rows directly into a generation-keyed `candle_1m` hypertable in one transaction after independent readback — never publishing, never writing `dataset_current`, never exposing staged data to a reader.

**Tech Stack:** Java 25, JDK NIO/CSV, PostgreSQL JDBC COPY, Flyway, Testcontainers, Spring Boot 4.x.

**Spec:** [D2 UML + EARS specification](../specs/2026-12-18-timescaledb-market-data-d2-m1-staging-UML-EARS-Specification.md), UC-MDS-001/002/003, REQ-MDS-001–029; [D1 plan](./2026-12-18-timescaledb-d1-local-readiness.md); [v0.1 baseline](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-CSV-POC-Specification-v0.1.md) §5.3/§5.4.

## Global Constraints

- Local `BACKTEST` only; synthetic inputs. No vendor requests during automated verification. D2 consumes the D1 `STORE` gate before any artifact or database side effect.
- Keep core JDK-only, Spring in `trading-app`, TA4J in `trading-analysis`. No OpenSpec changes. No new CLI subcommand; the TimescaleDB startup entry point stays readiness-only and gains only the D2 schema/grant checks.
- D2 never publishes: never marks a generation `PUBLISHED`, never writes `dataset_current`, exposes no snapshot read operation, and never exposes staged data to the operational reader.
- Preserve V001 state values `STAGED`, `PUBLISHED`, `QUARANTINED`. `staging/<run-id>/` is reserved for run staging, not the canonical target. No automatic compression, retention, drop, or continuous-aggregate policy in V002.
- Java checks: `./mvnw spotless:apply` then `./mvnw -B verify`. A focused Maven check uses `./mvnw -B -pl <module> -am -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false test`. Each task's focused check is run once red and once green.
- Java paths of the form `<module>:<package>/<Class>.java` are relative to `<module>/src/main/java/com/melg/trading/`; test paths use `src/test/java`.
- One commit at the end: before it, tests must run green and the code must be formatted (`./mvnw spotless:apply`).

## Review Focus

- Digest drift: the logical digest must be stable across reruns and independent of the artifact path, dataset ID, and timestamps (Task 1, `preciseDecimalAndNullRoundTrip`).
- Decimal identity: equivalent spellings (`1.0` vs `1.00`) are one value; null is distinct from zero (Task 1, `equalDuplicateCollapsesButNullVersusZeroConflicts`).
- Interrupted staging: a failed COPY or attestation must leave zero visible rows/metadata/attestation (Task 3, `interruptedCopyCanRetrySameId`).
- Reader privilege creep: an operational reader must never see staged rows, metadata, generation records, or attestations (Task 2, `readerCannotReadStagingRelations`; Task 3, `readerCannotReadStagingOrBaseTables`).
- Quarantine terminalization: a proven stored mismatch quarantines the ID permanently and rejects same-ID retries (Task 3, `wrongDigestQuarantinesStage`).

## File structure

- `trading-core:core/marketdata/DatasetId.java`, `MinuteBar.java`, `Quality.java`, `MarketDataMetadata.java`, `CoverageAssessment.java`, `StagedDataset.java`, `StagingResult.java`, `DatasetStager.java` — caller-supplied identity and the staging port contract. JDK-only. `MarketDataMetadata` carries source identity, per-contract tick sizes, declared half-open windows, a versioned schedule, closure/no-trade evidence, and manifest hashes; its inner record shapes (`ContractTick`, `CoverageWindow`, `ScheduleVersion`, `NoTradeEvidence`) are the implementer's choice within that contract.
- `trading-market-data:marketdata/dataset/CanonicalM1.java` — canonical artifact write/verify: 21-column layout, atomic publication, digest, manifest, reuse/tamper rejection.
- `trading-market-data:marketdata/dataset/MinuteCoverage.java` — strict coverage classification over frozen metadata and bars.
- `trading-app:app/marketdata/TimescaleM1Stager.java` — staging/reconcile runtime: entitlement gate, V002 readiness, per-ID serialization, COPY, readback, attestation, quarantine.
- `trading-app:app/DatabaseReadiness.java` (modify) — require migration 002 and validate V002 staging relations and effective reader/writer grants.
- `trading-app:db/marketdata/V002__m1_staging.sql` — generation-keyed `candle_1m` hypertable and metadata/attestation relations; grants.
- Tests: `trading-market-data:marketdata/dataset/{CanonicalM1Test,MinuteCoverageTest}.java`, `trading-app:app/marketdata/TimescaleM1StagerTest.java`, `trading-app:app/DatabaseReadinessTest.java` (modify).

---

### Task 1: D2.1 — Canonical M1 artifact (write and verify)

**Files:**
- Create: `trading-core:core/marketdata/{DatasetId,MinuteBar,Quality,MarketDataMetadata,CoverageAssessment}.java`
- Create: `trading-market-data:marketdata/dataset/{CanonicalM1,MinuteCoverage}.java`
- Test: `trading-market-data:marketdata/dataset/{CanonicalM1Test,MinuteCoverageTest}.java`

**Interfaces:**
- `DatasetId` — `record DatasetId(String value)`; non-blank, caller-supplied, immutable. Used by every later staging task.
- `MinuteBar` — `record MinuteBar(String contractId, Timeframe timeframe, Instant barStart, Instant barEnd, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, long volume, BigDecimal dollarVolume, Long tradeCount, int sourceBarCount, int expectedTradingMinutes, int observedMinutes, int verifiedNoTradeMinutes, Quality quality, String source)`; `barEnd = barStart + 60 seconds`; M1 raw conventions (`sourceBarCount=1`, `expectedTradingMinutes=1`, `observedMinutes=1`, `verifiedNoTradeMinutes=0`, `quality=COMPLETE`). `Quality` is an enum: `COMPLETE, TRUNCATED, PARTIAL_RANGE, UNKNOWN_GAP, INVALID`.
- `MarketDataMetadata` — `record MarketDataMetadata(String sourceIdentity, List<ContractTick> contracts, List<CoverageWindow> windows, ScheduleVersion schedule, List<NoTradeEvidence> noTradeEvidence, Map<String, String> manifestHashes)`; exact member shapes are the implementer's choice; the contract is: frozen source identity, per-contract tick sizes, declared half-open `[start, end)` UTC windows, a versioned schedule, affirmative closure/no-trade evidence, and the manifest hashes recorded at write time.
- `CoverageAssessment` — `record CoverageAssessment(long expectedTradingMinutes, long observedMinutes, long verifiedNoTradeMinutes, long scheduledClosureMinutes, long unknownMinutes)`; derived by `MinuteCoverage.assess(MarketDataMetadata metadata, Stream<MinuteBar> bars)`; every declared minute is classified as scheduled closure, observed, affirmed no-trade, or unknown; `unknownMinutes == 0` is required for strict staging.
- `CanonicalM1.write(Path artifact, Stream<MinuteBar> bars, MarketDataMetadata metadata)` — validates rows (minute alignment, OHLC order/positivity, tick grid, nonnegative volume/counts, checked `long` limits, declared contract/range/session membership), normalizes decimal identity, collapses equal rows at one logical key `(contractId, 1m, barStart)`, rejects conflicts, resolves coverage via `MinuteCoverage`, writes the fixed v0.1 21-column monthly UTC partitions plus frozen metadata/evidence and `manifest.json` through a temporary sibling and atomic publication at the new target (refusing a nonempty existing target, reusing an already verified artifact on retry), and returns the canonical logical digest (SHA-256 over the versioned canonical byte projection — deterministic UTF-8 serialization of sorted normalized rows plus classification metadata plus the schema version, excluding dataset ID, paths, creation/retrieval timestamps, and run identifiers).
- `CanonicalM1.open(Path artifact, MarketDataMetadata metadata)` — verifies manifest file hashes, schema version, logical digest, and metadata/evidence identity, then returns an ordered, closeable `Stream<MinuteBar>`; rejects tampered/invalid artifacts without emitting partial rows.

**Consumes:** JDK NIO/CSV; existing `Timeframe` (`MINUTE_1`); `trading-core` contract package.
**Produces:** `CanonicalM1` and `MinuteCoverage` used by Task 3; `DatasetId`, `MinuteBar`, `MarketDataMetadata`, `CoverageAssessment` used by Task 3.

**Coverage:** REQ-MDS-007–015, REQ-MDS-028 (artifact half); AC-MDS-001, AC-MDS-002, AC-MDS-003, AC-MDS-004, AC-MDS-006.

- [ ] **Step 1: Write the failing tests** — `CanonicalM1Test`:
  - `preciseDecimalAndNullRoundTrip` — write a known-answer artifact (`1.0`/`1.00` equal; null optional `dollar_volume`/`trade_count`; checked counts); assert the header row is exactly `root,venue,contract_id,ticker,timeframe,bar_start,bar_end,session_date,open,high,low,close,volume,dollar_volume,trade_count,source_bar_count,expected_trading_minutes,observed_minutes,verified_no_trade_minutes,quality,source`; the partition path is `snapshots/<generation>/canonical/<root>/<contract-id>/1m/<YYYY-MM>.csv`; rows round-trip exactly with null distinct from zero; repeated write yields the same logical digest; the digest is independent of the artifact path.
  - `equalDuplicateCollapsesButNullVersusZeroConflicts` — two identical rows at one logical key collapse to one; rows differing in a nullable field (null vs `0`) or source identity at the same key are rejected with `M1_KEY_CONFLICT`.
  - `invalidTickOrOverflowIsRejected` — non-minute `barStart`, wrong OHLC order, price off the tick grid, and volume > `Long.MAX_VALUE` each fail before any file is written (`M1_INPUT_INVALID`).
  - `tamperedArtifactIsRejected` — write a valid artifact, corrupt one partition byte or the manifest, then `open()` rejects with `M1_ARTIFACT_INVALID` and emits no partial rows.
  - `closedAndProvenNoTradeAreNotUnknown` — a fixture with a scheduled closure, an observed bar, an affirmed no-trade minute, and an unresolved open minute: closure and no-trade contribute coverage without fabricated rows; the unknown minute yields `unknownMinutes > 0` (strict staging blocked).
- [ ] **Step 2: Run the focused check — expect red** — `./mvnw -B -pl trading-market-data -am -Dtest=CanonicalM1Test,MinuteCoverageTest -Dsurefire.failIfNoSpecifiedTests=false test`. The new assertions must fail for the missing capability, not because fixtures or dependencies are unavailable.
- [ ] **Step 3: Implement** — `DatasetId`, `MinuteBar`, `MarketDataMetadata`, `CoverageAssessment` in trading-core (JDK-only); `MinuteCoverage.assess(...)` and `CanonicalM1.write/open(...)` in trading-market-data. Use deterministic UTF-8 serialization with plain decimals (no scientific notation), RFC 4180 CSV, fixed header, ISO UTC instants with `+00:00` offset, ISO dates, monthly UTC partitions by `bar_start`, deterministic sort by contract/timeframe/UTC start, a temporary sibling directory, file and directory durability, and an atomic publish. Checked `long` volume/counts; reject overflow. Canonical sort and plain-decimal normalization must be stable before hashing. Reject an unknown eligible minute from strict scope.
- [ ] **Step 4: Run the focused check — expect green** — `./mvnw -B -pl trading-market-data -am -Dtest=CanonicalM1Test,MinuteCoverageTest -Dsurefire.failIfNoSpecifiedTests=false test`.

---

### Task 2: D2.2a — V002 migration and readiness extension

**Files:**
- Create: `trading-app:db/marketdata/V002__m1_staging.sql`
- Modify: `trading-app:app/DatabaseReadiness.java` (require migration 002; validate V002 staging relations and effective reader/writer grants)
- Test: `trading-app:app/DatabaseReadinessTest.java` (modify — extend the existing real-container checks)
- Modify: `README.md` (one line: the `timescaledb` profile now requires V002)

**Interfaces:**
- `V002__m1_staging.sql` — creates the generation-keyed `market_data.candle_1m` TimescaleDB hypertable (`TIMESTAMPTZ`, minute-aligned `bar_start`, chunk interval 7 days) with unique logical key `(dataset_id, contract_id, timeframe, bar_start)`, unrestricted `NUMERIC` prices/optional sums, checked `BIGINT` volume/counts, preserved nulls, source lineage, and generation metadata/evidence and attestation relations keyed by `dataset_id` (proposed names `market_data.dataset_metadata` and `market_data.dataset_attestation`); grants the operational writer `SELECT, INSERT, UPDATE` on the staging relations and no read access to the reader; leaves `dataset_current` unwritable by both operational roles; creates no compression, retention, drop, or continuous-aggregate policy; does not touch `dataset_generation` (V001 state values `STAGED`, `PUBLISHED`, `QUARANTINED` are preserved).
- `DatabaseReadiness.verify()` — now requires packaged migration **002** (SUCCESS, checksum, `validationSuccessful`) in addition to the existing V001 checks, and additionally validates that the V002 staging relations exist and that the effective reader/writer grants match D2: reader has no read access to staging relations; writer may write staging/metadata/attestation; neither role may write `dataset_current`. A V001-only database is rejected with a schema diagnostic (`DB_SCHEMA`); a phantom or checksum-mismatched V002 is rejected the same way.

**Consumes:** Existing `DatabaseReadiness` (V001 pattern: `Flyway.configure()...locations("classpath:db/marketdata")`, `flyway.info().current()`, `flyway.validateWithResult()`).
**Produces:** A readiness gate that Task 3 consumes; the V002 migration used by `TimescaleM1StagerTest`.

**Coverage:** REQ-MDS-005, REQ-MDS-006, REQ-MDS-017, REQ-MDS-029; AC-MDS-008.

- [ ] **Step 1: Write the failing tests** — extend `DatabaseReadinessTest` with:
  - `v002ReadyServicePasses` — real pinned container with V001+V002 applied; readiness passes for reader and writer.
  - `v001OnlyDatabaseIsRejected` — V001 applied only; readiness fails with `DB_SCHEMA`.
  - `phantomOrFailedV002IsRejected` — V002 marked applied but a staging relation missing or the checksum mismatched; readiness fails with `DB_SCHEMA`.
  - `readerCannotReadStagingRelations` — reader `SELECT` on `candle_1m` and the metadata/attestation relations is denied.
  - `writerMayWriteStagingButNotDatasetCurrent` — writer `INSERT`/`UPDATE` on staging relations succeeds; `dataset_current` write is denied; reader `INSERT`/`UPDATE` on staging relations is denied.
  - `noAutomaticMaintenanceIsCreated` — catalog inspection shows no automatic compression, retention, drop, or continuous-aggregate policy on `candle_1m` (REQ-MDS-017).
- [ ] **Step 2: Run the focused check — expect red** — `./mvnw -B -pl trading-app -am -Dtest=DatabaseReadinessTest -Dsurefire.failIfNoSpecifiedTests=false test`.
- [ ] **Step 3: Implement** — write `V002__m1_staging.sql` (hypertable + proposed metadata/attestation relations + grants; see file structure for names). Extend `DatabaseReadiness` to require migration 002 with the same checksum/validation pattern as V001, and to check staging-relation existence and effective grants. Apply the migration through the test's existing provisioning path (`migration()` helper) so the real container exercises V001+V002. Add the README line.
- [ ] **Step 4: Run the focused check — expect green** — `./mvnw -B -pl trading-app -am -Dtest=DatabaseReadinessTest -Dsurefire.failIfNoSpecifiedTests=false test`. Require the real-container checks to execute without skips.

---

### Task 3: D2.2b — Staging and reconciliation runtime

**Files:**
- Create: `trading-core:core/marketdata/{StagedDataset,StagingResult,DatasetStager}.java`
- Create: `trading-app:app/marketdata/TimescaleM1Stager.java`
- Test: `trading-app:app/marketdata/TimescaleM1StagerTest.java`

**Interfaces:**
- `StagedDataset` — `record StagedDataset(DatasetId id, String digest, CoverageAssessment coverage)`; non-null only when staged.
- `StagingResult` — `record StagingResult(Status status, StagedDataset staged, String category, String reason)`; `status` ∈ `STAGED | RETRYABLE | QUARANTINED | REJECTED | UNAVAILABLE`; `staged` non-null iff `STAGED`; `category`/`reason` carry a safe category and reason for `REJECTED`/`UNAVAILABLE` — never credentials, row values, raw URLs, or unsanitized driver/filesystem causes.
- `DatasetStager` — `interface DatasetStager { StagingResult stage(DatasetId id, Path artifact); StagingResult reconcile(DatasetId id, Path artifact); }`; `id` is caller-supplied; both methods re-verify the artifact (manifest hashes, schema version, logical digest, coverage classification) before any database side effect.
- `TimescaleM1Stager` — `public final class TimescaleM1Stager implements DatasetStager`; constructed from the artifact-verification path, the D1 `EntitlementGate` (STORE scope), the V002 readiness checks, and the database connection. `stage(...)`: re-verify artifact → decide `STORE` entitlement from trusted origin (synthetic → authorize without credentials; unknown/unverified → deny before any side effect) → confirm V002 readiness and role access → acquire a per-dataset-ID database write boundary (`pg_advisory_xact_lock` keyed on the dataset ID, inside the transaction) → inspect committed state → either (a) no committed stage: copy rows, persist frozen metadata/evidence, stream stored rows back through a fresh readback inside the transaction, recompute the logical digest, write the matching attestation and `STAGED` state, commit atomically — nothing published, nothing exposed to the reader — or (b) existing verified `STAGED` stage with the same logical artifact: return it unchanged (no new rows, no new attestation), or (c) existing stage with a different content identity: reject preserving the stage, or (d) proven stored mismatch/orphan rows: persist `QUARANTINED` and commit, or (e) existing `QUARANTINED`: reject. `reconcile(...)`: verify the artifact, acquire the ID boundary, and return the verified `STAGED` stage on evidence match, a retryable absence when nothing is committed, terminal `QUARANTINED` on proven mismatch/orphan, or a safe unavailable failure when the artifact or database is unreadable — never quarantining on a transient read failure.

**Consumes:** `CanonicalM1` and `CoverageAssessment` from Task 1; the V002 migration and readiness extension from Task 2; the D1 `EntitlementGate.require(AccessScope(STORE, …), Instant.now())` and `AccessScope`.
**Produces:** `DatasetStager` port consumed by the caller (fixture harness) and `StagedDataset`/`StagingResult`.

**Coverage:** REQ-MDS-001–006, REQ-MDS-016–REQ-MDS-027; AC-MDS-005, AC-MDS-007, AC-MDS-009–AC-MDS-015.

- [ ] **Step 1: Write the failing tests** — `TimescaleM1StagerTest` against the real pinned TimescaleDB container:
  - `copyPreservesDigestIncludingNulls` — stage a valid synthetic artifact (exact decimals, nulls, checked counts); rows read back match the digest and coverage; exact values/types/source metadata preserved; metadata/attestation commit in one transaction with state `STAGED`; no current pointer exists; reader cannot select staging/base data.
  - `interruptedCopyCanRetrySameId` — inject a COPY/transaction failure before commit; assert no visible rows/metadata/attestation and no `STAGED` generation; retry the same ID/artifact → succeeds.
  - `wrongDigestQuarantinesStage` — tamper the committed stage (or simulate a digest mismatch); reconcile → terminal `QUARANTINED`; same-ID staging is rejected.
  - `readerCannotReadStagingOrBaseTables` — the operational reader cannot select staged rows, metadata, generation records, or attestations.
  - `reconcileReturnsVerifiedStageUnchanged` — stage twice with the same ID/artifact; the second call returns the existing verified `STAGED` stage unchanged (no duplicate rows, no new attestation).
  - `differentContentIdentityRejected` — same ID with a different valid artifact → rejection preserving the stage, rows, metadata, and attestation.
  - `quarantinedIdRejectsRetries` — an existing `QUARANTINED` ID → rejection.
  - `concurrentSameIdAttemptsConvergeOnOneStage` — two simultaneous same-ID attempts with the same artifact converge on one complete stage with no duplicate rows; a contradictory attempt cannot mix rows, metadata, or attestations (REQ-MDS-022).
- [ ] **Step 2: Run the focused check — expect red** — `./mvnw -B -pl trading-app -am -Dtest=TimescaleM1StagerTest -Dsurefire.failIfNoSpecifiedTests=false test`.
- [ ] **Step 3: Implement** — `StagedDataset`, `StagingResult`, `DatasetStager` in trading-core (JDK-only); `TimescaleM1Stager` in trading-app. Copy rows directly into the final `candle_1m` hypertable using `TIMESTAMPTZ` minute starts, unrestricted `NUMERIC`, checked `BIGINT`; persist frozen metadata/evidence and the matching attestation in the same transaction; stream stored rows back inside the transaction before committing; on uncertain acknowledgement, query authoritative committed state before deciding. Never publish, never write `dataset_current`, never expose staged data. Use the spec's safe category names (`M1_INPUT_INVALID`, `M1_KEY_CONFLICT`, `M1_COVERAGE_UNRESOLVED`, `M1_ARTIFACT_INVALID`, `M1_MISMATCH`, `M1_QUARANTINED`, `M1_UNAVAILABLE`) plus the existing `DATA_ACCESS_DENIED`, `DB_*`; keep category names separate from row data.
- [ ] **Step 4: Run the focused check — expect green** — `./mvnw -B -pl trading-app -am -Dtest=TimescaleM1StagerTest -Dsurefire.failIfNoSpecifiedTests=false test`. Require real-container checks to execute without skips.

---

### Task 4: Final verification and single commit

- [ ] **Step 1: Format and verify** — `./mvnw spotless:apply` then `./mvnw -B verify`. Require green: formatting, compilation with Error Prone, tests, architecture checks, and the JaCoCo gate. Full verification needs a running Docker daemon for the pinned TimescaleDB tests; the reactor also re-runs the offline P0/P1 fixtures (SyntheticReplayTest, P4FixtureReplayTest, P5CombinedReplayTest), which is the REQ-MDS-028 offline-compatibility regression.
- [ ] **Step 2: One commit** — `git add <all D2 files>` and commit with `Stage canonical M1 with checked COPY and recovery`. Do not commit per-task; the plan carries exactly one commit.
