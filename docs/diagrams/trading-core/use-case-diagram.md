# trading-core Use Case Diagram

```mermaid
graph LR
  subgraph Actors
    ENGINE["Backtest Engine"]
    STRATEGY["Strategy Provider"]
    ANALYSIS["Analysis Provider"]
  end

  subgraph "trading-core Contracts"
    UC1["Read CandleBar records"]
    UC2["Subscribe to MarketSnapshot"]
    UC3["Evaluate via BacktestEvaluationPort"]
    UC4["Produce StrategyOutcome"]
    UC5["Validate via RiskDecision"]
    UC6["Record Fill and TradeRecord"]
    UC7["Build RunProvenance"]
  end

  ENGINE --> UC3 & UC5 & UC6 & UC7
  STRATEGY --> UC4
  ANALYSIS --> UC2

  UC3 --> UC6
  UC5 --> UC6
  UC6 --> UC7
```
