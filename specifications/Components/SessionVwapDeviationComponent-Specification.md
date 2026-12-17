# Session VWAP Deviation Component — Specification

**Version:** 0.1 | **Status:** Proposed / BACKTEST_ONLY | **Date:** 2026-12-10 (ET)  
**Compatibility:** Java 21, Spring Boot, Maven, TA4J, TTFM 2027 v0.7  
**Normative parent:** MulhamGoldStrategy-Specification.md v0.1, §§3–7.  
**Traceability:** SOURCE = video description as recorded in parent; INHERITED = parent engineering contract; PROPOSED = additive research design. No live authorization.

## 1. Purpose and scope

A reusable, causal, calendar-aware indicator service for session-anchored volume-weighted mean, weighted population dispersion and deviation bands. SOURCE: first/second bands, optional third; use stabilized VWAP, meaningful price structure and extreme deviations for reversal context. INHERITED: exact weighted formula, canonical 1M stream, prior completed observation reference, warmup and immutable snapshots. PROPOSED: operational events, quality states and versioned query storage. No order generation or bias authorization. The indicator is descriptive, not a statistical forecast.

## 2. Model overview

```mermaid
flowchart TD
 A[Exchange calendar and contract metadata] --> B[Canonical trades OR completed 1M bars]
 B --> C[Validate and deduplicate]
 C --> D[Weighted online mean and M2]
 D --> E[Immutable timestamped snapshot]
 E --> F[Warmup and prior snapshot band touch]
 F --> G[Strategy-owned eligibility]
```

Schematic bullish and bearish contexts (not chart screenshots):
```text
BEARISH:             high sweep
 U2 --------------------^----------------
 U1 -------------------/ \--- close back
 W  ------------------/------\---------- inward objective?
 L1 ------------------------------------
BULLISH:
 W  -------------------------/---------- inward objective?
 L1 -------------------\----/-----------
 L2 --------------------v--- close back
                       low sweep
```
Bands move throughout session; horizontal lines above illustrate a frozen prior snapshot only. A band touch alone never signals a reversal.

## 3. Configuration

```yaml
trading:
  components:
    session-vwap-deviation:
      version: "0.1"
      enabled: false
      mode: BACKTEST_ONLY
      anchor: EXCHANGE_SESSION
      calendar: CME_METALS
      timezone: America/New_York
      source: HLC3_1M
      warmup-minutes: 60
      minimum-positive-volume-bars: 30
      bands: [1, 2, 3]
      math-context: DECIMAL128
      band-reference: PREVIOUS_COMPLETED_M1
      band-tolerance-ticks: 2
      missing-data-policy: BLOCK_AND_REPLAY
      zero-variance-policy: NO_DEVIATION_ELIGIBILITY
      variance-negative-tolerance: "0.000000000000000000000001"
      checkpoint-every-bars: 60
      consumer-modes:
        mulham-gold: ENTRY_FILTER
        jdub-ema-vwap: OBSERVATION_ONLY
        ttfm-2027: DISABLED
```

The negative variance tolerance is a proposed absolute price-squared threshold, validated by batch parity; reject larger negatives. Require valid calendar, unique positive integer band multipliers, nonnegative tolerance, positive checkpoint interval, decimal-string numeric settings. Separate anchor keys for exchange session and Jdub cash anchor; never reuse a state across anchors. Configuration changes take effect at reset or explicit versioned replay. Parent strategy settings retain precedence over component defaults.

## 4. Definitions

For positive observation weights v_i and prices p_i, S=sum(v_i), W=sum(v_i*p_i)/S, M2=sum(v_i*(p_i-W)^2), variance=M2/S, sigma=sqrt(variance). U_k=W+k*sigma, L_k=W-k*sigma. z=(price-W)/sigma only for sigma>0 and valid warmup. These are weighted population moments, not sample standard deviation, rolling window, or standard error. No normality assumption.

HLC3_1M price=(H+L+C)/3 with actual contracts volume. TRADE_PRICE observes individual complete trades and their size; count distinct completed positive-volume 1M intervals for warmup in either mode. No mixing. Session ID identifies instrument/actual contract, trading date, calendar anchor policy and data-source ID; config/data revisions namespace storage separately. All money/price/volume arithmetic uses BigDecimal DECIMAL128, exact cumulative volume, no floating point. Round only at order boundary, never on bands.

Worked synthetic example: p=2000, 2002, 2004 and v=1,2,1; S=4, W=2002, M2=8, variance=2, sigma=1.4142135623730950488. U1≈2003.4142, L1≈2000.5858, U2≈2004.8284, L2≈1999.1716, U3≈2006.2426, L3≈1997.7574. Display approximations only. This three-observation fixture is not warmup-ready.

Touch for short: H_i >= U_k(snapshot before i) − toleranceTicks*tickSize; long: L_i <= L_k(snapshot before i)+toleranceTicks*tickSize. Select largest qualifying k, record exact reference snapshot and touch bar. If both sides touch, expose both; parent rejects ambiguous dual sweep independently. No use of newly updated band from touch bar in default. Availability = max(completion, ingestion, required dependencies); distinguish exchange event time and availability.

## 5. Stage requirements

1. Resolve actual contract/calendar session using UTC Instant and ET labels, holidays, early closes and maintenance. Normal 18:00 ET anchor is not fixed UTC. No observations bridging reset, roll or scheduled closure. Reject unscheduled gaps; scheduled closures are not missing data.
2. Validate time ordering, positive prices, OHLC consistency, nonnegative volume and source identity. Zero-volume bars do not change moments but advance validated stream time. Duplicate identical event is idempotent; conflicting duplicate blocks until correction/replay. Never interpolate volume or use spot tick volume as futures volume.
3. Ingest only available closed observations; trade mode retains ordered trades and publishes canonical completed 1M checkpoints for band-touch comparisons. Accumulate exact weight and DECIMAL128 W/M2. First positive observation initializes W=p, M2=0.
4. Publish immutable snapshots for each valid completed canonical interval with known volume. Empty until S>0; warmup and sigma eligibility are separate from availability of numeric VWAP (Jdub may consume central line without bands under its own policy). Both elapsed 60 minutes and 30 positive-volume bars required for Mulham; stale, missing or blocked state fails closed.
5. Query historical snapshots as-of decision time, not latest mutable value. Select latest canonical interval whose availability is <= decision time and belongs to requested session and revision. For bar i touch, select prior completed interval ending <= i.start and already available by i.start (with sequence ordering at shared timestamp). If absent, touch unavailable. Sample same canonical stream for 15M and higher timeframe values, never recompute from aggregated bars.
6. Record band touch, quality status, snapshot identity, event and config versions; caller supplies known liquidity reference and parent rejection. At parent close optionally require correct side of VWAP per parent baseline: short close above W, long below W. Never retroactively alter touch evidence.
7. On a correction freeze new signals, preserve previously emitted decision lineage, rebuild affected session from verified checkpoint preceding changed event; do not rewrite historical decisions as if correction had been known earlier. Replay with versioned dataset and availability.
8. For strategy exit targets freeze next inward line from signal snapshot, not future moving VWAP; target crossing or inadequate net room rejects entry. Parent strategy owns target, stop, risk and execution.

Example: prior U2=2010.0, tick=0.1, tolerance=2 ticks; completed high=2009.8 qualifies inclusively. High=2009.7 fails. With later U2=2011.0 the earlier result remains unchanged. Reset invalidates any old snapshot for new session.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> EMPTY
 EMPTY --> WARMING: Valid positive volume
 WARMING --> READY: Both warmup gates and sigma positive
 READY --> WARMING: Sigma unavailable
 WARMING --> BLOCKED: Gap or invalid data
 READY --> BLOCKED: Gap or correction
 EMPTY --> BLOCKED: Invalid stream
 BLOCKED --> WARMING: Verified replay
 BLOCKED --> READY: Replay passes readiness
 WARMING --> CLOSED: Session ends
 READY --> CLOSED: Session ends
 BLOCKED --> CLOSED: Session ends
 EMPTY --> CLOSED: Session ends
 CLOSED --> EMPTY: New session identity
```

READY is required only for deviation eligibility. Session close stops new eligibility but historical snapshots retained. Checkpoint includes session key, totals, M2, counts, last sequence, data/config version and availability. Serialize per key; concurrent readers see immutable committed state. Restart restores then replays; checkpoint hash and event IDs guarantee deterministic output. Corrections do not authorize new historical orders. Health status distinguishes EMPTY, WARMING, READY, BLOCKED, CLOSED and stale feed.

## 7. Implementation outline (Java / Spring Boot / TA4J)

Canonical parent API remains unchanged:
```java
public enum DeviationBand {
    LOWER_3, LOWER_2, LOWER_1, VWAP, UPPER_1, UPPER_2, UPPER_3
}
public record VwapDeviationSnapshot(
    String instrument, String sessionId, Instant availableAt,
    BigDecimal cumulativeVolume, BigDecimal vwap,
    BigDecimal standardDeviation, Map<DeviationBand, BigDecimal> levels) {
    public VwapDeviationSnapshot { levels = Map.copyOf(levels); }
}
public interface SessionVwapDeviationComponent {
    Optional<VwapDeviationSnapshot> asOf(
        String instrument, String sessionId, Instant decisionTime);
}
```

PROPOSED additive ports (reuse existing domain types):
```java
public record VwapObservation(String eventId, String instrument,
    String sessionId, Instant intervalEnd, Instant availableAt,
    BigDecimal price, BigDecimal volume, long sequence) {}
public enum VwapQuality { EMPTY, WARMING, READY, BLOCKED, CLOSED }
public record VwapStatus(VwapQuality quality, int positiveMinuteCount,
    Instant lastIntervalEnd, String reason, String revision) {}
public interface VwapIngestionPort {
    void accept(VwapObservation observation);
    void closeSession(String instrument, String sessionId, Instant at);
}
public interface VwapQualityPort {
    VwapStatus statusAsOf(String instrument, String sessionId, Instant at);
}
```

Moment update (illustrative Java 21, imports omitted):
```java
record Moments(BigDecimal w, BigDecimal mean, BigDecimal m2) {
    static final MathContext MC = MathContext.DECIMAL128;
    Moments add(BigDecimal p, BigDecimal v) {
        if (v.signum() < 0 || p.signum() <= 0)
            throw new IllegalArgumentException("Invalid observation");
        if (v.signum() == 0) return this;
        if (w.signum() == 0) return new Moments(v, p, BigDecimal.ZERO);
        var nw = w.add(v);
        var delta = p.subtract(mean, MC);
        var nm = mean.add(delta.multiply(v, MC).divide(nw, MC), MC);
        var n2 = m2.add(v.multiply(delta, MC)
            .multiply(p.subtract(nm, MC), MC), MC);
        return new Moments(nw, nm, n2);
    }
    BigDecimal sigma(BigDecimal tolerance) {
        if (w.signum() == 0) throw new IllegalStateException("EMPTY");
        var variance = m2.divide(w, MC);
        if (variance.compareTo(tolerance.negate()) < 0)
            throw new IllegalStateException("NEGATIVE_VARIANCE");
        return variance.max(BigDecimal.ZERO).sqrt(MC);
    }
}
```

Use BigDecimal.compareTo for numerical equality, never equals for differing scales. Construct bands by W.add/subtract(sigma.multiply(BigDecimal.valueOf(k), MC), MC). Only publish supported Map keys, central VWAP always present for numeric snapshot; sigma zero never eligible. Exact configured bands limited to 1–3 in v0.1. Validate nonnegative tolerance at binding.

Spring Boot: separate Maven module trading-component-session-vwap; immutable @ConfigurationProperties record with Bean Validation/custom cross-field validator; conditional bean wiring; ports for calendar, market data, snapshots and health. Single writer per session key; transactionally persist checkpoint, snapshot and processed event ID. TimescaleDB canonical observations; PostgreSQL immutable decisions/revisions; optional cache keyed by instrument/session/revision/time, bounded retention with durable historical lookup. Micrometer quality transitions, lag, rejected observations and compute latency (no event IDs as tags).

TA4J: DecimalNumFactory-backed BarSeries per instrument and timeframe; custom cached indicator reads session snapshots using explicit closed-bar index and availability. No rolling VWAP substitute. Adapter converts decimal Num without double, checks pinned release API before compiling; indicator cache must clear/rekey on revision and never access future indices. Separate custom strategy compatibility rule checks quality and band evidence. Domain calculations independent of TA4J. No compiled implementation claimed.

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

Component-specific mapping: Fractal/Protected Swing/POI/SMT/PSP evidence remains independent; VWAP distance can be an observation or explicit filter, not substitute for structure. Positional Entry, Scalping, Weekly Expansion, JadeCap and Asia Session consume read-only snapshot at their native decision times; no change to native anchor, timeframe, permissions or stops. Mulham Gold Engulfing may log band distance at fresh BOS/engulfing availability; it is not a requirement of that separate model. Jdub consumes central W with cash anchor and own warmup. WickRectangleComponent receives frozen band evidence via WeaknessCandle, never recomputes VWAP. All legacy modes disabled by default.

## 9. Decisions and open items

Exact TradingView source, anchor and band implementation unverified; compare exported chart values before parity claim. Confirm trade feed completeness, trade corrections, calendar and roll policy. Test price source differences, tolerance, warmup/session windows and volatility regimes; no assumed distribution. Source does not specify weighted Welford, DECIMAL128, quality ports or replay policy. Decide retention and throughput SLO from benchmarking. No existing strategy behavior changes until approvals and parity tests.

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
| V01 | Trade-price vs HLC3 | Band distance, signal disagreement |
| V02 | Weighted batch vs streaming | Decimal residual and runtime |
| V03 | Exchange vs separately configured cash anchor | Readiness and signal overlap |
| V04 | Prior snapshot vs same-close snapshot used only after close | Causal differences |
| V05 | 0/1/2/4 tick tolerance | Eligibility and net expectancy |
| V06 | 15/30/60/120 min and 10/30/60 positive minutes | Warmup sensitivity |
| V07 | Volatility/session/volume strata | Regime stability |
| V08 | Reset/late arrival/gap replay | Determinism and data exclusions |
| V09 | Central-only vs band filter | Incremental contribution |
| V10 | Legacy OFF vs observation | Exact trade parity |

### 10.3 Data and research methodology


Prefer 3–5 years of actual timestamped futures 1M OHLCV and trade-level data where available, distinct GC/MGC contract IDs, real exchange volume, calendar, contract rollover, correlated synchronized data for SMT/PSP (candidate SI/other gold-related series only if justified and tested). Do not use back-adjusted price for actual fills or cross-roll reference levels. Handle gaps, duplicates, late data, holidays, halts, delivery and liquidity differences. Price-level continuity policy explicit. No fabricated historical source examples.

Walk-forward: 9 months training + 3 validation + 6 out-of-sample, advance 6 months, reserve untouched holdout; purge trades/labels overlapping boundaries. Parameters locked before OOS. Compare after costs and with same allowed sessions. Report sample count, fill rate, missed limit entries, eligibility/rejection distribution, net P&L and R, expectancy, profit factor, drawdown, MAE/MFE, holding time, tail losses, clustered bootstrap confidence intervals, Sharpe/Sortino, cost sensitivity, session and regime breakdown, overlapping strategy exposure. Proposed research gate: positive net OOS expectancy, PF>1.2, predeclared drawdown budget, sufficient statistical power, robustness across folds and nearby parameters. These are not measured results.

### 10.4 Unit and integration test matrix

| Test | Expected |
|---|---|
| weightedExample | W=2002, variance=2, sigma within declared DECIMAL128 tolerance |
| firstObservation | W=p, sigma=0, no band eligibility |
| zeroVolume | unchanged sums, no positive-minute increment |
| negativeVolume / badOHLC | reject and block |
| warmupBoundary | both gates satisfied inclusively |
| tradeMinuteCount | multiple trades in minute count one positive minute |
| priorBandTouch | equality qualifies; updated band cannot modify decision |
| asOfBeforeAvailability | no future observation |
| reset / roll | no previous session contamination |
| duplicate / conflictingDuplicate | no double count / block |
| missingInterval / earlyClose | unscheduled gap blocks; scheduled gap does not |
| replayCorrection | reproducible versioned results, old audit retained |
| decimalScale / negativeVariance | compareTo, tiny clamp only, material error |
| canonicalSeriesParity | identical matched timestamp values across 1M/15M |
| DST / holiday | correct exchange anchor |
| concurrency/restart | atomic snapshots, replay parity |
| disabledLegacy | byte-equivalent trade decisions |

JUnit 5 example (fixture imports omitted):
```java
@Test void weightedExample() {
    var m = new Moments(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)
        .add(new BigDecimal("2000"), BigDecimal.ONE)
        .add(new BigDecimal("2002"), new BigDecimal("2"))
        .add(new BigDecimal("2004"), BigDecimal.ONE);
    assertEquals(0, m.mean().compareTo(new BigDecimal("2002")));
    assertEquals(0, m.m2().divide(m.w(), MathContext.DECIMAL128)
        .compareTo(new BigDecimal("2")));
}
```
Target ≥90% eligibility/quality branch coverage; property tests for translation and positive scaling, nonnegative variance, band ordering, monotonic volume, as-of isolation. Compare against independent two-pass decimal reference at predeclared tolerance; benchmark replay and memory. No backtests executed.

## 11. Cost model

Component produces no trades; apply parent shared economics only to downstream strategy. VWAP band spacing does not establish executable reward; freeze signal target then evaluate actual fill and tick rounding, spread, fees and slippage. Report cost/R by band distance and warmup regime.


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

No rolling VWAP replacement, normal-distribution probabilities, guaranteed mean reversion, execution or sizing logic in component, automatic changes to TTFM, live deployment, verified TradingView parity or compiled code. Source examples are qualitative only.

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
