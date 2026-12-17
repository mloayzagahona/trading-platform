# TTFM Asia Session Strategy — Specification

**Version:** 0.1 | **Status:** Proposed / research only | **Date:** 2026-12-10

## 1. Purpose and scope

Implement a selective Asia-session profile for MNQ and MGC using the existing Java/Spring Boot/TA4J TTFM engine. Support daily expansion through previously established hourly structure (Model A) or completed 4H reversal and 15M confirmation (Model B). Support overnight positions with broker-side protection. This is an additive specification; existing specifications and strategy defaults are not changed.

Source distinction: the two execution models, higher-timeframe context, protected swings and educational examples are reported in the preceding 15-section video analysis. All precise predicates, thresholds, schedules, state transitions and software contracts below are proposed engineering choices, not independently verified TTrades rules. No edge is established.

## 2. Model overview

| Feature | Model A | Model B |
|---|---|---|
| Bias | Daily | Daily |
| Structure | Previously confirmed 1H swing/CISD | Completed 4H C2, 15M CISD |
| Entry | Positional Open | Confirmed continuation |
| Stop | Hourly protected swing | 4H wick |
| Target | 2R baseline | 2R baseline |
| Trade-off | Earlier exposure | Additional confirmation, potentially missed expansion |

```mermaid
flowchart TD
 A[Exchange calendar and daily context] --> B{Eligible expansion?}
 B -->|No| X[Skip]
 B -->|Yes| C{Execution mode}
 C --> D[Prior hourly protected swing]
 C --> E[Completed 4H C2]
 D --> F[Positional Open]
 E --> G[15M POI and CISD]
 G --> H[Confirmed entry]
 F --> I[Shared risk and reservation]
 H --> I
 I --> J[Broker bracket and overnight management]
```

Expansion contexts: CONFIRMED_DAILY_EXPANSION, NEARBY_LIQUIDITY_OBJECTIVE, BOTH, NONE. Nearby liquidity alone is experimental and disabled; require directional objective known before decision, unconsumed, and sufficient net reward room. Monthly alignment is optional. A developing daily C2 is never a completed daily C2.

## 3. Configuration

```yaml
trading:
  strategies:
    ttfm-asia-session:
      enabled: false
      execution-mode: AUTO_SELECT
      instruments: [MNQ, MGC]
      session:
        timezone: America/New_York
        daily-open: '18:00'
        entry-start: '18:00'
        entry-end: '00:00'
        use-exchange-calendar: true
        allow-overnight: true
        allow-weekend: false
        four-hour-anchor: EXCHANGE_SESSION
      timeframes:
        bias: 1D
        positional-structure: 1H
        confirmed-setup: 4H
        confirmed-entry: 15M
        execution: 1M
      expansion:
        require-valid-context: true
        allow-confirmed-daily-expansion: true
        allow-nearby-liquidity-objective: false
        require-monthly-alignment: false
      positional:
        enabled: true
        entry-policy: POSITIONAL_OPEN
        require-daily-c2: true
        require-hourly-cisd: true
        require-prior-protected-swing: true
        max-swing-distance-atr: 0.50
        atr-period: 14
        max-entry-window-base-bars: 2
        max-chase-ticks: 2
      confirmed:
        enabled: true
        require-four-hour-c2: true
        require-fifteen-minute-cisd: true
        require-protected-swing: true
        entry-policy: CISD_CONFIRMATION
        poi-policy: STRICT_PRIORITY
      reversal:
        enabled: true
        allow-positional-entry: false
        require-hourly-cisd: true
        require-four-hour-c2: true
        smt-mode: REQUIRED
        psp-mode: CONTEXT_ONLY
      risk:
        positional-stop: HOURLY_PROTECTED_SWING
        confirmed-stop: FOUR_HOUR_WICK
        stop-buffer-ticks: 1
        target-mode: FIXED_R
        target-r: 2.0
        minimum-net-reward-risk: 1.5
        max-trades-per-session: 1
      management:
        use-bracket-orders: true
        trailing-stop-enabled: false
        breakeven-enabled: false
        max-holding-hours: 16
        flatten-before-maintenance: true
      integration:
        fractal-model: true
        protected-swing: true
        positional-entry: true
        point-of-interest: true
        smt-divergence: true
        psp-divergence: false
```

Validate positive thresholds, compatible timeframe nesting, valid calendar, nonempty instruments, risk limits supplied by portfolio configuration, and enabled dependencies before activation. PSP context-only has no effect while its integration is disabled. Required SMT with unavailable evidence fails closed. AUTO_SELECT requires both paths enabled or explicitly rejects configuration. Session end is exclusive. Alternative windows 20:00–00:00 and 18:00–02:00 are research variants; the former excludes opening entries unless a separate opening window is explicitly allowed (not baseline).

## 4. Definitions

- Trading date: exchange-assigned date, not local civil date. Session start and end resolved using ZoneId and actual instrument calendar; 18:00 ET is a proposed normal daily boundary, not a universal exchange guarantee.
- C2 bullish: L2 < L1 and C2 close > L1; bearish: H2 > H1 and C2 close < H1. Delegate to existing Fractal Model, including its configured closure rules; these shorthand predicates are not replacements.
- C3 expansion: current candle following confirmed C2 in the intended direction. Distinguish this forecast from the existing formal C3 closure event; do not require a future C3 close to enter its expansion.
- Day profiles: CANDLE_THREE_EXPANSION, CANDLE_TWO_REVERSAL (developing), CONTINUATION, UNCLASSIFIED. Classify from available information only; freeze decision-time label. Developing reversal requires a previously available directional thesis and confirmed intraday evidence, not a future daily close.
- Protected swing and CISD: use existing component events, direction, parent IDs, availability and invalidation. POI hierarchy FVG → swing → CISD retest is delegated to the existing selector. SMT compares structural extremes; PSP compares synchronized candle bodies. Neither overrides bias.
- Swing proximity: D_ATR = abs(open − swing)/ATR_1H; D_range = abs(open − swing)/(H_C2 − L_C2). ATR uses completed hourly bars only, proposed Wilder 14; reject zero/missing denominator. Test ATR thresholds 0.25, 0.50, 0.75, 1.00. Require swing on protective side of opening price and existing Positional Entry EQ/structural eligibility.
- Availability: max of all required source availability timestamps, including parent, reference markets and calendar state. Scheduled bar end is not necessarily availability.

## 5. Stage requirements

### 5.1 Session and daily context

Resolve session window against actual exchange calendar, holidays, DST and maintenance. Anchor 4H aggregation to session start in baseline; compare 18–22, 16–20 and 20–00 chart grids in research. Do not manufacture bars across closed periods; reject incomplete 4H bars unless explicitly configured and tested. At 18:00 the previous daily candle may not yet be available; wait for data, never assume its final OHLC. Use 1M or finer execution data. Reject stale, missing or conflicting required data.

### 5.2 Model A: Positional Entry

1. Require confirmed previous daily C2 and aligned hourly CISD and protected swing available before the opening decision; swing must have formed in prior daily context and remain valid. Reuse Positional Entry eligibility including EQ alignment; proximity is an additional Asia filter.
2. Obtain actual opening observation, calculate proximity and validate target room. Opening price is not an assumed executable fill. If any required observation arrives too late, expire this path.
3. Submit POSITIONAL_OPEN intent within two base bars of daily open, subject to two-tick chase limit and existing policy. For bar-only simulation use first eligible next-bar open strictly after decision; never fill retrospectively at daily open. Cancel unfilled order at window end.
4. Stop below bullish hourly protected low or above bearish protected high, one tick buffer; round outward. Fixed 2R gross target from actual fill, subject to net reward/risk and liquidity room. Revalidate on fill; if risk exceeds approved limits use configured emergency handling, not retrospective rejection.

### 5.3 Model B: 4H/15M confirmation

Require aligned daily context and hourly CISD, then a completed 4H C2 available after session start. Baseline requires the 4H candle to start at or after daily open; alternative chart alignment may include a prior-session portion only as a labeled experiment. Freeze 4H wick and closure ID. After closure availability, select eligible 15M POI using existing hierarchy; require interaction and subsequent aligned 15M CISD/protected swing confirmation. Same-bar touch and confirmation require ordered finer data or conservative next-bar confirmation. Do not retrospectively use a 15M event preceding the 4H decision as a new trigger. Entry intent uses existing CISD continuation policy; next eligible base-bar open in bar-only replay. Stop beyond 4H wick plus one tick; 15M swing stop is an alternative experiment. Expire if parent invalidates, objective consumed, or session ends.

### 5.4 Reversal and continuation

| Requirement | Confirmed expansion | Developing reversal |
|---|---|---|
| Daily directional thesis | Required | Required, causal |
| Hourly CISD | Required | Required |
| Positional | Eligible if prior C2/swing | Disabled |
| 4H C2 / 15M CISD | Model B | Required |
| SMT | Context only | Required baseline proposal |
| PSP | Optional context | Optional context |

Reversal SMT must attach to the relevant structural event and be available before entry. Unknown is not a match. Monthly context is optional. Nearby-liquidity context requires a known objective and minimum net room; its exact source rules are unresolved.

### 5.5 Risk and overnight execution

Reserve one trade per instrument/trading session across both paths; additionally enforce shared portfolio exposure and parent deduplication across strategy profiles. Count a partially filled entry as a trade. No fallback after any fill. Use atomic reservation and idempotent client order IDs. Submit broker-supported bracket/OCA protection, verify acknowledgments and quantities; reconcile partial fills and cancellations. If protection rejected or missing, block new orders, alert and execute configured emergency flatten/reprotect procedure. Do not assume a transmitted order is acknowledged. On restart reconcile broker positions, executions and open orders before resuming. Handle disconnect, stale market data, duplicate events and broker rejection. Stops can gap; overnight holding is not risk-free. No new entry at/after session end; existing trades may carry into London/New York subject to 16h limit, maintenance and weekend restrictions. Exit at earliest applicable deadline, allowing configurable pre-close buffer; if market closed, record inability to exit and execute when permitted. Broker-side protection remains active during application outages.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> WAITING_FOR_SESSION
 WAITING_FOR_SESSION --> DAILY_CONTEXT_VALIDATED
 DAILY_CONTEXT_VALIDATED --> EVALUATING_EXECUTION_MODE
 EVALUATING_EXECUTION_MODE --> POSITIONAL_ARMED
 EVALUATING_EXECUTION_MODE --> WAITING_FOR_4H_CLOSURE
 POSITIONAL_ARMED --> WAITING_FOR_4H_CLOSURE: ineligible or missed, AUTO only
 WAITING_FOR_4H_CLOSURE --> WAITING_FOR_15M_CONFIRMATION
 POSITIONAL_ARMED --> ENTRY_INTENT_CREATED
 WAITING_FOR_15M_CONFIRMATION --> ENTRY_INTENT_CREATED
 ENTRY_INTENT_CREATED --> ORDER_PENDING
 ORDER_PENDING --> CANCEL_PENDING
 CANCEL_PENDING --> WAITING_FOR_4H_CLOSURE: confirmed zero fill, AUTO only
 ORDER_PENDING --> IN_TRADE: any fill
 CANCEL_PENDING --> IN_TRADE: racing fill
 IN_TRADE --> EXIT_PENDING
 EXIT_PENDING --> COMPLETED: broker flat
 WAITING_FOR_4H_CLOSURE --> EXPIRED
 WAITING_FOR_15M_CONFIRMATION --> EXPIRED
 POSITIONAL_ARMED --> EXPIRED
 COMPLETED --> [*]
 EXPIRED --> [*]
```

Invalid context → SKIPPED; invalidated parent or expired window → cancel active entry and wait for terminal broker state; never release reservation on cancel request alone. ORDER_PENDING may become REJECTED only after reconciliation; AUTO fallback requires zero cumulative fills, no live order, valid parent and remaining session time. A racing fill transitions to IN_TRADE even after expiry; protect or flatten according to risk policy. IN_TRADE handles partial fills, protection failures and recovery; EXIT_PENDING is not flat until broker confirms. Deterministic event ordering uses availability time, source sequence and stable event ID; process fills before releasing reservations. No same-parent concurrent paths. Persist transitions and reasons for replay.

## 7. Implementation outline (Java / Spring Boot / TA4J)

```java
public enum AsiaExecutionMode {
    POSITIONAL_ONLY, FOUR_HOUR_FIFTEEN_MINUTE_ONLY, AUTO_SELECT
}
public enum AsiaExpansionContext {
    CONFIRMED_DAILY_EXPANSION, NEARBY_LIQUIDITY_OBJECTIVE, BOTH, NONE
}
public enum AsiaDayProfile {
    CANDLE_THREE_EXPANSION, CANDLE_TWO_REVERSAL, CONTINUATION, UNCLASSIFIED
}
public record AsiaSetup(
    String setupId, String instrument, String parentFractalModelId,
    Direction direction, AsiaDayProfile dayProfile,
    AsiaExpansionContext expansionContext, AsiaExecutionMode executionMode,
    LocalDate tradingDate, BigDecimal dailyOpen,
    Optional<ProtectedSwing> protectedSwing,
    Optional<PointOfInterest> pointOfInterest,
    Optional<SmtDivergenceEvent> smt, Optional<PspEvent> psp,
    Instant confirmedAt, Instant availableAt, Instant entryWindowEnd) {}
public interface AsiaExecutionSelector {
    Optional<EntryIntent> evaluate(AsiaSetup setup,
        MultiTimeframeContext context, Instant evaluationTime);
}
public interface AsiaSessionCalendar {
    Optional<SessionWindow> resolve(String instrument, LocalDate tradingDate);
}
public record SessionWindow(Instant dailyOpen, Instant entryStart,
    Instant entryEnd, Instant forcedExitDeadline) {}
```

Contracts are illustrative and uncompiled; reuse actual existing domain types. Immutable setup snapshots, separate mutable lifecycle projection, deterministic ID from strategy/profile, contract, trading date and parent event. Selector is pure and returns intent, not an order. Use Spring configuration properties with validation; inject Clock, calendar, risk and execution ports. TA4J BarSeries for daily, 4H, 1H, 15M and 1M; decimal-backed Num and BigDecimal for prices, ticks, costs and sizing. Never align cross-market series by index; reuse SMT/PSP synchronizer with canonical intervals and availability. Query only completed bars as of evaluation time; avoid future-filled indicators and mutable latest-bar access.

| Component | Responsibility |
|---|---|
| TtfmAsiaSessionStrategy | Orchestration |
| AsiaSessionCalendar | Exchange windows |
| AsiaExpansionContextEvaluator | Context eligibility |
| AsiaDayProfileResolver | Causal profile classification |
| AsiaPositionalEligibilityRule | Prior swing and opening eligibility |
| AsiaFourHourConfirmationRule | Completed 4H closure |
| AsiaExecutionSelector | Model choice |
| AsiaLifecycleEngine | Reservation and transitions |
| OvernightRiskPolicy | Exposure and deadlines |
| AsiaMetricsPublisher | Observability |

```mermaid
flowchart TD
 M[Daily / 4H / 1H / 15M / 1M BarSeries] --> C[Calendar and context evaluator]
 C --> S[Asia execution selector]
 S --> P[Existing Positional Entry]
 S --> F[Existing Fractal / POI / CISD]
 P --> R[Portfolio risk and reservation]
 F --> R
 X[Shared SMT / PSP synchronization] --> S
 R --> E[Backtest or IBKR execution port]
 E --> O[Overnight reconciliation and protection]
```

Micrometer: `trading.asia.session.evaluated`, `.session.skipped`, `.expansion.detected`, `.positional.eligible`, `.positional.missed`, `.fourhour.confirmed`, `.fallback.selected`, `.entry.created`, `.position.overnight`, `.position.duration`, `.bracket.failure`, `.execution.slippage`, `.setup.expired`. Bounded tags instrument, mode, profile, session, rejection reason; no setup IDs. Structured logs and persisted event trace for reconciliation.

## 8. Relationship to TTFM and existing specifications

| Component / strategy | Integration contract |
|---|---|
| Fractal Model / TTFM 2026 and 2027 | Existing bias and closure semantics; no changes |
| Protected Swing | Prior hourly swing or new 15M structure; parent invalidation |
| Point of Interest | Shared FVG/swing/CISD selection and lifecycle |
| SMT | Shared cross-market evidence; required in proposed reversal profile |
| PSP | Optional context, disabled initially |
| Positional Entry | Existing POSITIONAL_OPEN, no midpoint substitution or extra intraday retracement |
| Scalping | Shared data and execution; 1H/15M/1M unchanged |
| Daily Expansion | Shared daily bias, 1H/5M or 4H/15M; matched comparison |
| Weekly Expansion | Optional weekly/monthly context; 1W/1D/1H unchanged |
| JadeCap Outside Bar | Independent strategy, shared risk only; no forced TTFM filters |

```text
strategies/ttfm/{daily,scalping,weekly,asia}/
strategies/jadecap/
components/{fractal,protectedswing,poi,positional,session}/
components/crossmarket/{smt,psp,synchronization}/
components/risk/overnight/
```

All profiles share portfolio reservation, costs and execution. Prevent double-counting Asia and Daily trades on the same parent unless a separately approved portfolio policy permits it. Asia-specific overnight permission must not alter other profiles' holding rules.

## 9. Decisions and open items

| Decision | Status |
|---|---|
| Separate profile, shared engine | Proposed baseline |
| 18:00–00:00 ET and session-anchored 4H | Research default; verify chart alignment |
| ATR14 proximity 0.50 | Proposed, not source-defined |
| Confirmed path requires post-4H 15M confirmation | Conservative causal refinement |
| Developing reversal SMT required | Research filter, not verified universal rule |
| Fixed 2R gross, minimum 1.5 net reward/risk | Proposed |
| 16h holding, no weekend, flatten before maintenance | Proposed; actual deadlines calendar-driven |
| Nearby liquidity context | Disabled until formal rules validated |
| PSP and monthly alignment | Experimental |
| Broker order recovery and protection | Must validate in paper environment |

Implementation milestones M1 calendar/4H aggregation; M2 expansion eligibility; M3 positional; M4 confirmed; M5 auto selection; M6 overnight risk; M7 POI/SMT; M8 MNQ/MGC backtests; M9 PSP/monthly research; M10 paper trading and recovery. Source ambiguities include exact Asia hours, proximity threshold, chart 4H alignment, reversal-day prerequisites and liquidity-only eligibility. No existing specification is edited to resolve these ambiguities.

## 10. Test and validation plan

### 10.1 All 20 experiments

| ID | Experiment |
|---|---|
| A | Existing TTFM Daily baseline |
| B | Asia Positional Entry only |
| C | Asia 4H/15M only |
| D | Automatic execution selection |
| E | D + hourly swing proximity filter |
| F | D + POI hierarchy |
| G | D + SMT confirmation |
| H | D + PSP confirmation |
| I | D + SMT and PSP |
| J | Developing C2 reversal setups only |
| K | Confirmed C3 expansion setups only |
| L | Monthly directional alignment |
| M | 4H wick versus 15M protected swing stop |
| N | 1R, 2R, 3R and liquidity targets |
| O | Alternative Asia entry windows |
| P | Overnight versus session-end exits |
| Q | MNQ versus MGC |
| R | Alternative 4H candle alignments |
| S | Nearby-liquidity expansion context |
| T | Transaction cost and slippage stress test |

For clean ablations define D as auto-selection with proximity/POI/cross-market filters disabled where structurally permissible; E–I add named filters independently. Mandatory structural confirmation remains. This research control differs from the proposed deployment YAML, which enables proximity and POI and requires reversal SMT. Record effective configuration per run. Compare reversal SMT-required separately from context-only. Match parent setups, instruments, dates, data and execution assumptions; report rejected/missed opportunities and aggregate portfolio returns. No random train/test split across overlapping trades; use chronological walk-forward, purge overlapping holding periods, hold out final test period, report dependence-aware block-bootstrap intervals and multiple-testing sensitivity.

### 10.2 Illustrative results (not empirical)

| Model | Trades | Wins | Losses | Gross R | Net R at 0.05R cost |
|---|---:|---:|---:|---:|---:|
| Positional | 120 | 48 | 72 | 24 | 18 |
| 4H/15M | 90 | 45 | 45 | 45 | 40.5 |
| Auto-select | 180 | 85 | 95 | 75 | 66 |

Gross expectancy respectively 0.20, 0.50, 0.4167R. Net expectancy 0.15, 0.45, 0.3667R. These are independent hypothetical scenarios, not a proven union of trades. At 0.05R cost, 2R/1R break-even win rate is 35%. Sample planning n=ceil((1.96×1.5/epsilon)^2): 217, 865, 3458 for precision ±0.20, ±0.10, ±0.05R; dependence may increase requirements.

### 10.3 Fixtures and acceptance

- Example 1 (02:50): Canadian dollar futures, monthly bullish reversal, daily FVG/reversal, hourly protected swing near open, positional long and 2R objective. Qualitative fixture, not verified fills.
- Example 2 (05:06): bearish daily reversal, positional not eligible, 4H closure, 15M FVG/protected swing, short with 4H wick stop and 2R objective.
- Example 3 (08:37): developing daily C2, SMT, 4H confirmation and 15M continuation. Assert no use of future daily close.
- Unit tests: bullish/bearish mirrors, C2 equality boundaries delegated, ATR zero/missing, proximity boundary, stale parent, consumed objective, late daily data, missing SMT, PSP disabled, exact session end, DST transitions, holidays, 4H anchor and incomplete bars, delayed cross-market data.
- Integration tests: deterministic replay, next-open fills, same-bar stop/target conservative stop-first unless finer ordered data, gap-through stop at worse executable price, limit touch not guaranteed fill, slippage, partial fills, cancel/fill race, duplicate messages, rejected bracket, restart reconciliation, maintenance/weekend deadlines, cross-strategy reservation.
- Proposed coverage gate: >=90% branch coverage of eligibility/lifecycle/risk logic; all safety invariants tested. Paper gate: zero unresolved position/order mismatches, zero unprotected positions left unmanaged, no duplicate entries, successful outage/restart drills and predeclared out-of-sample economic/risk thresholds approved before live use.

Metrics: eligible/skipped sessions, positional eligibility, confirmed entry and fallback rates, daily high/low formation time (post-trade diagnostic only), entry-to-expansion latency, holding duration, London carryover, overnight slippage, missed expansion, net expectancy, MAE/MFE, drawdown, exposure and bracket failures. Compare against baseline after costs, not just win rate.

## 11. Cost model

| Instrument | Tick size | Tick value | Point value |
|---|---:|---:|---:|
| MNQ | 0.25 | $0.50 | $2 |
| MGC | 0.10 | $1.00 | $10 |

Use actual contract metadata at runtime; table is reference only. RiskUSD = abs(entry−stop)/tickSize × tickValue × quantity. CostR = roundTripCostUSD/RiskUSD. E_net = p×avgWinR − (1−p)×avgLossR − CostR. Net reward/risk = (grossTargetUSD−winningCosts)/(grossStopUSD+losingCosts). Avoid double counting spread/slippage if already embedded in simulated fills. Include IBKR commissions, exchange fees, spread, slippage, overnight liquidity, gap risk and contract rollover; stress by session and order type. BigDecimal, explicit rounding, integer contracts, reject zero risk and invalid tick prices. Size by approved portfolio budget including estimated costs and margin; no forced minimum quantity if risk budget insufficient.

Example MNQ long 20000, stop 19970, 2 contracts: risk $120, 2R target 20060, gross profit $240. At illustrative $2 round trip per contract: net win $236, net loss $124, net reward/risk 1.9032, break-even 34.44%. Actual stop loss can exceed this estimate. Cost quote is hypothetical, not IBKR pricing. For liquidity targets require target room after costs; never tighten structural stop merely to meet ratio.

## 12. Non-goals

No new Fractal Model, CISD, POI, SMT, PSP or Protected Swing detection algorithm; no modification of existing specs; no standalone Asia range breakout or assumed universal session schedule; no discretionary hindsight classification, future daily closure, guaranteed opening fill, guaranteed stop execution, or claimed profitable edge. No live trading activation, compiled code, or broker certification in this document. London/New York profiles are future extensions, not implemented here.

## 13. Source references

Primary video: [How to Trade Asia Using TTrades Fractal Model](https://www.youtube.com/watch?v=BgVkJf0kMo4), reported August 15, 2026, 11:20.

| Chapter | Link |
|---|---|
| Introduction | [00:00](https://youtu.be/BgVkJf0kMo4?t=0) |
| PDF explanation | [00:26](https://youtu.be/BgVkJf0kMo4?t=26) |
| Example 1 | [02:50](https://youtu.be/BgVkJf0kMo4?t=170) |
| Example 2 | [05:06](https://youtu.be/BgVkJf0kMo4?t=306) |
| Example 3 | [08:37](https://youtu.be/BgVkJf0kMo4?t=517) |
| Conclusion | [10:58](https://youtu.be/BgVkJf0kMo4?t=658) |

Basis: preceding complete 15-section Asia analysis, which reported inspection of official written lesson, official 10-page Asia Entries presentation text, video metadata and secondary machine-translated timestamped transcript. Exact lesson/PDF/transcript URLs were not recoverable from the visible analysis; no guessed URLs are supplied. Original stream and every chart were not directly inspected. Examples and diagrams are conceptual, not original screenshots or verified historical fills. This specification does not independently reverify those sources.

Traceability: analysis §§1–5 → specification §§2,4,5; §6 → §§3–5; §7 → §§5,11; §8 → §10; §9 → §8; §§10–11 → §§3,7; §12 → §6; §13 → §§10,11; §14 → §§7,8; §15 → §§9,12; source references → §13.
