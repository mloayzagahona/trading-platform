# Global Architecture Diagram

## Layered View

```mermaid
graph TB
  subgraph "Layer 5: Presentation Composition"
    APP["trading-app Spring Boot CLI,configuration,wiring"]
  end

  subgraph "Layer 4: Backtesting Engine"
    BT["trading-backtesting ExecutionSimulator,RiskManager,TradingLedger,ReportRenderer"]
  end

  subgraph "Layer 3: Strategy & Analysis"
    STR["trading-strategies TTFM,JadeCap profiles,entry/exit geometry"]
    ANA["trading-analysis Pattern detectors,causal providers"]
  end

  subgraph "Layer 2: Market Data"
    MD["trading-market-data CSV ingestion,bar aggregation,exchange calendar"]
  end

  subgraph "Layer 1: Core Domain"
    CORE["trading-core Records,enums,SPI ports,JDK-only contracts"]
  end

  APP --> BT
  APP --> STR
  APP --> ANA
  APP --> MD
  BT  --> CORE
  STR --> CORE
  ANA --> CORE
  MD  --> CORE
```

## Hexagonal Ports-and-Adapters View

```mermaid
graph TB
  subgraph "Domain trading-core"
    PORT1["BacktestEvaluationPort"]
    PORT2["StrategyApi"]
    PORT3["AnalysisProvider"]
    PORT4["BarAggregation"]
  end

  subgraph "Adapters"
    AD1["ExecutionSimulator implements BacktestEvaluationPort"]
    AD2["TTFMStrategyProvider implements StrategyApi"]
    AD3["JadeCapAnalysisProvider implements AnalysisProvider"]
    AD4["CsvBarAggregation implements BarAggregation"]
    AD5["Spring Boot Application Context"]
  end

  PORT1 --> AD1
  PORT2 --> AD2
  PORT3 --> AD3
  PORT4 --> AD4
  AD5 --> AD1 & AD2 & AD3 & AD4
```
