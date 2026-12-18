# trading-core Component Diagram

```mermaid
graph LR
  subgraph "trading-core (JDK-only)"
    CANDLE["record CandleBar"]
    SNAPSHOT["record MarketSnapshot"]
    BARCLOSED["record BarClosed"]
    BARS["interface BarAggregation"]
    RANGE["record ReplayRange"]

    subgraph "backtesting package"
      PORT["interface BacktestEvaluationPort"]
      FILL["record Fill"]
      TRADE["record TradeRecord"]
      POSITION["record OpenPosition"]
      EQUITY["record EquityPoint"]
      JOURNAL["record JournalEvent"]
      RESULT["record BacktestResult"]
      PROVENANCE["record RunProvenance"]
      REQUEST["record BacktestRequest"]
      METRICS["record BacktestMetrics"]
      CONFIG["record BacktestConfiguration"]
      IDENTITIES["record InputIdentities"]
      RISK["record RiskDecision"]
      SIM_ORDER["record SimulatedOrder"]

      RISK_STATUS["enum RiskStatus"]
      ORDER_STATUS["enum OrderStatus"]
      ORDER_ROLE["enum OrderRole"]
    end

    subgraph "strategy package"
      API["interface StrategyApi"]
      INPUT["record StrategyInput"]
      OUTCOME["record StrategyOutcome"]
      ARB_STATUS["enum ArbitrationStatus"]
    end
  end

  CANDLE --> SNAPSHOT
  BARCLOSED --> SNAPSHOT
  FILL --> TRADE
  FILL --> POSITION
  RISK --> PORT
  API --> OUTCOME
```
