# Global Activity Diagram — End-to-End Backtest

```mermaid
flowchart TD
  START([Start Backtest]) --> CONFIG[Parse CLI arguments and configuration]
  CONFIG --> VALIDATE{Validate configuration}
  VALIDATE -->|Invalid| FAIL_CONFIG[Log error exit non-zero]
  VALIDATE -->|Valid| INIT[Initialize Spring context register beans]

  INIT --> LOAD[Load CSV fixtures and metadata]
  LOAD --> AGGREGATE[Aggregate M1->M5->H1]

  LOOP{More intervals?}
  AGGREGATE --> LOOP

  LOOP -->|Yes| SNAPSHOT[Publish MarketSnapshot]
  SNAPSHOT --> ANALYZE[Run pattern analysis outside-bar detection]
  ANALYZE --> STRATEGY[Evaluate strategy profiles entry/exit geometry]

  STRATEGY --> ARBITRATE[Arbitrate same-watermark TTFM priority 50 > JadeCap 60]
  ARBITRATE --> RISK{Risk check pass?}

  RISK -->|Reject| NO_TRADE[Record rejection continue]
  RISK -->|Allow| SIMULATE[Simulate fill at OHLC price]

  SIMULATE --> LEDGER[Update ledger fees,equity,unrealized]
  LEDGER --> FEEDBACK[Send feedback to strategy]

  FEEDBACK --> LOOP
  NO_TRADE --> LOOP

  LOOP -->|No| FINALIZE[Finalize run compute metrics]
  FINALIZE --> REPORT[Publish 9 artifacts CSV + JSONL + manifest]
  REPORT --> HASH[Compute canonical SHA-256 hash]
  HASH --> DONE([End])

  FAIL_CONFIG --> DONE
```
