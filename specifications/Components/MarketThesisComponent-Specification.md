# Market Thesis Component – Specification

**Version:** 0.1 | **Status:** Draft / BACKTEST_ONLY | **Date:** 2026-12-15

## 1. Purpose and scope
Build a reusable, immutable top-down market thesis: direction, evidence, location, objective, invalidation, expiration. Source (S): JadeCap “The ONLY Trading Strategy You'll Ever Need” emphasizes weekly context, daily refinement, reaction at historical liquidity, directional inefficiency and explicit invalidation. Engineering (E): all deterministic definitions, thresholds and EARS requirements. Not a standalone entry signal or calibrated probability.

## 2. Model overview
```mermaid
flowchart TD
 W[Closed weekly liquidity reaction] --> F[Directional FVG]
 F --> T[Freeze thesis and objective]
 T --> D[Daily location refinement]
 D --> I{Still valid?}
 I -->|Yes| A[Publish directional context]
 I -->|No| X[Invalidate / expire]
```
Bearish source case: prior high swept/rejected + bearish weekly FVG -> downside liquidity objective -> weekly FVG midpoint/high invalidation. Bullish mirror is engineering generalization. Acceptance beyond old high + bullish FVG is a source-described continuation alternative; mirror and exact algorithm E.
```text
Bearish thesis (synthetic):
FVG upper edge ---------- alternative invalidation
FVG midpoint ------------ thesis invalidation
FVG lower edge ---------- location band
prior high -------------- swept and rejected
                             \ downward objective
prior old low ----------- target
```

## 3. Configuration
```yaml
trading:
  components:
    market-thesis:
      enabled: false
      mode: BACKTEST_ONLY
      thesis-timeframe: W1
      refinement-timeframe: D1
      liquidity-types: [PRIOR_WEEK_EXTREME, CONFIRMED_SWING]
      reaction-mode: REJECTION_PLUS_FVG
      association-max-bars: 3
      minimum-breach-ticks: 1
      minimum-close-ticks: 1
      fvg-minimum-width-ticks: 1
      invalidation:
        zone-reference: MIDPOINT
        confirmation-timeframe: D1
        suspend-entry-on-intrabar-cross: true
      target-policy: NEAREST_UNTOUCHED_OPPOSING_HTF_LEVEL
      expires-at: END_OF_TRADING_WEEK
      daily-refinement-policy: ALIGNED_OR_NEUTRAL
      rearm-after-invalidation: false
```
All numeric settings are proposals. Validate calendar, lookback, tick thresholds, supported timeframes, FVG lifecycle, deterministic priorities and exclusive expiry. Require complete lookback and source availability.

## 4. Definitions and rules
Known level S from completed prior month/week/day/session or confirmed pivots; published before tested bar starts. Long rejection of low L<=S-q and C>=S+q; short rejection of high H>=S+q and C<=S-q. Reuse SFP component for strict reclaim semantics; baseline thesis uses one-bar rejection, multi-bar experimental. Acceptance above high C>=S+q; below low C<=S-q; opposite directional gap required to turn acceptance into continuation thesis. A close alone does not prove continuation.
Bull FVG at finalized bar i: L_i>H_(i-2), [H_(i-2), L_i]; bear H_i<L_(i-2), [H_i, L_(i-2)]. Use existing validated FVG/POI evidence; width >=q; three contiguous closed bars; no future mitigation. Associate directional FVG formed on reaction bar or within subsequent K-1 completed thesis bars; no thesis available until both events known. For continuation require directional gap midpoint on breakout side of level in baseline; bearish mirror. When several pairs qualify, latest confirmation, then most recent reaction, stable IDs; opposing candidates with equal priority -> NEUTRAL. Require active/not-fully-mitigated zone at creation.

Zone Z=[a,b], CE=(a+b)/2 exact. Bear invalidation if completed configured confirmation bar closes strictly above CE (alternative b); bullish closes strictly below CE (alternative a). The source does not state an unambiguous confirmation timeframe for invalidation; D1 close is proposed test arm, W1 close alternative. Intrabar observed breach of invalidation suspends *new* entries immediately (E); no retrospective stop; thesis remains active until close invalidation or objective/expiry. Suspension clears on a subsequently available confirming close on valid side; equality remains suspended if already suspended. Source says possible flip only after invalidation; do not auto-flip.

Objective at creation: nearest eligible unconsumed opposing historical level strictly in direction from as-of price; may be old weekly swing, prior weekly/monthly or consolidation pool defined by consumer. Freeze ID/price, track touch since creation, complete when reached. Do not relocate failed objective. Daily refinement publishes associated daily levels, FVG or bias context using only daily bars available at decision time; neutral means explicit neutral observation, not missing. Baseline accepts direction aligned or explicitly neutral; opposite -> suspend entry, missing -> unavailable. Plan expires at end of calendar trading week; no backdating.

## 5. Stage requirements (EARS)
| ID | Requirement |
|---|---|
| MTH-001 | When HTF observations finalize, system SHALL identify historical levels available before the evaluated interval. |
| MTH-002 | When a rejection/acceptance event occurs, system SHALL attach its direction and evidence without assuming future displacement. |
| MTH-003 | When matching directional FVG becomes available inside configured association window, system SHALL emit eligible paired evidence. |
| MTH-004 | If competing thesis directions tie or required evidence unavailable, system SHALL publish NEUTRAL or UNAVAILABLE respectively and prevent qualified permission. |
| MTH-005 | When a thesis is created, system SHALL freeze direction, level, FVG bounds, objective, invalidation, expiry and source/config versions. |
| MTH-006 | While active, system SHALL refine context using only available daily evidence without silently changing frozen thesis. |
| MTH-007 | When an observed invalidation threshold is crossed intrabar and suspension configured, system SHALL suspend entry eligibility. |
| MTH-008 | When configured final close crosses threshold strictly, system SHALL invalidate and never automatically flip. |
| MTH-009 | When objective touched or week expires, system SHALL mark terminal, prevent new permissions and preserve audit. |
| MTH-010 | If required level/zone/history/calendar absent or stale, system SHALL publish UNAVAILABLE with reason. |
| MTH-011 | When duplicates or restarts occur, system SHALL preserve deterministic state, revisions, IDs and sequence. |
| MTH-012 | Where alternative continuation mode is selected, system SHALL distinguish acceptance from rejection and demand matching directional FVG. |
| MTH-013 | Where daily opposite evidence appears, system SHALL suspend permission until aligned/neutral valid update; never rewrite prior evidence. |
| MTH-014 | The component SHALL emit context only; parent remains responsible for timing, entry, risk and exits. |
| MTH-015 | If target was already consumed or not valid at creation, system SHALL reject candidate without replacement after freeze. |

## 6. State machine
WAIT_REACTION -> WAIT_FVG -> ACTIVE / SUSPENDED -> INVALIDATED / OBJECTIVE_REACHED / EXPIRED. WAIT_FVG expires after association window. Reactions and FVG may be simultaneous if causal ordering established. Missing required data -> UNAVAILABLE eligibility without deleting frozen evidence. Terminal states cannot rearm within same week baseline. On same-event target and invalidation, terminal invalidation wins for new eligibility, preserve both observations. Existing positions/risk handled downstream. Persist immutable revisions with effective and available timestamps.

## 7. Java / TA4J implementation
```java
public record MarketThesis(String id, String contractId, Direction direction,
    String reactionId, String fvgId, BigDecimal zoneLow, BigDecimal zoneHigh,
    String objectiveId, BigDecimal objective, BigDecimal invalidationPrice,
    Instant createdAt, Instant availableAt, Instant expiresAt,
    String calendarVersion, String configVersion, String dataVersion) {}
public record ThesisContext(MarketThesis thesis, ThesisState state,
    Optional<DailyRefinement> refinement, Instant availableAt,
    Set<ReasonCode> reasons) {}
public interface MarketThesisService {
    List<ThesisEvent> onEvent(MarketEvent event);
    ThesisContext asOf(String contractId, Instant decisionTime);
}
```
Illustrative Java 25 types, Spring Boot 4.x validated configuration, Maven domain module and TA4J decimal-backed finalized series. BigDecimal.compareTo, exact tick arithmetic, UTC Instant / exchange calendar; no double, no future bars. PostgreSQL thesis/revision/outbox and checkpoint, TimescaleDB canonical bars, bounded cache by version/week. Stable digest includes evidence IDs and configuration revisions. Metrics by state/reason, latency, missing data, audit source IDs. No circular dependencies: SFP, FVG/POI and session are upstream.

## 8. Existing contract relationships
| Component | Mapping |
|---|---|
| SwingFailurePattern | Reuse causal rejection evidence on HTF or LTF; separate timeframes |
| PointOfInterest / FVG | Consume zone bounds and lifecycle, do not redefine existing detector |
| TradingSession / TimeframeProfile | Trading-week definition, completed aggregation, data readiness |
| MarketRegime | Optional independent descriptive evidence; not identical to thesis |
| ProtectedSwing / SMT | Optional strategy-layer context |
| TTFM 2027 | Additional permission/context only; no override of daily and fresh continuation requirements |
| StrategyOrchestrator | Read-only thesis metadata; no order routing |

## 9. Decisions/open items
Source leaves exact liquidity selection, association bars, confirmation timeframe, target type, daily refinement and re-entry limits discretionary. E baseline defined for falsifiable tests. Source example explicitly bearish; bullish symmetry E. Need source chart annotation; original visual chart not independently captured. Avoid claiming evidence proves institutions or stop orders.

## 10. Test and validation
| Test | Given / When | Then | MTH IDs |
|---|---|---|---|
| T01 | known high 100, H104 C99, active bear gap follows | bearish thesis after gap available | 001–003 |
| T02 | mirrored known low reaction + bull gap | bullish thesis | 001–003 |
| T03 | wrong gap or arrives after K | no thesis | 003 |
| T04 | acceptance plus same-direction gap | continuation arm only | 012 |
| T05 | tied opposite pairs / missing history | neutral / unavailable | 004,010 |
| T06 | bear FVG [100,110], D1 close 105 | remains active unless suspended | 005,008 |
| T07 | intrabar trades 106, D1 closes 104 | suspend then clear | 007 |
| T08 | D1 closes 105.25 | invalidate; no automatic long | 008 |
| T09 | target touched or cutoff | terminal | 009 |
| T10 | opposite daily context / later aligned | suspend / resume | 006,013 |
| T11 | consumed target | reject | 015 |
| T12 | duplicate/restart and prefix replay | identical evidence | 011 |
| T13 | component emits context, no order | no execution side effect | 014 |

JUnit 5 parameterized/mirror properties, >=90% eligibility/lifecycle branches, ArchUnit, replay and calendar integration. Source fixtures: weekly rejection, bearish gap and invalidate concept 4:05–6:18; intraday/deeper timeframe application 15:12–15:43. Synthetic tests not reported fills.
Research arms: rejection vs acceptance; one vs multi-bar; association 1/2/3/5; gap width 1/2/4 ticks; prior week vs swing/previous month; nearest vs selected level; midpoint vs full gap; D1 vs W1 invalidation; touch suspend on/off; daily alignment off/on; daily bias strict vs neutral; target consumption; no rearm vs new-generation after new evidence; data delay; roll gaps; restart. Pre-register, report thesis coverage and persistence, objective reach vs invalidation (competing outcomes; censored at expiry), downstream matched net R, holdout. No claim of calibrated probabilities.

## 11. Cost model
Thesis produces no trades. Shared downstream fill simulator handles fees, spread/slippage, timing and risk. Use evidence attribution and matched opportunity analysis.

## 12. Non-goals
No trade authorization, pricing news, automatic bias flip, trader intent inference, live deployment or direct orders.

## 13. Source references
- JadeCap, “The ONLY Trading Strategy You'll Ever Need,” premiered Nov 6 2026, https://youtu.be/OW_4IeQmuqU. Original YouTube timestamped transcript reviewed; 1:09–3:56 weekly/daily, liquidity and FVG; 4:01–6:18 example/invalidation; 10:17–12:25 synthesis; 14:35–15:43 summary. Rules paraphrased; no independent visual or P&L verification.
- SwingFailurePatternComponent-Specification.md v0.1; PointOfInterestComponent, TradingSessionComponent, TimeframeProfileComponent, MarketRegimeComponent.
