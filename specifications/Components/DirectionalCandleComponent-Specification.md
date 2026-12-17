# Directional Candle Component — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, IBKR execution adapters; TTFM 2027 v0.7.  
**Source:** Mulham Trading, *This "ONE CANDLE" Strategy Works Everyday*.  
**Notation:** S = source concept from preceding timestamped analysis; E = engineering formalization; P = proposed research variant; I = inherited existing contract. MUST denotes proposed software acceptance requirement, not a verified trading edge. All new consumers disabled by default. Existing files unchanged.

## 1. Purpose and scope

Detect and qualify single- or two-parent-candle directional formations. S: liquidity weakness, rapid opposite momentum and structural break; E: exact close predicates, ordered LTF evidence, immutable geometry and freshness. Reuse JadeCap strict geometry, existing structure references and WeaknessStrength where temporal contract matches. No order creation. A directional candle is not by itself a confirmed protected swing or TTFM permission.

## 2. Model overview

```text
BULLISH                              BEARISH
 prior H ----+---- C above H         sweep high H ----^
             |  [green body]         prior H ---------|---
 prior L ----+---|---------                           [red body]
 sweep low L ----v                   prior L ---------|--- C below L
 weakness -> immediate BOS           weakness -> immediate BOS
```
Synthetic illustration; HTF OHLC alone does not prove intrabar sweep preceded BOS.
```mermaid
flowchart TD
 A[Closed parent / two-parent window] --> B[Outside geometry or structural references]
 B --> C[Ordered constituent LTF weakness and BOS]
 C --> D[Speed and strength gates]
 D --> E[Freeze directional candle and evidence]
 E --> F[Freshness evaluation]
```

## 3. Configuration

```yaml
trading:
  components:
    directional-candle:
      enabled: false
      version: "0.1"
      formation: STRICT_OUTSIDE_BAR
      profile: FIFTEEN_ONE
      profiles:
        DAILY_HOURLY: {setup: D1, entry: H1}
        FOUR_HOUR_FIFTEEN: {setup: H4, entry: M15}
        HOURLY_FIVE: {setup: H1, entry: M5}
        FIFTEEN_ONE: {setup: M15, entry: M1}
      minimum-sweep-ticks: 1
      minimum-bos-ticks: 1
      require-origin-poi: true
      maximum-ltf-reversal-bars: 2
      body-ratio-filter-enabled: false
      minimum-body-ratio: "0.60"
      displacement-filter-enabled: false
      atr-period: 14
      minimum-displacement-atr: "1.0"
      close-location-filter-enabled: false
      minimum-close-location: "0.75"
      max-setup-age-parent-bars: 2
      invalidate-on-objective-consumed: true
      invalidate-on-opposite-directional: true
      invalidate-on-opposite-bos: true
      invalidate-on-extreme-breach: true
      invalidate-on-poi-invalidation: true
      max-extension-filter-enabled: false
      max-extension-ratio: "0.50"
```
Require positive tick/count, ratios 0..1 for body and close location, positive ATR threshold, exact profile pairs; max-extension ratio measured relative to frozen range and experimental. All defaults E except source timeframe pairs and rapid one/two candles concept.

## 4. Definitions

Let reference high Hp, low Lp known before parent begins, tick t. Strict long L<=Lp−t and C>=Hp+t; short H>=Hp+t and C<=Lp−t. JadeCap OutsideBarDetector provides strict comparison, tick gate additional. For structural mode use qualified adverse liquidity Q and opposing B known before relevant parent begins; long L<=Q−t,C>=B+t; short H>=Q+t,C<=B−t. Both require ordered constituent evidence. Two-candle mode: first completed parent shows wick reclaim (long L<=Q−t,C>Q; short H>=Q+t,C<Q), consecutive second closes beyond B; combined O=first open,H=max highs,L=min lows,C=second close. No strict adverse breach of first weakness extreme on second parent baseline. Distinguish source two-parent description from two LTF bars.

Momentum: count inclusive completed LTF bars from sweep bar to first directional close beyond B (n=1 for same constituent, n=2 adjacent). B and Q available before sweep bar start. Need sweep before strength: for same LTF bar require ordered trade/tick evidence of sweep followed by directional close (and no prior chosen BOS); without ordered proof use separate relaxed OHLC-only research arm, not baseline. Because ordinary WeaknessStrengthLifecycle rejects same-bar pairing, reuse its predicates/evidence for distinct sequential bars only; separate intra-bar adapter records genuine ordered evidence rather than forging pair. Require BOS within max 2 LTF bars and within formation window; no intervening adverse breach. If multiple eligible sweeps use earliest causal sequence; ambiguity/dual sweep reject baseline. HTF close must preserve BOS and no opposite confirmed BOS before close. LTF reference may differ from HTF reference only in registered variant; baseline same B,Q. Missing constituent data -> block, not classify weak.

Body ratio=abs(C−O)/(H−L); directional close location long (C−L)/width, short (H−C)/width; displacement=abs(C−O)/preceding ATR(14), Wilder seed, previous completed parent bars only; for two-parent aggregate use ATR before first parent. Exact compare products for thresholds, DECIMAL128 ratios for reporting. Body/ATR/close-location filters optional and separate from mandatory speed. Zero width reject; missing/zero ATR blocks if required, Optional.empty otherwise.

Synthetic bearish previous [2405,2415], candle O2414,H2420,L2400,C2402; tick .1; body ratio .60, close location .90, displacement 1.2 if prior ATR10. Mirror long O2406,H2420,L2400,C2418 against same reference. Only qualifies if actual ordered weakness/BOS and location evidence available.

## 5. Stage requirements

1. Resolve actual contract and calendar-aligned complete parent, with constituent LTF coverage; exclude truncated setup bars. D1 uses actual exchange trading session, H4 may have truncated final interval. Same session for intraday formation; D1 two-parent consecutive trading sessions allowed only with explicit continuity and same contract, no rollover.
2. Resolve references and origin POI as of parent start (known before sweep). Require qualifying liquidity at/inside pre-existing POI baseline; optional origin filter ablation. Stable ranking by qualified structural evidence then recent confirmation then ID; no hindsight reference choice.
3. Evaluate selected formation, then ordered momentum as §4. Parent availableAt=max(parent close, all evidence availability). No orders from constituent bars. Freeze geometry and source IDs; no later expansion. For two-parent pattern preserve both IDs and bounds.
4. Freshness adapter consumes FreshStructureEvidence.isFresh when applicable; retain independent direction-specific lifecycle. Select external structural objective known at activation, strictly beyond favorable candle extreme, freeze ID. Candle extreme target alternative is not consumed at formation; only subsequent touch counts. No objective known -> no entry eligibility. During post-formation monitoring retire on strict adverse extreme breach, opposite confirmed directional candle/BOS, required POI invalidation, external objective touched, or opposing POI reaction (qualified opposite BOS after touch). Optional max extension measured from favorable extreme/width before entry. No vague discretionary reaction labels. At most one active candidate per strategy/contract/profile; newer same-direction ignored baseline until terminal, opposite supersedes.
5. Deadline min of parent permission, data/contract expiry, entry cutoff and end of second subsequent complete parent (exclusive time). Count completed parent intervals, no synthetic holidays; D1 research uses next tradable sessions but intraday flatten rule still applies unless separately approved overnight. At cutoff no new entry. Detect missed retest separately. Consumer handles order/position reconciliation.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> CANDIDATE
 CANDIDATE --> ACTIVE: Geometry and ordered momentum verified
 CANDIDATE --> REJECTED: Invalid evidence
 ACTIVE --> ACTIVE: Fresh observation
 ACTIVE --> OBJECTIVE_CONSUMED: Subsequent objective touch
 ACTIVE --> SUPERSEDED: Opposite directional evidence
 ACTIVE --> INVALIDATED: Adverse breach or POI/BOS invalidation
 ACTIVE --> EXPIRED: Deadline
 ACTIVE --> BLOCKED: Data gap
 BLOCKED --> ACTIVE: Verified replay while valid
 BLOCKED --> EXPIRED: Deadline
```
Cutoff and invalidation precede confirmation; existing fills handled first. State is separate from immutable formation, no reactivation of terminal evidence.

## 7. Implementation outline (Java / Spring Boot / TA4J)

```java
public enum DirectionalCandleType { STRICT_OUTSIDE_BAR,
    STRUCTURAL_DIRECTIONAL, TWO_CANDLE_DIRECTIONAL }
public record DirectionalCandle(String id, String instrument, String sessionId,
    Timeframe timeframe, Direction direction, DirectionalCandleType type,
    BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
    BigDecimal bodyRatio, Optional<BigDecimal> displacementRatio,
    String weaknessEventId, String strengthEventId,
    Instant availableAt, Instant expiresAt) {}
public interface DirectionalCandleComponent {
    Optional<DirectionalCandle> detect(MarketContext context);
    boolean isInvalidated(DirectionalCandle candle, MarketContext context);
}
public record DirectionalMomentumEvidence(String id, String weaknessId,
    String strengthId, int inclusiveLtfBars, Timeframe observationTimeframe,
    boolean orderedIntrabarEvidence, Instant availableAt, List<String> sourceIds) {
    public DirectionalMomentumEvidence { sourceIds = List.copyOf(sourceIds); }
}
public enum DirectionalCandleState { ACTIVE, POI_SELECTED, ENTRY_ARMED,
    OBJECTIVE_CONSUMED, SUPERSEDED, INVALIDATED, EXPIRED, BLOCKED }
public record DirectionalCandleFreshness(String candleId, DirectionalCandleState state,
    boolean objectiveConsumed, boolean oppositeStructureConfirmed,
    boolean adverseExtremeBreached, Instant evaluatedAt, String reason) {}
public interface DirectionalCandleFreshnessPolicy {
    DirectionalCandleFreshness evaluate(DirectionalCandle candle, MarketContext context);
}
```
Store parent IDs, Q/B IDs, contract and revision, frozen objective and actual evidence in companion immutable lineage. Legacy WeaknessStrengthPair cannot represent same-bar sequence; separate DirectionalMomentumEvidence uses actual ordered observations. HighProbabilityRange.detect may be consumed only on genuinely valid existing pair; strict outside formation uses own immutable bounds, no fake range pair or changed range lifecycle.
```java
static boolean strictLong(BigDecimal low, BigDecimal close,
                          BigDecimal prevLow, BigDecimal prevHigh, BigDecimal tick) {
    return low.compareTo(prevLow.subtract(tick)) <= 0
        && close.compareTo(prevHigh.add(tick)) >= 0;
}
static boolean ratioPass(BigDecimal numerator, BigDecimal width, BigDecimal threshold) {
    if (width.signum() <= 0) return false;
    return numerator.compareTo(width.multiply(threshold)) >= 0;
}
```
Use existing OutsideBarDetector in TA4J adapter; above is tick gate reference, not second competing implementation. Validate data/availability before pure geometry. No double arithmetic.

All inputs closed, validated, ordered and available at decision time; use UTC Instant and exchange calendar labels. Same instrument/contract/session/revision; no look-ahead right-hand swing confirmation, forming bars, future extrema or future FVG mitigation. Duplicate identical events ignored, conflicting duplicates or unexpected gaps block and require versioned replay. Persist deterministic IDs (instrument, session, input event IDs, configuration hash, revision), evidence and event sequence; checkpoint and outbox atomically; replay preserves prior decision availability and never retroactively submits orders. Terminal events idempotent. Calendar cutoff exclusive; expiry by scheduled valid bars, no bridging maintenance or roll. At equal timestamps process known broker fills and risk/cutoff before arming, then invalidation before confirmation. Separate immutable evidence from consumer lifecycle state.

Maven module with pure domain core and Spring Boot adapter; immutable validated @ConfigurationProperties, conditional wiring, typed ports for calendar, tick metadata, market snapshot and audit. TA4J DecimalNumFactory-backed BarSeries per contract/timeframe, explicit completed index and availability guard; custom rules for structure, not generic crossings; never convert to double. Pin release and verify adapter API before implementation. PostgreSQL evidence/state/outbox, TimescaleDB canonical bars, bounded cache keyed by data/config revision. Micrometer bounded reason/state counts, processing latency, feed freshness; IDs only in logs/audit. All snippets illustrative, not compiled. JUnit 5, property tests, deterministic replay and legacy parity; target 90% eligibility/lifecycle branch coverage.

## 8. Relationship to TTFM and existing specifications

JadeCap strict detector unchanged; WeaknessStrength sequence reused where compatible, same-LTF-bar ordered adapter independent. FreshStructure provides explicit as-of freshness but no automatic lifetime extension. HighProbabilityRange used for optional LTF continuation after parent close, not forced to represent strict single candle. PricePosition handles frozen bounds. POI and rectangle reuse strategy adapter. Parent TTFM permission remains mandatory only in opt-in hierarchical profile.

| Existing contract | Additive mapping (P) |
|---|---|
| TTFM 2027 v0.7 | Optional profile subordinate to DailyPermission and native daily wick/alignment/objective/cutoffs; no new autonomous authorization |
| Fractal Model v0.5 | Reuse causal C2/C3/C4, CISD and alignment; weakness is not necessarily C2 |
| Protected Swing | Reuse qualified swing and stop evidence; BOS is not necessarily CISD |
| Point of Interest | Use PoiDetector/PoiSelectionPolicy and lifecycle, attach mitigation snapshot; do not replace parentSwingId/generation |
| Fresh Structure / Gold Engulfing | Consume FreshStructureEvidence only after availableAt and isFresh; optional engulfing POI with existing zone modes |
| Wick Rectangle | Existing create(WeaknessCandle) requires VWAP evidence; no fabricated band; reuse RangeRectangleGeometry where real range lineage exists; otherwise directional-candle scoped adapter as detailed in strategy |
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

Open: exact speed anchor and same-bar evidence, source two-parent boundaries, origin POI ranking, candle color/body thresholds, freshness deadlines, objective selection. Strict baseline may be more selective than source. Compare OHLC-only same-bar assumption separately and label uncertainty. No verified chart frame or exact trade reproduction.

## 10. Test and validation plan

### 10.1 Shared strategy experiment registry (all 20)

| ID | Experiment | Objective |
|---|---|---|
| E01 | Strict single-candle outside bar | Baseline |
| E02 | Structural directional candle | Broader structural references |
| E03 | Two-candle directional formation | Alternative formation |
| E04 | Weakness without momentum filter | Incremental speed contribution |
| E05 | One vs two vs four reversal bars | Speed sensitivity |
| E06 | Body/range ratio | Candle strength |
| E07 | ATR displacement filter | Volatility-normalized momentum |
| E08 | Meaningful liquidity and origin key level | Location quality |
| E09 | 50% Fibonacci | Baseline |
| E10 | 61.8% Fibonacci | Source example |
| E11 | 70.5% Fibonacci | Source example |
| E12 | 75% Fibonacci | Deeper research variation |
| E13 | FVG midpoint versus Fibonacci | POI comparison |
| E14 | Protected Swing / CISD | LTF confirmation |
| E15 | Wick rectangle confirmation | Alternative entry |
| E16 | Objective consumption and freshness | Stale setup avoidance |
| E17 | All four timeframe pairs | Timeframe sensitivity |
| E18 | Candle extreme vs LTF structural stop | Stop efficiency |
| E19 | TTFM, JadeCap, SMT and PSP confluence | Incremental evidence |
| E20 | Walk-forward portfolio | Robustness and correlation |

All arms share data, risk, fees, latency and fill policy. E04 removes rapid speed gate only, not sweep/BOS. Compare E01 with native JadeCap baseline and matched geometry with additional filters removed; report both. E16 ablate optional freshness guards only; hard risk, session, availability and adverse extreme constraints never disabled. Pre-register thresholds, trial budget and acceptance gates. Report rejected and missed entries, not only filled winners. Use actual contract-specific M1 data and ordered quotes/trades where available; GC/MGC first, MNQ/NQ separately, source forex examples separately with venue-specific costs. Chronological 9 months training, 3 validation, 6 OOS, advance 6; untouched holdout, purge overlaps and embargo. For sparse D1 samples expand windows without tuning on holdout. Report net expectancy, PF, drawdown, MAE/MFE, duration, fill rate, rejection reasons, costs/R, confidence intervals by session blocks, loss streaks, session/volatility strata and portfolio overlap. No executed tests or measured edge. Require positive robust OOS net expectancy with uncertainty, approved drawdown budget, replay and paper-trading acceptance before live.

### 10.2 Component-specific unit and integration tests

| Test | Expected |
|---|---|
| strict bullish/bearish | mirrored tick geometry |
| equal reference / sweep only / BOS only | reject |
| same LTF bar without ticks | reject strict baseline |
| same bar ordered sweep then close | valid evidence, no forged pair |
| 1/2/4 LTF bars | pass/pass/fail default |
| BOS before sweep | reject |
| two parent aggregate / gap | exact bounds / block |
| ATR missing / zero | optional missing / required reject |
| ratio exact threshold | pass |
| parent close unavailable | no eligibility |
| objective consumed / opposite BOS | terminal |
| extreme equality/breach | wait/invalidate |
| D1 roll / truncated H4 | reject |
| stale / replay / duplicate | no reactivation, deterministic |
| legacy JadeCap parity | unchanged |

JUnit example: assertTrue(strictLong(new BigDecimal("2399.9"),new BigDecimal("2415.1"),new BigDecimal("2400"),new BigDecimal("2415"),new BigDecimal(".1"))); assertFalse with equal close. D01 strict vs relaxed intrabar evidence, D02 speed anchor, D03 two-parent aggregate, D04 competing candle generation; report downstream net outcomes.

## 11. Cost model

Momentum and candle width affect stop distance and transaction-cost burden. No component-generated P&L.

No component itself executes orders. Shared portfolio service applies risk and fee schedule. For entry E, stop S, target T, tick t>0, tick value V>0 and integer quantity Q: gross risk=abs(E−S)/t*V*Q; gross reward=abs(T−E)/t*V*Q. Net loss=gross risk+loss-cost; net win=gross reward−win-cost. Net RR=net win/net loss; break-even p=net loss/(net win+net loss) if net win positive. For constant cost c in R, fixed win W and loss 1R: net expectancy=pW−(1−p)−c; break-even=(1+c)/(W+1). Variable exits use realized P&L and initial risk, no hindsight.

| Instrument | Contract unit | Tick size | Tick value |
|---|---:|---:|---:|
| GC | 100 oz | $0.10/oz | $10 |
| MGC | 10 oz | $0.10/oz | $1 |

Use runtime exchange/broker metadata. Hypothetical MGC 10-tick stop and 26-tick target, $2 round-trip fees and 2 ticks total friction: gross loss $10, win $26, net loss $14, win $22, net RR 1.5714; break-even 38.89%. No broker quote. Avoid double-charging spread/slippage already embedded in fills. Stress 0/1/2/4/8 ticks per side, doubled fees, gaps, partial execution, news and session-dependent liquidity. Narrow stops can make cost/R excessive. Skip zero quantity, inadequate net room or margin; never widen stop or increase risk to force a trade. Actual gap losses can exceed modeled risk.

Personal and evaluation policies are separate from entry signal. Equity-based budget and available loss limit, daily cap, trailing drawdown, margin and program constraints must be verified before order; nominal funded balance is not permitted loss budget. No martingale, revenge size or automatic doubling. Fixed fractional sizing is inherited research policy, not a verified rule of this video; no guarantee of profits. Use paper only pending validation.

## 12. Non-goals

No guaranteed profits, live deployment, broker routing within components, undocumented source assumptions treated as fact, modifications to existing specifications, or retrospective signals. No screenshot recreation, compiled implementation or backtest results. New policies research only.

## 13. Source references

Primary: https://www.youtube.com/watch?v=maK6qGILWcY — Mulham Trading, July 27, 2026. Previous browser analysis verified title, channel, description, chapters and transcript through 17:32. No independent chart frames or broker fills verified. All diagrams synthetic; no inferred exact dates/prices or statistical win rate.

| Timestamp | Topic |
|---|---|
| 00:22–01:02 | Directional candle provides direction, entry, stop and target |
| 01:03–02:45 | Weakness and liquidity |
| 02:46–04:49 | Rapid momentum, BOS, one/two candles |
| 04:50–06:24 | D1/H1, H4/M15, H1/M5, M15/M1 |
| 06:25–07:49 | Single/two-candle identification |
| 07:50–11:12 | Daily/hourly imbalance, midpoint, SNR, 1.5R nearer target |
| 11:13–12:31 | M15/M1 61.8% missed entry |
| 12:32–13:43 | M15/M1 70.5%, almost 5R favorable move described |
| 13:44–15:42 | GBP/JPY, 61.8/70.5 confluence, planned 4R target not reached; discretionary exit |
| 15:43–17:16 | Immediate retest, opposing POI reaction, consumed objective and stale setup |
| 17:17–17:32 | Conclusion |

Caption corrections (wick, FVG, BOS) interpreted in context. Exact momentum counting, Fibonacci orientation/anchor, structural reference, candle-open vs close wording, target ranking and time expiry not formalized by presenter; proposed here. Universal applicability claim unverified. Technical references from analysis: https://www.cmegroup.com/markets/metals/precious/e-micro-gold/specs ; https://ta4j.github.io/ta4j-wiki/Num.html .

Library contracts read for this extraction: JadeCapOutsideBarStrategy-Specification.md, WeaknessStrengthComponent-Specification.md, HighProbabilityRangeComponent-Specification.md, PricePositionComponent-Specification.md, MulhamRangeScalpingStrategy-Specification.md, MulhamGoldEngulfingStrategy-Specification.md (embedded FreshStructure and EngulfingCandle contracts), PointOfInterestComponent-Specification.md, WickRectangleComponent-Specification.md, Ttfm2027Strategy-SpecificationV0.7.md. Other TTFM mappings are proposed from prior analysis, not newly audited implementation contracts. All originals preserved.
