# Mulham Gold VWAP & One-Wick Strategy — Specification

**Version:** 0.1 | **Status:** Proposed / research only | **Date:** 2026-12-10  
**Source:** Mulham Trading, *If You Only Have 15 Minutes a Day, Trade This 1 Strategy*  
**Compatibility:** Java 21+, Spring Boot, Maven, TA4J, TTFM 2027 v0.7

## 1. Purpose and scope

Implement an independent GC/MGC intraday mean-reversion profile using session VWAP deviations, a completed 15M liquidity sweep and rejection candle, an immutable extreme-to-close rectangle and subsequent 1M close confirmation. Reuse existing market structure, POI, liquidity and portfolio services. Provide reusable SessionVwapDeviationComponent and WickRectangleComponent contracts; preserve every existing specification and default.

Source rules: VWAP with first/second deviation bands and optional third, weakness at a significant high/low, rectangle on 15M extreme-to-close, 1M close outside, stop beyond rectangle, fixed-R or next VWAP line targets. Presenter prefers 2R, higher-quality structural levels, New York and stabilized VWAP. Exact thresholds, calendar anchoring, detection mathematics, lifecycle, risk controls and execution mechanics are proposed engineering decisions, not verified presenter settings. No established performance edge.

## 2. Model overview

| Profile | Setup | Default |
|---|---|---|
| STRUCTURAL_REVERSAL | Sweep meaningful level at first or further deviation, close back through level | Enabled in research |
| EXTREME_DEVIATION_REVERSAL | Sweep minor confirmed swing at second/third deviation when meaningful structure absent | Disabled; separate experiment |
| VWAP_CONTINUATION | Pullback toward central VWAP with trend context | Disabled; source discusses concept but does not fully specify this separate setup |

The source has no compulsory time of day but warns against newly reset VWAP and prefers NY, with London as a possible opportunity. The title's 15 minutes is not a holding-time limit.

```mermaid
flowchart TD
 A[Calendar and VWAP warmup] --> B[15M significant liquidity reference]
 B --> C{Deviation reached and sweep rejected?}
 C -->|No| X[Wait]
 C -->|Yes| D[Freeze extreme-to-close rectangle]
 D --> E[Subsequent completed 1M close outside]
 E --> F[Stop and target validation]
 F --> G[Portfolio reservation]
 G --> H[Next executable open or tested retracement limit]
 H --> I[Bracket and lifecycle management]
```

Original schematic illustrations, not historical chart screenshots. Vertical scale represents price; horizontal order represents time.

```text
BEARISH: upper deviation sweep
                 H = stop reference
 +2 sigma ------/|----------------
 prior high ---/ |----------------
                | | rectangle
 15M close -----C-+-------+--------
                          \\ 1M close below -> SHORT
 +1 sigma -----------------\\------
 VWAP -----------------------\\---- target candidate

BULLISH: lower deviation sweep
 VWAP -----------------------/---- target candidate
 -1 sigma ------------------/-----
                          / 1M close above -> LONG
 15M close -----C-+-------+-------
                | | rectangle
 prior low -----\\|---------------
 -2 sigma -------\\----------------
                 L = stop reference
```

The rectangle is extreme-to-close, not necessarily the conventional candle shadow. A close beyond the original swept level shows rejection; a close through that level in the breakout direction is potential strength, not the weakness signal.

## 3. Configuration

```yaml
trading:
  strategies:
    mulham-gold:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      instruments: [MGC, GC]
      timeframes:
        setup: M15
        confirmation: M1
      indicators:
        vwap:
          anchor: EXCHANGE_SESSION
          source: HLC3_1M
          warmup-minutes: 60
          minimum-positive-volume-bars: 30
          bands: [1, 2, 3]
      profiles:
        structural-reversal:
          enabled: true
          minimum-deviation: "1.0"
          preferred-deviation: "2.0"
          require-significant-swing: true
        extreme-deviation-reversal:
          enabled: false
          minimum-deviation: "2.0"
          preferred-deviation: "3.0"
        vwap-continuation:
          enabled: false
      liquidity:
        previous-day-extremes: true
        session-extremes: true
        structural-swings: true
        imbalance-swings: true
        ordinary-swings: false
        minimum-sweep-ticks: 1
      weakness-candle:
        require-close-back-inside: true
        band-tolerance-ticks: 2
        band-reference: PREVIOUS_COMPLETED_M1
      rectangle:
        method: EXTREME_TO_CLOSE
        immutable: true
        minimum-width-ticks: 2
        expiration-bars: 30
        invalidate-on-extreme-breach: true
      entry:
        confirmation: CLOSE_OUTSIDE_RECTANGLE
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
        max-positions-per-instrument: 1
        break-even-enabled: false
        wick-size-filter:
          enabled: false
          atr-period: 14
          maximum-atr-ratio: "0.75"
      session:
        timezone: America/New_York
        calendar: CME_METALS
        use-exchange-calendar: true
        require-vwap-warmup: true
        entry-window-policy: ALL_ELIGIBLE
        allow-overnight: false
        flatten-before-close-minutes: 5
        research-windows:
          asia: { start: "18:00", end: "06:00" }
          london: { start: "03:00", end: "09:00" }
          new-york: { start: "08:15", end: "12:00" }
      execution:
        fill-model: NEXT_BAR_OPEN
        slippage-ticks-per-side: 1
        same-bar-resolution: STOP_FIRST
        fee-source: BROKER_SCHEDULE
      experimental-filters:
        fractal-model: false
        protected-swing: false
        fair-value-gap: false
        smt-divergence: false
        psp-divergence: false
        ema-vwap-momentum: false
        high-impact-news-filter: false
```

Defaults are research settings. Trade-price VWAP is preferred when complete transaction data exists; HLC3_1M is the explicit OHLCV fallback, never silently mixed with trade-price data. Validate configuration, decimal strings, positive widths/durations, calendar, compatible anchor and risk policy. Window starts inclusive, ends exclusive; Asia crosses midnight. Use local exchange calendars including holidays, halts and early closes. London profile above is an ET research window, not an exact London-local session definition.

## 4. Definitions

- Session ID: instrument/contract, trading date, anchor policy and data-source ID. Normally Globex starts 18:00 ET, subject to actual CME calendar; no fixed UTC assumptions. Reset mean, variance and counts at session start. Never compare bands across reset.
- VWAP: W=sum(v*p)/sum(v). For bar input p=(H+L+C)/3, volume in actual contracts. For tick input p=trade price. Use canonical 1M or trade stream to sample identical VWAP values at all timeframes.
- Volume-weighted population variance: sigma²=sum(v*(p-W)²)/sum(v). Bands U(k)=W+k*sigma, L(k)=W-k*sigma, k=1,2,3. Zero total volume or sigma=0 means deviation eligibility unavailable. Verify exact TradingView settings before claiming parity. No normal-distribution probability assumptions.
- Known liquidity reference: immutable ID, price, kind, confirmation timestamp and optional consumption state. Structural swings must satisfy existing causal swing service. Prior session high/low frozen at prior session close; current session extrema captured before setup candle, not from final session.
- Structural significance: existing structure-breaking swing, swing inside previously confirmed imbalance, prior-day extreme or running session extreme. Ordinary swing eligible only in explicitly enabled baseline or extreme profile. Proposed deterministic priority: imbalance structural swing, structure-associated swing, previous-day extreme, session extreme, ordinary swing; tie by most recent availability then stable ID.
- Bearish 15M weakness: H >= prior known swing high + minimum tick sweep; C < swing high. Bullish: L <= prior known swing low − minimum tick sweep; C > swing low. Equality at close does not qualify. No candle-color requirement.
- Rectangle: bearish [C,H], bullish [L,C] from completed parent bar. Width=upper−lower. Conventional wick uses body extreme, which is not the same as this source-defined zone.
- Band touch: for short, any constituent closed 1M high >= prior available U(k) − tolerance; long, low <= prior L(k)+tolerance. This uses already-known levels, avoids hindsight from end-of-parent VWAP and records maximum qualifying k. Require same session and warmed-up band. At parent close require close on intended side of central VWAP (proposed baseline).
- WickRatio: rectangle width / ATR(14) of completed 15M bars before setup; optional maximum 0.5/0.75/1.0/1.5 research thresholds. Minimum width prevents degenerate risk; oversized wick filter captures source discretion.
- Availability time: event ingestion and completion of every required observation; parent close must be available before subsequent 1M confirmation. Use UTC Instant and calendar-local labels. A constituent 1M candle of the 15M parent cannot confirm its rectangle.
- R: initial gross stop distance in price or money, never hindsight-adjusted. MAE/MFE computed only after actual fill. Net R deducts costs.

## 5. Stage requirements

### 5.1 Session and eligibility

Use real futures volume rather than spot XAU/USD tick-volume proxy. Verify contract metadata, valid ordered 1M bars, 15M aggregation, session calendar, warmup and positive variance. Missing or malformed data fails closed. Source discourages early session trading with unstable bands; warmup default 60 minutes plus minimum 30 positive-volume bars. Compare separate Asia/London/New York research windows; allow general eligible hours in baseline. No overnight carry past exchange maintenance or weekend; explicitly flatten before scheduled close and reconcile.

### 5.2 Detect the weakness candle and band

Process completed 15M parent bar only once. Capture liquidity references available before parent start. Evaluate sweep and close-back predicates. Band condition uses observed constituent 1M bars with prior band snapshots, not a favorable band calculated after the fact. Require first deviation or further for structural profile; second or third preferred. For no-structure profile, require minor confirmed swing and second or further deviation; never first only. Third is a preference, not a proven probability advantage.

If both sides swept in one parent, reject ambiguous dual-direction setup by default (experiment with explicit precedence separately). Multiple eligible references produce one setup with ranked primary reference and all evidence IDs. Mark reference consumption consistently with existing liquidity tracker; reserve candidate before entry; do not reuse consumed level unless a new eligible reference forms. No automatic classification as TTFM C2 or Protected Swing.

### 5.3 Freeze rectangle and confirm entry

At parent close create immutable rectangle ID from instrument, session, parent close and direction. Validate width, optional ATR gate, session, reference quality, and minimum band. Store all evidence including band touch time and values. Subsequent 1M close < rectangle lower bound triggers short, > upper bound triggers long. Equal close or mere wick crossing is insufficient. No need to require another touch inside rectangle; source asks for close outside.

Expire after 30 subsequent completed 1M bars (allow final bar confirmation before timeout), session reset, cutoff, contract roll, opposite structural invalidation, or breach of opposite extreme. For short invalidate if post-formation high exceeds rectangle high; long if low below rectangle low. Invalidation wins if same bar both confirms and breaches. At most one candidate per instrument; retain earliest eligible active candidate, ignore competing arms until expiry/fill. Same signal is never re-emitted. No retroactive adjustment of zone by later candles.

### 5.4 Execution and trade management

Presenter enters at confirmation close and optionally waits for retracement. Historical baseline emits intent when closed-bar data is available and fills at next executable 1M open, with causal event ordering. A bar opening at same timestamp as previous close is eligible only if modeled order submission precedes executable event; otherwise use next event. Include slippage and fee model. Recheck quote, chase, bracket, net reward/risk, margin and remaining portfolio budget at execution. Skip gaps through stop or target; never force minimum contract quantity. Reserve exposure atomically across GC/MGC as correlated gold exposure and across strategies.

Stop: short rectangle high + tick buffer; long rectangle low − buffer; round away from entry. Fixed target 2R from actual executable entry, stop frozen; round toward entry. Test 1.5/2/2.5/3R. Alternative next VWAP line: freeze target from snapshot at signal (no moving target by default); choose next inward band or VWAP, directional and not already crossed. Short from +2 may target +1 or center; long from −2 may target −1 or center. Skip if target insufficient net room; farther line only under declared alternative policy. Do not tighten stop to manufacture reward/risk. Target policy must be fixed before experiment; no choosing winning target after trade.

Retracement alternative: submit limit at predeclared rectangle edge or fraction after confirmation; expire after 10 bars or invalidation. A touch alone is insufficient proof of limit fill; model queue/price-through conservatively. Record missed entries separately. No retrospective fills at more favorable prices after move.

Use broker-side stop and target bracket with filled-quantity protection, including partial fills. Stop-market may execute worse after gap. Exit by stop, target, scheduled cutoff or emergency risk event. No averaging down. Baseline break-even disabled; separate predeclared trigger (e.g. +1R, effective from next executable event) test, with costs and execution ordering. A trade that reaches 1.3R MFE but reverses is not automatically break-even. Each fresh setup after loss is independently eligible subject to remaining limits.

### 5.5 Source examples and negative cases

| Timestamp | Observed transcript description | Research fixture |
|---|---|---|
| 12:02–13:14 | Nasdaq Nov 2, PDH sweep at first deviation, rectangle, short; approaches VWAP target around 2R | Structural short, target outcome not inferred from touch description |
| 13:14–14:29 | Very large wick; 9:30 opening price reference; possible long target despite unfavorable geometry | Oversized rectangle rejection and independent retracement variant |
| 14:53–16:27 | Lower deviation, minor swing, long; around 2R favorable move depending on entry | Extreme profile, fixed target vs farther VWAP |
| 16:38–17:31 | Long confirmation, chosen retracement not filled; alternative entry could reach 2R | Missed limit is not a trade |
| 17:40–18:36 | Gold examples include another rejection type and large wick skipped | Do not mix unspecified second setup |
| 18:36–19:51 | Gold upper deviation, session high swept, 1M close below; about 1.3R MFE; intended 2R not reached | Loss under fixed bracket if stop reached; no assumed break-even |
| 19:59–20:55 | New valid gold short; reported 2R target reached and about 4R MFE | Independent winner, preserve fixed 2R result |

Diagrams are conceptual reconstructions, not verified market prices:
```text
Gold A: sweep -> confirmation -> 1.3R favorable -> reversal
        stop ------------------------------ X
        entry ----> \\______/----------------
        target 2R -------------------------- (not reached)

Gold B: new sweep -> confirmation -> 2R -> further extension
        stop -------------------------------
        entry ----> \\_/\\
        target 2R -------\\------------------ reached
                           \\___ ~4R MFE
```

Gross +1R for theoretical full −1R and +2R outcomes, before costs; two examples prove no statistical edge. Exact chart prices, contract month, fills and dates for gold examples not independently verified.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> IDLE
 IDLE --> BAND_ELIGIBLE: Calendar and VWAP ready
 BAND_ELIGIBLE --> RECTANGLE_ARMED: Completed 15M sweep and rejection
 RECTANGLE_ARMED --> CONFIRMED: Subsequent 1M close outside
 RECTANGLE_ARMED --> EXPIRED: Timeout or invalidation
 CONFIRMED --> ORDER_PENDING: Risk reservation approved
 CONFIRMED --> EXPIRED: Risk rejected
 ORDER_PENDING --> IN_TRADE: Fill
 ORDER_PENDING --> EXPIRED: Verified cancel with no fill
 IN_TRADE --> EXIT_PENDING: Exit requested
 EXIT_PENDING --> DONE: Reconciled flat
 DONE --> IDLE
 EXPIRED --> IDLE
```

All pre-entry states enforce session deadline and freshness. Signal emission is idempotent. Execution state separately models NONE, SUBMIT_PENDING, WORKING, PARTIAL, CANCEL_PENDING, FILLED, EXIT_PENDING, CLOSED, RECONCILIATION_REQUIRED. Unknown acknowledgement is not proof of flat. Late fill is protected and exited if setup expired. Persist immutable candidate, order IDs, reservations, ledger, indicator checkpoint and sequence. Restart replays ordered events, reconciles broker before allowing new entries. Release reservation only upon verified cancel/flat. No duplicate processing after restart.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Modules: shared session-vwap-deviation, wick-rectangle and existing liquidity/structure services; strategy orchestration in mulham-gold profile; shared calendar, market-data, risk, execution, persistence and backtesting. No broker dependencies in indicator components. Existing domain interfaces preferred over duplicates; snippets illustrative, not compiled.

```java
public enum DeviationBand {
    LOWER_3, LOWER_2, LOWER_1, VWAP, UPPER_1, UPPER_2, UPPER_3
}
public enum GoldProfile {
    STRUCTURAL_REVERSAL, EXTREME_DEVIATION_REVERSAL, VWAP_CONTINUATION
}
public record VwapDeviationSnapshot(
    String instrument, String sessionId, Instant availableAt,
    BigDecimal cumulativeVolume, BigDecimal vwap,
    BigDecimal standardDeviation, Map<DeviationBand, BigDecimal> levels) {
    public VwapDeviationSnapshot {
        levels = Map.copyOf(levels);
    }
}
public interface SessionVwapDeviationComponent {
    Optional<VwapDeviationSnapshot> asOf(
        String instrument, String sessionId, Instant decisionTime);
}
public record LiquidityReference(
    String id, BigDecimal price, String kind, Instant availableAt) {}
public record WeaknessCandle(
    String id, String instrument, String sessionId,
    Direction direction, Instant availableAt, BigDecimal open,
    BigDecimal high, BigDecimal low, BigDecimal close,
    LiquidityReference sweptLevel, DeviationBand referenceBand,
    Instant bandTouchAt) {}
public interface WeaknessCandleComponent {
    Optional<WeaknessCandle> detect(MarketContext context);
}
public record WickRectangle(
    String id, String sourceCandleId, String instrument, String sessionId,
    Direction direction, Instant availableAt, Instant expiresAt,
    BigDecimal upperBound, BigDecimal lowerBound) {}
public interface WickRectangleComponent {
    WickRectangle create(WeaknessCandle candle);
    boolean isConfirmed(WickRectangle rectangle, CompletedBar bar);
    boolean isInvalidated(WickRectangle rectangle, CompletedBar bar);
}
public interface MulhamGoldStrategy {
    Optional<TradeIntent> evaluate(MarketContext context);
}
public record TradeIntent(
    String strategyId, String signalId, String instrument,
    Direction direction, Instant availableAt,
    BigDecimal proposedStop, BigDecimal proposedTarget,
    GoldProfile profile, List<String> evidenceIds) {}
```

Rectangle creation: short upper=high, lower=close; long upper=close, lower=low. Enforce lower<upper and positive width, valid OHLC, availability, session identity. Confirmation checks direction, session, same instrument, completed bar after parent availability, expiry and invalidation precedence. Return immutable events, no order submission. Domain component collects evidence IDs and deterministic reason codes.

### 7.1 Decimal weighted online variance

Use BigDecimal with explicit MathContext.DECIMAL128, no double conversions. Weighted Welford update minimizes cancellation compared with raw second moments. For observation price p and positive volume v, existing weight w, mean m, central sum M2:

```java
// Sequential, validated, deduplicated stream. Initial state w=m=M2=0.
MathContext mc = MathContext.DECIMAL128;
if (v.signum() > 0) {
    BigDecimal newW = w.add(v);
    BigDecimal delta = p.subtract(m, mc);
    BigDecimal newMean = m.add(
        delta.multiply(v, mc).divide(newW, mc), mc);
    BigDecimal newM2 = m2.add(
        v.multiply(delta, mc)
         .multiply(p.subtract(newMean, mc), mc), mc);
    w = newW;
    m = newMean;
    m2 = newM2;
}
// If w > 0:
BigDecimal variance = m2.divide(w, mc);
BigDecimal sigma = variance.sqrt(mc);
```

Reject negative volume. Zero-volume bar leaves totals unchanged. A tiny negative variance from rounding may be clamped only inside a documented numeric tolerance; material negative variance is an error. Validate against independent two-pass weighted batch reference. First observation yields zero sigma and no eligible deviation. Reset on session boundary; replay on correction. Cache indexed historical snapshots, not just current state. Do not use a rolling VWAP implementation where session anchoring is needed.

### 7.2 TA4J and integration

Use separate DecimalNumFactory-backed BarSeries for GC/MGC and 1M/15M series, close-time aggregation and custom session-aware cached VWAP/band indicator where built-in behavior differs. Pin TA4J version and verify API. Use TA4J Num backed by decimals, BigDecimal domain values without intermediate double. Sample canonical stream at parent timestamps; use custom execution adapter for next-open, bracket, conservative fill and shared risk. Avoid unbounded indicator cache; maintain checkpoint and replay deterministically.

```mermaid
flowchart TD
 A[Historical replay / broker feed] --> B[Calendar-aware canonical stream]
 B --> C[TA4J 1M and 15M]
 B --> D[Session VWAP deviation component]
 C --> E[Existing liquidity and structure]
 D --> F[Weakness detection]
 E --> F
 F --> G[Wick rectangle component]
 C --> H[1M confirmation]
 G --> H
 H --> I[Mulham strategy and risk gate]
 I --> J[Portfolio coordinator]
 J --> K[Execution adapter]
 I --> L[PostgreSQL audit]
 K --> L
```

TimescaleDB OHLCV, PostgreSQL audit, immutable dataset/calendar/config/code/fee versions and run IDs. Micrometer counters by bounded reason/setup/profile; timers for evaluation and execution latency; gauges for feed freshness, variance readiness and unresolved positions. Avoid high-cardinality signal IDs in metric tags. Audit exact snapshots, reference availability, rectangle, rejected signals, fills, costs and exit reason.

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

## 9. Decisions and open items

- Exact TradingView anchor, price source, session aggregation, deviation formula and display settings need chart export comparison.
- Need verified gold contract, date, prices and fills for source examples. Current diagrams are schematic.
- Determine formal swing/imbalance qualification from existing contracts; do not guess proprietary discretionary definitions.
- Decide whether band touch required intrabar or at completed bar close; baseline causal prior 1M reference. Compare simultaneous vs closed-parent alternatives without look-ahead.
- Define execution venue, contract selection/roll and delivery avoidance policy. Never hold into delivery-sensitive dates; approved calendar includes broker liquidation cutoffs.
- No fixed session mandated by source; proposed ET research windows, VWAP warmup and NY preference independently tested.
- Large-wick threshold, timeout, break-even trigger, min net R and daily risk cap are experimental.
- Source continuation and other rejection candle type not fully specified; disabled until independently documented.
- Do not treat the claim of cross-market applicability as evidence. Need separate GC/MGC economics, source data and paper-trading gates.

## 10. Test and validation plan

### 10.1 Twenty experiments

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

### 10.2 Data and research methodology

Prefer 3–5 years of actual timestamped futures 1M OHLCV and trade-level data where available, distinct GC/MGC contract IDs, real exchange volume, calendar, contract rollover, correlated synchronized data for SMT/PSP (candidate SI/other gold-related series only if justified and tested). Do not use back-adjusted price for actual fills or cross-roll reference levels. Handle gaps, duplicates, late data, holidays, halts, delivery and liquidity differences. Price-level continuity policy explicit. No fabricated historical source examples.

Walk-forward: 9 months training + 3 validation + 6 out-of-sample, advance 6 months, reserve untouched holdout; purge trades/labels overlapping boundaries. Parameters locked before OOS. Compare after costs and with same allowed sessions. Report sample count, fill rate, missed limit entries, eligibility/rejection distribution, net P&L and R, expectancy, profit factor, drawdown, MAE/MFE, holding time, tail losses, clustered bootstrap confidence intervals, Sharpe/Sortino, cost sensitivity, session and regime breakdown, overlapping strategy exposure. Proposed research gate: positive net OOS expectancy, PF>1.2, predeclared drawdown budget, sufficient statistical power, robustness across folds and nearby parameters. These are not measured results.

### 10.3 Tests and causal safeguards

Unit fixtures: weighted mean/variance against batch, reset, zero/negative volume, missing bars, rounding tolerance, sigma zero, 1M/15M parity, source mismatch, strict close equality, minimum sweep ticks, bullish/bearish mirror, parent availability, band touch time, reference known before parent, dual sweep, immutable bounds, large/zero rectangle, final confirmation bar, expiry, simultaneous breach and confirmation, duplicate signals, session boundaries/DST/holiday/early close, rollover and target snapping. Integrations: next executable open, gap through stop, same-bar stop-first, realistic missed limit, partial fill protection, cancel/fill race, restart replay/reconciliation, portfolio GC/MGC exposure, unpaired divergence data, legacy parity. Include source-inspired synthetic fixtures from §5.5. Target 90% branch coverage of eligibility/risk/lifecycle; verify all safety invariants. Paper gate: zero unmanaged positions, zero unresolved mismatches, no duplicate entries, outage/restart drill, approved OOS thresholds before live.

No future completed parent, future session high/low, future volume, retrospective swing labels, optimistic close fill, retroactive break-even or hindsight target selection.

## 11. Cost model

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

No profitability claim, normality assumption or guaranteed reversal at deviation. No reproduction of source screenshots, proprietary course rules, unspecified continuation strategy or second rejection pattern. No live deployment, compilation, historical tests, broker certification or changes to existing specifications. Contracts for two reusable components are contained within this specification; independent files may be extracted later.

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

Internal formatting references: current JdubEmaVwapStrategy-Specification.md and TtfmAsiaSessionStrategy-Specification.md (13 sections). The video mentions academic works and an ebook; neither was independently reviewed or used to establish profitability. Existing specifications preserved.
