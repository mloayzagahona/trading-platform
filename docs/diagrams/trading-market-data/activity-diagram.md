# trading-market-data Activity Diagram — Data Pipeline

```mermaid
flowchart TD
  START([Start ingestion]) --> OPEN[Open CSV with metadata]
  OPEN --> HEADER[Parse header row]
  HEADER --> SCHEMA{Schema matches definition?}
  SCHEMA -->|NO| SCHEMA_ERROR[Reject schema error]
  SCHEMA -->|YES| LOOP{More rows?}

  LOOP -->|Yes| READ[Read raw CSV row]
  READ --> PARSE[Parse fields timestamp,open,high,low,close,volume]

  PARSE --> TICK{Price on tick?}
  TICK -->|NO| TICK_ERROR[Log off-tick reject row]
  TICK -->|YES| ORDER{Correct order?}

  ORDER -->|NO| ORDER_ERROR[Log out-of-order reject]
  ORDER -->|YES| GAP{Active minute<br/>missing?}

  GAP -->|YES| GAP_ERROR[Log strict replay gap]
  GAP -->|NO| HOLIDAY{Holiday<br/>closure?}

  HOLIDAY -->|YES| SKIP["Skip row<br/>mark scheduled closure"]
  HOLIDAY -->|NO| BUFFER[Accumulate to M1 bucket]

  BUFFER --> LOOP
  TICK_ERROR --> LOOP
  ORDER_ERROR --> LOOP
  GAP_ERROR --> LOOP
  SKIP --> LOOP

  LOOP -->|No| BUCKET["Close M1 buckets"]
  BUCKET --> ROLL5["Roll up M5"]
  ROLL5 --> ROLL1["Roll up H1"]
  ROLL1 --> EMIT["Emit BarClosed records"]
  EMIT --> END([End])

  SCHEMA_ERROR --> END
```
