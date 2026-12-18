# trading-core Deployment Artifacts

```mermaid
graph LR
  subgraph "trading-core Module"
    JAR["trading-core-0.1.0-SNAPSHOT.jar JDK-only"]
    subgraph "Compiled Contracts"
      IFACES["Interfaces BacktestEvaluationPort,BarAggregation,StrategyApi"]
      RECORDS["Records CandleBar,MarketSnapshot,Fill,TradeRecord,etc"]
      ENUMS["Enums OrderStatus,OrderRole,ArbitrationStatus,RiskStatus"]
    end
  end

  JVM["JVM Classloader"]
  DEP1["trading-backtesting (depends on interfaces)"]
  DEP2["trading-strategies (depends on StrategyApi)"]
  DEP3["trading-analysis (depends on BarAggregation)"]
  DEP4["trading-app (depends on all)"]

  JAR --> IFACES & RECORDS & ENUMS
  IFACES --> JVM
  DEP1 --> JAR
  DEP2 --> JAR
  DEP3 --> JAR
  DEP4 --> JAR
```
