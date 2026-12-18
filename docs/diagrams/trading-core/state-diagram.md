# trading-core State Diagrams

## OrderStatus State Machine

```mermaid
stateDiagram-v2
  [*] --> PENDING : order created
  PENDING --> SUBMITTED : accepted by simulator
  SUBMITTED --> PARTIAL_FILL : partial execution
  SUBMITTED --> FULL_FILL : complete execution
  SUBMITTED --> REJECTED : risk rejects
  SUBMITTED --> CANCELLED : cancel request
  PARTIAL_FILL --> FULL_FILL : remainder fills
  PARTIAL_FILL --> CANCELLED : cancel request
  FULL_FILL --> [*]
  REJECTED --> [*]
  CANCELLED --> [*]
```

## ArbitrationStatus

```mermaid
stateDiagram-v2
  [*] --> WINNER : highest priority or sole intent
  [*] --> REJECTED : risk rejects or unsupported direction
  [*] --> OPPOSED : opposing batch exists
  WINNER --> [*]
  REJECTED --> [*]
  OPPOSED --> [*]
```

## RiskStatus

```mermaid
stateDiagram-v2
  [*] --> ALLOW : passes validation
  [*] --> REJECT_CAPACITY : exceeds capacity
  [*] --> REJECT_EXPIRED : past expiry
  [*] --> REJECT_PRICE : off-tick price
  ALLOW --> [*]
  REJECT_CAPACITY --> [*]
  REJECT_EXPIRED --> [*]
  REJECT_PRICE --> [*]
```
