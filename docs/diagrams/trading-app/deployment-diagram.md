# trading-app Deployment Diagram

```mermaid
graph TB
  subgraph "Build Phase"
    MAVEN["mvnw package"]
    JAR["trading-app-0.1.0-SNAPSHOT.jar<br/>fat jar with all modules"]
  end

  subgraph "Runtime Environment"
    JAVA["Java 25 JVM"]
    SPRING["Spring Boot 4.2.0<br/>ApplicationContext"]
  end

  subgraph "Container"
    OPT["--network none OR<br/>unshare --net"]
    subgraph "Isolated Process"
      APP["trading-app process"]
      FS["Local FS<br/>CSV fixtures,output"]
    end
  end

  subgraph "Inputs"
    FIXTURES["CSV fixtures<br/>metadata, calendar"]
    CONFIG["application.yml<br/>CLI arguments"]
  end

  subgraph "Outputs"
    REPORTS["Run directory<br/>9 artifacts + manifest"]
    LOGS["stdout/stderr<br/>provenance"]
  end

  MAVEN --> JAR
  JAR --> JAVA
  JAVA --> SPRING
  SPRING --> APP
  FIXTURES --> FS
  CONFIG --> FS
  APP --> FS
  FS --> REPORTS
  APP --> LOGS
```
