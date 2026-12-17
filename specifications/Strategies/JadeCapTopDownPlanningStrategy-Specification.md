# JadeCap Top-Down Planning Strategy – Specification

**Version:** 0.1 | **Status:** Draft / BACKTEST_ONLY | **Date:** 2026-12-15

## 1. Purpose and scope
Implement JadeCap's November 6 2026 lesson as a planning-first strategy: higher-timeframe market thesis, economic-event timing, contextual location, then SFP execution. It extends but does not replace the August Daily Sweep strategy. Reuse SwingFailurePatternComponent, MarketThesisComponent, EconomicCalendarComponent, TradingSession, existing FVG/POI and risk/execution ports. S = paraphrased source concept; E = proposed deterministic formalization; all EARS requirements describe software behavior, not proven edge. Source example holds across sessions; restricted MNQ POC is intraday, one contract, backtest only. Source-style multi-session research is a separate disabled profile; no changes to TTFM or existing strategy specs.

## 2. Source analysis and model overview
| Source timestamp | Concept (S) | Mechanical treatment (E) |
|---|---|---|
| 0:00–1:09 | Plan before executing; location, time, mechanism | Freeze thesis/plan before entries |
| 1:09–2:38 | Weekly direction, daily refinement; attempts while thesis remains valid | Weekly and daily snapshots, bounded attempt/risk budget |
| 2:38–4:01 | Old highs/lows and directional FVG, rejection vs acceptance | Causal level response + matching FVG |
| 4:01–6:22 | Bearish weekly high rejection, bearish weekly FVG, old low target; invalidation at midpoint or far edge | Freeze directional objective and zone threshold |
| 6:22–10:09 | News calendar, FOMC vs minutes, early/mid/late-week patterns | Point-in-time timing context and testable hypotheses |
| 10:17–12:25 | Early rise into bearish location ahead of FOMC, later aligned SFP; decline too early invalidates example plan | Event-conditioned path gate, post-release entry |
| 12:33–14:35 | Post-FOMC SFP near weekly high within weekly gap, stop above wick, target sell-side pool | Confirmed LTF signal, structural stop and target |
| 14:50–15:43 | Checklist and intraday adaptation, account for news time | Daily/H4/M15 variant, timing gate; no automatic assumptions |

This is a **where/when/how** strategy, not a different candle detector. Source case bearish; bullish mirror and alternate continuation thesis are E research variants. No fixed R objective or exact stop buffer mandated. In source example Monday/Tuesday rally is counter-thesis and not a reason to go long; FOMC reaction supplies trigger. Later continuation reported by presenter; not independently verified.

```mermaid
flowchart TD
 A[Known weekly liquidity reaction + FVG] --> B[Freeze thesis, objective, invalidation]
 B --> C[Daily context and location]
 C --> D[As-of economic calendar]
 D --> E{Planned path + timing aligned?}
 E -->|No| X[Wait or invalidate]
 E -->|Yes| F[Fresh LTF SFP at planned location]
 F --> G{Risk and target valid?}
 G -->|No| X
 G -->|Yes| H[Reserve risk / next executable open]
 H --> I[Structural bracket / cutoff / thesis invalidation]
```
```text
SYNTHETIC BEARISH FOMC PLAN:
                   invalidation (FVG CE/far edge)
         +----------------------------------+
         |     weekly bearish FVG           |
         +--- Mon/Tue rise ----^-------------+
previous weekly high ----------|--------------
                               | sweep
                               v post-news close -> SHORT
                               \
                                \ Thu/Fri continuation (hypothesis)
known old low / sell-side pool --*-----------
```
Plan objective (weekly old low) may differ from immediate trade target (consolidation liquidity); both frozen independently. No promise of weekly-extreme timing.

## 3. Configuration
```yaml
trading:
  strategies:
    jadecap-top-down-planning:
      enabled: false
      mode: BACKTEST_ONLY
      profile: RESTRICTED_INTRADAY
      instrument: MNQ
      quantity: 1
      timeframes: { thesis: W1, refinement: D1, setup: M15, replay: M1 }
      thesis:
        component: market-thesis
        policy: REJECTION_PLUS_FVG
        require-valid-daily-refinement: true
        invalidation: MIDPOINT
        confirmation-timeframe: D1
      calendar:
        component: economic-calendar
        timing-mode: REQUIRE_VERIFIED_POST_FOCUS
        focus-type: FOMC_RATE_DECISION
        require-complete-schedule: true
        before-minutes: 15
        after-minutes: 30
        require-event-group-clear: true
        non-focus-week-policy: NO_TRADE
      path:
        require-pre-event-location-touch: true
        require-counter-thesis-excursion: true
        pre-event-interval: WEEK_START_TO_FOCUS_RELEASE
        excursion-minimum-ticks: 1
        premature-target-policy: INVALIDATE_PLAN
        adverse-path-policy: THESIS_DIRECTION_EXPANSION
        premature-expansion-atr: "1.0"
        atr-period: 14
      location:
        policy: SFP_SWEEP_INTERSECTS_ACTIVE_FVG
        require-weekly-high-low-sweep: true
        minimum-breach-ticks: 1
      sfp:
        component: swing-failure-pattern
        max-reclaim-bars: 1
        require-new-after-gate: true
      entry:
        policy: NEXT_BAR_OPEN
        max-entry-delay-replay-bars: 1
        max-attempts-per-thesis: 2
      risk:
        stop-policy: SWEEP_LEG_EXTREME
        stop-buffer-ticks: 1
        target-policy: NEAREST_KNOWN_LIQUIDITY
        minimum-net-reward-risk: "1.0"
        max-active-orders: 1
        max-positions: 1
      session:
        zone: America/New_York
        window-profile: POST_EVENT_INTRADAY
        flatten-at-cutoff: true
        allow-overnight: false
      management:
        exit-on-thesis-invalidation: true
        partials: false
      integration:
        mode: INDEPENDENT
```
E defaults disabled: strict focus-only initial arm to reproduce example, not general FOMC prohibition across platform. Require explicit POST_EVENT_INTRADAY research window intersected with verified clearance and exchange tradability (e.g. NY PM where applicable; no fixed actual event date/time). ATR warm-up and all required inputs mandatory. Weekly source-style profile W1/D1/H1/M1 may allow overnight with separate explicit risk policy and calendar; compare with restricted W1/D1/M15/M1 and D1/H4/M15/M1 intraday adaptation. Multi-session example cannot be faithfully reproduced by intraday flattening; report separately. Attempt limit 2 proposed, source mentions discretionary multiple attempts; require total risk budget and attempt cap from parent. No averaging down, increasing size or re-entry without new signal.

## 4. Definitions and formal rules
Direction d=+1 long/-1 short. MarketThesis component produces active only after known old level reaction and directional FVG, objective O, invalidation I, zone [a,b], expiry. Daily refinement as of decision may align/neutral (explicitly valid), opposite or missing disallows. Freeze plan generation at before-week start from last completed W1 and D1 observations available; if source data arrives late, next eligible planning time only, no backdating. Baseline no new thesis after week-start plan; intraday alternate evaluates pre-session snapshots. Plan carries schedule snapshot, focus event identity, context, path thresholds, validity interval. Schedule updates only prospectively; if material focus reschedule/cancel before entry, invalidate existing plan (baseline), alternate versioned replan with explicit new plan and no backdated path.

Pre-event path in strict FOMC example: observed counter-thesis excursion d*(P - weekOpen) <= -q (q tick; P low for bullish thesis, high for bearish); at least one closed bar intersects frozen active zone [a,b] prior to focus event scheduled/actual release as known. Compute weekOpen from first confirmed eligible bar open. All inputs available before focus release; if actual release delayed, pre-path ends at earliest known scheduled focus boundary or actual release occurrence known (do not recategorize earlier decisions). If objective touched, thesis invalidation or premature expansion along thesis direction before event, cancel plan. E expansion test d*(C-weekOpen)>=k*ATR_prior on closed setup bar; k=1 default experimental, ATR from completed setup bars prior to week start frozen; tests 0.5/1/2 and target-only mode. Source's “market already moves lower pre-FOMC” criterion discretionary, this is a proposed measurable proxy. Once path window closes, latch PASS/FAIL, no later bars satisfy it. Missing data blocks.

After event group verified release and cooldown, require fresh SFP breach bar starts >= gate-clear event availability; no stale pre-event signals. SFP level is confirmed LTF swing. Require sweep bar high/low interval intersects active planned gap; for bearish also H>=prior weekly high+q and C<prior weekly high; bullish mirror. The explicit prior-week level must be known before sweep. Baseline one-bar reclaim to match demonstration; compare delayed. For weekly FVG location and exact liquidity reference, source example specifically intersects gap and sweeps previous weekly high; if different level selected in thesis, use unique frozen execution reference (most recent prior weekly high/low, E); thesis's older rejected level is separate. Daily location refinement may add additional eligible zones but may not replace frozen weekly zone without new plan. Gap invalidation beyond configured threshold handled by thesis, not automatically at any mitigation.

Target: choose nearest causal, untaken, eligible opposing liquidity pool in trade direction, prioritized pre-existing confirmed LTF/HTF swings and frozen prior session extremes. Consolidation pool option E: >=2 confirmed same-side pivot prices within epsilon ticks (default 2), max age configured, use nearer edge (long higher-high pool min, short lower-low pool max), all pivots available before sweep. No claim spot stops observed. Baseline nearest qualifying level; if none, reject, do not force 2R. Plan objective remains O even if nearer trade target T chosen; when O touched new entries stop. Stop short sweep extreme + q, long minus q, conservative tick rounding. At actual modeled next M1 open q-grid price E, risk distance D=abs(E-SL)>0, reward G=d*(T-E)>0, net R=(G-c)/(D+c) with c estimated round-trip price equivalent; reject below floor. Synthetic short weekly gap [10100,10200], CE 10150; prior high 10120, post-event sweep 10140 and close 10115, entry 10114, stop 10140.25, target 10055 => gross 2.25R (approx; fees excluded). D1 close 10151 invalidates bearish thesis in midpoint arm. Values illustrative.

## 5. EARS requirements
| ID | Requirement |
|---|---|
| JTP-001 | When a weekly planning epoch begins, strategy SHALL construct a frozen plan only from available thesis and daily refinement evidence. |
| JTP-002 | If thesis neutral, invalidated, expired, conflicting or required data unavailable, then strategy SHALL not authorize entry. |
| JTP-003 | When economic schedule is available, strategy SHALL select the configured focus event group and record point-in-time version. |
| JTP-004 | If focus event absent, unscheduled, coverage incomplete or material revision invalidates plan, then strategy SHALL abstain under strict profile. |
| JTP-005 | While waiting for focus release, strategy SHALL accumulate only available pre-event path evidence and never authorize a strict post-event entry. |
| JTP-006 | When pre-event path ends, strategy SHALL freeze excursion/location result and block when not satisfied. |
| JTP-007 | If premature objective, directional expansion or thesis invalidation occurs before focus, then strategy SHALL invalidate plan under configured policy. |
| JTP-008 | When focus group release verified and all blackout/cooldown windows clear, strategy SHALL arm new entry candidates only if path PASS and thesis valid. |
| JTP-009 | When SFP arrives, strategy SHALL require fresh post-gate breach, matching direction, active gap intersection and frozen weekly liquidity rejection where configured. |
| JTP-010 | If SFP or calendar readiness missing, then strategy SHALL wait/reject with typed reason, not infer confirmation. |
| JTP-011 | When eligible SFP confirms, strategy SHALL freeze target and stop, validate net reward/risk, reserve shared risk and count attempt on submitted entry intent. |
| JTP-012 | When next executable replay bar opens, simulator SHALL revalidate gate and geometry, fill at modeled executable price or reject. |
| JTP-013 | If entry deadline or plan expiration reached, then strategy SHALL cancel unfilled order and release reservation. |
| JTP-014 | When fill occurs, strategy SHALL attach bracket and manage stop/target using conservative stop-first on unknown collision. |
| JTP-015 | If thesis invalidates after entry and exit policy enabled, then strategy SHALL submit risk-reducing exit at next executable event, not retroactive threshold fill. |
| JTP-016 | If attempt budget exhausted or prior position/order unresolved, then strategy SHALL reject further intents regardless of thesis. |
| JTP-017 | When session cutoff arrives, restricted profile SHALL cancel pending and flatten at executable price, reporting delayed closure. |
| JTP-018 | Where multi-session profile enabled, strategy SHALL enforce its explicit overnight/gap/roll/expiry policies separately from POC. |
| JTP-019 | Where TTFM context integration active, strategy SHALL never create parent entry authorization or override native 2R/fresh continuation. |
| JTP-020 | When a decision is emitted, strategy SHALL persist immutable source IDs, schedule knowledge timestamp, plan generation, reason and risk/intent IDs. |
| JTP-021 | If order, bar or calendar revision delivery duplicates occur, system SHALL produce deterministic idempotent replay and reconciliation. |
| JTP-022 | When a trade exits and re-entry is allowed, strategy SHALL require a new SFP and all current gates; no size escalation to recover losses. |

No signal-close fill with confirmation hindsight. Calendar blackout reopening after new event can cancel pending but cannot retroactively unwind prior fills. Emergency/known stop execution is handled by risk engine even if entry denied. Attempts count on genuine submission; risk denial before order does not count; no duplicate attempts on retry. Thesis and plan invalidation distinct: timing mismatch invalidates plan without asserting opposite structural bias.

## 6. State machine
```mermaid
stateDiagram-v2
 [*] --> WAIT_PLAN
 WAIT_PLAN --> PRE_EVENT: thesis + schedule known
 PRE_EVENT --> WAIT_RELEASE: path PASS frozen
 PRE_EVENT --> INVALIDATED: path failure / thesis invalid
 WAIT_RELEASE --> WAIT_SFP: verified group cleared
 WAIT_SFP --> ENTRY_READY: fresh aligned SFP
 ENTRY_READY --> ORDER_PENDING: risk reserved
 ORDER_PENDING --> POSITION_OPEN: executable fill
 ORDER_PENDING --> WAIT_SFP: rejection with budget remaining
 POSITION_OPEN --> WAIT_SFP: closed + attempt budget remaining
 POSITION_OPEN --> TERMINAL: closed + expired/exhausted
 WAIT_SFP --> INVALIDATED: plan invalid
 WAIT_RELEASE --> INVALIDATED: plan invalid
 WAIT_SFP --> TERMINAL: expiry
```
States may suspend on temporarily unavailable evidence; terminal requires explicit reason. New known calendar revision cancels stale pending intent; prior accepted fill follows actual ordering. At same event expiry/invalidation wins for new orders; existing fills/stops follow recorded sequence. Stable IDs from plan epoch, thesis evidence, schedule focus ID, strategy profile and config/data version; order ID from SFP and attempt sequence. Checkpoint/outbox atomically; restart does not resubmit settled order. Risk release idempotent.

## 7. Implementation outline (Java 25 / Spring Boot 4.x / TA4J)
```java
public record WeeklyTradePlan(String id, String contractId,
    MarketThesis thesis, String focusEventGroupId,
    String scheduleVersion, BigDecimal weekOpen,
    BigDecimal frozenAtr, BigDecimal executionReference,
    Instant availableAt, Instant expiresAt, String configVersion) {}
public record PlannedEntryCandidate(String planId, SwingFailureSignal sfp,
    EconomicTimingContext timing, BigDecimal stop, BigDecimal target,
    Instant availableAt, Instant validUntil) {}
public interface JadeCapTopDownPlanningStrategy {
    List<StrategyEvent> onEvent(MarketEvent event);
}
```
Illustrative contracts using shared types, not compiled. Maven group com.melg.trading; pure domain module, TA4J decimal bar adapters with explicit as-of index, BigDecimal and exact tick rounding, Spring validated configuration, ports for thesis, timing, session, SFP, risk and execution. Market data from TimescaleDB canonical actual-contract M1 bars; aggregate using exchange schedule. Economic events/revisions, plan snapshots, audit, fills and checkpoints PostgreSQL. Replay merge ordered market/bar events, known calendar revisions, releases, session and risk events by availableAt with deterministic sequence ties; never inject future news facts. Freeze config/data/calendar versions. Bounded cache, Micrometer state and reject reasons, event ingestion lag, path failure, SFP eligibility, fill/cost uncertainty. Logs/trace include IDs; no high-cardinality metrics. JUnit 5/Mockito/JaCoCo/ArchUnit/Maven Enforcer. No direct broker integration for POC.

## 8. Integration and comparative strategy architecture
| Strategy/component | Role |
|---|---|
| JadeCapDailySweepStrategy v0.1 | Unchanged independent SFP baseline; compare timing and location gates |
| SwingFailurePatternComponent v0.1 | Same detector, strict one-bar arm for this source example |
| MarketThesisComponent v0.1 | New weekly/daily direction, FVG and invalidation |
| EconomicCalendarComponent v0.1 | New timing profile and event revisions |
| JadeCapOutsideBarStrategy | Independent pattern and entry; optional shared context |
| TTFM 2027 v0.7 | Context-only initially; its C2, CISD, fresh continuation, daily permission and 2R intact |
| POI/FVG, TradingSession, TimeframeProfile | Reuse existing contracts |
| MarketRegime, SMT, ProtectedSwing | Optional ablation only, not source requirements |
| StrategyOrchestrator | One position, risk reservation, deterministic arbitration; no double-counted SFP |

Recommended implementation order: verify SFP standalone baseline -> economic calendar data readiness -> market thesis replay -> top-down shadow signals -> strict profile backtest -> matched ablation -> orchestration. If both JadeCap strategies emit from same SFP, route one according to declared priority and dedup key rather than two positions. TTFM observational comparison preserves parent rules. No changes to old specs.

## 9. Decisions and open items
Exact weekly reaction association, daily refinement, calendar impact grades, event window, pre-event expansion threshold, target-pool geometry, attempt cap, intraday cutoff, and confirmation timeframe are engineering proposals. Source does not specify precise entry setup timeframe universally (mentions H4/H1/M15/M5); example weekly/daily/hourly and overnight. Restricted POC M15 and intraday intentionally differ; evaluate source-style W1/D1/H1 separately. FOMC pre-event chop / post-event expansion and early/late week extrema not verified, no reliable probability given. Require licensed archived point-in-time calendars and release observation, chart annotation, exact historical contracts, fees, session definitions. No original video chart frames independently inspected; source transcript is complete. No trade fills verified.

## 10. Test and validation plan
### 10.1 EARS acceptance / traceability
| ID | Given / when | Then | JTP refs |
|---|---|---|---|
| T01 | completed weekly rejection + bear FVG + valid daily | frozen bearish plan | 001,002 |
| T02 | missing daily or opposite thesis | no authorization | 002 |
| T03 | known Wed rate decision and group | freeze focus/version | 003 |
| T04 | missing focus, minutes only or revision | no strict entry | 004 |
| T05 | early counter-thesis rise touches zone | record path only, no trade | 005,006 |
| T06 | early target hit / expansion in thesis direction | invalidate plan | 007 |
| T07 | pre-path fails but later rally reaches zone | no retroactive PASS | 006 |
| T08 | after announcement before press conf or cooldown | no entry | 008 |
| T09 | verified clearance plus PASS and fresh matching SFP | eligible candidate | 008,009 |
| T10 | pre-news SFP reclaimed after gate / wrong gap / wrong bias | reject or wait | 009,010 |
| T11 | valid stop and target after costs | reserve, one intent, increment | 011 |
| T12 | next open gaps beyond stop/target or net R fails | reject, no fill | 012 |
| T13 | order deadline / expiry | cancel and release once | 013 |
| T14 | both stop and target hit ambiguous bar | stop-first | 014 |
| T15 | D1 close invalidates after fill | next executable risk exit | 015 |
| T16 | two attempts exhausted | no third order | 016 |
| T17 | cutoff and no executable quote | carry unresolved risk to next quote, log | 017 |
| T18 | multi-session without approved policy | config reject | 018 |
| T19 | TTFM missing native fresh continuation | no parent entry | 019 |
| T20 | restart and later revision | immutable prior records, same decisions | 020,021 |
| T21 | first attempt stopped, new signal valid | reenter only with budget and one contract | 022 |
| T22 | mirror all prices/direction | symmetric experimental long logic | 001–014 |

Require >=90% eligibility/lifecycle branch coverage, parameterized and property tests, chronological replay parity/prefix invariance, calendar DST/holiday, missing release, partial data, order rejection, gap, roll, duplicate and restart stress. Verify no state transitions depend on unavailable observations. Integration tests cover calendar/market merge and risk orchestrator.

### 10.2 Source fixtures
Original timestamped transcript reviewed: [4:05](https://youtu.be/OW_4IeQmuqU?t=245) weekly bearish case; [10:17](https://youtu.be/OW_4IeQmuqU?t=617) plan; [12:33](https://youtu.be/OW_4IeQmuqU?t=753) example; [13:56](https://youtu.be/OW_4IeQmuqU?t=836) entry/stop/target; [15:12](https://youtu.be/OW_4IeQmuqU?t=912) intraday adaptation. Create point-in-time chart annotations independently, do not optimize to single illustrative week. Synthetic tests are not historical trades. Archive schedule revisions and actual releases known at time, not final corrected calendar.

### 10.3 Backtesting experiments
| ID | Factor | Comparison |
|---|---|---|
| E01 | baseline | unchanged Daily Sweep |
| E02 | thesis only | W1/D1 context vs no thesis, calendar context only |
| E03 | calendar only | strict post-event vs same SFP baseline |
| E04 | combined | thesis + calendar vs matched baselines |
| E05 | full plan | pre-event path/location on/off |
| E06 | timeframe | W1/D1/H1 vs W1/D1/M15 same replay/cutoff |
| E07 | intraday variant | D1/H4/M15 vs W1/D1/M15, native contracts |
| E08 | FVG association | 1/2/3/5 bars |
| E09 | invalidation | midpoint vs far edge, D1 vs W1 close |
| E10 | pre path | zone touch only vs excursion+touch |
| E11 | premature move | target-only vs 0.5/1/2 ATR |
| E12 | news window | pre/post 5/15/30/60 mins predefined |
| E13 | phase | pre vs post vs quiet matched sessions |
| E14 | news profile | front/mid/back, FOMC vs non-FOMC |
| E15 | SFP freshness | 1 vs 3 reclaim bars after gate |
| E16 | target | nearest known pool vs old weekly low/high vs fixed R |
| E17 | attempts | 1/2/3/4 fixed total risk |
| E18 | holding | intraday vs explicit multi-session source-style |
| E19 | calendar data | verified vs clearly labeled schedule proxy; lag sensitivity |
| E20 | robust execution | base/adverse costs/gaps, matched opportunity and shadow TTFM context |

Pre-register arms and one-variable ablations; avoid Cartesian sweep and survivor bias. Compare same event cohorts and opportunity IDs as appropriate, also report unconditional frequency, missed winners/losers, cumulative exposure, sample size and confidence intervals clustered by week. Report separate FOMC-only result vs broader calendar so benchmark not contaminated by different opportunity set. In source weekly extremum hypothesis, evaluate first high/low timestamps after week completion, never use as entry feature. Test chronological walk-forward with untouched holdout, realistic rolls, M1 gaps and news slippage; report net expectancy/R, PF, DD, Sharpe/Sortino with sampling, MAE/MFE, holding duration, fill/reject rates, capital time and event cohorts. Promotion to paper only after causal parity, sufficient sample, predeclared acceptable drawdown and robust positive holdout net expectancy; otherwise inconclusive. No live promotion.

## 11. Cost model
Gross P&L = d*(exit-entry)*pointValue*quantity. Net subtract actual dated commissions/fees; spread/slippage incorporated once in executable fill prices. Initial risk includes modeled entry-to-stop and costs, frozen at fill; net R = net / initial risk. News periods stress larger spreads, slippage and gap through stop; stop orders do not guarantee stop-price loss. Single-contract POC cannot partially exit; fixed total thesis risk caps attempts, no assumed safe leverage. Compare costs across regimes and holding profiles.

## 12. Non-goals
No claim of gold/futures profit, no exact weekly event calendar data or provider implementation, no new SFP detector, no replacement of TTFM or Daily Sweep, no live orders, no intrabar causal inference using OHLC alone. The video title is promotional, not a verified universal performance assertion.

## 13. References
- JadeCap, “The ONLY Trading Strategy You'll Ever Need,” premiered Nov 6, 2026. https://youtu.be/OW_4IeQmuqU. Complete timestamped transcript reviewed through 16:50. Summarized, not reproduced. No independent visual chart or P&L verification.
- JadeCap Daily Sweep prior video https://youtu.be/tFKOaF4HMcg; JadeCapDailySweepStrategy-Specification.md v0.1 and SwingFailurePatternComponent-Specification.md v0.1.
- MarketThesisComponent-Specification.md v0.1; EconomicCalendarComponent-Specification.md v0.1; TradingSessionComponent-Specification.md; Ttfm2027Strategy-SpecificationV0.7.md; JadeCapOutsideBarStrategy-Specification.md.
