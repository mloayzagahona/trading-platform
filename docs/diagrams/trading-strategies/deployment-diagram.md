# trading-strategies Deployment Artifacts

```mermaid
graph LR
  subgraph "trading-strategies JAR"
    SPI["StrategyProvider<br/>StrategyInstance<br/>StrategyDescriptor"]
    TTFM["TtfmStrategyProvider<br/>TtfmStrategyInstance<br/>TtfmEntry<br/>TtfmEvaluator"]
    JADE["JadeCapStrategyProvider<br/>JadeCapStrategyInstance<br/>JadeCapEntry<br/>JadeCapSchedule<br/>JadeCapTrade<br/>JadeCapProfileConfig"]
  end

  CORE["trading-core StrategyApi"]
  ANALYSIS["trading-analysis JadeCap evidence"]
  APP["trading-app JadeCapInstallation"]

  SPI --> CORE
  TTFM --> SPI
  TTFM --> CORE
  JADE --> SPI
  JADE --> CORE
  JADE --> ANALYSIS
  APP --> JADE
  APP --> TTFM
```
