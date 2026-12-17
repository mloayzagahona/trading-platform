# JadeCap Daily Sweep Strategy – Specification

**Version:** 0.1 | **Status:** Draft / backtest only | **Date:** 2026-12-15

## 1. Purpose and scope
Implement the Daily Sweep Model from JadeCap's “My Updated Trading Strategy (2026)” as an independent deterministic strategy for the Java trading platform, starting with one MNQ contract and historical replay only. S = source-derived concept; E = engineering proposal, including all requirements and precise thresholds. The separate SFP component owns breach/reclaim detection. No modifications to TTFM 2027 v0.7 or ONE CANDLE v0.1.

S: align directional trend with lower-timeframe sweep/reclaim; stop beyond wick; target opposing relevant liquidity; optionally retracement, partial exits or trailing. E: H1/M5 baseline, M1 execution replay, bounded reclaim, closed-bar bias, net R gate, calendar and causal fill handling.

## 2. Model overview
| Style | Source bias | Source setup |
|---|---|---|
| Swing | Weekly | H4 |
| Short term | Daily | H1 |
| Day trade | H4 | M15 |
| Scalping | H1 | M5 |
```mermaid
flowchart TD
 H[Closed HTF directional bias] --> L[Known LTF swing]
 L --> S[Sweep and reclaim SFP]
 S --> B{Bias + target + risk valid?}
 B -->|No| R[Reject]
 B -->|Yes| E[Reserve risk and submit]
 E --> F[Next eligible M1 open]
 F --> G[Stop / liquidity target / cutoff]
```
```text
LONG: target PDH -------------------*
           prior swing low ---S-----
                             \_/ reclaim -> long
                              stop below sweep
SHORT: stop above sweep
                             /-\ reclaim -> short
           prior swing high --S-----
       target PDL ------------------*
```
Synthetic concepts; no claim these reproduce exact historical screenshots.

## 3. Configuration
```yaml
trading:
  strategies:
    jadecap-daily-sweep:
      enabled: false
      mode: BACKTEST_ONLY
      instrument: MNQ
      quantity: 1
      timeframes: { bias: H1, setup: M5, replay: M1 }
      bias:
        policy: TWO_CLOSED_CANDLES
        outside-bar-policy: STRICT_OPPOSITE_EXTREME
        require-broad-structure: false
        conflict: NEUTRAL
      sfp:
        component: swing-failure-pattern
        max-reclaim-bars: 3
        level-selection: MOST_RECENT_CONFIRMED
      entry:
        policy: NEXT_BAR_OPEN
        entry-expiry-replay-bars: 1
      calendar:
        zone: America/New_York
        session-calendar: CME_INSTRUMENT_SPECIFIC
        entry-window: NY_AM_RESEARCH
        flatten-at-window-end: true
        prior-day-definition: EXCHANGE_TRADING_DAY
      risk:
        stop-policy: SWEEP_LEG_EXTREME
        stop-buffer-ticks: 1
        target-policy: PRIOR_TRADING_DAY_EXTREME
        minimum-net-reward-risk: "1.0"
        max-positions-per-instrument: 1
        max-active-orders: 1
      management:
        partial-exits: false
        trailing: false
        allow-overnight: false
      filters:
        smt: OFF
        cisd: OFF
        protected-swing: OFF
        fvg: OFF
      execution:
        ambiguous-bar-policy: STOP_FIRST
        limit-fill-policy: TRADE_THROUGH
      integration:
        mode: INDEPENDENT
```
NY_AM_RESEARCH is an engineering session profile; require explicit start/end and holiday schedule from TradingSession (e.g. test 09:30–12:00 ET), cutoff exclusive. Validate divisibility and calendar adjacency, one MNQ quantity, positive thresholds, max active/positions=1, available cost/tick metadata, no partial with one contract, no live mode. Defaults disabled. Require documented risk budget before execution simulation.

## 4. Definitions
Use only completed available HTF bars a,b. Bullish H_b>H_a and L_b>L_a; bearish H_b<H_a and L_b<L_a. For an outside bar (H_b>H_a,L_b<L_a), E: bullish C_b>H_a, bearish C_b<L_a, otherwise neutral. Inside/equal/mixed/invalid bias neutral, unavailable separate. Source provides general directional structure and directional outside close but not exact tie/close thresholds. Broad structure optional: last two confirmed same-frame swing highs and lows both increasing/decreasing; if conflict when required, neutral; missing evidence no entry.

SFP per SwingFailurePatternComponent: bull L breaches known S then close above; bearish mirror. Candidate and bias must align at breach and reclaim; freeze bias snapshot then recheck before order submission. Cancel on neutral/opposite HTF update before fill, not after using future bars.

Long stop = sweep leg low - buffer*q, round down; short mirror round up. Target = frozen previous completed exchange day high (long) / low (short) not previously touched since becoming eligible; if target absent, consumed, or behind entry reject. Alternate prior session/nearest eligible liquidity research only. Entry risk d=abs(entry-stop)>0; gross reward g=directionSign*(target-entry)>0. With estimated round-trip costs c in points, net RR=(g-c)/(d+c). Risk reservation includes fees and conservative slippage, actual fill price revalidated. Illustrative long S=25000, low=24990, close=25005, next open=25006, stop=24989.75, target=25045: risk 16.25, reward 39, gross 2.4R (synthetic; costs excluded). No fixed 2R or 3R source requirement; source demonstrates ~1.3R, partial runner and ~3R examples.

## 5. Stage requirements (EARS)
| ID | Requirement |
|---|---|
| JDS-001 | When HTF bars close, the strategy SHALL compute bias using available observations only and abstain if neutral/unavailable. |
| JDS-002 | While waiting for eligible sweep, the strategy SHALL consume only causal confirmed swing levels on configured setup timeframe. |
| JDS-003 | When a qualified SFP arrives, the strategy SHALL verify bias at breach and confirmation and select a stable eligible level ID. |
| JDS-004 | If required bias changes or calendar/data gates fail before fill, then the strategy SHALL cancel pending entry and release reservation. |
| JDS-005 | When SFP is confirmed, the strategy SHALL freeze sweep-leg extreme and pre-existing untaken target; reject invalid direction/geometry. |
| JDS-006 | When risk and target room are valid, the strategy SHALL reserve risk before submitting exactly one entry intent per setup. |
| JDS-007 | When next eligible replay open arrives after confirmation availability, the simulator SHALL fill at modeled executable price only if geometry and net R remain valid; otherwise reject. |
| JDS-008 | When entry fills, the engine SHALL establish stop and target bracket under shared execution policy. |
| JDS-009 | If stop and target are both touched with unknown ordering, then simulator SHALL use stop-first and log ambiguity. |
| JDS-010 | When cutoff occurs, the strategy SHALL cancel unfilled orders and flatten using next executable price, recording delay/gap risk. |
| JDS-011 | If target was reached prior to entry, stop breached pre-entry, or expected window expires, then the strategy SHALL invalidate rather than relocate levels. |
| JDS-012 | Where retracement mode is enabled, the engine SHALL place a causal resting limit only after confirmed SFP, with fixed expiry and trade-through policy. |
| JDS-013 | Where trailing is enabled, the engine SHALL only tighten using newly confirmed swings and never retroactively alter current bar. |
| JDS-014 | Where partial exit enabled, configuration SHALL require quantity >=2; restricted POC rejects it. |
| JDS-015 | While operating independently, the strategy SHALL not require SMT, CISD, FVG or Protected Swing unless explicitly enabled; missing required evidence blocks. |
| JDS-016 | Where integrated with TTFM, the strategy SHALL preserve every parent permission/entry gate and operate context-only unless separate allocation is configured. |
| JDS-017 | When a setup is terminal, the strategy SHALL persist reason, P&L where applicable, evidence IDs and configuration/data versions; duplicate replay SHALL not resubmit. |
| JDS-018 | If portfolio capacity is unavailable or conflicting risk exists, then orchestrator SHALL deny reservation and strategy SHALL abstain. |

Baseline next-open simulation assumes a synchronous decision before that modeled open; if availability is later, use next strictly eligible open within deadline, never historical signal close. Gap-through stop modeled at executable adverse price, target limit conservative; costs included once. No fabricated intra-candle ordering. Retracement arm E: freeze midpoint of SFP confirmation candle, long/short limit if on correct side of confirmation close and stop/target valid; test separately. Source live tighter swing stop is separate variant requiring already-confirmed swing. Partial example for multi-contract research: one at intermediate liquidity, runner at prior-day extreme; move stop to breakeven only after confirmed partial fill.

## 6. State machine
WAIT_BIAS -> WAIT_SWEEP -> WAIT_RECLAIM (derived from detector telemetry) -> ENTRY_READY -> RISK_RESERVED -> ORDER_PENDING -> POSITION_OPEN -> CLOSED. Reclaim in breach bar skips wait. WAIT/ENTRY_READY may EXPIRE/REJECT/CANCEL. ORDER_PENDING cancel/fill race handled by shared order simulator; fill has priority if already executed. Position closing/closed reconciliation releases risk once. Single ID per contract, profile, SFP ID; deterministic selection by confirmation time, priority and ID. Persist transitions, order IDs, evidence, state/outbox atomically. Restart resumes without duplicate fills.

## 7. Implementation outline (TA4J)
```java
public record DailySweepSetup(String setupId, String contractId,
    Direction direction, SwingFailureSignal sfp, BiasSnapshot bias,
    BigDecimal stop, BigDecimal target, Instant validUntil,
    String configVersion) {}

public interface DailySweepEntryEvaluator {
    EntryDecision evaluate(DailySweepSetup setup, AsOfMarketContext context);
}
public interface JadeCapDailySweepStrategy {
    List<StrategyEvent> onEvent(MarketEvent event);
}
```
Illustrative not compiled. Java 25 + Spring Boot 4.x; Maven com.melg.trading, pure domain and typed ports for calendar, market context, risk, execution. TA4J decimal-backed bars with explicit completed index; BigDecimal throughout decisions, no double conversion. TimescaleDB canonical M1 OHLCV, HTF aggregation aligned to exchange calendar, PostgreSQL immutable evidence/state/results/outbox. Cache optional bounded by contract/revision. Metrics for signal counts by reason, fills, ambiguity, latency, data quality; trace IDs in logs not labels. JUnit 5, Mockito, JaCoCo, ArchUnit, Maven Enforcer. No Java implementation delivered now.

## 8. Relationship to TTFM and existing specifications
| Existing specification | Relationship |
|---|---|
| JadeCap ONE CANDLE | Independent outside-close then retracement, not same pattern |
| TTFM 2027 v0.7 | Parent H4/M15, C2/CISD/fresh continuation remains required; SFP context only |
| Protected Swing | Optional confirmed swing evidence, not automatically emitted on SFP |
| SMT Divergence | Optional synchronized evidence, unavailable != false |
| MarketRegime / OutsideBar | Reuse bias and strict outside closure |
| TimeframeProfile / TradingSession | Calendar-aware bar aggregation, execution windows |
| StrategyOrchestrator | Dedup, risk reservation, shared exposures, independent allocations |
| Positional Entry / POI | Optional separate research, no silent injection |
Recommended sequence: independent baseline, shadow context on TTFM, matched ablation, then independent orchestrated allocation if validated. Never use SFP to authorize parent trades missing native entry rules.

## 9. Decisions and open items
E defaults: H1/M5/M1, three-bar inclusive reclaim, strict outside tie, prior exchange-day target rather than RTH, 1R net room, NY AM research cutoff, one-tick buffer. Source does not mandate these. Validate broad vs two-candle bias, eligible level discretion, daily boundary, exact window, target selection and multi-candle stop with chart annotation. The source examples are presenter-reported, not independently verified. Source-derived entry at close is modeled next executable open to avoid look-ahead. Independent equity implementation (source below) is not equivalent to MNQ futures.

## 10. Test and validation plan
### 10.1 Acceptance scenarios / traceability
| ID | Given / When | Then | Requirement |
|---|---|---|---|
| T01 | HTF HH/HL, bullish valid SFP | entry candidate | 001–003 |
| T02 | HTF LH/LL, bearish valid SFP | mirrored candidate | 001–003 |
| T03 | neutral or opposing bias | no order | 001,003 |
| T04 | bias reverses before fill | cancel reservation | 004 |
| T05 | missing or consumed prior target | reject | 005,011 |
| T06 | entry gap makes net R below floor | no fill | 006–008 |
| T07 | actual fill with valid stop and target | bracket created once | 008,017 |
| T08 | both hit in one bar | stop first | 009 |
| T09 | cutoff while pending/open | cancel/flatten at executable event | 010 |
| T10 | stop breached before entry | invalidated | 011 |
| T11 | retracement touches before order availability | no historical fill | 012 |
| T12 | new confirmed trailing swing | tighten next eligible event only | 013 |
| T13 | one contract + partial mode | invalid config | 014 |
| T14 | missing optional SMT off vs required | no block vs block | 015 |
| T15 | TTFM missing fresh continuation | no parent entry | 016 |
| T16 | restart duplicate event | same state and one order | 017 |
| T17 | risk capacity exhausted | no order | 018 |
| T18 | incomplete bar, missing interval, roll | fail closed | 001–004 |

IDs last column JDS prefix. Require >=90% eligibility and lifecycle branch coverage; property sign symmetry, tick rounding, replay/prefix parity, calendar DST/holiday, no future bars, next-fill timing, gaps and restart. Integration with shared risk/order simulator; testing only, not live.

### 10.2 Source fixtures
[9:31](https://youtu.be/tFKOaF4HMcg?t=571) bullish daily bias, prior-day high ~1.3R; [12:10](https://youtu.be/tFKOaF4HMcg?t=730) bearish delayed reclaim, partial plus runner; [14:26](https://youtu.be/tFKOaF4HMcg?t=866) H1/M5 bearish retracement, tighter stop, trailing ~3R reported. Annotate causal charts independently before treating as golden fixtures. Numeric example in section 4 synthetic.

### 10.3 Backtest experiments
| ID | Factor | Arms |
|---|---|---|
| E01 | Baseline | H1/M5/M1 |
| E02 | Day trade | H4/M15/M1 |
| E03 | Daily bias | D1/M5 vs D1/M15 |
| E04 | Bias | two-bar vs broad/both |
| E05 | Reclaim | 1,2,3,5 |
| E06 | Swing width | 1,2,3 neighbors |
| E07 | Liquidity | internal vs prior session |
| E08 | Entry | next open vs resting retracement |
| E09 | Stop | sweep leg vs causal tighter pivot |
| E10 | Target | structural vs 1.5/2/3R |
| E11 | Sessions | London vs NY AM |
| E12 | Trail | off/on |
| E13 | SMT | off/context/required |
| E14 | CISD | off/on |
| E15 | Protected Swing | off/on |
| E16 | Regime | trend/range/high volatility |
| E17 | Cost robustness | base/adverse spread and slippage |
| E18 | Prior-day boundaries | exchange day vs RTH |
| E19 | Portfolio | independent vs orchestrated |
| E20 | Replay stress | gaps, restart, collision, latency |

Pre-register arms and time slices; avoid exhaustive Cartesian optimization; use rolling walk-forward, untouched final holdout, actual contract rolls and calendar, same opportunity set for filters, report all rejected candidates and opportunity cost. Measure net expectancy/R, PF, drawdown, trade count, win rate, MAE/MFE, holding time, turnover, fill rate, clustered confidence intervals, regime/session breakdown. Report uncertainty, sample adequacy and multiplicity. Release to paper only after causal parity, sufficient effective sample, acceptable predeclared drawdown and robust positive holdout after cost; no automatic live.

## 11. Cost model
Use actual instrument tick q, point value PV, integer quantity. Gross P&L = directionSign*(exit-entry)*PV*qty. Net = gross less dated commissions and fees; modeled spread/slippage included in fill prices, never double counted. Estimate costs before reservation and validate at fill. Initial risk denominator frozen at actual fill including estimated stop loss and round-trip costs; realized net R = net/initialRisk. Stress adverse gaps beyond stop, not guaranteed max loss.

## 12. Non-goals
No live or multi-contract execution in POC, no unverified profitability, no exact proprietary screenshots, no rewrite of TTFM or ONE CANDLE. No fixed time or fixed R falsely attributed to source.

## 13. Source references
- JadeCap, “My Updated Trading Strategy (2026),” https://youtu.be/tFKOaF4HMcg (Aug 5 2026; transcript retrieved prior conversation). 3:16–4:08 timeframes; 4:15–6:24 bias; 6:24–9:26 entry/stop/target; 9:31–15:46 examples; 15:53–16:36 practice guidance. Transcript-derived, no independent fill verification.
- Independent preregistration: https://www.activeedgehealth.com/static/strategy_lab/strategies/sfp-daily-bias-5m-jadecap/PREREG.html ; equity proxy under different instruments and assumptions, not MNQ proof.
- SwingFailurePatternComponent-Specification.md v0.1; JadeCapOutsideBarStrategy-Specification.md v0.1; Ttfm2027Strategy-SpecificationV0.7.md.
