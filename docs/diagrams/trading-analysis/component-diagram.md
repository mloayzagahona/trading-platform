# trading-analysis Component Diagram

```mermaid
graph LR
  subgraph "trading-analysis"
    REGISTRY["ProviderRegistry<br/>analysis descriptors + capabilities"]
    EXEC["CausalExecution<br/>deterministic evaluation order"]

    subgraph "Analysis SPI"
      PROVIDER["interface AnalysisProvider<br/>evaluate(snapshot)->observations"]
      DESCRIPTOR["ProviderDescriptor<br/>id,version,capabilities"]
      SPI_VER["SpiVersion"]
    end

    subgraph "TTFM Analysis"
      TTFM["TtfmAnalysisProvider<br/>swing detection"]
      TTFM_FACTORY["TtfmProviderFactory"]
    end

    subgraph "JadeCap Analysis"
      JADE_CAP["JadeCapAnalysisProvider<br/>outside-bar detector"]
      JADE_PATTERNS["JadeCapPatterns<br/>strict/equality predicates"]
      JADE_FACTORY["JadeCapAnalysisProviderFactory"]
    end

    REGISTRY --> DESCRIPTOR
    REGISTRY --> PROVIDER
    PROVIDER --> EXEC
    TTFM --> PROVIDER
    JADE_CAP --> PROVIDER
    JADE_CAP --> JADE_PATTERNS
    TTFM_FACTORY --> TTFM
    JADE_FACTORY --> JADE_CAP
  end

  CORE["trading-core MarketSnapshot<br/>BarAggregation"]
  PROVIDER --> CORE
```
