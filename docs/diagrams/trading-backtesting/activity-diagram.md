# trading-backtesting Activity Diagram — Per-Snapshot Evaluation

```mermaid
flowchart TD
  START([onSnapshot received]) --> ANALYSIS["Run analysis DAG<br/>AnalysisConsumer"]
  ANALYSIS --> STRATEGY["Evaluate strategies<br/>StrategyEngine"]
  STRATEGY --> COLLECT["Collect TradeIntents<br/>from all profiles"]
  COLLECT --> ARBITRATE["Arbitrate same-watermark<br/>SameWatermarkArbiter"]

  ARBITRATE --> WINNERS{Any winners?}
  WINNERS -->|No| NOOP["Record rejected rows<br/>continue"]
  WINNERS -->|Yes| RISK["RiskManager.validate(intents)"]

  RISK --> ALLOWED["Allowed intents<br/>→ submit orders"]
  ALLOWED --> SIM["ExecutionSimulator<br/>processInterval"]

  SIM --> FILL_TYPE{"Fill type?"}
  FILL_TYPE -->|ENTRY| ENTRY["Create protective STOP+TARGET<br/>mark position open"]
  FILL_TYPE -->|EXIT| EXIT["Record realized P&L<br/>mark position closed"]
  FILL_TYPE -->|NONE| MONITOR["Monitor pending<br/>check expiry"]

  ENTRY --> LEDGER["TradingLedger.apply"]
  EXIT --> LEDGER
  MONITOR --> LEDGER
  NOOP --> LEDGER

  LEDGER --> EQUITY["Compute unrealized<br/>append EquityPoint"]
  EQUITY --> JOURNAL["EventJournal.record<br/>phase-ordered"]
  JOURNAL --> NEXT{More intervals?}

  NEXT -->|Yes| START
  NEXT -->|No| FINAL["Finalize"]
  FINAL --> METRICS["MetricsCalculator<br/>compute BacktestMetrics"]
  METRICS --> REPORT["ReportRenderer<br/>publish 9 artifacts"]
  REPORT --> HASH["CanonicalHasher<br/>SHA-256 digest"]
  HASH --> END([End])
```
