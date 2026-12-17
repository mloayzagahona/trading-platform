# Mulham Gold Engulfing Strategy — Specification

**Version:** 0.1 | **Status:** Draft / research only | **Default:** Disabled

## 1. Purpose and scope
Implement an independent GC/MGC structural-continuation strategy in Java 21, Spring Boot and TA4J, with reusable engulfing and freshness components. This is additive to TTFM 2027 v0.7, not a replacement for any existing specification. Source-derived concepts are marked **S**; proposed mechanical definitions and defaults are **P**. The prior 15-section analysis is the source for this document; no fresh transcript or chart verification was performed.

## 2. Model overview and diagrams
**S:** Fresh break of structure (BOS), directional engulfment, mark the engulfed opposing candle, immediate retracement, lower-timeframe confirmation, structural stop and target. No mandatory indicator. Primary H1/M5; alternatives M15/M1 and H4/M15. Daily/H4 refinement is demonstrated; D1/H4/M15 is a proposed nested profile.

```mermaid
flowchart TD
 A[Confirmed swing] --> B[Fresh BOS]
 C[Engulfing pattern] --> D[Associate with displacement leg]
 B --> D --> E[Engulfed candle POI]
 E --> F[First eligible retracement]
 F --> G[LTF confirmation]
 G --> H[Risk approval] --> I[Next executable open]
```

Schematic bullish and bearish paths (not historical charts):

```text
BULLISH                         BEARISH
       impulse high / target    stop -------------------
          /\\       / target       POI [======] /\\
BOS -----/--\\-----/--------    BOS -----------/--\\------
        /    \\   / MSS             \\        /    \\ MSS
POI [===]     \\_/                    \\______/      \\ target
stop ----------------------          impulse low / target
```

Mark the engulfed candle, not the engulfing candle. The zone can originate at the displacement origin or inside the same leg. The previous Mulham VWAP strategy is mean reversion; this one is structural continuation. Jdub is momentum continuation using EMA9/VWAP. Keep all three independently measurable.

## 3. YAML configuration
All numeric thresholds below are P, not presenter mandates.

```yaml
trading:
  strategies:
    mulham-gold-engulfing:
      enabled: false
      version: '0.1'
      mode: BACKTEST_ONLY
      instruments: [GC, MGC]
      timeframe-profiles:
        scalping: {enabled: false, setup: M15, confirmation: M1}
        intraday: {enabled: true, setup: H1, confirmation: M5}
        higher-timeframe: {enabled: false, setup: H4, confirmation: M15}
        nested: {enabled: false, context: D1, setup: H4, confirmation: M15}
      structure:
        minimum-break-ticks: 1
        consecutive-closes: 2
        max-setup-bars: 5
        invalidate-on-new-bos: true
        invalidate-on-opposite-mss: true
      engulfing:
        types: [SINGLE_TO_SINGLE]
        predicate: STRICT_BODY
        zone-mode: BODY_ONLY
        minimum-body-ratio: '1.0'
        maximum-group-size: 3
        locations: [ORIGIN, INTERNAL]
      retracement:
        maximum-zone-visits: 1
        invalidate-on-zone-breach: true
        confirmation-timeout-bars: 10
      confirmation:
        policy: MARKET_STRUCTURE_SHIFT
      risk:
        stop-method: LTF_PATTERN_EXTREME
        stop-buffer-ticks: 1
        target-method: FIXED_R
        target-r: '2.0'
        minimum-net-reward-risk: '1.5'
        max-trades-per-session: 3
      session:
        timezone: America/New_York
        calendar: CME_METALS
        allow-overnight: false
      execution:
        fill-model: NEXT_BAR_OPEN
        same-bar-resolution: STOP_FIRST
        slippage-ticks-per-side: 1
      optional-confluence:
        protected-swing: false
        fractal-model: false
        smt-divergence: false
        psp-divergence: false
        vwap-deviation: false
        ema-vwap-momentum: false
```

## 4. Definitions and mathematical formulas
P: bullish BOS requires completed close > confirmed swing high + epsilon; bearish close < swing low - epsilon. Epsilon is configured in ticks; baseline one tick, with two consecutive qualifying closes. The swing must have been available before the break. Freshness starts at BOS confirmation; expire after five setup bars, superseding BOS, opposite MSS or invalidation. Associate only patterns in the identified displacement leg.

For consecutive candles a,b, strict bullish engulfment: Ca < Oa, Cb > Ob, Ob <= Ca, Cb > Oa. Bearish: Ca > Oa, Cb < Ob, Ob >= Ca, Cb < Oa. Body ratio = abs(Cb-Ob)/abs(Ca-Oa); reject zero denominator. S: visibly strong engulfment, sometimes around twice the size; no fixed ratio. P: compare strict body with close-only predicate (directional close beyond opposing body, no opening constraint).

| Pattern | Definition (P) |
|---|---|
| SINGLE_TO_SINGLE | One directional candle covers one opposing body |
| SINGLE_TO_MULTIPLE | One covers aggregate envelope of consecutive opposing bodies |
| MULTIPLE_TO_SINGLE | Consecutive directional group covers one opposing body |
| MULTIPLE_TO_MULTIPLE | Directional group covers opposing group; experimental |

For groups, use min/max body envelope, require each candle direction to match its group and final directional close beyond opposing envelope; strict mode also requires first directional open at or beyond opposite envelope edge. Ratio uses directional envelope width / opposing envelope width. Maximum group size three per side; deduplicate by candle IDs and pattern type. These group definitions are proposed, not exact source rules.

Zone modes: BODY_ONLY = min/max opposing body envelope; BODY_TO_EXTREME = bullish opposing low to upper body edge, bearish lower body edge to opposing high; FULL_RANGE = opposing group low/high. Freeze boundaries when armed. All prices use BigDecimal and tick-aware rounding.

## 5. Stage requirements and trading rules
1. Confirm fresh directional BOS using existing market structure; reject stale/superseded evidence.
2. Detect matching engulfment within the same displacement leg; index pre-BOS patterns without making them actionable. Arm only when both pattern and BOS are available. Reject a zone already mitigated before arming (P).
3. Submit engulfed zone as a POI candidate; existing POI validation applies. First touch is a completed LTF bar intersecting the zone after activation. A continuous stay counts as one visit; exit then re-entry counts as another. P: invalidate on close beyond distal edge, test wick breach separately.
4. Confirm direction using selected policy: LTF engulfing, MSS, MSS retracement, rejection (S); FVG retest and CISD (P integration). MSS uses a previously confirmed LTF swing and directional close beyond it; retracement requires a subsequent touch of broken level and directional close back beyond it. Rejection baseline: touch zone and close beyond proximal edge in trade direction. FVG/CISD delegate to existing validated components. Confirmation must occur on a completed bar after touch (P); timeout ten LTF bars.
5. Long stop below selected extreme; short stop above it. Stop methods: parent zone, parent pattern, LTF pattern, LTF protected swing. Targets: fixed R, previous high/low, opposing imbalance/zone, Asia extreme, next structural liquidity. Only levels available at decision time; reject targets on wrong side. No universal fixed target in source; 2R baseline P.
6. Risk approval and next executable open; recompute risk and reject gaps violating limits. One intent per candidate, no discretionary re-entry; separate experiment for re-entry. Session exit before configured close; no overnight by default.

## 6. State machine
```mermaid
stateDiagram-v2
 [*] --> Waiting
 Waiting --> StructureConfirmed: BOS available
 StructureConfirmed --> ZoneArmed: POI accepted
 ZoneArmed --> RetestDetected: first touch
 ZoneArmed --> Expired: stale or breached
 RetestDetected --> Confirmed: LTF trigger
 RetestDetected --> Expired: timeout or invalidation
 Confirmed --> OrderPending: risk approved
 Confirmed --> Expired: risk rejected
 OrderPending --> PositionOpen: fill
 OrderPending --> Expired: cancellation acknowledged
 PositionOpen --> Completed: exit reconciled
 Completed --> Waiting
 Expired --> Waiting
```
Track state per instrument, contract, timeframe profile and candidate ID. Recheck invalidation before order submission; pending cancellation is not terminal until acknowledged. Persist events idempotently; reconcile partial fills and restart state. Invalidation after fill is managed by exit policy, not by deleting position state.

## 7. Java, Spring Boot and TA4J implementation
Illustrative Java 21 contracts; adapt existing domain types rather than duplicate them. Not compiled against repository.

```java
public enum EngulfingPatternType {
 SINGLE_TO_SINGLE, SINGLE_TO_MULTIPLE,
 MULTIPLE_TO_SINGLE, MULTIPLE_TO_MULTIPLE
}
public enum EngulfingZoneMode { BODY_ONLY, BODY_TO_EXTREME, FULL_RANGE }
public record EngulfingPattern(
 String id, String instrument, Timeframe timeframe,
 Instant availableAt, Direction direction, EngulfingPatternType type,
 List<String> engulfedCandleIds, List<String> engulfingCandleIds,
 BigDecimal zoneHigh, BigDecimal zoneLow,
 BigDecimal patternHigh, BigDecimal patternLow) {
 public EngulfingPattern {
  engulfedCandleIds = List.copyOf(engulfedCandleIds);
  engulfingCandleIds = List.copyOf(engulfingCandleIds);
 }
}
public interface EngulfingCandleComponent {
 List<EngulfingPattern> detect(MarketContext context);
}
public record FreshStructureEvidence(
 String structureId, Direction direction, Instant availableAt,
 Instant expiresAt, BigDecimal brokenLevel, int generation) {}
public interface FreshStructureComponent {
 Optional<FreshStructureEvidence> evaluate(MarketContext context);
 boolean isFresh(FreshStructureEvidence evidence, Instant decisionTime);
}
public interface EntryConfirmationPolicy {
 Optional<ConfirmationEvidence> evaluate(MarketContext context, PoiCandidate zone);
}
public interface MulhamGoldEngulfingStrategy {
 List<TradeIntent> onCompletedBar(MarketContext context);
}
```
MarketContext must be an as-of snapshot with completed TA4J BarSeries, instrument/contract, timeframe, decision time and confirmed evidence. Freshness evaluator must consult current structure generation and invalidation events as of decision time, not wall-clock time. Use decimal-backed TA4J Num implementation and exact BigDecimal adapter; never route through double. Inject calendar, POI validator, confirmation policy and risk coordinator as Spring beans. Use configuration properties with startup validation. Emit structured lifecycle events and Micrometer counters for candidate, rejection reason, touch, confirmation, fill and exit; avoid candidate IDs as metric tags.

```mermaid
flowchart LR
 A[GC/MGC data] --> B[TA4J completed series]
 B --> C[Engulfing component]
 B --> D[Fresh structure component]
 C --> E[Existing POI validator]
 D --> E --> F[Retracement monitor]
 F --> G[Confirmation policy] --> H[Risk coordinator] --> I[Execution]
```

Tests: JUnit parameterized bullish/bearish symmetry, equality boundaries, doji, group sizes, zone modes, stale BOS, preactivation touches, repeated visits, simultaneous HTF/LTF close ordering, expiry, rollover, DST, gap fills, same-bar ambiguity, restart and duplicate events. Target at least 80% core coverage (P). Integration tests replay deterministic market events and assert no future data access.

## 8. Integration with existing TTFM specifications
| Existing specification | Proposed additive integration |
|---|---|
| TTFM 2027 v0.7 | Independent optional continuation strategy |
| Fractal Model | HTF/LTF structural evidence; no automatic C2 equivalence |
| Protected Swing | Structural validation and stop references |
| Point of Interest | Engulfed-candle candidate, existing validation |
| SMT | Optional synchronized correlated-market evidence |
| PSP Divergence | Optional reversal context before continuation |
| Positional Entry | LTF confirmation refinement |
| Scalping | M15/M1 and H1/M5 profiles |
| Weekly Expansion | Optional weekly directional bias |
| JadeCap | Optional structural confluence |
| Asia Session | Session extremes and H4/M15 calibration |
| Jdub EMA–VWAP | Optional momentum feature |
| Mulham Gold VWAP | Independent mean-reversion model |

Use DISABLED, OBSERVATION_ONLY, ENTRY_FILTER or CONFLUENCE_FEATURE integration modes where applicable. Start with observation only; shared risk coordinator prevents duplicate exposure and conflicting orders. Existing interfaces were not audited; mappings are proposals. No existing files modified.

## 9. Decisions and open items
Source leaves exact BOS strength, immediate pullback duration, zone width, group boundaries, rejection definition, confirmation and exit discretion open. Defaults in sections 3–5 are explicit research choices. Resolve TA4J version and actual existing interfaces before implementation. Validate exchange session boundaries, H4 alignment, holiday schedules and actual fees. Do not choose timeframe retrospectively. Source examples are hypothetical chart opportunities, not verified executions. No mandatory VWAP or EMA filter.

## 10. Backtesting experiments and validation
| ID | Experiment | Objective |
|---|---|---|
| E01 | Engulfing without BOS | Raw pattern baseline |
| E02 | Confirmed BOS | Structural context |
| E03 | Fresh vs historical BOS | Freshness |
| E04 | First vs repeated visits | Mitigation |
| E05 | One-to-one | Simple pattern |
| E06 | One-to-many | Grouped opposing candles |
| E07 | Many-to-one | Grouped displacement |
| E08 | Body vs wick-inclusive zones | Zone definition |
| E09 | Origin vs internal POI | Location |
| E10 | M15/M1 | Scalping |
| E11 | H1/M5 | Primary intraday |
| E12 | H4/M15 | Higher timeframe |
| E13 | LTF engulfing vs MSS | Confirmation |
| E14 | CISD and FVG | TTFM entry integration |
| E15 | Parent vs LTF stop | Stop sensitivity |
| E16 | Fixed vs structural targets | Exit methodology |
| E17 | Asia/London/NY | Session dependence |
| E18 | SMT and PSP | Cross-market confluence |
| E19 | VWAP and EMA filters | Momentum context |
| E20 | Walk-forward portfolio | Robustness/diversification |

Use 3–5 years of contract-specific GC/MGC 1M OHLCV and ticks where available, exchange volume, synchronized correlated instruments, actual tradable rollover prices and calendar-aware aggregation. Test instruments separately. Compare against baseline with identical cost assumptions; include strict vs close-only, many-to-many and nested profile as secondary sensitivity tests. Proposed walk-forward: 12 months training, 3 validation, 3 out-of-sample, advance 3 months, reserve final untouched holdout. Lock parameters before OOS; report multiple-testing risk and confidence intervals. No future swing confirmation, HTF close, session extreme or POI activation; no preactivation LTF confirmation; immutable zones; count missed entries; conservative stop-first if intrabar ordering unknown. Use next-bar open plus adverse slippage, not signal close. Metrics: net expectancy, profit factor, drawdown, MAE/MFE, realized R, touch and confirmation rates, missed entries, stop-outs, holding time, regime/session results and portfolio correlation. Research gates P: positive OOS expectancy after costs, adequate sample, stable neighboring parameters, acceptable drawdown, doubled-cost stress test and paper trading. No tests executed.

## 11. Transaction cost model
GC: 100 oz, $0.10 tick, $10/tick. MGC: 10 oz, $0.10 tick, $1/tick. For quantity q, multiplier m, stop distance d, round-trip fee f per contract, slippage s ticks per side: gross risk=q*m*d; friction=q*(f+2*s*tickValue); net loss=gross risk+friction; net target profit=gross risk*R-friction. Break-even probability=net loss/(net loss+net profit), assuming positive net profit and binary outcomes. Avoid double counting slippage if already embedded in fill prices. Example MGC one contract, $4/oz stop, 3R, $2 fee, one tick per side: gross risk $40, friction $4, net loss $44, net profit $116, net R 2.636, break-even 27.5%. GC same assumptions: $400 gross risk, $22 friction, $422 loss, $1178 profit. Fees illustrative, not broker quotes. Size by floor(risk budget / estimated per-contract loss), margin and portfolio caps; skip zero quantity. Stops can gap; round prices conservatively to tick grid. Limit fills require executable price and liquidity assumption; use stop-first on ambiguous bars.

## 12. Non-goals
No live deployment, profitability guarantee, discretionary hindsight, exact chart reproduction, automatic replacement of TTFM POI or structure rules, or changes to prior specifications. No claim that spot XAU/USD volume equals futures volume. No mandatory indicator or fixed session rule attributed to presenter.

## 13. Timestamped source references and limitations
Primary: https://www.youtube.com/watch?v=aPSgyUgqw64 — prior analysis identifies title as BEST Gold Scalping Strategy (1 Candle), Mulham Trading, December 2 2026, 18:11. Metadata and timestamps below are carried forward from that analysis, not independently reverified in this turn.

| Time | Topic |
|---|---|
| 00:00 | Introduction |
| 00:28 | Instruments and timeframes |
| 01:12 | Fresh BOS |
| 02:43 | Engulfing pattern |
| 05:04 | Immediate retracement |
| 05:21 | LTF confirmation |
| 06:29 | Stops and targets |
| 07:29 | Bearish setup |
| 08:15 | Gold chart analysis |
| 09:36–11:57 | H1 bullish/M5 MSS and imbalance; Asia high target; illustrative 8–12R potential; body emphasis 09:59 |
| 11:57–13:28 | Bearish rejection, 18:00 ET context, illustrative 2–3R; wick extension 12:36 |
| 13:28–14:53 | Multi-candle engulfment; illustrative 2.6R and 5R |
| 14:53–16:02 | Hourly/2H/4H refinement |
| 16:02–17:40 | Daily/H4/M15 refinement; initial rejection stop-out possibility and later MSS opportunity |

Timestamp links use the primary URL with `&t=<seconds>s`. Contract references: https://www.cmegroup.com/markets/metals/precious/gold.contractSpecs.html and https://www.cmegroup.com/markets/metals/precious/micro-gold.contractSpecs.html . TA4J: https://ta4j.github.io/ta4j-wiki/ . Historical chart frames were not verified in the prior analysis; diagrams are schematic. No original transcript is embedded, no historical prices or returns independently verified, no Java compilation or backtesting performed. Existing specification format follows the 13-section outline already present in the conversation; exact original files were not inspected.
