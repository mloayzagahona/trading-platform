# D3 review fixes — implementation plan

> **For agentic workers:** Use `superpowers:subagent-driven-development` or `superpowers:executing-plans` task-by-task after review. Steps use checkbox (`- [ ]`) syntax.

**Status:** Implemented and verified in `288b80e` (`fix: address D3 review findings`); accepted exceptions and closeout evidence are recorded below.

**Baseline:** `main` (`3af5257`) → `feature/market` (`4e7514d`).

**Goal:** close every confirmed D3 finding without changing the feature's contract: acquire the four-product window, stage exactly, never publish.

**Tech Stack:** Java 25, Spring `HttpClient` in `trading-app`, JDK NIO, Testcontainers for the D2 stager test.

**Spec:** [D3 specification](../specs/2026-12-18-timescaledb-market-data-d3-resumable-collection-UML-EARS-Specification.md) (REQ-MDC-001..025), [D2 staging](../specs/2026-12-18-timescaledb-market-data-d2-m1-staging-UML-EARS-Specification.md).

## Global constraints

- No new dependencies; no Spring types in `trading-core`/`trading-market-data` (ADR 0001).
- Every fix lands with a regression test that fails on `4e7514d`. Test behavior (files, row counts, outcomes), not internals.
- No behavior change outside the listed findings; the refuted items stay out of scope.
- Each task ends green: focused test, then `./mvnw spotless:apply` and `./mvnw -B verify`.
- Keep the D2 port stable unless a task says otherwise; D2's committed tests must stay green.

## Sequencing

| Order | Tasks | Rationale |
| --- | --- | --- |
| 1 | T1, T2 | Contained, single-file; unblocks safe provider traffic |
| 2 | T3, T4 | Same planning area; T3 needs the range math T4 leaves in place |
| 3 | T5 | Recovery/outcome semantics; touches `RangeFetchLoop` before T7 does |
| 4 | T6, T7, T8, T9 | Corrections, port cleanup, D2 integration, file safety |
| 5 | T10, T11 | Maintainability and low hygiene; mechanical but broad |

## 1. Critical and High

### T1 — Pacing: monotonic spacing recorded at transport start (H4)

**Files:** `trading-app/.../marketdata/PacedRequests.java`, `PacingHistory.java`, `MassiveHistoricalProvider.java`, `PacedRequestsTest.java`.

- [x] Enforce spacing against injected monotonic `nanoTime` (default `System.nanoTime`) in addition to wall history; seed the monotonic timeline only for the process lifetime.
- [x] Keep the lock-guarded reserve loop, preserve `attempt` after release, and add a `SEND_MARGIN` to wall and monotonic spacing so the ledger write between start recording and send cannot shrink the transport-start interval.
- [x] Keep the persisted history in wall millis for restart/cross-process behavior; a fresh process relies on the wall ledger plus cooldown for its first attempt.
- [x] Test: forward wall-clock jump cannot shrink elapsed monotonic spacing; the existing 8-attempt/4-per-minute invariants still pass.

**Done when:** `PacedRequestsTest` covers both mechanisms and the 8-attempt/4-per-minute invariants still hold.

### T2 — Authorize the previous scope before persisting refresh intent (H3)

**Files:** `trading-market-data/.../acquisition/RefreshCollection.java`, `AcquisitionRunnerRefreshTest.java`.

- [x] Move `gate.require(previous scope)` ahead of `AcquisitionFiles.writeRecord(intentPath(...), intent)`; keep all validation (safe components, receipt/artifact absence) before any write.
- [x] Test: a denied previous scope returns `AUTH_BLOCKED`, creates no revision directory or evidence, and a later retry with access restored stages normally.

**Done when:** the denied-path test asserts an empty `revisions/` directory and unchanged subsequent behavior.

### T3 — Freeze the refresh budget from the clipped ranges (H2)

**Files:** `RefreshCollection.java`, `ScheduleRules.java`, `AcquisitionRunnerRefreshTest.java`.

- [x] Compute the refresh attempt budget from the ranges actually fetched (overlap + uncovered tail for matching contracts, full window for non-matching), using the same 50,000-row page arithmetic as `ScheduleRules.budget`.
- [x] Remove the `next.attemptBudget()` copy in `refreshPlan`; keep the retry headroom constant in one place.
- [x] Test: a four-contract refresh whose next plan carries a budget of 5 but whose split ranges need 8 fetches still completes and stages for the new ID.

**Done when:** the refresh test no longer injects a fixed budget and fails if the budget is computed from the whole window.

### T4 — Per-product schedule identity and coverage (H1)

**Files:** `ScheduleRules.java`, `AcquisitionPlannerTest.java`, new mixed-session fixture.

- [x] Require version/hash consistency per product only; drop the all-products identity equality.
- [x] Compute the frozen window from all products' sessions as today, then validate each product has nonempty dated coverage in that window from its own schedule.
- [x] Keep `MD_SCHEDULE_UNKNOWN` for a product with no dated sessions or no coverage in the window.
- [x] Test: independent product schedule versions/hashes freeze; a product-specific skipped session (GC holiday) freezes; a product with no dated sessions is rejected with `MD_SCHEDULE_UNKNOWN`.

**Done when:** the mixed-session fixture freezes and the incomplete-product fixture fails for the right reason.

## 2. Medium

### T5 — Recovery and outcome semantics (M1, M8, M9, M10, M12)

**Files:** `RangeFetchLoop.java`, `RawPageArchive.java`, `AcquisitionRunner.java`, `RefreshCollection.java`, plus focused tests.

- [x] M1: map budget exhaustion to `DEADLINE` when a durable checkpoint exists (spec §8.4), and to `FAILED` only when no durable progress exists. Test both outcomes.
- [x] M9: before denying the budget, adopt an already-archived next page when its provenance exists, then continue; test a crash after the final permitted page.
- [x] M10: validate and merge page rows before persisting the advanced checkpoint; test that a conflicting page does not advance and is not replayed as a false conflict.
- [x] M8: give requery its own archive lineage (page identity includes the requery generation) so a new continuation token is accepted without overwriting the original; test identical rows + new token stage once.
- [x] M12: report `PENDING_REVIEW` only when revision evidence exists; an interrupted refresh with no revision resumes or returns `DEADLINE`. Keep the category empty rather than `MD_COVERAGE_UNRESOLVED` (or amend the spec's category list first if a named category is preferred).

**Done when:** each of the five regressions exists and the refresh state machine has no path to an unapprovable `PENDING_REVIEW`.

### T6 — Planning coverage and correction review (M5, M11)

**Files:** `AcquisitionPlanner.java`, `RefreshCollection.java`, `AcquisitionRunnerRefreshTest.java`, `AcquisitionPlannerTest.java`.

- [x] M5: before freezing, validate that each root's candidates collectively cover every eligible session in the window; reject with `MD_PLAN_INVALID`. Test a root whose contracts cover half the window.
- [x] M11: detect corrections by stable contract ID plus row comparison over the overlap, not by full `ContractCandidate` equality; a changed trade-date set becomes a reviewable correction. Test a trade-date gain with one changed bar → `PENDING_REVIEW`, no staging.

**Done when:** both gaps have tests that fail on `4e7514d`.

### T7 — Port and evidence cleanup (M6, M7, M13)

**Files:** `MassiveHistoricalProvider.java`, `RawPage.java`, `RangeFetchLoop.java`, `AcquisitionPlanner.java`, `AcquisitionRunner.java`.

- [x] M6: validate continuations against the exact endpoint kind and ticker, not the `/futures/v1/` prefix; test a same-origin foreign endpoint.
- [x] M7: plumb affirmative no-trade evidence into metadata as `NO_TRADE`, sourced from a caller-supplied evidence file under the acquisition root; strict coverage passes only with evidence. Test an open minute with evidence (passes) and without (blocked).
- [x] M13: move status classification into the adapter — `RawPage` carries a domain outcome (`OK`, `CURSOR_EXPIRED`) instead of an HTTP code; the engine stops comparing `200/400/404/410`. Update archive/provenance tests accordingly.

**Done when:** no numeric HTTP status comparison remains in `trading-market-data`, and the provider maps each status in one test.

### T8 — D2 integration and scope (M4, M3)

**Files:** `AcquisitionRunner.java`, `TimescaleM1Stager.java` (no port change planned), new `TimescaleM1StagerIntegrationTest`, `MinuteCoverage.java` history.

- [x] M4: bind the stager to the same metadata used to write each artifact — construct per plan in `AcquisitionRunner` (or pass metadata explicitly), never reuse one stager across plans. Add a real-DB test that stages a D3-written fixture and asserts `STAGED`, digest, coverage, and no current pointer.
- [x] M3: isolate the D2 `MinuteCoverage` edit into its own commit (pre-merge history rewrite) or annotate the D3 plan with a one-line ownership note; pick one and record it in the PR description.

**Done when:** the integration test fails against a stager bound to the previous plan's metadata and passes once binding is per artifact.

### T9 — Pacing history file safety (M2)

**Files:** `PacingHistory.java`, `PacedRequestsTest.java`.

- [x] Write `history.json` with `rw-------`, `NOFOLLOW_LINKS`, and a symlink-rejecting path check, matching `AcquisitionFiles.write`.
- [x] Test permission bits on POSIX and refusal to follow a pre-planted symlink.

**Done when:** the test asserts both the mode and the symlink rejection.

### T10 — Maintainability (M14, M15, M16)

**Files:** `RefreshCollection.java`, `RangeFetchLoop.java`, `MassiveHistoricalProvider.java`, `AcquisitionRunner.java`, `AcquisitionPlanner.java`, `ScheduleRules.java`, `HistoricalMarketDataProvider.java`.

- [x] M15 first: replace status strings with enums (`RangeStatus`, `RetryState`, `ApprovalStatus`) and migrate the checkpoint JSON with schema version 2; enum names are wire-compatible.
- [x] M14: recorded as explicit accepted exceptions with reason (planned alternative in T10): `RefreshCollection` (386), `RangeFetchLoop` (328), `MassiveHistoricalProvider` (316), `AcquisitionRunner` (270), `ScheduleRules` (223), `AcquisitionPlanner` (212). Each is a single cohesive state machine or adapter boundary; splitting them further would separate tightly coupled invariants that share the same transactional/checkpoint protocol, so the maintainability debt is tracked here rather than risking behavior drift in this review-fix change.
- [x] M16: split the provider port into `MarketDataMetadataProvider` (discovery/schedules) and `MarketDataPageProvider` (page fetch), consumed narrowly by `AcquisitionPlanner` and `RangeFetchLoop`/`RefreshCollection` while `MassiveHistoricalProvider` remains the single production adapter through the composite SPI.
- [x] No behavior change: the full `verify` run is the gate, not new tests, unless a split exposes an untested branch.

**Done when:** `./mvnw -B verify` is green with no functional diff and the six classes are split or explicitly recorded as accepted exceptions with a reason.

## 3. Low

### T11 — Hygiene batch (L1–L6)

**Files:** `AcquisitionRunner.java`, `RefreshCollection.java`, `MassiveHistoricalProvider.java`, `PacedRequests.java`, `AcquisitionCheckpointTest.java`.

- [x] L1: accepted documented exception — `RefreshCollection`/`RangeFetchLoop` are package-private single-use state machines, not injected services; direct construction stays, with the rationale recorded here.
- [x] L2: add `MassiveHistoricalProvider(String apiKey, Path budgetDirectory)` while keeping `(String)` delegating to the default; update the constructor test to assert no origin override.
- [x] L3: use the injected `Sleeper` in the lock-wait path.
- [x] L4: accepted conservative exception — missing, unreadable, or corrupt history keeps the 60 s cooldown; a fresh-vs-unclean marker was rejected because deleting history after restart must not bypass the safety delay and the first-run wait is only 60 s.
- [x] L5: propagate genuine budget-history I/O failures as `UncheckedIOException`; lock-contention/writer denial remains `MD_BUDGET_DENIED`; update the symlink test accordingly.
- [x] L6: recompute the checkpoint digest in the missing-field test so it exercises schema validation.

**Done when:** each low item has a one-line test or an assertion change, and the suite stays green.

## Verification gate

- [x] `./mvnw spotless:apply` and `./mvnw -B verify` green; working tree clean at `288b80e`.
- [x] Regression per High: wall jump and booking delay (T1), denied refresh leaves no files (T2), refresh within planner budget (T3), mixed-session products freeze (T4).
- [x] D2 tests untouched and green after T8's binding change (`TimescaleM1StagerTest`, `DatabaseReadinessTest`, `TimescaleM1StagerIntegrationTest`).
- [x] No test derives spacing or sleeps from the clock it measures (`PacedRequestsTest` uses independent wall and monotonic clocks).
- [x] Network-disabled smoke run not required because CLI startup and replay paths were unchanged.

## Closeout evidence

- **Commit:** `288b80e` (`fix: address D3 review findings`) on `feature/market`, building on `4e7514d`.
- **Gate:** `./mvnw spotless:apply` followed by `./mvnw -B verify` completed with `BUILD SUCCESS` across all modules; trading-app ran 163 tests with zero failures, including `DatabaseReadinessTest` (17), `TimescaleM1StagerTest` (10), and `TimescaleM1StagerIntegrationTest` (1).
- **High fixes:** per-product schedule identity/coverage (H1/T4), clipped-range refresh budget (H2/T3), previous-scope authorization before intent (H3/T2), and monotonic pacing with reserve-margin and injected lock sleeper (H4/T1).
- **Accepted low-item exceptions:** L1 keeps direct construction of package-private single-use state machines (`RefreshCollection`, `RangeFetchLoop`) rather than injecting factories; L4 keeps the conservative 60 s cooldown for missing/unreadable/corrupt pacing history because fresh and unclean starts cannot be distinguished without a dangerous marker bypass. L2, L3, L5, and L6 were fixed.
- **M14 maintainability exceptions:** `RefreshCollection` (386), `RangeFetchLoop` (328), `MassiveHistoricalProvider` (316), `AcquisitionRunner` (270), `ScheduleRules` (223), and `AcquisitionPlanner` (212) remain above the ~150-line guideline as cohesive state machines/adapters whose invariants share one transactional or checkpoint protocol. M15 enums/checkpoint schema v2 and M16 split provider ports were implemented.
- **Ownership note:** the D2-owned `MinuteCoverage` edit is annotated in `docs/superpowers/plans/2026-12-19-timescaledb-d3-resumable-collection.md`; refuted V5 and deferred B2 remain out of scope.

## PR slicing

1. **Pacing and authorization** — T1, T2.
2. **Planning** — T3, T4, T6.
3. **Recovery** — T5.
4. **Port, evidence, D2 integration, file safety** — T7, T8, T9.
5. **Maintainability and low hygiene** — T10, T11.

## Out of scope

- **Refuted:** the `MinutePages` floating-point claim; prices parse as `BigDecimal` from JSON strings.
- **Spec decision needed:** the category for `PENDING_REVIEW` (T5/M12) and the source of affirmed no-trade evidence (T7/M7).
- **Deferred:** `B2` (400-vs-entitlement provider semantics) until the API behavior is confirmed against the vendor; R3/ISP is accepted as a follow-up under T10.
