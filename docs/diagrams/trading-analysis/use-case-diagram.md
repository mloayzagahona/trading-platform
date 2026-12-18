# trading-analysis Use Case Diagram

```mermaid
graph LR
  subgraph Actors
    ENGINE["Backtest Engine"]
    DEV["Strategy Developer"]
  end

  subgraph "trading-analysis"
    UC1["Register AnalysisProvider"]
    UC2["Resolve providers by plan"]
    UC3["Detect TTFM swing patterns"]
    UC4["Detect JadeCap outside-bar"]
    UC5["Evaluate rolling-extreme location"]
    UC6["Build StrategyEvidenceObservation"]
    UC7["Enforce SPI version compatibility"]
  end

  ENGINE --> UC2 & UC6 & UC7
  DEV --> UC1 & UC3 & UC4 & UC5

  UC2 --> UC3 & UC4
  UC4 --> UC5
  UC5 --> UC6
```
