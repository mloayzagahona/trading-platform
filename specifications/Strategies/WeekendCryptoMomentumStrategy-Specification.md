# Weekend Crypto Momentum Strategy – Specification

Draft v0.1 · December 11, 2026 · Java / Spring Boot / TA4J / Maven

Status: proposed research profile; not approved for live trading. Companion to TTFM 2027 v0.7 and Strategy Orchestrator v0.1; does not supersede any existing specification. MUST denotes normative implementation requirements; STATED denotes source rules; SECONDARY denotes the author's website claims; DESIGN denotes proposed engineering choices. No backtests or implementation compilation have been performed.

Sources: Lewis Jackson, [original video](https://www.youtube.com/watch?v=ULfzDlCh8tg), English transcript inspected 00:00–18:31; [official Weekend Bot page](https://lewiswjackson.com/investing/weekend-bot), accessed December 11, 2026.

## 1. Purpose and scope

Implement WEEKEND_CRYPTO_MOMENTUM as an independent long-only, multi-asset crypto research strategy within the shared TTFM platform. Use calendar seasonality, daily momentum and fixed-universe capital allocation. Initial target is spot crypto; no leverage, shorting, intraday scalping or futures conversion. Reuse existing data, orchestration, risk, audit and execution contracts without changing existing profiles. Backtest and paper modes only. The original 19-symbol list is not verified; never manufacture it. A substitute universe MUST be explicitly labelled a variant, not source replication.

## 2. Model overview and source traceability

| ID | Rule / evidence | Source |
|---|---|---|
| R01 | Thursday long entry; Sunday liquidation | 02:44–02:52 |
| R02 | Selected 19 coins | 03:18–03:43 |
| R03 | Daily close above average of 20 closes qualifies; otherwise no entry | 03:43–04:05; 12:31–12:47 |
| R04 | One equal capital pot per universe asset; inactive pots stay cash | 04:35–05:19 |
| R05 | Never redistribute inactive pots in original strategy | 07:00–08:35 |
| R06 | No qualifying asset means no trade | 08:35–08:43 |
| R07 | Alternative days, lookbacks and universe sizes are research variants | 13:52–14:54 |
| R08 | Five-year backtest used daily Yahoo Finance closes and 12 bps per side | Official page |
| R09 | No source stop-loss, take-profit, leverage or short rule verified | Transcript limitation |

```mermaid
flowchart TD
 A[Thursday evaluation] --> B[Point-in-time universe and finalized daily bars]
 B --> C{Data and calendar valid?}
 C -- No --> Z[Reject and audit]
 C -- Yes --> D[Evaluate each asset against SMA20]
 D --> E[One fixed allocation per qualifying asset]
 E --> F{Qualifiers exist?}
 F -- No --> G[Stay in cash]
 F -- Yes --> H[Atomic risk reservation and causal buy orders]
 H --> I[Hold; monitor order and account state]
 I --> J[Sunday timed liquidation]
 J --> K[Reconcile and reset]
 G --> K
```

Conceptual qualifying case: previous 20 closes average 100; latest confirmed close 105; Thursday entry permitted, subject to risk and liquidity. Nonqualifying: close 98 or exactly 100; no entry and no short. These are synthetic examples, not video chart values.

## 3. Configuration

All operational defaults are DESIGN; source rule values are labelled in comments. Immutable configuration and data hashes per run. Reject invalid or unresolved required settings at startup; no silent fallback.

```yaml
strategy:
  profile: WEEKEND_CRYPTO_MOMENTUM
  version: '0.1'
  enabled: false
  mode: PAPER
  market: CRYPTO_SPOT
  direction: LONG_ONLY
  universe:
    expected-size: 19 # STATED
    symbols: [] # unresolved; explicit verified list required for replication
    membership: FIXED_AS_OF_RESEARCH_START
    quote-currency: USD
  timeframe: 1D
  calendar:
    zone: UTC
    entry-day: THURSDAY
    entry-time: null # required explicit operational decision
    exit-day: SUNDAY
    exit-time: null # required explicit operational decision
    entry-grace-seconds: 300
  momentum:
    type: SMA
    period: 20
    reference: EXCLUDE_SIGNAL_CLOSE
    threshold: '0'
  allocation:
    policy: FIXED_UNIVERSE
    pot-accounting: WEEKLY_EQUAL_RESET
    redistribute-unused-capital: false
    leverage: false
  risk:
    stop-loss-enabled: false
    take-profit-enabled: false
    max-position-fraction: '0.05263157894736842105263157894736842'
    live-enabled: false
  execution:
    fill-policy: NEXT_EXECUTABLE_EVENT
    missing-data-policy: FAIL_CLOSED_AFFECTED_ASSET
    fee-bps-per-side: 12 # SECONDARY
    slippage-bps-per-side: 5 # DESIGN
    allow-lookahead: false
  audit: {enabled: true, persistence: POSTGRESQL}
  observability: {micrometer-enabled: true}
```

UTC, prior-close comparison, weekly reset, grace window and slippage are operational hypotheses, not verified source rules. Risk cap derives from 1/N, not rounded configuration independently. Schedule MUST provide actual entry instant on Thursday and exit instant on Sunday; a Thursday end-of-day signal first available Friday cannot be treated as Thursday execution. Compare legacy daily-close research replication separately and label any unrealistic close-fill assumptions. Use the latest finalized close observable before the configured entry instant. Exit schedule is independent of bar availability.

## 4. Definitions and formal rules

Let U be a versioned universe, N=|U|, V be strategy-sleeve equity at the weekly decision watermark, C_i,t the latest observable finalized close of asset i, and M_i,t = sum(C_i,t-j, j=1..20)/20. Baseline compares the signal close against 20 preceding closes (21 contiguous daily closes required). Eligibility is e_i=1 if C_i,t > M_i,t and all mandatory evidence valid; otherwise e_i=0. Missing evidence produces UNAVAILABLE, not negative momentum.

Exact comparison: 20*C_i,t > sum(previous 20 closes). Equality fails. Alternative inclusive SMA and EMA are research-only. Strictly positive closes, correct asset identity, chronological contiguous intervals and finalized bars required. Every datum carries event time and availableAt <= decisionTime; corrections cannot change already emitted live decisions.

K=sum(e_i), breadth B=K/N, allocation A_i=e_i*V/N, intended gross exposure K/N. Cash reserve V*(1-K/N) before fees and rounding. Budget includes entry fees; order size floors to exchange step; never redistribute rounding residuals or rejected pots. Modified allocation V/K with K>0 is a separate research profile only. Independent pot compounding is also separate: each pot carries its own equity between weeks.

Example with V=$500: N=19, K=2 → original gross allocation $52.63 total, about $26.32 each, $447.37 cash; modified policy invests $500, $250 each (9.5x concentration). All displayed values rounded, actual computations decimal.

For fee rates f_b and f_s, gross reference prices P_b and P_s, net return r=P_s*(1-f_s)/(P_b*(1+f_b))-1. Weekly reset return R=sum(e_i*r_i)/N, V_next=V*(1+R) in idealized fully filled case; ledger accounting is authoritative with partial fills, fees, rounding and stale prices. Break-even price increase with 12 bps per side ≈0.2403% excluding slippage.

## 5. Stage requirements

1. Resolve immutable universe snapshot and quote currency; reject duplicates, absent metadata or unverified original membership for replication.
2. On Thursday entry watermark, freeze sleeve equity and synchronized evidence; evaluate only finalized bars as-of timestamp. Missing/stale assets retain their pots in cash; do not shrink denominator. Record breadth with valid and unavailable counts separately.
3. Create immutable portfolio allocation plan; reserve funds atomically via existing portfolio-risk service. If shared capital insufficient, reject or apply predeclared proportional cap; preserve unused pots and audit. No borrowing.
4. Submit idempotent long-only intents via orchestrator, using next executable event after decision. Do not fill at a price already used to establish signal. Expire unfilled entries after configured grace. No midweek replacement entries.
5. Hold actual filled inventory until Sunday schedule; adverse price changes alone do not trigger baseline discretionary exits. Emergency global kill switch remains authoritative and any intervention labels run as deviating from original.
6. At exit cancel outstanding entries, sell actual reconciled inventory; partial/rejected exits remain open and trigger reconciliation and retry under bounded operational policy. Never report flat until confirmed. No new weekly entry while unresolved prior inventory exists.
7. Persist complete allocation, decision, order and ledger evidence. Restart from checkpoint with exchange/account reconciliation; unknown acknowledgements cannot be retried blindly.

Reason codes: NOT_ENTRY_WINDOW, MISSING_BAR, STALE_BAR, INSUFFICIENT_HISTORY, INVALID_UNIVERSE, BELOW_OR_EQUAL_SMA, NO_QUALIFIERS, MIN_NOTIONAL, RISK_REJECTED, DUPLICATE_INTENT, EXPIRED_ENTRY, EXIT_PENDING, RECONCILIATION_REQUIRED, KILL_SWITCH.

## 6. State machine

```mermaid
stateDiagram-v2
 WAITING --> EVALUATING: Thursday watermark
 EVALUATING --> CASH: no qualifiers or invalid evidence
 EVALUATING --> ENTRY_PENDING: approved plan
 ENTRY_PENDING --> HOLDING: confirmed fills
 ENTRY_PENDING --> CASH: confirmed no fills
 ENTRY_PENDING --> RECONCILE: unknown or late fill
 HOLDING --> EXIT_PENDING: Sunday schedule
 EXIT_PENDING --> RECONCILE: partial or uncertain exit
 RECONCILE --> EXIT_PENDING: remaining exposure due
 RECONCILE --> HOLDING: verified fills before exit
 RECONCILE --> CLOSED: confirmed flat
 EXIT_PENDING --> CLOSED: confirmed flat
 CASH --> WAITING: next cycle
 CLOSED --> WAITING: next cycle
```

Partition state by strategy sleeve and week ID; retain per-asset order lifecycle separately. Every transition journaled with deterministic sequence, causal timestamps, config/data/calendar revision, reason and stable evidence IDs. Terminal states require actual confirmed account state.

## 7. Implementation outline (Java 25 / Spring Boot / TA4J)

Use project-approved Spring Boot and TA4J versions; no dependency upgrades implied. Maven module proposed: trading-strategy-weekend-crypto-momentum. Pure domain logic independent of Spring; configuration binding/validation, calendar, TA4J data adapter and execution port are application adapters. Reuse existing types after checking repository; illustrative contracts below are not a second domain model.

```java
public interface PortfolioAllocationPolicy {
    BigDecimal capitalPerAsset(BigDecimal equity, int universeSize, int qualified);
}
public final class FixedUniverseAllocationPolicy
        implements PortfolioAllocationPolicy {
    public BigDecimal capitalPerAsset(BigDecimal equity, int n, int k) {
        if (equity.signum() < 0 || n <= 0 || k < 0 || k > n)
            throw new IllegalArgumentException("Invalid allocation");
        return k == 0 ? BigDecimal.ZERO :
            equity.divide(BigDecimal.valueOf(n), MathContext.DECIMAL128);
    }
}
public final class MomentumFilter {
    public boolean qualifies(BigDecimal close, List<BigDecimal> prior) {
        if (close.signum() <= 0 || prior.size() != 20 ||
            prior.stream().anyMatch(p -> p.signum() <= 0)) return false;
        BigDecimal sum = prior.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return close.multiply(BigDecimal.valueOf(20)).compareTo(sum) > 0;
    }
}
```

Split public types into files. Upstream validation distinguishes unavailable from nonqualifying before calling predicate. TA4J decimal-backed Num factory; for exclusive SMA use indicator at previous finalized index, not current index; compare against independent BigDecimal oracle. Existing shared fill simulator handles portfolio orders, not independent TA4J trading records with duplicated capital. Use Instant and immutable event IDs; BigDecimal DECIMAL128, no double conversion, quantity rounded down and fee budget reserved before order. Use injected clock, not wall clock, for historical replay.

Recommended packages: strategy.weekend, shared.indicator, shared.calendar, shared.universe, portfolio.allocation, backtest.portfolio, execution.adapter. Strategy emits batch allocation intent referencing evidence; orchestrator adapter preserves timed exit and no-stop semantics without fabricating stop/target. Existing futures-centric intent requiring stop/target MUST be extended by a discriminated intent type or dedicated adapter after interface review; no weakening existing protected-stop profiles.

## 8. Relationship to TTFM and existing specifications

| Component | Contract |
|---|---|
| Strategy Orchestrator v0.1 | Normalize portfolio batch intent; atomic reservation; no global priority changes |
| Market Regime v0.1 | Optional experimental filter only; default off |
| Protected Swing / SMT | Not required; no dependency |
| TTFM 2027 / Scalping | Independent profiles, shared infrastructure only |
| TradingCalendar | Reusable 24/7 market schedule; do not change futures session calendars |
| MomentumFilter | Shared indicator primitive |
| MarketBreadthComponent | Reusable as-of ratio with separate missing count |
| PortfolioAllocationPolicy | Reusable fixed-universe and experimental active-universe policies |
| PortfolioBacktestEngine | Synchronized cross-asset ledger and deterministic event sequencing |

No circular dependencies; existing execution/risk ports own funds, reconciliation and exchange I/O. Unknown regime cannot pass required experimental filter. If adapter cannot represent a time-based exit and unprotected spot exposure safely, fail startup rather than invent a structural stop.

## 9. Decisions and open items

- Obtain verified original 19 symbols (BAT mentioned tentatively at 07:32, other symbols not enumerated). Author prompt gated by name/email; no personal data submitted.
- Resolve execution timezone, exact Thursday/Sunday times and inclusive/exclusive SMA convention.
- Resolve independently compounding pots versus weekly equal reset; test both.
- Verify historical benchmark period, instrument availability, quote conversion, delistings and fee schedules.
- Confirm venue supports each asset and minimum sizes; no venue selected or connected.
- Verify repository interfaces and pinned TA4J/Spring versions before implementation.
- No live activation without separate authorization, independent validation, paper trading and risk acceptance.

## 10. Test and validation plan

### 10.1 Unit and integration tests

JUnit 5 parameterized tests: strict equality rejection; 20 versus 21 closes; known SMA fixture; decimal precision; missing/duplicate/stale candles; UTC and alternate timezone day boundaries; entry after finalized signal; entry expiry; Sunday exit independent of stale daily data; universe missing asset retains denominator; K=0,1,2,19; no redistribution; fees included in allocation; min notional; quantity rounding; no negative balances; deterministic order tie; shared risk rejection; duplicate delivery; concurrent atomic reservation; partial fill; uncertain acknowledgement; cancellation/fill race; late fill; remaining Sunday inventory; restart reconciliation; kill switch; no live execution in research mode.

Property tests: prefix invariance, same input/config produces identical outputs, gross budget never exceeds approved equity, no unqualified order, no duplicate weekly entry, no future data. TA4J adapter parity against BigDecimal oracle. Spring configuration validation and disabled-profile zero-impact regression for existing strategies. Testcontainers PostgreSQL/TimescaleDB where available; simulated exchange adapter. Target >=80% core coverage and >=90% critical risk/boundary branches. Batch vs incremental replay parity mandatory.

### 10.2 Backtesting experiments (not executed)

Freeze baseline and compare one change at a time with identical data, fees, execution model and capital. Diagnostic unsafe variants remain offline.

| ID | Factor | Comparison |
|---|---|---|
| BT01 | Baseline | 19, Thursday–Sunday, SMA20, fixed allocation |
| BT02 | Active-universe allocation | V/K vs V/N |
| BT03 | Independent pots | Per-asset compounding vs reset |
| BT04 | Weekly reset | Equalize vs carry |
| BT05 | No momentum | Calendar only |
| BT06 | No calendar | Momentum only with matched holding duration |
| BT07 | Short SMA | 5/10/15 |
| BT08 | Long SMA | 30/50/100 |
| BT09 | EMA | 10/20/50 |
| BT10 | Entry weekday | Wednesday/Friday/Saturday |
| BT11 | Exit weekday | Saturday/Monday/Tuesday |
| BT12 | Weekday matrix | All valid ordered pairs |
| BT13 | Entry time | UTC hour sensitivity |
| BT14 | Exit time | UTC hour sensitivity |
| BT15 | Signal timing | Inclusive vs exclusive; next executable vs diagnostic close fill |
| BT16 | Threshold | 0/50/100/200 bps above average |
| BT17 | Universe size | 19/27/50/100 point-in-time |
| BT18 | Survivorship | Include delisted and unavailable assets |
| BT19 | Fees | 0/12/25/50 bps per side |
| BT20 | Slippage | 0/5/12/25/50 bps per side |
| BT21 | Stop variants | 2/5/10% and ATR, separate profile |
| BT22 | Volatility sizing | Fixed vs capped inverse volatility |
| BT23 | BTC regime | Filter off/on |
| BT24 | Breadth threshold | None vs minimum K |
| BT25 | Correlation cap | Fixed vs cluster concentration cap |
| BT26 | Walk-forward | 24-month development / 6-month test |
| BT27 | Asset holdout | Completely unused instruments |
| BT28 | Bootstrap | Weekly block resampling |
| BT29 | Stability | Neighboring configurations |
| BT30 | Paper shadow | Original vs changed allocation |

Use 3–5+ years of point-in-time data where available. Separate final untouched chronological holdout, freeze parameters before each OOS fold, purge overlapping horizons, keep all failed trials and apply multiplicity adjustment. Compare equal-weight buy-and-hold, BTC, cash, calendar-only, momentum-only, randomized entry and exposure-matched benchmark. Report CAGR, Sharpe/Sortino with weekly sampling convention, Calmar, maximum drawdown, turnover, exposure, net expectancy, weekly wins, tail loss, costs and clustered bootstrap confidence intervals. Evaluate Deflated Sharpe Ratio, probability of backtest overfitting and Reality Check where candidate history supports estimation; do not claim statistical significance without data. Report inconclusive results when power insufficient. Promotion gates: causal parity, frozen holdout, positive robust net expectancy after costs and predeclared risk limits. No automatic live promotion.

## 11. Cost model

Source 12 bps per side on Yahoo daily closes. Actual venue schedule, quote conversion, minimum order and rounding required per deployment. Buy quantity floor(budget/(executablePrice*(1+feeRate))/quantityStep)*quantityStep. Net proceeds = qty*exitPrice*(1-feeRate). Bid/ask and slippage are reflected in executable prices, never double-counted. Fee currencies and residual inventory must be ledgered. Spot only; no funding fees unless a distinctly labelled derivative variant is approved. Missing quotes or halted/delisted instruments cannot be filled at fictional prices; apply explicit recovery/valuation policy and report sensitivity.

## 12. Non-goals

No edits to existing files, no codebase migration, automated live trading, exchange credentials, short selling, leverage, profit promise or fabricated source asset list. No duplicate broker engine or indicators. AI may generate bounded hypotheses; deterministic Java owns decisions. No LLM-based execution permission.

## 13. Source references, reported results and limitations

| Result | Author-reported |
|---|---:|
| Five-year historical test Sep 23 2021–Sep 20 2026, $1,000 baseline | $2,428 (+142.8%, approx 19.4% CAGR) |
| Buy and hold same coins | ~$650 |
| Full active allocation variant | ~$720 |
| Maximum drawdown original vs hold | 33% vs 82% |
| Losing calendar years | 2022, 2025 |
| 27 unused assets, Thursday rule | ~$3,000 from $1,000; 22 positive |
| Any-day entry on same 27 assets | ~$400–500 |
| Historical top 100 (97 with data) | ~$2,600 vs ~$430 hold |
| Eight-week live experiment | $500 → $567.64 (+13.528%) |
| Eight-week same-assets hold | ~$342 |
| Eight-week BTC | −23% |

Live weeks 1–2 used original allocation (19 and 18 qualified, ~$6 and ~$17 gains); week 3 changed to full allocation across 2 qualifiers; one coin reportedly rose ~60%; weeks 4–7 lost money; week 8 zero qualifiers. Therefore the live return is not a clean validation of original rules. $6/$500 = 1.2%, not the approximate 3% spoken in video. Four million tested ideas create material selection bias even with a simple resulting rule. Website describes unused-asset and historical-universe checks but raw logs/data were unavailable. No independent verification of returns, exact timestamps, symbol list or source code. Transcript and official page inspected, charts not independently inspected. Existing specs preserved.

### Observability and research infrastructure

Use bounded Micrometer tags profile/reason/mode, not order/asset IDs with unbounded cardinality. Measures: eligible count, unavailable count, breadth, portfolio exposure, cash, equity, drawdown, rejection count, fees, slippage bps, evaluation duration, feed staleness, reconciliation failures. Structured audit records hold asset identities, input/bar IDs, availability, revisions, config hash, code commit, experiment seed and ledger events. AI hypothesis generator → validated DSL → Java/TA4J portfolio simulator → statistical corrections → paper candidate. Keep execution credentials outside AI context.

