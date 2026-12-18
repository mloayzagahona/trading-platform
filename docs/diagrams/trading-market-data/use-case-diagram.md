# trading-market-data Use Case Diagram

```mermaid
graph LR
  subgraph Actors
    USER["Operator"]
    SYSTEM["Backtest Engine"]
  end

  subgraph "trading-market-data"
    UC1["Read CSV fixture"]
    UC2["Validate schema"]
    UC3["Validate tick alignment"]
    UC4["Validate timestamp order"]
    UC5["Detect gaps"]
    UC6["Filter holidays"]
    UC7["Aggregate M1->M5->H1"]
    UC8["Build ExchangeCalendar"]
    UC9["Lookup instrument metadata"]
  end

  USER --> UC1
  SYSTEM --> UC7
  UC1 --> UC2 & UC3 & UC4 & UC5 & UC6
  UC2 --> UC7
  UC7 --> UC8
  UC8 --> UC9
```
