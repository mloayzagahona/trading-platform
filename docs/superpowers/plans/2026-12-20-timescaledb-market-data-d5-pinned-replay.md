# D5 pinned CSV and TimescaleDB replay Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Prove that the same authorized synthetic market data produces equivalent pinned CSV and TimescaleDB research replays, and reconcile the derivative CSV pointer without changing DB authority or offline replay.

**Architecture:** Reuse the D4 repository and handle contracts. Derive CSV snapshots with the existing Java reference components, replay one lossless event sequence in UTC, and run strict TA4J analysis separately from inspection. The application composes explicit adapters and reconciles the CSV pointer through a separate post-commit entry point.

**Tech Stack:** Java 25, Maven Wrapper, JUnit 6, Jackson 3, TA4J 0.30.1, pinned TimescaleDB Testcontainers, Spotless with Google Java Format, Error Prone, ArchUnit, and JaCoCo.

**Spec:** [SPEC-MDR-001 v0.2 candidate](../specs/2026-12-20-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md) and [architecture decisions D5-D01–D5-D10](../specs/2026-12-20-timescaledb-market-data-d5-pinned-replay-architecture-draft.md). Proposed implementation choices below require approval with this plan. This plan replaces the [December 19 task breakdown](2026-12-19-timescaledb-market-data-d5-pinned-replay.md) for this candidate. Do not change the tracker or either spec until the maintainer approves the plan.

## Global Constraints

- Local `BACKTEST`, trusted synthetic fixtures only. No licensed access, provider calls, orders, or live behavior. No new public CLI or configuration namespace.
- D4 owns DB publication and D6 owns revocation and purge. Do not change migrations, D4 publication, P1 aggregation, orders, or fills. No OpenSpec change.
- Authorize the exact scope for `REPLAY` before reading and for `STORE` before writing. The entitlement decision instant is independent of replay time. Never select a fallback.
- Use UTC instants for deterministic replay. Only operator display uses `America/New_York` with the effective offset. Repository starts are `[from,to)`; delivered closes and effective rolls are `(start,end]`.
- Preserve `M1`, `M5`, `M15`, `M30`, `H1`, `H4`, `D1`, and `W1`, exact OHLCV, actual timestamps, coverage, quality, eligibility, and null optional sums. P1 must still reject `30m` and `1w`.
- Report sanitized failure categories. Do not expose credentials, raw URLs, filesystem paths, SQL types, protected values, or unsanitized causes. No latency gate is defined for D5.
- Follow the [coding guidelines](../../code-guidelines.md). Keep core JDK-only, TA4J in analysis, and Spring and JDBC in app. Prefer classes of about 150 lines and explicit constructor injection. Use imports and simple names in Java bodies, signatures, and declarations. Clean up qualified names and obsolete imports in files already touched when unambiguous. No repository-wide cleanup.
- Work test-first in an isolated checkout. No task commits. Create one unpublished implementation commit after the focused checks and formatter, before the final reactor and offline acceptance checks. The final gates must pass on the delivered commit.

## Review Focus

1. A visible grant covers the run but not its required warmup. Deny before a protected range query (`deniedWarmupDoesNotReadRows`, Task 4).
2. A valid-looking partition is a symlink outside its generation. Reject before opening its content (`rejectsSymlinkedPartition`, Task 1).
3. Pinned bars from a stream that fails during traversal cannot become a successful partial run. Close opened streams and the handle (`traversalFaultClosesRun`, Task 4).
4. The current group has an evidenced empty correlation bucket and a prior valid price. Report the correlation unavailable (`doesNotReusePriorFrameAfterEmptyBucket`, Task 2).
5. DB can advance between attempts. A stale retry must not replace a newer derivative pointer (`staleRetryKeepsNewerBinding`, Task 5).

---

## Scope and file map

Keep one plan and one implementation commit. The pin and replay tasks are independently testable, but real parity depends on the behavior of both. Reconciliation is independently testable after the CSV reader exists. It does not depend on replay or parity.

| Task | Depends on | Ownership |
|---|---|---|
| 1. CSV pin | D4 | `trading-market-data` verifies files and derives pinned bars. Reuse the core SPI. |
| 2. Causal delivery | D4 | `trading-core` defines the lossless event. `trading-backtesting` orders events and chooses causal inputs. |
| 3. Exact TA4J | D4 | `trading-analysis` owns one closed-bar series per active contract and frame. |
| 4. Research entry and parity | 1–3 | `trading-app` owns selection, access, resource lifetime, and comparison. |
| 5. Reconciliation | 1 | `trading-app` verifies committed DB evidence and authorization. `trading-market-data` replaces the CSV pointer. |

Use one lossless `ResearchSnapshot` instead of pairing `MarketSnapshot` with a second trace. D5 uses the existing `MarketFrame` enum throughout; `Timeframe` and the P1 allowlist stay untouched. This simplifies the proposed projection in D5-D06 without dropping an identity. Keep the internal research runner out of Spring component scanning. Compose it explicitly with the existing D4 reader when the host requests research. Keep reconciliation separate from the publisher because a failed CSV write cannot undo the DB commit.

**Run convention.** `focus module TestA,TestB` below means the root command `./mvnw -B -pl "$module" -am -Dtest="$tests" -Dsurefire.failIfNoSpecifiedTests=false test` with the stated module and comma-separated test classes. For red, accept a missing new API only on the first test. Add its signature, then see the expected behavior fail before filling in the body. For green, require `BUILD SUCCESS` with the named tests executed. Iterate one behavior at a time. Existing preservation checks must stay green.

## Implementation tasks

### Task 1: Pin the verified CSV generation

**Files:** Create `trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CanonicalCsvSnapshotRepository.java`, `CsvSnapshotManifest.java`, `CsvSnapshotMaterializer.java`, `CsvSnapshotHandle.java`, and `CsvSnapshotMetadata.java` in that package. Modify `trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CanonicalM1.java` only for shared no-follow artifact validation and the touched return type import, if needed. Test `trading-market-data/src/test/java/com/melg/trading/marketdata/dataset/CanonicalCsvSnapshotRepositoryTest.java` and the existing `CanonicalM1Test.java` beside it.

**Interfaces:**

- Consumes `SnapshotRepository.openCurrent(String)`, `SnapshotRepository.open(DatasetId)`, `SnapshotHandle.find(String, MarketFrame, Instant, Instant)`, `CanonicalM1.open(Path, MarketDataMetadata)`, `CalendarBucketMapper.map(MarketDataMetadata, List<CalendarDefinition>, Map<String, PlannedRange>, Instant)`, `ReferenceCandleReducer.reduce(BucketMapping, Stream<MinuteBar>)`, `CausalRollSelector.select(RollPolicy, List<CalendarDefinition>, List<ReducedBucket>, Instant)`, and `RollEligibilityProjector.project(List<ReducedBucket>, List<RollDecision>)`.
- Produces `CanonicalCsvSnapshotRepository(Path root, Consumer<String> authorizeProfile, Function<DatasetId, Inputs> authorizeDataset) implements SnapshotRepository`. Both callbacks run before the corresponding file metadata or content access. The dataset callback returns verified trusted `Inputs` only after the grant. `Inputs(String profileId, MarketDataMetadata marketData, List<CalendarDefinition> calendars, RollPolicy policy, Instant closedThrough, PlannedRange coveredRange, Rights rights)` is a nested immutable record. `CsvSnapshotMaterializer.materialize(DatasetId, Inputs, CsvSnapshotManifest, List<MinuteBar>) -> SnapshotHandle` stays package-private.
- Produces `openVerified(DatasetId) -> VerifiedGeneration` for reconciliation only. `VerifiedGeneration(SnapshotHandle handle, String manifestDigest, Optional<DbBinding> database)` owns the handle and implements `AutoCloseable`. `DbBinding(DatasetId datasetId, String contentDigest)` is a nested record on the repository. A plain `open` transfers handle ownership. No path is returned.

- [x] **Write failing tests through the repository.** Prepare the fixture with `CanonicalM1.write` and literal frozen inputs. Use 2026-12-18 UTC and write one regular partition plus a different-month partition to catch verification beyond the first query.

  ```java
  // pinsAcrossPointerMove: old handle open before replacing current with secondId
  assertEquals(firstId, old.id());
  assertEquals(secondId, repository.openCurrent(profile).id());
  assertEquals(firstId, repository.open(firstId).id());
  // readsStartInclusiveEndExclusive: real CSV row starts at 14:30, 14:31, 14:32 UTC
  assertEquals(List.of(t1430, t1431), starts(pin.find("ESZ6", M1, t1430, t1432)));
  assertEquals(0, new BigDecimal("20000.25").compareTo(firstClose(pin)));
  // rejectsTamperedPartitionBeforeOpen: modify the later declared partition before pinning
  assertEquals("MD_SNAPSHOT_CORRUPT", assertThrows(SnapshotException.class,
      () -> repository.open(firstId)).category());
  // rejectsSymlinkedPartition: replace a declared partition with a link to identical external bytes
  assertEquals("MD_SNAPSHOT_CORRUPT", assertThrows(SnapshotException.class,
      () -> repository.open(firstId)).category());
  ```

  In `rejectsDeniedScopeBeforeFileAccess`, use an invalid pointer and generation manifest: denial must win over the I/O error. Add `readsMaterializedFramesAndEvidence` for all eight frame labels, one verified empty M1, null optional sums, and immutable metadata. In `openPinDoesNotRereadFiles`, delete fixture files after the pin opens and still read its original rows. Close every opened pin and stream in the tests. Reject range queries after handle close with `MD_RANGE_INVALID`.

- [x] **Run red.** `focus trading-market-data CanonicalCsvSnapshotRepositoryTest`. Close the first cycle when a valid fixture opens and a pointer move does not change its pin. Repeat red/green for each failure case.
- [x] **Implement manifest verification.** Use `<root>/profiles/<profileId>/current.json` and `<root>/snapshots/<datasetId>/snapshot.json`. Pointer fields: `schemaVersion`, `datasetId`, and `manifestDigest`. Manifest fields: `schemaVersion`, `profileId`, `datasetId`, `canonicalManifestDigest`, `m1LogicalDigest`, `metadataDigest`, `calendars` (root to calendar digest), `policyDigest`, `rightsReference`, `coverageStart`, `coverageEnd`, `closedThrough`, and optional `database` (`datasetId`, `contentDigest`). Use `schemaVersion` `1` for both D5 JSON records. Keep `m1/manifest.json` and its D2 artifact format unchanged. Resolve only safe single-component profile and dataset IDs. Reject symlinks in the generation and in the referenced artifact path components before opening partition content. Use the canonical reader for hashes, parsing, and logical verification. Compare declared coverage, metadata, calendars, policy, and rights with trusted `Inputs`. Check trusted coverage for the entire artifact before opening the M1 files. Current opens resolve once and compare the pointer's manifest digest. Explicit opens do not read current. Sanitize failures at the repository boundary.
- [x] **Implement materialization.** Use D4 mapping, reduction, roll selection, and projection for the seven aggregate frames. `ReferenceCandleReducer.reduce` skips M1. Build M1 summaries and bars using its mapping and exact staging rows, with the same M1 quality, coverage, and eligibility reason precedence as the [controlled D4 read](../../../trading-app/src/main/resources/db/marketdata/V006__snapshot_publication.sql#L677). Keep evidenced empty summaries without a price row. Build `SnapshotMetadata` with verified CSV identities, source and rights fields, and derived summaries. Leave DB-only lineage fields absent instead of borrowing DB identities. Pin immutable indexed rows by contract, frame, and start. No second aggregate artifact or reread after opening.
- [x] **Run green.** `focus trading-market-data CanonicalCsvSnapshotRepositoryTest,CanonicalM1Test,CalendarBucketMapperTest,ReferenceCandleReducerTest,CausalRollSelectorTest,RollEligibilityProjectorTest`. Record the test names and result. Do not commit.

### Task 2: Deliver lossless groups and causal strict inputs

**Files:** Create `trading-core/src/main/java/com/melg/trading/core/marketdata/ResearchSnapshot.java` and `ResearchReplaySink.java`; create `trading-backtesting/src/main/java/com/melg/trading/backtesting/PinnedSnapshotReplay.java`, `PinnedReplayBars.java`, and `ReplayRollState.java`. Test `trading-backtesting/src/test/java/com/melg/trading/backtesting/PinnedSnapshotReplayTest.java`. Do not change the P1 coordinator or `Timeframe`.

**Interfaces:**

- Produces `ResearchSnapshot(Instant watermark, Instant asOf, List<SnapshotBar> bars)`. `ResearchReplaySink` has `onRoll(RollDecision roll)`, `onReset(RootSeed seed)`, `onSnapshot(ResearchSnapshot group)`, and `onStrict(Instant asOf, List<StrictInput> inputs)`. The nested records are `RootSeed(String root, Optional<String> contractId, Instant asOf, List<SnapshotBar> bars)` and `StrictInput(String root, MarketFrame frame, Optional<SnapshotBar> bar)`. `onReset` is private to the replay/analysis composition; inspection does not receive seed bars.
- Produces `PinnedSnapshotReplay.replay(SnapshotHandle pin, ReplayRange range, Instant warmupFrom, Map<MarketFrame, Integer> warmupBars, PlannedRange authorizedCoverage, ResearchReplaySink sink) -> void`. `warmupFrom` and per-frame counts are frozen run settings. The pin remains caller-owned. `PinnedReplayBars.load(SnapshotHandle, ReplayRange, Instant, PlannedRange) -> List<SnapshotBar>` owns the streams. `ReplayRollState` owns active root bindings and selects seeds and strict inputs.

- [x] **Write failing event tests.** Use literals or D4-shaped records. Record callbacks in one ordered list, including reset and strict evaluation. Reorder input roots and contract streams before replay so sorted output is not accidental.

  ```java
  // groupsSameWatermark: ES and NQ close at 14:35Z; rolls for both take effect then
  assertEquals(List.of("roll:ES", "reset:ES", "roll:NQ", "reset:NQ",
      "group:ESZ6,NQZ6", "strict"), callsAt1435);
  // respectsCloseBoundsAndBootstraps: range (14:31Z, 14:35Z]
  assertEquals(List.of(t1435), deliveredCloseTimes); // bucket starts at 14:30Z
  assertEquals(List.of(t1433, t1435), deliveredRollTimes); // 14:33Z has no closes
  assertEquals("ESZ6", bootstrap.contractId().orElseThrow());
  // doesNotReusePriorFrameAfterEmptyBucket: newer expected M5 bucket is verified no-trade
  assertTrue(strictInput("ES", M5, atEmptyClose).bar().isEmpty());
  // rollSeedsOnlyTheSuccessor: ESU6 ended at the roll, ESZ6 has earlier complete rows
  assertEquals(List.of(successorBeforeRoll), seedAtRoll.bars());
  assertTrue(strictInput("ES", W1, atPartialWeekClose).bar().isEmpty());
  assertEquals(completeSuccessorWeek, strictInput("ES", W1, nextWeekClose).bar().orElseThrow());
  ```

  Add `inspectsQualityWithoutPublishingIneligibleBars` with `COMPLETE`, `TRUNCATED`, `PARTIAL_RANGE`, `UNKNOWN_GAP`, `INVALID`, and roll-ineligible rows. Assert all available rows appear in the lossless group and only the active eligible close becomes strict. Test unavailable roll evidence, a short seed, and a close just after `end` that cannot fill a correlation earlier. Include same-contract decisions that do not reset price state. Inject a throwing sink into a run with open/read resources and assert closure, no accepted result, and that the caller still owns its pin.

- [x] **Run red.** `focus trading-backtesting PinnedSnapshotReplayTest`.
- [x] **Implement read and delivery.** Determine required per-series start keys from the pinned bucket summaries and warmup setting. Include crossing buckets and at-start bootstrap history. Validate all needed read bounds against trusted coverage before the first `find`. For this local bounded POC, read one stream at a time and retain the fetched rows once for chronological delivery and seed lookup. Do not open a JDBC cursor per frame concurrently or emit a prefix if traversal already failed during loading. Order by logical instant, rolls before one close group, then root for roll ties and product, contract ID, nominal frame duration, and start for bar ties. D4 `availability()` is `actualEnd`; never use retrieval time. Roll-only instants still deliver. Pass evidenced empty buckets through pinned metadata, not synthetic candles.
- [x] **Implement strict selection.** Bootstrap with the last decision effective at or before `start` without emitting it. On a changed or unavailable binding, reset that root before the group. Send only eligible or `COMPLETE` and `INACTIVE_CONTRACT` same-successor seed bars to the private adapter, with closes `<= start` at bootstrap and `< roll.effectiveTime()` on a switch. Do not publish seeds as strict results. For each configured frame, use the latest expected bucket end at or before the watermark. A missing price, unclosed bucket, wrong contract, ineligible row, or unavailable binding produces explicit absence instead of looking back for a substitute. Keep unaffected roots running. D4 eligibility still gates W1 after the switch.
- [x] **Run green.** `focus trading-backtesting PinnedSnapshotReplayTest,ReplayCoordinatorTest`. Do not commit.

### Task 3: Adapt exact closed inputs to TA4J

**Files:** Create `trading-analysis/src/main/java/com/melg/trading/analysis/replay/ClosedTa4jSeries.java` and `ResearchAnalysis.java` in the same package. Modify `trading-analysis/pom.xml` to make the existing `ta4j-core` dependency available in production analysis. Test `trading-analysis/src/test/java/com/melg/trading/analysis/replay/ClosedTa4jSeriesTest.java` and `trading-analysis/src/test/java/com/melg/trading/analysis/replay/ResearchAnalysisTest.java`.

**Interfaces:**

- Produces `ClosedTa4jSeries(String contractId, MarketFrame frame)`, `append(SnapshotBar bar, Instant asOf) -> int`, and package-private `seed(SnapshotBar bar, Instant asOf) -> int`, `bar(int index) -> Bar`, and `averageClose(int period, int index) -> BigDecimal`. `append` and `seed` share exact conversion and ordering checks, not eligibility rules. Keep TA4J types inside analysis.
- Produces `ResearchAnalysis(Map<MarketFrame, Rule> rules)`, `reset(RootSeed seed) -> void`, and `accept(Instant asOf, List<StrictInput> inputs) -> List<Value>`. Nested records: `Rule(int warmupBars, int smaPeriod)` and `Value(String root, Optional<String> contractId, MarketFrame frame, Instant asOf, Optional<Sample> sample)`, with `Sample(int index, BigDecimal sma)`. Require `smaPeriod > 0` and `warmupBars >= smaPeriod - 1`. Private seed readiness counts precede current groups. Insufficient initial history emits no value; later valid closes can build enough history without publishing prior signals. Append only a new close, never reappend a correlation's existing index. Do not reuse an old value in place of an unavailable strict input.

- [x] **Write failing adapter and reset tests.** Use the pinned TA4J compatibility fixture prices. Exercise actual period separately from frame identity.

  ```java
  // usesActualTimesAndExactValues: complete short D1 session, 14:30Z to 16:00Z
  assertEquals(0, dailySeries.append(shortD1, t1600));
  assertEquals(0, new BigDecimal("20000.25").compareTo(dailySeries.averageClose(1, 0)));
  assertEquals(t1430, dailySeries.bar(0).getBeginTime());
  assertEquals(t1600, dailySeries.bar(0).getEndTime());
  assertEquals(Duration.ofMinutes(90), dailySeries.bar(0).getTimePeriod());
  // rejectsInvalidAppendWithoutAdvancing: after one valid bar
  assertThrows(SnapshotException.class, () -> series.append(wrongFrame, t1600));
  assertThrows(SnapshotException.class, () -> series.append(duplicate, t1600));
  assertThrows(SnapshotException.class, () -> series.append(nextEligible, beforeNextClose));
  assertThrows(SnapshotException.class, () -> series.append(changesAtPrecision34, t1601));
  assertEquals(1, series.append(nextEligible, t1601));
  // resetDoesNotMixPrices: successor private seed 20000.00, first strict close 20000.25
  assertEquals(0, new BigDecimal("20000.125").compareTo(firstAfterRoll.sma()));
  assertEquals(1, firstAfterRoll.index());
  ```

  Use `12345678901234567890123456789012345` as the value-changing case under `MathContext(34, HALF_EVEN)`. Reject out-of-order, different-contract, and non-strict appends without changing the index. Assert the unavailable `Value` contains no `Sample` after a roll with insufficient warmup and after an unavailable correlation. Verify a second root keeps its series.

- [x] **Run red.** `focus trading-analysis ClosedTa4jSeriesTest,ResearchAnalysisTest`.
- [x] **Implement exact input and frozen calculation.** Use `DecimalNumFactory.getInstance(new MathContext(34, HALF_EVEN))` with `BaseBarSeriesBuilder.withNumFactory`. Compare every converted OHLCV value with the source using `BigDecimal.compareTo` before mutating the series. Use actual `Duration.between(bar.start(), bar.availability())` and actual end. Forbid non-increasing ends, early availability, frame/contract mismatches, and ineligible appends. Private seed may accept only the additional D5-D05 reason from Task 2. Use TA4J `SMAIndicator` under the per-run rule and fixed numeric policy. Do not change the global TA4J default.
- [x] **Run green.** `focus trading-analysis ClosedTa4jSeriesTest,ResearchAnalysisTest,Ta4jCompatibilityTest`. Do not commit.

### Task 4: Compose explicit runs and prove parity

**Files:** Create `trading-app/src/main/java/com/melg/trading/app/marketdata/ResearchReplayRunner.java`, `ResearchReplayResult.java`, `ResearchRunTrace.java`, and `ResearchReplayParity.java` in the same package. Test `trading-app/src/test/java/com/melg/trading/app/marketdata/ResearchReplayRunnerTest.java` and `trading-app/src/test/java/com/melg/trading/app/marketdata/ResearchReplayParityTest.java`. Place `D5SyntheticSnapshots.java` in that test package. Extend `trading-app/src/test/java/com/melg/trading/app/MarketDataPropertiesTest.java` and `trading-app/src/test/java/com/melg/trading/app/DatabaseProfileStartupTest.java` for the P1 and offline probe cases. Keep the existing `SyntheticReplayTest.java` fresh-JVM smoke. Reuse `D4DatabaseFixture` and the staged/publish path exercised by `TimescaleSnapshotRepositoryTest`. Reuse a focused test helper; avoid hoisting that test class's private scenario state wholesale.

**Interfaces:**

- Produces `ResearchReplayRunner(Map<Store, Supplier<SnapshotRepository>> stores, BiFunction<Store, DatasetId, PlannedRange> trustedCoverage, PinnedSnapshotReplay replay)`. `Store` is `CSV` or `TIMESCALEDB`. A sealed `Pin` has `Current(String profileId)` and `Explicit(DatasetId datasetId)`. `Request(Store store, Pin pin, ReplayRange range, Instant warmupFrom, Map<MarketFrame, Rule> rules)` freezes settings. `run(Request request, Inspector inspector) -> ResearchReplayResult` owns the selected handle. The nested `Inspector` receives `onRoll(RollDecision)` and `onSnapshot(ResearchSnapshot)` only. The composition drives analysis reset and strict evaluation. Use `SnapshotAccess.requireProfile` and `requireDataset(REPLAY, id)` for the CSV callbacks with host-provided `Inputs`. Use `TimescaleSnapshotRepository` as the DB adapter, not raw JDBC.
- Produces `ResearchReplayResult(String m1LogicalDigest, ResearchRunTrace trace, List<Value> values)`. `ResearchRunTrace(RunIdentity identity, List<Event> events, List<BucketSummary> finalizedEmptyBuckets)` records frozen semantics, ordered events, and finalized empty buckets. Nested `Event` variants: `Roll(RollDecision)`, `Group(ResearchSnapshot)`, and `Strict(Instant asOf, List<StrictInput>)`. `RunIdentity` includes range, warmup start, rules, source, semantic rights scope, per-root calendar identities, and roll-policy digest. `ResearchReplayParity.requireMatch(ResearchReplayResult csv, ResearchReplayResult db) -> void` and `requireSameFinalizedPrefix(ResearchReplayResult earlier, ResearchReplayResult appended) -> void` throw `SnapshotException` with `MD_PARITY_MISMATCH` on differences. Prefix runs request the same range ending on the previously finalized boundary. Call `run` independently for each input rather than comparing store-specific repositories directly.

- [x] **Write failing runner, parity, and compatibility tests.** Build the DB and CSV fixtures from the same synthetic canonical M1 artifact and dated calendars. Include ES and NQ, a successor roll, and an evidenced empty bucket. Use the existing calendar test's Sunday session from `2026-12-13T23:00:00Z` to `2026-12-14T03:00:00Z`. Pin `tExpectedH4` to that end, not a value calculated by either replay adapter. Publish with the real D4 writer, open with the D4 reader, and give CSV a different physical generation ID.

  ```java
  // csvAndDbMatchAtNormalEntryPoint: equal nonempty semantic events and values
  assertEquals(csv.m1LogicalDigest(), db.m1LogicalDigest());
  assertEquals(tExpectedH4, firstH4End(csv));
  assertEquals(tExpectedH4, firstH4End(db));
  assertDoesNotThrow(() -> parity.requireMatch(csv, db));
  // mutationRejectsParity: one independent mutation per parameterized case
  assertEquals("MD_PARITY_MISMATCH", assertThrows(SnapshotException.class,
      () -> parity.requireMatch(csv, changedDb)).category());
  // appendedRowsPreserveFinalizedPrefix: compare the same range twice
  assertNotEquals(earlier.m1LogicalDigest(), appended.m1LogicalDigest());
  assertDoesNotThrow(() -> parity.requireSameFinalizedPrefix(earlier, appended));
  // deniedWarmupDoesNotReadRows: protected coverage starts at 14:31Z; warmup needs 14:30Z
  assertEquals("DATA_ACCESS_DENIED", assertThrows(SnapshotException.class,
      () -> runner.run(warmupRequest, inspector)).category());
  assertEquals(0, protectedRangeQueryCount.get());
  ```

  Mutate H4 end by one minute, exact price by one tick, tied event order, finalized empty coverage, eligibility, strict availability, `null` to zero, logical M1 digest, or one TA4J sample. Each must fail independently. For availability, remove the strict input from one evaluation without removing its inspected close. Equivalent decimal scales and different physical IDs must pass. Assert the real matched trace has the expected roll and a numeric sample, not only equality between two empty results. Inject a real adapter traversal error through a counting JDBC boundary for `traversalFaultClosesRun`. Require no result and all cursors and the handle closed. In `chosenStoreNeverFallsBack`, a failed CSV must leave DB connections at zero and a failed DB must leave the CSV supplier uncalled. Check unpublished and denied opens with the D4 contract tests. For an expired grant, set the authorization clock to its exclusive expiry and select an earlier replay date. Require `DATA_ACCESS_DENIED` before reading generation metadata. Add `30m` and `1w` rejection cases to `MarketDataPropertiesTest`. In `DatabaseProfileStartupTest.offlineReplayDoesNotCreateOrConnectToDatabase`, keep the existing zero creation and connection assertions for P0 and P1. Register a test-only `HistoricalMarketDataProvider` with a call counter and assert zero calls for both profiles. Keep the fresh-JVM replay's exact output assertion.

- [x] **Run red.** `focus trading-app ResearchReplayRunnerTest,ResearchReplayParityTest`. Existing offline/P1 tests are preservation checks, not expected-red tests.
- [x] **Implement internal composition.** Open exactly the named repository and pin; only `.get()` the selected supplier. Current adapters perform profile then dataset authorization before reading metadata, explicit opens skip the pointer. The D1 dataset scope has a dataset ID or a planned range, never both; check the bound dataset coverage from trusted host inputs separately. Reject a narrow/expired grant rather than clamping preflight, replay, or warmup. Read entitlement time from the access clock, never from `ReplayRange`. For each group, complete inspection before calling strict analysis. Use try-with-resources for the handle. Return a result only after the run and close succeed. Preserve typed safe failures, map raw adapter and observer failures at this boundary, and do not initialize the runner in the offline path.
- [x] **Implement semantic comparisons.** Compare normalized typed values rather than `toString` or DB `contentDigest`. Compare canonical M1, ordered logical trace, and TA4J output independently. Normalize each decimal value without rounding; keep null distinct. Retain actual ends and availability, coverage and quality, empty summaries within finalized coverage, and roll/root eligibility and unavailability. Retain semantic roll decision references and strip raw evidence locators and physical IDs. Include the requested range, semantic fixture and scope, calendar/policy identity, warmup rules, and numeric policy. Do not include append-dependent coverage outside the finalized prefix. Require a completed run on both sides and compare only trace and values for the same finalized prefix.
- [x] **Run green.** `focus trading-app ResearchReplayRunnerTest,ResearchReplayParityTest,TimescaleSnapshotRepositoryTest,MarketDataPropertiesTest,DatabaseProfileStartupTest,SyntheticReplayTest`. Confirm the real pinned TimescaleDB scenarios executed. Do not commit.

### Task 5: Reconcile the derivative pointer after commit

**Files:** Create `trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/DerivativeCsvPointer.java` and `trading-app/src/main/java/com/melg/trading/app/marketdata/CsvPointerReconciler.java`. Test `trading-market-data/src/test/java/com/melg/trading/marketdata/dataset/DerivativeCsvPointerTest.java` and `trading-app/src/test/java/com/melg/trading/app/marketdata/CsvPointerReconcilerTest.java`. Reuse Task 1's pointer codec. Do not modify `TimescaleSnapshotPublisher` or the DB schema.

**Interfaces:**

- Produces `DerivativeCsvPointer(Path root)` and `replace(String profileId, DatasetId csvTargetId, String manifestDigest) -> boolean`. `true` means the pointer changed; `false` means identical binding. `replace` uses only a verified target supplied by the reconciler and makes no policy decision.
- Produces `CsvPointerReconciler(SnapshotRepository db, CanonicalCsvSnapshotRepository csv, DerivativeCsvPointer pointer, StoreAuthorization authorizeStore)` and `reconcile(String profileId, DatasetId committedDbId, String expectedEvidence, DatasetId csvTargetId) -> Outcome`. `StoreAuthorization.require(String profileId, DatasetId csvTargetId) -> void` is a nested functional interface. `Outcome` is `UPDATED` or `ALREADY_CURRENT`. Missing, stale, denied, or failed is an explicit `SnapshotException`, not success. The trusted composition binds `STORE` to synthetic origin, source, account, target profile, and full dataset coverage.

- [x] **Write failing reconciliation and filesystem tests.** With the real D4 fixture, publish DB generation A before reconciling and prepare bound CSV target A without moving its pointer. Independently deny DB profile read, DB dataset read, CSV target read, and CSV pointer write. Measure each protected boundary before and after its denial.

  ```java
  // committedEvidencePublishesOnlyTheDerivative
  assertEquals(UPDATED, reconciler.reconcile(profile, dbA, evidenceA, csvA));
  assertEquals(ALREADY_CURRENT, reconciler.reconcile(profile, dbA, evidenceA, csvA));
  assertEquals(csvA, currentCsvId());
  assertEquals(dbA, currentDbId());
  // staleRetryKeepsNewerBinding: publish and reconcile B, then retry A
  assertEquals("MD_PUBLICATION_CONFLICT", assertThrows(SnapshotException.class,
      () -> reconciler.reconcile(profile, dbA, evidenceA, csvA)).category());
  assertEquals(csvB, currentCsvId());
  assertEquals(dbB, currentDbId());
  // replayOnlyCannotPublish: DB B is current, CSV A is current, STORE for B is denied
  assertEquals("DATA_ACCESS_DENIED", assertThrows(SnapshotException.class,
      () -> reconciler.reconcile(profile, dbB, evidenceB, csvB)).category());
  assertArrayEquals(pointerBefore, pointerAfter);
  ```

  Add `missingCommitOrMismatchedBindingNeverWrites`, covering missing/unpublished DB, mismatched DB evidence digest, changed CSV logical M1, policy, calendar, or rights binding. In `readersSeeOnlyCompletePointerStates`, hold a writer at the replacement boundary while another thread reads; observe the complete old pointer before rename and complete new pointer afterwards. Inject a failure before replacement and assert the old pointer bytes remain. Simulate lost acknowledgement by repeating a completed update; no second replacement is needed. Check sanitized fault output and unchanged DB state. Use local filesystem faults or a package-local move dependency for deterministic failure timing, not global sleeps.

- [x] **Run red.** `focus trading-app CsvPointerReconcilerTest,DerivativeCsvPointerTest`.
- [x] **Implement the post-commit check.** Serialize reconciliation per profile within the single local host writer. Under serialization, call authorized `db.openCurrent(profileId)` and compare both the requested ID and `contentDigest`. Use the authorized CSV explicit read and verify the target profile, `DbBinding`, canonical M1, and matching calendar, policy, and rights. Only then require exact `STORE` before touching the derivative pointer. Use a read-only DB repository, never a publication transaction. A concurrent DB publication can leave CSV behind until the next request; it cannot let A overwrite an already reconciled B.
- [x] **Implement atomic pointer replacement.** Reuse Task 1's path validation, pointer shape, and manifest digest. In the authorized profile directory, stage a sibling file, force the file, and move with `ATOMIC_MOVE` and `REPLACE_EXISTING`. Force the directory before acknowledging success. Fail on unsupported atomic replacement, with no non-atomic fallback. Remove owned staging files on failure. On ambiguous acknowledgement, a retry re-verifies both sides and sees the identical binding if the move completed. No CSV copy, export, or fallback is added.
- [x] **Run green.** `focus trading-app CsvPointerReconcilerTest,DerivativeCsvPointerTest,TimescaleSnapshotPublicationTest,TimescaleSnapshotRepositoryTest`. Do not commit.

## Coverage and single-commit delivery

| Task | Requirements (REQ-MDR) | Acceptance (AC-MDR) |
|---|---|---|
| 1 | 001–006, 020, 021 | 001, 002, 006, 010 |
| 2 | 007–011, 013–015, 021, 023, 024 | 003–006, 010 |
| 3 | 008–012, 014, 025 | 004–006 |
| 4 | 001, 002, 006, 016–018, 020–022, 027 | 002, 004, 005, 007, 009 |
| 5 | 019–021, 026 | 008 |

- [x] **Review the integrated diff.** Check requirement coverage, lock/resource ownership, serial replay, and source boundaries. Scope the import cleanup to files changed by D5. Use `lsp` references before changing an existing exported contract; this plan adds contracts rather than changing the D4 or P1 SPI. If an independent review finds a correction, fix it and rerun its focused tests without another task commit.
- [x] **Format.** Run `./mvnw spotless:apply`. Check that the formatter changed only D5-owned Java lines. Keep Google Java Format's imports; resolve same-name type collisions with an unambiguous local type name where possible instead of adding qualification inside a method or field declaration.
- [x] **Commit once, before the final acceptance run.** Use the eval `commit` namespace, restrict the draft to D5-owned paths, and include formatter hunks you produced. Use `feat(market-data): add pinned research replay` with hooks enabled. Keep it local. The plan and tracker may travel in this commit if approved; don't create a separate docs commit for this execution.
- [x] **Run the final Java gate on the committed code.** Run `./mvnw -B verify` with Docker available. Require `BUILD SUCCESS`, no skipped D5 real-container cases, and the aggregate JaCoCo gate. Inspect the Surefire summaries to distinguish executed cases from skips.
- [x] **Run the network-disabled acceptance check.** Run `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am '-Dtest=SyntheticReplayTest,DatabaseProfileStartupTest#offlineReplayDoesNotCreateOrConnectToDatabase' -Dsurefire.failIfNoSpecifiedTests=false test`. This extends the README smoke with the P0 and P1 probe test. Require both fresh-JVM completions, unchanged synthetic replay output, zero orders, and zero DB/provider probe activity.
- [x] **Record acceptance.** Do not publish a red commit. If a final gate exposes a D5 defect, repair it, format, and amend the same unpublished commit via a fresh eval commit draft with `amend=True`. Rerun both final gates on the amended revision. Record commands and observed outcomes in the handoff, mark the task boxes, and update the milestone row only when it advances. If recording results changes only Markdown, include that evidence by amending the same local commit, not by adding a second commit. No merge or push is part of this plan.

## Code Review

### 2026-12-20

Summary: 18 findings (13 medium, 5 low), 1 rejected, 0 high. Architecture conformance PASS on module placement/ADRs; findings dominated by evidence/traceability gaps and two edge defects.

**Decision-needed:**

- [ ] [Review][Decision] Failure taxonomy in ResearchReplayRunner — options: (a) new MD_RESEARCH_FAILED category + log suppressed cause; (b) rethrow finer D4 categories, map only environmental failures; (c) keep flattening but always log. Recommended: (a).
- [ ] [Review][Decision] Competing Dec-19/Dec-20 D5 spec generations ship together — options: (a) mark Dec-19 superseded with banner; (b) delete drafts; (c) reconcile REQ-MDR-014. Recommended: (a).
- [ ] [Review][Decision] D5 delivered as two commits vs single-commit gate — options: (a) squash into one commit if unpushed; (b) accept and correct plan/progress record. Recommended: (a).
- [ ] [Review][Decision] Strict-input re-delivery repeats bars — options: (a) deliver only on change; (b) keep as contract and document. Recommended: (b).
- [ ] [Review][Decision] CSV aggregates lack self-attestation — options: (a) add attestation digests to CSV manifest; (b) rely on parity tests. Recommended: (b).
- [ ] [Review][Decision] materializeM1 all-or-fail on membership patterns — options: (a) enumerate allowed patterns; (b) keep and document. Recommended: (b) unless fixtures exercise other valid patterns.

**Patch:**

- [ ] [Review][Patch] Exclude raw evidence locators from parity comparison [trading-app/src/main/java/com/melg/trading/app/marketdata/ResearchReplayParity.java:94-100]
- [ ] [Review][Patch] Extend DatabaseProfileStartupTest with provider call counter [trading-app/src/test/java/com/melg/trading/app/DatabaseProfileStartupTest.java]
- [ ] [Review][Patch] Fail parity when no strict sample evaluated [trading-app/src/main/java/com/melg/trading/app/marketdata/ResearchReplayParity.java:25-28]
- [ ] [Review][Patch] Validate replay grant against pinned metadata coverage [trading-backtesting/src/main/java/com/melg/trading/backtesting/PinnedReplayBars.java:45-51]
- [ ] [Review][Patch] Make derivative pointer replacement durably atomic [trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/DerivativeCsvPointer.java:75-86]
- [ ] [Review][Patch] Add RunIdentity field mutations to mutationRejectsParity [trading-app/src/test/java/com/melg/trading/app/marketdata/ResearchReplayParityTest.java]
- [ ] [Review][Patch] Add pointer-manifest digest mismatch test [trading-market-data/src/test/java/com/melg/trading/marketdata/dataset/CanonicalCsvSnapshotRepositoryTest.java]
- [ ] [Review][Patch] Split >150-line classes [CanonicalCsvSnapshotRepository, CsvSnapshotMaterializer, ResearchReplayParity, CsvSnapshotManifest, ResearchReplayRunner, ReplayRollState, CsvPointerReconciler]
- [ ] [Review][Patch] Drive traversalFaultClosesRun through real JDBC boundary [trading-app/src/test/java/com/melg/trading/app/marketdata/ResearchReplayRunnerTest.java:220-237]
- [ ] [Review][Patch] Add expired-grant runner test [trading-app/src/test/java/com/melg/trading/app/marketdata/ResearchReplayRunnerTest.java]
- [ ] [Review][Patch] Sanitize RuntimeException from authorization callbacks [trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CanonicalCsvSnapshotRepository.java:79-98]

**Deferred:**

- [x] [Review][Defer] Cross-adapter unknown contract/frame behavior [trading-market-data/src/main/java/com/melg/trading/marketdata/dataset/CsvSnapshotHandle.java] — deferred: maybe-false; settled by a cross-adapter test asserting both handles for an unknown contract/frame.
