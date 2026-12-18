# trading-core Architecture Diagram

```mermaid
graph TB
  subgraph "Domain Records (immutable records)"
    CANDLE["CandleBar open,high,low,close,volume"]
    SNAPSHOT["MarketSnapshot watermark,entries,publishedAt"]
    BARCLOSED["BarClosed bar"]
    RANGE["ReplayRange start,end"]
  end

  subgraph "Backtest Port & Results"
    PORT["interface BacktestEvaluationPort evaluate(strategy) results"]
    RESULT["BacktestResult trades,metrics,equity"]
    PROVENANCE["RunProvenance identity,configuration,bindings"]
  end

  subgraph "Strategy SPI"
    API["interface StrategyApi onSnapshot(input)->outcome"]
    INPUT["StrategyInput snapshot,capital,state"]
    OUTCOME["StrategyOutcome intentions,observations"]
    ARB["enum ArbitrationStatus WINNER/REJECTED/OPPOSED"]
  end

  subgraph "Risk & Execution Contracts"
    RISK["RiskDecision status,reason"]
    FILL["Fill price,quantity,side,time"]
    TRADE["TradeRecord entry,exit,pnl"]
  end

  PORT --> RESULT
  API --> OUTCOME
  CANDLE --> SNAPSHOT
  RISK --> FILL
  FILL --> TRADE
```
