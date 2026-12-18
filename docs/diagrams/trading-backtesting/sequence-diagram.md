# trading-backtesting Sequence Diagram — Execution Loop

```mermaid
sequenceDiagram
  participant COORD as ReplayCoordinator
  participant RUN as BacktestRun
  participant PORT as BacktestEvaluationPort
  participant ENGINE as StrategyEngine
  participant ARBITER as SameWatermarkArbiter
  participant SIM as ExecutionSimulator
  participant RISK as RiskManager
  participant LEDGER as TradingLedger
  participant METRICS as MetricsCalculator
  participant REPORT as ReportRenderer

  COORD->>RUN: onSnapshot(MarketSnapshot)

  RUN->>PORT: analyze(snapshot)
  PORT->>PORT: run analysis DAG
  PORT-->>RUN: AnalysisBatch

  RUN->>PORT: evaluateStrategies(batch, reports, exposed)
  PORT->>ENGINE: onSnapshot(StrategyInput)
  ENGINE->>ENGINE: collect TradeIntents
  ENGINE->>ARBITER: arbitrate(candidates)
  ARBITER-->>ENGINE: ArbitrationResult
  ENGINE-->>PORT: StrategyEvaluationBatch

  RUN->>RISK: validate(winners)
  RISK-->>RUN: RiskDecision(ALLOWED/REJECTED)

  RUN->>SIM: submit orders (allowed)
  SIM->>SIM: processInterval(new snapshot)
  SIM->>LEDGER: applyEntryFill / applyExitFill
  LEDGER-->>SIM: confirmations
  SIM->>JOURNAL: record events

  opt End of stream
    COORD->>RUN: finish()
    RUN->>SIM: finish()
    SIM->>LEDGER: mark final equity
    LEDGER->>METRICS: calculate()
    METRICS->>REPORT: render()
    REPORT->>REPORT: canonicalHash()
    REPORT-->>RUN: BacktestResult
  end
```
