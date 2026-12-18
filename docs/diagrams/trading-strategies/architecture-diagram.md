# trading-strategies Architecture Diagram

```mermaid
graph TB
  subgraph "Strategy SPI"
    API["StrategyApi contract"]
    PROVIDER["StrategyProvider factory"]
    INSTANCE["StrategyInstance stateful"]
  end

  subgraph "TTFM Restricted"
    TTFM_EVAL["TtfmEvaluator<br/>swing-based setup"]
    TTFM_ENTRY["TtfmEntry<br/>stop and target geometry"]
    TTFM_INTENT["EntryIntent<br/>risk/quantity calculated"]
  end

  subgraph "JadeCap Outside-Bar"
    JADE_DETECT["JadeCapAnalysisProvider<br/>evidence"]
    JADE_ENTRY["JadeCapEntry<br/>EQ freeze, tick round"]
    JADE_SCHED["JadeCapSchedule<br/>H1 setup, M5 holding"]
    JADE_TRADE["JadeCapTrade<br/>ACTIVE, ENTRY_ARMED, etc"]
    JADE_MGMT["Management orders<br/>3R target, one-tick stop"]
  end

  subgraph "Core Contracts"
    INPUT["StrategyInput"]
    OUTCOME["StrategyOutcome"]
  end

  PROVIDER --> INSTANCE
  INSTANCE --> API
  API --> INPUT
  INSTANCE --> TTFM_EVAL & JADE_DETECT
  TTFM_EVAL --> TTFM_ENTRY
  TTFM_ENTRY --> TTFM_INTENT
  JADE_DETECT --> JADE_ENTRY
  JADE_ENTRY --> JADE_SCHED
  JADE_SCHED --> JADE_TRADE
  JADE_TRADE --> JADE_MGMT
  TTFM_INTENT --> OUTCOME
  JADE_MGMT --> OUTCOME
```
