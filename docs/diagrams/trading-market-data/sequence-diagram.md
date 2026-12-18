# trading-market-data Sequence Diagram — CSV Ingestion

```mermaid
sequenceDiagram
  participant App as TradingApplication
  participant Reader as CsvRowReader
  participant Schema as CsvSchemaValidator
  participant Tick as TickValidator
  participant Seq as TimestampSequencer
  participant Gap as GapDetector
  participant Holiday as HolidayFilter
  participant Agg as BarAggregator
  participant Cal as ExchangeCalendar

  App->>Reader: open(filePath, metadata)
  Reader->>Schema: validate(columns, types)
  Schema-->>Reader: schema OK / error

  loop Each row
    Reader->>Tick: validate(price, metadata.priceStep)
    Tick-->>Reader: snapped price / off-tick error
    Reader->>Seq: validate(timestamp, previous)
    Seq-->>Reader: ordered / duplicate / out-of-order error
    Reader->>Gap: checkActiveMinute(timestamp, calendar)
    Gap-->>Reader: active / missing gap
    Reader->>Holiday: isHoliday(timestamp)
    Holiday-->>Reader: tradingDay / holiday skip
  end

  Reader->>Agg: collectBars(rows)
  Agg->>Cal: sessionBoundaries(range)
  Cal-->>Agg: open/close/scheduled closures
  Agg->>Agg: bucket M1->M5->H1
  Agg-->>App: List<BarClosed>
```
