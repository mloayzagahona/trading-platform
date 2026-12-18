# trading-backtesting State Diagram

## WorkingOrder Lifecycle

```mermaid
stateDiagram-v2
  [*] --> CREATED : submitEntry or submitProtective
  CREATED --> PENDING : assigned to internal queue
  PENDING --> ACTIVE : protective order attached to position
  PENDING --> FILLED : fill at OHLC price
  PENDING --> EXPIRED : past expiresAt
  PENDING --> CANCELLED : cancel request
  ACTIVE --> FILLED : fill at OHLC price
  ACTIVE --> CANCELLED_ON_FLAT : position closed
  ACTIVE --> CANCELLED_END_OF_DATA : stream ended
  FILLED --> [*]
  EXPIRED --> [*]
  CANCELLED --> [*]
  CANCELLED_ON_FLAT --> [*]
  CANCELLED_END_OF_DATA --> [*]
```

## SignalState (Arbitration + Risk)

```mermaid
stateDiagram-v2
  [*] --> ARBITRATING : intent created
  ARBITRATING --> SELECTED : arbiter approves
  ARBITRATING --> REJECTED_OPPOSING : opposing batch
  ARBITRATING --> REJECTED_EXPOSURE : contract exposed
  ARBITRATING --> REJECTED_PRIORITY : lower priority

  SELECTED --> RISK_PASSED : risk manager allows
  SELECTED --> RISK_FAILED : risk manager rejects

  RISK_PASSED --> [*] : order submitted to simulator
  RISK_FAILED --> [*]
  REJECTED_OPPOSING --> [*]
  REJECTED_EXPOSURE --> [*]
  REJECTED_PRIORITY --> [*]
```
