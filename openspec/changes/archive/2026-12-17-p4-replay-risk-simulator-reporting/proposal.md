# Proposal

## Why

P3 emits restricted TTFM intentions, protective requests, and scripted-report state transitions, but no engine validates risk, reserves exposure, simulates orders and costs, maintains a ledger, or publishes trading reports. P4 closes the end-to-end synthetic `BACKTEST` loop (POC-C05/C06, POC-R11–POC-R20, POC §6.1, §10, §11) with deterministic fills, accounting, auditable artifacts, and canonical hashes, as specified by the reviewed standalone P4 EARS specification.

## What Changes

- Add JDK-only P4 contracts in `trading-core`: risk decision, simulated order and fill records, execution feedback and target-modification management request, core-typed instrument facts and input-digest identities, read-only exposure/ledger views, backtest request/result contracts, and report schema types. Extend `StrategyOutcome` with an additive `TargetModification` component and bump the exact-match strategy API version to `"2"` (**BREAKING** for any v1 provider declaration; all in-repo providers, fixtures, and manifest assertions update).
- Add the P4 replay and execution engine in `trading-backtesting`: deterministic eight-phase watermark loop preserving P1 snapshot publication; risk validation, reservation, capacity/cap checks, and exactly-once release/transfer; all-or-nothing OHLC simulator for market, resting-stop, and resting-limit entries, protective stops/targets, gap handling, `STOP_FIRST` ambiguity, strict limit trade-through, conservative intra-bar expiry, protective requests, and end-of-data open-position marking.
- Add cost, ledger, equity, and metrics logic: adverse market/stop slippage, fees per side, separately accounted spread allocated exactly across entry and exit without odd-cent overcharge, exact tick-grid price retention, frozen planned-risk R denominator with rounded zero risk rejected, cash/realized/unrealized accounting, mark-to-market equity at each watermark, hand-computed metrics with explicit null reasons, and slippage attribution without double counting.
- Add reporting in `trading-backtesting`: versioned run manifest, `signals.csv`, `rejected-signals.csv`, `orders.csv`, `fills.csv`, `trades.csv`, `equity-curve.csv`, `events.jsonl`, `backtest-results.json`, canonical SHA-256 result hash including fills and excluding operational metadata and paths, atomically reserved unique run directories with owned staging, and failed-run manifest behavior without overwriting prior runs.
- Add production composition in `trading-app`: bind and validate strict `trading.backtesting` configuration before opening the source; compose a production `TradingSessionCalendar` adapter over `YamlExchangeCalendar` honoring all session intervals; supply core-typed instrument facts and file digests; register installed `TtfmDetectorProvider` and `TtfmStrategyProvider` beans (still activated only by `trading.strategies.enabled-profile-ids`) with TTFM contract/tick/quantity supplied from validated instrument facts and backtesting configuration; branch P4-mode runs onto the phase loop, actual order count, and backtest publisher while non-P4 runs keep the legacy listener chain, `manifest.json`, and `ReplayCompleted orders=0`.
- Add strategy feedback integration: queue one idempotent `REJECTED` report for every arbitration- or risk-rejected intent for the next watermark, emit same-watermark entry fills before strategy evaluation, use fixed `FLAT_CONFIRMED` reason tokens, owner-checked requests, and `ALREADY_TERMINAL` dedup without repeated acknowledgement churn, and have TTFM emit its actual-fill target modification watched by the simulator.
- Add the committed `data/synthetic/p4-replay` fixture derived from P3 with frozen digests, the March 9 10:01/10:02 EDT overrides, the known-answer entry/exit/cost/metrics/canonical-hash trace, focused hand-calculated simulator/risk/reporting scenarios, and offline packaged-CLI acceptance.
- Out of scope: JadeCap and combined-strategy evaluation (P5); POC evaluation/architecture review (P6); live/paper trading, broker connectivity, partial fills, order-book/queue/latency modelling, checkpoint recovery, multi-contract portfolios, AI, databases, and mandatory observability sidecars.

## Capabilities

### New Capabilities

- `backtesting`: Deterministic replay orchestration, risk validation and reservation, OHLC simulated execution, costs and ledger accounting, equity/metrics reporting, canonical result hashing, atomic unique-run publication, failure propagation, and P4 fixture/scenario acceptance.

### Modified Capabilities

- `strategy-engine`: The restricted TTFM profile emits an explicit target-modification request after a valid actual fill, arbitration/risk rejections reach strategies as idempotent `REJECTED` feedback, and the exact-match strategy API version advances to `"2"` with updated in-repo producers; P3 decision and arbitration semantics stay unchanged.
- `market-data`: The legacy path-inclusive `manifest.json` publication is scoped to runs without `trading.backtesting`; P4 backtest runs publish the backtesting-owned run manifest and artifact suite instead, while P1 ingestion, calendar, aggregation, and snapshot contracts stay unchanged.

## Impact

- `trading-core`: new JDK-only P4 records/interfaces and additive `StrategyOutcome` target modification; strategy API version `"2"`.
- `trading-backtesting`: new replay phase loop, risk, simulator, cost/ledger/metrics, reports, canonical hashing, and atomic publisher; no strategy/analysis/market-data implementation imports.
- `trading-strategies`: TTFM emits target modification after valid actual fill and consumes queued rejection feedback; synthetic/test providers adapt to API `"2"`.
- `trading-market-data`: no ingestion/aggregation behavior change; legacy `manifest.json` remains for non-P4 runs.
- `trading-app`: strict `trading.backtesting` binding and validation, production calendar adapter, instrument-facts/digest ports, TTFM provider registration, P4/legacy replay branch, actual order count and run-directory CLI output.
- Fixtures/tests: `data/synthetic/p4-replay` with frozen digests; known-answer end-to-end replay; focused risk/simulator/reporting scenarios; equal canonical hashes across independent JVMs; prefix invariance; packaged network-disabled offline replay; P0–P3 regression preservation; ArchUnit/JaCoCo/Error Prone/Spotless gates. No new external runtime dependencies.
