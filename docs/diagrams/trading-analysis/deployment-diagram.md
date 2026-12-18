# trading-analysis Deployment Artifacts

```mermaid
graph LR
  subgraph "trading-analysis JAR"
    SPI["ProviderRegistry<br/>AnalysisProvider<br/>CausalExecution"]
    TTFM["TtfmAnalysisProvider<br/>TtfmProviderFactory"]
    JADE["JadeCapAnalysisProvider<br/>JadeCapPatterns<br/>JadeCapAnalysisProviderFactory"]
  end

  CORE["trading-core"]
  TA4J["TA4J 0.30.1 test-scoped"]
  APP["trading-app wires via JadeCapInstallation"]

  SPI --> CORE
  TTFM --> CORE
  JADE --> CORE
  JADE -.test.-> TA4J
  APP --> JADE
  APP --> TTFM
```
