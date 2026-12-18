# Global Use Case Diagram

```mermaid
graph LR
  subgraph Actors
    OP["Operator"]
    EVAL["Evaluator"]
    DEV["Strategy Developer"]
    MAINT["Maintainer"]
  end

  subgraph "Backtest System"
    UC1["Run synthetic backtest"]
    UC2["Configure strategy profiles"]
    UC3["Export deterministic fixtures"]
    UC4["Evaluate POC evidence"]
    UC5["Review architecture"]
    UC6["Verify coverage gates"]
    UC7["Publish evidence bundle"]
    UC8["Recommend GO / NO-GO"]
  end

  subgraph "Data Reports"
    DATA["CSV fixtures"]
    RPT["Report artifacts"]
    EVI["Evidence record"]
  end

  OP --> UC1 & UC2
  EVAL --> UC4 & UC7 & UC8
  DEV --> UC2 & UC3
  MAINT --> UC5 & UC6 & UC8

  UC1 --> DATA & RPT
  UC3 --> DATA
  UC4 --> EVI
  UC7 --> EVI
```
