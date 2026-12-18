# trading-backtesting Component Diagram

```mermaid
graph LR
  subgraph "trading-backtesting"
    ENGINE["BacktestingEngine<br/>execute(request)->result"]
    COORD["ReplayCoordinator<br/>BarSource -> MarketSnapshot"]
    RUN["BacktestRun<br/>per-snapshot phase loop"]

    subgraph "Simulation"
      SIM["ExecutionSimulator<br/>OHLC fill logic"]
      LEDGER["TradingLedger<br/>cash,positions,equity"]
      RISK["RiskManager<br/>max risk,position limits"]
      JOURNAL["EventJournal<br/>sequenced events"]
    end

    subgraph "Reporting"
      REPORT["ReportRenderer<br/>9 artifact types"]
      PUBLISH["ReportPublisher<br/>to run directory"]
      METRICS["MetricsCalculator<br/>PnL,drawdown,winRate"]
      HASH["CanonicalHasher<br/>SHA-256 manifest"]
    end

    subgraph "Orders"
      ORDER["WorkingOrder<br/>mutable internal state"]
      STATE["SignalState<br/>arbitration+risk status"]
      SIM_ORDER["SimulatedOrder<br/>immutable view"]
    end
  end

  COORD --> RUN
  RUN --> SIM
  SIM --> LEDGER
  SIM --> RISK
  SIM --> JOURNAL
  LEDGER --> METRICS
  METRICS --> REPORT
  REPORT --> PUBLISH
  REPORT --> HASH
  SIM --> ORDER
  ORDER --> STATE
  SIM_ORDER --> LEDGER

  CORE["trading-core BacktestEvaluationPort<br/>StrategyApi<br/>MarketSnapshot"]
  ENGINE --> CORE
  RUN --> CORE
```
