# trading-market-data Component Diagram

```mermaid
graph LR
  subgraph "trading-market-data"
    CSV["CsvRowReader CSV -> Bar"]
    SCHEMA["CsvSchemaValidator columns,types,required"]
    TICK["TickValidator minTick,snap"]
    SEQUENCER["TimestampSequencer order,duplicates"]

    META["InstrumentMetadata symbol,exchange,priceStep"]
    CALENDAR["ExchangeCalendar sessionFor(instant)"]
    AGG["BarAggregation M1->M5->H1"]
    RANGE["ReplayRangeBuilder start,end inclusive"]

    GAP["GapDetector missing active minutes"]
    HOLIDAY["HolidayFilter scheduled closures"]
  end

  subgraph "Depends on trading-core"
    CORE["CandleBar<br/>MarketSnapshot<br/>BarAggregation interface"]
  end

  CSV --> SCHEMA
  CSV --> TICK
  CSV --> SEQUENCER
  SCHEMA --> META
  TICK --> META
  SEQUENCER --> META
  AGG --> CALENDAR
  GAP --> CALENDAR
  HOLIDAY --> CALENDAR
  AGG --> CORE
  META --> CORE
```
