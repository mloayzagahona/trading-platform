# trading-market-data Architecture Diagram

```mermaid
graph TB
  subgraph "Ingestion Pipeline"
    SOURCE["CSV files<br/>tick-level or OHLC"]
    READER["CsvRowReader pluggable delimiters"]
    VALIDATOR["Schema + Tick + Timestamp validators"]
    FILTER["HolidayFilter + GapDetector"]
  end

  subgraph "Aggregation Engine"
    M1["M1 bars<br/>minute buckets"]
    M5["M5 bars<br/>5-minute buckets"]
    H1["H1 bars<br/>hour buckets"]
    BOUNDARY["SessionBoundary<br/>detects reopen"]
  end

  subgraph "Core Contracts"
    BAR["CandleBar record"]
    SNAPSHOT["MarketSnapshot record"]
  end

  SOURCE --> READER
  READER --> VALIDATOR
  VALIDATOR --> FILTER
  FILTER --> M1
  M1 --> M5
  M5 --> H1
  BOUNDARY --> M1 & M5 & H1
  H1 --> BAR
  BAR --> SNAPSHOT
```
