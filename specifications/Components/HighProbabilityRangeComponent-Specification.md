# High Probability Range Component — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, IBKR execution adapters; TTFM 2027 v0.7.  
**Source:** Mulham Trading, *If You Only Have $40 To Trade With, Do This Every Day*.  
**Notation:** S = source concept from preceding timestamped analysis; E = engineering formalization; P = proposed research variant; I = inherited existing contract. MUST denotes proposed software acceptance requirement, not a verified trading edge. All new consumers disabled by default. Existing files unchanged.

## 1. Purpose and scope

Create an immutable directional structure range from a causal WeaknessStrengthPair. S: weakness followed by opposite strength establishes continuation context; prefer ranges originating at meaningful key level (06:52–09:55). E: exact anchors, qualification, freshness, objective consumption and expiry. The name reflects presenter terminology, not a statistically estimated probability. Range does not authorize an order.

## 2. Model overview

```text
BULLISH                          BEARISH
H -------- BOS peak / target     H -------- sweep / stop
          /\   / target                     \         /
B -------/--\-/----------       B -----------\-------/---
       /     \/ POI                           \  / POI
L ----v sweep / stop             L -------------v target
```
Use extreme of weakness through BOS close, not future subsequent high/low. Freeze H/L once. Pullback and continuation are monitored, never guaranteed.
```mermaid
flowchart TD
 W[Known reference rejected] --> S[Opposing structural close]
 S --> R[Freeze range and origin evidence]
 R --> A[Active range with objective]
 A --> P[POI and price-position consumer]
 A --> X[Invalidation or objective consumption]
```

## 3. Configuration

```yaml
trading:
  components:
    high-probability-range:
      enabled: false
      version: "0.1"
      setup-timeframe: M15
      require-weakness: true
      require-strength: true
      require-key-level-context: true
      origin-context: KNOWN_POI_TOUCH
      minimum-width-ticks: 2
      expiration-bars: 20
      maximum-active-per-instrument: 1
      objective-consumption: TOUCH
      supersession: KEEP_EARLIEST_ACTIVE
      consumer-mode: DISABLED
```
Validate compatible timeframe and positive width/count. Weakness/strength cannot be disabled for actual range; E02 uses a separate alternative model. Origin POI requirement is proposed; compare optional context arm. Count from subsequent completed parent bars, final eligible except hard cutoff.

## 4. Definitions

For long, L=min(low) over closed contiguous bars from weakness origin to BOS inclusive; H=max(high) over same interval. For short same extrema, H is rejection-side anchor. Pair lifecycle prevents strict breach of weakness extreme before BOS, hence adverse anchor equals that weakness extreme. BOS must close beyond previously known opposing swing, not just trade through. Width=H−L >= minimum*tick; EQ=(H+L)/2 exact. Long objective H; short objective L. Parent may select a separate objective under explicit policy. Origin context: existing qualified POI known before weakness origin, touched by weakness bar(s); source prefers good location but doesn't prescribe algorithm. Range ID based on weakness/strength IDs, contract, timeframe and config/revision.

Synthetic long: Q=1990, wick low=1989.8, opposing swing B=1994.0, BOS close=1994.1 high=1995.0. Freeze [1989.8,1995.0], EQ=1992.4. Pullback P=1991.1 => .25. Short mirror around 2000: Q=2010, high=2010.2, B=2006, BOS C=2005.9 low=2005.0; range [2005,2010.2], EQ=2007.6, pullback P=2008.9 => .75. Do not extend range with later favorable excursion.

## 5. Stage requirements

1. Read matched weakness/strength events and causal bar snapshot; verify temporal order, lineage, direction, no missing intervals, same session/contract/timeframe, nonconsumed liquidity and required origin context. Reject if unavailable or malformed. Use existing FreshStructure evidence when semantics compatible; verify freshness before range creation.
2. Compute immutable range over origin-to-BOS and publish only when all evidence available. A constituent bar cannot be a pullback after formation. Record range generation, source IDs, expiry and config/data revisions.
3. Keep earliest active range per strategy/instrument; competing candidates ignored until terminal unless supersession explicitly tested. No retrospective resizing. New generation requires fresh weakness and BOS. Track subsequent bars: strict adverse breach invalidates; favorable touch of range extreme consumes objective; if both same bar invalidation priority. Ignore forming bar. Parent may choose distinct objective but baseline retires default range after consumption.
4. POI detector selects qualified FVG/key level inside active range. Range component only exposes available bounds and status; price-position component evaluates planned price. POI may preexist if eligible; baseline strategy restricts to impulse FVG. Caller owns POI and order state, not this component.
5. Require parent permission still valid for TTFM consumer. Expire at 20 subsequent completed M15 bars or earlier hard session/parent deadline. Final bar can yield consumer event before count expiry if otherwise eligible; signal/order deadline still applies. Corrections block and replay, immutable audit.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> WAITING_PAIR
 WAITING_PAIR --> ACTIVE: Valid pair and context
 ACTIVE --> ACTIVE: Observe eligible bars
 ACTIVE --> INVALIDATED: Adverse breach
 ACTIVE --> CONSUMED: Objective touched
 ACTIVE --> EXPIRED: Count or deadline
 ACTIVE --> BLOCKED: Data inconsistency
 BLOCKED --> ACTIVE: Verified causal replay
 BLOCKED --> EXPIRED: Deadline
 INVALIDATED --> WAITING_PAIR
 CONSUMED --> WAITING_PAIR
 EXPIRED --> WAITING_PAIR
```
State separate from immutable range. At equal timestamps, invalidation/cutoff before new consumer signals; consumed objective cannot retroactively erase prior fill. Persist terminal reason and generation.

## 7. Implementation outline (Java / Spring Boot / TA4J)

```java
public record HighProbabilityRange(String rangeId, String instrument,
    String sessionId, Direction direction, BigDecimal high, BigDecimal low,
    BigDecimal equilibrium, String weaknessEventId, String structureBreakId,
    Instant availableAt, Instant expiresAt) {}
public interface HighProbabilityRangeComponent {
    Optional<HighProbabilityRange> detect(MarketContext context);
    boolean isInvalidated(HighProbabilityRange range, CompletedBar bar);
}
public enum RangeState { ACTIVE, INVALIDATED, CONSUMED, EXPIRED, BLOCKED }
public record RangeProgress(HighProbabilityRange range, long generation,
    RangeState state, int subsequentBars, long lastSequence, String configHash,
    String dataRevision, List<String> sourceIds) {
    public RangeProgress { sourceIds = List.copyOf(sourceIds); }
}
public interface RangeLifecycle {
    Optional<RangeProgress> asOf(String rangeId, Instant decisionTime);
    RangeProgress onCompletedBar(String rangeId, CompletedBar bar);
}
```
Compute extrema by min/max over explicitly bounded closed index interval; exact decimal width and midpoint. Geometry helper after validation:
```java
static boolean adverseBreach(HighProbabilityRange r, BigDecimal high, BigDecimal low) {
    return r.direction() == Direction.LONG
        ? low.compareTo(r.low()) < 0 : high.compareTo(r.high()) > 0;
}
static boolean objectiveTouched(HighProbabilityRange r, BigDecimal high, BigDecimal low) {
    return r.direction() == Direction.LONG
        ? high.compareTo(r.high()) >= 0 : low.compareTo(r.low()) <= 0;
}
```
isInvalidated checks eligible subsequent bar, same lineage, valid OHLC and strict adverse breach. Objective and deadline distinct transitions. Context carries timeframe, contract, origin POI, sequence and revision; no null fake evidence.

All inputs closed, validated, ordered and available at decision time; use UTC Instant and exchange calendar labels. Same instrument/contract/session/revision; no look-ahead right-hand swing confirmation, forming bars, future extrema or future FVG mitigation. Duplicate identical events ignored, conflicting duplicates or unexpected gaps block and require versioned replay. Persist deterministic IDs (instrument, session, input event IDs, configuration hash, revision), evidence and event sequence; checkpoint and outbox atomically; replay preserves prior decision availability and never retroactively submits orders. Terminal events idempotent. Calendar cutoff exclusive; expiry by scheduled valid bars, no bridging maintenance or roll. At equal timestamps process known broker fills and risk/cutoff before arming, then invalidation before confirmation. Separate immutable evidence from consumer lifecycle state.

Maven module with pure domain core and Spring Boot adapter; immutable validated @ConfigurationProperties, conditional wiring, typed ports for calendar, tick metadata, market snapshot and audit. TA4J DecimalNumFactory-backed BarSeries per contract/timeframe, explicit completed index and availability guard; custom rules for structure, not generic crossings; never convert to double. Pin release and verify adapter API before implementation. PostgreSQL evidence/state/outbox, TimescaleDB canonical bars, bounded cache keyed by data/config revision. Micrometer bounded reason/state counts, processing latency, feed freshness; IDs only in logs/audit. All snippets illustrative, not compiled. JUnit 5, property tests, deterministic replay and legacy parity; target 90% eligibility/lifecycle branch coverage.

## 8. Relationship to TTFM and existing specifications

HighProbabilityRangeComponent consumes WeaknessStrengthComponent and existing FreshStructure, exposes range to PricePositionComponent and existing POI policy. For TTFM keep native parent swing/generation, use separate rangeId; don't invent protected swing to satisfy POI contract. If no native parent swing exists, independent adapter provides distinct range-scoped FVG discovery without altering POI records. Use only range-aligned downstream candidate, not replacement daily bias.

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

Range anchor algorithm, expiry count, significant origin POI, range overlap and objective touch are proposed. Validate against source chart exports if later available. Test range body vs wick anchors only independently. Decide whether refresh after new BOS should supersede active range, baseline no. Name does not imply calibrated probability.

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
| long/short synthetic pair | exact H,L,EQ |
| missing weakness/BOS | no range |
| wrong sequence / timeframe / session | reject |
| future extrema | frozen bounds unchanged |
| zero/min width | reject / inclusive pass |
| origin context unavailable | block required profile |
| adverse equality/breach | wait / invalidate |
| objective equality | consumed |
| same bar both | invalidation wins |
| final bar / cutoff | last eligible / expire |
| duplicate pair / competing | stable ID / earliest |
| old generation / roll | no eligibility |
| gap/restart | block and deterministic replay |
| POI legacy parity | no synthetic protected swing |

JUnit fixture: for long [1989.8,1995.0], low=1989.8 does not invalidate and high=1995.0 consumes. Mirror direction and property test immutable bounds, range width, no future extrema, unique terminal transition. R01 origin context, R02 expiry 5/10/20/40, R03 competing ranges, R04 objective touch vs close, R05 wick vs body anchor; compare net results downstream.

## 11. Cost model

Range width is not actual stop distance; target may be consumed or too near after fill. Report net RR by range width/ATR, pullback depth, fill delay and objective selection.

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
