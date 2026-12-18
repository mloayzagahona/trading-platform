# Global Sequence Diagram — Backtest Replay

```mermaid
sequenceDiagram
  actor Operator
  participant CLI as Spring Boot CLI
  participant App as TradingApplication
  participant BT as BacktestRun
  participant Sim as ExecutionSimulator
  participant Ledger as TradingLedger
  participant AGG as BarAggregator
  participant MD as CSV Data Source
  participant Obs as SnapshotObserver
  participant Arb as SameWatermarkArbiter
  participant Ana as AnalysisProviders
  participant Strat as StrategyProviders
  participant Risk as RiskManager
  participant Report as ReportRenderer

  Operator->>CLI: java -jar trading-app.jar replay --config=...
  CLI->>App: Run replay command
  App->>MD: Read CSV fixtures
  App->>AGG: Aggregate bars M1->M5->H1
  App->>BT: Initialize backtest run
  BT->>Sim: Create execution context

  loop Replay Intervals
    AGG->>Obs: Publish MarketSnapshot
    Obs->>Ana: Notify analysis providers
    Ana-->>Obs: StrategyEvidenceObservation
    Obs->>Strat: Notify strategy providers
    Strat-->>Obs: EntryIntent / ExitIntention
    Obs->>Arb: Arbitrate same-watermark intents
    Arb-->>Obs: ArbitrationResult
    Obs->>Sim: Deliver snapshot with winners
    Sim->>Risk: Validate orders risk,expiry,capacity
    Risk-->>Sim: RiskDecision ALLOW / REJECT
    Sim->>Ledger: Record fills,fees,equity
    Ledger-->>Sim: Fill confirmations
    Sim->>Strat: Send execution feedback
    Sim->>Report: Emit journal events
  end

  Sim->>Report: Finalize reports
  Report->>Report: Publish 9 artifacts CSV,JSONL
  Report-->>CLI: RunProvenance + manifest
  CLI-->>Operator: Run directory + evidence
```
