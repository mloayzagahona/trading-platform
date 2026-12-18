# trading-backtesting Architecture Diagram

```mermaid
graph TB
  subgraph "Entry Point"
    ENGINE["BacktestingEngine execute(BacktestRequest)"]
  end

  subgraph "Replay Orchestration"
    COORD["ReplayCoordinator<br/>BarSource -> BarAggregation -> MarketSnapshot"]
    LISTENER["BacktestRun<br/>implements MarketSnapshotListener"]
  end

  subgraph "Execution Phase"
    SIM["ExecutionSimulator<br/>processInterval -> fills at OHLC"]
    LEDGER["TradingLedger<br/>applyEntryFill / applyExitFill"]
  end

  subgraph "Risk & Events"
    RISK["RiskManager<br/>validate intents"]
    JOURNAL["EventJournal<br/>phase-ordered events"]
  end

  subgraph "Post-Run"
    METRICS["MetricsCalculator<br/>trades,drawdown,pnl"]
    REPORT["ReportRenderer<br/>CSV + JSONL + manifest"]
    PUBLISH["ReportPublisher<br/>to run directory"]
  end

  REQUEST["BacktestRequest"]
  RESULT["BacktestResult"]

  REQUEST --> ENGINE
  ENGINE --> COORD
  COORD --> LISTENER
  LISTENER --> SIM
  SIM --> RISK
  RISK --> SIM
  SIM --> LEDGER
  LEDGER --> JOURNAL
  LEDGER --> METRICS
  METRICS --> REPORT
  REPORT --> PUBLISH
  REPORT --> RESULT
  PUBLISH --> RESULT
```
