# Fibonacci Retracement Component — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, IBKR execution adapters; TTFM 2027 v0.7.  
**Source:** Mulham Trading, *This "ONE CANDLE" Strategy Works Everyday*.  
**Notation:** S = source concept from preceding timestamped analysis; E = engineering formalization; P = proposed research variant; I = inherited existing contract. MUST denotes proposed software acceptance requirement, not a verified trading edge. All new consumers disabled by default. Existing files unchanged.

## 1. Purpose and scope

Calculate immutable directional retracement prices from a frozen known range. S: 61.8%, 70.5% examples, 50% imbalance midpoint discussed separately. E: exact full-range anchor convention, ratio normalization, tick rounding adapter, lifecycle and validation. 50% range differs from 50% FVG; do not conflate. No orders or probability claims.

## 2. Model overview

```text
SHORT (retracement upward)    LONG (retracement downward)
H 2420  r=1 stop              H 2420 r=0 objective
 2414.10 r=.705                 2410 r=.50
 2412.36 r=.618                 2407.64 r=.618
 2410.00 r=.50                  2405.90 r=.705
L 2400  r=0 objective         L 2400 r=1 stop
```
Synthetic mirror; no guaranteed reaction. Coordinate increases from L to H for short, decreases from H to L for long.

## 3. Configuration

```yaml
trading:
  components:
    fibonacci-retracement:
      enabled: false
      version: "0.1"
      anchor: FULL_DIRECTIONAL_RANGE
      ratios: ["0.50", "0.618", "0.705", "0.75"]
      default-ratio: "0.618"
      allow-endpoints: true
      consumer-mode: DISABLED
      tick-rounding: DIRECTIONAL_LIMIT
      math-context: DECIMAL128
```
Reject missing/empty ratios, null values, outside [0,1], duplicate numeric ratios (scale insensitive), invalid direction or H<=L. Pure calculator allows endpoints; strategy excludes r=0/1 unless expressly valid under strict location/bracket gates. Body-only or swing anchor separate research choice, not baseline.

## 4. Definitions

D=H−L>0. Short level=L+rD; long=H−rD. Exact BigDecimal multiplication/add/subtract (no MathContext rounding needed for finite decimals). Ratio canonical key stripTrailingZeros; compareTo numeric equality; reject duplicates before Map.copyOf. Directional depth r differs from PricePosition PP: short PP=r, long PP=1−r, if same range. EQ=r=.5. H/L frozen at source availability. No silently recomputed level after new extreme.

| r | Short 2400–2420 | Long 2400–2420 | Gross RR to opposite extreme, no buffer/cost |
|---|---:|---:|---:|
| .50 | 2410.00 | 2410.00 | 1.00 |
| .618 | 2412.36 | 2407.64 | 1.618 |
| .705 | 2414.10 | 2405.90 | 2.3898 |
| .75 | 2415.00 | 2405.00 | 3.00 |

RR=r/(1−r), not valid at r=1, no claim of expectancy. Tick rounding buy FLOOR, sell CEILING for limit; .618 MGC short 2412.4, long 2407.6. Revalidate inside range, strict retracement relative to closing price, current marketability, risk and actual fill after snapping. FVG midpoint=(zoneHigh+zoneLow)/2 computed independently from directional range. Fibonacci 61.8/70.5 confluence tolerance P integer ticks; compare exact abs(level−POI midpoint)<=tolerance*tick.

## 5. Stage requirements

1. Accept completed directional candle or generic authorized frozen range adapter; validate identity, revision, availability and geometry. Pure math may be used independently without event inference.
2. Normalize ratio list, calculate exact prices, return immutable map; use deterministic sorted order when serializing (Map.copyOf does not guarantee iteration order). No price snapping in snapshot.
3. Consumer selects exactly one predeclared ratio or POI policy before order submission; no hindsight selection of best fill. Recheck freshness, range, permission and objective; no retrofill if already traded through before submission.
4. When candle expires or superseded, its levels remain in audit but no longer authorize entry. Input revision requires new immutable generation; never overwrite old level set. Actual orders managed by strategy.
5. Support all four timeframe profiles unchanged; component timeframe-independent math. Prevent anchor mismatch between D1 and LTF FVG; all comparisons use same price units and actual contract.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> WAITING_ANCHOR
 WAITING_ANCHOR --> LEVELS_AVAILABLE: Frozen valid range
 LEVELS_AVAILABLE --> LEVELS_AVAILABLE: Read immutable levels
 LEVELS_AVAILABLE --> RETIRED: Source expired or invalidated
 LEVELS_AVAILABLE --> BLOCKED: Revision inconsistency
 BLOCKED --> RETIRED: Old revision retired
 RETIRED --> WAITING_ANCHOR: New source generation
```
Pure calculation stateless; lifecycle wrapper tracks source eligibility, no order states.

## 7. Implementation outline (Java / Spring Boot / TA4J)

```java
public record FibonacciRetracement(String sourceId, Direction direction,
    BigDecimal rangeHigh, BigDecimal rangeLow, Map<BigDecimal, BigDecimal> levels,
    Instant availableAt) {
    public FibonacciRetracement { levels = Map.copyOf(levels); }
}
public interface FibonacciRetracementComponent {
    FibonacciRetracement calculate(DirectionalCandle candle, List<BigDecimal> ratios);
}
public final class FibonacciMath {
    public static BigDecimal retracement(BigDecimal high, BigDecimal low,
            BigDecimal ratio, Direction direction) {
        Objects.requireNonNull(direction);
        if (high.compareTo(low) <= 0 || ratio.signum() < 0 ||
            ratio.compareTo(BigDecimal.ONE) > 0)
            throw new IllegalArgumentException("Invalid range or ratio");
        var distance = high.subtract(low).multiply(ratio);
        return direction == Direction.LONG ? high.subtract(distance) : low.add(distance);
    }
    public static BigDecimal limitPrice(BigDecimal price, BigDecimal tick, Direction d) {
        Objects.requireNonNull(d);
        if (tick.signum() <= 0) throw new IllegalArgumentException("Invalid tick");
        return price.divide(tick, 0, d == Direction.LONG
            ? RoundingMode.FLOOR : RoundingMode.CEILING).multiply(tick);
    }
}
```
Generic frozen-range adapter may delegate to FibonacciMath with actual authorized bounds; no fabricated DirectionalCandle or evidence. Use existing PricePositionComponent.evaluate for classification, not duplicate formula implementation. Immutable map with keys normalized, deterministic serialization and source revision metadata. TA4J adapter reads BigDecimal-backed Num at closed index and delegates pure math; no floating point.

All inputs closed, validated, ordered and available at decision time; use UTC Instant and exchange calendar labels. Same instrument/contract/session/revision; no look-ahead right-hand swing confirmation, forming bars, future extrema or future FVG mitigation. Duplicate identical events ignored, conflicting duplicates or unexpected gaps block and require versioned replay. Persist deterministic IDs (instrument, session, input event IDs, configuration hash, revision), evidence and event sequence; checkpoint and outbox atomically; replay preserves prior decision availability and never retroactively submits orders. Terminal events idempotent. Calendar cutoff exclusive; expiry by scheduled valid bars, no bridging maintenance or roll. At equal timestamps process known broker fills and risk/cutoff before arming, then invalidation before confirmation. Separate immutable evidence from consumer lifecycle state.

Maven module with pure domain core and Spring Boot adapter; immutable validated @ConfigurationProperties, conditional wiring, typed ports for calendar, tick metadata, market snapshot and audit. TA4J DecimalNumFactory-backed BarSeries per contract/timeframe, explicit completed index and availability guard; custom rules for structure, not generic crossings; never convert to double. Pin release and verify adapter API before implementation. PostgreSQL evidence/state/outbox, TimescaleDB canonical bars, bounded cache keyed by data/config revision. Micrometer bounded reason/state counts, processing latency, feed freshness; IDs only in logs/audit. All snippets illustrative, not compiled. JUnit 5, property tests, deterministic replay and legacy parity; target 90% eligibility/lifecycle branch coverage.

## 8. Relationship to TTFM and existing specifications

PricePosition provides normalized coordinate, this component calculates directional level. Use optional entry-policy adapters for JadeCap, Positional Entry, Fractal, Range Scalping and TTFM profiles without overriding existing EQ or POI anchors. Freshness and POI owned by parent; never equate retracement levels to known liquidity or structural evidence.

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

Source exact Fibonacci anchor unclear, baseline full candle/aggregate range proposed. Compare body/swing anchors independently. 75% and 50% range entries are research alternatives. No assumption a ratio has predictive power; compare to arbitrary matched depths and native POI entry.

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
| .618 and .705 short/long | exact table prices |
| endpoints 0/1 | favorable/adverse extreme |
| .5 | EQ mirror |
| negative / >1 / duplicate scaled | reject |
| zero/reversed range / null | reject |
| .618 tick rounding | 2412.4 / 2407.6 |
| frozen source / later high | no move |
| missing availability / expiry | no consumer authorization |
| duplicate/replay | stable map values |
| long+short levels | equals H+L |
| future anchor / roll | reject adapter |
| legacy parity | unchanged |

JUnit example: assertEquals(0,FibonacciMath.retracement(new BigDecimal("2420"),new BigDecimal("2400"),new BigDecimal(".705"),Direction.SHORT).compareTo(new BigDecimal("2414.10"))); property test monotonicity, mirrored sum, positive scaling/translation, exact decimals. F01 anchor, F02 depth grid, F03 tick snapping/marketability, F04 FVG confluence tolerance, F05 missed-fill rate. No test execution claimed.

## 11. Cost model

Depth changes theoretical RR and fill probability. With full range target and stop, r/(1−r) before friction; do not select depth using realized winners. At 70.5% MGC example with 2420.1 stop, 2414.1 entry, 2400 target, gross $60 risk/$141 reward, hypothetical $4 cost => net $64/$137, RR 2.140625, break-even 31.84%.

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
