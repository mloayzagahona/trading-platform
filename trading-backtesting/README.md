# trading-backtesting

## Concise description

Deterministic backtesting engine for replay orchestration, risk validation, simulated orders and fills, trade/ledger accounting, metrics, and canonical run reports.

## What it does and how

`BacktestingEngine` executes a `BacktestRequest` against a `BarSource` and `BarAggregation`. `ReplayCoordinator` drives snapshot delivery synchronously; `BacktestRun` is the per-run `MarketSnapshotListener` phase loop. For each snapshot it processes pending execution feedback, advances simulated orders through `ExecutionSimulator`, asks the evaluation port for analysis and strategy batches, records strategy decisions, arbitrates accepted intents, applies protective/management requests, marks the ledger, and writes journal/equity events in a fixed order.

`RiskManager` validates constructible intents, deduplicates processed intent IDs, computes frozen planned risk, and reserves exposure. `ExecutionSimulator` and `TradingLedger` manage working orders, fills, open positions, closed trades, cash/equity, fees, spread, and slippage using exact monetary arithmetic (`Monetary`). `SignalState`, `WorkingOrder`, `EventJournal`, and `MetricsCalculator` keep deterministic state and metrics. Configuration controls initial capital, quantity, position limits, costs, price reference, ambiguity exit policy, limit-fill policy, end-of-data behavior, and conflict policy.

Reporting is isolated in `reporting`: `RunDirectoryAllocator` allocates `run-NNNN` directories, `ReportPublisher` writes the run manifest, signals, rejected signals, orders, fills, trades, equity curve, events, and `backtest-results.json`, and `CanonicalHasher` gives repeatable semantic hashes. Failed runs leave a `FAILED` manifest rather than partial success artifacts. The legacy no-backtesting replay path does not use these run directories. The module consumes `BarSource`/`MarketSnapshot` contracts and remains database-agnostic; TimescaleDB and D4 snapshot adapters live in `trading-app`.

## Activity chart

```mermaid
flowchart TD
    Req["BacktestRequest"] --> Engine["BacktestingEngine"]
    Source["BarSource + BarAggregation"] --> Coord["ReplayCoordinator"]
    Coord --> Snap["MarketSnapshot"]
    Snap --> Run["BacktestRun<br/>phase loop"]
    Engine --> Run
    Run --> Exec["ExecutionSimulator"]
    Exec --> Risk["RiskManager<br/>intents, exposure, planned risk"]
    Exec --> Ledger["TradingLedger<br/>orders, positions, trades, equity"]
    Snap --> Eval["BacktestEvaluationPort<br/>analysis + strategies"]
    Eval --> Arb["Arbitrated intents"]
    Arb --> Risk
    Risk --> Exec
    Run --> Journal["EventJournal + metrics"]
    Journal --> Report["ReportPublisher<br/>run-NNNN artifacts"]
    Report --> Hash["CanonicalHasher<br/>repeatable hashes"]
```
