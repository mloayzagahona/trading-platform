# Tasks

## 1. Core contracts (trading-core, JDK-only)

- [x] 1.1 Add the strategy profile contracts: `StrategyApi` current-version constant, `StrategyProfileDescriptor` (nonblank stable profile ID, descriptive provider version, exact strategy API version, configured priority, required analysis capability IDs), `StrategyProviderFactory`, and `StrategyInstance` input contract carrying the snapshot plus its declared causal results; verify contract tests and that ArchUnit keeps `trading-core` JDK-only
- [x] 1.2 Add the additive typed evidence contract (match-only READY, evidence ID, source bars, original availability, parent/generation, validity) and the strategy-side evidence classification (`INSUFFICIENT_HISTORY`, `NO_MATCH`, `MATCH`); verify P2 `AnalysisResult` and `Readiness` remain unchanged by tests
- [x] 1.3 Add `StrategyState`, `StrategyDecision`, `TradeIntent`, and execution-report/acknowledgement records with reproducible identity invariants (ticks/decimal prices, `availableAt`, exclusive `expiresAt`, reason codes); verify record-invariant and immutability tests
- [x] 1.4 Add the core arbitration interface invoked by `trading-backtesting` (collect decisions per watermark, opposing rejection, winner selection by ascending configured priority, stable strategy ID, then signal ID, exposure check, protective-request separation); verify interface-level arbitration tests and module-boundary checks pass

## 2. Delivery seam and manifest (trading-app, trading-market-data)

- [x] 2.1 Restructure `ReplaySnapshotConfiguration` so the post-analysis snapshot-plus-results path always runs for registered result listeners, delivering an immutable empty result batch when the analysis plan is empty, while ordinary snapshot listeners and non-empty-plan behavior stay unchanged; verify the zero-provider seam fixture receives each watermark once after analysis and the existing P2 ordered-results and no-listener tests pass
- [x] 2.2 Extend `ProvenanceManifest` and `ReplayConfiguration.publishManifest` with structured fields for enabled profile IDs, strategy and provider API versions, and resolved capability bindings, serialized only when strategies or providers are composed; verify the manifest test records the fields for strategy runs, no-strategy runs keep the identical configuration SHA and manifest shape, and existing manifest tests still validate the five SHA-256 identities
- [x] 2.3 Add the strategy run-plan validator in `trading-strategies`: accept core-typed resolved descriptors and capability bindings projected by composition, and validate profile IDs, configured priorities, exact strategy API compatibility, required analysis capability bindings, disabled-profile non-binding, and fresh per-run instances; verify rejection before source open for each invalid case and successful composition for valid runs

## 3. Causal analysis detectors (trading-analysis)

- [x] 3.1 Implement daily bias detectors: strict C2/C3 predicates, conflict rejection, C2 precedence, inclusive POI overlap, restricted fallback, EQ branches, next-session validity, 20-bar lookback; verify mirrored, equality, conflict, no-POI, and revisited-body cases
- [x] 3.2 Implement running-wick and generation detectors: session-open observation on first closed M1, adverse extreme fraction ≤0.25 with zero-range rejection, H4 C2 closure FVG/EQ-half confirmation at inclusive 11:00 cutoff, H1 EQ strict close invalidation with equality/wick-only logged, stale-evidence clearing and single-count breach invalidation; verify boundary, equality, and frequency cases
- [x] 3.3 Implement M15 protected-swing context detectors: strict 2/2 pivot sweep (20-bar center horizon, one tick beyond, confirmation available before sweeping bar), FVG three-bar formation and first-touch/ far-edge invalidation, non-overlapping jump handling, both-context recording, and session/generation/supersession expiry; verify sweep, touch, invalidate, and combined-context fixtures
- [x] 3.4 Implement M15 CISD detector with first-open level, strict directional close, neutral exact doji, one half-body interleaving interruption, confirmation-before-interruption classification, parent containment, and same-bar supersession precedence; verify equality, interruption boundary, parent, and supersession fixtures
- [x] 3.5 Implement H4 alignment and objective detectors: directional H4 C2/C3 at FVG/EQ-half location, associated CISD lineage/reuse, following-H4 execution window and stale-trigger touch, previous-session and confirmed H4 swing objectives (20-H4 pool, strict 2/2, availability, consumption, tie-break); verify acceptance, stale-reuse, lifecycle, and tie-break fixtures
- [x] 3.6 Emit typed evidence through the additive core contract for every detector match (evidence ID, source bars, original availability, parent/generation, validity) with match-only READY and NOT_READY otherwise; verify delivered results preserve original availability across later watermarks and the numeric P2 result contract is unchanged

## 4. TTFM restricted profile evaluator (trading-strategies)

- [x] 4.1 Implement the `TTFM_2027_POC_FIXED_H4_M15` profile configuration (validated immutable defaults, native coverage-map enforcement, unsupported-setting rejection) and the state machine transitions (BIAS_CONFIRMED, WICK_MONITORING, WICK_CONFIRMED, PROFILE_MONITORING, CONTINUATION_CONFIRMED, ENTRY_ARMED, CANCEL_PENDING, IN_TRADE, EXIT_PENDING, DONE, STOOD_DOWN, IDLE); verify invalid configuration rejection and ordered transitions at one watermark
- [x] 4.2 Implement entry geometry and room checks: two-tick trigger offset, zero stop buffer, eight-tick MNQ minimum, no widening, objective selection, positive reward, reward ≥ 2×risk; verify known-answer geometry, insufficient-room rejection, and equality boundaries
- [x] 4.3 Implement expiry, cancellation, and flatten rules: exclusive earliest following-H4 end / 14:00 cutoff / actual close, positive remaining time, one-minute-before-close entry ban and flatten request, cancellation on CISD close-back, wick breach, invalid alignment, objective consumption, EQ invalidation; verify normal, early-close, and invalidation fixtures
- [x] 4.4 Implement feedback and idempotency handling by scripted execution reports: definitive rejection consumes setup not fill allowance, no resubmission of unchanged evidence, first full fill enters IN_TRADE and counts once, actual-fill room failure requests exit retaining protection, actual-fill 2R target recomputation, acknowledged-flat regain and unresolved-state retention across rollover/end-of-data; verify each scripted report fixture
- [x] 4.5 Implement the evidence trace/audit record (delivery time, profile, prior/next state, gate outcome/reason, evidence and generation IDs, intention fields, reproducible IDs) and arbitration integration (batch collection, opposing rejection, ordering by ascending configured priority, stable strategy ID, then signal ID, exposure blocking, protective request separation, strategy-exception failure); verify trace assertions, deterministic tie-breaks under reversed registration, and failure diagnostics

## 5. Synthetic replay fixtures and independent plugin proof

- [x] 5.1 Add the synthetic `MNQ-P3-SYNTHETIC-v1` calendar and M1 generator under `data/synthetic/` with frozen calendar/metadata/dataset/effective-configuration digests; verify the generated bars reproduce the documented March 6 daily OHLC, March 9 sweep/CISD checkpoints, and March 10 early close
- [x] 5.2 Verify the known-answer bullish March 9 10:00 EDT long intention and bearish mirror trace from base bars alone, with named negative fixtures (lowered high, trigger touch across arming, daily gates, sweep/stop, CISD/FVG/pattern boundaries, same-bar supersession, cutoffs/EQ, objective lifecycle, fill, rejection, early close, repeatability); verify each negative fails for its named gate and the whole M1 replay is prefix-invariant
- [x] 5.3 Add the test-only independent synthetic strategy (long-only M1 threshold cross, no analysis dependency) and the composition runs: TTFM alone, synthetic installed-but-disabled, synthetic alone with zero analysis providers, both enabled same-direction and opposing, and neither enabled; verify zero-evaluation/zero-intention assertions and the empty-plan seam path
- [x] 5.4 Record the first-SPI baseline revision and verify the diff adding the second provider touches only provider, registration/configuration composition, and fixtures, leaving core, registry internals, replay, portfolio, and simulator unchanged; record the enabled profiles and resolved bindings

## 6. Integrated exit gate

- [x] 6.1 Run `./mvnw spotless:apply`, then `./mvnw -B verify`: verify formatting, Error Prone, all tests, ArchUnit module boundaries (JDK-only core, no cross-engine dependencies, Spring only in `trading-app`, TA4J internal to `trading-analysis`), and the aggregate JaCoCo gate pass
- [x] 6.2 Run the network-disabled offline synthetic-replay and packaged-CLI smoke checks from README; verify P1/P2 replay behavior, snapshot output, and manifest writing remain intact with no strategy enabled, and the P3 fixture replay passes offline

## Workflow follow-up

- Update `progress.md` P3 status and the standalone P3 EARS specification status after implementation and verification.
- Sync the `strategy-engine`, `analysis-providers`, and `market-data` deltas into the main specs and archive the change per the maintainer workflow.
