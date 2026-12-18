# Global Deployment Diagram

```mermaid
graph TB
  subgraph "Development CI"
    DEV["Developer Workstation Java 25,Maven Wrapper 3.3.4"]
  end

  subgraph "Container Runtime"
    DOCKER["Docker Engine Linux network none"]
    subgraph "trading-app Container"
      JVM["JVM Process Spring Boot 4.2.0"]
      subgraph "Deployed Modules"
        JAR_CORE["trading-core-0.1.0-SNAPSHOT.jar"]
        JAR_MD["trading-market-data-0.1.0-SNAPSHOT.jar"]
        JAR_ANA["trading-analysis-0.1.0-SNAPSHOT.jar"]
        JAR_STR["trading-strategies-0.1.0-SNAPSHOT.jar"]
        JAR_BT["trading-backtesting-0.1.0-SNAPSHOT.jar"]
        JAR_APP["trading-app-0.1.0-SNAPSHOT.jar"]
      end
      FS["Local Filesystem CSV fixtures,reports,evidence"]
    end
  end

  subgraph "Build Artifacts"
    MAVEN["Maven Reactor pom.xml"]
    ENFORCER["Maven Enforcer dependency rules"]
    ARCHUNIT["ArchUnit compile-time checks"]
  end

  DEV --> MAVEN
  MAVEN --> ENFORCER & ARCHUNIT
  MAVEN --> JVM
  JAR_APP --> JAR_BT & JAR_STR & JAR_ANA & JAR_MD & JAR_CORE
  JVM --> FS
```
