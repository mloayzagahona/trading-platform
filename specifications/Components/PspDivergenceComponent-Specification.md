# PSP Divergence Component – Specification

**Version:** 0.1 | **Status:** Draft / research only | **Date:** 2026-12-10

## 1. Purpose and scope

Implement a deterministic Precision Swing Point (PSP) confirmation component in Java 21+ / Spring Boot / TA4J for the existing MNQ and MGC trading framework. Based on the complete 15-section analysis of TTrades' *Using PSP to Confirm Swing Points (TTFM)*, PSP compares opposing candle body directions across correlated markets, whereas SMT compares structural highs and lows. PSP is evidence attached to a valid parent setup, not a directional forecast, entry trigger, stop or target algorithm.

Source-derived concepts (S), as reported in the preceding analysis: model first, C1/C2 candle-direction divergence, NQ/ES/YM comparisons, and complementary use of reversal PSP and continuation SMT. Engineering decisions (E): all precise algorithms, event contracts, policies, numerical defaults, missing-data handling, lifecycle, test criteria and experimental extensions below. MUST/SHOULD/MAY express proposed software requirements, not claims about the trader's exact rules. Disabled globally by default; initial enabled mode is CONTEXT_ONLY. No existing specification is modified.

## 2. Model overview

```mermaid
flowchart TD
 A[NQ / ES / YM closed candles] --> B[Shared cross-market synchronizer]
 B --> C[PSP body-direction detector]
 B --> D[SMT structural detector]
 E[Fractal Model / parent CISD] --> F[Bind C1 and C2 interval identities]
 C --> F
 F --> G[Aggregate PSP evidence]
 D --> H[Cross-market confirmation context]
 G --> H
 H --> I[Strategy confirmation policy]
 J[Protected Swing / POI / bias] --> I
 I --> K[Existing entry policy and risk engine]
```

| Stage | Input | Output |
|---|---|---|
| Synchronize | Completed market bars and calendar | Canonical interval snapshot |
| Observe | Open and close for primary and references | Pairwise MATCH / NO_MATCH / UNKNOWN |
| Attach | Valid parent, C1/C2 identities | Parent-scoped evidence |
| Aggregate | Eligible reference observations | Role-specific and combined classification |
| Confirm | PSP, SMT and existing strategy requirements | Context or eligibility decision |
| Execute | Existing entry and risk policies | Existing TradeSignal / IBKR execution |

SMT and PSP may coexist or occur sequentially. Neither implies the other. PSP at reversal may be followed by SMT during continuation; evidence must belong to the same valid parent generation and be available before the decision.

```mermaid
flowchart LR
 A[Reversal C1/C2 PSP] --> B[Valid parent reversal]
 B --> C[Continuation POI / protected swing]
 C --> D[Optional continuation SMT]
 D --> E[Existing entry policy]
```

## 3. Configuration

Proposed Spring Boot configuration; bind to validated immutable configuration properties. All thresholds are research defaults, not source-prescribed values.

```yaml
trading:
  components:
    psp-divergence:
      enabled: false
      usage-mode: CONTEXT_ONLY
      require-valid-fractal-model: true
      require-parent-cisd: true
      candle-roles: [CANDLE_ONE, CANDLE_TWO]
      allow-double-psp: true
      allow-candle-three-psp: false
      candle-direction:
        doji-policy: EXCLUDE
        minimum-body-ticks: 0
      synchronization:
        require-closed-bars: true
        require-exact-interval: true
        allow-forward-fill: false
        missing-data-policy: UNKNOWN
        max-reference-wait: PT5S
      aggregation:
        policy: ANY_REFERENCE
        minimum-reference-count: 1
        minimum-score: 0.5
        minimum-eligible-references: 1
      instrument-groups:
        equity-indices:
          primary: NQ
          execution-instrument: MNQ
          references: [ES, YM]
        precious-metals:
          primary: GC
          execution-instrument: MGC
          references: [SI]
          experimental: true
          enabled: false
      confirmation:
        policy: MODEL_WITH_CONTEXT
        smt-policy: INDEPENDENT
        require-smt: false
        allow-direction-override: false
      lifecycle:
        invalidate-with-parent: true
        expire-with-parent: true
        deduplicate-events: true
      integration:
        ttfm-scalping: true
        ttfm-daily: true
        ttfm-weekly: true
        positional-entry: true
        point-of-interest: true
        jadecap-outside-bar: false
```

The global switch dominates all integration switches. Reject empty or duplicate reference groups, self-reference, negative thresholds, scores outside [0,1], impossible quorum, and experimental roles without explicit enablement. REQUIRED mode must specify a filtering policy rather than MODEL_WITH_CONTEXT; CONTEXT_ONLY never vetoes or delays a trade. A five-second reference wait is an illustrative live-data deadline, not permission to delay an opening order or use later data. Strategy decision deadlines always dominate. Weights default to equal; weighted mode requires positive explicit weights. Calendar and contract mappings come from shared instrument metadata, not hardcoded PSP settings.

| Profile | Bias | PSP / setup | Entry |
|---|---|---|---|
| Scalping | 1H | 15M | 1M |
| Daily | 1D | 1H | 5M |
| Daily alternative | 1D | 4H | 15M |
| Weekly | 1W | 1D | 1H |
| JadeCap (experimental) | Optional | 1H | 5M |
| Monthly research | Calendar month | Calendar month | Daily |

## 4. Definitions

### 4.1 Candle direction and pairwise PSP

For market m and completed interval t, D(m,t) = sign(C(m,t) − O(m,t)). Bullish = +1, bearish = −1, doji = 0. With minimum-body-ticks k, exclude bodies with absolute size below k × instrument tick size; exact zero is always doji. Compare decimal prices without binary floating-point conversion. Opposite nonzero signs constitute a PSP observation; same signs or excluded doji yield NO_MATCH (with reason). Missing, stale, unaligned or invalid bars yield UNKNOWN, not NO_MATCH.

PSP(A,B,t) = 1 iff D(A,t) × D(B,t) = −1, otherwise 0 for valid observations. UNKNOWN is outside this binary formula. Candle direction is not the direction of the parent trade.

| Primary | Reference | Result |
|---|---|---|
| Bullish | Bearish | MATCH |
| Bearish | Bullish | MATCH |
| Bullish | Bullish | NO_MATCH |
| Bearish | Bearish | NO_MATCH |
| Doji | Either | NO_MATCH / excluded |
| Valid | Missing | UNKNOWN |

### 4.2 Candle roles

C1 and C2 refer to the exact candle identities supplied by the Fractal Model, not arbitrary preceding bars. C1 PSP compares corresponding C1 intervals; C2 PSP compares corresponding C2 intervals. A C3 closure may still consume C1/C2 evidence; C3 PSP itself is experimental. A C1 observation may exist before parent confirmation but cannot authorize a trade. Do not require the reference market to independently satisfy the full Fractal Model unless a separate experimental policy explicitly does so.

| Classification | C1 | C2 |
|---|---|---|
| NONE | NO_MATCH | NO_MATCH |
| CANDLE_ONE | MATCH | NO_MATCH |
| CANDLE_TWO | NO_MATCH | MATCH |
| DOUBLE_PSP | MATCH | MATCH |
| INDETERMINATE | At least one UNKNOWN | Preserve known role result |

DOUBLE_PSP is a proposed classification, not evidence of superior expectancy. Baseline allows different references to qualify C1 and C2; same-reference double PSP is a separate research variant. A known MATCH remains usable for an either-role rule even if the other role is UNKNOWN.

### 4.3 Multi-market aggregation

Evaluate each reference independently per role. ANY_REFERENCE succeeds on one known match; fails only when all configured references are known nonmatches; otherwise UNKNOWN. ALL_REFERENCES fails on any known nonmatch; succeeds only when all match; otherwise UNKNOWN. MINIMUM_REFERENCE_COUNT succeeds when matches reach k, fails when matches plus unknowns cannot reach k, otherwise UNKNOWN. Apply minimum eligible reference count before success. WEIGHTED_SCORE uses configured positive weights; require complete known observations for gating in v0.1, otherwise UNKNOWN. Excluded doji is a known nonmatch for quorum, but excluded from descriptive density denominator. Report denominator, missing count and excluded count explicitly; zero eligible denominator means undefined score.

Score = opposing eligible references / available eligible references. This is descriptive divergence density, not a win probability.

| NQ | ES | YM | Density |
|---|---|---|---|
| Bullish | Bearish | Bearish | 1.0 |
| Bullish | Bearish | Bullish | 0.5 |
| Bullish | Bullish | Bullish | 0.0 |

Reference mappings: MNQ→NQ with ES/YM; MES→ES with NQ/YM; MYM→YM with NQ/ES; MGC→GC with SI (experimental); M2K→RTY with ES/NQ (experimental). Full-size analytical contracts and micro execution contracts must have explicit roll mappings; never assume identical prices or liquidity.

### 4.4 Confirmation composition

| Policy | Requirement after valid parent |
|---|---|
| MODEL_ONLY | No cross-market gate |
| MODEL_AND_PSP | PSP MATCH |
| MODEL_AND_SMT | SMT MATCH |
| MODEL_AND_EITHER | At least one MATCH |
| MODEL_AND_BOTH | Both MATCH |
| MODEL_WITH_CONTEXT | Record evidence, never gate |

Use three-valued logic: OR succeeds on a known true, AND fails on a known false, unresolved cases UNKNOWN. REQUIRED gates fail closed at the decision deadline if unresolved. DISABLED is a no-op. CONTEXT_ONLY records observations without changing signal eligibility, timing, stops or targets.

## 5. Stage requirements

1. Resolve instrument group, actual contracts, timeframe and exchange calendar. Use canonical UTC interval start/end plus calendar/profile identity. Calendar months and weeks are not fixed Durations. Respect holidays, DST, maintenance breaks and session boundaries from the existing aggregator.
2. Require completed, validated OHLC bars for exactly matching intervals. Never join by TA4J index, forward-fill, substitute a nearby candle, or use unfinished bars. Validate high/low bounds, tick metadata and data revision. Missing intervals remain UNKNOWN.
3. Observe pairwise candle directions using actual availability times. Deduplicate by instrument pair, contract identities, interval, role-independent observation revision and configuration version. Retain immutable observations for audit.
4. Attach only to the parent's exact C1/C2 interval keys and generation. Require valid closure and configured parent CISD. For JadeCap experimental adapter, use outside-bar previous/current roles and a valid JadeCap parent instead of pretending it is TTFM; explicit adapter configuration required.
5. Aggregate role evidence and evaluate confirmation policy as of the strategy decision. Availability = max(primary bar availability, reference bar availability, parent availability); for aggregation include every observation actually required for the decision. Never backdate late evidence. Preserve the reference identities and as-of timestamp.
6. Publish context to existing strategy and risk engine. No independent orders. If required evidence arrives after an entry window closes, record missed opportunity; do not retroactively fill or extend the window.
7. Invalidate attachments when parent fails, expires or is superseded. Raw candle observations remain historical facts; corrections create new revisions, not rewritten historical decisions.

Example: NQ available 10:00:00.100, ES 10:00:00.350, parent CISD 10:05:00.100. Attached evidence is usable no earlier than 10:05:00.100. A 10:00 opening fill is impossible using that evidence.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> WAITING_FOR_BARS
 WAITING_FOR_BARS --> BARS_ALIGNED: valid interval snapshot
 WAITING_FOR_BARS --> UNKNOWN: deadline / missing data
 BARS_ALIGNED --> PSP_EVALUATED: classify pair
 PSP_EVALUATED --> WAITING_FOR_PARENT: parent not yet valid
 PSP_EVALUATED --> ATTACHED_TO_SETUP: parent valid
 WAITING_FOR_PARENT --> ATTACHED_TO_SETUP: matching parent confirmed
 ATTACHED_TO_SETUP --> CONTEXT_AVAILABLE: aggregate as of decision
 UNKNOWN --> CONTEXT_AVAILABLE: publish unknown context
 WAITING_FOR_PARENT --> EXPIRED: retention deadline
 CONTEXT_AVAILABLE --> INVALIDATED: parent invalidated
 CONTEXT_AVAILABLE --> EXPIRED: parent expires
 CONTEXT_AVAILABLE --> SUPERSEDED: new parent generation
```

Observation state and attachment state MUST be separate: one immutable pair observation can attach to multiple parent setups. UNKNOWN snapshots may be superseded by later known snapshots before the decision deadline; past decisions remain immutable. Parent invalidation takes precedence over new eligibility at the same logical event time. Deterministic event ordering: availability timestamp, source sequence, event type priority, stable ID. A parent invalidation must notify the existing order manager; PSP itself does not cancel or liquidate orders. Retain bounded live caches and persist audit events for replay. Retention follows parent horizon and configured historical replay requirements.

## 7. Implementation outline (TA4J)

```text
crossmarket/
  synchronization/ CrossMarketBarSynchronizer, AlignedBarSnapshot
  smt/             SmtDivergenceDetector, SmtDivergenceEvent
  psp/             CandleDirectionResolver, PspDetector, PspEvent,
                   PspAggregationPolicy, PspContextEvaluator,
                   PspConfirmationRule, PspLifecycleEngine, PspMetricsPublisher
  confirmation/    CrossMarketConfirmationContext, CrossMarketConfirmationPolicy
```

Reuse existing SMT synchronizer through an adapter if its contract differs. Do not merge detection algorithms. Spring configuration should instantiate stateless detectors and a bounded, thread-safe lifecycle repository; partition events by parent/instrument group. Use decimal-backed TA4J Num and BigDecimal for financial values. Illustrative contracts (imports omitted; compile against pinned project TA4J version):

```java
public enum CandleDirection { BULLISH, BEARISH, DOJI }
public enum Evidence { MATCH, NO_MATCH, UNKNOWN }
public enum PspCandleRole {
    CANDLE_ONE, CANDLE_TWO, CANDLE_THREE_EXPERIMENTAL
}
public enum PspUsageMode { DISABLED, CONTEXT_ONLY, REQUIRED }
public enum PspAggregationPolicy {
    ANY_REFERENCE, ALL_REFERENCES, MINIMUM_REFERENCE_COUNT, WEIGHTED_SCORE
}
public enum CrossMarketConfirmationPolicy {
    MODEL_ONLY, MODEL_AND_PSP, MODEL_AND_SMT,
    MODEL_AND_EITHER, MODEL_AND_BOTH, MODEL_WITH_CONTEXT
}
public record IntervalKey(String calendarId, String timeframe,
                          Instant start, Instant end) {}
public record AvailableBar(String instrument, String contractId,
    IntervalKey interval, Bar bar, BigDecimal tickSize,
    Instant availableAt, boolean closed, long revision) {}
public interface CrossMarketBarSynchronizer {
    Optional<AvailableBar> find(String instrument, IntervalKey key,
                                Instant asOf);
}
public final class CandleDirectionResolver {
    public CandleDirection resolve(Bar bar) {
        if (bar.getClosePrice().isGreaterThan(bar.getOpenPrice()))
            return CandleDirection.BULLISH;
        if (bar.getClosePrice().isLessThan(bar.getOpenPrice()))
            return CandleDirection.BEARISH;
        return CandleDirection.DOJI;
    }
}
public final class PspDetector {
    private final CandleDirectionResolver resolver =
        new CandleDirectionResolver();
    public boolean isDivergent(Bar primary, Bar reference) {
        if (!primary.getBeginTime().equals(reference.getBeginTime())
            || !primary.getEndTime().equals(reference.getEndTime()))
            throw new IllegalArgumentException("Unaligned candle intervals");
        var a = resolver.resolve(primary);
        var b = resolver.resolve(reference);
        return a != CandleDirection.DOJI && b != CandleDirection.DOJI && a != b;
    }
}
```

The boolean detector is the zero-threshold kernel only. The production wrapper validates canonical interval, completeness, revision, as-of availability and minimum body size using each instrument's tick size, returning UNKNOWN for unavailable inputs. Snapshot Bar values must be immutable or copied from mutable live series. Normalize TA4J timestamps to canonical instants before comparing if the pinned API uses zoned timestamps.

```java
public record PspEvent(
    String eventId, String primaryInstrument, String referenceInstrument,
    String parentSetupId, String parentGeneration, String timeframe,
    PspCandleRole candleRole, CandleDirection primaryDirection,
    CandleDirection referenceDirection, Instant intervalStart,
    Instant intervalEnd, Instant observedAt, Instant availableAt,
    Instant validUntil) {}
public record PairObservation(String observationId, IntervalKey interval,
    String primaryContract, String referenceContract, Evidence evidence,
    String reason, Instant availableAt, long revision) {}
public record RoleEvidence(PspCandleRole role, Evidence result,
    int matches, int knownNonmatches, int unknown, int excluded,
    Optional<BigDecimal> density, List<String> observationIds) {}
public record CrossMarketConfirmationContext(String parentSetupId,
    String parentGeneration, List<RoleEvidence> pspRoles,
    Evidence psp, Evidence smt, Instant asOf) {}
public interface PspContextEvaluator {
    CrossMarketConfirmationContext evaluate(ParentSetupSnapshot parent,
                                            Instant asOf);
}
public interface PspConfirmationRule {
    Evidence evaluate(CrossMarketConfirmationContext context,
                      CrossMarketConfirmationPolicy policy);
}
```

ParentSetupSnapshot is an adapter to the existing parent contract, carrying direction, exact role intervals, validity, availability and generation. PspEvent represents a positive attachment; PairObservation preserves negative and unknown results. Defensive-copy lists in production records. Stable IDs use canonical serialization and deterministic hashing. Persist configuration version, source revisions, decision time and rejection reason. No external LLM or Python dependency is required for the implementation.

Micrometer counters/timers: `trading.psp.evaluated`, `trading.psp.detected`, `trading.psp.attached`, `trading.psp.rejected`, `trading.psp.expired`, `trading.psp.reference.missing`, `trading.psp.alignment.failure`, `trading.psp.confirmation.duration`, `trading.psp.smt.overlap`. Use bounded strategy, timeframe, candle-role, group and reason tags; never tag setup IDs. Measure context-only overhead and reference delay separately. Use structured SLF4J audit logs for IDs.

## 8. Relationship to TTFM and existing specifications

| Component | Contract / integration |
|---|---|
| Fractal Model | Owns C1/C2 identities, closure, direction and parent validity |
| Protected Swing | Owns structural origin, invalidation and supersession |
| Point of Interest | Owns FVG/swing/CISD ranking and reaction lifecycle; PSP may be optional confirmation context |
| SMT | Shared synchronization, independent structural evidence and lifecycle |
| Positional Entry | Consume only evidence already available before order eligibility; never force a fresh retracement |
| Scalping | 15M role evaluation, 1M entry; no new bias rule |
| Daily Expansion | 1H/5M or 4H/15M profiles |
| Weekly Expansion | Daily role evaluation, hourly entry; calendar-aware weekly parent |
| JadeCap | Experimental previous/current outside-bar adapter; disabled by default, independent EQ entry unchanged |

```mermaid
flowchart TD
 A[Scalping / Daily / Weekly / JadeCap] --> B[Market structure: Fractal / Protected Swing / CISD / FVG / EQ]
 B --> C[Point of Interest]
 C --> D[Cross-market confirmation]
 E[Shared synchronizer] --> F[SMT]
 E --> G[PSP]
 F --> D
 G --> D
 D --> H[Positional Open / CISD / FVG Limit / EQ Limit]
 H --> I[Portfolio risk / backtesting / IBKR]
```

Integration is additive; existing strategy configuration and specifications remain unchanged. In CONTEXT_ONLY, asynchronous evidence collection must not block the existing execution path. In REQUIRED mode, missing evidence may reject a candidate but cannot reverse direction, change structural stop or silently switch entry policy. For Positional Open, use the existing causal next-bar/quote execution convention and opening deadline; if evidence arrives too late, record a missed opening rather than backfill. For POI, avoid circular dependencies: POI reaction may supply parent context, but raw PSP detection cannot depend on a POI confirmation that itself requires PSP.

## 9. Decisions and open items

| Item | v0.1 decision / open question |
|---|---|
| Architecture | Separate logical PSP and SMT detectors; shared data infrastructure |
| Baseline | Disabled globally; CONTEXT_ONLY when enabled |
| Roles | C1/C2 supported; C3 experimental |
| Double PSP | Proposed classification; same-reference variant to test |
| Doji | Exact zero excluded; minimum body threshold optional |
| Missing data | UNKNOWN; no forward fill; required gates fail closed |
| Aggregation | ANY_REFERENCE baseline; compare all/count/weighted |
| Reference wait | Proposed 5 seconds; validate against feed latency and strategy deadlines |
| Direction | Inherit parent direction; no override |
| Metals | GC/SI experimental; validate session overlap and correlation stability |
| JadeCap | Experimental adapter; independent behavior unchanged |
| Source uncertainty | Exact PSP swing qualification, reference selection and role interpretation require primary-source review |
| Data revisions | Immutable decision history; correction events versioned |

Implementation milestones: M1 shared synchronization; M2 direction resolver; M3 C1/C2 detection; M4 aggregation; M5 parent lifecycle; M6 context-only SMT/PSP collection; M7 comparative backtests; M8 optional filters; M9 metals/JadeCap research. Do not promote a filter merely because its in-sample win rate increases.

## 10. Test and validation plan

### 10.1 Unit and integration tests

JUnit 5 / Mockito, proposed ≥90% core branch coverage. Test all direction combinations, exact doji, threshold equality, instrument-specific tick sizes, missing primary/reference, invalid OHLC, unclosed bars, mismatched intervals, DST/holidays, session breaks, calendar months, contract roll, different TA4J indices, duplicate and out-of-order events, late reference, correction revision, C1 before parent, C2 attachment, C3 disabled, double PSP across same/different references, all aggregation truth tables, zero denominator, quorum, weighted score, all confirmation policies, parent invalidation/supersession, cache expiry and concurrent replay. Test context-only equivalence to disabled baseline (identical signals, orders, fills and timing). Test required mode fail-closed and Positional Open deadline. Test JadeCap disabled and adapter isolation. Replay identical inputs twice and compare deterministic event and trade outputs. No actual tests have been executed in this specification.

### 10.2 Qualitative source fixtures

Three reported video examples: (1) NQ/ES/YM intraday C1/C2 PSP; (2) NQ/YM daily/hourly PSP followed by continuation SMT; (3) NQ/YM monthly/daily June candle context and expansion toward earlier monthly liquidity. Build synthetic fixtures for these relationships; original OHLC, entries, stops, returns and timestamps are not verified. Do not treat fixtures as historical trades.

### 10.3 Experimental matrix (all 16 experiments)

| ID | Configuration |
|---|---|
| A | Existing TTFM baseline |
| B | Baseline + Candle 1 PSP |
| C | Baseline + Candle 2 PSP |
| D | Baseline + either C1 or C2 PSP |
| E | Baseline + double PSP |
| F | Baseline + SMT |
| G | Baseline + PSP or SMT |
| H | Baseline + PSP and SMT |
| I | PSP against ES only |
| J | PSP against YM only |
| K | PSP against both ES and YM (ALL_REFERENCES) |
| L | PSP with minimum candle-body filter |
| M | PSP + Positional Open |
| N | PSP + POI hierarchy |
| O | JadeCap with optional PSP filter |
| P | GC/SI precious-metals PSP |

For I–L hold the parent, entry and exit policies fixed; for M/N/O compare matched policy-specific baselines without PSP; P uses a matched MGC baseline. Also compare against single-market body-strength filter, same-reference double PSP and latency sensitivity. Pre-register role, reference, session and threshold choices. Use identical causal parent setup universe, data availability, contract rolls, risk limits and execution assumptions. Report both conditional expectancy and total return/opportunity cost; account for correlated trades and shared portfolio exposure. Keep chronological train/validation/test partitions and walk-forward folds; tune only training data, freeze parameters before out-of-sample evaluation. Purge overlapping holding horizons and use session/week block bootstrap or other dependence-aware confidence intervals; report multiple-comparison adjustments.

### 10.4 Hypothetical comparison (not empirical)

Assume fixed 2R winners and 1R losers. Costs constant 0.05R per trade for illustration only.

| Policy | Trades | Winners | Losers | Win rate | Gross E | Gross total | Net E | Net total |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Baseline | 1000 | 400 | 600 | 40% | 0.20R | 200R | 0.15R | 150R |
| PSP | 600 | 270 | 330 | 45% | 0.35R | 210R | 0.30R | 180R |
| SMT | 500 | 240 | 260 | 48% | 0.44R | 220R | 0.39R | 195R |
| PSP + SMT | 300 | 165 | 135 | 55% | 0.65R | 195R | 0.60R | 180R |

| Cost per trade | Baseline total | PSP total | SMT total | Both total |
|---:|---:|---:|---:|---:|
| 0.00R | 200R | 210R | 220R | 195R |
| 0.05R | 150R | 180R | 195R | 180R |
| 0.10R | 100R | 150R | 170R | 165R |
| 0.25R | −50R | 60R | 95R | 120R |

Higher expectancy per trade need not imply higher aggregate return. These numbers reproduce the analysis's hypothetical simulator, not a profitability forecast.

### 10.5 Metrics and acceptance

Measure PSP occurrence, C1/C2/double frequency, SMT overlap, per-reference contribution, missing-data rate, confirmation latency, missed expansion rate, net expectancy, MAE/MFE, trade count, fill rate, realized R, drawdown, risk-adjusted returns, session/regime breakdown and incremental portfolio drawdown. Report UNKNOWN separately from NO_MATCH. Measure paired differences in outcomes on common parent setups, including zero return for skipped opportunities in opportunity-level analysis.

Sample planning: n ≈ (1.96 × σ / ε)^2; for σ=1.5R, rounded up: ±0.20R → 217, ±0.10R → 865, ±0.05R → 3458 independent trades. Dependence and multiple tests may require more. These are precision estimates, not statistical power guarantees for paired differences.

Proposed promotion gate: deterministic replay and all critical causal tests pass; no baseline changes in context-only mode; sufficient out-of-sample evidence with positive net incremental opportunity-level expectancy and confidence interval reported; drawdown within existing portfolio budget; robust cost/latency stress; paper trading before live activation. If evidence is inconclusive, retain context-only. No fixed sample size alone establishes an edge.

## 11. Cost model

PSP does not create orders or change the shared cost engine. Use actual contract tick size and tick value effective at execution, quantity, IBKR commissions, exchange/regulatory fees, spread and simulated slippage. For illustration MNQ commonly has 0.25 index-point tick / $0.50 per tick; MGC commonly has $0.10 per ounce tick / $1 per tick. Verify effective exchange specifications and broker fees before use; these examples are not live quotes.

InitialRiskUSD = abs(Entry − Stop) / TickSize × TickValue × Quantity.

RoundTripCostUSD = entry fees + exit fees + modeled spread/slippage costs not already embedded in fill prices.

CostR = RoundTripCostUSD / InitialRiskUSD.

NetR = GrossR − CostR; E_net = p × meanWinR − (1−p) × meanLossR − meanCostR for binary outcomes; for partial/time exits use mean realized net R directly. TotalR = sum(net R_i); N × E_net only under the corresponding sample mean or hypothetical expectation. Avoid double-counting spread/slippage already included in fills. Use BigDecimal, explicit rounding policy and tick-aligned executable prices; reject zero risk. Report USD P&L separately from summed R because risk per trade varies.

Example: MNQ one contract, 40-point stop distance, 160 ticks × $0.50 = $80 initial risk. Hypothetical $4 all-in round-trip cost = 0.05R; 2R gross win becomes 1.95R, −1R gross loss becomes −1.05R. This is an illustrative cost, not an IBKR fee quote.

Preserve existing next-bar-open market fill convention, causal order eligibility, conservative same-bar stop/target ordering and separate limit fill model. Quote replay is preferred for opening latency; never assume a historical open remains executable after evidence arrives. Stress fees, spread, slippage, reference delay and missing-data scenarios independently. Market data subscription and infrastructure costs may be reported separately from per-trade execution costs.

## 12. Non-goals

No standalone PSP strategy; no directional override; no new stop/target or order execution algorithm; no mandatory SMT coupling; no automatic reference selection from future correlations; no retroactive fills or candle alignment by index; no proprietary indicator reconstruction; no unverified C3 or metals rule enabled by default; no changes to existing specifications; no profitability guarantee or production deployment authorization.

## 13. Source references

1. TTrades, *Using PSP to Confirm Swing Points (TTFM)*, original video: https://www.youtube.com/watch?v=ZAEgtvsD-qQ — preceding analysis reported August 1, 2026 and 8:01 duration; metadata not independently rechecked for this specification.
2. Official TTrades educational site: https://ttrades.com/ — general resource locator, not a verified exact lesson URL. Prior analysis reported an official free-course listing after SMT Divergence.
3. Detailed secondary lesson notes referenced in the preceding 15-section analysis — exact URL unavailable in the current context; three qualitative examples reported there. No original transcript, video stream or presentation directly inspected for this specification.
4. Existing FractalModelComponent–Specification.md and PointOfInterestComponent-Specification.md: local copies inspected for the established 13-section structure. Related Protected Swing, SMT, Positional Entry, Scalping, Weekly Expansion and JadeCap specifications are integration targets; exact API compatibility remains to be checked against the codebase.

Traceability to the 15-section analysis: definitions and comparisons (sections 1–4) → §4; multi-market and SMT composition (5–6) → §§3–5; examples (7) → §10; workflow/timeframes (8–9) → §§2–5; Java/YAML (10–11) → §§3,7; lifecycle (12) → §6; backtesting (13) → §§10–11; integration and recommendations (14–15) → §§8–9. All mathematical rules, thresholds, contracts, diagrams and experimental designs are engineering interpretations. Java examples are not compiled; no empirical backtest has been run. Primary-source verification remains an open item before claiming exact fidelity to TTrades.
