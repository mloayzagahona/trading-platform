# trading-app Use Case Diagram

```mermaid
graph LR
  subgraph Actors
    DEV["Developer"]
    OPER["Operator"]
    EVAL["Evaluator"]
  end

  subgraph "trading-app"
    UC1["Run BACKTEST mode"]
    UC2["Configure via YAML<br/>properties"]
    UC3["Install TTFM providers"]
    UC4["Install JadeCap providers<br/>conditional"]
    UC5["Wire Spring beans"]
    UC6["Orchestrate replay"]
    UC7["Collect provenance"]
    UC8["Publish run directory"]
    UC9["Network isolation"]
  end

  DEV --> UC3 & UC4 & UC5
  OPER --> UC1 & UC2 & UC6
  EVAL --> UC7 & UC8 & UC9

  UC1 --> UC6
  UC6 --> UC7
  UC7 --> UC8
  UC2 --> UC1
```
