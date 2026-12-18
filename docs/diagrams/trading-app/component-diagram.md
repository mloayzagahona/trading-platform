# trading-app Component Diagram

```mermaid
graph LR
  subgraph "trading-app (Spring Boot)"
    MAIN["TradingApplication<br/>@SpringBootConfiguration"]
    CONFIG["Configurations"]
    CLI["ReplayConfiguration<br/>ApplicationRunner"]

    subgraph "Bean Wiring"
      BEANS1["consoleSnapshotListener"]
      BEANS2["backtestingEngine"]
      BEANS3["strategyPlan"]
      BEANS4["strategyArbiter<br/>SameWatermarkArbiter"]
      BEANS5["strategyDelivery<br/>StrategyDelivery"]
    end

    subgraph "Configuration Properties"
      TRADE["TradingProperties"]
      STRAT["StrategyProperties"]
      BT["BacktestingProperties"]
      MD["MarketDataProperties"]
    end

    subgraph "Provider Installation"
      INSTALLED["InstalledProviders<br/>auto-registers TTFM"]
      JADE["JadeCapInstallation<br/>conditional bean registration"]
    end

    subgraph "Support"
      DIGEST["InputDigest<br/>SHA-256 file digests"]
      CALENDAR["YamlTradingSessionCalendar"]
      META["InstrumentMetadataLoader"]
    end
  end

  MAIN --> CONFIG
  CONFIG --> CLI
  CLI --> BEANS2
  BEANS2 --> BEANS3
  BEANS3 --> INSTALLED
  BEANS3 --> JADE
  TRADE --> MAIN
  STRAT --> MAIN
  BT --> MAIN
  MD --> MAIN
  MAIN --> DIGEST
  MAIN --> CALENDAR
  MAIN --> META
```
