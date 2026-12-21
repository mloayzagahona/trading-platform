# D6 governance and cold acceptance Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make D1–D5 data access revocable, make purge and real-data readiness fail closed, and measure the full cold path without changing the existing offline or DB-authoritative behavior.

**Architecture:** Keep revocation as a small JDK-only domain contract consulted by the existing open, read, and replay boundaries. Persist revocation and enforce it in controlled PostgreSQL functions so direct DB consumers cannot bypass it. Represent purge results and readiness as immutable governance values, and time a supplied cold execution seam from immediately before discovery through confirmed publication. Compose D5 store suppliers, authorization callbacks, and replay through one explicit host class rather than test-only wiring.

**Tech Stack:** Java 25, Maven Wrapper, Spring Boot composition, PostgreSQL 17 / TimescaleDB 2.23.1, Flyway, JDBC, JUnit, Testcontainers, Spotless, Error Prone, ArchUnit, JaCoCo.

**Spec:** [SPEC-MDG-001 v0.1 candidate](../specs/2026-12-20-timescaledb-market-data-d6-governance-acceptance-UML-EARS-Specification.md). This plan expands the [finalized D6 task-level plan](2026-12-18-timescaledb-d6-governance-acceptance.md) and implements its D6.1–D6.3 decisions. Do not change the spec or tracker until the plan is accepted.

## Global Constraints

- Local `BACKTEST` only; synthetic fixtures and a local stub only. No licensed data, real provider calls, broker/live behavior, new public CLI, new configuration namespace, or OpenSpec change.
- Follow [coding guidelines](../../code-guidelines.md). Think before editing, prefer the simplest design that satisfies the spec, and keep every change surgical. No speculative abstractions or adjacent refactors.
- Work test-first: write one failing behavior test, run it red, implement the minimum, then run it green and preserve the existing suites. No production body is written before its red test except the minimum declarations required to compile the first red.
- Use imports and simple class names in all Java declarations, signatures, bodies, and tests. Never write a fully qualified class name in a method body; add an import instead.
- `trading-core` stays JDK-only. Spring, JDBC, and filesystem wiring stay in `trading-app`; market-data governance stays in `trading-market-data`; replay stays in `trading-backtesting`. Do not change `SnapshotRepository`, `SnapshotHandle`, D4 publication authority, or D5 replay ordering/eligibility.
- Use UTC instants for decisions and storage; operator display uses `America/New_York` with the effective offset. A 600-second cold run is strictly under 600 seconds only. Authorize the exact D1 scope before any protected side effect. Diagnostics may identify a safe category but never credentials, filesystem paths, raw URLs, protected values, or raw causes.
- Keep classes near 150 lines and split along responsibility seams rather than growing a reviewer-hostile class.
- **One implementation commit total.** Do not commit after individual tasks. Commit once, only after the focused checks, `./mvnw spotless:apply`, `./mvnw -B verify`, and the network-disabled offline smoke test are green. Do not stage unrelated working-tree files.

## Review Focus

1. A suspension with a future `effectiveAt` must not deny before that instant, and a surface must not stay readable after it (`effectiveInstantControlsDenial`, Task 1).
2. A replay that is already buffered when suspension occurs must stop before its next roll, reset, snapshot, or strict callback, not after the batch (`suspensionStopsBufferedReplayAndNewReads`, Task 1).
3. If affected database sessions cannot be isolated, the shared reader role is disabled; unaffected access returns only after the affected path is blocked (`sharedRoleIsDisabledWhenAffectedReadersCannotBeIsolated`, Task 2).
4. A shared purge artifact with remaining authorized references or an unpurged recovery copy must not be reported complete, and no protected value may appear in evidence (`sharedArtifactsAreEvaluatedForRemainingAuthorizedReferences` and `recoverableWalOrBackupBlocksRealData`, Task 3).
5. The 600-second boundary and truthfulness label must be exact: 540 seconds can pass, 600 seconds cannot, and a synthetic pass is never licensed acceptance (`exactly600SecondsFailsAndReportsCheckpoint` and `syntheticResultCannotSatisfyLicensedGate`, Task 4).

---

## Task 1: Enforce revocation across reads, replays, and the explicit host composition

**Files:**
- Create `trading-core/src/main/java/com/melg/trading/core/marketdata/RevocationScope.java`
- Create `trading-core/src/main/java/com/melg/trading/core/marketdata/RevocationGate.java`
- Create `trading-core/src/main/java/com/melg/trading/core/marketdata/RevocationCoordinator.java`
- Modify `trading-core/src/main/java/com/melg/trading/core/marketdata/DataAccessDeniedException.java`
- Modify `trading-market-data/src/main/java/com/melg/trading/marketdata/governance/EntitlementGate.java`
- Modify `trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CanonicalCsvSnapshotRepository.java`, `CsvSnapshotMaterializer.java`, `CsvSnapshotHandle.java`
- Modify `trading-app/src/main/java/com/melg/trading/app/marketdata/TimescaleSnapshotRepository.java`, `TimescaleSnapshotHandle.java`, `SnapshotBarSpliterator.java`
- Create `trading-app/src/main/java/com/melg/trading/app/marketdata/ResearchHostComposition.java`
- Modify `trading-backtesting/src/main/java/com/melg/trading/backtesting/PinnedSnapshotReplay.java`
- Create `trading-core/src/test/java/com/melg/trading/core/marketdata/RevocationCoordinatorTest.java`
- Modify `trading-market-data/src/test/java/com/melg/trading/marketdata/governance/EntitlementGateTest.java`
- Create `trading-app/src/test/java/com/melg/trading/app/marketdata/RevocationAccessTest.java`

**Interfaces:**
- Produces `RevocationScope(DatasetId datasetId)` with a non-null dataset and an explicit `effectiveAt` passed to the coordinator, not stored in the scope.
- Produces `RevocationGate` with `void requireActive(DatasetId datasetId)` and a no-op `NONE` implementation.
- Produces `RevocationCoordinator(Clock clock)` and `RevocationCoordinator(Clock clock, Access access)` implementing `RevocationGate`. Nested `Access` is `void suspend(RevocationScope scope, Instant effectiveAt)`. `suspend(RevocationScope scope, Instant effectiveAt)` records the earliest effective instant locally before invoking `access.suspend`; `requireActive(DatasetId datasetId)` throws the existing access-denied exception with a new `REVOKED` reason while effective.
- Produces `EntitlementGate(InputOriginVerifier origins, EntitlementLookup evidence, RevocationGate revocations)`; the two-argument constructor delegates with `RevocationGate.NONE`. When an `AccessScope` names a dataset, revocation is checked after structural validation and before origin or evidence lookup.
- Produces `CanonicalCsvSnapshotRepository(Path root, Consumer<String> authorizeProfile, Function<DatasetId, Inputs> authorizeDataset, RevocationGate revocations)` and `TimescaleSnapshotRepository(DataSource source, SnapshotAccess access, RevocationGate revocations)`. Their existing constructors delegate with `RevocationGate.NONE`. Open and `openCurrent` check revocation after D1 authorization and before generation metadata or row reads; opened handles check it before every range read and before each streamed element. A suspended read throws a `SnapshotException` with category `DATA_ACCESS_DENIED`.
- Produces `PinnedSnapshotReplay(RevocationGate revocations)`; the no-argument constructor delegates with `RevocationGate.NONE`. Replay checks before bootstrap delivery and before every `onRoll`, `onReset`, `onSnapshot`, and `onStrict` callback, and stops without changing the external sink contract.
- Produces `ResearchHostComposition(Path csvRoot, SnapshotAccess access, Function<DatasetId, CanonicalCsvSnapshotRepository.Inputs> csvInputs, Supplier<SnapshotRepository> databaseStore, BiFunction<ResearchReplayRunner.Store, DatasetId, PlannedRange> trustedCoverage, RevocationGate revocations)` with `ResearchReplayRunner runner()`. It builds the CSV repository from `access::requireProfile` and the dataset callback that first requires `REPLAY`, binds the explicit DB supplier as the `TIMESCALEDB` store, and injects the same revocation gate into the CSV repository and replay. The single-writer-per-profile assumption remains a host contract, not a new lock.

**Steps:**

- [ ] **Write failing coordinator and gate tests.** In `RevocationCoordinatorTest`, use a controllable clock and assert effective-instant, repeated-suspend, callback, and sanitized behavior:

  ```java
  // effectiveInstantControlsDenial: suspended at NOW, effective at NOW.plusSeconds(60)
  assertDoesNotThrow(() -> coordinator.requireActive(DATASET_ID));
  clock.advance(Duration.ofSeconds(60));
  DataAccessDeniedException denied =
      assertThrows(DataAccessDeniedException.class, () -> coordinator.requireActive(DATASET_ID));
  assertTrue(denied.getMessage().contains("DATA_ACCESS_DENIED"));
  // later suspension does not weaken the earliest effective instant
  coordinator.suspend(new RevocationScope(DATASET_ID), NOW.plusSeconds(600));
  assertThrows(DataAccessDeniedException.class, () -> coordinator.requireActive(DATASET_ID));
  ```

  In `EntitlementGateTest`, construct a coordinator and gate with provenance and evidence lambdas that throw `AssertionError`; after suspending the dataset, `gate.require(REPLAY, datasetRequest(Operation.REPLAY), NOW)` must throw `DataAccessDeniedException` before either lambda runs. Keep the existing unrevoked synthetic success case green.

- [ ] **Write failing read and replay tests.** In `RevocationAccessTest`, build the real D5 synthetic DB/CSV fixture with the real `D4DatabaseFixture`, a coordinator, an `EntitlementGate` using it, and `ResearchHostComposition`. Use a counting CSV inputs callback and an inspector that records callbacks. In the test setup, `dbRepository` is a `TimescaleSnapshotRepository` constructed with the same access and coordinator, `dbRequest` targets the fixture's explicit DB dataset, and `suspendingInspector` suspends the fixture dataset from its first callback while counting delivered callbacks.

  ```java
  // suspensionStopsBufferedReplayAndNewReads
  SnapshotHandle pinned = dbRepository.open(fixture.dbId());
  assertFalse(pinned.find(ES_Z, MarketFrame.M1, START, END).toList().isEmpty());
  coordinator.suspend(new RevocationScope(fixture.dbId()), NOW);
  assertEquals("DATA_ACCESS_DENIED",
      assertThrows(SnapshotException.class,
          () -> pinned.find(ES_Z, MarketFrame.M1, START, END).toList()).category());
  assertEquals("DATA_ACCESS_DENIED",
      assertThrows(SnapshotException.class, () -> dbRepository.open(fixture.dbId())).category());
  // A replay that suspends in its first callback throws before the next callback
  assertEquals("DATA_ACCESS_DENIED",
      assertThrows(SnapshotException.class,
          () -> host.runner().run(dbRequest, suspendingInspector)).category());
  assertEquals(1, suspendingInspector.callbackCount());
  assertEquals(0, csvInputsCalls.get());
  ```

  Also assert the CSV repository handle rejects reads after suspension, and that an unrevoked explicit synthetic scope still opens and replays so the default `BACKTEST` path is preserved. Include credential, path, and row-value sentinels in a denied failure and assert none appear in the thrown diagnostic.

- [ ] **Run red.** Run each focused command:
  ```sh
  ./mvnw -B -pl trading-core -am -Dtest=RevocationCoordinatorTest -Dsurefire.failIfNoSpecifiedTests=false test
  ./mvnw -B -pl trading-market-data -am -Dtest=EntitlementGateTest -Dsurefire.failIfNoSpecifiedTests=false test
  ./mvnw -B -pl trading-app -am -Dtest=RevocationAccessTest -Dsurefire.failIfNoSpecifiedTests=false test
  ```
  Expect missing types or missing denial behavior, not fixture failures.

- [ ] **Implement the minimal revocation contract.** Add `REVOKED` to `DataAccessDeniedException.Reason`. `RevocationCoordinator` owns a thread-safe map of dataset ID to earliest effective instant and converts the existing denied exception at repository/handle/replay boundaries to `SnapshotException` category `DATA_ACCESS_DENIED`. `EntitlementGate` checks revocation only for scopes with a dataset ID; profile-only scopes continue to resolve their dataset in the repository before the check. `CanonicalCsvSnapshotRepository`, `CsvSnapshotMaterializer`, and `CsvSnapshotHandle` pass the gate through to reads without changing public snapshot interfaces. `TimescaleSnapshotRepository`, `TimescaleSnapshotHandle`, and `SnapshotBarSpliterator` check before connection acquisition, before each cursor advance, and before returning elements. `PinnedSnapshotReplay` checks before every external callback, so a suspension raised inside a callback prevents further delivery. `ResearchHostComposition` is the real host binding for the inherited D5 contract: explicit store suppliers, trusted coverage, `Inputs` callbacks, and the supplied revocation gate. Do not add a registry or job framework.

- [ ] **Run green.** Rerun the two focused checks, then `./mvnw -B -pl trading-app -am -Dtest=ResearchReplayRunnerTest,ResearchReplayParityTest -Dsurefire.failIfNoSpecifiedTests=false test`. Require `BUILD SUCCESS` and no skipped tests. Do not commit.

## Task 2: Enforce revocation for direct database consumers and readiness

**Files:**
- Create `trading-app/src/main/resources/db/marketdata/V007__revocable_access.sql`
- Create `trading-app/src/main/java/com/melg/trading/app/marketdata/DatabaseRevocationAccess.java`
- Modify `scripts/market-data/bootstrap.sql`
- Modify `README.md` (ready schema version prose only)
- Modify `trading-app/src/main/java/com/melg/trading/app/DatabaseReadinessMigrationVerifier.java`, `DatabaseReadiness.java`, `DatabaseReadinessSchemaChecks.java`, `DatabaseReadinessPrivilegeChecks.java`, `DatabaseReadinessConstraintChecks.java`
- Modify `trading-app/src/main/java/com/melg/trading/app/marketdata/TimescaleSnapshotRepository.java`, `TimescaleSnapshotHandle.java`, `SnapshotBarSpliterator.java` for the `MD006` SQL state mapping
- Modify `trading-app/src/test/java/com/melg/trading/app/marketdata/D4DatabaseFixture.java`
- Modify `trading-app/src/test/java/com/melg/trading/app/DatabaseReadinessTest.java`
- Extend `trading-app/src/test/java/com/melg/trading/app/marketdata/RevocationAccessTest.java`

**Interfaces:**
- Produces SQL table `market_data.access_revocation(dataset_id uuid primary key references market_data.dataset_generation, effective_at timestamptz not null, recorded_at timestamptz not null default now())` and controlled functions `access_revoked(uuid, timestamptz)`, `revoke_access(uuid, timestamptz)`, and `restore_reader_access(uuid)`.
- `revoke_access` records or tightens the effective instant with `LEAST`, verifies the generation exists, and, when effective, terminates active `market_data_reader` sessions through `pg_terminate_backend`. If termination cannot be performed or any reader remains, it executes `ALTER ROLE market_data_reader NOLOGIN` through dynamic SQL and returns `false`; a successful termination returns `true`. A future effective instant is stored without terminating sessions early.
- `restore_reader_access` re-enables `LOGIN` only when the requested dataset has an effective revocation; otherwise it returns `false` without changing the role.
- `V007` replaces `snapshot_assert_published(uuid)` with the same V006 validation plus an early check that raises SQLSTATE `MD006` (`access_suspended`) when the dataset is revoked. It replaces `current_snapshot_id(text)` so the resolved dataset is passed through that check. The existing `snapshot_metadata` and `snapshot_bars` functions inherit the denial through `snapshot_assert_published`.
- Produces `DatabaseRevocationAccess(DataSource writerSource)` implementing `RevocationCoordinator.Access`; `suspend(scope, effectiveAt)` executes `SELECT market_data.revoke_access(?::uuid, ?::timestamptz)`. It also exposes `restoreUnaffectedAccess(RevocationScope scope)` returning `boolean` from `SELECT market_data.restore_reader_access(?::uuid)`.
- Bootstrap and test role provisioning grant `market_data_migrator` `CREATEROLE`, `GRANT market_data_reader TO market_data_migrator WITH ADMIN OPTION`, and `GRANT pg_signal_backend TO market_data_migrator`, so migration-owned controlled functions can terminate sessions and switch the shared role. Operational reader/writer grants do not include `access_revocation` or the new functions except writer's execute grants on `revoke_access` and `restore_reader_access`.

**Steps:**

- [ ] **Write failing SQL contract and lifecycle tests.** In `RevocationAccessTest`, use a published fixture from `D5SyntheticSnapshots` and the writer-backed `DatabaseRevocationAccess`. Use test-local JDBC helpers `currentSnapshotId(connection, profile)`, `snapshotMetadata(connection, datasetId)`, `freshReader()`, and `sqlState(Supplier<SQLException>)` around `DATABASE.connectAs(D4DatabaseFixture.READER)`; each helper closes the connection it opens.

  ```java
  // suspensionTerminatesAffectedDatabaseSession
  Connection affected = DATABASE.connectAs(DATABASE_READER);
  assertNotNull(currentSnapshotId(affected, fixture.profile()));
  coordinator.suspend(new RevocationScope(fixture.dbId()), NOW);
  assertThrows(SQLException.class, () -> currentSnapshotId(affected, fixture.profile()));
  assertEquals("MD006", sqlState(() -> snapshotMetadata(freshReader(), fixture.dbId())));

  // sharedRoleIsDisabledWhenAffectedReadersCannotBeIsolated
  DATABASE.execute("REVOKE pg_signal_backend FROM market_data_migrator");
  try {
    coordinator.suspend(new RevocationScope(fixture.dbId()), NOW);
    assertEquals(0L, DATABASE.queryLong(
        "SELECT CASE WHEN rolcanlogin THEN 1 ELSE 0 END FROM pg_roles"
            + " WHERE rolname = 'market_data_reader'"));
    assertThrows(SQLException.class, () -> DATABASE.readerSource().getConnection());
    assertTrue(databaseRevocationAccess.restoreUnaffectedAccess(
        new RevocationScope(fixture.dbId())));
    assertEquals(1L, DATABASE.queryLong("SELECT 1", D4DatabaseFixture.READER));
    assertEquals("MD006", sqlState(() -> snapshotMetadata(freshReader(), fixture.dbId())));
  } finally {
    DATABASE.execute("GRANT pg_signal_backend TO market_data_migrator");
    DATABASE.execute("ALTER ROLE market_data_reader LOGIN");
  }
  ```

  Assert a direct base-table query as the reader remains denied (`42501`), and that a second fixture dataset reads normally after the reader role is restored. Every thrown database diagnostic must omit credential, path, and row-value sentinels.

- [ ] **Write failing migration and readiness tests.** In `DatabaseReadinessTest`, add cases that target `007` for checksum mismatch, missing revocation function, missing `access_revocation` relation, `PUBLIC` execute on `revoke_access`, reader execute on `revoke_access`, and reader access to `access_revocation`; each must make readiness fail with `DB_SCHEMA` or `DB_ROLE`, restoring before the next case. Keep the existing V003–V006 checks. In `DatabaseReadinessMigrationVerifier`, update the required versions and sanitized reasons to `001` through `007`.

- [ ] **Run red.** Run `./mvnw -B -pl trading-app -am -Dtest=RevocationAccessTest -Dsurefire.failIfNoSpecifiedTests=false test` and `./mvnw -B -pl trading-app -am -Dtest=DatabaseReadinessTest -Dsurefire.failIfNoSpecifiedTests=false test`. Expect missing V007 behavior or expected-red assertions, not container startup failures.

- [ ] **Implement V007 and the adapter.** Write migrator-owned, fixed-`search_path`, `SECURITY DEFINER` functions; revoke `PUBLIC` execute; grant only exact writer functions by signature. Use `to_regclass('market_data.dataset_generation')` and explicit `p_dataset IS NULL` checks before SQL use. Catch only the expected session-termination permission failure path and fall back to disabling the role; do not swallow unrelated SQL errors. Update `TimescaleSnapshotRepository`, `TimescaleSnapshotHandle`, and `SnapshotBarSpliterator` so SQLSTATE `MD006` maps to `SnapshotException` category `DATA_ACCESS_DENIED` and closes any open cursor. Extend all readiness checks for V007 without changing V006 semantics. Update `scripts/market-data/bootstrap.sql`, `D4DatabaseFixture`, and the readiness prose in `README.md` from V001–V006 to V001–V007.

- [ ] **Run green.** Rerun both focused commands, plus `./mvnw -B -pl trading-app -am -Dtest=TimescaleSnapshotRepositoryTest,TimescaleSnapshotPublicationTest,SnapshotProfileConfigurationTest -Dsurefire.failIfNoSpecifiedTests=false test`. Require `BUILD SUCCESS`, every new real-DB case executed, and no skipped revocation cases. Do not commit.

## Task 3: Purge copies and gate real-data readiness

**Files:**
- Create `trading-market-data/src/main/java/com/melg/trading/marketdata/governance/PurgeInventory.java`
- Create `trading-market-data/src/main/java/com/melg/trading/marketdata/governance/PurgeEvidence.java`
- Create `trading-market-data/src/main/java/com/melg/trading/marketdata/governance/RealDataReadiness.java`
- Create `trading-app/src/main/java/com/melg/trading/app/marketdata/DatasetPurgeCommand.java`
- Create `docs/market-data-retention.md`
- Create `trading-app/src/test/java/com/melg/trading/app/marketdata/DatasetPurgeCommandTest.java`
- Modify `trading-app/src/test/java/com/melg/trading/app/SnapshotProfileConfigurationTest.java` only if a new app bean would otherwise leak into offline or reader/writer composition; prefer leaving D6 objects explicitly constructed and unwired.

**Interfaces:**
- Produces `PurgeInventory(List<Location> locations)` with nested `Kind { DATABASE, AGGREGATE, ARCHIVE, CACHE, DERIVED, RECOVERY }` and immutable `Location(String locationId, Kind kind, boolean shared, Set<String> remainingAuthorizedReferences)`. `locationId` is an opaque safe identifier, never a filesystem path; `remainingAuthorizedReferences` is copied and rejected when non-empty on a non-shared location.
- Produces `PurgeEvidence(Instant recordedAt, List<LocationResult> locations)` with nested `Outcome { REMOVED, BINDING_EXCEPTION, FAILED }` and `LocationResult(String locationId, Kind kind, Outcome outcome, String failureCategory)`. `failureCategory` is null unless `FAILED` and is always a safe category. `complete()` is true only when every location is `REMOVED`; `recoverableCopyRemains()` is its negation.
- Produces `RealDataReadiness(DataAccessGate gate)` and `require(AccessScope scope, PurgeEvidence evidence, Instant now)`. It requires a non-null scope, evidence, and instant, invokes the D1 gate first for the exact scope and decision instant, and then requires complete purge evidence. Missing, expired, wrong-scope, or retention-unverified approval and incomplete purge evidence both fail with the existing sanitized access-denial exception.
- Produces `DatasetPurgeCommand(RevocationCoordinator revocations, InventorySource inventory, PurgeAction purgeAction, Clock clock)` with nested functional interfaces `InventorySource.inspect(RevocationScope scope) -> PurgeInventory` and `PurgeAction.purge(PurgeInventory.Location location) -> void`, and `PurgeEvidence terminate(RevocationScope scope, Instant effectiveAt)`. It records refusal first through `revocations.suspend`, then evaluates the inventory: a shared artifact with remaining authorized references becomes `BINDING_EXCEPTION` without calling the purge action; otherwise the action runs and records `REMOVED`, or catches failures as `FAILED` with only a safe category. Evidence uses the injected clock and contains no file contents, paths, URLs, credentials, or raw causes.

**Steps:**

- [ ] **Write failing purge and readiness tests.** In `DatasetPurgeCommandTest`, use a temporary directory with real files for the removals and a counting/recording `PurgeAction`; assert ordering, evidence, retry behavior, shared-artifact handling, recovery-path blocking, and sanitization. Build `copyA` as a real temp file before the call, let the purge action delete it, and construct `sharedCommand`, `recoveryCommand`, and `readiness` from the same coordinator and fixtures.

  ```java
  // terminationRemovesAffectedLogicalCopies
  PurgeEvidence evidence = command.terminate(new RevocationScope(DATASET_ID), NOW);
  assertEquals(true, coordinator.isSuspended(DATASET_ID));
  assertTrue(evidence.complete());
  assertTrue(evidence.locations().stream().allMatch(row -> row.outcome() == Outcome.REMOVED));
  assertEquals(NOW, evidence.recordedAt());
  assertFalse(Files.exists(copyA));

  // sharedArtifactsAreEvaluatedForRemainingAuthorizedReferences
  PurgeEvidence shared = sharedCommand.terminate(new RevocationScope(DATASET_ID), NOW);
  assertFalse(shared.complete());
  assertEquals(Outcome.BINDING_EXCEPTION, shared.locations().getFirst().outcome());
  assertEquals(0, purgeCalls.get());
  assertFalse(shared.toString().contains("authorized-reference-sentinel"));

  // recoverableWalOrBackupBlocksRealData
  PurgeEvidence recovery = recoveryCommand.terminate(new RevocationScope(DATASET_ID), NOW);
  assertFalse(recovery.complete());
  assertTrue(recovery.recoverableCopyRemains());
  assertThrows(DataAccessDeniedException.class,
      () -> readiness.require(realScope, recovery, NOW));
  assertFalse(recovery.toString().contains("row-value-sentinel"));

  // repeatedPurgeDoesNotReviveAccess
  command.terminate(new RevocationScope(DATASET_ID), NOW);
  PurgeEvidence repeated = command.terminate(new RevocationScope(DATASET_ID), NOW);
  assertTrue(coordinator.isSuspended(DATASET_ID));
  assertFalse(repeated.recoverableCopyRemains());
  ```

  Add `terminationSuspendsBeforePurge` by having the purge lambda assert `coordinator.isSuspended(DATASET_ID)` when invoked. Add `readinessDeniesBeforePurgeEvidence` with a `DataAccessGate` that throws `DataAccessDeniedException` and assert denial propagates. Add a positive readiness case with an authorized synthetic gate and complete evidence. Add expired, missing, wrong-scope, and `retentionControlsVerified=false` cases through the real `EntitlementGate`/`EntitlementEvidence` before a complete purge; all must deny. Add a sanitized failure case where the purge action throws a secret-bearing `RuntimeException` or `SnapshotException`; evidence contains only the safe `failureCategory`.

- [ ] **Run red.** Run `./mvnw -B -pl trading-app -am -Dtest=DatasetPurgeCommandTest -Dsurefire.failIfNoSpecifiedTests=false test`. Expect missing governance types or missing denial and evidence assertions.

- [ ] **Implement the governance values and command.** Keep inventory validation in the value records, call `revocations.suspend` before inventory inspection and purge, and never return the original exception object or its raw message. Do not add a purge persistence format beyond the returned immutable evidence; operator retention controls remain external evidence gates. In `docs/market-data-retention.md`, document the synthetic termination/purge/readiness drill, the tracked location kinds, binding-exception behavior, and the statements that physical WAL/backup/restore approval and a licensed benchmark remain outside this POC. State that the drill is run through repository tests, not a new public command.

- [ ] **Run green.** Rerun `DatasetPurgeCommandTest`, then `./mvnw -B -pl trading-app -am -Dtest=SnapshotProfileConfigurationTest,ResearchReplayRunnerTest -Dsurefire.failIfNoSpecifiedTests=false test` to confirm no D6 value expands into Spring offline or role-scoped wiring. Require `BUILD SUCCESS`. Do not commit.

## Task 4: Measure and discriminate the synthetic cold path

**Files:**
- Create `trading-app/src/main/java/com/melg/trading/app/marketdata/ColdBenchmarkResult.java`
- Create `trading-app/src/main/java/com/melg/trading/app/marketdata/ColdBenchmarkRunner.java`
- Create `trading-app/src/test/java/com/melg/trading/app/marketdata/ColdBenchmarkRunnerTest.java`
- Modify `docs/market-data-retention.md` with the synthetic cold benchmark drill and the explicit separation from a licensed run.

**Interfaces:**
- Produces `ColdBenchmarkResult` with nested `Kind { SYNTHETIC, LICENSED }`, `Status { PASSED, FAILED }`, `Failure { NONE, TIME_TARGET_MISSED, COVERAGE_INVALID, RATE_VIOLATION, PRIOR_CACHE_USED, COMMIT_UNCONFIRMED, PIPELINE_FAILED }`, and `Coverage(String product, MarketFrame frame, Instant startInclusive, Instant endExclusive, boolean strict)`. The result record carries `kind`, `status`, `elapsed`, `attempts`, `rateCompliant`, `priorCacheUsed`, `coverage`, `committedDatasetId`, `checkpointDisposition`, and `failure`. `licensedAccepted()` returns true only for `PASSED` + `LICENSED`.
- Produces `ColdBenchmarkRunner(Clock clock, LongSupplier nanoTime)` with a no-argument system-clock constructor. Nested `Execution.run(Instant deadline) -> ExecutionOutcome` supplies `attempts`, `rateCompliant`, `priorCacheUsed`, `coverage`, `committedDatasetId`, and `checkpointDisposition`. `Request(Kind kind, Execution execution)` and `run(Request request) -> ColdBenchmarkResult`.
- `run` starts elapsed measurement immediately before calling `execution.run(deadline)` with a deadline 600 seconds from the current clock instant, stops after the call returns or throws, and catches failures into `PIPELINE_FAILED` without exposing raw causes. Acceptance requires elapsed strictly under 600 seconds, all four products `NQ`, `ES`, `YM`, and `GC`, all eight `MarketFrame` values for each product, strict coverage for every entry, at least two calendar months from start-inclusive to end-exclusive, rate compliance, no prior cache, and a non-blank confirmed dataset ID. A blank confirmed ID fails with `COMMIT_UNCONFIRMED` and preserves any checkpoint disposition. A thrown execution returns `PIPELINE_FAILED` with its observed elapsed time; for a returned outcome, failure precedence is time target, rate violation, prior cache, coverage, then unconfirmed commit. A failed result still carries the observed timing, coverage, and disposition.
- No real network or licensed-provider path is added. The runner consumes an explicit execution seam; tests supply a local stub implementation.

**Steps:**

- [ ] **Write failing benchmark tests.** In `ColdBenchmarkRunnerTest`, use a manual monotonic source and clock so elapsed values are exact, without sleeps. Build complete coverage in a helper from the four products × `MarketFrame.values()` and a two-month interval. Define test helpers `completeOutcome`, `checkpointOutcome`, and `request` plus the manual time source's `advance`; all values use fixed UTC literals and the named four-product set.

  ```java
  // completeRunAt540SecondsPasses
  ColdBenchmarkResult pass = runner.run(
      new Request(Kind.SYNTHETIC, time -> {
        time.advance(Duration.ofSeconds(540));
        return completeOutcome("committed-dataset");
      }));
  assertEquals(Status.PASSED, pass.status());
  assertEquals(Duration.ofSeconds(540), pass.elapsed());
  assertEquals(Failure.NONE, pass.failure());
  assertEquals("committed-dataset", pass.committedDatasetId());
  assertEquals(32, pass.coverage().size());

  // exactly600SecondsFailsAndReportsCheckpoint
  ColdBenchmarkResult missed = runner.run(
      new Request(Kind.SYNTHETIC, time -> {
        time.advance(Duration.ofSeconds(600));
        return checkpointOutcome("plan-1-page-7");
      }));
  assertEquals(Status.FAILED, missed.status());
  assertEquals(Duration.ofSeconds(600), missed.elapsed());
  assertEquals(Failure.TIME_TARGET_MISSED, missed.failure());
  assertEquals("plan-1-page-7", missed.checkpointDisposition());

  // missingFrameOrRateViolationFailsBeforeAcceptance
  assertEquals(Failure.COVERAGE_INVALID,
      runner.run(request(outcome -> outcome.without("NQ", MarketFrame.W1))).failure());
  assertEquals(Failure.RATE_VIOLATION,
      runner.run(request(outcome -> outcome.withRateCompliant(false))).failure());

  // syntheticResultCannotSatisfyLicensedGate
  assertFalse(pass.licensedAccepted());
  ```

  Also cover `PRIOR_CACHE_USED`, `COMMIT_UNCONFIRMED`, a short coverage interval, a missing product, non-strict coverage, and an execution that throws; assert the thrown message/sentinel never appears in the result. The deadline passed to `Execution.run` must equal `start.plusSeconds(600)`, and measurement must cover the full execution call including its tail.

- [ ] **Add one local-stub pipeline test.** Drive the existing real `AcquisitionRunner` → `TimescaleAggregatePreparation` → `TimescaleRollPreparation` → `TimescaleSnapshotPublisher` path with the synthetic provider fixture from `D5SyntheticSnapshots` (or an extracted focused helper) and hand the resulting committed dataset ID to a `Request`; assert the stub execution is called once, the real generated dataset is committed in the `D4DatabaseFixture`, and its disposition is carried into the result. Do not replace the existing D3/D4 code path with a benchmark-only shortcut.

- [ ] **Run red.** Run `./mvnw -B -pl trading-app -am -Dtest=ColdBenchmarkRunnerTest -Dsurefire.failIfNoSpecifiedTests=false test`. Expect missing result/runner types or missing boundary assertions, not fixture or Docker errors.

- [ ] **Implement the benchmark runner.** Keep timing arithmetic in `Duration`/nanoseconds, use `OffsetDateTime.plusMonths(2)` for the two-calendar-month check without fixed day approximations, validate nonnegative attempts, and avoid collecting data through the runner. Treat missing, duplicate, extra, non-strict, or incomplete coverage as `COVERAGE_INVALID`. Catch `SnapshotException` and unexpected runtime failures into a failed result with no cause or raw message; preserve only `Failure` values. Update `docs/market-data-retention.md` to distinguish the synthetic local-stub drill from the unverified licensed benchmark, without adding a CLI command.

- [ ] **Run green.** Rerun `ColdBenchmarkRunnerTest`, then `./mvnw -B -pl trading-app -am -Dtest=ResearchReplayRunnerTest,TimescaleSnapshotPublicationTest,DatabaseProfileStartupTest -Dsurefire.failIfNoSpecifiedTests=false test`. Confirm the offline startup probe still records zero database and provider activity. Do not commit.

## Acceptance trace and single-commit delivery

| Task | Spec requirements | Acceptance scenarios |
|---|---|---|
| 1 | REQ-MDG-001–004, 009, 025–026, 028–030 | AC-MDG-001, AC-MDG-002, AC-MDG-008–010 |
| 2 | REQ-MDG-002, 005–008, 025–026, 030 | AC-MDG-001–003, AC-MDG-009–010 |
| 3 | REQ-MDG-010–018, 025–026 | AC-MDG-004–005, AC-MDG-009 |
| 4 | REQ-MDG-019–027, 029–030 | AC-MDG-006–010 |

- [ ] **Review the integrated diff before claiming completion.** Skim every REQ-MDG obligation against the tests above; check no fully qualified class names slipped into method bodies or signatures, no new interface changed D4/D5 contracts, and every new failure path returns a safe category. Verify the host composition keeps explicit stores, coverage, callbacks, and single-writer assumptions; the offline path constructs no D6 objects.
- [ ] **Format.** Run `./mvnw spotless:apply`. Inspect the formatter diff and ensure it touched only files owned by this plan.
- [ ] **Run the full gate.** Run `./mvnw -B verify` with Docker available. Require `BUILD SUCCESS`, real TimescaleDB cases executed (including V007 and revocation), no skipped D6 tests, and the aggregate JaCoCo coverage gate green. If anything fails, fix, rerun `spotless:apply`, and rerun `verify` before committing.
- [ ] **Run the network-disabled acceptance gate.** Run:
  ```sh
  unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am \
    '-Dtest=SyntheticReplayTest,DatabaseProfileStartupTest#offlineReplayDoesNotCreateOrConnectToDatabase' \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```
  Require the existing synthetic replay output and zero DB/provider probe activity for the offline path.
- [ ] **Commit once, after all gates are green.** Restrict staging to the D6 implementation paths (the files above plus `docs/market-data-retention.md`, `README.md`, and `scripts/market-data/bootstrap.sql` if changed); do not stage unrelated edits. Use a Conventional Commit:
  ```sh
  git add <D6 implementation paths by exact path>
  git commit -m "feat(market-data): enforce revocation and prove cold acceptance"
  ```
  Do not create task commits, a separate docs commit for execution evidence, or a follow-up formatter commit.
