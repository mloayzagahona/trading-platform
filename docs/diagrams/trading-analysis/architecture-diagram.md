# trading-analysis Architecture Diagram

```mermaid
graph TB
  subgraph "Analysis SPI Layer"
    PROVIDER["AnalysisProvider evaluate(snapshot)->observations"]
    DESCRIPTOR["ProviderDescriptor"]
    VERSION["SpiVersion"]
  end

  subgraph "Provider Implementations"
    TTFM["TTFM Analysis swing highs/lows"]
    JADE["JadeCap Analysis outside-bar pattern"]
  end

  subgraph "Causal Engine"
    EXEC["CausalExecution<br/>ordered evaluation prefix-invariant"]
    PREDICATES["JadeCapPatterns<br/>strict bar/equality checks"]
  end

  subgraph "Core Domain"
    SNAP["MarketSnapshot"]
    OBS["StrategyEvidenceObservation"]
  end

  PROVIDER --> TTFM & JADE
  TTFM --> EXEC
  JADE --> EXEC
  JADE --> PREDICATES
  EXEC --> SNAP
  EXEC --> OBS
```
