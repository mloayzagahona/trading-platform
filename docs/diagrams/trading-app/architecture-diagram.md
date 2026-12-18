# trading-app Architecture Diagram

```mermaid
graph TB
  subgraph "Application Layer"
    APP["TradingApplication<br/>main() -> application().run(args)"]
    CLI["CommandLineRunner<br/>java -jar replay --config=..."]
  end

  subgraph "Configuration Layer"
    PROPS["@ConfigurationProperties<br/>Trading,Strategy,Backtesting,MarketData"]
    WIRING["@Configuration classes<br/>Replay,Backtesting,Strategy"]
    INIT["Custom Initializer<br/>validate mode, load metadata, compute digests"]
  end

  subgraph "Provider Layer"
    TTFM_PROV["TTFM Providers<br/>auto-registered"]
    JADE_PROV["JadeCap Providers<br/>conditional on enabled-profile-ids"]
  end

  subgraph "Engine Layer"
    ENGINE["BacktestingEngine"]
    COORD["ReplayCoordinator"]
    SIM["ExecutionSimulator"]
  end

  APP --> CLI
  CLI --> PROPS
  PROPS --> INIT
  INIT --> WIRING
  WIRING --> TTFM_PROV & JADE_PROV
  WIRING --> ENGINE
  TTFM_PROV --> ENGINE
  JADE_PROV --> ENGINE
  ENGINE --> COORD
  ENGINE --> SIM
```
