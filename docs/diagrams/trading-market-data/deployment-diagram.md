# trading-market-data Deployment Artifacts

```mermaid
graph LR
  subgraph "trading-market-data JAR"
    CLASSES["CsvRowReader<br/>CsvSchemaValidator<br/>TickValidator<br/>TimestampSequencer"]
    CALENDAR["ExchangeCalendar<br/>InstrumentMetadata<br/>Session"]
    AGG["BarAggregationImpl<br/>GapDetector<br/>HolidayFilter"]
  end

  CORE["trading-core<br/>CandleBar,MarketSnapshot"]
  APP["trading-app<br/>Spring wires beans"]
  FS["Local FS CSV fixtures"]

  FS --> CLASSES
  CLASSES --> CALENDAR
  CALENDAR --> AGG
  AGG --> CORE
  APP --> CALENDAR
  APP --> AGG
```
