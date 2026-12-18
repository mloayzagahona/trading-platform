# trading-core Sequence Diagram — Strategy Evaluation Contract

```mermaid
sequenceDiagram
  participant BacktestRun
  participant EvaluationPort as BacktestEvaluationPort
  participant Sim as ExecutionSimulator
  participant Strategy as StrategyInstance
  participant Risk as RiskManager
  participant Ledger as TradingLedger

  BacktestRun->>EvaluationPort: evaluate(strategyInstance, config)
  EvaluationPort->>Sim: createExecutionContext(config)

  loop Each MarketSnapshot
    BacktestRun->>EvaluationPort: process(snapshot)
    EvaluationPort->>Strategy: onSnapshot(StrategyInput)
    Strategy-->>EvaluationPort: StrategyOutcome(intentions, observations)

    EvaluationPort->>Risk: validateOrder(intention)
    Risk-->>EvaluationPort: RiskDecision(ALLOW / REJECT)

    alt ALLOW
      EvaluationPort->>Sim: simulate(intention, snapshot)
      Sim-->>EvaluationPort: Fill
      EvaluationPort->>Ledger: recordFill(fill)
      Ledger-->>EvaluationPort: confirmed
    else REJECT
      EvaluationPort->>EvaluationPort: recordRejection
    end

    EvaluationPort->>Strategy: feedback(executionReports)
  end

  EvaluationPort-->>BacktestRun: BacktestResult
```
