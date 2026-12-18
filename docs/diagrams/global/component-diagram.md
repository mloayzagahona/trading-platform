# Global Component Diagram

```mermaid
graph LR
  subgraph "Maven Reactor"
    CORE["trading-core JDK-only domain contracts"]
    MD["trading-market-data CSV,calendar,aggregation"]
    ANA["trading-analysis Provider SPI,detectors"]
    STR["trading-strategies Strategy profiles,entries/exits"]
    BT["trading-backtesting Simulator,ledger,reports"]
    APP["trading-app Spring Boot composition root"]
  end

  MD  --> CORE
  ANA --> CORE
  STR --> CORE
  BT  --> CORE
  APP --> CORE
  APP --> MD
  APP --> ANA
  APP --> STR
  APP --> BT

  subgraph "External Libraries"
    JDK["JDK 25"]
    SPRING["Spring Boot 4.2.0"]
    TA4J["TA4J 0.30.1"]
    JUNIT["JUnit 6"]
  end

  CORE --> JDK
  APP --> SPRING
  ANA --> TA4J
```
