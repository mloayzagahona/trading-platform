# trading-core Activity Diagram — Evaluation Protocol

```mermaid
flowchart TD
  START([Strategy evaluation request]) --> SNAP[Receive MarketSnapshot]
  SNAP --> INPUT[Build StrategyInput snapshot,capital,state]
  INPUT --> EVAL["StrategyApi.onSnapshot(input)"]
  EVAL --> OUTCOME{Strategy returned<br/>intentions?}
  OUTCOME -->|No| NOOP[Record observation<br/>continue]
  OUTCOME -->|Yes| RISK["RiskManager.validate(order)"]

  RISK --> DECISION{RiskDecision status?}
  DECISION -->|ALLOW| SIM["ExecutionSimulator.fillAtOHLC(order)"]
  DECISION -->|REJECT| REJECTED[Record rejection reason<br/>emit event]

  SIM --> FILL["Produce Fill record"]
  FILL --> LEDGER["TradingLedger.apply(fill)"]
  LEDGER --> UPDATE["Update unrealized P&L<br/>equity curve"]
  UPDATE --> FEEDBACK["ExecutionReport<br/>→ Strategy.feedback()"]

  FEEDBACK --> NEXT{More intervals?}
  REJECTED --> NEXT
  NOOP --> NEXT

  NEXT -->|Yes| SNAP
  NEXT -->|No| FINAL["Build BacktestResult"]
  FINAL --> END([End])
```
