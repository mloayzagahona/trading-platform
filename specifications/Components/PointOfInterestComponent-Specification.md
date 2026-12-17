# Point of Interest Component – Specification

**Version:** 0.1 | **Status:** Draft / research only | **Date:** 2026-12-10

## 1. Purpose and scope

Implement a reusable, deterministic Java/Spring Boot/TA4J Point of Interest (POI) component for MNQ and MGC, based on the 15-section analysis of TTrades' *The Only Points of Interest That Actually Matter For Trading*. A POI answers **where to seek a reaction**, not whether to submit an order. The component discovers, ranks, monitors and retires FVG, internal swing and CISD retest candidates. It consumes confirmed Protected Swing, Fractal Model and CISD events; SMT is optional context. It supports Scalping, Daily Expansion, Weekly Expansion, Positional Entry and optional JadeCap integration without modifying their existing specifications.

Normative MUST/SHOULD/MAY statements are proposed software requirements. Source-derived concepts (S), as reported in the prior analysis: search from a protected swing, prioritize FVG then swing then CISD, seek continuation after retracement, refresh on new protected swings. Engineering decisions (E): precise algorithms, timing, ranking, tolerances, configuration, contracts and validation below. Source limitations are recorded in section 13. Disabled by default; no demonstrated trading edge.

## 2. Model overview

```mermaid
flowchart TD
 A[Confirmed protected swing and directional context] --> B[Freeze causal search range]
 B --> C[Discover FVG / internal swing / CISD candidates]
 C --> D{Eligible FVG?}
 D -->|Yes| G[Rank and select]
 D -->|No| E{Eligible swing?}
 E -->|Yes| G
 E -->|No| F[Eligible CISD retest or no selection]
 F --> G
 G --> H[Wait for interaction]
 H --> I[Await configured confirmation]
 I --> J[Publish POI context to strategy]
 J --> K[Existing entry and risk engine]
 H --> L[Invalidate / expire / supersede]
 I --> L
 L --> M[Reevaluate if parent remains valid]
 M --> C
```

| Stage | Input | Output |
|---|---|---|
| Context | Confirmed protected swing, direction, calendar | Parent generation and causal range |
| Discovery | Closed bars and confirmed events | Immutable candidates |
| Selection | Eligible candidates and policy | Selected candidate or none |
| Interaction | Subsequent market events | Touch, mitigation or sweep |
| Confirmation | Closed reversal/CISD events, optional SMT | Confirmed context, not an order |
| Lifecycle | Parent and time events | Terminal state or explicit fallback |

Bullish context searches from protected low toward running high; bearish mirrors from protected high toward running low. An internal swing is a retracement objective, not the parent invalidation level. A new protected swing creates a new generation; old candidates cannot silently transfer. POI filtering is distinct from trade confirmation and execution.

## 3. Configuration

Proposed research defaults. Timeframe identifiers are calendar-aware, not fixed durations for daily/weekly bars.

```yaml
trading:
  components:
    point-of-interest:
      enabled: false
      require-protected-swing: true
      selection:
        policy: STRICT_PRIORITY
        priority: [FAIR_VALUE_GAP, SWING, CISD_RETEST]
        multiple-fvg-policy: ANCHOR_ORDERED
        allow-cluster-confirmation: false
        allow-dynamic-fallback: true
        max-fallbacks-per-parent: 2
      fair-value-gap:
        enabled: true
        minimum-size-ticks: 1
        interaction: FIRST_TOUCH
        require-confirmation: true
        invalidation-mode: CLOSE_BEYOND_FAR_EDGE
      swing:
        enabled: true
        left-bars: 1
        right-bars: 1
        require-liquidity-sweep: true
        sweep-minimum-ticks: 1
      cisd:
        enabled: true
        use-as-fallback-only: true
        body-midpoint-invalidation: true
        invalidation-mode: CANDLE_CLOSE
      equilibrium:
        enabled: false
        require-directional-alignment: false
      confirmation:
        require-cisd: true
        allowed-closure-types: [CANDLE_TWO, CANDLE_THREE]
        smt-mode: CONTEXT_ONLY
      lifecycle:
        refresh-on-new-protected-swing: true
        invalidate-with-parent: true
        max-confirmation-bars: 3
        max-wait-setup-bars: 3
        max-eligible-entry-bars: 1
      integration:
        ttfm-scalping: true
        ttfm-daily: true
        ttfm-weekly: true
        positional-entry: true
        jadecap-outside-bar: false
```

Global disabled overrides integration flags; disabling the component preserves legacy strategy behavior. `SWING` is a priority group covering direction-compatible SWING_LOW/HIGH. Validate positive integer lookbacks/timeouts, unique priority groups, valid tick size, supported timeframe nesting, and policy/feature compatibility at startup. Reject unknown enums. Cluster and EQ alignment are experimental. `TOUCH_AND_CONFIRM` is represented by FIRST_TOUCH plus required confirmation; other touch depths do not waive confirmation. The additional expiry, fallback and invalidation defaults above resolve gaps in the analysis and are not trader-prescribed. Version and hash resolved configuration in every backtest.

## 4. Definitions

Let closed bar i have O_i,H_i,L_i,C_i; timestamps include interval end and actual availability. All comparisons use decimal prices. Tick size q > 0. A candidate may only be used at or after its availability, and an interaction must be observed after selection; no retrospective touches.

### 4.1 Parent and search range

Parent P includes instrument, direction, protected swing ID, swing price, swing occurrence and confirmation times, source timeframe, generation and invalidation status. Bullish range [protected low, causal running high]; bearish [causal running low, protected high]. Running extreme uses only observed bars since origin. Require positive range. Freeze a snapshot at selection for EQ/ranking; do not move selected boundaries with subsequent extremes. Discover candidates formed at or after parent origin, available by evaluation time, fully contained in current range, direction compatible and not previously invalidated or consumed. Historical events before parent confirmation may be discovered only from causal history; reject candidates already touched after their own availability before selection in the baseline (retests of used zones are research only).

### 4.2 Fair Value Gap

Three adjacent closed candles, no missing intervals within the configured session segment:

- Bullish: L3 > H1; zone [H1,L3].
- Bearish: H3 < L1; zone [H3,L1].
- Width = upper − lower; require width >= minimum-size-ticks × q.
- Consequent encroachment CE = (upper + lower)/2.
- Availability = maximum availability of all three bars; no candle-three intrabar detection.

```mermaid
flowchart LR
 A[C1 high] --> B[Bullish gap lower edge]
 C[C3 low] --> D[Bullish gap upper edge]
 B --> E[Zone and midpoint]
 D --> E
 E --> F[Later retracement from above]
```

Bullish approach from above: near=upper, far=lower; bearish approach from below: near=lower, far=upper. FIRST_TOUCH requires observed price in zone; MIDPOINT_TOUCH requires reaching CE; FULL_MITIGATION requires reaching far edge. TOUCH_AND_CONFIRM combines first touch and later confirmation. A gap jumping entirely across a zone is not a proven touch or fill; apply invalidation if appropriate, otherwise mark ambiguous. With OHLC only, range intersection proves potential interaction, not executable fill or event order. For observed penetration x, bullish depth=(upper−x)/width, bearish=(x−lower)/width, clamped to [0,1]. Track maximum observed depth. Baseline invalidation is completed setup-timeframe close strictly beyond far edge; wick penetration alone does not invalidate. Full mitigation is not automatically a trade or a consumed POI. Alternative wick/full-mitigation invalidation policies require separate tests.

### 4.3 Internal swing

For left/right=1: swing low L_i < L_(i−1) and L_i < L_(i+1); swing high H_i > H_(i−1) and H_i > H_(i+1). Generalize to strict comparisons with all configured neighbors; equal extrema are excluded in baseline. Available only after all right-hand bars close. Reuse Protected Swing detector contracts; do not create conflicting pivot definitions. Bullish selects internal swing lows strictly above parent low; bearish selects internal highs strictly below parent high. Zone is a single price. Baseline interaction requires sweep by >= q below bullish level or above bearish level while parent remains valid. Reclaim is a separate confirmation event, not assumed from sweep. Touch-only variant uses observed level crossing. No same-bar retrospective entry.

### 4.4 CISD retest

Consume existing confirmed CISD event with immutable opposing candle sequence, first opposing candle open A, direction and availability. Do not reconstruct using future bars. BodyHigh=max over sequence of max(O_i,C_i); BodyLow=min of min(O_i,C_i); BodyEQ=(BodyHigh+BodyLow)/2. Proposed zone [min(A,BodyEQ),max(A,BodyEQ)]. Require bullish A>=BodyEQ and bearish A<=BodyEQ; otherwise reject ambiguous geometry. A zero-width zone is a level. Bullish invalidation on completed source-timeframe close < BodyEQ; bearish > BodyEQ; equality holds. Parent invalidation overrides. Exact sequence/body selection and midpoint rule require source verification; this is an experimental mechanical interpretation. Distinguish CISD reversal confirmation from CISD retracement POI usage. A source CISD cannot also count as a fresh post-touch confirmation.

### 4.5 EQ, normalized position and T-Spot

EQ=(rangeHigh+rangeLow)/2; normalized position p=(POI midpoint−rangeLow)/(rangeHigh−rangeLow). Bullish discount p<=0.5; bearish premium p>=0.5. If directional alignment enabled, baseline filters on midpoint; full-zone containment is a separate experiment. Bullish retracement depth from high=1−p; bearish from low=p. Reject zero-width parent range. T-Spot formula is unverified; no proprietary approximation enabled. Research may use explicit configured normalized bands without calling them exact T-Spot.

### 4.6 Selection and ranking

STRICT_PRIORITY: FVG, then direction-compatible swing, then CISD. Within group ANCHOR_ORDERED ranks distance of midpoint from parent origin ascending, then availability ascending, then stable ID lexicographically. This is a proposed deterministic tie-break, not a source rule. ANCHOR_ORDERED as top-level policy ranks all eligible candidates by that same tuple. EQ_ALIGNED filters directional midpoint then applies strict priority. CLUSTER_CONFIRMATION groups intersecting closed intervals (including point levels) by transitive overlap within same parent/direction/timeframe; rank groups by best member under strict priority; require every member's configured interaction after group selection, then one fresh confirmation. No requirement to touch unrelated historical zones. DYNAMIC_FALLBACK uses strict priority initially and on terminal failure selects next eligible unused candidate, bounded by fallback budget and original parent expiry. Default strict priority with fallback enabled permits the same bounded reselection. CISD fallback-only applies unless explicitly disabled for research. No preemption of a selected candidate by newly discovered higher-ranked candidates; new parent or terminal failure triggers reselection. Candidate IDs deterministic from instrument, timeframe, type, source event/bar IDs and parent generation; no random UUID in replay.

## 5. Stage requirements

1. Consume closed-bar and confirmed parent events; validate instrument, direction, calendar, availability and generation. Parent invalidation semantics belong to Protected Swing, not POI. Reject stale/out-of-order events or process through deterministic replay.
2. Discover FVG, swing and CISD candidates using section 4. Maintain candidate repository scoped by parent. Record exclusions (wrong direction, outside range, prior interaction, missing source, expired).
3. Select using frozen context and configured policy. If none, publish NO_ELIGIBLE_POI; wait for new causal candidates until parent expiry. Selection itself is not an entry.
4. Monitor subsequent events for configured interaction. If a bar contains both touch and invalidation, invalidate first unless finer replay establishes order. If touch and confirmation share a bar, baseline requires a later closed confirmation bar; finer replay may establish order in a separate policy. For limit-entry consumers, selection can define an order zone only if their own policy explicitly permits pre-confirmation orders.
5. Confirm using existing Fractal Model closure and CISD events, direction aligned, linked to parent and occurring after touch. Baseline requires allowed C2/C3 closure AND fresh CISD; both available before confirmation expiry. SMT CONTEXT_ONLY records evidence, REQUIRED gates on causal aligned event under existing SMT rules, DISABLED ignores. No new divergence algorithm. Confirmation is a POI context event, not TradeSignal.
6. Strategy evaluates entry, stop, target, time, costs and portfolio risk. Standard CISD continuation uses confirmed context; Positional Open consumes prior confirmed context without requiring a new retracement. JadeCap EQ limit is unaffected. Explicit order-zone consumers can use selected FVG before confirmation only under their own configured rules.
7. On accepted entry consumption, mark candidate CONSUMED once actual fill is acknowledged; reservation prevents duplicate pending orders. Rejected or canceled orders release reservation only if candidate remains valid and entry window remains open. Parent invalidation/supersession cancels dependent pending orders through strategy execution adapter; actual fills and cancel races are reconciled by execution engine. Never retroactively erase a fill. Open position management remains with owning strategy.

Expiry: max-wait-setup-bars counts completed setup bars after selection; max-confirmation-bars counts completed confirmation-timeframe bars after touch; max-eligible-entry-bars counts completed entry bars after confirmation. At deadline equality expire before accepting new confirmation/entry. Parent expiry is an upper bound on all deadlines. Session boundaries follow owning strategy calendar; no overnight extension unless explicitly permitted. No fallback after consumption, parent invalidation or parent expiry. Each fallback requires a new observed interaction; no reuse of earlier touch. Emit reason-coded events and audit all transitions.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> DISCOVERED
 DISCOVERED --> SELECTED
 SELECTED --> WAITING_FOR_TOUCH
 WAITING_FOR_TOUCH --> TOUCHED
 TOUCHED --> AWAITING_CONFIRMATION
 AWAITING_CONFIRMATION --> CONFIRMED
 CONFIRMED --> RESERVED
 RESERVED --> CONSUMED: fill acknowledged
 RESERVED --> CONFIRMED: cancel/reject and still valid
 WAITING_FOR_TOUCH --> INVALIDATED
 AWAITING_CONFIRMATION --> INVALIDATED
 CONFIRMED --> INVALIDATED
 WAITING_FOR_TOUCH --> EXPIRED
 AWAITING_CONFIRMATION --> EXPIRED
 CONFIRMED --> EXPIRED
 SELECTED --> SUPERSEDED
 WAITING_FOR_TOUCH --> SUPERSEDED
 AWAITING_CONFIRMATION --> SUPERSEDED
 CONFIRMED --> SUPERSEDED
 CONSUMED --> [*]
 INVALIDATED --> [*]
 EXPIRED --> [*]
 SUPERSEDED --> [*]
```

All nonterminal states (including DISCOVERED, TOUCHED and RESERVED) may terminate on parent invalidation, supersession or expiry; diagram omits redundant edges. Pre-confirmation limit consumers may reserve from SELECTED/WAITING_FOR_TOUCH under explicit policy; release returns to recorded prior valid state. Reservation is an execution coordination state, not evidence of confirmation. Terminal state is immutable; late execution acknowledgments recorded separately. Same-timestamp precedence: reconcile execution events by actual sequence; parent invalidation/supersession, expiry, candidate invalidation, interaction, confirmation, selection/reservation. No same-event discovery and touch. Stable event sequence breaks ties. New parent generation supersedes old active candidates even if geometry overlaps. Fallback creates a new selection attempt, never reopens a terminal candidate.

## 7. Implementation outline (TA4J)

```mermaid
flowchart TD
 A[Calendar-aware BarSeries and event stream] --> B[Protected Swing / Fractal / CISD adapters]
 B --> C[FVG detector]
 B --> D[Swing adapter]
 B --> E[CISD zone resolver]
 C --> F[Candidate repository]
 D --> F
 E --> F
 F --> G[Selection policy]
 G --> H[Interaction and lifecycle engine]
 H --> I[Confirmation adapter / SMT context]
 I --> J[Strategy entry policies]
 J --> K[Shared portfolio risk and IBKR execution]
```

Proposed Java 21+ contracts (illustrative, not compiled; reuse existing shared Direction, timeframe and event types rather than duplicate). Duration in original analysis is replaced with calendar-aware Timeframe to support weekly/daily sessions.

```java
public enum PoiType { FAIR_VALUE_GAP, SWING_HIGH, SWING_LOW, CISD_RETEST }
public enum CisdUsage { REVERSAL_CONFIRMATION, RETRACEMENT_POINT_OF_INTEREST }
public enum PoiState { DISCOVERED, SELECTED, WAITING_FOR_TOUCH, TOUCHED,
    AWAITING_CONFIRMATION, CONFIRMED, RESERVED, CONSUMED,
    INVALIDATED, SUPERSEDED, EXPIRED }
public enum PoiPolicy { STRICT_PRIORITY, ANCHOR_ORDERED, CLUSTER_CONFIRMATION,
    DYNAMIC_FALLBACK, EQ_ALIGNED }
public record PointOfInterest(
    String id, String instrument, String parentSwingId, long generation,
    Direction direction, PoiType type, Timeframe timeframe,
    BigDecimal lowerBoundary, BigDecimal upperBoundary, BigDecimal midpoint,
    Instant formedAt, Instant availableAt, Instant validUntil,
    List<String> sourceIds) {
    public PointOfInterest { sourceIds = List.copyOf(sourceIds); }
}
public record PoiSelectionContext(
    String parentSwingId, long generation, Direction direction,
    BigDecimal anchor, BigDecimal rangeLow, BigDecimal rangeHigh,
    Instant asOf, Instant parentExpiry) {}
public interface PoiDetector {
    List<PointOfInterest> discover(PoiSelectionContext context,
                                   ClosedMarketSnapshot snapshot);
}
public interface PoiSelectionPolicy {
    Optional<PointOfInterest> select(PoiSelectionContext context,
                                    List<PointOfInterest> candidates);
}
public record PoiSelection(String attemptId, List<PointOfInterest> members,
                           Instant selectedAt, Instant expiresAt) {
    public PoiSelection { members = List.copyOf(members); }
}
public interface PoiClusterSelectionPolicy {
    Optional<PoiSelection> select(PoiSelectionContext context,
                                  List<PointOfInterest> candidates);
}
public record PoiTransition(String poiId, String attemptId, PoiState from,
    PoiState to, Instant observedAt, long sequence, String reason) {}
public interface PoiLifecycleEngine {
    List<PoiTransition> onEvent(MarketStructureEvent event);
    Optional<PoiSelection> activeSelection(String parentId, long generation);
}
```

Single-candidate selection adapts to a one-member PoiSelection. Validate all record invariants in constructors/factories (non-null, ordered boundaries, exact midpoint, availability >= formation, expiry > availability). Immutable definitions separate from mutable lifecycle snapshots. Repository persists transitions and reservations idempotently. Single writer per instrument/parent partition; deterministic ordering and restart replay. No static mutable indicators shared across backtests.

```java
public final class FairValueGapDetector {
    public boolean isBullish(BarSeries series, int index) {
        if (index < series.getBeginIndex() + 2 || index > series.getEndIndex())
            return false;
        Bar first = series.getBar(index - 2);
        Bar third = series.getBar(index);
        return third.getLowPrice().isGreaterThan(first.getHighPrice());
    }
    public boolean isBearish(BarSeries series, int index) {
        if (index < series.getBeginIndex() + 2 || index > series.getEndIndex())
            return false;
        Bar first = series.getBar(index - 2);
        Bar third = series.getBar(index);
        return third.getHighPrice().isLessThan(first.getLowPrice());
    }
}
```

Caller MUST ensure all three bars closed, contiguous and available, and apply minimum width and context filters. TA4J decimal-backed Num factory; BigDecimal for prices, risk and money; explicit rounding only at tick/order boundaries. Midpoints may be off tick and are not executable prices until rounded by order policy. Use existing calendar aggregation, CME session boundaries and contract selection. No lookahead, including indicator cache access beyond asOf. Spring configuration properties with validation; constructor injection; pure rules independently unit testable. Proposed components: FairValueGapPoiDetector, SwingPoiDetector, CisdPoiDetector, PoiSelectionPolicy, PoiInteractionRule, PoiConfirmationRule, PoiInvalidationRule, PoiLifecycleEngine, PoiContextEvaluator, PoiEventPublisher. Use shared swing/CISD/FVG detection where available; adapters translate existing contracts rather than duplicate algorithms.

Micrometer: trading.poi.discovered, trading.poi.selected, trading.poi.touched, trading.poi.confirmed, trading.poi.invalidated, trading.poi.superseded, trading.poi.reaction.duration, trading.poi.fallback. Add expired/consumed/rejected counters. Bounded tags: type, timeframe, strategy, reason; never POI ID or timestamp. Structured SLF4J audit logs carry IDs and source timestamps. Backtest and live engine share rules; only market data and execution adapters differ.

## 8. Relationship to TTFM and existing specifications

| Consumer | Bias / setup / confirmation | Integration |
|---|---|---|
| Fractal Model | Existing C2/C3 profiles | Supplies bias, range and closure events; no closure rule changes |
| Protected Swing | Existing structural timeframe | Supplies confirmed origin, swing candidates, invalidation and supersession |
| SMT | Existing synchronized markets | Optional context or explicit gate; no standalone entry |
| TTFM Scalping | 1H / 15M / 1M | Select setup POI, confirm on entry timeframe |
| TTFM Daily | 1D / 1H / 5M or existing 4H / 15M alternative | Preserve owning profile's actual bias and confirmation rules |
| Weekly Expansion | 1W / 1D / 1H | Daily POI, hourly confirmation; preserve weekly lifecycle |
| Positional Entry | Existing profile | Prior confirmed POI context for POSITIONAL_OPEN; selected FVG for POSITIONAL_FVG_LIMIT |
| JadeCap | Optional bias / 1H / 5M | Optional FVG/swing selection; independent EQ limit unchanged |

```mermaid
flowchart LR
 A[Scalping / Daily / Weekly] --> C[Shared structure events]
 B[JadeCap optional adapter] --> C
 C --> D[POI component]
 D --> E[Confirmation layer]
 E --> F[CISD continuation / Positional Open]
 D --> G[Explicit FVG limit policy]
 B --> H[Independent EQ limit]
 F --> I[Risk / execution]
 G --> I
 H --> I
```

POI integration is opt-in per profile and globally disabled. Positional Open MUST NOT wait for new expansion-candle touch/CISD; use prior confirmed context only, subject to existing opening timing and risk rules. Positional FVG Limit may consume a selected FVG as order zone under its own execution contract. JadeCap independent mode does not require a protected swing unless optional POI integration is enabled; hierarchical and closure-extension modes retain their own rules. If optional JadeCap POI filter lacks parent context, reject that filtered variant rather than invent an anchor; independent EQ baseline unaffected. Shared portfolio deduplication prevents multiple strategy orders for the same risk exposure under existing policy. No existing file or default changed; future adoption requires explicit migration and contract compatibility review.

## 9. Decisions and open items

| Item | v0.1 decision | Status |
|---|---|---|
| Hierarchy | FVG > swing > CISD | Reported source concept |
| Parent origin | Confirmed protected swing | Reported source concept |
| Within-type rank | Anchor distance, availability, ID | Proposed |
| Candidate prior touches | Exclude in baseline | Proposed; test reuse |
| FVG invalidation | Close beyond far edge | Proposed; compare wick/full mitigation |
| Swing sweep | One tick, strict pivots | Proposed |
| CISD body zone | First open to body EQ | Unverified interpretation |
| Cluster | Transitive overlap, all members touched | Experimental |
| Fallback | Bounded two attempts, fresh touch | Proposed |
| EQ | Disabled, midpoint alignment variant | Experimental |
| T-Spot | Not implemented | Exact formula unavailable |
| Confirmation | Fresh closure AND CISD | Proposed baseline; verify per profile |
| Timeouts | Explicit setup/confirmation/entry bar counts | Proposed |
| Entry | Delegated to owning strategy | Architectural decision |

Implementation milestones: M1 FVG/swing discovery; M2 strict hierarchy; M3 lifecycle and Protected Swing integration; M4 CISD fallback; M5 TTFM continuation integration; M6 backtest and costs; M7 Positional/JadeCap adapters; M8 cluster, EQ and T-Spot research. Source verification of exact CISD sequence, multiple-POI handling, invalidation and T-Spot remains open. Resolve contract differences with existing components before coding. No silent changes to prior specifications.

## 10. Test and validation plan

### 10.1 Deterministic fixtures

| Fixture | Expected result |
|---|---|
| Bullish/bearish FVG with positive gap | Correct boundaries, CE, direction |
| Equal boundaries or subminimum gap | Reject |
| Incomplete third candle / missing interval | No candidate |
| Swing right neighbor not closed | No confirmed swing |
| Equal pivot highs/lows | Reject strict pivot |
| Internal swing sweep by one tick | Interaction, not confirmation |
| Parent breach during touch | Invalidate first |
| CISD midpoint equality | Hold; strict beyond invalidates |
| CISD source sequence unavailable | Reject, no reconstruction |
| FVG and swing eligible | FVG selected |
| No FVG or swing | CISD fallback if eligible |
| Equal rank | Stable ID tie-break |
| Overlap cluster with partial touch | No cluster confirmation |
| Gap across zone | No assumed touch/fill |
| Same-bar touch and reversal | No baseline confirmation |
| New protected swing | Supersede old generation |
| Timeout at exact boundary | Expire |
| Fallback after failure | New candidate and fresh interaction |
| Duplicate/reordered events | Idempotent deterministic replay |
| Cancel/fill race | Reconcile actual fill; no duplicate order |
| Positional Open prior context | No extra retracement requirement |
| JadeCap disabled POI | Legacy EQ signals unchanged |
| Global disabled | Legacy signal stream unchanged |
| DST, session halt, rollover | Correct causal calendar aggregation |

JUnit/Mockito, parameterized bullish/bearish symmetry, property tests for ranking permutation invariance and prefix invariance (future data cannot change past output), replay/restart parity, decimal/tick tests, integration tests with existing adapters. Target >=90% core branch coverage (proposed). Verify bounded metric cardinality and repository cleanup. Test both MNQ and MGC independently.

### 10.2 Experimental matrix

| ID | Variant |
|---|---|
| A | Existing TTFM without additional POI filter |
| B | FVG only |
| C | Swing only |
| D | CISD only (disable fallback-only restriction as needed) |
| E | Strict FVG → swing → CISD hierarchy |
| F | E + EQ alignment |
| G | E + SMT required |
| H | E + overlapping POI confirmation |
| I | E + dynamic fallback |
| J | E + Positional Open |
| K | JadeCap with FVG POI |
| L | JadeCap without additional POI filter |
| M | E + minimum FVG size filter |
| N | E + reaction timeout |

For isolation, E uses fallback disabled; I enables bounded fallback (configuration default permits it). M varies size above one tick; N varies timeout versus common baseline, never permits unbounded live state. Match parent setups and time periods, same execution/cost model and risk budget. Compare rejected/missed opportunities as well as executed trades; report both per-trade and per-parent expectancy. J changes execution policy and is a separate matched comparison, not pure POI ablation. K/L use identical JadeCap parent universe and explicitly report any parent-context exclusions. No optimizing on final holdout.

### 10.3 Metrics and hypothetical example

Discovery frequency, selection distribution by type, touch rate, confirmation rate, invalidation/expiry rate, reaction latency, FVG mitigation depth, fallback success, missed expansion rate, net expectancy by type, MAE/MFE, fill rate, time in market, drawdown, turnover, session/instrument/regime stratification. Denominators explicit (selected attempts vs touched vs parent setups vs fills). Record reason codes and matched parent IDs.

| Hypothetical policy | Trades | Wins | Losses | Gross E/R | Gross total R | Net total R at 0.05R cost |
|---|---:|---:|---:|---:|---:|---:|
| No filter | 1000 | 400 | 600 | 0.20 | 200 | 150 |
| FVG only | 600 | 288 | 312 | 0.44 | 264 | 234 |
| Hierarchy | 450 | 234 | 216 | 0.56 | 252 | 229.5 |
| POI + SMT | 250 | 140 | 110 | 0.68 | 170 | 157.5 |

Assumes fixed 2R wins, 1R losses; illustrative only, not historical results. At 450 trades, 52% wins and 0.05R cost, net E=0.51R, total=229.5R, break-even=35%. Higher expectancy per trade need not imply higher total return.

### 10.4 Validation gates

Use chronological train/validation/untouched test and walk-forward windows, purge overlapping parent/trade horizons and embargo where necessary. Stratify by instrument/session/volatility; report parameter sensitivity, multiple-testing risk and dependence-aware block bootstrap confidence intervals clustered by session or parent. Estimate sample size from observed variance and effective independent observations: n≈(1.96σ/ε)^2; at σ=1.5R, ~3458 for ±0.05R or 865 for ±0.10R under independence, more if dependent. Do not treat these as guaranteed power or mandatory universal counts. Require positive net out-of-sample expectancy with uncertainty reported, acceptable predeclared drawdown/risk limits, stable cost sensitivity and no lookahead violations before paper trading. Proposed paper gate: at least 30 trading sessions and 50 eligible setups, reconcile every signal/order/fill, no unresolved critical execution defects; extend if insufficient evidence. No automatic live enablement. Report negative results and rejected variants.

## 11. Cost model

POI itself has no trade P&L; owning strategy applies shared cost model. For quantity Q, tick size q, tick value v, executable entry E and stop S:

```
RiskUSD = abs(E-S) / q * v * Q
GrossRewardUSD = abs(T-E) / q * v * Q
CostR = RoundTripCostUSD / RiskUSD
NetRewardRisk = (GrossRewardUSD - WinCostUSD) / (RiskUSD + LossCostUSD)
NetExpectancyR = p * meanGrossWinR - (1-p) * meanGrossLossR - meanCostR
BreakEvenP = (L + CostR) / (W + L)  # fixed outcomes, constant cost
```

Use actual instrument contract metadata (verify MNQ/MGC tick sizes and values with exchange/broker before use), IBKR commissions, exchange/regulatory fees, spread, slippage and quantity. Avoid double-counting spread/slippage already reflected in fill prices. Variable realized costs calculated per trade; partial/time exits use actual signed P&L and original initial risk. Reject zero risk, invalid stop direction, nonpositive net reward or insufficient configured net R. Gross 2R target cannot satisfy net 2R threshold with positive costs; do not silently move structural stop. Use BigDecimal, explicit scale and rounding, integer contracts. Market orders fill at next eligible base-bar open strictly after decision under bar-only replay; quote replay uses executable bid/ask and latency. Limit orders eligible only after submission, no fill from prior touch; model queue/spread, conservative penetration or finer replay. Same-bar stop/target ambiguity stop-first unless finer data establishes order. Gap stops fill at first executable price, not guaranteed stop level. Session exits and rollover follow owning strategy. Sensitivity: base costs, 1.5x and 2x, adverse slippage ticks and limit fill assumptions. No POI-specific bypass of shared portfolio risk.

## 12. Non-goals

No standalone POI trading strategy, new proprietary T-Spot formula, order-block/breaker detector, replacement of existing Protected Swing/CISD/SMT definitions, retrospective signals, guaranteed fills, automatic live trading, or claim of profitability. No Python runtime dependency; Java/TA4J implementation only. No modification of existing specification files. Diagrams are conceptual, not historical charts. Exact APIs require compilation against selected TA4J version and existing project contracts.

## 13. Source references

Primary requested basis: complete 15-section analysis in this conversation, including hierarchy, FVG/swing/CISD rules, overlapping POIs, EQ, lifecycle, Java/YAML, integration, experiments and costs. Original video: [TTrades — The Only Points of Interest That Actually Matter For Trading](https://www.youtube.com/watch?v=NqSbvqDKML0), reported duration 20:20. The prior analysis reported an official written lesson dated July 18, 2026, secondary detailed notes and an official CISD lesson; their exact URLs were not recoverable from the visible conversation bindings. [TTrades website](https://ttrades.com/) is a navigation link, not a verified direct lesson citation. No new source verification is claimed here.

| Video chapter | Reference |
|---|---|
| Introduction | [00:00](https://youtu.be/NqSbvqDKML0?t=0) |
| PDF explanation | [00:31](https://youtu.be/NqSbvqDKML0?t=31) |
| Example 1 | [04:19](https://youtu.be/NqSbvqDKML0?t=259) |
| Example 2 | [07:06](https://youtu.be/NqSbvqDKML0?t=426) |
| Example 3 | [10:00](https://youtu.be/NqSbvqDKML0?t=600) |
| Example 4 | [13:27](https://youtu.be/NqSbvqDKML0?t=807) |
| Example 5 | [16:57](https://youtu.be/NqSbvqDKML0?t=1017) |
| Conclusion | [19:52](https://youtu.be/NqSbvqDKML0?t=1192) |

Chapter markers are preserved from prior analysis; original stream, full transcript, accompanying PDF and five original examples were not directly inspected. Do not interpret synthetic diagrams or hypothetical backtest numbers as observed evidence. The precise CISD zone, FVG invalidation, cluster rules, T-Spot, timeouts and all numerical defaults remain engineering proposals.

Related specifications: FractalModelComponent–Specification.md v0.5 and JadeCapOutsideBarStrategy-Specification.md v0.1 (local reference files inspected for structure); ProtectedSwingComponent-Specification.md, SmtDivergenceComponent-Specification.md, PositionalEntryComponent-Specification.md, TtfmScalpingStrategy-Specification.md, TtfmWeeklyExpansionStrategy-Specification.md and TTFM 2027 v0.7 (integration targets based on conversation analysis; exact current contracts require review). All preserved unchanged.
