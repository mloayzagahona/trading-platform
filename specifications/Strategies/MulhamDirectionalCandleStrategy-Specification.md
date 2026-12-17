# Mulham Directional Candle Strategy — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-10 ET  
**Stack:** Java 21, Spring Boot, Maven, TA4J, IBKR execution adapters; TTFM 2027 v0.7.  
**Source:** Mulham Trading, *This "ONE CANDLE" Strategy Works Everyday*.  
**Notation:** S = source concept from preceding timestamped analysis; E = engineering formalization; P = proposed research variant; I = inherited existing contract. MUST denotes proposed software acceptance requirement, not a verified trading edge. All new consumers disabled by default. Existing files unchanged.

## 1. Purpose and scope

Implement independent multi-timeframe momentum-qualified directional continuation strategy for GC/MGC first, MNQ/NQ separately. S: weakness/liquidity, fast reversal, BOS, lower-timeframe entry inside directional candle, freshness after immediate retest. S: four timeframe pairs, Fibonacci .618/.705, FVG midpoint, SNR/order block alternatives. E: deterministic geometry, order timing, filters, risk and lifecycles. Reuse existing contracts; no change to JadeCap or TTFM. Research only.

## 2. Model overview

```mermaid
flowchart TD
 A[Closed HTF directional formation] --> B[Ordered LTF sweep and BOS]
 B --> C[Freeze range and meaningful origin]
 C --> D[FreshStructure and objective check]
 D --> E[Select entry policy and freeze levels]
 E --> F[Risk and portfolio reservation]
 F --> G[Resting limit or next executable open]
 G --> H[Protect fills and manage bracket]
 H --> I[Exit and reconcile]
```
```text
BULLISH                                 BEARISH
H ---close--- favorable extreme         H ---protective extreme---
      /\   / objective                      \    / retracement
EQ --/--\-/--------------               EQ ---\--/---------------
    /   entry<close                             \/ entry>close
L -v sweep/stop                         L ------close/favorable---
```
Actual entry must be inside range and strictly below bullish close or above bearish close. Source mentions next opening price and possibly opening price inconsistently; proposed close gate baseline, optional next-open gate only after actual open available. Synthetic diagrams not chart frames.

## 3. Configuration

```yaml
trading:
  strategies:
    mulham-directional-candle:
      version: "0.1"
      enabled: false
      mode: BACKTEST_ONLY
      instruments: [MGC, GC, MNQ, NQ]
      profile: FIFTEEN_ONE
      timeframe-profiles:
        DAILY_HOURLY: {setup: D1, entry: H1}
        FOUR_HOUR_FIFTEEN: {setup: H4, entry: M15}
        HOURLY_FIVE: {setup: H1, entry: M5}
        FIFTEEN_ONE: {setup: M15, entry: M1}
      formation:
        mode: STRICT_OUTSIDE_BAR
        require-liquidity-sweep: true
        require-confirmed-bos: true
        minimum-sweep-ticks: 1
        minimum-bos-ticks: 1
      momentum:
        maximum-ltf-reversal-bars: 2
        body-ratio-filter-enabled: false
        minimum-body-ratio: "0.60"
        displacement-filter-enabled: false
        atr-period: 14
        minimum-displacement-atr: "1.0"
        close-location-filter-enabled: false
        minimum-close-location: "0.75"
      location:
        require-key-level-context: true
        require-retracement-inside-candle: true
        require-above-bearish-close: true
        require-below-bullish-close: true
      entry:
        mode: FIBONACCI_LIMIT
        retracement-ratio: "0.618"
        retracement-ratios: ["0.50", "0.618", "0.705", "0.75"]
        fvg-entry-mode: MIDPOINT
        require-ltf-confirmation: false
        rectangle-new-extreme-policy: REJECT
        max-active-orders: 1
      freshness:
        invalidate-on-objective-consumed: true
        invalidate-on-opposite-directional: true
        invalidate-on-opposite-bos: true
        invalidate-on-extreme-breach: true
        invalidate-on-poi-invalidation: true
        invalidate-on-opposing-poi-reaction: true
        max-setup-age-parent-bars: 2
        max-extension-filter-enabled: false
        max-extension-ratio: "0.50"
      risk:
        stop-mode: DIRECTIONAL_CANDLE_EXTREME
        stop-buffer-ticks: 1
        target-mode: STRUCTURAL_LIQUIDITY
        minimum-net-reward-risk: "1.5"
        maximum-trades-per-session: 3
        maximum-positions-per-instrument: 1
        break-even-enabled: false
        allow-stop-widening: false
      confluence:
        fractal-model: false
        protected-swing: false
        smt-divergence: false
        psp-divergence: false
        vwap-deviation: false
      execution:
        market-fill-policy: NEXT_EXECUTABLE_OPEN
        limit-fill-policy: CONSERVATIVE_PRICE_THROUGH
        same-bar-resolution: STOP_FIRST
        slippage-ticks-per-side: 1
        fee-source: BROKER_SCHEDULE
      session:
        timezone: America/New_York
        use-exchange-calendar: true
        flatten-before-close-minutes: 5
        intraday-profiles: {allow-overnight: false}
        swing-profiles: {allow-overnight: false, requires-separate-risk-approval: true}
```
Config validation: exactly supported profile pairs, positive ticks/age, ratio bounds and recognized entry/stop/target modes. Risk fraction, margin and account loss caps owned by approved shared risk policy. Calendar cutoff exclusive. D1/H1 may carry setup evidence into next trading session but not positions unless separately approved overnight policy; intraday formation does not carry across session. No live switch in v0.1.

## 4. Definitions

Directional formation definitions: strict LONG L<=previousLow−tick and C>=previousHigh+tick, SHORT H>=previousHigh+tick and C<=previousLow−tick. Structural alternative substitutes causal confirmed adverse Q/opposing B; two-parent alternative combines wick reclaim then consecutive BOS. Refer to DirectionalCandleComponent v0.1 for geometry and ordered speed rules. LTF sweep and opposing close within inclusive one/two constituent bars; same-LTF-bar must have ordered trade evidence, otherwise relaxed experiment only. HTF close mandatory. Optional body/range, preceding ATR and directional close location gates. Never infer sweep order from HTF OHLC.

Retracement D=H−L; short entry=L+rD, long=H−rD. PricePosition PP=(P−L)/D; long PP=1−r, short=r. 50% FVG midpoint distinct from 50% candle retracement. FVG bullish first high<third low, bearish first low>third high, confirmed three consecutive closed bars; use existing POI detection and lifecycle. Entry price within [L,H] and strictly below long close / above short close. If target external, must be beyond favorable extreme and known at activation; candle-extreme target separate mode; fixed-R alternative still must respect known intervening liquidity/room as configured.

Adverse extreme breach strict; objective touch inclusive only on subsequent events; opposing POI reaction requires qualified contrary BOS after known POI touch; no future structure. Max extension optional favorable distance beyond H (long) or below L (short) / width, tracked before fill. R measured actual entry-to-frozen stop, not candle width.

## 5. Stage requirements

### 5.1 Formation and timeframe profiles
D1/H1, H4/M15, H1/M5 and M15/M1 from source. Canonical M1 and ordered quotes/trades, actual exchange calendar, timezone ET labels and DST; exclude truncated H4/setup bars, no synthetic gap filling. Use DirectionalCandleComponent, JadeCap OutsideBarDetector and authentic WeaknessStrength evidence where compatible. Origin POI known before sweep, baseline require at/inside level. Capture parent lineage, Q/B and LTF momentum evidence; wait until all closures available. Freeze H/L/O/C. Never emit constituent-bar order. For TTFM optional profile check daily permission, native wick/alignment and cutoff independently.

### 5.2 Freshness and objective
At activation choose nearest qualified unconsumed external directional liquidity reference beyond favorable extreme, known as of activation; tie by stable ID. No valid objective => no entry. Alternate candle-extreme objective starts monitoring only after formation; fixed-R target from actual fill. Track external objective touch, adverse extreme breach, opposite BOS or directional candle, required POI loss, opposing POI reaction and optional extended favorable move. Invalidate before new order/confirmation when simultaneous. Time limit end of second subsequent complete parent, earlier native cutoff/roll; first eligible subsequent retest only baseline, no repeated stale entries. For D1 evidence use next tradable session, no order during market closure. For intraday cutoff expire; no reuse next session. FreshStructure.isFresh is additional where authentic evidence exists, never substitutes parent freshness. If required evidence missing block.

### 5.3 Entry policies
| Policy | Rule | Status |
|---|---|---|
| FIBONACCI_LIMIT | Exact frozen .618 level, directional tick snap | baseline |
| FVG_NEAR_EDGE / MIDPOINT / FAR_EDGE | Qualified unconsumed LTF gap inside candle, selected before order | research |
| FVG_LTF_CONFIRMATION | First eligible touch, then causal LTF protected swing/CISD, next executable open | research |
| PROTECTED_SWING_CISD | Existing native confirmation after parent available | research |
| WICK_RECTANGLE | Subsequent LTF weakness, lower confirmation series per explicit profile | research |
| SNR / ORDER_BLOCK | Source mentions, no formal verified selection rule | blocked |
| ENGULFING_POI | Existing zone mode, fresh structure, separate experiment | research |

FVG baseline selection when FVG mode enabled: formed within directional impulse or known at activation, eligible inside range, not fully consumed; rank native POI policy where genuine protected parent, otherwise directional near-adverse-anchor midpoint then newest available then stable ID. No fabricated parent swing; standalone adapter reuses pure FVG detector and range-scoped evidence. If no qualifying POI, wait; never substitute winning level ex post. Source .705 approximate FVG midpoint confluence may be tested as exact tick tolerance, not mandatory.

Fibonacci and FVG resting orders only after HTF availability and freshness, no retrospective fill on prior touch. Buy FLOOR/sell CEILING tick snap, recheck level inside range, close gate, permission and risk. Marketable limit requires executable price and ordered submission or reject; OHLC resting limit requires price-through >=1 tick (buy below, sell above), fill at limit conservatively; quote/tick model uses queue/spread/latency. One policy chosen per run, one logical order per range, no A/B hindsight. Source examples of missed .618 entry remain no trade. Optional next-opening-price filter must wait until opening print available; never fill retroactively at that open.

Rectangle adapter: reuse RangeRectangleGeometry from Mulham Range Scalping spec, real weakness/key/range lineage, no fake VWAP band. Legacy WickRectangle.create unchanged. For independent directional candle without valid HighProbabilityRange record use dedicated adapter evidence keyed by directional candle ID, never fake range ID; common pure geometry only. Proposed nested pairs H1/M5→M1, H4/M15→M1, D1/H1→M5, M15/M1 requires ordered sub-minute feed and separately validated profile (otherwise disabled). Rectangle formed after HTF confirmation; default strict outer breach invalidates, subsequent lower close strict, no parent constituent reuse. New-extreme policy disabled. Require explicit complete series, no fallback to unobserved finer data. Signals fill next executable open, never confirmation close.

### 5.4 Stops, targets and execution
Long stop=L−buffer*t, short=H+buffer*t, snap outward (long FLOOR, short CEILING). Optional LTF protected stop only if qualified and frozen before order; no widening after fill. Target structural objective frozen, optional candle extreme or fixed 2/3/4R computed from executable entry. Target snap toward entry. No chase/gap through stop or target; if actual late fill, protect and reconcile rather than erase. Validate net RR>=1.5, account budget including stress fees, margin, integer contracts, daily loss and correlated portfolio exposure GC/MGC. Risk reserve atomically before submit. No averaging down; maximum one position per instrument and three first-fill attempts per session. Partial fills protected by broker-side quantity bracket. Stop-market gap can exceed budget. Stop-first ambiguous OHLC paths (credit target only with ordered post-entry evidence); apply actual quote-based fills when available. Discretionary early exit/scale-out discussed around 15:24 but disabled pending independent causal trigger and quantity/stop policy. Break-even disabled.

Exit via stop, target, risk or required parent invalidation, scheduled cutoff; flatten intraday before close, reconcile actual flat. D1/H1 default also flat by session end; separately approved overnight research uses gap risk, daily/session permissions, roll and delivery avoidance. No forced fill invented.

### 5.5 Examples and numerical fixtures
| Source timestamp | Description | Fixture |
|---|---|---|
| 07:52–11:05 | daily/hourly bearish FVG midpoint, nearer 1.5R objective | freeze target choice, no hindsight |
| 11:13–12:31 | .618 M15/M1 missed entry | no limit fill |
| 12:32–13:43 | .705, almost 5R favorable move described | distinguish MFE vs realized reward |
| 13:44–15:38 | GBP/JPY planned ~4R, target not reached | no fabricated target; discretionary exit experimental |
| 15:43–17:16 | delayed retracement after objective or contrary reaction | reject stale candidate |

Synthetic short previous H2415,L2405; directional O2414,H2420,L2400,C2402; ordered sweep/BOS passes. Entry .618=2412.36, tick-snap2412.4; .705=2414.1. Stop2420.1, candle target2400 (separate arm). External example target2395 must be known before activation; if touched before retest expire. Long mirror O2406,H2420,L2400,C2418, .705=2405.9, stop2399.9, target2420. Both qualify close gate; no actual market records. Full-range r=.5/.618/.705/.75 gives gross RR 1/1.618/2.3898/3 before costs and buffer. Deeper depth may lower fill rate.

### 5.6 Lifecycle sequencing
Known execution events processed first; then hard cutoffs, adverse/contrary invalidation, objective/POI, new confirmations, order intents. In OHLC ambiguity do not assume favorable intrabar order; if objective and prospective limit touch same bar without finer evidence, conservative cancel/no fill unless actual confirmed fill; record ambiguity, separately stress adverse-fill cases. Never retroactively discard existing fill. Data gap blocks new orders and initiates safe cancellation/reconciliation. Idempotent IDs per candle/profile/order attempt.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> IDLE
 IDLE --> DIRECTIONAL_CANDIDATE
 DIRECTIONAL_CANDIDATE --> DIRECTION_CONFIRMED
 DIRECTION_CONFIRMED --> FRESHNESS_VALIDATED
 FRESHNESS_VALIDATED --> WAITING_FOR_RETRACEMENT
 WAITING_FOR_RETRACEMENT --> ENTRY_ARMED
 ENTRY_ARMED --> ORDER_PENDING: Risk reserved
 ORDER_PENDING --> IN_TRADE: Fill
 IN_TRADE --> EXIT_PENDING
 EXIT_PENDING --> DONE: Reconciled flat
 DIRECTIONAL_CANDIDATE --> EXPIRED
 FRESHNESS_VALIDATED --> INVALIDATED
 WAITING_FOR_RETRACEMENT --> INVALIDATED
 ENTRY_ARMED --> INVALIDATED
 ORDER_PENDING --> EXPIRED: Verified cancel without fill
 DONE --> IDLE
 EXPIRED --> IDLE
 INVALIDATED --> IDLE
```
All pre-fill states expire on deadline or invalidate on adverse/contrary evidence; data gap BLOCKED until verified replay. Execution separate SUBMIT_PENDING/WORKING/PARTIAL/CANCEL_PENDING/FILLED/EXIT_PENDING/CLOSED/RECONCILIATION_REQUIRED. Risk release only verified cancel or flat; protect late fill immediately. No session reset of unresolved position. Persist frozen candle, selected ratio, POI, objective, stop, order IDs and evidence IDs, config/data revisions, outbox and reservation.

## 7. Implementation outline (Java / Spring Boot / TA4J)

```java
public enum DirectionalProfile { DAILY_HOURLY, FOUR_HOUR_FIFTEEN,
    HOURLY_FIVE, FIFTEEN_ONE }
public enum DirectionalEntryMode { FIBONACCI_LIMIT, FVG_NEAR_EDGE,
    FVG_MIDPOINT, FVG_FAR_EDGE, FVG_LTF_CONFIRMATION,
    PROTECTED_SWING_CISD, WICK_RECTANGLE, ENGULFING_POI }
public record DirectionalEntryCandidate(String setupId, DirectionalProfile profile,
    DirectionalCandle candle, DirectionalEntryMode mode,
    Optional<String> poiId, Optional<BigDecimal> retracementRatio,
    String objectiveId, BigDecimal plannedEntry, BigDecimal stop, BigDecimal target,
    Instant availableAt, Instant expiresAt, List<String> evidenceIds) {
    public DirectionalEntryCandidate { evidenceIds = List.copyOf(evidenceIds); }
}
public interface MulhamDirectionalCandleStrategy {
    Optional<DirectionalEntryCandidate> evaluate(MarketContext context);
}
public interface DirectionalEntryPolicy {
    Optional<DirectionalEntryCandidate> evaluate(DirectionalCandle candle,
        MarketContext context);
}
```
Map candidate through shared portfolio risk and neutral execution intent adapter. Existing GoldProfile/MomentumSetup-specific TradeIntent records remain unchanged. Reuse DirectionalCandleComponent and FibonacciRetracementComponent v0.1, PricePosition.evaluate, actual FreshStructureEvidence and POI lifecycle. Optional HighProbabilityRange only if authentic post-parent WeaknessStrengthPair exists; do not map same-bar pattern to invalid pair. Use existing JadeCap OutsideBarDetector as pure geometry. Modules trading-component-directional-candle, trading-component-fibonacci-retracement and strategy-mulham-directional-candle. No duplicate execution engine.
```java
static boolean permissiblePrice(DirectionalCandle c, BigDecimal p) {
    if (p.compareTo(c.low()) < 0 || p.compareTo(c.high()) > 0) return false;
    return c.direction() == Direction.LONG
        ? p.compareTo(c.close()) < 0 : p.compareTo(c.close()) > 0;
}
static BigDecimal netRoom(BigDecimal reward, BigDecimal risk,
        BigDecimal winCost, BigDecimal lossCost) {
    var netWin = reward.subtract(winCost);
    var netLoss = risk.add(lossCost);
    if (netWin.signum() <= 0 || netLoss.signum() <= 0)
        throw new IllegalArgumentException("Invalid net bracket");
    return netWin.divide(netLoss, MathContext.DECIMAL128);
}
```
For eligibility compare netWin with netLoss*minimum threshold exactly. Validate nonnegative costs, positive gross risk/reward. BigDecimal only; convert TA4J Num without double, check pinned version. Separate calendar/timeframe adapters and typical M1/5/15/H1/H4/D1 series.

All inputs closed, validated, ordered and available at decision time; use UTC Instant and exchange calendar labels. Same instrument/contract/session/revision; no look-ahead right-hand swing confirmation, forming bars, future extrema or future FVG mitigation. Duplicate identical events ignored, conflicting duplicates or unexpected gaps block and require versioned replay. Persist deterministic IDs (instrument, session, input event IDs, configuration hash, revision), evidence and event sequence; checkpoint and outbox atomically; replay preserves prior decision availability and never retroactively submits orders. Terminal events idempotent. Calendar cutoff exclusive; expiry by scheduled valid bars, no bridging maintenance or roll. At equal timestamps process known broker fills and risk/cutoff before arming, then invalidation before confirmation. Separate immutable evidence from consumer lifecycle state.

Maven module with pure domain core and Spring Boot adapter; immutable validated @ConfigurationProperties, conditional wiring, typed ports for calendar, tick metadata, market snapshot and audit. TA4J DecimalNumFactory-backed BarSeries per contract/timeframe, explicit completed index and availability guard; custom rules for structure, not generic crossings; never convert to double. Pin release and verify adapter API before implementation. PostgreSQL evidence/state/outbox, TimescaleDB canonical bars, bounded cache keyed by data/config revision. Micrometer bounded reason/state counts, processing latency, feed freshness; IDs only in logs/audit. All snippets illustrative, not compiled. JUnit 5, property tests, deterministic replay and legacy parity; target 90% eligibility/lifecycle branch coverage.

## 8. Relationship to TTFM and existing specifications

Comparison: JadeCap shares strict outside geometry but native next-candle and risk rules remain; Mulham Range Scalping requires separate weakness/BOS range, partial FVG and two alternative entries; Gold VWAP is deviation mean reversion; Gold Engulfing uses fresh BOS plus engulfment. Directional model adds rapid momentum, four explicit pairs, Fibonacci and consumed-objective freshness. Integrate as isolated strategy profile; prioritize observation-only comparison. No automatic replacement of native TTFM bias, CISD, EQ or protected swing.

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

Resolve source ambiguities: exact Fibonacci anchor/orientation and conflicting open/close wording, intrabar sweep order, 1–2 LTF count, two-parent structure, POI ranking, discretionary SNR/order block, swing activity overnight, freshness time and contrary POI reaction, fixed vs external target. Strict reference rules and current conservative expiry are proposed; compare to source-inspired variations. Original chart frames and exact executions unverified; strategy has no demonstrated edge. No compiled repository integration yet.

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
| strict long/short and structural alternative | correct geometry |
| sweep without BOS / BOS before sweep | reject |
| rapid ordered / slow / unproven same-bar | pass / reject / block baseline |
| missing LTF / forming HTF | no signal |
| all four profiles / DST / truncated H4 | correct aggregation |
| .618/.705 mirror and tick snap | exact |
| FVG midpoint vs range midpoint | distinct |
| POI or objective consumed before entry | expire |
| opposite directional/BOS | invalidate |
| stale / adverse breach / equality | expire / invalidate / no breach |
| limit missed / prior touch | no fill |
| same-bar stop/target / objective+limit | conservative |
| late fill / partial / cancellation | protect and reconcile |
| net RR / zero quantity / margin | block |
| legacy strict rectangle / JadeCap | unchanged |
| restart / duplicate / revision | deterministic |
| TTFM disabled parity | exact legacy log |

JUnit fixture .705 short=2414.1 and long=2405.9; target2400/stop2420.1 gives MGC gross risk60 and reward141, hypothetical fees/slippage4 => net RR2.140625. Verify source-inspired missed .618 and stale target fixtures; all four profile calendars and tick data validation. Test optional nested rectangle unavailable lower feed rejects. Run 20 experiments independently; use common matched parent sample and report unfilled signals. No backtests or compilation executed.

## 11. Cost model

Illustrative 70.5% MGC short entry2414.1 stop2420.1 target2400: gross loss $60, win $141; hypothetical $4 friction, net loss $64, win $137, RR=2.140625, break-even 31.84%. With external target use its actual price and recompute. Source 4R planned and ~5R favorable examples are not realized performance.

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
