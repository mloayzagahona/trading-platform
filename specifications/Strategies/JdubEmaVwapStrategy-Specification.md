# Jdub EMA–VWAP Intraday Strategy — Specification

**Version:** 0.1 | **Status:** Proposed / research only | **Date:** 2026-12-10  
**Source:** Jdub Trades, *The EMA + VWAP Trading Strategy That Actually Works*  
**Compatibility:** Java 21+, Spring Boot, Maven, TA4J, TTFM 2027 v0.7

## 1. Purpose and scope

Implement an independent intraday momentum strategy for NQ/MNQ, with a reusable EmaVwapMomentumComponent. Preserve all existing strategy behavior when disabled. The video demonstrates equities (NVDA, SPY and an instrument called ANT); transfer to futures is a hypothesis, not established performance.

Source rules: EMA(9), intraday VWAP, higher-timeframe direction, price structure, key-level confluence, EMA retest, EMA–VWAP crossover and VWAP reclaim. All precise predicates, numerical tolerances, windows, fill policies, risk gates and contracts below are engineering formalizations or enhancements unless explicitly marked as source. No live deployment or claimed edge.

## 2. Model overview

| Setup | Long | Short |
|---|---|---|
| A: EMA retest | Pullback to EMA with VWAP support, then bullish rejection | Rally to EMA with VWAP resistance, then bearish rejection |
| B: EMA/VWAP crossover | EMA crosses above VWAP; optional retest | EMA crosses below VWAP; optional retest |
| C: VWAP reclaim/rejection | Price reclaims VWAP or holds its support | Price loses VWAP or rejects resistance from below |

Daily context, 5M setup and 1M confirmation reproduce the source hierarchy. Weekly, 4H and 15M context are optional TTFM extensions.

```mermaid
flowchart TD
 A[Daily bias and session levels] --> B[5M EMA and VWAP regime]
 B --> C[EMA retest]
 B --> D[EMA VWAP crossover]
 B --> E[VWAP reclaim or rejection]
 C --> F[1M confirmation]
 D --> F
 E --> F
 F --> G[Key level and risk validation]
 G --> H[Portfolio reservation]
 H --> I[Next executable open]
 I --> J[Protective stop and target]
```

Original schematic diagrams (not video screenshots; price plotted conceptually):

```text
LONG: EMA retest              SHORT: EMA retest
 price    /\\     /\\           VWAP ----------------
         /  \\___/  \\_ target    EMA  ~~~~~~~~~~~~~~~
 EMA   ~~~~~~^~~~~~~~~         price  \\  /\\   /\\
 VWAP ----------------                 \\/  \\_/  \\_ target
          retest long                     retest short
 Stop below pullback          Stop above pullback

LONG: reclaim                 SHORT: loss/rejection
             /\\ target        price  /\\
 VWAP ----/--v-------          VWAP ---^--\\------------
 price __/   retest                    retest \\__ target
```

Crossover: compare EMA versus VWAP at consecutive completed bars; do not confuse indicator crossover with price crossing VWAP. A price reclaim and an indicator crossover may co-occur but retain separate event identifiers.

## 3. Configuration

```yaml
trading:
  strategies:
    jdub-ema-vwap:
      enabled: false
      version: "0.1"
      mode: BACKTEST_ONLY
      instruments: [NQ, MNQ]
      timeframes:
        bias: 1D
        setup: 5M
        confirmation: 1M
      indicators:
        ema-period: 9
        ema-source: CLOSE
        ema-warmup-bars: 90
        vwap-source: HLC3
        vwap-anchor: CASH_SESSION
        vwap-bands: false
      session:
        timezone: America/New_York
        exchange-calendar: CME_EQUITY_INDEX
        cash-open: "09:30"
        opening-range-duration: PT5M
        entry-start: "09:35"
        entry-end: "11:30"
        force-flat: "15:55"
        allow-overnight: false
        previous-day-levels: CASH_SESSION
        premarket-start: GLOBEX_SESSION_OPEN
      setups:
        ema-retest: true
        ema-vwap-crossover: true
        vwap-reclaim: true
        vwap-rejection: true
        crossover-retest-required: true
        retest-timeout-setup-bars: 10
        retest-tolerance-ticks: 2
        max-entry-chase-ticks: 4
      confluence:
        require-structure: true
        require-daily-alignment: true
        require-key-level: true
        key-level-tolerance-ticks: 4
        require-opening-range-break: false
      risk:
        stop-buffer-ticks: 1
        min-net-reward-risk: "1.5"
        max-trades-per-session: 3
        max-positions-per-instrument: 1
        target-policy: NEAREST_UNCONSUMED_LEVEL
      execution:
        fill-model: NEXT_BAR_OPEN
        slippage-ticks-per-side: 2
        same-bar-resolution: STOP_FIRST
        fee-source: BROKER_SCHEDULE
      experimental:
        integration-mode: OBSERVATION_ONLY
        weekly: false
        htf-4h: false
        mtf-15m: false
        ema-slope: false
        vwap-slope: false
        relative-volume: false
        atr-chop: false
        protected-swing: false
        smt: false
        psp: false
```

All defaults except EMA period and source concepts are proposed. Validate configuration at startup; reject invalid durations, negative tolerances, unsupported session anchors and contradictory risk limits. Entry window is start-inclusive/end-exclusive. Clamp cutoff to exchange early-close schedule; no order when required calendar is missing.

## 4. Definitions

- EMA: E(t)=0.2*C(t)+0.8*E(t-1) for period 9; initialize with first close and enforce warmup. Earlier bars retain exponentially decaying influence.
- Session VWAP: W(t)=sum(HLC3(i)*V(i))/sum(V(i)) since anchor; HLC3=(H+L+C)/3. Use trade-level prices and volumes if available; do not mix aggregation methods within one run. Zero cumulative volume is UNAVAILABLE. EMA does not reset at session boundary; VWAP does.
- Regime: close above both E and W = STRONG_BULLISH; above W but below E = WEAK_BULLISH; below both = STRONG_BEARISH; below W but above E = WEAK_BEARISH. Equality to either = NEUTRAL; unavailable input = UNAVAILABLE.
- Structure: two successive confirmed highs and lows increasing = bullish; decreasing = bearish. Use existing causal swing service, not hindsight pivots; other patterns neutral.
- PDH/PDL/PDC: previous completed configured cash session high/low/close. ORH/ORL: high/low of first five minutes, available only at 09:35 ET or corresponding calendar boundary. PMH/PML: configured overnight interval extrema frozen at cash open. HOD/LOD: running session extrema known as of decision. ATH: highest available historical price for the instrument before decision, adjusted policy explicit.
- Touch: bar interval intersects [reference−tolerance, reference+tolerance]. Dynamic reference for touch is previous completed indicator value; confirmation uses current closed bar value. Static references must have been available before touch.
- Break: completed close strictly beyond reference; reject/retest is a touch followed by directional close. Reclaim requires an earlier close on the opposite side. Separate support/resistance rejection without prior crossing.
- Signal time: when all necessary closed-bar evidence is available, not candle start. A 5M setup can be consumed by a 1M confirmation only after its availability time. Same-ending 1M bar cannot establish a subsequent retest.
- Session identity includes instrument, calendar trading date and VWAP anchor policy. Cash VWAP does not include overnight volume; Globex and Asia-specific anchors are separate experiments.

## 5. Stage requirements

### 5.1 Eligibility and level construction

Validate data sequence, contract identity, calendar, volume, warmup and completed daily bias. Long daily close must exceed daily EMA, short below; if configured structure agrees on the setup timeframe. Build OR causally from 09:30–09:35 ET. No future daily close, full-day extreme, or unfinished 5M bar. Missing required data fails closed. Session start and maintenance depend on calendar; 18:00 ET normally begins Globex, not the cash session. DST via IANA timezone. No weekend carry; flatten before session cutoff and monitor until broker confirms flat.

### 5.2 Setup generation

For each completed 5M bar t:
- A long: prior close > prior EMA, current bar touches prior EMA zone, close > current EMA and VWAP; short mirror. Record retest extremes and qualifying key-level IDs.
- B long: E(t−1) <= W(t−1), E(t)>W(t), same VWAP session, close above both. Short mirror. With retest enabled, arm candidate and await subsequent touch of EMA or VWAP with strong directional close within timeout. Baseline immediate variant requires no subsequent touch; still requires future execution.
- C long reclaim: prior close <= prior VWAP, current close > VWAP, then subsequent touch of prior VWAP zone and close above current VWAP and EMA. Short loss mirror. Rejection-only long: prior close > VWAP, touch from above, close above both; short mirror. Retain distinct subtype.
- Key-level confluence: at least one known static level within configured ticks of the relevant touch reference or actual retest extreme. For long require close above that level, short below. Optional opening-range break requires a completed close beyond ORH/ORL after OR finalized.
- Maintain setup IDs from immutable instrument/session/timeframe/event time/direction/subtype; do not generate repeated orders for the same ID.

### 5.3 Confirmation, entry and invalidation

After 5M candidate becomes available, require a subsequent completed 1M confirmation within the configured timeout: bullish close > open and above 1M EMA/VWAP and selected static level; bearish mirror. Confirmation bar intersects candidate retest zone or follows a recorded 1M touch; no assumed intrabar path. Define zone at setup time. Expire if opposite strong regime, structural invalidation, session close, stale level, contract roll or deadline. Deduplicate overlapping setup types; retain evidence from all, choose primary in order rejection/reclaim, retest, crossover (proposed deterministic precedence). No pyramiding or simultaneous opposing order; portfolio coordinator arbitrates cross-strategy conflicts.

Market intent becomes eligible at next 1M open strictly after the confirming bar interval, with feed/event sequencing ensuring no future access. At execution recheck risk, margin, target validity and chase limit; skip if gap crosses stop or target or net reward gate fails. Position size is integer contracts from approved remaining risk budget including transaction costs; zero quantity means reject.

### 5.4 Stops, targets and management

Long stop below minimum of setup retest and confirmation lows minus buffer; short above maximum highs plus buffer. If optional Protected Swing supplies a stop, preserve its existing eligibility semantics and evaluate as separate experiment. No tightening to manufacture reward/risk. Targets: nearest eligible unconsumed directional level known at decision, excluding crossed/behind levels; prior close, PDH/PDL, HOD/LOD and ATH as applicable. Freeze target at signal; if no qualifying target skip (fixed-R alternative experiment). Stop and target snapped conservatively to tick grid. Place protective bracket upon fills; partial fills protected by filled quantity. Stop-market fills can exceed planned loss. Exit at stop, target, cutoff, portfolio emergency or broker risk event. No averaging down. No default trailing or break-even move.

### 5.5 Source examples (schematic regression fixtures)

| Video interval | Context and sequence | Stop and target |
|---|---|---|
| 08:46–10:39 NVDA | Daily below EMA; overnight above PDH; close back below PDH; retest rejects, below ORL, VWAP and EMA | Above rejection candle high; PDC/PDL |
| 10:40–12:45 SPY | Inside prior range; breaks ORL and PDL; 5M retest; 1M briefly above broken levels, rejects VWAP and closes back below | Rejection high inferred from previous thesis; LOD and continuation |
| 12:46–15:19 ANT | Bullish structure recovery; breaks PMH; PMH/VWAP support; closes back above ORH | Below pullback low; PDH/ATH |

The presenter reports favorable outcomes; no fill data or independently verified chart prices. ANT identity and stated ATH 115 unverified. Build synthetic fixtures reproducing sequences, not fabricated historical candles. Source's 84% rule at 12:10 has no defined denominator or independently demonstrated sample.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> IDLE
 IDLE --> BIAS_READY: Eligible session and data
 BIAS_READY --> ARMED: Setup event
 ARMED --> RETEST_PENDING: Crossover or reclaim
 ARMED --> CONFIRMED: Direct retest and 1M confirmation
 RETEST_PENDING --> CONFIRMED: Retest and 1M confirmation
 RETEST_PENDING --> EXPIRED: Invalidation or timeout
 ARMED --> EXPIRED: Invalidation or timeout
 CONFIRMED --> ORDER_PENDING: Risk reservation
 CONFIRMED --> EXPIRED: Gate failed
 ORDER_PENDING --> IN_TRADE: Fill
 ORDER_PENDING --> EXPIRED: Confirmed cancellation
 IN_TRADE --> EXIT_PENDING: Exit requested
 EXIT_PENDING --> DONE: Reconciled flat
 DONE --> IDLE
 EXPIRED --> IDLE
```

All pre-entry states enforce deadline and data freshness; confirmed signal emitted exactly once. Execution state separately tracks submit, working, partially filled, cancel pending, filled, exit pending, closed, reconciliation required. Unknown acknowledgement is not proof of cancellation. Late fills must be protected and exited if invalid. Restart restores session indicator checkpoint, event ledger and reservation, reconciles broker positions before new orders. Risk reservation released only after verified flat/cancel. Reject duplicate/out-of-order data or replay from last consistent checkpoint.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Add modules momentum-component and jdub-strategy to existing modular engine; reuse market-data, calendar, execution, persistence, portfolio-risk and backtesting. No broker dependency in component. Java contracts illustrative, not compiled; adapt existing domain types rather than introduce duplicates.

```java
public enum MomentumRegime {
    STRONG_BULLISH, WEAK_BULLISH, NEUTRAL,
    WEAK_BEARISH, STRONG_BEARISH, UNAVAILABLE
}
public enum MomentumSetup {
    EMA_RETEST, EMA_VWAP_CROSSOVER, VWAP_RECLAIM,
    VWAP_LOSS, VWAP_REJECTION, VWAP_SUPPORT
}
public enum MomentumIntegrationMode {
    DISABLED, OBSERVATION_ONLY, ENTRY_FILTER, CONFLUENCE_FEATURE
}
public record MomentumSnapshot(
    String instrument, String sessionId, Timeframe timeframe,
    Instant availableAt, BigDecimal close, BigDecimal ema,
    BigDecimal vwap, BigDecimal emaSlope, MomentumRegime regime) {}
public record MomentumEvent(
    String id, String instrument, String sessionId,
    Instant availableAt, Instant expiresAt, MomentumSetup setup,
    Direction direction, BigDecimal reference,
    BigDecimal retestHigh, BigDecimal retestLow,
    List<String> evidenceIds) {}
public interface EmaVwapMomentumComponent {
    Optional<MomentumSnapshot> asOf(MarketContext context);
    List<MomentumEvent> detectEvents(MarketContext context);
}
public interface JdubEmaVwapStrategy {
    Optional<TradeIntent> evaluate(MarketContext context);
}
public record TradeIntent(
    String strategyId, String signalId, String instrument,
    Direction direction, Instant availableAt, BigDecimal proposedStop,
    BigDecimal proposedTarget, MomentumSetup setup,
    List<String> evidenceIds) {}
```

Use TA4J BarSeries per instrument/timeframe with DecimalNumFactory and explicit MathContext; EMAIndicator backed by a close-price indicator. Pin the project TA4J version and verify class names/API in implementation. SessionVwapIndicator must be causal and indexed; unlike a rolling VWAP it resets at each configured session. Implement custom cached indicator if stock VWAP cannot honor anchors. Keep historical indices and immutable as-of data; avoid converting through double. Sequential accumulator:

```java
// Within a single ordered, deduplicated session stream:
BigDecimal typical = high.add(low).add(close)
    .divide(BigDecimal.valueOf(3), MathContext.DECIMAL128);
sumPV = sumPV.add(typical.multiply(volume));
sumV = sumV.add(volume);
Optional<BigDecimal> vwap = sumV.signum() == 0
    ? Optional.empty()
    : Optional.of(sumPV.divide(sumV, MathContext.DECIMAL128));
```

Reset sums on session ID change; reject negative volume and malformed OHLC. Zero-volume bars do not alter sums. Persist last event sequence and sums; deterministic rebuild on correction. For consistent multi-timeframe VWAP use canonical 1M accumulation sampled at 5M boundaries (test HLC3-per-timeframe separately). Rules produce intents, not fills. A TA4J adapter can expose entry/exit Rule predicates but custom execution simulator controls next-open fills, costs, partial fills and shared risks.

```mermaid
flowchart TD
 A[Market data replay or live feed] --> B[Calendar aware aggregation]
 B --> C[TA4J decimal series]
 C --> D[EMA]
 C --> E[Session VWAP]
 D --> F[Momentum component]
 E --> F
 F --> G[Strategy detector and state]
 H[Existing structure and level services] --> G
 G --> I[Risk coordinator]
 I --> J[Execution adapter]
 G --> K[PostgreSQL audit]
 J --> K
```

Observability: Micrometer counters for candidate/confirmed/rejected/expired/fills by bounded strategy/setup/reason; timers for signal latency; gauges for data age and unresolved positions. Avoid signal ID tags, retain lineage in PostgreSQL. TimescaleDB historical OHLCV; immutable experiment config hash, contract metadata version, calendar version, dataset version, fee schedule, code commit and random seeds.

## 8. Relationship to TTFM and existing specifications

| Existing specification | Additive integration |
|---|---|
| TTFM 2027 v0.7 | Read-only momentum snapshot; existing daily permission remains authoritative |
| Fractal Model | Reuse confirmed structure; never replace C2/C3/C4 semantics with EMA |
| Protected Swing | Independent stop/reference validation; no automatic equivalence to EMA touch |
| Point of Interest | Measure distance to already-qualified POI; VWAP proximity does not establish POI |
| SMT Divergence | Optional aligned cross-market evidence, availability timestamp enforced |
| PSP Divergence | Independent optional evidence using existing PSP contract |
| Positional Entry | Optional timing/context filter subject to original entry rules |
| Scalping | Highest-priority observation and ablation candidate |
| Weekly Expansion | Optional weekly context, no override of expansion permission |
| JadeCap | Independent momentum evidence, no change to original trigger |
| Asia Session | Separate Globex vs Asia-anchor calibration; preserve 4H/15M and overnight profile |

Modes: DISABLED leaves behavior untouched; OBSERVATION_ONLY logs snapshots without rejecting any legacy signal; ENTRY_FILTER requires explicit per-strategy opt-in and evaluation; CONFLUENCE_FEATURE exposes numeric features for analytics, not automatic decision. Baseline legacy runs must match trade-for-trade with disabled and observation-only modes. Use atomic portfolio arbitration, no duplicate exposure. Integrations are proposed, not audited against every existing file.

## 9. Decisions and open items

- Source uses EMA9 and VWAP line with bands hidden; exact VWAP anchor, seed, feed and volume source not proven. Confirm against chart export before parity claims.
- Crossover retest and rejection criteria are proposed, not explicit video formulas.
- Cash versus Globex previous-day levels and overnight PM range must be tested independently.
- 84% rule requires original event definition and independent sample.
- Verify ANT instrument/exchange and dates before importing historical example.
- Define actual account risk budget and broker margin outside this spec; no live default quantity.
- Paper trading, exchange-calendar integration, rollover policy and broker-side bracket behavior required before release.
- Asia-specific VWAP uses its own anchor and must not silently reuse cash-session defaults.

## 10. Test and validation plan

### 10.1 Twenty experiments

| ID | Experiment | Primary comparison |
|---|---|---|
| E01 | EMA retest alone | Unfiltered baseline |
| E02 | VWAP reclaim alone | Directional recovery |
| E03 | EMA–VWAP crossover alone | Immediate cross baseline |
| E04 | EMA retest + VWAP alignment | E01 |
| E05 | Combined setups | E01–E04 |
| E06 | PDH/PDL/PDC confluence | E05 |
| E07 | Five-minute opening range | E05 |
| E08 | Premarket confluence | E05 |
| E09 | Daily EMA alignment | E05 |
| E10 | 1M versus 5M confirmation | Same setup universe |
| E11 | EMA 5/9/13/21 | Period robustness |
| E12 | Cash vs Globex VWAP | Anchor sensitivity |
| E13 | EMA/VWAP slope | E05 |
| E14 | Relative volume | E05 |
| E15 | ATR consolidation filter | E05 |
| E16 | Protected Swing | E05 and legacy baseline |
| E17 | SMT divergence | E05 and legacy baseline |
| E18 | PSP divergence | E05 and legacy baseline |
| E19 | 84% opening-range hypothesis | Breakout, retest and target-before-stop rates separately |
| E20 | Walk-forward portfolio integration | Legacy strategies vs observation/filter and standalone |

Pre-register trial budget and metrics. E19: H1 opening range break followed by new session extreme (extreme fixed at break); H2 after confirmed retest; H3 aligned retest reaches predetermined target before stop and cutoff. Report eligible sample, censoring, confidence interval and costs separately; none automatically equals 84% win rate.

### 10.2 Dataset and testing

3–5 years timestamped 1M NQ/MNQ OHLCV with individual contract IDs, session calendar, synchronized ES for SMT, actual fees and tick data where available. No adjusted series for tradable fills or rollover-crossing levels. Use chronological 9-month training/3-month validation/6-month test, advance 6 months to avoid duplicate OOS trades; reserve untouched final holdout and purge overlapping positions at fold boundaries. No parameter tuning on OOS. Baselines use same risk/fill model and sample; report regime stratification and ablation. Stress 0/1/2/4/8 ticks per side, doubled costs, gap fills, missing bars and liquidity. Report net expectancy, profit factor, drawdown, Sharpe/Sortino, MAE/MFE, realized R, turnover, sample size, clustered bootstrap confidence intervals, parameter stability, portfolio correlation and exposure. Proposed gate: positive OOS net expectancy, PF >1.2, predeclared drawdown limit and sufficient statistical power; require stability across folds and costs. Not validated.

Unit tests: EMA seed/warmup, VWAP reset and zero-volume, equality boundaries, crossover at reset, regime mirror, causal swing availability, touch/retest tolerance, OR exact boundary, late HTF bar, expired setup, DST/holiday/early close, rollover, target consumption, gap/chase, no reward room, integer sizing, duplicate prevention. Integration: deterministic replay, next-open fills, ambiguous intrabar stop-first, gap-through, partial fills and bracket protection, cancel/fill race, restart reconciliation, risk reservation, missing ES data, disabled-mode parity. Target >=90% branch coverage of lifecycle/risk, all safety invariants tested. Paper gate: no unresolved orders or unprotected positions, outage/restart drill, approved economic thresholds before live activation.

## 11. Cost model

| Contract | Tick size | Tick value | USD/point |
|---|---:|---:|---:|
| NQ | 0.25 | 5.00 | 20 |
| MNQ | 0.25 | 0.50 | 2 |

Use runtime contract metadata. Gross stop risk = abs(entry−stop)/tickSize × tickValue × quantity. Round-trip friction = commission + exchange/regulatory fees + spread + slippage, avoiding double-count if already in fills. Net reward/risk=(gross target−winning costs)/(gross stop+losing costs). Break-even win probability = net loss/(net win+net loss), assuming two outcomes and positive net win. E_net=p*avgNetWin−(1−p)*avgNetLoss. Gap losses may exceed estimates. Use BigDecimal throughout, integer contracts, explicit tick rounding and portfolio risk budget.

Illustrative MNQ one contract, 10-point stop, 20-point target, $1.50 round-trip fee, two ticks slippage each side: gross loss $20, gross win $40, friction $3.50, net loss $23.50, net win $36.50, net R/R 1.5532, break-even 39.17%. NQ same distances and assumed fee: friction $21.50, net loss $221.50, net win $378.50, net R/R 1.7088, break-even 36.92%. Fees hypothetical; actual schedule per contract and broker. Stress costs by session, order type and stop-distance band. Stop-market gap-through uses worse executable price; no guaranteed limit fill merely from touch. If stop and target in same OHLCV bar, stop-first unless ordered finer data proves otherwise.

## 12. Non-goals

No claim of validated profitability, no reproduction of proprietary chart screenshots, no exact replication of discretionary judgment, no reinterpretation of 84% as win rate, no automatic trading activation, no modification of existing specifications, no compilation or historical backtest performed. The generic momentum component is defined here as a reusable contract; a separate component specification may be extracted later.

## 13. Source references

Primary source: https://www.youtube.com/watch?v=WAU3pEeaocM — Jdub Trades, published December 9, 2026, duration 15:39. Browser verified title, channel, publication date, chapter timestamps and full available captions. Captions contain transcription artifacts; repeated "90 EMA" interpreted as EMA(9) based on explicit setup at 07:59. Original chart frames did not render; examples and diagrams are schematic.

| Topic | Video timestamp |
|---|---|
| Objectives | 00:00–01:22 |
| Bullish and bearish regimes | 01:22–04:39 |
| Indicator context and common mistakes | 04:40–06:11 |
| Three setups | 06:12–06:45 |
| TradingView chart configuration | 06:46–08:41 |
| NVDA short | 08:42–10:39 |
| SPY short and 84% claim | 10:40–12:45 |
| ANT long and confluence | 12:46–15:39 |

Technical references:
- https://ta4j.github.io/ta4j-wiki/Num.html
- https://ta4j.github.io/ta4j-wiki/Bar-series-and-bars.html
- https://www.cmegroup.com/markets/equities/nasdaq/e-mini-nasdaq-100.contractSpecs.html
- https://www.cmegroup.com/markets/equities/nasdaq/micro-e-mini-nasdaq-100.settlements.html

Internal formatting reference: TtfmAsiaSessionStrategy-Specification.md v0.1 (13-section structure). All existing specifications preserved; integration contracts are proposals requiring implementation verification.
