# Wick Rectangle Component — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-10 (ET)  
**Compatibility:** Java 21, Spring Boot, Maven, TA4J, TTFM 2027 v0.7  
**Normative parent:** MulhamGoldStrategy-Specification.md v0.1, §§3–7.  
**Traceability:** SOURCE = video description as recorded in parent; INHERITED = parent engineering contract; PROPOSED = additive research design. No live authorization.

## 1. Purpose and scope

A reusable pure geometry and causal confirmation component for an already qualified weakness candle. SOURCE: freeze 15M extreme-to-close rectangle; wait for 1M close beyond it; stop beyond extreme; fixed-R or inward VWAP target; optional retracement. INHERITED: strict direction predicates, immutability, 2 tick minimum, 30 subsequent bars, extreme breach priority. PROPOSED: lifecycle orchestration, typed rejection events, audit, adaptable timeframe profiles. It does not detect structure or place orders. Do not confuse it with engulfing candle POI, conventional wick, protected swing, CISD, FVG or TTFM C2.

## 2. Model overview

```mermaid
flowchart TD
 A[Known liquidity reference and band touch] --> B[Completed weakness candle]
 B --> C[Freeze extreme-to-close bounds]
 C --> D{Subsequent completed bar}
 D -->|Extreme breached| E[Invalidate]
 D -->|Strict close outside intended edge| F[Confirm once]
 D -->|Inside or equality| G[Wait until expiry]
 G --> D
 F --> H[Strategy risk and execution]
```

Original synthetic diagrams (price vertical, time horizontal):

```text
BEARISH (short)
 2012.0 H  +----------------+  outer edge / extreme
           |  15M rectangle |
 2010.5 C  +----------------+----- inner edge
                     |    |
                     |    x 2010.4 close -> confirm
 2012.1 stop candidate (above H; not to scale)
 wick below inner edge but close >= inner edge -> wait

BULLISH (long)
 1989.6 close               x  -> confirm
 1989.5 C  +----------------+----- inner edge
           |  15M rectangle |
 1988.0 L  +----------------+  outer edge / extreme
 1987.9 stop candidate (below L)
 wick above inner edge but close <= inner edge -> wait
```

The rectangle includes the segment from extreme to close, even if that segment overlaps the candle body. A conventional upper wick H−max(O,C) or lower wick min(O,C)−L is not the same geometry.

## 3. Configuration

```yaml
trading:
  components:
    wick-rectangle:
      version: "0.1"
      enabled: false
      mode: BACKTEST_ONLY
      method: EXTREME_TO_CLOSE
      immutable: true
      setup-timeframe: M15
      confirmation-timeframe: M1
      minimum-width-ticks: 2
      expiration-bars: 30
      invalidate-on-extreme-breach: true
      confirmation: STRICT_CLOSE_OUTSIDE
      simultaneous-event-policy: INVALIDATION_FIRST
      require-same-session: true
      maximum-active-per-instrument: 1
      wick-size-filter:
        enabled: false
        atr-period: 14
        maximum-atr-ratio: "0.75"
      profiles:
        mulham-gold: { setup: M15, confirmation: M1, mode: ENTRY_FILTER }
        ttfm-observation: { setup: M15, confirmation: M1, mode: DISABLED }
  strategies:
    mulham-gold:
      entry:
        policy: NEXT_BAR_OPEN
        max-chase-ticks: 4
        retracement-entry: false
        retracement-timeout-bars: 10
      risk:
        stop-method: RECTANGLE_EXTREME
        stop-buffer-ticks: 1
        target-method: FIXED_R
        target-r: "2.0"
        minimum-net-reward-risk: "1.5"
        max-trades-per-session: 3
```

Parent strategy owns entry and risk fields; do not override legacy defaults. Validate setup > confirmation interval, compatible aligned aggregation, positive tick width and expiry, ATR period >0 and threshold positive, immutable=true and invalidation-first for baseline. Other profiles (e.g. H4/M15, H1/M5, M5/M1) are proposed research only, not promoted native TTFM entry rules. Use exchange calendar not elapsed bars over closures.

## 4. Definitions

Let O,H,L,C be a completed parent with L<=min(O,C)<=max(O,C)<=H. Known reference Q available before parent starts; minimum sweep q ticks, tick size t>0. Bearish weakness H>=Q+qt and C<Q; bullish L<=Q−qt and C>Q. Candle color irrelevant. Upstream detector enforces band touch using prior completed M1 snapshot (see SessionVwapDeviationComponent specification), reference ranking, dual-sweep rejection and same-session warmup.

For SHORT: upper=H, lower=C, width=H−C; confirm when subsequent completed c<lower; invalidate when subsequent h>upper. For LONG: upper=C, lower=L, width=C−L; confirm when c>upper; invalidate when l<lower. Equality on confirmation or outer extreme does not trigger; minimum width inclusive (width>=2t). Invalidation wins when true on same bar even if close confirms. Strict close outside does not require preceding close inside rectangle. No constituent bar of setup can confirm.

ATR normalizer: TR_i=max(H_i−L_i, abs(H_i−C_(i−1)), abs(L_i−C_(i−1))); use Wilder ATR period 14 with arithmetic mean seed, completed parents strictly before setup. Ratio=width/ATR; if filter enabled and ATR missing or zero, reject; threshold inclusive. Filter optional and engineering-only.

Example (synthetic GC/MGC, tick=.10): bearish O=2009.8,H=2012.0,L=2008.0,C=2010.5, known high Q=2011.0, min sweep=.1. Rectangle [2010.5,2012.0], width=1.5 (15 ticks). Subsequent high=2011.2, close=2010.4 confirms; high=2012.1 invalidates even with same close. Stop reference 2012.0; buffered stop 2012.1. If executable sell=2010.3 then R=1.8, gross 2R target=2006.7. Bullish mirror O=1990.2,H=1992.0,L=1988.0,C=1989.5, Q=1989.0: rectangle [1988.0,1989.5]; subsequent low=1988.8 and close=1989.6 confirms; low=1987.9 invalidates. Buy=1989.7, stop=1987.9, R=1.8, 2R target=1993.3. Examples assume all other gates pass; no real fills claimed.

## 5. Stage requirements

### 5.1 Formation

Accept only upstream WeaknessCandle with valid OHLC, instrument/session, direction, known reference, frozen prior band touch and availableAt. Caller retains parent bar start/end, source evidence and config/data revision. Reject missing/cross-session data, invalid/ineligible upstream evidence and malformed bounds. IDs deterministic from instrument/session/parent identity/direction; revision/config namespace prevents collisions. Same ID and input returns same geometry; conflicting data blocks and replays. Store immutable bounds, creation, exclusive hard expiry, and source evidence; never expand or resize after later wicks.

### 5.2 Monitoring and confirmation

Parent default M15 with subsequent M1. Track parent end and creation availability separately. Eligible bar must be completed, same instrument/session, start >= parent end, and available after creation with causal sequence (no retroactive confirmation for bars already observed before formation). If source latency prevents ordered eligibility, skip affected bar rather than backdate. A bar that starts before formation availability is not used for entry confirmation in conservative bar-only replay; shared boundary allowed only with ordered availability. Hard deadline earliest of exchange close, entry cutoff, roll or 30th scheduled subsequent interval end plus event boundary; bar counter includes zero-volume completed bars, rejects missing unscheduled bars. Final (30th) eligible close may confirm before count timeout, provided hard exclusive time cutoff not reached. Use expiresAt as hard exclusive deadline; count expiry independent and persisted. If cutoff equals bar end, cutoff wins. Missing bars block, not silently extend expiration.

Order events: reconcile existing fills first; hard expiry/session invalidation; validate completed bar and sequence; opposite structural invalidation; strict outer breach; strict close; then count expiry. Record reason; terminal state immutable. At most one candidate per instrument in Mulham baseline (earliest eligible active, deterministic tie by ID), but pure component may serve many strategies independently. No duplicate signals for same rectangle; parent handles consumption and attempts.

### 5.3 Execution boundary and risk

Confirmation emits immutable event, not order. Parent verifies directional permission, liquidity, target room, chase, margin and atomic shared portfolio reservation. Entry decision available at confirming close; baseline next executable 1M open, never historical confirmation close. Same timestamp eligible only with explicitly ordered executable event after decision; bar-only conservative policy next later open if unknown. Short stop H+buffer*t, long L−buffer*t, outward tick rounding; target fixed 2R from actual executable entry, rounded toward entry, or frozen next inward VWAP line. Skip invalid bracket, gap through stop/target or inadequate net RR; do not widen stop to force size. Use integer contracts, shared risk budget including fees and stress, GC/MGC aggregate exposure. A gap can exceed stop budget.

Optional retracement after confirmation is separate experiment: limit at declared inner edge/fraction, 10 subsequent bars, cancel on invalidation/cutoff; conservative price-through/queue model; no prior touch fill. Source prefers 2R but no guarantee. Parent monitors post-confirmation extreme and session invalidation for pending order; cancel race with late fill is real risk. Filled position has separately managed broker-side protective bracket; rectangle terminal state is not position state. No averaging down; break-even disabled unless separately tested.

### 5.4 Source-inspired fixtures

| Timestamp (parent transcript record) | Expected test |
|---|---|
| 02:31–04:13 | 15M extreme-to-close and subsequent 1M trigger |
| 06:11–07:47 | Stop beyond rectangle and fixed R or inward line |
| 13:14–14:29 | Large wick: ATR/room filter research |
| 16:38–17:31 | Retracement limit missed; no fabricated fill |
| 17:40–18:35 | Gold large wick skipped; unspecified other pattern excluded |
| 18:36–19:51 | Gold short ~1.3R favorable; 2R not reached |
| 19:59–20:55 | New gold short reported 2R reached, ~4R MFE |

No exact gold dates, prices or fills inferred. MFE does not establish realized exit or automatic break-even.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> ARMED: Freeze qualified parent
 ARMED --> ARMED: Wait, count bar
 ARMED --> INVALIDATED: Extreme or structural breach
 ARMED --> EXPIRED: Cutoff or timeout
 ARMED --> BLOCKED: Data gap / conflicting event
 BLOCKED --> ARMED: Verified causal replay, still eligible
 BLOCKED --> EXPIRED: Deadline
 ARMED --> CONFIRMED: Strict close, emit once
 CONFIRMED --> [*]
 INVALIDATED --> [*]
 EXPIRED --> [*]
```

Pure geometry functions do not hold state; lifecycle service owns count, last seen sequence, revision, deadline and one-shot confirmation. BLOCKED never emits. Replay must preserve historical availability and previously emitted decisions, no historical orders. Persist candidate/event ledger atomically with outbox, idempotency by rectangle+confirmation bar. Session reset expires active candidates but does not clear pending orders or positions. Parent order lifecycle separate: SUBMIT_PENDING→WORKING/PARTIAL→FILLED or CANCEL_PENDING→CANCELLED; unknown state requires reconciliation; protect fills before requesting exits.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Parent contracts unchanged; existing Direction, CompletedBar and LiquidityReference types reused:
```java
public record LiquidityReference(
    String id, BigDecimal price, String kind, Instant availableAt) {}
public record WeaknessCandle(
    String id, String instrument, String sessionId,
    Direction direction, Instant availableAt, BigDecimal open,
    BigDecimal high, BigDecimal low, BigDecimal close,
    LiquidityReference sweptLevel, DeviationBand referenceBand,
    Instant bandTouchAt) {}
public record WickRectangle(
    String id, String sourceCandleId, String instrument, String sessionId,
    Direction direction, Instant availableAt, Instant expiresAt,
    BigDecimal upperBound, BigDecimal lowerBound) {}
public interface WickRectangleComponent {
    WickRectangle create(WeaknessCandle candle);
    boolean isConfirmed(WickRectangle rectangle, CompletedBar bar);
    boolean isInvalidated(WickRectangle rectangle, CompletedBar bar);
}
```

create resolves calendar/cutoff metadata via injected read-only policy and source candle lookup; validates positive width and evidence, throws typed domain validation exception for invalid inputs. Geometry functions false for incompatible or ineligible bars; orchestrator independently rejects malformed input and enforces count/time/structure. isConfirmed must check !isInvalidated and strict directional close; isInvalidated reports outer price breach on otherwise eligible bar; hard expiry is separate lifecycle event. No hidden mutable state in geometry API.

```java
// Core decimal comparisons after instrument, time, session and OHLC validation.
static BigDecimal lower(WeaknessCandle c) {
    return c.direction() == Direction.LONG ? c.low() : c.close();
}
static BigDecimal upper(WeaknessCandle c) {
    return c.direction() == Direction.LONG ? c.close() : c.high();
}
static boolean breach(WickRectangle r, BigDecimal high, BigDecimal low) {
    return r.direction() == Direction.LONG
        ? low.compareTo(r.lowerBound()) < 0
        : high.compareTo(r.upperBound()) > 0;
}
static boolean closeOutside(WickRectangle r, BigDecimal close) {
    return r.direction() == Direction.LONG
        ? close.compareTo(r.upperBound()) > 0
        : close.compareTo(r.lowerBound()) < 0;
}
static BigDecimal snap(BigDecimal price, BigDecimal tick, RoundingMode mode) {
    return price.divide(tick, 0, mode).multiply(tick);
}
```

All numeric comparisons use compareTo, width exact subtraction, DECIMAL128 for ratios. Prices aligned to instrument lattice; reject invalid tick metadata; do not round rectangle to manufacture eligibility. Stop long FLOOR, short CEILING; target long FLOOR, short CEILING.

Additive contract proposal:
```java
public enum RectangleState { ARMED, CONFIRMED, INVALIDATED, EXPIRED, BLOCKED }
public record RectangleProgress(WickRectangle rectangle,
    RectangleState state, int observedBars, long lastSequence,
    Instant parentEnd, String configHash, String dataRevision) {}
public record RectangleDecision(String rectangleId, String eventId,
    RectangleState state, Instant availableAt, String reason,
    Optional<String> confirmationBarId) {}
public interface WickRectangleLifecycle {
    RectangleDecision onCompletedBar(String rectangleId, CompletedBar bar);
    RectangleDecision onDeadline(String rectangleId, Instant at);
}
```

Reason codes: INVALID_OHLC, TOO_NARROW, ATR_TOO_WIDE, MISSING_ATR, BAD_EVIDENCE, WRONG_SESSION, PRE_FORMATION, GAP, DUPLICATE, HARD_CUTOFF, EXTREME_BREACH, STRUCTURE_INVALID, COUNT_EXPIRED, CLOSE_EQUAL, INSIDE, CONFIRMED. Distinguish nonterminal wait from rejection. No order side effects.

Spring Boot Maven module trading-component-wick-rectangle; immutable @ConfigurationProperties with validation, conditional strategy wiring; contract adapters for tick size, calendar, parent evidence; serial lifecycle per strategy/instrument; PostgreSQL state/outbox unique event constraints; TimescaleDB raw and aggregated OHLCV. Micrometer bounded state/reason counters, setup age histogram, replay and signal latency timers. Store exact decimal bounds, source band snapshot/reference IDs, event and revision provenance.

TA4J DecimalNumFactory-backed BarSeries; closed parent aggregation from canonical M1 only; adapter uses explicit closed index and availability, no future parent indices or double conversions. Custom rule invokes pure geometry and lifecycle separately; do not use generic crossing indicator requiring previous close inside. ATR computed on preceding completed parent bars with validated Wilder seed; verify pinned TA4J API and decimal behavior before compilation. No production code or compilation claimed.

## 8. Relationship to TTFM and existing specifications



| Existing specification | Additive integration |
|---|---|
| TTFM 2027 v0.7 | Standalone optional profile, original daily permissions unchanged |
| Fractal Model | Reuse causal C2/C3/C4 and structural evidence; weakness is not automatically C2 |
| Protected Swing | Existing swing eligibility and stop reference as optional experiment; rectangle remains default |
| Point of Interest | Confirm imbalance and existing qualified POI near band; band alone is not POI |
| SMT Divergence | Optional synchronized cross-instrument evidence, no independent entry authorization |
| PSP Divergence | Optional existing reversal evidence, preserve semantics and availability |
| Positional Entry | Independent rectangle-close execution variant, not replacement of existing trigger |
| Scalping | Compare 15M/1M reversal model with existing execution profile |
| Weekly Expansion | Optional weekly bias; does not override established permission |
| JadeCap | Independent sweep and momentum context, original rules unchanged |
| Asia Session | Separate overnight calibration, reset warmup and original 4H/15M profile retained |
| Jdub EMA–VWAP | Shared session VWAP calculation with separate anchor configuration; bands optional for Jdub |

Mulham is primarily deviation-based mean reversion; Jdub is EMA9/VWAP momentum with 5M/1M setup. They may conflict in strong trending regimes. Measure overlap, realized return correlation and portfolio effects rather than assuming diversification. Integration modes DISABLED, OBSERVATION_ONLY, ENTRY_FILTER, CONFLUENCE_FEATURE. Begin observation-only for legacy signals; never change existing eligibility on default. Atomic portfolio coordinator resolves conflicts; GC/MGC treated as related exposure. Legacy disabled/observation-only parity tests must match original trades. Interface mappings proposed, not audited against every current specification.

Component-specific mapping: Fractal C2/C3/C4, Protected Swing CISD and POI qualification are upstream evidence or separate native triggers, never equated to a rectangle. SMT/PSP may be optional synchronized confirmation evidence, not standalone permission. Positional Entry, Scalping, Weekly Expansion, JadeCap and Asia Session may compare rectangle-close execution under explicit experimental profile and native permissions/deadlines. No substitution for existing stop orders or protected stops. Mulham Gold Engulfing uses its own FreshStructure and EngulfingCandle contracts; rectangle is optional observed geometry, not an engulfing POI mode. Jdub uses VWAP momentum, not a required rectangle. SessionVwapDeviationComponent supplies band evidence through weakness detector; geometry has no VWAP recalculation dependency. Disabled/observation-only parity mandatory for every legacy strategy.

## 9. Decisions and open items

Source does not formalize minimum width, exact invalidation, expiry, ATR threshold, causal latency, risk rounding or calendar. Those are parent engineering choices or additive proposals. Confirm chart parity of extreme-to-close examples; assess alternate conventional wick only as separate hypothesis. Assess strict vs inclusive breach, close vs wick triggers, timeframes, chase and session cutoff; no silently changed baseline. Validate repository type compatibility, parent evidence store and identity/version policy. Expiry count versus hard cutoff explicitly separated; confirm calendar deadlines with existing platform. No eligibility changes to existing specs.

## 10. Test and validation plan

### 10.1 Parent experiment registry (all 20; unchanged IDs)


| ID | Experiment | Objective |
|---|---|---|
| E01 | Weakness candle without VWAP | Price-action baseline |
| E02 | First deviation only | Ordinary extension, highest qualifying band = 1 |
| E03 | Second deviation only | Preferred extension, highest band = 2 |
| E04 | Third deviation only | Extreme extension, highest band >= 3 |
| E05 | First/second combined | Source-inspired structural baseline |
| E06 | Structural liquidity only | Measure swing selectivity |
| E07 | Ordinary confirmed swings | Compare weaker structural filtering |
| E08 | Imbalance-based swings | Preferred liquidity context |
| E09 | Previous-day extremes | Daily level contribution |
| E10 | Session extrema | Intraday liquidity contribution |
| E11 | Next-open vs retracement-limit | Fill quality and missed opportunities |
| E12 | 1.5R, 2R, 2.5R, 3R targets | Fixed-R sensitivity |
| E13 | Next deviation or VWAP | Frozen-line target policy |
| E14 | ATR-normalized rectangle width | Oversized-wick filtering |
| E15 | Asia/London/NY | Session dependence; overlap reporting |
| E16 | Warmup 15/30/60/120 minutes | Reset stability |
| E17 | Protected Swing and Fractal Model | Incremental TTFM structural evidence |
| E18 | SMT and PSP separately and combined | Incremental divergence value |
| E19 | Jdub EMA9/VWAP momentum | Directional filter contribution |
| E20 | Walk-forward portfolio | Net performance, conflict, diversification |

E02–E04 use mutually exclusive highest-band buckets, E05 combines first/second buckets; additionally test inclusive minimum band as declared variant. Use same data, fill and risk assumptions across ablations. Compare no-structure extreme profile separately against structural second/third deviation subset. Register trial budget, hypothesis and acceptance criteria before running. Record all attempted variants, including failed ones; avoid selection bias.

### 10.2 Component-specific experiments

| ID | Experiment | Measure |
|---|---|---|
| W01 | Extreme-to-close vs conventional wick | Geometry and signal disagreement |
| W02 | Strict close vs wick break | Net expectancy, false triggers |
| W03 | Width 1/2/4/8 ticks | Risk and cost sensitivity |
| W04 | ATR filter OFF, .5/.75/1/1.5 | Coverage and net R |
| W05 | 5/15/30/60 subsequent bars | Confirmation latency, stale setups |
| W06 | Strict outer breach vs touch invalidation | Cancel rate and outcome |
| W07 | M15/M1 vs H1/M5 vs H4/M15 | Matched context and execution |
| W08 | Next open vs declared retracement | Fill rate, missed limit, chase |
| W09 | Fixed R vs frozen inward band | Cost-adjusted target reach |
| W10 | Legacy OFF vs observation vs explicit filter | Parity and incremental effect |

### 10.3 Data and research methodology


Prefer 3–5 years of actual timestamped futures 1M OHLCV and trade-level data where available, distinct GC/MGC contract IDs, real exchange volume, calendar, contract rollover, correlated synchronized data for SMT/PSP (candidate SI/other gold-related series only if justified and tested). Do not use back-adjusted price for actual fills or cross-roll reference levels. Handle gaps, duplicates, late data, holidays, halts, delivery and liquidity differences. Price-level continuity policy explicit. No fabricated historical source examples.

Walk-forward: 9 months training + 3 validation + 6 out-of-sample, advance 6 months, reserve untouched holdout; purge trades/labels overlapping boundaries. Parameters locked before OOS. Compare after costs and with same allowed sessions. Report sample count, fill rate, missed limit entries, eligibility/rejection distribution, net P&L and R, expectancy, profit factor, drawdown, MAE/MFE, holding time, tail losses, clustered bootstrap confidence intervals, Sharpe/Sortino, cost sensitivity, session and regime breakdown, overlapping strategy exposure. Proposed research gate: positive net OOS expectancy, PF>1.2, predeclared drawdown budget, sufficient statistical power, robustness across folds and nearby parameters. These are not measured results.

### 10.4 Unit and integration tests

| Test | Expected |
|---|---|
| bearishGeometry | H=2012,C=2010.5, bounds exact |
| bullishGeometry | L=1988,C=1989.5, bounds exact |
| unconventionalColor | no color gate |
| zeroWidth / minimumWidth | reject zero; exact threshold passes |
| malformedOHLC / wrongSession | reject |
| closeEquality / wickOnly | wait |
| outerEquality | no breach |
| dualBreachAndClose | invalidated, never confirmed |
| parentConstituent / earlyAvailability | no confirmation |
| finalBar / hardCutoff | 30th eligible confirms; cutoff wins |
| expired / roll / reset | no signal |
| duplicate / competingCandidate | idempotent; earliest active |
| atrMissing / exactThreshold | block if enabled; equality passes |
| gap / conflictingEvent | block/replay |
| tickRounding / netRoom | directional snapping, reject bad bracket |
| nextOpen / gapThrough | causal fill, adverse pricing |
| missedLimit / partialFill / lateFill | no invented fill; protect actual |
| restart / outbox retry | exactly one logical confirmation |
| legacyParity | original trade decisions unchanged |

JUnit 5 example (fixture imports omitted):
```java
@Test void invalidationWins() {
    var r = new WickRectangle("r","c","MGC","s",Direction.SHORT,
        Instant.parse("2026-12-10T15:15:00Z"),
        Instant.parse("2026-12-10T16:00:00Z"),
        new BigDecimal("2012.0"), new BigDecimal("2010.5"));
    assertTrue(breach(r, new BigDecimal("2012.1"), new BigDecimal("2009.8")));
    assertTrue(closeOutside(r, new BigDecimal("2010.4")));
    // Lifecycle fixture must additionally assert INVALIDATED and zero emissions.
}
```
Property tests: mirrored geometry, immutable bounds, translation by whole ticks, no confirmation before formation, at most one terminal emission, no cross-session leak. Target ≥90% lifecycle/eligibility branch coverage; replay golden fixtures and compare legacy strategy trade logs exactly. No historical or unit tests executed as part of document creation.

## 11. Cost model

Component itself produces no orders. Narrow rectangle increases cost/R; width is not stop distance (confirmation and next-open gap add distance). Use actual stop and entry, not rectangle width, in sizing and net room. Example above R=1.8 USD/oz, MGC gross risk=18 USD, target=36 USD; hypothetical $2 fees plus $2 one-tick-per-side friction yields loss=22, win=32, net RR≈1.4545, below parent 1.5 gate; reject. If fill friction already reflected, do not charge twice.


| Instrument | Contract size | Tick size (USD/oz) | Tick value | USD per $1/oz |
|---|---:|---:|---:|---:|
| GC | 100 oz | 0.10 | $10 | $100 |
| MGC | 10 oz | 0.10 | $1 | $10 |

CME contract specs; runtime metadata authoritative. Gross risk = abs(entry−stop)*contract ounces*quantity. Costs = round-trip commission, exchange/regulatory fees, spread and slippage (avoid double counting embedded fill friction). Net loss = gross stop + losing costs; net win = gross target − winning costs. Net reward/risk = net win/net loss. Break-even probability = net loss/(net win+net loss), for two-outcome model and positive net win. Expected net payoff = p*net win − (1−p)*net loss. Actual gap loss can exceed estimates. BigDecimal only, tick rounding explicit, integer contracts. Size under approved total risk budget including costs and margin; zero quantity means skip.

| Gross target | Break-even before costs |
|---|---:|
| 1R | 50.00% |
| 1.5R | 40.00% |
| 2R | 33.33% |
| 2.5R | 28.57% |
| 3R | 25.00% |
| 4R | 20.00% |

Illustrative one MGC contract, stop $3/oz, target $6/oz, $2 round-trip fee and one tick slippage each side: gross loss $30, gross win $60, friction $4; net loss $34, net win $56, net reward/risk 1.6471, break-even 37.78%. One GC with same hypothetical fee/slippage: gross loss $300, gross win $600, cost $22, net loss $322, net win $578, net R/R 1.7950, break-even 35.78%. These are hypothetical fees, not broker quotes.

Stress 0/1/2/4/8 ticks slippage each side, doubled fees, high-impact news and session-specific gaps; report cost in R across stop-width bands. Model spread if not embedded, no guaranteed limit fills. Stop-market gap-through uses executable worse price. Same OHLCV bar target/stop ambiguous -> stop-first unless finer ordered evidence. Do not manufacture favorable net R through unjustifiably narrow stops.

## 12. Non-goals

No autonomous trade routing, swing detection, generic engulfing/POI replacement, moving geometry, normality assumptions, profitability guarantees, live deployment or changes to existing specifications. No source chart recreation or verified exact fills. Java snippets illustrative.

## 13. Source references


Primary: https://www.youtube.com/watch?v=raSy3BvWfWI — Mulham Trading, published November 11, 2026; approximately 21 minutes, transcript through 21:17. Browser verified title, channel, publication date, chapters and full available transcript. Caption errors such as VWAB and week interpreted as VWAP and wick in context. Chart frames and transaction records not independently verified; schematic diagrams and source-described examples only.

| Topic | Timestamp |
|---|---|
| Introduction and instruments | 00:00–01:08 |
| VWAP, deviation and continuation context | 01:09–02:30 |
| 15M/1M, weakness and rectangle | 02:31–04:13 |
| Band rules and three steps | 04:14–06:10 |
| Entry, stop and targets | 06:11–07:47 |
| Structural levels and no-structure exception | 07:48–10:52 |
| TradingView settings and reset/session guidance | 10:53–12:01 |
| Nasdaq examples and missed entries | 12:02–17:39 |
| Gold setup and large-wick caution | 17:40–18:35 |
| Gold first short, 2R not reached | 18:36–19:51 |
| Gold second short, target reached | 19:59–20:55 |

Technical references:
- CME GC: https://www.cmegroup.com/markets/metals/precious/gold/specs
- CME MGC: https://www.cmegroup.com/markets/metals/precious/e-micro-gold/specs
- TA4J numeric abstraction: https://ta4j.github.io/ta4j-wiki/Num.html
- TA4J bar series: https://ta4j.github.io/ta4j-wiki/Bar-series-and-bars.html

Internal formatting references: current JdubEmaVwapStrategy-Specification.md and TtfmAsiaSessionStrategy-Specification.md (13 sections). The video mentions academic works and an ebook; neither was independently reviewed or used to establish profitability. Existing specifications preserved. This document inherits the earlier verification record; the video and chart frames were not independently re-inspected during extraction.
