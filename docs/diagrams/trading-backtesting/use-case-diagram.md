# trading-backtesting Use Case Diagram

```mermaid
graph LR
  subgraph Actors
    APP["trading-app"]
    OP["Operator"]
  end

  subgraph "trading-backtesting"
    UC1["Execute backtest run"]
    UC2["Coordinate CSV replay"]
    UC3["Aggregate multi-timeframe bars"]
    UC4["Simulate OHLC fills"]
    UC5["Validate risk constraints"]
    UC6["Manage trading ledger"]
    UC7["Record journal events"]
    UC8["Calculate metrics<br/>PnL,equity,drawdown"]
    UC9["Render 9 report artifacts"]
    UC10["Compute canonical hash"]
  end

  OP --> UC1
  APP --> UC1
  UC1 --> UC2 & UC3 & UC4 & UC5
  UC2 --> UC3
  UC4 --> UC5
  UC4 --> UC6
  UC6 --> UC7 & UC8
  UC8 --> UC9
  UC9 --> UC10
```
