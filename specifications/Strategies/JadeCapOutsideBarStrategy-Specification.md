# JadeCap Outside Bar Strategy – Specification

**Version:** 0.1 | **Status:** Draft / research only | **Date:** 2026-12-10

## 1. Purpose and scope

Implement the ONE CANDLE futures model attributed to JadeCap as a deterministic, independently testable Java/Spring Boot/TA4J strategy for MNQ and MGC. Reuse existing Fractal Model, Protected Swing, SMT, Positional Entry, market-data, portfolio-risk and IBKR execution contracts. This is a new specification; no existing specification is modified.

Normative terms MUST, SHOULD and MAY describe proposed software requirements, not claims that the trader prescribed these exact algorithms. Source-derived concepts (S): outside candle sweep and opposite-extreme close, meaningful market location, next-candle premium/discount retracement, lower-timeframe execution and demonstrated 3R/liquidity objectives. Engineering decisions (E): all precise filters, thresholds, fill conventions, integration contracts and validation gates below. Source verification is limited (section 13).

## 2. Model overview

Default research profile: 1H setup, 5M execution, base 1M replay. Higher timeframe variants (4H, daily, weekly) require explicit calendar-aware configuration and independent validation. A higher-timeframe directional bias is optional in independent mode.

```mermaid
flowchart TD
 A[Closed outside candle] --> B[Market location validation]
 B --> C[Freeze range and EQ]
 C --> D[Next candle retracement]
 D --> E[Entry policy and optional confirmation]
 E --> F[Risk and execution validation]
 F --> G[Order and fill]
 G --> H[Stop / target / time exit]
```

Bullish: sweep previous low, close above previous high; seek discount entry. Bearish: sweep previous high, close below previous low; seek premium entry. The pattern is stricter than a basic TTFM C2 sweep-and-reclaim, but does not by itself prove CISD or any specific intrabar event sequence.

| Stage | Input | Output |
|---|---|---|
| Detection | Two closed adjacent HTF bars | Direction and outside range |
| Location | Causal historical levels | Qualified setup |
| Entry | Next HTF interval, LTF data | Candidate order |
| Risk | Executable price, structural stop, target | Approved signal or rejection |
| Management | Fills, market events, calendar | Realized outcome |

## 3. Configuration

Proposed defaults, disabled until validated. Durations below are timeframe identifiers, not fixed wall-clock durations for daily/weekly bars.

```yaml
trading:
  strategies:
    jadecap-outside-bar:
      enabled: false
      setup-timeframe: 1H
      entry-timeframe: 5M
      replay-timeframe: 1M
      allow-long: true
      allow-short: true
      location:
        policy: ROLLING_EXTREME
        lookback-bars: 12
      entry:
        policy: EQUILIBRIUM_LIMIT
        retracement-ratio: 0.50
        require-premium-discount: true
        max-entry-window-htf-bars: 1
      confirmation:
        require-cisd: false
        require-protected-swing: false
        smt-mode: CONTEXT_ONLY
      risk:
        stop-policy: OUTSIDE_BAR_EXTREME
        stop-buffer-ticks: 1
        minimum-net-reward-risk: 2.0
        target-mode: FIXED_R
        target-r: 3.0
      management:
        max-holding-htf-bars: 2
        allow-overnight: false
        allow-weekend: false
        max-positions-per-instrument: 1
      integration:
        mode: INDEPENDENT
        require-ttfm-alignment: false
      execution:
        market-fill-policy: NEXT_BAR_OPEN
        ambiguous-bar-policy: STOP_FIRST
        limit-fill-policy: TRADE_THROUGH
        limit-trade-through-ticks: 1
      calendar:
        zone: America/New_York
        session-calendar: CME_INSTRUMENT_SPECIFIC
```

Validate positive lookback, buffer >= 0, target R > 0, retracement ratio in (0,1), ratio >= 0.5 when premium/discount required, compatible timeframes, nonnegative costs, and known calendar. Reject incompatible settings at startup. Hierarchical mode requires explicit parent profile; closure-extension mode delegates entry ownership to TTFM. Positional Open is a separate comparator and requires premium/discount restriction disabled explicitly. Costs and account limits MUST be supplied by instrument/environment; no live defaults.

## 4. Definitions

Let B1 be the immediately preceding completed HTF bar and B2 the candidate. H,L,O,C denote high, low, open, close. B3 is the next eligible HTF interval, not an already observed future candle.

- Bullish outside closure: `L2 < L1 && C2 > H1`.
- Bearish outside closure: `H2 > H1 && C2 < L1`.
- Equality is not a sweep or opposite-extreme close. Reject malformed OHLC, zero ranges, missing intervals and unclosed bars.
- Range `D = H2 - L2`; `EQ = (H2 + L2)/2` frozen at B2 confirmation.
- Long retracement price `H2 - r*D`; short `L2 + r*D`. Discount `[L2, EQ]`; premium `[EQ, H2]` (inclusive EQ; extreme touch handled by invalidation policy).
- Bullish rolling extreme: `L2 <= min(L[t-1] ... L[t-N])`; bearish mirror `H2 >= max(H[t-1] ... H[t-N])`. Prior bars only. Equality allowed for location, not outside detection.
- FVG: three completed LTF bars; bullish `low[i] > high[i-2]`, zone between those values; bearish `high[i] < low[i-2]`, mirrored zone. Reuse existing detector and lifecycle rather than duplicate it.
- CISD, protected swing, SMT and TTFM C2/C3 retain existing component semantics; no inference from OHLC alone.

```text
Bullish                        Bearish
B1 high -------- C2 close      C2 sweep -------- B1 high
B1 low  -------- C2 sweep      C2 close -------- B1 low
C2 range -> EQ -> B3 long      C2 range -> EQ -> B3 short
```

## 5. Stage requirements

### 5.1 Stage 1 – Outside closure and location

Evaluate only after both bars are finalized and available. Record immutable bar IDs, instrument/contract, direction, confirmation timestamp and source data version. Use exchange calendar; do not bridge missing bars or roll boundaries silently. An hourly outside candle may contain a liquidity sweep, displacement and structure shift, but require actual causal LTF evidence if configured.

| Location policy | Mechanical interpretation (E) |
|---|---|
| ROLLING_EXTREME | Prior N completed HTF bars; test 6/12/24 |
| CONFIRMED_SWING | Strict sweep of a previously confirmed eligible swing |
| SESSION_EXTREME | Strict sweep of a frozen prior session or pre-B2 running extreme |
| HTF_LIQUIDITY | Strict sweep of a previously available daily/weekly level |
| DISABLED | Ablation baseline only |

For multiple levels, select deterministically by configured level priority, then confirmation time and stable ID. Missing required context rejects rather than passes. A bullish outside candle at a range low is preferred under the reversal model; one after an extended rally may be exhaustion. Do not treat location as proof of reversal. Optional ATR range filter is experimental; use prior completed bars only.

### 5.2 Stage 2 – Retracement and entry policy

Freeze B2 range; never recompute EQ using B3 extremes. Default eligibility is the next HTF interval `[start,end)`, subject to session rules. Expire unfilled orders at end. A long entry must be in discount, short in premium when configured. Validate actual executable price as well as proposed order price.

| Policy | Contract / research priority |
|---|---|
| EQUILIBRIUM_LIMIT | Resting limit at configured retracement, baseline 1 |
| FVG_LIMIT | Confirmed direction-aligned active FVG intersecting allowed zone, priority 2 |
| CISD_CONFIRMATION | New confirmed LTF CISD after zone touch; next-bar market entry, priority 2 |
| MARKET_IN_PREMIUM_DISCOUNT | Closed LTF observation in zone; next-bar market entry, priority 3 |
| ORDER_BLOCK_LIMIT | Existing validated detector required, priority 4 |
| BREAKER_LIMIT | Existing validated detector required, priority 4 |
| POSITIONAL_OPEN | Reuse positional policy; experimental comparator, not original retracement model |

For FVG limit use midpoint of intersection of FVG and permitted zone as proposed baseline; reject empty intersection, inactive or already invalidated FVG. Round long limits down and short limits up to tick; recheck zone. Select most recently confirmed eligible zone, stable ID tie-break. Order block/breaker disabled until mechanical contracts exist. CISD must occur after or at zone-touch event with ordering established; do not use a later close to claim an earlier fill. Market orders cannot be assumed filled at the historical signal price. A missed retracement is a valid no-trade outcome.

### 5.3 Stage 3 – Optional structural confirmation

Protected Swing: consume confirmed, direction-aligned, non-invalidated swing events available before order submission. For a long, protected low must be below entry; short mirror. When required and absent, wait until expiry. SMT: OFF, CONTEXT_ONLY, REQUIRED; synchronize reference instruments, timestamps and contract calendars; missing/stale SMT is not positive evidence. CISD requirement is independent of entry policy; if enabled, require confirmed direction-aligned event and no retrospective order placement. No new CISD is required for independent EQ baseline.

### 5.4 Stage 4 – Risk and exit

Structural invalidation is B2 low for long, B2 high for short; proposed conservative pre-entry rule cancels on touch or breach. Trade stop policies: OUTSIDE_BAR_EXTREME (default), PROTECTED_SWING, LTF_STRUCTURAL_SWING. Structural stops must be causally confirmed, on correct side of entry, and not beyond the parent invalidation level unless explicitly modeled as a separate research variant. Long stop = selected low minus buffer*tick, rounded down; short mirror rounded up. Do not tighten solely to manufacture reward/risk. If required swing unavailable reject; no silent fallback.

`riskPoints = abs(entry-stop)`; fixed target = `entry + directionSign * targetR * riskPoints`. Round target conservatively toward entry; validate positive risk and net reward/risk after rounding. Liquidity target mode uses a pre-existing untaken level in trade direction, with deterministic nearest eligible selection; reject insufficient net R. Fixed-R mode does not guarantee available market range; log nearest opposing liquidity and test an optional room filter separately.

| Retracement | Gross R to B2 high (long, zero buffer) |
|---:|---:|
| 38.2% | 0.62 |
| 50% | 1.00 |
| 61.8% | 1.62 |
| 70% | 2.33 |
| 75% | 3.00 |
| 80% | 4.00 |

At EQ, a full-range stop gives approximately 1R to B2 high. A 3R target needs further expansion. Example H=20100, L=20000, entry=20050, stop=19999.75, risk=50.25, 3R target=20200.75, before costs. This is synthetic, not a trade recommendation.

Time exit after configured holding intervals (baseline two HTF intervals counted from fill, exit at end of second interval including fill interval); earlier session cutoff takes precedence. No overnight/weekend by default; use calendar-defined cutoff and submit liquidation with sufficient lead time. Gaps can exceed stop risk. Partial exits not required in v0.1; shared management may support them as separate experiments. After entry, executable stop/target govern; parent invalidation triggers exit if earlier than stop according to explicit policy. Never widen stop automatically.

## 6. State machine

```mermaid
stateDiagram-v2
 [*] --> IDLE
 IDLE --> OUTSIDE_BAR_DETECTED: closed B2
 OUTSIDE_BAR_DETECTED --> LOCATION_VALIDATED: location passes
 LOCATION_VALIDATED --> WAITING_FOR_RETRACEMENT
 WAITING_FOR_RETRACEMENT --> ENTRY_ZONE_REACHED: zone observed
 ENTRY_ZONE_REACHED --> ENTRY_ARMED: confirmation and risk pass
 WAITING_FOR_RETRACEMENT --> ENTRY_ARMED: resting limit eligible
 ENTRY_ARMED --> ORDER_PENDING: submit
 ORDER_PENDING --> IN_TRADE: fill
 IN_TRADE --> COMPLETED: exit filled
 OUTSIDE_BAR_DETECTED --> INVALIDATED: filter fails
 WAITING_FOR_RETRACEMENT --> EXPIRED: window ends
 ENTRY_ZONE_REACHED --> INVALIDATED: structure fails
 ORDER_PENDING --> EXPIRED: cancel acknowledged
 ORDER_PENDING --> INVALIDATED: invalidation and cancel acknowledged
 COMPLETED --> [*]
 EXPIRED --> [*]
 INVALIDATED --> [*]
```

Resting EQ/FVG orders may be armed before zone touch; fill itself proves price interaction, not necessarily executable liquidity. For confirmation policies zone observation precedes arming. All pre-fill states support expiry/invalidation; pending cancellation is not terminal until broker acknowledgement. A fill during cancellation must be reconciled and protected or flattened. Partial fills immediately receive protection; cancel remainder on expiry. Risk rejection is terminal for candidate unless explicitly configured transient retry before expiry. No duplicate entries per setup; new outside candle creates new ID. Opposing concurrent setups compete through shared portfolio risk; deterministic order by availability timestamp, configured strategy priority and setup ID. Persist transitions and order IDs for restart/replay idempotency.

## 7. Implementation outline (TA4J)

Use Java 21+, Spring Boot, TA4J decimal-backed Num and BigDecimal for all price, quantity, tick, cost and R calculations. No double conversions in decision path. Use existing shared domain types; illustrative interfaces below are not compiled against repository APIs.

```java
public final class OutsideBarDetector {
    public boolean isBullish(Bar previous, Bar current) {
        return current.getLowPrice().isLessThan(previous.getLowPrice())
            && current.getClosePrice().isGreaterThan(previous.getHighPrice());
    }
    public boolean isBearish(Bar previous, Bar current) {
        return current.getHighPrice().isGreaterThan(previous.getHighPrice())
            && current.getClosePrice().isLessThan(previous.getLowPrice());
    }
}
```

Caller validates closed bars, adjacency and OHLC. TA4J indicator/rule adapters must not read beyond the as-of index; handle warm-up explicitly.

```java
public enum OutsideBarEntryPolicy {
    EQUILIBRIUM_LIMIT, FVG_LIMIT, ORDER_BLOCK_LIMIT, BREAKER_LIMIT,
    MARKET_IN_PREMIUM_DISCOUNT, CISD_CONFIRMATION, POSITIONAL_OPEN
}
public enum OutsideBarStopPolicy {
    OUTSIDE_BAR_EXTREME, PROTECTED_SWING, LTF_STRUCTURAL_SWING
}
public enum StrategyIntegrationMode {
    INDEPENDENT, TTFM_HIERARCHICAL, TTFM_CLOSURE_EXTENSION
}
public record OutsideBarSetup(
    String setupId, String instrument, String contractId,
    Direction direction, Timeframe setupTimeframe, Timeframe entryTimeframe,
    BigDecimal previousHigh, BigDecimal previousLow,
    BigDecimal outsideBarHigh, BigDecimal outsideBarLow,
    BigDecimal equilibrium, BigDecimal closingPrice,
    LocationType locationType, Optional<ProtectedSwing> protectedSwing,
    Optional<SmtDivergenceEvent> smt, Instant confirmedAt,
    Instant entryWindowStart, Instant validUntil) {}

public interface OutsideBarLocationRule {
    LocationDecision evaluate(OutsideBarSetup setup, AsOfMarketContext context);
}
public interface OutsideBarEntryEvaluator {
    EntryDecision evaluate(OutsideBarSetup setup, AsOfMarketContext context);
}
public interface OutsideBarInvalidationRule {
    boolean invalidated(OutsideBarSetup setup, MarketEvent event);
}
public interface OutsideBarStrategyEngine {
    List<StrategyEvent> onEvent(MarketEvent event);
}
```

`Timeframe` is a calendar-aware shared identifier (not Duration for weekly/daily). `AsOfMarketContext` exposes only available observations. EntryDecision distinguishes WAIT, REJECT and candidate with order type, limit, stop, target, earliest submission and expiry. Stable setup ID derives from strategy/profile, contract, B2 end and direction. Signal includes parent ID, policy, source bar IDs, selected swing/FVG IDs, risk, timestamps and config version. Use immutable records and deterministic clock injection.

```mermaid
flowchart TD
 M[Market data / calendar aggregation] --> T[TTFM profiles]
 M --> J[JadeCap detector and location]
 T --> S[Shared CISD / swing / SMT / FVG / EQ]
 J --> S
 S --> E[Entry policies]
 E --> R[Portfolio risk and order simulator]
 R --> I[IBKR execution adapter]
```

Spring components: OutsideBarIndicator, BullishOutsideBarRule, BearishOutsideBarRule, OutsideBarEquilibriumIndicator, PremiumDiscountRule, location/entry/invalidation rules, strategy coordinator. Use configuration properties validation, event-driven closed-bar processing, persistent event journal and existing order adapter. Separate pure domain logic from Spring and broker IO. Micrometer counters for detection, rejection reason, fill, expiry, invalidation; timers for evaluation and order latency; distribution summaries for range/ATR, stop distance, realized R and fill slippage. Avoid setup IDs or prices as metric tags; log structured details separately. Use same engine for backtest and live adapters.

## 8. Relationship to TTFM and existing specifications

| Mode | Ownership | Required behavior |
|---|---|---|
| INDEPENDENT | JadeCap | No TTFM gate; shared components optional |
| TTFM_HIERARCHICAL | JadeCap | Valid parent bias aligned at setup and order time; parent expiry cancels pending entry |
| TTFM_CLOSURE_EXTENSION | TTFM | Emit specialized outside closure event; parent owns entry and risk lifecycle; no duplicate JadeCap order |

```mermaid
flowchart LR
 A[Independent outside bar] --> E[JadeCap entry]
 B[TTFM bias] --> C[Aligned outside bar] --> E
 D[Outside closure event] --> F[TTFM entry policy]
 E --> G[Shared portfolio risk]
 F --> G
```

| Existing component/profile | Integration |
|---|---|
| Fractal Model | Reuse aggregation, EQ, C2/C3 context and FVG; outside closure is stricter than basic C2 |
| Protected Swing | Optional confirmation and stop selection; existing causal detection unchanged |
| SMT | Optional context or explicit required filter; no standalone signal |
| Positional Entry | Reuse POSITIONAL_OPEN as separate comparator, and shared limit/confirmation policies where semantics match |
| TTFM Scalping | 1H/15M/1M profile remains unchanged; outside closure can be tested at configured setup TF |
| Daily Expansion | 1D/1H/5M hierarchical bias or closure extension |
| Weekly Expansion | 1W/1D/1H parent bias; independent 1H/5M JadeCap execution permitted under hierarchical mode |

Do not equate Positional Open with EQ/FVG retracement. Compare three policies on identical eligible parent setups: open, retracement, CISD. Parent invalidation cancels pending child orders; active position exit policy must be explicit (baseline exit on parent invalidation in hierarchical mode). Portfolio deduplicates correlated signals and enforces account-wide risk. Existing specifications and defaults remain unchanged; integration requires future implementation, not a claim of compatibility testing.

## 9. Decisions and open items

| Item | v0.1 decision / status |
|---|---|
| Pattern | Strict sweep and opposite close; source concept |
| Location | Rolling extreme 12 bars; engineering baseline |
| Entry | EQ limit proxy, not faithful discretionary reproduction |
| Target | 3R baseline; 2R/4R and liquidity variants |
| Holding | Two HTF intervals; proposed, not verified source rule |
| Internal structure | Optional, never inferred from OHLC |
| Stop | Full outside range initially; protected swing ablation |
| Order block/breaker | Open: precise definitions and tests |
| Session | Open: instrument-specific schedule and cutoff configuration |
| Source | Open: original audio/transcript and exact third-party URL |
| Integration | Independent first; hierarchical and extension after baseline |
| Execution | Open: calibrate spread, queue, latency, fees and fill model |

## 10. Test and validation plan

### 10.1 Unit, state and integration tests

JUnit/Mockito, target >=90% core branch coverage (proposed). Parameterize bullish/bearish mirror, equality, zero range, missing bars, invalid OHLC, unclosed bars, lookback warm-up, location ties, EQ rounding, FVG intersection, stale SMT, invalid swing, session boundary, DST, holiday, rollover, expiry, gap, partial fill, cancellation race, duplicate event, restart and portfolio conflict. Verify no future data by prefix invariance: decisions through t identical when future bars are appended or modified. Test same timestamp close/open ordering and actual availability timestamps. Test long/short symmetry, cost and tick rounding, target/stop ordering, conservative ambiguous bars and no fills before order eligibility. Integration tests use deterministic clock, synthetic bars, mocked IBKR, and replay parity.

### 10.2 Source fixtures

Qualitative fixtures only: bearish FVG entry (~07:47), bullish discount entry (~09:18), late-session exit/location (~11:20). Original charts unavailable; do not fabricate historical OHLC or claim reproduction. Synthetic fixtures must be labeled and independently asserted. Two reported 3R examples are selected cases, not performance evidence.

### 10.3 Backtesting experiments

| ID | Configuration |
|---|---|
| A | Outside candle, no location filter |
| B | A + range-extreme filter |
| C | B + EQ limit |
| D | B + FVG limit |
| E | B + CISD confirmation |
| F | B + Protected Swing stop |
| G | B + SMT required |
| H | B + TTFM daily bias |
| I | B + TTFM weekly bias |
| J | B + Positional Open |
| K | B + 2R target |
| L | B + 3R target |
| M | B + 4R target |

For unambiguous comparisons define A/B reference entry as market-in-zone, full-range stop, 3R; C–M change only named factor, with J explicitly exempt from zone requirement. Also run matched C/D/E/J cohorts with identical parent setups, include missed fills as zero realized setup return, report both per-trade and per-eligible-setup expectancy. Test 6/12/24 location lookbacks, ATR filters, holding duration and stop policies independently; preregister primary comparisons and control multiple testing.

Use MNQ/MGC separately, actual contract tick values, chronological train/validation/test and walk-forward folds, no random shuffling, purge overlapping holding intervals at split boundaries. Freeze parameters before out-of-sample testing. Use actual futures contract history with consistent rollover and no synthetic adjusted execution prices. Model commissions, spread, slippage, gaps and liquidity. Report trades, setups, fill rate, missed expansion, stop-before-expansion, target attainment by duration, realized R, net expectancy, profit factor, max drawdown, MAE/MFE, range/ATR, session and regime breakdown, exposure, costs and confidence intervals. Bootstrap by session/week to account for clustering. Sample-size illustration: independent trades with SD 1.5R require approximately 3,458 for 95% half-width 0.05R or 865 for 0.10R (`n=(1.96*sigma/halfWidth)^2`); dependence increases requirement. No arbitrary profitability guarantee.

Third-party preliminary proxy counts reported in prior analysis: 1,578 trades across 25 large-cap stocks (2018–2026); 1,245 time exits (78.9%), 310 stop/gap exits (19.6%), 23 target exits (1.5%). NQ side experiment: 32 trades, 2 target exits, seven months. Exact source URL unavailable, not independently audited. EQ proxy and short holding period differ from discretionary strategy; counts cannot establish profitability or failure. Test whether 3R is reachable within holding window with full-range stop.

Acceptance gates (E): deterministic replay and all safety tests pass; no look-ahead violations; documented costs and data quality; positive out-of-sample net expectancy with uncertainty reported, preferably lower confidence bound above zero before promotion; drawdown within predeclared account budget; robust sensitivity across costs and folds; paper trading reconciliation before live enablement. Insufficient sample means inconclusive, not pass. No live orders in v0.1 by default.

## 11. Cost model

Use instrument metadata: MNQ tick 0.25 index points, $2/point, $0.50/tick; MGC tick $0.10 per ounce, 10 ounces/contract, $1/tick ($10 per $1 price move). Verify against current exchange/broker contract metadata before deployment. All fees configurable per side, contract and date; no assumed current IBKR fee.

`grossRiskCash = abs(entry-stop)*pointValue*quantity`

`roundTripCost = quantity*(entryFee+exitFee+entrySlippageTicks*tickValue+exitSlippageTicks*tickValue+spreadCostPerContract)`

Avoid double counting spread/slippage already included in simulated fill prices. For ex-ante screening use estimated costs; for realized P&L use actual fills and fees. `netRR = (grossRewardCash - winningPathCost)/(grossRiskCash + losingPathCost)`; reject nonpositive risk or reward and insufficient net R. `realizedR = netPnL/grossInitialRiskCash` with frozen denominator. Quantity = floor(accountRiskBudget / estimatedRiskPerContract), capped by portfolio limits and margin; reject zero quantity. Futures gaps may exceed budget.

Market orders fill no earlier than next eligible base-bar open after signal availability; latency may delay further. Resting limit orders require order eligibility before observed trade-through; touch-only variant is optimistic sensitivity, not default. Gap through limit uses conservative limit price unless better executable fill evidenced. Stop gaps fill at first executable price, not guaranteed stop. If both stop and target reached with unknown sequence, use lower-timeframe replay or conservative stop-first; if entry and exit ordering ambiguous, use conservative feasible path, log ambiguity. Never count pre-order highs/lows as fills. Time exits use next executable event, not retrospective close. Cancel unfilled orders on expiry and reconcile races.

For idealized binary outcomes with gross win W R, loss 1R, constant cost c R: `E = p*W - (1-p) - c`; break-even `p=(1+c)/(W+1)`. At W=3, c=0.05, p=40%, E=0.55R, break-even 26.25%; before costs break-even 25%. Actual time exits and gaps require empirical realized distribution.

## 12. Non-goals

No claim of profitability, exact discretionary replication, live deployment, new independent CISD/SMT/FVG implementations, mandatory TTFM bias, machine-learning optimization, automatic order-block/breaker definitions, or modifications to existing specifications. No original video screenshot reproduction. No retrospective use of completed hourly candles to trade inside them. No assumption that an outside candle proves intrabar sequence. No silent conversion of retracement into Positional Open.

## 13. Source references

- JadeCap, *The “ONE CANDLE” Futures Strategy I Will Use for Life*, reported November 19, 2026: https://www.youtube.com/watch?v=QIIhBtiGhEc
- Approximate chapter references from prior analysis: [outside definition 01:32](https://youtu.be/QIIhBtiGhEc?t=92), [internal structure 02:35](https://youtu.be/QIIhBtiGhEc?t=155), [entry framework 05:10](https://youtu.be/QIIhBtiGhEc?t=310), [bearish FVG 07:47](https://youtu.be/QIIhBtiGhEc?t=467), [bullish discount 09:18](https://youtu.be/QIIhBtiGhEc?t=558), [late-session exit 11:20](https://youtu.be/QIIhBtiGhEc?t=680), [invalidation 12:20](https://youtu.be/QIIhBtiGhEc?t=740).
- Prior complete 15-section conversational analysis and `JadeCap-Outside-Bar-Illustrated-Analysis.pdf` (25 pages). PDF notes some prose condensed, synthetic diagrams and unavailable exact third-party source URL.
- Existing `FractalModelComponent–Specification.md` v0.5, `PositionalEntryComponent-Specification.md` v0.1 and `TtfmWeeklyExpansionStrategy-Specification.md` v0.1: structural and integration references. Protected Swing, SMT and Scalping interfaces referenced conceptually from prior analysis; exact implementation contracts must be checked during integration.
- Third-party caption-based analysis and preliminary backtest: reported in prior analysis; exact URL unavailable. Do not treat counts as verified or cite an invented URL.

The original video stream and full transcript were unavailable for direct inspection in the prior analysis. This specification is grounded in that analysis, not a new independent video verification. All diagrams are conceptual; numerical defaults, algorithms, APIs, fill assumptions and acceptance gates are proposed engineering decisions. No statistical edge has been established.
