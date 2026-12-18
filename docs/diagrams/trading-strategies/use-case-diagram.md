# trading-strategies Use Case Diagram

```mermaid
graph LR
  subgraph Actors
    ENGINE["Backtest Engine"]
    ANALYST["Strategy Analyst"]
  end

  subgraph "trading-strategies"
    UC1["Register StrategyProvider"]
    UC2["Create TTFM strategy instance"]
    UC3["Create JadeCap strategy instance"]
    UC4["Evaluate swing setup TTFM"]
    UC5["Evaluate outside-bar setup JadeCap"]
    UC6["Calculate entry geometry<br/>stop,target,quantity"]
    UC7["Manage open trade<br/>3R target,stop buffer"]
    UC8["Arbitrate same-watermark<br/>priority TTFM 50 vs JadeCap 60"]
    UC9["Handle execution feedback"]
  end

  ENGINE --> UC1 & UC2 & UC3 & UC8 & UC9
  ANALYST --> UC4 & UC5 & UC6 & UC7

  UC2 --> UC4
  UC3 --> UC5
  UC4 --> UC6
  UC5 --> UC6
  UC6 --> UC8
  UC8 --> UC9
```
