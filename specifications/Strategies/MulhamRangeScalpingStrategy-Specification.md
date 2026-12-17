# Mulham Range Scalping Strategy — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, IBKR execution adapters; TTFM 2027 v0.7.  
**Source:** Mulham Trading, *If You Only Have $40 To Trade With, Do This Every Day*.  
**Notation:** S = source concept from preceding timestamped analysis; E = engineering formalization; P = proposed research variant; I = inherited existing contract. MUST denotes proposed software acceptance requirement, not a verified trading edge. All new consumers disabled by default. Existing files unchanged.

## 1. Purpose and scope

Implement independent multi-market structural continuation profile, initially GC/MGC research then MNQ/NQ; source demonstrates EUR/USD and gold. S: M15 weakness plus strength, pullback toward key level, partial FVG preferred, alternative M15 limit or M15/M1 rectangle; source mentions M2/M3 alternatives. S: personal vs funded account, fixed fractional risk, quality over quantity and avoiding revenge trade. E: all precise thresholds, lifecycle, risk and fill models. Reuse three new components and existing POI, structure and market services. Not another VWAP mean-reversion or engulfing strategy. No claim of profitability or $40 feasibility.

## 2. Model overview

```mermaid
flowchart TD
 A[Calendar and known liquidity] --> W[Weakness]
 W --> B[Opposing BOS strength]
 B --> R[Freeze directional range]
 R --> P[POI + favorable location]
 P --> S[Confirmed pullback swing]
 S --> L[Entry A: resting limit]
 S --> X[Entry B: additional weakness rectangle]
 X --> C[Subsequent M1 close]
 C --> I[Next executable open or midpoint limit]
 L --> G[Risk reservation and execution]
 I --> G
 G --> O[Bracket / exit / reconcile]
```
Risk reservation occurs before each actual order submission (diagram groups execution). Independent modes, never submit both from one range baseline.
```text
LONG                          SHORT
H ------BOS/target            H ------weakness/stop
        /\    / target               \    / pullback high (limit)
EQ ----/--\--/---------       EQ ------\--/-----------
      /   [POI] v retest                  \/
L ---v weakness/stop          L ----------BOS/target

RECTANGLE SHORT                 RECTANGLE LONG
H +------------------+ stop    C +------------------+ entry edge
  | upper rectangle  |           | lower rectangle  |
C +------------------+ edge    L +------------------+ stop
                 \ c<edge                     / c>edge
```
Original conceptual illustrations, not source chart screenshots. Entry A and B share range but different price and protective stop; relative win rate and RR unverified.

## 3. Configuration

```yaml
trading:
  strategies:
    mulham-range-scalping:
      version: "0.1"
      enabled: false
      mode: BACKTEST_ONLY
      instruments: [MGC, GC, MNQ, NQ]
      timeframes: { structure: M15, confirmation: M1, execution: M1 }
      range:
        require-weakness: true
        require-strength: true
        require-key-level-context: true
        minimum-sweep-ticks: 1
        minimum-bos-ticks: 1
        expiration-bars: 20
      weakness:
        wick-sweep-enabled: true
        body-reclaim-enabled: false
        require-candle-color: false
      strength:
        require-confirmed-bos: true
        displacement-filter-enabled: false
        atr-period: 14
        minimum-displacement-atr: "1.0"
      price-position:
        enabled: true
        long-maximum-position: "0.50"
        short-minimum-position: "0.50"
        allow-equilibrium: true
      poi:
        types: [FAIR_VALUE_GAP]
        require-partial-mitigation: true
        allow-fully-mitigated: false
        maximum-size-atr-filter: false
        maximum-size-atr: "1.5"
      entry:
        mode: PULLBACK_LIMIT
        require-confirmed-pullback-swing: true
        limit-expiration-bars: 10
        maximum-active-orders: 1
      rectangle:
        enabled: false
        component-reuse: GEOMETRY_ADAPTER
        require-vwap-evidence: false
        require-candle-color: true
        minimum-width-ticks: 2
        expiration-bars: 30
        new-extreme-policy: REJECT
        retracement-enabled: false
        retracement-ratio: "0.50"
      risk:
        risk-policy: FIXED_FRACTIONAL
        minimum-net-reward-risk: "1.5"
        stop-buffer-ticks: 1
        maximum-trades-per-session: 3
        maximum-positions-per-instrument: 1
        target-mode: RANGE_EXTREME
        allow-stop-widening: false
        break-even-enabled: false
      execution:
        market-fill-policy: NEXT_EXECUTABLE_OPEN
        limit-fill-policy: CONSERVATIVE_PRICE_THROUGH
        slippage-ticks-per-side: 1
        same-bar-resolution: STOP_FIRST
        fee-source: BROKER_SCHEDULE
      confluence:
        fractal-model: false
        protected-swing: false
        smt-divergence: false
        psp-divergence: false
        vwap-deviation: false
        engulfing-candle: false
      session:
        timezone: America/New_York
        use-exchange-calendar: true
        allow-overnight: false
        flatten-before-close-minutes: 5
```
Risk fraction, daily loss limits, margin, account-specific allowed drawdown MUST be supplied/approved by shared risk service; no defaults enabling live. Validate positive counts/ticks, .5 threshold symmetry, allowed modes, compatible TF aggregation and account policy. RECTANGLE mode requires rectangle.enabled; baseline limit only. M2/M3 research separate, M1 execution stream remains canonical. Session all eligible by source, proposed exchange cutoff; comparable Asia/London/NY windows independently tested.

## 4. Definitions

Reference Q known before weakness; tick t. Long L<=Q−t and C>Q, short H>=Q+t and C<Q; body break and immediate reclaim optional. Strength long close>=B+t, short close<=B−t (B previously known opposing swing); pair strictly after weakness. See WeaknessStrength spec for timing and ranking. Range extrema from origin through BOS inclusive, EQ=(H+L)/2, PP=(P−L)/(H−L), exact threshold comparisons; freeze range. Long discount, short premium; 50% mandatory proposed.

Bullish 3-bar FVG: high of first < low of third; zone [first high, third low]. Bearish: low of first > high of third; zone [third high, first low]. Available only after third close. For bearish mitigation from below, M=clamp((max subsequent high−F_L)/(F_H−F_L),0,1); bullish from above M=clamp((F_H−min subsequent low)/(F_H−F_L),0,1). Maintain penetration since creation, not current price; first touch M=0 boundary, full fill M=1 equality. Baseline 0<M<1 at qualifying swing and order submission; after submission full mitigation cancels only prospectively (ordered prior fills cannot be undone). Track full breach separately. FVG width/preceding M15 Wilder ATR optional; reject missing ATR if required. Pullback swing confirmed by causal existing swing service (fallback 2 left/2 right), no hindsight first-touch entry. Key price is confirmed swing extreme inside range and FVG. POI origin requirement different from pullback FVG.

Rectangle short [C,H] from bullish sweep/rejection candle; long [L,C] from bearish sweep/rejection candle. Confirm strictly below lower/above upper on subsequent completed M1. No VWAP needed. Width >=2 ticks. Opposite extreme breach invalidates before confirmation default. Source example new high stop is P variant, not change to old component.

R = absolute executable entry to frozen buffered structural stop, net RR after costs. Targets range opposite extreme or predefined nearest eligible structural objective or fixed R experiment; never choose after outcome.

## 5. Stage requirements

### 5.1 Range and context
Read canonical M1, aggregate calendar-aligned complete M15 only. Reject truncated setup bars, gaps or stale data. Resolve known liquidity, originating POI before weakness, then matched strength and immutable range as component specs. Require origin touch by weakness at eligible known POI baseline; no arbitrary random range. E02 separate non-range control. Record all evidence and rejection reason. Parent TTFM mode must retain daily permission and cutoffs.

### 5.2 Pullback and POI
Discover directional FVG formed in weakness-to-BOS leg and still partially unfilled at pullback; require source FVG known before pullback bar. If multiple, select first by originating protected swing/POI native ranking when available; independent profile ranks eligible in-range gaps closest to adverse anchor (long lowest midpoint, short highest), tie newest availableAt then ID. Freeze selected POI at selection, no hindsight reranking. Candidate swing must form after range availability, penetrate selected FVG but not fully fill, and be confirmed before order. Recheck historical maximum mitigation and price location at confirmation; key level must be in bounds inclusive and threshold pass. No POI -> wait. Other order-block/engulfing modes source mentions but only existing Engulfing zone adapter experiment enabled; order-block remains blocked pending formal contract. FVG-size filter optional.

### 5.3 Entry A — PULLBACK_LIMIT
Submit resting buy at confirmed pullback low or sell at confirmed pullback high; no order before right-side swing confirmation. Stop baseline adverse range extreme plus one tick outward; alternative qualified structural swing chosen causally before submission only. Target opposite range extreme frozen. Limit expiry 10 subsequent M1 completed bars after submission (and hard parent/session/range cutoff); never fill on earlier touch. Buy limit price-through >=1 tick below limit, sell >=1 tick above limit in OHLC-only replay; use conservative fill at limit, executable bid/ask/queue and latency with finer data. If market already crosses price at submission, treat as marketable limit with real executable price or reject, never retrofill. Order price snap buy FLOOR/sell CEILING then check room and position. If objective touched before fill, cancel; ambiguous simultaneous entry/target use pessimistic ordering, no favorable target without post-fill evidence.

### 5.4 Entry B — WICK_RECTANGLE_CONFIRMATION
After pullback swing confirmed and fresh, wait for additional M15 color-specific sweep/reclaim of key level. Require direction and known key before candle start; no dual sweep. Freeze extreme-to-close zone; strict 1M close beyond inner edge after parent availability, no constituent bar. Default strict outer breach invalidates (even if same bar confirms); 30 subsequent complete M1 bars, final eligible unless exclusive cutoff. Separate geometry adapter below is necessary because legacy WeaknessCandle requires actual VWAP evidence. Do not populate null/fake band or alter legacy create API. Under P new-extreme policy, preserve immutable rectangle; allow strict outer breach only while original range remains valid and before cutoff; track adverse extreme in independent progress, freeze stop reference at confirmation, including confirming bar extreme (last known completed bar). If extreme breaches parent range or POI invalidation, reject regardless. Baseline REJECT. After confirmation never widen stop; cancel pending if frozen stop reference breached. This implements 18:17–18:34 alternative without changing existing strict rectangle lifecycle. Optional confirmation color is separate experiment.

Market baseline next executable M1 open (source uses confirming close; historical close fill unjustified). If same timestamp, explicit sequence must place execution after decision; otherwise next later open. Optional midpoint limit at midpoint of confirming candle FULL_RANGE (H+L)/2, alternative BODY midpoint separate arm; price snapping, expiry 10 M1 and no hindsight. Source mentions midpoint but exact geometry ambiguous. Stop beyond immutable original extreme or P frozen new extreme; target same structural objective, or nearest known directional objective for LTF variant as source describes. Freeze at signal.

### 5.5 Risk and execution
Before order atomic portfolio reservation, integer contracts, remaining daily/evaluation loss, margin, session and native permission, net RR>=1.5, positive stop/target distance, no chasing. Stop snap long FLOOR/short CEILING, target toward entry (long FLOOR/short CEILING). For fixed R use actual executable fill, not planned entry. Gap through bracket => skip market intent; actual late fills cannot be erased; protect then exit if ineligible. No simultaneous A/B orders baseline; paired independent backtests only, combined allocation variant requires separate budget. Max 3 first-filled logical intents per session, 1 position/instrument; aggregate GC/MGC. Broker-side bracket protects partial quantity, stop-market gaps may worsen loss. No averaging down. Exit stop, target, cutoff, risk or revoked required parent permission; schedule flatten before actual exchange close; reconcile before rearming. No new entries when execution uncertain.

### 5.6 Source examples and synthetic fixture
| Timestamp | Reported example | Test interpretation |
|---|---|---|
| 09:56–13:02 | EUR/USD partial imbalance limit, ~8R described | Confirmed swing, no assumed second entry |
| 13:03–14:37 | Imperfect range, ~2.5R | weaker displacement comparison |
| 14:38–16:50 | Rectangle, 3–3.5R favorable then retrace | MFE not realized break-even |
| 16:51–18:43 | Gold 2.6R limit and 4.8R rectangle, both targets described reached | independent paired arms, new-high stop variant |

Synthetic short H=2020 L=2000 EQ=2010; FVG [2012,2018] known before pullback; swing high=2016 -> M=4/6, PP=.8. Sell limit 2016, stop 2020.1, target 2000: gross 16/4.1≈3.90R. Later bullish sweep O=2015.2,H=2016.3,C=2015.8, known 2016, rectangle [2015.8,2016.3]; subsequent M1 close=2015.7, high=2016.2; executable sell=2015.6, stop=2016.4, target=2000 => gross 19.5R before costs (illustrative, not video result). If high=2016.4 on confirmation bar, strict invalidation wins; P new-extreme policy would freeze 2016.4 and buffered stop 2016.5 if all other gates pass. Bullish mirror around 2010: range same, swing low=2004, FVG [2002,2008], mitigation 4/6, buy 2004 stop1999.9 target2020; bearish sweep low2003.7 close2004.2, subsequent close2004.3. All examples assume upstream eligibility.

### 5.7 Account framework
S: fixed fractional sizing only as equity changes, avoid revenge sizing, compare 50–100 trades, asymmetry and variance. No assumption that scalping is safer, or that higher win rate warrants more risk. AccountRiskPolicy validates actual current equity, loss floor, fees, buying power and drawdown semantics. No recommendation to fund account or buy evaluation. Research only.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> IDLE
 IDLE --> WEAKNESS
 WEAKNESS --> RANGE_ACTIVE: Strength
 RANGE_ACTIVE --> POI_SELECTED
 POI_SELECTED --> PULLBACK_CONFIRMED
 PULLBACK_CONFIRMED --> LIMIT_ARMED: A
 PULLBACK_CONFIRMED --> RECTANGLE_ARMED: B
 RECTANGLE_ARMED --> CONFIRMED: Subsequent close
 CONFIRMED --> ORDER_PENDING: Risk approved
 LIMIT_ARMED --> ORDER_PENDING: Risk approved
 ORDER_PENDING --> IN_TRADE: Fill
 IN_TRADE --> EXIT_PENDING
 EXIT_PENDING --> DONE: Flat reconciled
 RANGE_ACTIVE --> EXPIRED: Breach, objective or cutoff
 POI_SELECTED --> EXPIRED
 PULLBACK_CONFIRMED --> EXPIRED
 RECTANGLE_ARMED --> EXPIRED
 ORDER_PENDING --> EXPIRED: Verified cancel without fill
 DONE --> IDLE
 EXPIRED --> IDLE
```
All pre-entry states also expire on invalidity/deadline or block on data gap; no signals while blocked, replay or expire. Independent execution substates SUBMIT_PENDING, WORKING, PARTIAL, CANCEL_PENDING, FILLED, EXIT_PENDING, CLOSED, RECONCILIATION_REQUIRED. Risk reserve before submit, release only verified cancel/flat. Late fill protect and reconcile. Persist range/POI/rectangle IDs, event sequence, positions, risk reservations and outbox. One logical intent per range baseline. Count attempts on first fill, not submission.

## 7. Implementation outline (Java / Spring Boot / TA4J)

```java
public enum RangeEntryType { PULLBACK_LIMIT, WICK_RECTANGLE_CONFIRMATION,
    RECTANGLE_RETRACEMENT_LIMIT }
public enum NewExtremePolicy { REJECT, TRACK_UNTIL_CONFIRMATION }
public record RangeEntryCandidate(String setupId, HighProbabilityRange range,
    String poiId, String pullbackSwingId, RangeEntryType entryType,
    BigDecimal plannedEntry, BigDecimal stop, BigDecimal target,
    Instant availableAt, Instant expiresAt, List<String> evidenceIds) {
    public RangeEntryCandidate { evidenceIds = List.copyOf(evidenceIds); }
}
public interface MulhamRangeScalpingStrategy {
    Optional<TradeIntent> evaluate(MarketContext context);
}
public record PartialMitigationSnapshot(String poiId, BigDecimal lowerBound,
    BigDecimal upperBound, BigDecimal penetrationExtreme,
    BigDecimal mitigationRatio, boolean fullyMitigated, Instant availableAt) {}
public interface PoiMitigationTracker {
    Optional<PartialMitigationSnapshot> asOf(String poiId, Instant decisionTime);
}
```
TradeIntent refers to platform neutral execution port, not the conflicting GoldProfile- or MomentumSetup-specific records from older docs. Adapt RangeEntryCandidate to platform intent after risk approval; if no neutral type in actual code, introduce namespaced RangeTradeIntent without modifying old records.

New adapter (P) for geometry independent of VWAP:
```java
public record RangeRectangleInput(String candleId, String instrument,
    String sessionId, Direction direction, BigDecimal open, BigDecimal high,
    BigDecimal low, BigDecimal close, String weaknessEventId,
    String rangeId, String keyLevelId, Instant parentEnd, Instant availableAt) {}
public interface RangeRectangleGeometry {
    WickRectangle create(RangeRectangleInput input, Instant exclusiveDeadline);
    boolean closeOutside(WickRectangle rectangle, CompletedBar bar);
    boolean outerBreach(WickRectangle rectangle, CompletedBar bar);
}
public record RangeRectangleProgress(WickRectangle rectangle,
    BigDecimal adverseExtreme, int observedBars, long lastSequence,
    NewExtremePolicy policy) {}
```
Reuse existing WickRectangle record and validated pure extreme-to-close predicates via adapter or extract internal helper only in future implementation (no existing specification edits). Adapter requires real range/weakness/key evidence, instrument/session/availability validation; does not invoke old create with false band metadata. Parent handles lifecycle and new-extreme policy. Pure closeOutside doesn't suppress breach; lifecycle prioritizes according to selected policy. Preserve original isConfirmed/isInvalidated behavior for legacy.

```java
static BigDecimal mitigation(BigDecimal lo, BigDecimal hi,
                             BigDecimal extreme, Direction direction) {
    var width = hi.subtract(lo);
    if (width.signum() <= 0) throw new IllegalArgumentException("FVG width");
    var numerator = direction == Direction.SHORT
        ? extreme.subtract(lo) : hi.subtract(extreme);
    return numerator.divide(width, MathContext.DECIMAL128)
        .max(BigDecimal.ZERO).min(BigDecimal.ONE);
}
```
Use exact numerator comparison to width/zero for full/partial eligibility (rounded ratio reporting only). Risk arithmetic exact ticks and decimal fees. Use existing PointOfInterest, PoiSelectionContext only with authentic parent swing; standalone range-scoped FVG adapter otherwise. Existing FreshStructureEvidence and EngulfingPattern consumed unchanged. Modules: component-weakness-strength, component-high-probability-range, component-price-position, strategy-mulham-range-scalping; shared POI, rectangle, calendar, execution and portfolio. No separate trading engine.

All inputs closed, validated, ordered and available at decision time; use UTC Instant and exchange calendar labels. Same instrument/contract/session/revision; no look-ahead right-hand swing confirmation, forming bars, future extrema or future FVG mitigation. Duplicate identical events ignored, conflicting duplicates or unexpected gaps block and require versioned replay. Persist deterministic IDs (instrument, session, input event IDs, configuration hash, revision), evidence and event sequence; checkpoint and outbox atomically; replay preserves prior decision availability and never retroactively submits orders. Terminal events idempotent. Calendar cutoff exclusive; expiry by scheduled valid bars, no bridging maintenance or roll. At equal timestamps process known broker fills and risk/cutoff before arming, then invalidation before confirmation. Separate immutable evidence from consumer lifecycle state.

Maven module with pure domain core and Spring Boot adapter; immutable validated @ConfigurationProperties, conditional wiring, typed ports for calendar, tick metadata, market snapshot and audit. TA4J DecimalNumFactory-backed BarSeries per contract/timeframe, explicit completed index and availability guard; custom rules for structure, not generic crossings; never convert to double. Pin release and verify adapter API before implementation. PostgreSQL evidence/state/outbox, TimescaleDB canonical bars, bounded cache keyed by data/config revision. Micrometer bounded reason/state counts, processing latency, feed freshness; IDs only in logs/audit. All snippets illustrative, not compiled. JUnit 5, property tests, deterministic replay and legacy parity; target 90% eligibility/lifecycle branch coverage.

## 8. Relationship to TTFM and existing specifications

Dependencies and direction: WeaknessStrength -> HighProbabilityRange -> PricePosition/POI -> A/B entry -> common risk. Compared with Gold VWAP (deviation reversal) this is structure continuation; compared with Gold Engulfing (fresh BOS plus engulfed candle) this is weakness+strength range and FVG pullback. All three independent research profiles. Legacy contracts remain unchanged. Highest-priority integration is POI/Protected Swing/Fractal and existing Scalping; no switching between policies based on hindsight. Use compatible adapter only, do not introduce conflicting TradeIntent types.

| Existing contract | Additive mapping (P) |
|---|---|
| TTFM 2027 v0.7 | Optional profile subordinate to DailyPermission and native daily wick/alignment/objective/cutoffs; no new autonomous authorization |
| Fractal Model v0.5 | Reuse causal C2/C3/C4, CISD and alignment; weakness is not necessarily C2 |
| Protected Swing | Reuse qualified swing and stop evidence; BOS is not necessarily CISD |
| Point of Interest | Use PoiDetector/PoiSelectionPolicy and lifecycle, attach mitigation snapshot; do not replace parentSwingId/generation |
| Fresh Structure / Gold Engulfing | Consume FreshStructureEvidence only after availableAt and isFresh; optional engulfing POI with existing zone modes |
| Wick Rectangle | Existing create(WeaknessCandle) requires VWAP evidence; no fabricated band; separate geometry adapter detailed in strategy |
| Session VWAP | Optional asOf snapshot, different anchor policies and readiness remain independent |
| SMT | Optional synchronized phase-specific evidence, UNAVAILABLE distinct from NONE |
| PSP | Optional candle-direction evidence, UNKNOWN distinct from NO_MATCH |
| Scalping | Hourly permission, 15M structure and native 1M continuation remain; compare alternate entry only |
| Positional Entry | Keep native opening/limit/CISD contracts; range price location is extra evidence, not backdated entry |
| Weekly Expansion | Keep weekly/daily/hourly native hierarchy and deadline; use only matching completed timeframe |
| JadeCap | Keep outside-bar and next-candle rules; distinguish outside bar from multi-bar range |
| Asia Session | Keep Model A hourly and Model B 4H/15M plus native overnight policy; do not impose new strategy flatten on legacy |
| Jdub EMA–VWAP | Optional momentum context, independent cash anchor |
| Mulham Gold VWAP | Independent deviation reversal, no new band or candle-color requirement |
| Mulham Gold Engulfing | Independent fresh BOS/engulfing profile, no mandatory FVG partial mitigation |

Legacy modes DISABLED or OBSERVATION_ONLY must reproduce original decisions, orders and fills exactly. ENTRY_FILTER and CONFLUENCE_FEATURE only after explicit opt-in. Parent permission cannot be overridden by a component. Reuse existing domain types through adapters rather than competing enums; keep independently versioned strategy/profile IDs and portfolio reservation across GC/MGC and correlated markets. Integration is specification-level, not compiled repository validation.

## 9. Decisions and open items

Source formal ambiguities: exact swing/BOS and displacement, whether non-sweep weakness acceptable, color confirmation, exact range anchor, midpoint body/range, POI ranking, new extreme stop, limit execution, source win-rate and trade examples. E defaults intentionally conservative; validate alternatives independently. No verified gold prices/dates, broker execution, funded program terms, actual fees, profitability or source chart parity. Existing read found FreshStructure/Engulfing contracts embedded, not verified standalones. Confirm actual repository API and package names. Test same-model vs paired mode portfolio overlap, do not silently enable legacy.

## 10. Test and validation plan

### 10.1 Shared strategy experiment registry (all 20)

| ID | Experiment | Objective |
|---|---|---|
| E01 | Weakness + confirmed BOS | Baseline |
| E02 | Weakness without BOS requirement | Incremental BOS contribution; separate non-range control |
| E03 | Wick-based weakness | Baseline weakness |
| E04 | Body break and reclaim | Alternative weakness |
| E05 | Candle-color restrictions | Source preference |
| E06 | Displacement ATR filter | Break quality |
| E07 | Premium/discount filter | Location contribution |
| E08 | 50%, 62%, 75% position thresholds | Symmetric location sensitivity |
| E09 | FVG-only POI | Preferred context |
| E10 | Partially mitigated vs unrestricted FVG | Mitigation selectivity |
| E11 | ATR-normalized FVG width | Oversized imbalance |
| E12 | Engulfing candle POI | Alternative context |
| E13 | Pullback limit | Entry A |
| E14 | Wick rectangle | Entry B |
| E15 | Strict invalidation vs new-extreme stop reference | Source difference |
| E16 | M1/M2/M3 confirmation | Timeframe sensitivity |
| E17 | Range objective vs fixed 2/3/4R | Exit sensitivity |
| E18 | Fractal Model / Protected Swing | Structural context |
| E19 | SMT, PSP and VWAP separately and combined | Confluence |
| E20 | Walk-forward portfolio | Robustness, overlap and correlation |

Use same data, fees, latency, risk budget and session rules across paired comparisons. Register variants, hypotheses and trial budget before testing. E02 is a non-range comparator, not a valid range with missing strength. E08 short thresholds .50/.62/.75 and long complements .50/.38/.25. Compare E13/E14 on common eligible parent ranges and report all missed fills rather than conditioning on winners.

Prefer 3–5 years actual contract-specific M1 OHLCV plus ordered tick/quote data if available; first GC/MGC, then NQ/MNQ, EUR/USD only with venue-specific quotes, units and fees. Use exchange calendars, Eastern labels with DST, actual contract months and rollover/delivery exclusions; no adjusted-price fills. No synthetic bars for gaps. Chronological 9-month training / 3-month validation / 6-month OOS, advance 6 months; untouched holdout, purge overlapping parent/trade horizons and embargo if needed. Report all trials, sample counts, signal/limit fill rate, missed trades, net expectancy and R, PF, MAE/MFE, holding time, drawdown, loss streaks, cluster-bootstrap CIs, session/volatility strata, correlation and risk overlap. Fifty to 100 trades (S 4:53) is an initial review horizon, not proof. Predeclare OOS risk limits; positive net OOS expectancy with uncertainty, stability under nearby parameters and execution stress; paper gate and human approval before live. No experiments executed.

### 10.2 Component-specific unit and integration tests

| Test | Expected |
|---|---|
| causal weakness/BOS | only valid sequence |
| range frozen / objective consumed | no resize / expire |
| PP exact EQ / outside | configured pass / reject |
| partial / fully mitigated FVG | accept / reject |
| source FVG formed after pullback | reject |
| no protected swing for standalone | no forged POI parent |
| pullback confirmation late | no prior fill |
| limit touch only / price through | no fill / eligible |
| wick color mismatch / equality | reject / wait |
| rectangle constituent bar | no confirm |
| strict breach + close | invalidate |
| alternative new high | frozen stop at confirmation only |
| range breach under alternate | invalidate |
| midpoint limit missed | no fabricated fill |
| next open gap / net room / qty zero | reject |
| duplicate / competing A/B | one logical intent |
| same-bar stop/target | stop first |
| partial/cancel race/late fill | protect and reconcile |
| account drawdown/margin/data gap | block |
| DST/early close/roll/restart | causal deterministic |
| disabled integration | exact legacy parity |

JUnit examples: assertEquals(0, mitigation(new BigDecimal("2012"),new BigDecimal("2018"),new BigDecimal("2018"),Direction.SHORT).compareTo(BigDecimal.ONE)); assertEquals(PricePositionZone.PREMIUM, pricePosition.evaluate(new BigDecimal("2020"),new BigDecimal("2000"),new BigDecimal("2016")).zone()); integration fixture E15 high 2016.4/close2015.7 yields zero signal strict and frozen buffered stop 2016.5 P variant. Include source-inspired fixtures, latency, partial fills and stress. Walk-forward separately by entry mode; compare total net P&L and exposure, not just winning trade ratios. No execution/testing results claimed.

## 11. Cost model

| Gross win | Break-even pre-cost | With 0.10R cost |
|---:|---:|---:|
| 1.5R | 40% | 44% |
| 2R | 33.33% | 36.67% |
| 2.6R | 27.78% | 30.56% |
| 4.8R | 17.24% | 18.97% |
| 8R | 11.11% | 12.22% |

Hypothetical fixed outcome only. Rectangle illustrative 4.8R vs 2.6R from video is ~85% gross RR difference, not expectancy.

No component itself executes orders. Shared portfolio service applies risk and fee schedule. For entry E, stop S, target T, tick t>0, tick value V>0 and integer quantity Q: gross risk=abs(E−S)/t*V*Q; gross reward=abs(T−E)/t*V*Q. Net loss=gross risk+loss-cost; net win=gross reward−win-cost. Net RR=net win/net loss; break-even p=net loss/(net win+net loss) if net win positive. For constant cost c in R, fixed win W and loss 1R: net expectancy=pW−(1−p)−c; break-even=(1+c)/(W+1). Variable exits use realized P&L and initial risk, no hindsight.

| Instrument | Contract unit | Tick size | Tick value |
|---|---:|---:|---:|
| GC | 100 oz | $0.10/oz | $10 |
| MGC | 10 oz | $0.10/oz | $1 |

Use runtime exchange/broker metadata. Hypothetical MGC 10-tick stop and 26-tick target, $2 round-trip fees and 2 ticks total friction: gross loss $10, win $26, net loss $14, win $22, net RR 1.5714; break-even 38.89%. No broker quote. Avoid double-charging spread/slippage already embedded in fills. Stress 0/1/2/4/8 ticks per side, doubled fees, gaps, partial execution, news and session-dependent liquidity. Narrow stops can make cost/R excessive. Skip zero quantity, inadequate net room or margin; never widen stop or increase risk to force a trade. Actual gap losses can exceed modeled risk.

Personal and evaluation policies are separate from entry signal. Equity-based budget and available loss limit, daily cap, trailing drawdown, margin and program constraints must be verified before order; nominal funded balance is not permitted loss budget. No martingale, revenge size or automatic doubling. Fixed fractional sizing is source concept, not an empirical recommendation. $40 title is not evidence of feasibility; no guarantee of passing evaluations or profits. Use paper only pending validation.

## 12. Non-goals

No guaranteed profits, live deployment, broker routing within components, undocumented source assumptions treated as fact, modifications to existing specifications, or retrospective signals. No screenshot recreation, compiled implementation or backtest results. New policies research only.

## 13. Source references

Primary: https://www.youtube.com/watch?v=W0IDzp_v-1w — Mulham Trading, published September 21, 2026. Prior browser analysis retrieved title, channel, description, chapters and transcript through 18:59. Original chart frames not independently inspected due to advertising interruption; no verified broker fills, exact historical prices or measured win rates. Diagrams are synthetic. Current extraction uses that analysis, not fresh video inspection.

| Timestamp | Source topic |
|---|---|
| 00:32–02:14 | Personal/funded account options |
| 02:15–03:47 | Scalping vs swing stop distance; M15/M1, M2/M3 |
| 03:48–04:58 | Protect capital, fixed percentage, patience |
| 04:59–06:51 | Entry tradeoff and variance |
| 06:52–08:04 | Weakness then strength; body-reclaim alternative |
| 08:05–09:05 | Pullback and key levels |
| 09:06–09:55 | Price position and originating key level |
| 09:56–13:02 | EUR/USD, partial imbalance, limit example, ~8R described |
| 13:03–14:37 | Second short, imperfect range, ~2.5R described |
| 14:38–16:50 | Rectangle, 1M close, optional midpoint retracement, 3–3.5R favorable then retrace |
| 16:51–18:43 | Gold, 50% location, excessive FVG, 2.6R and 4.8R examples, new high stop |
| 18:43–18:59 | Reported targets reached and conclusion |

Chapter headings sometimes lag actual discussion; timestamps follow transcript. Source claims higher/lower win rate, broad-market applicability and example reward/risk are hypotheses, not verified performance. Auto-caption terms such as week/golfing interpreted as wick/engulfing in context. Exact swing strength, displacement threshold, expiration, fees and policies unspecified.

Technical references (previous analysis): https://www.cmegroup.com/markets/metals/precious/e-micro-gold/specs ; https://www.cmegroup.com/markets/metals/precious/gold/specs ; https://ta4j.github.io/ta4j-wiki/Num.html .

Internal references read from Library: MulhamGoldStrategy-Specification.md v0.1; WickRectangleComponent-Specification.md v0.1; SessionVwapDeviationComponent-Specification.md v0.1; MulhamGoldEngulfingStrategy-Specification.md v0.1 (contains FreshStructure and EngulfingCandle contracts); PointOfInterestComponent-Specification.md; Ttfm2027Strategy-SpecificationV0.7.md; FractalModelComponent–Specification.md; ProtectedSwingComponent-Specification.md; SmtDivergenceComponent-Specification.md; PspDivergenceComponent-Specification.md; PositionalEntryComponent-Specification.md; TtfmScalpingStrategy-Specification.md; TtfmAsiaSessionStrategy-Specification.md; TtfmWeeklyExpansionStrategy-Specification.md; JadeCapOutsideBarStrategy-Specification.md; JdubEmaVwapStrategy-Specification.md. No separate FreshStructure file was located; use the embedded contract. All originals unchanged.
