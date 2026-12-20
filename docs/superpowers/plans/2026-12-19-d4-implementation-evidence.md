# D4 implementation evidence (2026-12-19)

Plan: [D4 snapshot publication](2026-12-19-timescaledb-market-data-d4-snapshot-publication.md)
Specification: [SPEC-MDP-001](../specs/2026-12-19-timescaledb-market-data-d4-snapshot-publication-UML-EARS-Specification.md)

## Per-task verification

| Task | Command | Result |
|---|---|---|
| 1 | `./mvnw -B -pl trading-app -am -Dtest=DatabaseReadinessTest,TimescaleM1StagerTest,TimescaleM1StagerIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test` | BUILD SUCCESS; 33 tests passed |
| 2 | `./mvnw -B -pl trading-market-data -am -Dtest=CalendarBucketMapperTest,ReferenceCandleReducerTest -Dsurefire.failIfNoSpecifiedTests=false test` | BUILD SUCCESS; 20 tests passed |
| 3 | `./mvnw -B -pl trading-app -am -Dtest=TimescaleAggregatePreparationTest -Dsurefire.failIfNoSpecifiedTests=false test` | BUILD SUCCESS; 21 tests passed |
| 4 | `./mvnw -B -pl trading-market-data,trading-app -am -Dtest=CausalRollSelectorTest,RollEligibilityProjectorTest,TimescaleRollPreparationTest -Dsurefire.failIfNoSpecifiedTests=false test` | BUILD SUCCESS; 23 tests passed |
| 5 | `./mvnw -B -pl trading-market-data,trading-app -am -Dtest=D4LineageVerifierTest,TimescaleSnapshotPublicationTest -Dsurefire.failIfNoSpecifiedTests=false test` | BUILD SUCCESS; 27 tests passed |
| 6 | `./mvnw -B -pl trading-app -am -Dtest=TimescaleSnapshotRepositoryTest,TimescaleSnapshotPublicationTest,DatabaseReadinessTest,DatabaseProfileStartupTest,SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test` | BUILD SUCCESS; 74 tests passed |

## Final verification

- `./mvnw -B verify`: BUILD SUCCESS. Reactor tests: core 47, market-data 241, analysis 31, strategies 30, backtesting 54, app 238; aggregate JaCoCo coverage gate passed. Real pinned TimescaleDB Testcontainers tests executed; no D4 test skipped.
- `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test`: BUILD SUCCESS; both fresh-JVM synthetic replays completed with zero orders and no database/vendor access.

## Acceptance trace

- AC-MDP-001–003, AC-MDP-014: Tasks 2–3 mapper/reducer/SQL parity, empty buckets, zero-row generation, overflow, preparation STORE gate.
- AC-MDP-004–005, AC-MDP-015: Tasks 4–6 causal roll selection, unavailable decisions, roll-aware eligibility projection without mutating aggregates, metadata/bar exposure.
- AC-MDP-006–008: Tasks 5–6 lineage verification, atomic publication, recovery/idempotency, incompatible evidence rejection.
- AC-MDP-009–011: Task 6 pinned handles, published-only read repository, all eight frames, metadata/roll/eligibility exposure, range and cursor failures.
- AC-MDP-012–013: Tasks 1, 6 narrowed grants/readiness/security checks, safe diagnostics, offline behavior.

Not claimed by D4: D5 CSV/TA4J parity and strict-signal suppression, D6 revocation/purge/cold benchmark, H4 chart parity, licensed real-data rights/GC cutoff approvals. D6 migration reservation moved to `V007__revocable_access.sql`.

## D4 closeout

- **Accepted/closed:** D4 is accepted on `feat/d4-snapshot-publication` in `0eca160` with README/platform documentation in `908ad5b`. The branch fast-forwards `main`.
- **Review follow-up closed:** all confirmed critical/high findings were addressed before closeout, including C1/C4 read-path connection cleanup and close/find synchronization; C2 causal roll history semantics; C3 by-design withholding pinned by tests; C5 active/inactive/unavailable roll eligibility reader assertions; C6 strict metadata decoding; A1 role-scoped Spring D4 composition via `SnapshotProfileConfiguration` and fail-closed `SnapshotComposition`; F7 indexed membership lookup; E1 SQL calendar-digest recomputation; V1–V3 and V5 test gaps; and SRP splits for the oversized D4 production classes and `DatabaseReadiness`.
- **Final gate:** `./mvnw -B verify` — `BUILD SUCCESS` (core 47, market-data 241, analysis 31, strategies 30, backtesting 54, app 238); real TimescaleDB Testcontainers tests executed; aggregate JaCoCo gate passed.
- **Offline gate:** `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test` — `BUILD SUCCESS`.
- **Open D4 blockers:** none.
