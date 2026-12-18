# trading-strategies State Diagram — JadeCap Trade Lifecycle

```mermaid
stateDiagram-v2
  [*] --> AWAITING_SETUP : strategy initialized

  AWAITING_SETUP --> AWAITING_SETUP : bar not outside
  AWAITING_SETUP --> SETUP_DETECTED : outside-bar evidence

  SETUP_DETECTED --> ENTRY_ARMED : entry window computed<br/>EQ frozen
  SETUP_DETECTED --> AWAITING_SETUP : setup invalidated

  ENTRY_ARMED --> ENTRY_FILLED : FULL_FILL report
  ENTRY_ARMED --> ENTRY_REJECTED : REJECTED report
  ENTRY_ARMED --> CANCELLED : CANCEL_ACKNOWLEDGED

  ENTRY_FILLED --> LONG_ACTIVE : filled long
  ENTRY_FILLED --> SHORT_ACTIVE : filled short

  LONG_ACTIVE --> STOP_EXIT : protective stop touched
  LONG_ACTIVE --> TARGET_EXIT : target limit touched
  LONG_ACTIVE --> FLAT : session end flatten
  LONG_ACTIVE --> LONG_ACTIVE : next snapshot, monitor

  SHORT_ACTIVE --> STOP_EXIT : protective stop touched
  SHORT_ACTIVE --> TARGET_EXIT : target limit touched
  SHORT_ACTIVE --> FLAT : session end flatten
  SHORT_ACTIVE --> SHORT_ACTIVE : next snapshot, monitor

  STOP_EXIT --> [*]
  TARGET_EXIT --> [*]
  FLAT --> [*]
  ENTRY_REJECTED --> [*]
  CANCELLED --> [*]
```
