# trading-app Activity Diagram — CLI Startup to Report

```mermaid
flowchart TD
  START([java -jar]) --> PARSE["Parse CLI args"]
  PARSE --> SPRING["SpringApplication.run()"]

  SPRING --> INIT["Custom Initializer"]
  INIT --> MODE{Trading mode?}
  MODE -->|BACKTEST| VAL_BACK["Validate backtesting props"]
  MODE -->|PAPER/LIVE| REJ["Reject<br/>exit with error"]

  VAL_BACK --> UNKNOWN{Unknown keys?}
  UNKNOWN -->|YES| REJ
  UNKNOWN -->|NO| BIND["Bind all @ConfigurationProperties"]

  BIND --> FILES{Fixtures exist?}
  FILES -->|NO| REJ
  FILES -->|YES| DIGEST["Compute SHA-256<br/>record InputIdentities"]

  DIGEST --> BEANS["Register singleton beans<br/>ExchangeCalendar,CsvBarSource,..."]
  BEANS --> READY["ApplicationContext ready"]

  READY --> RUN["Execute BacktestingEngine<br/>or plain replay"]
  RUN --> RESULT{Success?}
  RESULT -->|YES| REPORT["Publish 9 artifacts<br/>canonical hash"]
  RESULT -->|NO| FAIL["Publish FAILED manifest"]

  REPORT --> DONE([Exit 0])
  FAIL --> DONE_FAIL([Exit non-zero])
  REJ --> DONE_FAIL
```
