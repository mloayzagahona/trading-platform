# trading-app State Diagram

## Application Lifecycle

```mermaid
stateDiagram-v2
  [*] --> STARTING : java -jar
  STARTING --> INITIALIZING : Spring context refresh
  INITIALIZING --> INITIALIZING : bind properties load metadata compute digests register beans
  INITIALIZING --> READY : context ready
  INITIALIZING --> FAILED : validation error<br/>missing file<br/>unknown keys

  READY --> REPLAYING : ApplicationRunner executes
  READY --> FAILED : uncaught exception

  REPLAYING --> REPLAYING : process interval evaluate strategies simulate
  REPLAYING --> COMPLETED : all intervals finished<br/>reports published
  REPLAYING --> FAILED : provider error<br/>simulation exception

  COMPLETED --> [*] : exit 0
  FAILED --> [*] : exit non-zero<br/>FAILED manifest
```
