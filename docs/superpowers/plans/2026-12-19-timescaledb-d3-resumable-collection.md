# D3 Resumable Four-Product Collection Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** Implemented in `4e7514d` on `feature/market`; review fixes and closeout evidence are recorded in `288b80e` and [the D3 review-fix plan](2026-12-19-d3-review-fixes.md).

**Goal:** Implement D3: freeze a deterministic historical acquisition window for NQ/ES/YM/GC M1, collect it from a Massive-compatible provider behind a local test stub, archive raw pages durably, checkpoint progress, resume after crashes, refresh with overlap review, and hand off to the existing D2 staging port — all in a BACKTEST-only POC.

**Architecture:** Core contracts (plan, provider SPI, raw page, exception vocabulary) live JDK-only in `trading-core`; planning, archiving, checkpointing, and the runner live in `trading-market-data`; paced transport against a fixed provider origin lives in `trading-app` (Spring `RestClient` + JDK `com.sun.net.httpserver` stub for tests). Durability ordering is archive-then-checkpoint with atomic `.part` writes; resume replays from the last durably committed verified page and requeries expired cursors within the same pacing budget and deadline.

**Tech Stack:** Java 25, Maven wrapper, JUnit 5, Jackson 3 (`tools.jackson`), Spring `RestClient` (`spring-web`, BOM-managed), JDK `com.sun.net.httpserver` (test stub), Testcontainers (existing D2 tests only), Google Java Format via Spotless, Error Prone, ArchUnit, JaCoCo ≥ 0.80 line coverage (aggregate, enforced in `trading-app verify`).

**Spec:** `docs/superpowers/specs/2026-12-18-timescaledb-market-data-d3-resumable-collection-UML-EARS-Specification.md` (READY_FOR_REVIEW; S7 technical parameters are accepted decisions this plan implements). This plan supersedes the draft `docs/superpowers/plans/2026-12-18-timescaledb-d3-resumable-collection.md` (S1); the S1 draft stays on disk because the spec cites it.

## Global Constraints

- Java 25; build only via `./mvnw` from the repo root. Before any verification: `./mvnw spotless:apply` (GoogleJavaFormat 2.0.0, GOOGLE style). Full gate: `./mvnw -B verify` (Error Prone 2.53.0, tests, ArchUnit, JaCoCo aggregate line coverage ≥ 0.80).
- **Single commit:** the whole feature lands as ONE commit in the final task (maintainer directive). No per-task commits. The already-staged spec file and `prompt.md` modification belong to the maintainer — the final commit lists task files by path and must not include them.
- TDD per task: every task writes its failing test(s) first, runs them red, implements, runs them green.
- `trading-core` is JDK-only (enforcer bans all non-test dependencies). The only new dependency in this plan is `org.springframework:spring-web` in `trading-app/pom.xml` — no version element (BOM-managed by the imported `spring-boot-dependencies` 4.2.0). Spring types stay in `com.melg.trading.app..` (ArchUnit).
- No Bucket4j; pacing uses a file lock + monotonic clock per S7. No new CLI subcommand in D3 per S7. No broker/paper/live connectivity.
- Pacing constants (S7): ≥ 15 s between attempts; at most 4 attempts per rolling 60 s (half-open window `[now−60s, now)`); the shared budget history persists **UTC attempt instants (epoch millis)** — monotonic values are never persisted (monotonic origins are not portable across restarts) and monotonic time is used only for in-process waits; a process facing missing/unreadable history waits out a 60 s cooldown before trusting history or creating a new process epoch (unclean restart); pages capped at 50,000 rows; planned attempt budget = 5 base calls (1 discovery + 4 schedule) + `Σ_contract ceil(declaredMinutes / 50_000)`.
- Recency embargo: the frozen window ends at the latest common fully-completed session close ≤ `asOf − 8h15m`. Warmup is configured separately and recorded in the plan; D3 never fetches inside the embargo (REQ-MDC-002/003).
- Window spans at least two calendar months (REQ-MDC-001). Requested vs. actual coverage are both recorded; an in-embargo requested end is adjusted to the eligible close, never fetched.
- Prices parse as exact decimals (BigDecimal from raw JSON text — never binary floating point); epoch-ns timestamps and integer counts use checked conversion and floor arithmetic; every row is validated against the requested ticker and window (REQ-MDC-025).
- Timestamps are UTC instants (`Instant`); operator-facing rendering stays out of D3 (replay/time ADR 0002).
- Raw archive objects are immutable while licensed; a checkpoint advances only after the corresponding archive write is durable; atomic writes via `.part` + force + `ATOMIC_MOVE` (REQ-MDC-013..016).
- D3 never writes `PUBLISHED` or `dataset_current`; publication is D4+. The D2 `DatasetStager` result is mapped verbatim (STAGED/RETRYABLE/QUARANTINED/REJECTED/UNAVAILABLE).
- Ownership note: `trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/MinuteCoverage.java` is D2-owned; the semantic-preserving edit in `4e7514d` is consumed as-is by D3 and recorded as an ownership/process exception in the D3 review adjudication.
- Provider origin is fixed to `https://api.massive.com`, not caller-overridable in production code; the stub HTTP server is test-only. Credentials are never persisted, logged, or echoed into diagnostics (REQ-MDC-019/024, AC-MDC-012).
- Accepted diagnostic categories: `MD_PLAN_INVALID`, `MD_METADATA_UNKNOWN`, `MD_SCHEDULE_UNKNOWN`, `MD_BUDGET_DENIED`, `MD_DEADLINE`, `MD_RESPONSE_INVALID`, `MD_ARCHIVE_INVALID`, `MD_CHECKPOINT_INVALID`, `MD_COVERAGE_UNRESOLVED`, plus existing `DATA_ACCESS_DENIED` and `DB_*`. No other category strings may be introduced.
- Focused test command used throughout: `./mvnw -B -pl <module> -am test -Dtest=<TestClass> -Dsurefire.failIfNoSpecifiedTests=false`.

## Review Focus

Five failure modes the spec implies but leaves open; each is a plan decision below and is pinned by a test in its owning task (see the cited test).

1. **Warmup semantics.** The spec records warmup "separately" but never says whether D3 fetches warmup rows. Decision: `AcquisitionPlan` carries the warmup `Duration` and warmup range as recorded configuration; D3's fetch loop, coverage assessment, and canonical artifact cover the common window only. A user who expects warmup bars in the staged artifact will be surprised — flagged for reviewer confirmation. Pinned by Task 5 test `artifactCoversCommonWindowOnlyWhenWarmupIsConfigured`.
2. **Cursor-expiry detection.** The spec requires "bounded requery" for an expired cursor but never defines the expiry signal. Decision: the provider signals a stale cursor as a non-200 response with an error payload; the runner maps a cursor-bearing fetch failure to one bounded requery of the affected contract's verified range from `cursor = null`, deduped by canonical key, within the same budget and deadline. Never silently skips unverified ranges. Pinned by Task 5 test `expiredCursorTriggersBoundedRequeryOfVerifiedRange` (stub signal pinned in Task 3).
3. **Second-writer behavior.** The spec allows "waits or is rejected". Decision: bounded lock wait (2 s) on the shared budget history, then reject with `MD_BUDGET_DENIED` — the supplier is never called. Pinned by Task 3 test `secondWriterIsRejectedWithoutIssuingRequestWhenLockHeld`.
4. **Crash replay with corrected data.** If the provider serves different content for an already-archived logical page after a crash, the archive is immutable: the runner reports the conflict for reconciliation and never overwrites. Pinned by Task 5 test `correctedPageAfterCrashIsReportedWithoutOverwritingArchive`.
5. **Stager non-STAGED passthrough.** D2 outcomes (RETRYABLE/QUARANTINED/REJECTED/UNAVAILABLE) are reported verbatim with no D3-side retry and no publication side effects. Pinned by Task 5 test `stagerOutcomesPassThroughWithoutPublication`.

## File Structure

| File | Responsibility |
|---|---|
| `trading-core/src/main/java/com/melg/trading/core/marketdata/AcquisitionPlan.java` | Frozen acquisition plan record (window, warmup, candidates, budget, fingerprint) |
| `trading-core/src/main/java/com/melg/trading/core/marketdata/HistoricalMarketDataProvider.java` | Provider SPI + `DiscoveryQuery`/`ScheduleQuery`/`MinuteQuery` records |
| `trading-core/src/main/java/com/melg/trading/core/marketdata/RawPage.java` | One raw response page (status, exact bytes, validated metadata) |
| `trading-core/src/main/java/com/melg/trading/core/marketdata/AcquisitionException.java` | Runtime exception + `Category` enum (accepted diagnostic vocabulary) |
| `trading-app/src/test/java/com/melg/trading/app/ArchitectureTest.java` | Extend non-vacuity list with the four new core contracts |
| `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionPlanner.java` | Freeze: gate, discovery/schedule validation, window + budget computation |
| `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/RawPageArchive.java` | Content-addressed raw archive + redacted provenance + tamper quarantine |
| `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionCheckpoint.java` | Durable per-plan checkpoint (`.part` + atomic move, hash-verified) |
| `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionRunner.java` | Collect/resume orchestration, canonicalization, staging handoff |
| `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/CollectionOutcome.java` | Outcome record + `AcquisitionLifecycle` enum |
| `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/RefreshWindow.java` | Deterministic reuse/refetch ranges for a refresh plan |
| `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/RevisionEvidence.java` | Revision record + evidence store (approval states) |
| `trading-app/pom.xml` | Add `spring-web` (no version) |
| `trading-app/src/main/java/com/melg/trading/app/marketdata/PacedRequests.java` | Pacing: 15 s spacing, 4-per-60 s, cooldown, deadline, lock-bounded writer rejection |
| `trading-app/src/main/java/com/melg/trading/app/marketdata/MassiveHistoricalProvider.java` | SPI impl over RestClient; fixed origin; continuation validation; Retry-After |
| `trading-app/src/test/java/com/melg/trading/app/marketdata/StubMarketDataServer.java` | Test-only JDK HttpServer stub for `/futures/v1/*` |
| `trading-app/src/test/java/com/melg/trading/app/marketdata/PacedRequestsTest.java` | Pacing tests on a virtual clock |
| `trading-app/src/test/java/com/melg/trading/app/marketdata/MassiveHistoricalProviderTest.java` | Provider tests against the stub |
| `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/AcquisitionPlannerTest.java` | Freeze tests |
| `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/RawPageArchiveTest.java` | Archive durability/tamper tests |
| `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/AcquisitionCheckpointTest.java` | Checkpoint durability/hash tests |
| `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/AcquisitionRunnerTest.java` | Collect/resume/deadline/coverage/staging tests |
| `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/RefreshWindowTest.java` | Refresh range tests |
| `trading-market-data/src/test/java/com/melg/trading/app/marketdata` → `docs/superpowers/plans/…` | (no other production files; `progress.md` D3 row updated in the final task) |

Wire shapes (plan decision; the stub and its parsers are written to match — field names are a stub/parser-internal contract, behavior is what tests pin):

- `GET /futures/v1/contracts?roots=NQ,ES,YM,GC` → `{"contracts":[{"root":"NQ","venue":"CME","ticker":"NQH6","contractId":"NQ|CME|NQH6","expiry":"2026-03-20","tickSize":"0.25","tradeDates":["2025-09-16","2026-03-20"],"spread":false}]}`
- `GET /futures/v1/schedules?products=NQ,ES,YM,GC&start=…&end=…` → `{"version":"2026.12-d1","hash":"<64-hex sha256>","products":[{"root":"NQ","sessions":[{"start":"2026-12-18T18:00:00Z","end":"2026-12-19T17:00:00Z","status":"OPEN"}]}]}`
- `GET /futures/v1/aggs/{ticker}?start=…&end=…&cursor=…` → `{"ticker":"NQH6","start":"…Z","end":"…Z","cursor":"<next>|null","rows":[{"t":<epoch-ns>,"o":"<decimal>","h":"<decimal>","l":"<decimal>","c":"<decimal>","v":<int>,"dv":"<decimal>","n":<int|null>,"bc":<int>}]}`
- The `cursor` value is an absolute continuation URL on the provider's own origin (production: `https://api.massive.com/futures/v1/...`; stub tests: `http://127.0.0.1:<port>/futures/v1/...`), `null` marks the last page. The provider validates continuations against its configured origin (Task 3), so stub pagination stays on the loopback and production continuations cannot escape the fixed host.

---

### Task 1: Core acquisition contracts (JDK-only) + ArchUnit non-vacuity

**Files:**
- Create: `trading-core/src/main/java/com/melg/trading/core/marketdata/AcquisitionPlan.java`
- Create: `trading-core/src/main/java/com/melg/trading/core/marketdata/HistoricalMarketDataProvider.java`
- Create: `trading-core/src/main/java/com/melg/trading/core/marketdata/RawPage.java`
- Create: `trading-core/src/main/java/com/melg/trading/core/marketdata/AcquisitionException.java`
- Modify: `trading-app/src/test/java/com/melg/trading/app/ArchitectureTest.java` (extend the non-vacuity list inside `inspectionIncludesTheNewCoreContractsSoTheJdkOnlyRuleIsNotVacuous`, after the existing `Analysis…`/`EvidenceResult` entry at trading-app/src/test/java/com/melg/trading/app/ArchitectureTest.java:108)
- Test: `trading-core/src/test/java/com/melg/trading/core/marketdata/AcquisitionContractsTest.java`

**Interfaces:**
- Consumes: existing `AccessScope.PlannedRange(Instant startInclusive, Instant endExclusive)` (core).
- Produces (Tasks 2–6 rely on these exact shapes):

```java
public record AcquisitionPlan(
    String planId,
    Instant asOf,
    Instant windowStart,            // inclusive
    Instant windowEnd,              // exclusive
    Duration warmup,                // recorded configuration; never fetched by D3
    PlannedRange requestedCoverage,
    PlannedRange actualCoverage,
    List<ContractCandidate> candidates,
    String scheduleVersion,
    String scheduleHash,
    int attemptBudget,
    String requestFingerprint,
    String source,
    String account) {
  public record ContractCandidate(
      String root, String venue, String contractId, String ticker,
      LocalDate expiry, BigDecimal tickSize, List<LocalDate> tradeDates) {}
}

public interface HistoricalMarketDataProvider {
  RawPage discover(DiscoveryQuery query);
  RawPage schedules(ScheduleQuery query);
  RawPage fetch(MinuteQuery query);

  record DiscoveryQuery(String source, List<String> roots, Instant asOf, Instant deadline) {}
  record ScheduleQuery(String source, List<String> roots, Instant start, Instant end,
      Instant deadline) {}
  record MinuteQuery(String source, String contractId, Instant start, Instant end,
      String cursor, Instant deadline) {}  // cursor null on first page
}

public record RawPage(
    int status,
    byte[] body,
    String requestIdentity,   // echo of the request identity; provider-validated
    String ticker,            // null for discovery/schedule pages
    Instant returnedStart,    // null for discovery/schedule pages
    Instant returnedEnd,
    String continuation) {}   // null when exhausted; validated shape before use

public final class AcquisitionException extends RuntimeException {
  public enum Category {
    MD_PLAN_INVALID, MD_METADATA_UNKNOWN, MD_SCHEDULE_UNKNOWN, MD_BUDGET_DENIED,
    MD_DEADLINE, MD_RESPONSE_INVALID, MD_ARCHIVE_INVALID, MD_CHECKPOINT_INVALID,
    MD_COVERAGE_UNRESOLVED
  }
  public AcquisitionException(Category category, String reason) { ... } // message "CATEGORY: reason"
  public Category category() { ... }
}
```

Record validation (constructor throws `IllegalArgumentException`): `AcquisitionPlan` — `planId`/`requestFingerprint`/`source`/`account` non-blank; `windowStart.isBefore(windowEnd)`; `warmup` non-null and non-negative; `candidates` non-empty; both coverages non-null; `attemptBudget >= 0`. Query records — `source` non-blank, `deadline` non-null; `MinuteQuery` additionally `contractId` non-blank and `start.isBefore(end)`. `RawPage` — `body` non-null; defensive copy: clone the array in the constructor **and** in the `body()` accessor (records expose arrays). `AcquisitionException.Category` carries no message logic beyond `"CATEGORY: reason"`.

- [ ] **Step 1: Write the failing test**

Create `AcquisitionContractsTest` with these tests (JUnit 5; `trading-core` already has the junit test dependency):

```java
void planRejectsInvalidWindowsAndEmptyCandidates() {
  assertThrows(IllegalArgumentException.class, () -> planWith(windowEnd = windowStart));
  assertThrows(IllegalArgumentException.class, () -> planWith(blank planId));
  assertThrows(IllegalArgumentException.class, () -> planWith(empty candidates));
  assertThrows(IllegalArgumentException.class, () -> planWith(negative warmup));
}

void rawPageDefendsItsBytes() {
  byte[] source = {1, 2, 3};
  RawPage page = new RawPage(200, source, "req-1", null, null, null, null);
  source[0] = 9;
  assertEquals(1, page.body()[0]);          // constructor copied
  page.body()[1] = 9;
  assertEquals(2, page.body()[1]);          // accessor copied
}

void queryRecordsRequireSourceDeadlineAndOrder() {
  assertThrows(IllegalArgumentException.class, () -> new MinuteQuery("", "NQ", s, e, null, deadline));
  assertThrows(IllegalArgumentException.class, () -> new MinuteQuery("src", "NQ", e, s, null, deadline));
  assertThrows(IllegalArgumentException.class, () -> new DiscoveryQuery("src", List.of("NQ"), asOf, null));
}

void exceptionCarriesAcceptedCategory() {
  AcquisitionException e = new AcquisitionException(Category.MD_DEADLINE, "no more attempts");
  assertEquals("MD_DEADLINE: no more attempts", e.getMessage());
  assertEquals(Category.MD_DEADLINE, e.category());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvnw -B -pl trading-core -am test -Dtest=AcquisitionContractsTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL — compilation errors ("cannot find symbol: AcquisitionPlan", etc.).

- [ ] **Step 3: Implement the four core types**

Create the files exactly per the Interfaces block above. No Spring, no Jackson, no third-party imports — JDK only (`java.time`, `java.math.BigDecimal`, `java.util.List`, `java.util.Objects`). Keep `AcquisitionException` minimal: category + reason, `getMessage()` = `"CATEGORY: reason"` (same shape as `M1Exception` and `DataAccessDeniedException`).

- [ ] **Step 4: Extend the ArchUnit non-vacuity list**

In `trading-app/src/test/java/com/melg/trading/app/ArchitectureTest.java`, inside `inspectionIncludesTheNewCoreContractsSoTheJdkOnlyRuleIsNotVacuous`, add four assertions mirroring the existing entries:

```java
assertTrue(PRODUCTION.contain(com.melg.trading.core.marketdata.AcquisitionPlan.class));
assertTrue(PRODUCTION.contain(com.melg.trading.core.marketdata.HistoricalMarketDataProvider.class));
assertTrue(PRODUCTION.contain(com.melg.trading.core.marketdata.RawPage.class));
assertTrue(PRODUCTION.contain(com.melg.trading.core.marketdata.AcquisitionException.class));
```

The existing `coreUsesOnlyJdkAndCoreTypes` rule then proves the new contracts are JDK-only.

- [ ] **Step 5: Run tests to verify they pass**

Run: `./mvnw -B -pl trading-core -am test -Dtest=AcquisitionContractsTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS.
Run: `./mvnw -B -pl trading-app -am test -Dtest=ArchitectureTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS (all rules, including the extended non-vacuity test).

---

### Task 2: AcquisitionPlanner (freeze)

**Files:**
- Create: `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionPlanner.java`
- Test: `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/AcquisitionPlannerTest.java`

**Interfaces:**
- Consumes: Task 1 contracts; existing `DataAccessGate.require(AccessScope, Instant)`, `DataAccessDeniedException`, `AccessScope.PlannedRange`, `AccessScope.Operation.ACQUIRE`; Jackson 3 `JsonMapper` (already a `trading-market-data` dependency).
- Produces:

```java
public final class AcquisitionPlanner {
  public AcquisitionPlanner(DataAccessGate gate, Clock clock, Instant deadline,
      String source, String account) { ... }

  /** Freezes the plan; throws AcquisitionException(MD_*) or DataAccessDeniedException. */
  public AcquisitionPlan freeze(Instant asOf, Duration warmup, HistoricalMarketDataProvider provider) { ... }
}
```

`freeze` behavior (the order is normative — REQ-MDC-004): (1) call `gate.require(new AccessScope(ACQUIRE, "freeze-" + asOf, source, account, null, PlannedRange(requestedInterval)), clock.instant())` **before** any provider call; (2) one `discover` call with all four roots (`NQ,ES,YM,GC`); (3) one `schedules` call per root; (4) validate and build the plan. Every query carries the constructor `deadline`. `source`/`account` are explicit constructor arguments recorded on the plan so resume can re-decide entitlement (REQ-MDC-006) — five DI arguments, no config class.

Validation rules:
- Discovery: entries with `"spread": true` are excluded (never candidates). A non-spread entry missing `tickSize`, `tradeDates`, `expiry`, or `contractId` → `AcquisitionException(MD_METADATA_UNKNOWN)`; never guess. Duplicate `contractId` → `MD_METADATA_UNKNOWN`.
- Schedules: parse the dated sessions per root. The eligible end is the latest instant `t` such that `t <= asOf − 8h15m` and all four roots declare a session ending at `t` (a common session close). If no common eligible close exists → `MD_PLAN_INVALID`. If any product's dated schedule does not cover an interval inside the candidate window (unknown session event) → `MD_SCHEDULE_UNKNOWN` — reject the affected interval, never assume a regular day. DST is handled by the dated UTC session boundaries themselves (see test 5, fixture dates from `data/synthetic/dst-transition`).
- Window: `actualCoverage = [windowStart, windowEnd)` where `windowEnd` = common eligible close and `windowStart` = the earliest common session boundary such that the window spans ≥ 2 calendar months before `windowEnd`. `requestedCoverage` = `[windowStart − 2 calendar months at windowStart's date-truncated UTC instant, asOf − 8h15m]` as recorded intent; if the requested end falls inside a session or the embargo, `actualCoverage` is the adjusted eligible window and both are recorded (EX-MDC-02: never fetch inside the embargo).
- Warmup: recorded verbatim on the plan (`Duration warmup`). D3 never fetches warmup rows (Review Focus #1 — derived decision, flagged for reviewer).
- Budget: `attemptBudget = 5 + Σ_candidate ceil(declaredMinutes(candidate) / 50_000)` where `declaredMinutes` = minutes of that candidate's coverage inside `actualCoverage` (floor arithmetic on UTC instants).
- `requestFingerprint` = sha256 hex of the canonical serialization of (windowStart, windowEnd, candidate contractIds sorted, scheduleVersion, scheduleHash). `planId` = caller-visible deterministic id: `"plan-" + fingerprint.substring(0, 16)` — resume identity derives from the fingerprint alone.

- [ ] **Step 1: Write the failing tests**

Create `AcquisitionPlannerTest` with a test-local `FakeProvider implements HistoricalMarketDataProvider` that serves canned JSON strings (record every query in a `List<Object>` for call-count assertions). Fixture constants shared by the tests:

```java
static final Instant AS_OF = Instant.parse("2026-12-18T21:00:00Z");
// embargo cutoff = 2026-12-18T12:45:00Z
// stub sessions (all four roots): daily [18:00Z, 17:00Z next day), status OPEN
// latest common fully-completed close <= cutoff: 2026-12-17T17:00:00Z
static final Instant WINDOW_START = Instant.parse("2026-10-16T18:00:00Z");
static final Instant WINDOW_END = Instant.parse("2026-12-17T17:00:00Z");
static final Duration WARMUP = Duration.ofHours(4);
```

Tests (assertions shown; fixture JSON built from the constants):

```java
void freezeComputesCommonWindowAndRecordsCoverages() {
  AcquisitionPlan plan = planner.freeze(AS_OF, WARMUP, provider);
  assertEquals(WINDOW_START, plan.windowStart());
  assertEquals(WINDOW_END, plan.windowEnd());
  assertEquals(WARMUP, plan.warmup());                       // recorded, not fetched
  assertEquals(4, plan.candidates().size());                 // NQ, ES, YM, GC
  assertFalse(plan.actualCoverage().startInclusive().isBefore(AS_OF.minusMillis(...embargo...)));
  assertEquals(provider.discoverCalls, 1);                   // exactly 1 discovery
  assertEquals(provider.scheduleCalls, 4);                  // 1 per root
  assertEquals(provider.fetchCalls, 0);                     // freeze never fetches
}

void freezeRejectsEntitlementBeforeAnyProviderCall() {
  DataAccessGate denying = (scope, now) -> {
    throw new DataAccessDeniedException(DataAccessDeniedException.Reason.UNCOVERED_SCOPE);
  };
  AcquisitionPlanner gated = new AcquisitionPlanner(denying, clock, deadline, "synthetic", "acct-1");
  assertThrows(DataAccessDeniedException.class, () -> gated.freeze(AS_OF, WARMUP, provider));
  assertEquals(0, provider.totalCalls());                    // AC-MDC-003
}

void freezeExcludesSpreadsAndFailsOnMissingMetadata() {
  // fake discovery adds {"root":"NQ", ..., "spread":true}  -> still 4 candidates
  // fake discovery removes "tickSize" from one ES entry    -> freeze throws
  assertEquals(4, planWithSpreadEntry.candidates().size());
  AcquisitionException e = assertThrows(AcquisitionException.class, () -> planner.freeze(...));
  assertEquals(AcquisitionException.Category.MD_METADATA_UNKNOWN, e.category());
}

void freezeRejectsWhenDatedScheduleIsUnknown() {
  // one root's schedule omits the session covering 2026-01-19 (holiday-closures fixture date)
  AcquisitionException e = assertThrows(AcquisitionException.class, () -> planner.freeze(...));
  assertEquals(AcquisitionException.Category.MD_SCHEDULE_UNKNOWN, e.category());
}

void freezeUsesDatedSessionBoundariesAcrossDst() {
  // schedule fixture mirrors data/synthetic/dst-transition/calendar.yaml:
  //   2026-03-06 session 09:30-05:00 .. 16:00-05:00 ; 2026-03-09 session 09:30-04:00 .. 16:00-04:00
  // expressed as dated UTC session instants; eligible close computed from the dated instants,
  // never from a fixed local-time rule.
  assertEquals(Instant.parse("2026-03-09T20:00:00Z"), plan.windowEnd()); // 16:00-04:00 == 20:00Z
}

void freezeRecordsPlannedAttemptBudget() {
  // fixture window declares FIXTURE_MINUTES per contract (test computes it from the fixture
  // sessions via floor arithmetic); assert the formula exactly:
  assertEquals(5 + 4 * (int) Math.ceil(FIXTURE_MINUTES / 50_000.0), plan.attemptBudget());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvnw -B -pl trading-market-data -am test -Dtest=AcquisitionPlannerTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL — `AcquisitionPlanner` does not exist (compilation error).

- [ ] **Step 3: Implement `AcquisitionPlanner`**

Constructor `AcquisitionPlanner(DataAccessGate gate, Clock clock, Instant deadline, String source, String account)`. Parse responses with Jackson 3 (`JsonMapper`); read prices/dates as strings into `BigDecimal`/`LocalDate` (exactness per Global Constraints). Compute the window with `Instant`/`Duration` floor arithmetic on UTC instants only — no zone-dependent arithmetic. Emit `AcquisitionException` with the categories from the Interfaces block; never swallow a gate denial. Keep the class ≤ ~150 lines (code-guidelines.md); if window math grows, extract a package-private `WindowRules` static helper in the same package.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./mvnw -B -pl trading-market-data -am test -Dtest=AcquisitionPlannerTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS.

---

### Task 3: Paced transport (`PacedRequests` + `MassiveHistoricalProvider` + test stub)

**Files:**
- Modify: `trading-app/pom.xml` (add `org.springframework:spring-web`, no `<version>` — BOM-managed)
- Create: `trading-app/src/main/java/com/melg/trading/app/marketdata/PacedRequests.java`
- Create: `trading-app/src/main/java/com/melg/trading/app/marketdata/MassiveHistoricalProvider.java`
- Create: `trading-app/src/test/java/com/melg/trading/app/marketdata/StubMarketDataServer.java`
- Test: `trading-app/src/test/java/com/melg/trading/app/marketdata/PacedRequestsTest.java`
- Test: `trading-app/src/test/java/com/melg/trading/app/marketdata/MassiveHistoricalProviderTest.java`

**Interfaces:**
- Consumes: Task 1 `HistoricalMarketDataProvider`, `RawPage`, `AcquisitionException`; existing `DataAccessDeniedException` (core).
- Produces:

```java
final class PacedRequests {
  PacedRequests(Path budgetDir, Clock clock, Sleeper sleeper) { ... }
  RawPage execute(Instant deadline, Supplier<RawPage> attempt) { ... }  // throws AcquisitionException
  @FunctionalInterface interface Sleeper { void sleepMillis(long millis) throws InterruptedException; }
}

public final class MassiveHistoricalProvider implements HistoricalMarketDataProvider {
  public MassiveHistoricalProvider(String apiKey) { ... }  // origin FIXED to https://api.massive.com
  MassiveHistoricalProvider(String baseUrl, String apiKey, PacedRequests paced) { ... } // test seam
  // discover/schedules/fetch per the SPI; every attempt goes through PacedRequests.execute
}
```

`PacedRequests` behavior (history is the cross-process budget truth; waits are in-process only):
- **Deadline:** check `clock.instant()` against `deadline` (a) on entry, (b) after every sleep and every re-lock, and (c) immediately before recording the attempt start and invoking the supplier. Past the deadline at any check → `AcquisitionException(MD_DEADLINE)`; the supplier is never called (REQ-MDC-022). If a required wait (60 s cooldown, 15 s spacing, rolling-window clear, provider Retry-After) exceeds the time remaining to the deadline → return `MD_DEADLINE` immediately — never sleep into or past the deadline.
- **Lock:** `FileLock` on `budgetDir/history.lock` serializes history updates; acquisition is bounded — `tryLock` in a loop for at most 2 s wall clock; still held → `AcquisitionException(MD_BUDGET_DENIED)`; the supplier is never called (Review Focus #3).
- **History:** `budgetDir/history.json` = `{"startsMillis": [...]}` — UTC epoch-millis attempt starts shared by every process. Monotonic values are never read from or written to the shared file (origins are not portable across restarts). Missing/unreadable history → the process waits out a 60 s cooldown **before trusting history or creating a new epoch**, then creates it (unclean restart; AC-MDC-004).
- **Spacing:** compute the earliest permitted start from history — ≥ 15 s after the last recorded start, and fewer than 4 starts inside the half-open window `[now − 60 s, now)` — with `now` = `clock.millis()`. Sleep the difference through `sleeper` (the in-process wait; production `Thread.sleep` is elapsed-time-based), then re-read history under the lock and recompute; repeat until permitted.
- **Record:** append this attempt's start **UTC epoch millis** to history (atomic write) *before* invoking the supplier; the supplier's result passes through unchanged.
- Production construction: `clock = Clock.systemUTC()`, `sleeper = Thread::sleep` wrapper — the only place monotonic elapsed time is used (in-process waits); budget dir defaults under the acquisition root (caller supplies).

`MassiveHistoricalProvider` behavior:
- Origin constant `https://api.massive.com`; the public constructor accepts only the API key. The package-private seam takes `baseUrl` for stub tests. No public API can change the origin (AC-MDC-013).
- `Authorization: Bearer <apiKey>` header; the key is never written to history, provenance, logs, or exception messages (AC-MDC-012).
- Status mapping: 200 → parse envelope; 401/403 → `DataAccessDeniedException(UNCOVERED_SCOPE)` after exactly one request (no retry); 400 or any other non-200 with an error payload → `AcquisitionException(MD_RESPONSE_INVALID)`; 429/503 with `Retry-After` → honor the header via `sleeper` (virtual in tests) and retry once within budget, else `MD_BUDGET_DENIED`/`MD_DEADLINE` per the deadline.
- A Retry-After wait re-checks the deadline before retrying: if the time remaining to the deadline is shorter than the Retry-After → `AcquisitionException(MD_DEADLINE)`; no second request is issued.
- Continuation validation before the next page request (REQ-MDC-025): the continuation must match **this provider instance's configured origin** — scheme + host + port exactly, path under `/futures/v1/`, no `user:pass@` userinfo. (The exact-origin comparison subsumes any port rule: production's fixed origin carries the default port; the test seam's ephemeral stub port *is* its configured origin.) The production instance's origin is fixed to `https://api.massive.com` at construction (public constructor takes only apiKey; enforced by the reflection test), so in production this is equivalent to the spec's HTTPS-only / exact-host rule; the test seam's origin is the local stub, so stub pagination validates against the stub origin instead of failing validation or escaping the loopback. Violation → `MD_RESPONSE_INVALID`, no further request. RestClient must not follow redirects (redirects off); a 3xx response is treated as a failed page, never followed.
- A 200 response whose body is an error payload (missing `rows`/`ticker`, or `{"error":...}`) → `MD_RESPONSE_INVALID` (REQ-MDC-025).

- [ ] **Step 1: Write the failing pacing tests**

`StubMarketDataServer` (test-only): JDK `com.sun.net.httpserver.HttpServer` on an ephemeral port; programmable handlers per path; records every request (method, path, query, headers); can be programmed to return 429+`Retry-After`, 401/403, 200-error-payload, stale-cursor rejection, foreign-continuation links, and redirects. `PacedRequestsTest` uses a virtual clock:

```java
// VirtualClock: AtomicLong UTC millis exposed as a Clock; the test sleeper advances it.
// No real sleeping. History stores UTC epoch millis; monotonic values never persist.
void eightAttemptsStartAtFifteenSecondSpacing() {
  // run 8 execute() calls; record supplier-entry virtual times
  for each consecutive pair: assertTrue(delta >= Duration.ofSeconds(15).toNanos());
  // and no window of 60s (half-open) contains more than 4 starts
}

void seededHistoryBlocksUntilRollingWindowClears() {
  // seed history with 4 starts at 1s ago -> next execute sleeps until oldest+60s before issuing
}

void missingHistoryImposesSixtySecondCooldown() {
  // fresh budgetDir -> first attempt's supplier entry time >= 60s virtual
}

void secondWriterIsRejectedWithoutIssuingRequestWhenLockHeld() {
  // hold FileLock on history.lock from the test thread
  AcquisitionException e = assertThrows(AcquisitionException.class,
      () -> paced.execute(deadline, supplier));          // supplier must NOT run
  assertEquals(Category.MD_BUDGET_DENIED, e.category());
  assertFalse(supplierCalled.get());
}

void deadlineStopsRequestWithoutCallingSupplier() {
  clock.set(Instant.parse("2026-12-18T21:00:00Z"));   // deterministic: virtual clock, no Instant.now()
  AcquisitionException e = assertThrows(AcquisitionException.class,
      () -> paced.execute(Instant.parse("2026-12-18T20:59:59Z"), supplier));
  assertEquals(Category.MD_DEADLINE, e.category());
  assertFalse(supplierCalled.get());
}

void cooldownLongerThanRemainingDeadlineReturnsDeadlineWithoutSleeping() {
  clock.set(Instant.parse("2026-12-18T21:00:00Z"));
  // history missing -> 60 s cooldown required; deadline only 30 s away
  AcquisitionException e = assertThrows(AcquisitionException.class,
      () -> paced.execute(Instant.parse("2026-12-18T21:00:30Z"), supplier));
  assertEquals(Category.MD_DEADLINE, e.category());
  assertFalse(supplierCalled.get());
  assertEquals(Instant.parse("2026-12-18T21:00:00Z"), clock.instant());  // no sleep consumed
}
```

- [ ] **Step 2: Write the failing provider tests**

`MassiveHistoricalProviderTest` runs the stub on localhost and points the package-private seam at it:

```java
void paginatesUntilContinuationExhausts() {
  // stub: page1 (50_000 rows, cursor=A), page2 (short 1_000 rows, cursor=B), page3 (cursor=null)
  // provider returns 3 pages; page2 short-but-continuing is still requested
}

void foreignContinuationAbortsRequest() {
  // stub returns continuation https://evil.example/... (also test userinfo + non-https + wrong path)
  AcquisitionException e = assertThrows(..., () -> provider.fetch(query));
  assertEquals(Category.MD_RESPONSE_INVALID, e.category());
  assertEquals(1, stub.requestCount());   // no second request issued
}

void twoHundredErrorPayloadFailsThePage() { ... assertEquals(MD_RESPONSE_INVALID, ...); }

void retryAfterSeventySecondsIsHonoredWithinBudget() {
  // stub: first response 429 + Retry-After: 70, then success
  // virtual sleeper advanced >= 70s total; exactly 2 requests; page returned
}

void retryAfterBeyondDeadlineDoesNotRetry() {
  // stub: 429 + Retry-After: 70; query deadline 30 s after the virtual clock's current time
  assertEquals(Category.MD_DEADLINE, e.category());
  assertEquals(1, stub.requestCount());   // no second request issued
}

void continuationFromForeignOriginIsRejected() {
  // stub: page 1 continuation points at a different origin (e.g. http://127.0.0.1:1/...)
  assertEquals(Category.MD_RESPONSE_INVALID, e.category());
  assertEquals(1, stub.requestCount());   // no second request, no escape from the configured origin
}

void entitlementDenialStopsWithoutRetry() {
  // stub: 403 -> DataAccessDeniedException; stub.requestCount() == 1
}

void productionConstructorExposesNoOriginOverride() {
  // reflection: no public constructor or method of MassiveHistoricalProvider
  // accepts a URL/origin/baseUrl parameter
}

void credentialsNeverLeakIntoDiagnosticsOrHistory() {
  // stub echoes the Authorization header inside an error payload
  // exception messages + every file under budgetDir contain none of the key's sentinel substring
}
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `./mvnw -B -pl trading-app -am test -Dtest='PacedRequestsTest,MassiveHistoricalProviderTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL — classes do not exist (compilation error).

- [ ] **Step 4: Implement `PacedRequests`, `MassiveHistoricalProvider`, and add the dependency**

Add to `trading-app/pom.xml` (inside `<dependencies>`, no `<version>`):

```xml
<dependency>
  <groupId>org.springframework</groupId>
  <artifactId>spring-web</artifactId>
</dependency>
```

Implement per the Interfaces block. Use `RestClient` (spring-web) with redirect-following disabled; `Retry-After` parsing honors integer seconds only (malformed → treat as no header). History checks compare `clock.millis()` (UTC) against the persisted epoch-millis starts; waits compute the millisecond difference and sleep via the `Sleeper` — never persist, compare, or log raw monotonic values across processes. Keep `PacedRequests` ≤ ~150 lines; extract history read/write into a package-private `PacingHistory` helper in the same package if needed.

- [ ] **Step 5: Run tests to verify they pass**

Run: `./mvnw -B -pl trading-app -am test -Dtest='PacedRequestsTest,MassiveHistoricalProviderTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS.

---

### Task 4: Durable raw archive + checkpoint store

**Files:**
- Create: `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/RawPageArchive.java`
- Create: `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionCheckpoint.java`
- Test: `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/RawPageArchiveTest.java`
- Test: `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/AcquisitionCheckpointTest.java`

**Interfaces:**
- Consumes: Task 1 `RawPage`, `AcquisitionException`; existing `AccessScope.PlannedRange`; Jackson 3 `JsonMapper`.
- Produces:

```java
public final class RawPageArchive {
  public RawPageArchive(Path root) { ... }
  /** Stores exact bytes under raw/<sha256(body)>.json; writes redacted provenance under
   *  raw-meta/<requestFingerprint>/<pageId>.json. Returns the digest. Idempotent for
   *  identical bytes; tampered existing object -> MD_ARCHIVE_INVALID + quarantine. Lineage is
   *  enforced per pageId: a re-store of an existing pageId with different bytes throws
   *  AcquisitionException(MD_ARCHIVE_INVALID) ("reconciliation required") and writes nothing
   *  (Task 5 step 6 relies on this). Durability failures propagate as IOException (the
   *  caller's crash, per Task 5). */
  public String store(String planId, String requestFingerprint, String pageId,
      String requestIdentity, RawPage page, Instant receivedAt) throws IOException { ... }
  /** Hash-verified read; mismatch -> MD_ARCHIVE_INVALID and the object is moved to
   *  quarantine/<digest>.json. */
  public byte[] loadVerified(String digest) throws IOException { ... }
  public Path root() { ... }
}

public final class AcquisitionCheckpoint {
  public AcquisitionCheckpoint(Path root) { ... }
  public Optional<Checkpoint> load(String planId) throws IOException { ... }   // corrupt hash -> MD_CHECKPOINT_INVALID
  public void save(Checkpoint checkpoint) throws IOException { ... }         // .part + force + ATOMIC_MOVE
}

public record Checkpoint(
    String planId,
    String requestFingerprint,
    PlannedRange frozenRange,
    List<String> candidateContractIds,
    Map<String, RangeProgress> ranges,   // keyed by contractId
    int attempts,
    Instant deadline,
    String retryState) {                 // "NONE" | "REQUERY"
  public record RangeProgress(
      String cursor,                   // protected: never rendered in diagnostics
      int nextPageOrdinal,             // 0-based index of the next page to fetch; persisted so
                                       // cursor resume reconstructs deterministic pageIds and
                                       // never reuses "-0" (false provenance conflict)
      String lastDurablePageDigest,
      String lastVerifiedKey,          // "contractId@barStartIso"
      String status) {}                // "FETCHING" | "COMPLETE"
}
```

Layout and durability rules:
- `<root>/raw/<sha256-hex>.json` — exact response bytes, never modified after the atomic move.
- `<root>/raw-meta/<requestFingerprint>/<pageId>.json` — provenance: `planId`, `requestFingerprint`, `pageId`, `requestIdentity`, `receivedAt`, `responseDigest`. No credentials, no secret URLs, no cursor values (lineage is by `pageId`); the runner is responsible for passing only sanitized identity (sentinel safety pinned in Task 5).
- `<root>/checkpoints/<planId>.json` — JSON with an embedded `digest` field = sha256 of the canonical (field-ordered, digest-less) serialization; `load` recomputes and compares.
- Atomic write for both artifacts: write `<name>.part`, `force(true)` the file, `ATOMIC_MOVE` into place, `force(true)` the directory. A failed move leaves the prior file intact and the `.part` is removed on failure.
- Re-store of identical bytes at the same digest path is a no-op (idempotent crash replay). Lineage is enforced per `pageId`: a re-store of an existing `pageId` with different bytes throws `AcquisitionException(MD_ARCHIVE_INVALID)` ("reconciliation required") and writes nothing. The archive is the only component that sees both the old lineage and the new bytes, so this enforcement lives here — not at canonical-key level.

- [ ] **Step 1: Write the failing archive tests**

`RawPageArchiveTest` (`@TempDir Path root`):

```java
void storesExactBytesAndVerifiableProvenance() {
  String digest = archive.store("plan-1", "fp-1", "page-0", "req-1", page, Instant.now());
  // raw/<digest>.json bytes == page.body() exactly
  // raw-meta/fp-1/page-0.json exists and contains planId, requestIdentity, responseDigest == digest
  // meta JSON contains no field named cursor/credential/token and no "://" substring
}

void identicalReStoreIsIdempotent() {
  assertEquals(digest1, archive.store(..., samePage, ...));   // second store, same bytes
  // exactly one object file under raw/
}

void storeRejectsDifferingContentForSamePageId() {
  String digest = archive.store("plan-1", "fp-1", "page-0", "req-1", pageA, now);
  AcquisitionException e = assertThrows(AcquisitionException.class,   // same pageId, different bytes
      () -> archive.store("plan-1", "fp-1", "page-0", "req-1", pageB, now));
  assertEquals(Category.MD_ARCHIVE_INVALID, e.category());
  // raw/<digest>.json unchanged byte-for-byte; no second object under raw/;
  // provenance for fp-1/page-0 still records `digest`
}

void reopensVerifiedAndQuarantinesTamperedObject() {
  String digest = archive.store(...);
  assertEquals(page.body(), archive.loadVerified(digest));
  Files.write(rawFile(digest), tamperedBytes);                 // flip one byte
  AcquisitionException e = assertThrows(AcquisitionException.class,
      () -> archive.loadVerified(digest));
  assertEquals(Category.MD_ARCHIVE_INVALID, e.category());
  assertTrue(Files.exists(root.resolve("quarantine").resolve(digest + ".json")));
  assertFalse(Files.exists(rawFile(digest)));
}

void failedMoveLeavesNoPartFileAndPriorObjectIntact() {
  // pre-create <root>/raw as a regular FILE so directory creation fails
  assertThrows(IOException.class, () -> new RawPageArchive(dirWithRawFile).store(...));
  // no *.part files remain anywhere; a prior archive built in a sibling temp dir is untouched
}
```

- [ ] **Step 2: Write the failing checkpoint tests**

`AcquisitionCheckpointTest` (`@TempDir Path root`):

```java
void roundTripsEveryFieldAndVerifiesHash() {
  Checkpoint c = checkpoint("plan-1", fp, frozenRange, List.of("NQ|CME|NQH6"), rangesMap, 3, deadline, "NONE");
  checkpoints.save(c);
  assertEquals(c, checkpoints.load("plan-1").orElseThrow());   // record equality incl. cursors
}

void missingCheckpointLoadsEmpty() {
  assertTrue(checkpoints.load("plan-x").isEmpty());
}

void tamperedCheckpointRejectsWithCheckpointInvalid() {
  checkpoints.save(c);
  Files.write(checkpointFile("plan-1"), tamperedBytes);         // flip a byte in the JSON
  AcquisitionException e = assertThrows(AcquisitionException.class,
      () -> checkpoints.load("plan-1"));
  assertEquals(Category.MD_CHECKPOINT_INVALID, e.category());
}

void stalePartFileIsReplacedAndPriorCheckpointSurvivesUntilMove() {
  checkpoints.save(c1);
  Files.createDirectories(root.resolve("checkpoints"));
  Files.write(root.resolve("checkpoints").resolve("plan-1.json.part"), "garbage".getBytes());
  checkpoints.save(c2);
  assertEquals(c2, checkpoints.load("plan-1").orElseThrow());   // c1 replaced atomically
  assertFalse(Files.exists(root.resolve("checkpoints").resolve("plan-1.json.part")));
}
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `./mvnw -B -pl trading-market-data -am test -Dtest='RawPageArchiveTest,AcquisitionCheckpointTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL — classes do not exist (compilation error).

- [ ] **Step 4: Implement the archive and checkpoint store**

Use `MessageDigest` (SHA-256), `Files.newByteChannel` + `force(true)`, `Files.move(..., ATOMIC_MOVE)`, `FileLock` not needed here (single writer per plan id is enforced by the runner). Canonical checkpoint serialization: fixed field order via Jackson 3 with a `LinkedHashMap`, digest computed over the UTF-8 bytes of the serialization with the `digest` field omitted. Keep each class ≤ ~150 lines.

- [ ] **Step 5: Run tests to verify they pass**

Run: `./mvnw -B -pl trading-market-data -am test -Dtest='RawPageArchiveTest,AcquisitionCheckpointTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS.

---

### Task 5: AcquisitionRunner — collect, resume, canonicalize, stage

**Files:**
- Create: `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionRunner.java`
- Create: `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/CollectionOutcome.java`
- Test: `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/AcquisitionRunnerTest.java`

**Interfaces:**
- Consumes: Tasks 1–4 contracts; existing `DatasetStager.stage(DatasetId, Path)`, `StagingResult`, `StagedDataset`; `CanonicalM1.write(Path artifact, Stream<MinuteBar>, MarketDataMetadata) -> String digest`; `MinuteCoverage.assess(MarketDataMetadata, Stream<MinuteBar>) -> CoverageAssessment`; `MarketDataMetadata` (+ nested `ContractTick`, `CoverageWindow`, `ScheduleVersion`, `NoTradeEvidence`); `M1Exception` codes; `DataAccessDeniedException`.
- Produces:

```java
public enum AcquisitionLifecycle {
  STAGED, DEADLINE, QUALITY_BLOCKED, AUTH_BLOCKED, FAILED,
  PENDING_REVIEW   // refresh-only terminal state (Review Focus: derived from the refresh flow)
}

public record CollectionOutcome(
    AcquisitionLifecycle state,
    String category,        // accepted diagnostic category, or null when STAGED
    String reason,          // sentinel-safe: never contains credentials, secret URLs, cursor values, or row values
    DatasetId datasetId,    // null when nothing was staged
    String canonicalDigest, // null when not staged
    StagingResult staging)  // verbatim D2 result when stage() was called; null otherwise
{}

public final class AcquisitionRunner {
  public AcquisitionRunner(DataAccessGate gate, HistoricalMarketDataProvider provider,
      RawPageArchive archive, AcquisitionCheckpoint checkpoints, DatasetStager stager,
      Path acquisitionRoot, Instant deadline, Clock clock) { ... }

  public CollectionOutcome collect(AcquisitionPlan plan, DatasetId id) { ... }
}
```

`collect` flow (normative ordering):
1. **Entitlement re-check:** `gate.require(new AccessScope(ACQUIRE, plan.planId(), plan.source(), plan.account(), id.value(), null), clock.instant())` — exactly one of datasetId/plannedRange must be present, so collect uses datasetId (the freeze scope used plannedRange). `DataAccessDeniedException` → outcome `AUTH_BLOCKED`, category `DATA_ACCESS_DENIED`, no provider call (REQ-MDC-006).
2. **Plan identity:** load checkpoint for `plan.planId()`. If present and (`requestFingerprint` differs from `plan.requestFingerprint()`) → outcome `FAILED`, category `MD_PLAN_INVALID`, no fetch (AF-MDC-05). If absent → fresh start (no checkpoint is written before the first durable page).
3. **Fetch loop per candidate contract:** a range resumes from its persisted `cursor` and `nextPageOrdinal` (fresh start: `cursor = null`, ordinal 0). `provider.fetch(new MinuteQuery(source, contractId, windowStart, windowEnd, cursor, deadline))`. Before each request, `clock.instant()` past `deadline` → outcome `DEADLINE`, category `MD_DEADLINE`; the checkpoint is preserved as-is (EX-MDC-03/11). Per page: validate status/requestIdentity echo/ticker/returned-window containment; `archive.store(planId, fingerprint, pageId, ...)` — `pageId` is deterministic: `<contractId>-<ordinal>`, ordinal = the range's current 0-based page index (the provenance lineage is what makes the step-6 crash comparison possible; persisting `nextPageOrdinal` is what keeps resumed runs on the same ids) — **then** `checkpoints.save(...)` with the advanced `RangeProgress` (cursor = `page.continuation()`, `nextPageOrdinal` = ordinal+1, `lastDurablePageDigest`, `lastVerifiedKey` = last canonical key, attempts+1) — checkpoint advances only after archive durability (REQ-MDC-014). Continue while `continuation != null` — a short page **with** a continuation is not exhaustion.
4. **Budget:** attempts beyond `plan.attemptBudget()` → outcome `FAILED`, category `MD_BUDGET_DENIED`.
5. **Cursor expiry:** a fetch failure on a request that carried a cursor → one bounded requery of the affected contract's full range from `cursor = null` **and `nextPageOrdinal = 0`** (the replay must reuse the existing lineage IDs `<contractId>-0, -1, …` — retaining the persisted ordinal would stamp the first replay page with a fresh id and corrupt provenance semantics), deduped against already-parsed canonical keys (equal rows collapse), within the same budget and deadline; a second failure → `FAILED`, category `MD_RESPONSE_INVALID`. Never skip unverified ranges (Review Focus #2).
6. **Crash replay:** re-fetched pages go through the same `archive.store` call — the archive enforces `pageId` lineage (Task 4): identical digest → idempotent no-op, equal rows collapse; differing digest for an already-archived `pageId` → `AcquisitionException(MD_ARCHIVE_INVALID)` "reconciliation required", nothing written → outcome `FAILED`, category `MD_ARCHIVE_INVALID`, archive never overwritten (Review Focus #4, EX-MDC-06).
7. **Canonicalize + coverage:** build `MarketDataMetadata` from the plan (contracts → `ContractTick` with BigDecimal tickSize; window → `CoverageWindow`; schedule version/hash → `ScheduleVersion`; declared closures → `NoTradeEvidence`). `MinuteCoverage.assess` → `unknownMinutes > 0` → outcome `QUALITY_BLOCKED`, category `MD_COVERAGE_UNRESOLVED`, nothing staged (EX-MDC-02). Artifact path: `<acquisitionRoot>/artifacts/<planId>/<datasetId>/`; `CanonicalM1.write` returns the digest. `M1Exception(M1_KEY_CONFLICT)` → `QUALITY_BLOCKED`, category `MD_RESPONSE_INVALID` (derived mapping — the accepted list has no conflict category; flagged for reviewer). Warmup: artifact and coverage cover the common window only (Review Focus #1).
8. **Stage:** `stager.stage(id, artifactPath)`. `STAGED` → outcome `STAGED` (digest + coverage). Any other status → outcome `FAILED` carrying the `StagingResult` verbatim (category from the stager; passthrough, no D3 retry — Review Focus #5). D3 never writes `PUBLISHED`/`dataset_current` — it has no database path at all.

- [ ] **Step 1: Write the failing tests**

`AcquisitionRunnerTest` fixtures: `@TempDir Path root`; a scriptable `FakeProvider implements HistoricalMarketDataProvider` (canned pages per `(contractId, cursor)`; records every query; can be programmed to reject stale cursors, serve corrected pages, or throw); a recording `FakeStager implements DatasetStager` (canned `StagingResult` per test); real `EntitlementGate` with `SYNTHETIC` origin verifier (or a recording lambda gate); plans built by a test-local planner fixture or hand-constructed `AcquisitionPlan` with the Task 2 fixture instants. `Clock` is a controllable fake (advances on demand).

```java
void completeCollectionStagesAllCandidates() {
  // 4 candidates, full pages, no gaps
  CollectionOutcome out = runner.collect(plan, datasetId);
  assertEquals(AcquisitionLifecycle.STAGED, out.state());
  assertEquals(1, stager.stageCalls());
  assertEquals(out.canonicalDigest(), stager.lastStaged().digest());
  assertTrue(Files.isDirectory(root.resolve("artifacts").resolve(plan.planId()).resolve(datasetId.value())));
}

void unresolvedCoverageBlocksCompletionAndStaging() {
  // one candidate's pages omit a contiguous minute block
  assertEquals(QUALITY_BLOCKED, out.state());
  assertEquals("MD_COVERAGE_UNRESOLVED", out.category());
  assertEquals(0, stager.stageCalls());
  // checkpoint preserved: load(planId) shows the range as FETCHING, not COMPLETE
}

void artifactCoversCommonWindowOnlyWhenWarmupIsConfigured() {
  // plan with warmup = 4h; pages cover window only
  // assess coverage == window minutes; artifact contains no bar before windowStart
  assertEquals(WARMUP, plan.warmup());            // recorded
  assertEquals(0, barsBeforeWindowStart);          // not fetched, not staged
}

void crashAfterArchiveBeforeCheckpointResumesIdempotently() {
  // fault: checkpoints/plan-1.json.part pre-created as a DIRECTORY -> the first collect
  // throws IOException after page 1 was archived (durability failures propagate as a
  // crash: the runner maps only AcquisitionException/DataAccessDeniedException to outcomes)
  // repair the fault; collect again with the same plan
  // -> provenance exists for the first pageId; the re-fetched digest matches -> idempotent
  //    no-op, checkpoint advances, run completes STAGED, no duplicate canonical bars
}

void multiPageResumeKeepsDistinctPageIds() {
  // window served as 4 pages (ordinals 0-3); crash after page 2 was archived but before
  // its checkpoint save -> the checkpoint still holds nextPageOrdinal = 2 for the contract
  // resume: page 2 is re-fetched, provenance for <contractId>-2 matches -> idempotent no-op;
  //         page 3 is fetched and stored as <contractId>-3 — never reusing -0/-1 ids
  assertEquals(AcquisitionLifecycle.STAGED, out.state());
  // no MD_ARCHIVE_INVALID reconciliation report; archived digests are distinct per page
}

void correctedPageAfterCrashIsReportedWithoutOverwritingArchive() {
  // same crash fault; on resume the FakeProvider serves CORRECTED content for the
  // logical page whose bytes are already archived (different values, same keys)
  assertEquals(FAILED, out.state());
  assertEquals("MD_ARCHIVE_INVALID", out.category());
  // the original archived object still exists byte-for-byte (never overwritten, never
  // quarantined); the corrected page was NOT stored — archive object count unchanged;
  // nothing staged
}

void expiredCursorTriggersBoundedRequeryOfVerifiedRange() {
  // pages 0-1 OK (cursor=A); request with cursor=A -> FakeProvider throws
  // (stale-cursor signal per Review Focus #2)
  // -> runner requeries the affected contract from cursor=null and ordinal 0, dedupes, completes
  assertEquals(STAGED, out.state());
  // replayed pages reuse the <contractId>-0/-1 lineage ids (idempotent no-ops), not fresh ones;
  // artifact has no duplicate canonical key; verified ranges were not skipped
}

void deadlineStopsFetchPreservingCheckpoint() {
  // clock advances past deadline mid-run; window needs more pages
  assertEquals(DEADLINE, out.state());
  assertEquals("MD_DEADLINE", out.category());
  // checkpoint loadable, attempts recorded; FakeProvider recorded NO request after the deadline
}

void entitlementRecheckDeniesResumeBeforeAnyFetch() {
  // gate flips to deny after the plan was frozen
  assertEquals(AUTH_BLOCKED, out.state());
  assertEquals("DATA_ACCESS_DENIED", out.category());
  assertEquals(0, provider.totalCalls());
}

void planIdentityMismatchOnResumeRejectsWithoutFetch() {
  // checkpoint exists for plan A; collect(planB, same datasetId)
  assertEquals(FAILED, out.state());
  assertEquals("MD_PLAN_INVALID", out.category());
  assertEquals(0, provider.totalCalls());
}

void conflictingDuplicateKeyBlocksCompletion() {
  // one page contains the same canonical key twice with different values
  assertEquals(QUALITY_BLOCKED, out.state());
  assertEquals("MD_RESPONSE_INVALID", out.category());   // derived mapping, flagged
  assertEquals(0, stager.stageCalls());
}

void stagerOutcomesPassThroughWithoutPublication() {
  for (StagingResult r : List.of(retryable(...), quarantined(...), rejected(...), unavailable(...))) {
    // FakeStager returns r; collect again
    assertEquals(FAILED, out.state());
    assertEquals(r, out.staging());                       // verbatim, category included
    // no publication: D3 has no DB writes; artifact is only handed to the port
  }
}

void sentinelSafeDiagnostics() {
  // FakeProvider error payload contains: the API-key sentinel, a URL with userinfo,
  // and a bar price sentinel
  // run collect to a FAILED outcome
  // assert: out.reason(), every checkpoint file, every raw-meta file contain
  // none of the three sentinels (AC-MDC-012)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./mvnw -B -pl trading-market-data -am test -Dtest=AcquisitionRunnerTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL — classes do not exist (compilation error).

- [ ] **Step 3: Implement `AcquisitionRunner` + `CollectionOutcome`**

Parse pages with Jackson 3: prices as `BigDecimal` from raw text, `t` epoch-ns via `Math.floorDiv`-style checked conversion, per-row ticker/window validation (REQ-MDC-025). Build `MinuteBar` with `Timeframe.MINUTE_1`, `Quality.COMPLETE` for observed minutes. Durability failures (`IOException` from archive/checkpoint writes) propagate as a crash — the runner maps only `AcquisitionException` and `DataAccessDeniedException` to outcomes; that propagation is what makes the crash-replay tests possible. The runner splits into at most two production classes if it exceeds ~150 lines: keep `AcquisitionRunner` as the orchestrator and extract a package-private `RangeFetchLoop` (page loop + archive/checkpoint ordering) in the same package. Diagnostics discipline: `reason` strings are built from categories, plan ids, contract ids, and instants only — never provider payloads, never cursors, never credentials.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./mvnw -B -pl trading-market-data -am test -Dtest=AcquisitionRunnerTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS.

---

### Task 6: Refresh windows + revision evidence (approval gate)

**Files:**
- Create: `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/RefreshWindow.java`
- Create: `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/RevisionEvidence.java`
- Modify: `trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionRunner.java` (add `refresh` + `approveRefresh`)
- Test: `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/RefreshWindowTest.java`
- Test: `trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/AcquisitionRunnerRefreshTest.java`

**Interfaces:**
- Consumes: Task 5 runner; existing `DatasetStager`, `StagingResult`, `CanonicalM1`, `MinuteCoverage`.
- Produces:

```java
public record RefreshWindow(
    List<PlannedRange> reuseRanges,     // half-open UTC ranges reused from the previous plan
    List<PlannedRange> refetchRanges) { // half-open UTC ranges that must be re-fetched
  public static RefreshWindow forPlan(AcquisitionPlan next, AcquisitionPlan previous,
      Duration overlap) { ... }          // deterministic; pure function
}

public record RevisionEvidence(
    String refreshPlanId,
    String previousPlanId, String previousDatasetId,
    String newPlanId, String newDatasetId,
    String previousLogicalDigest, String newLogicalDigest,
    PlannedRange overlap,               // half-open [start, end)
    int changedKeyCount, String changedKeyDigest,
    String approvalStatus,              // "PENDING_REVIEW" | "APPROVED" | "REJECTED"
    String reviewer,                    // null until decided
    Instant decidedAt) {}               // null until decided

public final class RevisionEvidence {
  public static void write(Path acquisitionRoot, RevisionEvidence evidence) { ... } // atomic
  public static Optional<RevisionEvidence> read(Path acquisitionRoot, String refreshPlanId) { ... }
}

// on AcquisitionRunner:
public CollectionOutcome refresh(AcquisitionPlan previous, AcquisitionPlan next,
    DatasetId newId, Duration overlap) { ... }
public boolean approveRefresh(String refreshPlanId, String reviewer, boolean approve) { ... }
```

Semantics (REQ-MDC-017..019, AC-MDC-009):
- `forPlan`: `refetchRanges` = (a) the overlap region `[next.windowStart, next.windowStart + overlap)` — revalidated against the previous plan's archived pages, plus (b) any part of `next`'s window not covered by `previous.actualCoverage`; `reuseRanges` = the remainder of `next ∩ previous coverage`. Deterministic: same inputs → byte-identical ranges.
- `refresh` with unchanged overlap content → reuse deterministically: no duplicate bars, new logical digest equals the previous one for reused ranges, a new dataset generation is staged via the port under `newId`.
- `refresh` with changed overlap content → write `RevisionEvidence` with `approvalStatus = PENDING_REVIEW` (reviewer/decidedAt null), outcome `PENDING_REVIEW`, **nothing staged**; published rows unchanged.
- `approveRefresh(refreshPlanId, reviewer, approve)` → evidence moves to `APPROVED`/`REJECTED` with reviewer + `clock.instant()` decidedAt; blank reviewer → `IllegalArgumentException`. Only `APPROVED` permits staging a new generation on the subsequent `refresh`/`collect` call; `REJECTED` leaves published rows unchanged.
- Evidence file: `<acquisitionRoot>/revisions/<refreshPlanId>.json`, atomic `.part` + move (same durability rules as Task 4).

- [ ] **Step 1: Write the failing tests**

`RefreshWindowTest` (pure function, fixture plans from Task 2 instants):

```java
void computesDeterministicRanges() {
  RefreshWindow w1 = RefreshWindow.forPlan(next, previous, Duration.ofDays(3));
  RefreshWindow w2 = RefreshWindow.forPlan(next, previous, Duration.ofDays(3));
  assertEquals(w1, w2);
  assertEquals(List.of(new PlannedRange(next.windowStart(),
      next.windowStart().plus(Duration.ofDays(3)))), w1.refetchRanges().subList(0, 1));
  // refetch also covers any uncovered tail; reuse covers next ∩ previous coverage
}
```

`AcquisitionRunnerRefreshTest` (same fixture style as Task 5):

```java
void identicalOverlapReusesWithoutDuplicateBars() {
  // previous collect done; refresh with identical provider content
  assertEquals(STAGED, out.state());
  assertEquals(previousLogicalDigestForReusedRanges, out.canonicalDigest()); // unchanged content
  assertEquals(1, stager.stageCalls());                    // new generation under newId
  // artifact contains no duplicate canonical key
}

void changedOverlapEndsPendingReviewAndStagesNothing() {
  // overlap rows corrected in the provider
  assertEquals(PENDING_REVIEW, out.state());
  assertEquals(0, stager.stageCalls());
  RevisionEvidence ev = RevisionEvidence.read(root, out.planId...).orElseThrow();
  assertEquals("PENDING_REVIEW", ev.approvalStatus());
  assertNull(ev.reviewer());
  assertTrue(ev.changedKeyCount() > 0);
}

void approvalGatePermitsNewGenerationOnlyWhenApproved() {
  runner.approveRefresh(refreshPlanId, "reviewer-1", true);
  // evidence APPROVED + reviewer + decidedAt
  // refresh again -> STAGED, new generation
  // separate fixture: approveRefresh(..., false) -> REJECTED; refresh again -> no new generation
  assertThrows(IllegalArgumentException.class, () -> runner.approveRefresh(id, "", true));
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./mvnw -B -pl trading-market-data -am test -Dtest='RefreshWindowTest,AcquisitionRunnerRefreshTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL — `RefreshWindow`/`RevisionEvidence` do not exist (compilation error).

- [ ] **Step 3: Implement `RefreshWindow`, `RevisionEvidence`, and the runner additions**

`forPlan` is pure arithmetic on UTC instants — no I/O. Evidence writes reuse the Task 4 atomic-write pattern (extract a package-private `AtomicFiles` helper if it keeps both classes ≤ ~150 lines). `approveRefresh` re-reads, verifies the evidence exists and is `PENDING_REVIEW`, and writes the decided state atomically.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./mvnw -B -pl trading-market-data -am test -Dtest='RefreshWindowTest,AcquisitionRunnerRefreshTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS.

---

### Task 7: Full verification, docs, and the single commit

**Files:**
- Modify: `progress.md` (D3 row: replace the S1 draft-plan link with this plan's path; keep status "Draft for review" until the maintainer accepts the milestone)
- Test: (no new tests — verification of everything above)

**Interfaces:**
- Consumes: all of Tasks 1–6.
- Produces: one commit containing the whole D3 feature.

- [ ] **Step 1: Format**

Run: `./mvnw spotless:apply`
Expected: no output changes required beyond formatting; re-run `git diff --stat` to confirm only intended files changed.

- [ ] **Step 2: Full verify**

Run: `./mvnw -B verify`
Expected: BUILD SUCCESS — formatting check, Error Prone compilation, all tests (including the existing Testcontainers `TimescaleM1StagerTest`, which requires a running Docker daemon), ArchUnit rules, and the aggregate JaCoCo line-coverage gate (≥ 0.80) in `trading-app`.

- [ ] **Step 3: Offline smoke test (CLI startup / replay regression)**

Run: `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: BUILD SUCCESS with the network namespace disabled (REQ-MDC-023: offline preservation of the replay path).

- [ ] **Step 4: Update `progress.md`**

Replace the D3 row's plan link `docs/superpowers/plans/2026-12-18-timescaledb-d3-resumable-collection.md` with `docs/superpowers/plans/2026-12-19-timescaledb-d3-resumable-collection.md`.

- [ ] **Step 5: The single commit**

Commit ONLY the task files by path (the maintainer's already-staged spec file and `prompt.md` modification stay untouched — do not `git add .`):

```bash
git add trading-core/src/main/java/com/melg/trading/core/marketdata/AcquisitionPlan.java \
        trading-core/src/main/java/com/melg/trading/core/marketdata/HistoricalMarketDataProvider.java \
        trading-core/src/main/java/com/melg/trading/core/marketdata/RawPage.java \
        trading-core/src/main/java/com/melg/trading/core/marketdata/AcquisitionException.java \
        trading-core/src/test/java/com/melg/trading/core/marketdata/AcquisitionContractsTest.java \
        trading-app/src/test/java/com/melg/trading/app/ArchitectureTest.java \
        trading-app/pom.xml \
        trading-app/src/main/java/com/melg/trading/app/marketdata/PacedRequests.java \
        trading-app/src/main/java/com/melg/trading/app/marketdata/MassiveHistoricalProvider.java \
        trading-app/src/test/java/com/melg/trading/app/marketdata/StubMarketDataServer.java \
        trading-app/src/test/java/com/melg/trading/app/marketdata/PacedRequestsTest.java \
        trading-app/src/test/java/com/melg/trading/app/marketdata/MassiveHistoricalProviderTest.java \
        trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/ \
        trading-market-data/src/test/java/com/melg/trading/marketdata/acquisition/ \
        docs/superpowers/plans/2026-12-19-timescaledb-d3-resumable-collection.md \
        progress.md
git commit -m "feat: D3 resumable four-product collection with durable archive and checkpoints

Freeze a deterministic >=2-month common window behind the 8h15m embargo,
collect NQ/ES/YM/GC M1 through paced transport against a fixed Massive
origin (test stub only), archive raw pages with redacted provenance,
checkpoint after durability, resume from the last verified page with
bounded cursor requery, gate refresh corrections behind revision
approval, and hand off to the D2 staging port without publication."
```

Expected: one commit; `git status` shows only the maintainer's pre-existing staged/modified entries remaining.

---

## Derived decisions flagged for review

These are plan decisions where the spec is silent or ambiguous; each is pinned by a test as noted in Review Focus:

1. **Warmup is recorded, not fetched** by D3 (Review Focus #1; Task 5 `artifactCoversCommonWindowOnlyWhenWarmupIsConfigured`).
2. **Cursor expiry signal** = provider rejects a stale cursor with a non-200 error payload; runner responds with one bounded requery per affected contract (Review Focus #2; Tasks 3+5).
3. **Second writer** waits at most 2 s on the history lock, then `MD_BUDGET_DENIED` (Review Focus #3; Task 3).
4. **Conflict categories:** `M1_KEY_CONFLICT` → `MD_RESPONSE_INVALID` (QUALITY_BLOCKED); corrected-content-after-crash → `MD_ARCHIVE_INVALID` (FAILED, reconciliation report, archive immutable) (Task 5).
5. **`PENDING_REVIEW`** added to `AcquisitionLifecycle` as the refresh-only terminal state, encoding the spec's "ends in PENDING_REVIEW" behavior (Task 6).
6. **Wire shapes** in the File Structure section are a stub/parser-internal contract; behavior is pinned by tests, field names may be adjusted without spec impact.
7. **Planner identity inputs:** `planId = "plan-" + fingerprint[0:16]`, fingerprint over window + candidate ids + schedule version/hash (Task 2).