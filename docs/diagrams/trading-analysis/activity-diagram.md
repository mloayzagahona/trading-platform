# trading-analysis Activity Diagram — Analysis Evaluation

```mermaid
flowchart TD
  START([Snapshot published]) --> RECEIVE[Receive MarketSnapshot]
  RECEIVE --> RESOLVE[Resolve registered providers by plan]

  LOOP{More providers?}
  RESOLVE --> LOOP

  LOOP -->|Yes| PROVIDER[Select next AnalysisProvider]
  PROVIDER --> EVAL[Provider.evaluate(snapshot)]

  EVAL --> TYPE{"Provider type?"}
  TYPE -->|TTFM| SWING["Detect swing highs/lows<br/>from current bar context"]
  TYPE -->|JadeCap| JADE["Check outside-bar predicate<br/>rolling-extreme location"]

  SWING --> OBS1["Build SwingObservation"]
  JADE --> OBS2["Build EvidenceObservation<br/>with EQ freeze"]

  OBS1 --> COLLECT[Collect to observation set]
  OBS2 --> COLLECT
  COLLECT --> LOOP

  LOOP -->|No| ORDER["Order observations<br/>causal/prefix-invariant"]
  ORDER --> EMIT["Emit ordered observations<br/>to strategy layer"]
  EMIT --> END([End])
```
