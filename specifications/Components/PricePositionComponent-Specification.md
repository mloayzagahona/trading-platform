# Price Position Component — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, IBKR execution adapters; TTFM 2027 v0.7.  
**Source:** Mulham Trading, *If You Only Have $40 To Trade With, Do This Every Day*.  
**Notation:** S = source concept from preceding timestamped analysis; E = engineering formalization; P = proposed research variant; I = inherited existing contract. MUST denotes proposed software acceptance requirement, not a verified trading edge. All new consumers disabled by default. Existing files unchanged.

## 1. Purpose and scope

Pure reusable range-relative position service. S: favorable placement inside a range and gold 50% example (09:06–09:55, 17:00); E: normalized decimal coordinate, strict boundary semantics, symmetric thresholds and immutable range snapshot. No signal, bias, range detection or orders. Native TTFM EQ definitions remain distinct.

## 2. Model overview

```text
H 100% ─────────────────────
       PREMIUM   short candidate
   75% ─────────────────────
EQ 50% ─────────────────────
       DISCOUNT  long candidate
   25% ─────────────────────
L   0% ─────────────────────
Above H / below L = OUTSIDE_RANGE; no clamping.
```
Example bullish pullback toward L, bearish toward H. Normalization provides location, not entry timing.

## 3. Configuration

```yaml
trading:
  components:
    price-position:
      enabled: false
      version: "0.1"
      math-context: DECIMAL128
      equilibrium: "0.50"
      long-maximum-position: "0.50"
      short-minimum-position: "0.50"
      allow-equilibrium: true
      outside-range-policy: REJECT
      consumer-mode: DISABLED
```
Fixed EQ midpoint in v0.1; thresholds may vary independently within [0,1], long<=.5, short>=.5; validate symmetry when symmetric experiment requested. Equality to threshold inclusive, configurable EQ eligibility; no price rounding before classification.

## 4. Definitions

For H>L, width D=H−L, PP=(P−L)/D (DECIMAL128), EQ=(H+L)/2 exact. Classify OUTSIDE_RANGE when P<L or P>H; otherwise compare 2(P−L) to D exactly to classify discount, equilibrium, premium, avoiding rounded PP near boundary. Eligibility long P−L <= D*longMax, short P−L >= D*shortMin, inside range, EQ allowed as configured. Compare exact products; PP for reporting. Null/malformed/zero width invalid; do not clamp.

Synthetic H=2020,L=2000: EQ2010. P2005 => .25 discount long candidate; P2015=>.75 premium short candidate; P2010=>.50 equilibrium; P2021=>1.05 outside. 62% short threshold means 38% long (2012.4 / 2007.6); 75% means 25%. Mirror price P'=H+L−P -> PP'=1−PP. Boundary prices H/L are mathematically inside but strategy can reject on consumed objective/structural invalidation.

## 5. Stage requirements

1. Receive frozen range identity and generation already available; validate H>L, contract price units and decision timestamp. Pure numeric API can be used independently; lifecycle wrapper must validate lineage.
2. Evaluate prospective key-level price before order, then at actual executable fill. Do not substitute close for price of limit order; record planned and actual position separately. Zone overlap alone is not proof of price qualification.
3. Reject outside range, missing/expired range, invalidated range or stale evidence before entry. Native protected-swing EQ may be different anchor or candle range, so never override it. Store immutable RangePricePosition evidence with range ID, event time, threshold/config version. Re-evaluation never changes earlier evidence.
4. On new range generation expire old consumer eligibility; do not shift boundaries after pullback. Geometry component stateless; caller owns order cancellation and fill reconciliation.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> NO_RANGE
 NO_RANGE --> RANGE_READY: Frozen valid range
 RANGE_READY --> RANGE_READY: Evaluate price snapshot
 RANGE_READY --> BLOCKED: Invalid or stale data
 BLOCKED --> RANGE_READY: Verified replay
 RANGE_READY --> EXPIRED: Range invalidated or superseded
 BLOCKED --> EXPIRED: Deadline
 EXPIRED --> NO_RANGE: New generation
```
Each snapshot is immutable, no trading transitions; state belongs to consumer adapter, not pure evaluator.

## 7. Implementation outline (Java / Spring Boot / TA4J)

```java
public enum PricePositionZone { PREMIUM, EQUILIBRIUM, DISCOUNT, OUTSIDE_RANGE }
public record PricePosition(BigDecimal price, BigDecimal normalizedPosition,
    BigDecimal equilibrium, PricePositionZone zone) {}
public interface PricePositionComponent {
    PricePosition evaluate(BigDecimal rangeHigh, BigDecimal rangeLow, BigDecimal price);
}
public final class DefaultPricePositionComponent implements PricePositionComponent {
    public PricePosition evaluate(BigDecimal high, BigDecimal low, BigDecimal price) {
        Objects.requireNonNull(price);
        if (high.compareTo(low) <= 0) throw new IllegalArgumentException("Invalid range");
        var d = high.subtract(low);
        var n = price.subtract(low);
        var pp = n.divide(d, MathContext.DECIMAL128);
        var eq = high.add(low).divide(BigDecimal.valueOf(2));
        int c = n.multiply(BigDecimal.valueOf(2)).compareTo(d);
        var zone = n.signum() < 0 || n.compareTo(d) > 0
            ? PricePositionZone.OUTSIDE_RANGE : c == 0
            ? PricePositionZone.EQUILIBRIUM : c > 0
            ? PricePositionZone.PREMIUM : PricePositionZone.DISCOUNT;
        return new PricePosition(price, pp, eq, zone);
    }
}
public record RangePricePosition(String rangeId, long generation,
    String instrument, Instant availableAt, PricePosition position,
    String configHash) {}
```
Exact threshold compare: n.compareTo(d.multiply(threshold)); check outside/EQ first. No rounding to tick except executable orders. Use existing domain Direction. TA4J adapter supplies decimal price and frozen range as-of index; caches immutable computed snapshots only.

All inputs closed, validated, ordered and available at decision time; use UTC Instant and exchange calendar labels. Same instrument/contract/session/revision; no look-ahead right-hand swing confirmation, forming bars, future extrema or future FVG mitigation. Duplicate identical events ignored, conflicting duplicates or unexpected gaps block and require versioned replay. Persist deterministic IDs (instrument, session, input event IDs, configuration hash, revision), evidence and event sequence; checkpoint and outbox atomically; replay preserves prior decision availability and never retroactively submits orders. Terminal events idempotent. Calendar cutoff exclusive; expiry by scheduled valid bars, no bridging maintenance or roll. At equal timestamps process known broker fills and risk/cutoff before arming, then invalidation before confirmation. Separate immutable evidence from consumer lifecycle state.

Maven module with pure domain core and Spring Boot adapter; immutable validated @ConfigurationProperties, conditional wiring, typed ports for calendar, tick metadata, market snapshot and audit. TA4J DecimalNumFactory-backed BarSeries per contract/timeframe, explicit completed index and availability guard; custom rules for structure, not generic crossings; never convert to double. Pin release and verify adapter API before implementation. PostgreSQL evidence/state/outbox, TimescaleDB canonical bars, bounded cache keyed by data/config revision. Micrometer bounded reason/state counts, processing latency, feed freshness; IDs only in logs/audit. All snippets illustrative, not compiled. JUnit 5, property tests, deterministic replay and legacy parity; target 90% eligibility/lifecycle branch coverage.

## 8. Relationship to TTFM and existing specifications

Use as optional location evidence for range scalping, JadeCap and POI. Fractal Model and positional entry have candle-specific EQ semantics; this helper can calculate midpoint but cannot replace native anchor selection. No VWAP dependency.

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

50% mandatory is proposed, not global source rule. Test thresholds vs no filter, planned vs fill price, native EQ vs range EQ as separate features. Decide whether EQ allowed and whether POI zone midpoint or key swing price used; baseline key swing price. No automatic entry on discount/premium.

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
| 2000/2020 at 2005 | .25 discount |
| 2015 | .75 premium |
| exact EQ differing scale | EQUILIBRIUM |
| H/L equality | 1/0 inside |
| outside 2021/1999 | OUTSIDE_RANGE |
| reversed / zero-width / null | Reject |
| near-midpoint high precision | Exact zone despite rounded PP |
| threshold equality | Pass inclusive |
| EQ disabled | Reject at midpoint |
| frozen range / future revision | no retroactive change |
| fill drifts outside / expiry | reject new intent; reconcile actual fills |
| legacy parity | Identical legacy trades |

JUnit example: assertEquals(PricePositionZone.DISCOUNT,new DefaultPricePositionComponent().evaluate(new BigDecimal("2020"),new BigDecimal("2000"),new BigDecimal("2005")).zone()); property tests translation, positive scaling, mirror and monotonic PP. PP01 EQ allowed vs excluded, PP02 thresholds, PP03 fill-time drift, PP04 compare native EQ only as observation; evaluate net room and coverage.

## 11. Cost model

Location changes expected stop/target distance; deeper pullback may improve gross geometry but not necessarily fill rate or expectancy. Use executable prices and original risk, not coordinate as monetary risk.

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
