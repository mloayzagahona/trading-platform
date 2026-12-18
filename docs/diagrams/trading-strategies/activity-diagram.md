# trading-strategies Activity Diagram — JadeCap Evaluation

```mermaid
flowchart TD
  START([StrategyInput received]) --> SNAP[Check MarketSnapshot]
  SNAP --> ACTIVE{Active trade?}

  ACTIVE -->|No| EVIDENCE{JadeCap evidence<br/>for outside-bar?}
  EVIDENCE -->|No| AWAIT["Remain AWAITING_SETUP<br/>return empty outcome"]
  EVIDENCE -->|Yes| EQ["Freeze EQ from evidence"]
  EQ --> SCHED["JadeCapSchedule.after(setupClose)<br/>compute entry window"]
  SCHED --> VALID{"Valid entry window?"}
  VALID -->|No| AWAIT
  VALID -->|Yes| TICK["Tick-round stop/target"]
  TICK --> INTENT["Build EntryIntent<br/>stop,target,quantity"]
  INTENT --> OUT["Return StrategyOutcome<br/>with intentions"]

  ACTIVE -->|Yes| LOAD["Load active JadeCapTrade"]
  LOAD --> INVALID{"Invalidated?<br/>Expired? Session end?"}
  INVALID -->|Yes| FLAT["Build FlattenOrder"]
  INVALID -->|No| OHLC["Check OHLC against<br/>stop and target levels"]

  OHLC --> STOP{"Stop touched<br/>first?"}
  STOP -->|Yes| S_ORDER["Build ProtectiveStopOrder"]
  STOP -->|No| TARGET{"Target touched?"}
  TARGET -->|Yes| T_ORDER["Build TargetLimitOrder"]
  TARGET -->|No| MONITOR["Monitor<br/>return empty outcome"]

  FEEDBACK["Process ExecutionReport<br/>FULL_FILL / REJECTED / CANCEL_ACK / FLAT_CONFIRMED"]

  OUT --> FEEDBACK
  FLAT --> FEEDBACK
  S_ORDER --> FEEDBACK
  T_ORDER --> FEEDBACK
  MONITOR --> FEEDBACK
  AWAIT --> FEEDBACK
  FEEDBACK --> END([End])
```
