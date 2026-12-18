# trading-market-data State Diagram — Validation Pipeline

```mermaid
stateDiagram-v2
  [*] --> ROW_READ : read next CSV row
  ROW_READ --> SCHEMA_CHECK : apply schema validator
  SCHEMA_CHECK --> SCHEMA_FAIL : wrong columns or types
  SCHEMA_CHECK --> TICK_CHECK : schema passes

  TICK_CHECK --> TICK_FAIL : off-tick value
  TICK_CHECK --> SEQUENCE_CHECK : tick passes

  SEQUENCE_CHECK --> SEQUENCE_FAIL : duplicate or out-of-order
  SEQUENCE_CHECK --> GAP_CHECK : sequence passes

  GAP_CHECK --> GAP_FAIL : missing active minute
  GAP_CHECK --> HOLIDAY_CHECK : no gap

  HOLIDAY_CHECK --> HOLIDAY_SKIP : scheduled holiday
  HOLIDAY_CHECK --> AGGREGATE : trading day

  AGGREGATE --> ROW_READ
  HOLIDAY_SKIP --> ROW_READ
  SCHEMA_FAIL --> [*]
  TICK_FAIL --> [*]
  SEQUENCE_FAIL --> [*]
  GAP_FAIL --> [*]

  AGGREGATE --> [*] : end-of-file
```
