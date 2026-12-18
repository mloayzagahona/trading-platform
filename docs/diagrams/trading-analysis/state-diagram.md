# trading-analysis State Diagram — JadeCap Outside-Bar Detection

```mermaid
stateDiagram-v2
  [*] --> AWAITING_HISTORY : first bar received

  AWAITING_HISTORY --> AWAITING_HISTORY : lookback not yet full
  AWAITING_HISTORY --> AWAITING_SETUP : lookback >= threshold

  AWAITING_SETUP --> OUTSIDE_BAR_DETECTED : current bar high > prior high AND low < prior low
  AWAITING_SETUP --> AWAITING_SETUP : bar not outside

  OUTSIDE_BAR_DETECTED --> LOCATION_QUALIFIED : price within rolling extreme window
  OUTSIDE_BAR_DETECTED --> REJECTED : price outside window

  LOCATION_QUALIFIED --> [*] : emit StrategyEvidenceObservation
  REJECTED --> AWAITING_SETUP : continue monitoring
```
