# trading-backtesting Deployment Artifacts

```mermaid
graph LR
  subgraph "trading-backtesting JAR"
    ENGINE["BacktestingEngine"]
    COORD["ReplayCoordinator"]
    RUN["BacktestRun"]
    SIM["ExecutionSimulator"]
    LEDGER["TradingLedger"]
    RISK["RiskManager"]
    JOURNAL["EventJournal"]
    METRICS["MetricsCalculator"]
    REPORT["ReportRenderer"]
    PUBLISH["ReportPublisher"]
  end

  CORE["trading-core contracts"]
  STRATEGIES["trading-strategies"]
  ANALYSIS["trading-analysis"]
  APP["trading-app<br/>wires beans"]

  ENGINE --> CORE
  SIM --> CORE
  LEDGER --> CORE
  RISK --> CORE
  RUN --> STRATEGIES
  RUN --> ANALYSIS
  APP --> ENGINE
```
