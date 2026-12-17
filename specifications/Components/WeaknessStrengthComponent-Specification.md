# Weakness and Strength Component — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, IBKR execution adapters; TTFM 2027 v0.7.  
**Source:** Mulham Trading, *If You Only Have $40 To Trade With, Do This Every Day*.  
**Notation:** S = source concept from preceding timestamped analysis; E = engineering formalization; P = proposed research variant; I = inherited existing contract. MUST denotes proposed software acceptance requirement, not a verified trading edge. All new consumers disabled by default. Existing files unchanged.

## 1. Purpose and scope

Detect causal rejection/reclaim of known liquidity and subsequent directional structural break. S: ideal wick failure and aggressive opposing structural close (06:52–08:04); body close beyond then immediate reclaim also discussed. S: color-specific weakness demonstrated for rectangle entry (11:59–12:39, 14:42). E: deterministic thresholds, causal swing service, sequence and event lifecycle. No range, POI, order or protected swing decision owned here.

## 2. Model overview

```text
Bullish:  prior low Q ------+------------- reclaim C>Q
                             \/ L          /---- close > prior swing high B
Bearish: prior high Q ------+------------- reclaim C<Q
                             /\ H          \---- close < prior swing low B
```
Weakness precedes strength; two independent known liquidity/swing references. The bullish and bearish diagrams are symmetric synthetic sketches. A BOS before weakness is not paired. Same-candle dual sweep rejected baseline; no OHLC inference of intrabar order.

## 3. Configuration

```yaml
trading:
  components:
    weakness-strength:
      enabled: false
      version: "0.1"
      setup-timeframe: M15
      wick-sweep-enabled: true
      body-reclaim-enabled: false
      reclaim-max-bars: 1
      require-candle-color: false
      rectangle-color-required: true
      minimum-sweep-ticks: 1
      minimum-bos-ticks: 1
      swing-left: 2
      swing-right: 2
      strength-expiration-bars: 8
      displacement-filter-enabled: false
      atr-period: 14
      minimum-displacement-atr: "1.0"
      ambiguous-dual-sweep: REJECT
```
Validate positive tick and counts, nonnegative thresholds, compatible timeframes. Swing parameters are fallback only; prefer existing causal swing service. Config fixed per run, new revision on change.

## 4. Definitions

Let O,H,L,C be completed OHLC, Q known level, t tick, q integer minimum sweep. Long wick: L<=Q−qt and C>Q. Short wick: H>=Q+qt and C<Q. Equality at reclaim fails. Optional color: long C<O; short C>O; doji fails when enabled. Do not accidentally require color in range baseline. Body-reclaim alternative: long first close <=Q−qt, next completed bar closes >Q; short first close >=Q+qt, next closes <Q. With maxBars=1 only consecutive valid next bar; extreme spans both bars. Need known reference before first bar.

Strength long: C>=B+bt; short: C<=B−bt where B is opposing confirmed swing, b>=1. The level must be known before break bar starts; baseline opposing reference frozen at weakness availability, latest confirmed eligible internal swing since swept reference existed (tie stable ID); missing B waits for fresh eligible range, no hindsight selection. Require break after weakness available, not same bar. Proposed displacement ratio abs(C−O)/ATR from preceding completed bars (Wilder 14; TR=max(H−L,abs(H−previousC),abs(L−previousC))). ATR zero/missing blocks only when filter required; otherwise Optional.empty. No color requirement for BOS beyond directional close; optional directional-body filter separate.

Synthetic long Q=1990.0,t=.1,L=1989.8,C=1990.2; B=1994.0; next C=1994.1 passes. Short Q=2010,H=2010.2,C=2009.8,B=2006,C=2005.9 passes. C=Q fails reclaim, C=B fails BOS.

## 5. Stage requirements

1. Resolve references available before candle start from existing swing/liquidity service; rank significant structure then session/day extremes then ordinary swing (research), newest availability then stable ID. Capture reference ID, price, confirmation and consumption state. Reject dual directions.
2. Evaluate wick or first body-break; hold provisional state until next completed eligible reclaim, expire otherwise. Do not reuse consumed reference unless fresh generation. Color policy applies to wick event in rectangle profile only.
3. Freeze opposing swing at weakness availability, wait up to 8 subsequent M15 bars (final eligible unless exclusive cutoff). If weakness extreme strictly breached before strength, invalidate; do not mutate evidence. A new weakness is fresh generation after invalidation.
4. Confirm strength on strict directional BOS and optional ATR/body gate. Emit once with broken swing ID and linked weakness ID. A valid strength event may exist independently for other consumers; pair only matching lineage, direction and temporal order. Track extrema between weakness origin and strength close for downstream range service. Record failure reasons and successful evidence.
5. Parent detects range and POI; component owns no order. Corrections replay with separate revision and audit. Never label this evidence protected swing/CISD automatically.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> IDLE
 IDLE --> BODY_PENDING: Body break
 BODY_PENDING --> WEAKNESS: Next bar reclaims
 BODY_PENDING --> EXPIRED: No reclaim
 IDLE --> WEAKNESS: Wick reclaim
 WEAKNESS --> STRENGTH: Later BOS
 WEAKNESS --> INVALIDATED: Extreme breach
 WEAKNESS --> EXPIRED: Timeout or cutoff
 WEAKNESS --> BLOCKED: Data gap
 BLOCKED --> WEAKNESS: Verified causal replay
 BLOCKED --> EXPIRED: Deadline
 STRENGTH --> [*]
 INVALIDATED --> [*]
 EXPIRED --> [*]
```
Invalidation before strength, no same-bar pairing. State per instrument/timeframe/reference generation; idempotent terminal transition.

## 7. Implementation outline (Java / Spring Boot / TA4J)

```java
public enum WeaknessType { WICK_SWEEP, BODY_BREAK_AND_RECLAIM }
public record WeaknessEvent(String eventId, Direction expectedDirection,
    WeaknessType type, String liquidityReferenceId,
    BigDecimal sweptLevel, BigDecimal extreme, Instant availableAt) {}
public record StrengthEvent(String eventId, Direction direction,
    String brokenSwingId, BigDecimal brokenLevel,
    Optional<BigDecimal> displacementRatio, Instant availableAt) {}
public interface WeaknessStrengthComponent {
    Optional<WeaknessEvent> detectWeakness(MarketContext context);
    Optional<StrengthEvent> detectStrength(MarketContext context);
}
public record WeaknessStrengthPair(String weaknessId, String strengthId,
    String instrument, String sessionId, Timeframe timeframe,
    Instant originStart, Instant availableAt, List<String> evidenceIds) {
    public WeaknessStrengthPair { evidenceIds = List.copyOf(evidenceIds); }
}
public interface WeaknessStrengthLifecycle {
    Optional<WeaknessStrengthPair> onCompletedBar(CompletedBar bar);
}
```
Event context store carries session/timeframe/contract and reference availability; no implicit global context. Optional displacement ratio avoids fabricated zero for unavailable ATR (refinement to earlier analysis).
```java
static boolean wickLong(BigDecimal low, BigDecimal close,
                        BigDecimal q, BigDecimal tick, int n) {
    return low.compareTo(q.subtract(tick.multiply(BigDecimal.valueOf(n)))) <= 0
        && close.compareTo(q) > 0;
}
static boolean bosShort(BigDecimal close, BigDecimal b,
                        BigDecimal tick, int n) {
    return close.compareTo(b.subtract(tick.multiply(BigDecimal.valueOf(n)))) <= 0;
}
```
Mirror predicates for other direction; validate positive tick, minimum n, valid OHLC. BigDecimal exact threshold compareTo, DECIMAL128 for ratios. No conversion to double.

All inputs closed, validated, ordered and available at decision time; use UTC Instant and exchange calendar labels. Same instrument/contract/session/revision; no look-ahead right-hand swing confirmation, forming bars, future extrema or future FVG mitigation. Duplicate identical events ignored, conflicting duplicates or unexpected gaps block and require versioned replay. Persist deterministic IDs (instrument, session, input event IDs, configuration hash, revision), evidence and event sequence; checkpoint and outbox atomically; replay preserves prior decision availability and never retroactively submits orders. Terminal events idempotent. Calendar cutoff exclusive; expiry by scheduled valid bars, no bridging maintenance or roll. At equal timestamps process known broker fills and risk/cutoff before arming, then invalidation before confirmation. Separate immutable evidence from consumer lifecycle state.

Maven module with pure domain core and Spring Boot adapter; immutable validated @ConfigurationProperties, conditional wiring, typed ports for calendar, tick metadata, market snapshot and audit. TA4J DecimalNumFactory-backed BarSeries per contract/timeframe, explicit completed index and availability guard; custom rules for structure, not generic crossings; never convert to double. Pin release and verify adapter API before implementation. PostgreSQL evidence/state/outbox, TimescaleDB canonical bars, bounded cache keyed by data/config revision. Micrometer bounded reason/state counts, processing latency, feed freshness; IDs only in logs/audit. All snippets illustrative, not compiled. JUnit 5, property tests, deterministic replay and legacy parity; target 90% eligibility/lifecycle branch coverage.

## 8. Relationship to TTFM and existing specifications

FreshStructureComponent supplies existing BOS evidence rather than duplicate its detector where semantic match exists; this component adds rejection-to-strength association. Color-specific rectangle evidence is independent of VWAP-based WeaknessCandle; no fake band.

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

Validate exact reference and BOS selection, source aggressive displacement meaning, body reclaim timing, same-bar ambiguity, color restriction and whether failed break without sweep is eligible. Baseline strict sweep; non-sweep failed test separate hypothesis. No production assumptions.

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
| wickLong / wickShort | Mirrored valid evidence |
| equalClose / noSweep | Reject |
| dojiColor / unrestricted | Reject only when required |
| bodyBreak | Provisional only |
| immediateReclaim / delayed | Confirm / expire |
| oppositeSwingUnknown | No pair |
| BOSBeforeWeakness / sameBar | Reject |
| exactTickBOS / equalBOS | Confirm / reject |
| dualSweep | Reject |
| ATRZero / threshold | Block required / inclusive |
| extremeBreachAndBOS | Invalidate wins |
| finalBar / hardDeadline | Eligible / expire |
| futurePivot / duplicate / gap | No hindsight / idempotent / block |
| restart / legacyParity | Identical evidence and unaffected trades |

JUnit example: assertTrue(wickLong(new BigDecimal("1989.8"),new BigDecimal("1990.2"),new BigDecimal("1990"),new BigDecimal(".1"),1)); assertFalse for close=1990. Property tests mirrored direction, scale-insensitive comparison, no future evidence. Add WS01 reference ranking, WS02 reclaim delay, WS03 body/ATR threshold, WS04 pair lifetime; evaluate downstream cost-adjusted results.

## 11. Cost model

Sweep and BOS threshold influence stop distance and opportunity frequency; compare cost/R by weakness type, no independent component P&L.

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
