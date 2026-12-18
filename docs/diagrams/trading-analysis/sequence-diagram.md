# trading-analysis Sequence Diagram — Provider Evaluation

```mermaid
sequenceDiagram
  participant Engine as BacktestEvaluationPort
  participant Registry as ProviderRegistry
  participant Executor as CausalExecution
  participant TTFM as TtfmAnalysisProvider
  participant Jade as JadeCapAnalysisProvider
  participant Snap as MarketSnapshot

  Engine->>Registry: resolveProviders(plan)
  Registry-->>Engine: List<AnalysisProvider>

  loop Each snapshot
    Engine->>Snap: publish current bars
    Snap->>Executor: notify providers

    Executor->>TTFM: evaluate(snapshot)
    TTFM->>TTFM: detectSwingHighsAndLows()
    TTFM-->>Executor: SwingObservations

    Executor->>Jade: evaluate(snapshot)
    Jade->>Jade: isOutsideBar? rollingExtreme?
    Jade->>Jade: buildJadeCapEvidence()
    Jade-->>Executor: EvidenceObservations
  end

  Executor-->>Engine: combined observations
```
