# trading-app Sequence Diagram — Application Startup

```mermaid
sequenceDiagram
  actor Operator
  participant JVM as Java Process
  participant Spring as SpringApplication
  participant Init as CustomInitializer
  participant App as TradingApplication
  participant Replay as ReplayConfiguration
  participant Engine as BacktestingEngine
  participant Coord as ReplayCoordinator

  Operator->>JVM: java -jar trading-app.jar replay --config=...
  JVM->>Spring: SpringApplication.run()

  Spring->>Init: refresh() -> custom initializer
  Init->>Init: bind TradingProperties -> BACKTEST mode
  Init->>Init: bind BacktestingProperties -> rejectUnknownKeys
  Init->>Init: bind StrategyProperties
  Init->>Init: bind MarketDataProperties
  Init->>Init: load instrument metadata
  Init->>Init: load calendar YAML
  Init->>Init: compute SHA-256 digests
  Init->>Init: register singleton beans<br/>ExchangeCalendar, CsvBarSource, SessionBarAggregator

  Init-->>Spring: context ready
  Spring->>App: @SpringBootConfiguration initialized

  App->>Replay: replay ApplicationRunner
  Replay->>App: check backtesting enabled
  alt Backtesting enabled
    Replay->>Engine: BacktestRequest from properties
    Engine->>Coord: replay()
    Coord->>Coord: process CSV -> aggregate -> evaluate
    Coord-->>Replay: BacktestResult
    Replay-->>Operator: run directory + evidence
  else Plain replay
    Coord->>Coord: publish snapshots only
    Coord-->>Replay: done
  end
```
