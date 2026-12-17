# Swing Failure Pattern Component – Specification

**Version:** 0.1 | **Status:** Draft / backtest only | **Date:** 2026-12-15

## 1. Purpose and scope
Provide a causal, reusable detector of a liquidity-level breach followed by a closing-price reclaim. Supports JadeCap Daily Sweep and optional evidence for TTFM, without replacing CISD, Protected Swing, C2 or Outside Bar semantics. Source (S) denotes concepts from the video; engineering (E) denotes mechanically specified choices and all MUST requirements. No orders, risk sizing, or profitability assertions belong to this component.

## 2. Model overview
S: a known swing high/low is swept and price closes back inside; confirmation can be delayed across bars. E: strict comparisons, finite reclaim window, confirmed pivots, deterministic arbitration.
```mermaid
flowchart TD
 A[Confirmed level available] --> B[Eligible closed bar breaches level]
 B --> C{Close reclaims?}
 C -->|Yes| D[Emit confirmed SFP]
 C -->|No| E[Pending sweep]
 E --> F{Valid window?}
 F -->|Yes| C
 F -->|No| G[Expire]
```
```text
LONG:  previous low -------- S ----------------
                             \___/ close > S
                                L sweep extreme
SHORT: previous high ------- S ----------------
                             /---\ close < S
                                H sweep extreme
```

## 3. Configuration
```yaml
trading:
  components:
    swing-failure-pattern:
      enabled: false
      pivot-left-bars: 1
      pivot-right-bars: 1
      minimum-breach-ticks: 1
      minimum-reclaim-ticks: 1
      max-reclaim-bars: 3
      allow-multi-bar: true
      level-types: [CONFIRMED_SWING]
      level-selection: MOST_RECENT_CONFIRMED
      expiry-on-session-boundary: true
      consume-on-first-breach: true
```
Validate positive integral thresholds/window, true multi-bar with window >= 2, known level types, exact tick grid; if multi-bar false effective window=1. Do not bridge missing bars, roll or configured session boundary. Config changes create a new version, not retroactive evidence.

## 4. Mathematical definitions
For closed bar i, pivot low L_i < L_j for all j in its left/right neighborhoods; pivot high H_i > H_j mirrored. Equality disqualifies (test alternate plateau policy separately). Pivot availableAt = max availability of its confirming window; the rightmost confirmation bar cannot also sweep a newly available level. External prior daily/session levels freeze after calendar-defined close and publication. Let S be known level, q tick, b minimum breach ticks, r reclaim ticks. Bullish if L_t <= S-bq, then C_u >= S+rq; bearish H_t >= S+bq then C_u <= S-rq. u ranges t through t+W-1 on contiguous eligible closed bars. Window includes breach bar. Track min lows/max highs across entire t..u leg including reclaim bar; on reclaim emit extreme and immutable evidence. No requirement for candle color, opposing extreme close, displacement or BOS. OHLC cannot infer intrabar ordering beyond breach and final close.

## 5. Stage requirements (EARS)
| ID | Requirement |
|---|---|
| SFP-001 | When a completed valid bar is available, the detector SHALL evaluate only levels available before its interval start. |
| SFP-002 | When all right-hand neighbors close, the pivot service SHALL publish qualified strict pivots with distinct pivot time and availableAt. |
| SFP-003 | When price breaches an eligible level by at least b ticks, the detector SHALL freeze level ID, price, breach bar and direction. |
| SFP-004 | When the breach bar or a later eligible bar closes at least r ticks inside the level within W bars, the detector SHALL emit exactly one confirmed SFP. |
| SFP-005 | While pending, the detector SHALL update the leg extreme monotonically and not reset the original deadline on repeated breaches. |
| SFP-006 | If a reclaim does not occur at or before the last eligible bar, then the detector SHALL expire the candidate. |
| SFP-007 | If bars are missing, invalid, stale, off-grid, wrong contract or out of order, then the detector SHALL reject or suspend and publish a reason, not silently bridge. |
| SFP-008 | When multiple levels qualify, the detector SHALL publish individually keyed observations; a consumer SHALL select with configured priority, latest confirmation, stable ID tie-break. |
| SFP-009 | When replaying identical inputs/config, the detector SHALL emit identical ordering and IDs. |
| SFP-010 | If duplicate bar delivery occurs, then no duplicate signal SHALL be emitted; conflicting duplicates require versioned replay. |
| SFP-011 | When a level is first breached and consume-on-first-breach is enabled, the level SHALL not arm another independent sweep even if the initial candidate expires. |
| SFP-012 | When session boundary/roll invalidates pending state, the detector SHALL emit terminal cancellation before arming any new candidate. |
| SFP-013 | The detector SHALL remain direction-agnostic; parent bias is a separate causal filter. |
| SFP-014 | Where restored from checkpoint, the component SHALL resume from the last committed sequence without replaying terminal events as new. |

## 6. State machine
AVAILABLE -> PENDING -> CONFIRMED or EXPIRED/CANCELLED; AVAILABLE may transition directly CONFIRMED on same closed bar. Each state is per instrument/contract/timeframe/level/direction/config revision. Consumed status belongs to level lifecycle, not market order. Bar count increments only on valid consecutive scheduled bars. Invalid data stops evaluation rather than extending window. Terminal state idempotent. Same-timestamp process calendar/data invalidation before candidate arming; existing levels before pivots newly confirmed at same close.

## 7. Implementation outline (Java 25 / Spring Boot 4.x / TA4J)
```java
public record LiquidityLevel(String id, String contractId,
    Direction sweepDirection, BigDecimal price,
    Instant pivotAt, Instant availableAt, LevelType type) {}

public record SwingFailureSignal(String id, String contractId,
    Timeframe timeframe, Direction direction, String levelId,
    BigDecimal level, BigDecimal sweepExtreme,
    String breachBarId, String reclaimBarId,
    Instant breachBarEnd, Instant confirmedAt, Instant availableAt,
    int barsToReclaim, String configVersion, String dataVersion) {}

public interface SwingFailureDetector {
    List<SfpEvent> onClosedBar(ClosedBar bar, AsOfLevelSnapshot levels);
}
```
Illustrative shared types, not compilable standalone. Use BigDecimal exact comparison/ticks, TA4J decimal-backed Num with explicit availability index; use no future indices/double conversions. Immutable snapshots, event-sourced candidate updates and outbox/checkpoint atomically; stable digest from contract, timeframe, level ID, breach bar, config/data revision. Pure domain Maven module, Spring validated properties, adapter using TimescaleDB canonical bars and PostgreSQL state. Bounded state by level age/session retention; metrics for confirmation latency, expiry, data quality, no IDs in metric labels. Test restart before/after terminal transitions. Clock from replay events.

## 8. Relationship to existing specifications
| Component | Contract |
|---|---|
| MarketRegime | Parent applies HTF bias; detector does not compute it |
| ProtectedSwing | SFP is not a protected swing or CISD; consume separately |
| OutsideBar | Strict opposite-extreme closure is distinct from reclaim |
| FreshStructure | BOS optional downstream; not implied |
| TradingSession / TimeframeProfile | Calendar, valid closed bars, expiry |
| SMT/PSP | Optional independently synchronized evidence |
| TTFM 2027 | Context-only until parent authorization; no bypass of fresh continuation |
| StrategyOrchestrator | Candidate identity and dedup; order ownership remains parent |

## 9. Decisions and open items
E: strict one-tick minimum, 3-bar inclusive window, first-use consumption, pivot width 1, most recent priority, full sweep-leg extreme. S does not prescribe these. Need annotate chart examples, confirm eligible swing-selection and exact delayed-reclaim deadline, test alternative liquidity types and same-session policies. Don't infer a confirmed pivot from a future candle. No change to existing specifications.

## 10. Test and validation plan
### 10.1 Unit / integration acceptance
| Test | Given / When | Then | IDs |
|---|---|---|---|
| A01 | S=100 q=1, bar L=96 C=101 | bullish signal, extreme 96, count 1 | 003,004 |
| A02 | S=100 H=104 C=99 | bearish mirror | 003,004 |
| A03 | low=100 or close=100 | no breach / no reclaim respectively | 003,004 |
| A04 | W=3, breach bar C=98, second L=94 C=99, third C=101 | signal extreme 94, count 3 | 004,005 |
| A05 | reclaim only fourth bar | expired, no signal | 006,011 |
| A06 | right-hand pivot neighbor still forming | no eligible level | 001,002 |
| A07 | level becomes available at breach close | no retrospective detection | 001 |
| A08 | gap or contract roll while pending | cancel/suspend with reason | 007,012 |
| A09 | two eligible levels / duplicate bars | stable output order and one event per ID | 008,010 |
| A10 | replay, restart, reverse mirrored OHLC | parity and mirror symmetry | 009,013,014 |
| A11 | malformed OHLC, unknown tick/grid, negative config | reject / startup failure | 007 |
| A12 | consumed level swept again after expiration | no rearm in baseline | 011 |

IDs in last column have SFP- prefix. Require 90% detector eligibility/lifecycle branch coverage, JUnit 5 parameterized/property tests, Mockito port tests, ArchUnit dependency direction and deterministic replay integration. Compare as-of prefix with full dataset restricted to same prefix.

### 10.2 Source fixtures
Hand-label closed-bar sequence and level availableAt from replay timestamps 9:31–12:10 and 12:58–13:22; chart frames not independently captured. Fixtures above are synthetic. Record discrepancies rather than fit to outcome.

### 10.3 Research experiments
Compare 1/2/3/5 bar reclaim, pivot widths 1/2/3, equality vs strict, internal vs frozen session levels, most recent vs nearest level, single-use vs rearm, min 1/2/4 ticks, session expiry vs longer permitted session, extreme wick depth vs ATR normalized, duplicate arbitration, gaps, late data, roll boundary, checkpoint replay, baseline vs context-only parent. Evaluate event counts, label agreement, false/missing events, expiry/reclaim histograms, latency and downstream matched opportunity net R; pre-register configurations and preserve holdout. No look-ahead.

## 11. Cost model
Component generates no fills or P&L; parent charges actual instrument-specific fees, spread/slippage once, risk and fill policies. Record detector latency and dropped signals independently.

## 12. Non-goals
No trade authorization, HTF bias, target selection, order handling, live rollout, profit guarantee, original chart screenshot reproduction or modification of existing components.

## 13. Source references
- JadeCap, My Updated Trading Strategy (2026), https://youtu.be/tFKOaF4HMcg, transcript reviewed in prior conversation. 2:36–3:16 liquidity concept; 6:24–8:46 sweep and closing reclaim; 12:58–13:22 delayed reclaim. No independently verified fills or original screenshot evidence.
- JadeCapOutsideBarStrategy-Specification.md v0.1, prior internal structure/reference.
