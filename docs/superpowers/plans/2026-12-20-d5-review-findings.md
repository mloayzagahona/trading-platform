# D5 seven-finding repair implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close C1, C2, C3, C4, C5, C6, and C9 from the [consolidated D5 review](../../../prreview/active/d5-consolidated-review.md) without changing offline BACKTEST behavior.

**Architecture:** Keep `SnapshotRepository` and `SnapshotHandle` unchanged. Guard the current CSV pin at its profile boundary; coordinate local reconciler instances at their shared pointer root and profile. Extract cohesive verification, materialization, comparison, and trace roles from oversized classes after behavior tests are green.

**Tech Stack:** Java 25, Maven Wrapper, JUnit 6, Testcontainers/TimescaleDB, Jackson 3, TA4J, Google Java Format.

**Spec:** [Approved seven-finding design](../specs/2026-12-20-d5-review-findings-design.md), [D5 requirements](../specs/2026-12-20-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md), and [D5 plan](2026-12-20-timescaledb-market-data-d5-pinned-replay.md).

## Global constraints

- Preserve the pre-existing edit to the December 20 D5 plan; do not conflate its review log with this repair.
- Preserve DB authority, per-operation REPLAY and STORE, immutable pins, protected-read order, sanitized errors, and the default offline P0/P1 replay.
- Keep core JDK-only, TA4J in analysis, Spring/JDBC in app, and no new public CLI or vendor connectivity.
- Target the seven findings only. C7, C8, C10, disputed review claims, and historical commit cleanup remain outside this change.
- Use synthetic fixtures, test-first red/green cycles for behavior, and preserve public interfaces across class splits.

## Review focus

1. Both A and B grants succeed but A's pointer targets B: `openCurrent(A)` rejects before returning a B handle.
2. Unexpected profile or dataset callback failure contains protected text: direct repository caller sees a safe category with no cause.
3. Two reconciler objects share a pointer and a delayed stale writer: B's completed binding cannot be replaced by A.
4. Real JDBC traversal fails after a prefix: no accepted run result and resources close.
5. Valid generation has only a forged pointer digest: current open fails, while explicit open still succeeds.

---

## File map

- `trading-market-data/.../dataset/CanonicalCsvSnapshotRepository.java` keeps current/explicit open, authorization order, and handle ownership; `CsvGenerationVerifier.java` owns manifest and canonical artifact verification. `CsvRepositoryAuthorization.java` can own callback translation, and the pointer codec can own pointer reads.
- `trading-market-data/.../dataset/DerivativeCsvPointer.java` owns atomic replacement and the local root/profile coordination; `CsvSnapshotPointerCodec.java` owns pointer JSON.
- `trading-market-data/.../dataset/CsvSnapshotMaterializer.java` keeps aggregate assembly; `CsvM1Materializer.java` owns M1 materialization and eligibility.
- `trading-app/.../marketdata/CsvPointerReconciler.java` keeps authorized DB evidence, STORE, and pointer publication; `CsvTargetBindingVerifier.java` owns CSV-vs-DB semantic binding checks.
- `trading-app/.../marketdata/ResearchReplayRunner.java` keeps store selection and handle lifecycle; `ResearchTraceAssembly.java` owns run identity and finalized empty summaries; `ResearchReplayObservation.java` owns inspection callbacks and collected analysis events/values.
- `trading-app/.../marketdata/ResearchReplayParity.java` keeps parity entry points; `ResearchEventComparison.java` owns detailed ordered trace comparison.
- `trading-backtesting/.../ReplayRollState.java` keeps root binding and roll transitions; `ReplayPriceSelection.java` owns indexed bucket and bar lookup for seeds and strict inputs.
- Corresponding test classes are `CanonicalCsvSnapshotRepositoryTest`, `DerivativeCsvPointerTest`, `CsvPointerReconcilerTest`, `DatabaseProfileStartupTest`, `ResearchReplayRunnerTest`, `ResearchReplayParityTest`, and `PinnedSnapshotReplayTest`. `D4DatabaseFixture` supplies real DB reads.
- `docs/superpowers/specs/2026-12-19-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md`, `docs/superpowers/plans/2026-12-19-timescaledb-market-data-d5-pinned-replay.md`, and `architecture/adr/0001-java-build-and-module-boundaries.md` are the documentation targets.

## Task 1: CSV boundary failures, C1 and C3

**Files:** Modify `trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CanonicalCsvSnapshotRepository.java`; test `trading-market-data/src/test/java/com/melg/trading/marketdata/dataset/CanonicalCsvSnapshotRepositoryTest.java`.

**Interfaces:** Preserve `SnapshotHandle openCurrent(String profileId)` and `SnapshotHandle open(DatasetId id)`; preserve `Inputs` and `VerifiedGeneration` contracts.

- [ ] Add `crossProfilePointerRejectsEvenWithBothGrants`: write a valid generation for B, put its pointer under A, permit A and B profile/dataset grants; expect safe failure from `openCurrent(A)` and success from `open(B's ID)`.
- [ ] Add independent profile and dataset callback-fault tests that throw an exception containing a protected sentinel; assert `DATA_ACCESS_DENIED`, no message/cause sentinel, and no protected file read after denial.
- [ ] Run `./mvnw -B -pl trading-market-data -am -Dtest=CanonicalCsvSnapshotRepositoryTest -Dsurefire.failIfNoSpecifiedTests=false test`. Confirm the new assertions fail for the two original defects, not fixture setup.
- [ ] Compare verified generation profile with the requested profile in `openCurrent`; translate unexpected callback failures to safe `SnapshotException` without retaining the cause. Leave `open(id)` independent of profile pointers.
- [ ] Repeat the focused test; require all original and new cases green.

## Task 2: One local pointer writer per root/profile, C2

**Files:** Modify `trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/DerivativeCsvPointer.java` and `trading-app/src/main/java/com/melg/trading/app/marketdata/CsvPointerReconciler.java`; test `trading-app/src/test/java/com/melg/trading/app/marketdata/CsvPointerReconcilerTest.java`.

**Interfaces:** Keep `Outcome reconcile(String profileId, DatasetId committedDbId, String expectedEvidence, DatasetId csvTargetId)` and `boolean replace(String profileId, DatasetId csvTargetId, String manifestDigest)`. Introduce `public <T> T withProfileLock(String profileId, Supplier<T> action)` on the pointer adapter to cover the entire check-and-replace critical section across instances with the same normalized root/profile.

- [ ] Add `overlappingReconcilersDoNotPublishOlderBinding`: pause A in its `STORE` callback after its DB-current check, publish DB B, and start reconciliation B on a second reconciler and pointer for the same root/profile. Release A after confirming B attempted the operation; assert the final pointer matches B and stale A cannot overwrite it. Use bounded latch waits, no sleeps.
- [ ] Run the focused reconciler test and confirm the original implementation allows the stale final pointer.
- [ ] Move lock ownership to the normalized pointer root/profile coordination; keep DB evidence read, target verification, STORE, and replace under one lock. Avoid a host-only convention or a lock keyed on reconciler identity.
- [ ] Run `./mvnw -B -pl trading-app -am -Dtest=CsvPointerReconcilerTest,DerivativeCsvPointerTest -Dsurefire.failIfNoSpecifiedTests=false test` and require the concurrent case and atomic replacement tests green.

## Task 3: Planned acceptance probes, C5

**Files:** Modify `trading-app/src/test/java/com/melg/trading/app/DatabaseProfileStartupTest.java` and `trading-app/src/test/java/com/melg/trading/app/marketdata/ResearchReplayRunnerTest.java`; use the real DB fixture and a test-only provider probe.

**Interfaces:** Preserve production APIs; test `SnapshotAccess` authorization clock and `TimescaleSnapshotRepository` streaming close contract.

- [ ] Register a test provider with a call counter in the offline P0/P1 startup test; assert zero provider, zero DB creation, and zero DB connections for both profiles.
- [ ] Set the entitlement clock exactly to `EntitlementEvidence.expiresAt` while the replay range stays earlier. Use a licensed-origin gate with synthetic fixture data, not the synthetic gate that bypasses entitlement evidence; assert `DATA_ACCESS_DENIED` before generation metadata/rows.
- [ ] Back `TimescaleSnapshotHandle` with the published `D5SyntheticSnapshots` fixture and the counting `DataSource` proxy pattern in `TimescaleSnapshotRepositoryTest`. Fail the second `snapshot_bars` `ResultSet.next()` with `SQLException`; assert a failed replay, closed result set, statement, connection, and pin, and no accepted partial result.
- [ ] Run `./mvnw -B -pl trading-app -am -Dtest=DatabaseProfileStartupTest,ResearchReplayRunnerTest -Dsurefire.failIfNoSpecifiedTests=false test`; confirm the new probes execute, not skip.

## Task 4: Independent parity and pointer mutations, C6

**Files:** Modify `trading-app/src/test/java/com/melg/trading/app/marketdata/ResearchReplayParityTest.java` and `trading-market-data/src/test/java/com/melg/trading/marketdata/dataset/CanonicalCsvSnapshotRepositoryTest.java`.

**Interfaces:** Keep `ResearchReplayParity.requireMatch(ResearchReplayResult, ResearchReplayResult)`; use the existing fixture writer and pointer codec.

- [ ] Mutate each frozen `RunIdentity` setting independently while keeping event and value traces equal; assert `MD_PARITY_MISMATCH` for range, warmup, rules, semantic rights, calendar, policy, source, and numeric policy. Keep equivalent decimal scales accepted.
- [ ] Write a valid CSV generation and replace only its current pointer digest with a different digest; assert current open reports `MD_SNAPSHOT_CORRUPT`, while explicit open of the ID still works.
- [ ] Run the two focused test classes via the Maven wrapper and require the new cases green without changing production parity semantics.

## Task 5: Responsibility-sized D5 classes, C4

**Files:** Extract the seven helpers named in the file map from the seven corresponding production classes; update only imports and package-local callers required by extraction. Verify with the test classes named in the file map.

**Interfaces:** Keep all public `SnapshotRepository`, replay runner, parity, and reconciler entry points. Extract package-private helpers with the original typed inputs/outputs; no public compatibility shims.

- [ ] Record baseline focused test output and seven class line counts. Extract `CsvGenerationVerifier`, `CsvM1Materializer`, and `CsvSnapshotPointerCodec`; if the repository still exceeds the rough guideline, move callback translation to `CsvRepositoryAuthorization` and pointer reads to the codec. Rerun CSV and pointer tests.
- [ ] Extract `ResearchEventComparison`, `ResearchTraceAssembly`, `ResearchReplayObservation`, and `CsvTargetBindingVerifier`; rerun parity, runner, and reconciler tests.
- [ ] Extract `ReplayPriceSelection` from `ReplayRollState`; rerun `PinnedSnapshotReplayTest`.
- [ ] Review each split for one reason to change, minimal additional indirection, unchanged behavior, and roughly 150 lines per class. A cohesive borderline class may stay slightly above the guideline; document why rather than insert pass-through wrappers.

## Task 6: Supersession and ADR, C9

**Files:** Modify the December 19 D5 spec and plan and `architecture/adr/0001-java-build-and-module-boundaries.md`.

- [ ] Add prominent superseded banners linking each December 19 document to the correct December 20 document, preserving their historical content and statuses as history.
- [ ] Update ADR 0001 to state that TA4J is production-scoped in `trading-analysis` for the D5 analysis adapter; preserve the original foundation compatibility context.
- [ ] Check Markdown links and `trading-analysis/pom.xml` scope, without touching the existing December 20 plan edit.

## Final verification

- [ ] Run `./mvnw spotless:apply` and inspect formatting only on touched Java files.
- [ ] Run `./mvnw -B verify` with Java 25; inspect D5 Surefire results and JaCoCo, including real-container tests.
- [ ] Run the README's network-disabled synthetic smoke plus the offline provider probe: `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am '-Dtest=SyntheticReplayTest,DatabaseProfileStartupTest#offlineReplayDoesNotCreateOrConnectToDatabase' -Dsurefire.failIfNoSpecifiedTests=false test`. Require unchanged output and zero probes.
- [ ] Inspect the final diff and confirm that none of the seven findings remains, no unrelated review claims were implemented, and the pre-existing plan edit remains intact.
