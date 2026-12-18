# trading-strategies Component Diagram

```mermaid
graph LR
  subgraph "trading-strategies"
    subgraph "Strategy SPI"
      SP["interface StrategyProvider<br/>create(config)->instances"]
      SI["interface StrategyInstance<br/>onSnapshot(input)->outcome"]
      SD["StrategyDescriptor<br/>id,version,priority"]
    end

    subgraph "TTFM Profile"
      TTFM_P["TtfmStrategyProvider"]
      TTFM_I["TtfmStrategyInstance"]
      TTFM_ENTRY["TtfmEntry<br/>stop,target setup"]
      TTFM_EVAL["TtfmEvaluator<br/>causal inputs"]
    end

    subgraph "JadeCap Profile"
      JADE_P["JadeCapStrategyProvider"]
      JADE_I["JadeCapStrategyInstance"]
      JADE_ENTRY["JadeCapEntry<br/>EQ,tick-rounded"]
      JADE_SCHED["JadeCapSchedule<br/>H1/M5 intervals"]
      JADE_TRADE["JadeCapTrade<br/>fill feedback state"]
      JADE_PROFILE["JadeCapProfileConfig<br/>lookback,enabled"]
    end

    SP --> SI
    TTFM_P --> SP
    JADE_P --> SP
    TTFM_I --> SI
    JADE_I --> SI
    JADE_I --> JADE_ENTRY
    JADE_I --> JADE_SCHED
    JADE_I --> JADE_TRADE
    JADE_ENTRY --> JADE_PROFILE
  end

  CORE["trading-core StrategyApi<br/>StrategyInput,StrategyOutcome"]
  SI --> CORE
```
