# Global State Diagram

## Backtest Run Lifecycle

```mermaid
stateDiagram-v2
  [*] --> PREPARING : java -jar replay
  PREPARING --> PREPARING : Load configuration Bind providers Resolve plan
  PREPARING --> RUNNING : Configuration valid Allocations ready
  PREPARING --> FAILED : Configuration error Provider missing Cycle detected

  RUNNING --> RUNNING : Process interval Aggregate snapshot Evaluate strategy Simulate orders
  RUNNING --> COMPLETED : All intervals processed Finalization complete
  RUNNING --> FAILED : Uncaught exception Provider error

  COMPLETED --> [*] : Publish artifacts
  FAILED --> [*] : Emit FAILED manifest
```

## Order Status State Machine

```mermaid
stateDiagram-v2
  [*] --> PENDING : Strategy creates order
  PENDING --> SUBMITTED : Simulation accepts
  SUBMITTED --> PARTIAL_FILL : Partial execution
  PARTIAL_FILL --> FULL_FILL : Remainder fills
  PARTIAL_FILL --> CANCELLED : Cancel request
  SUBMITTED --> FULL_FILL : Complete execution
  SUBMITTED --> REJECTED : Risk rejects
  SUBMITTED --> CANCELLED : Cancel request
  FULL_FILL --> [*]
  REJECTED --> [*]
  CANCELLED --> [*]
```
