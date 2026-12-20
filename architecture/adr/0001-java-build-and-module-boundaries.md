# ADR 0001: Java build and module boundaries

**Status:** Accepted for P0

Use a single Maven reactor under `com.melg.trading`. The six modules follow the POC architecture: `trading-core` holds JDK-only domain contracts; `trading-market-data`, `trading-analysis`, `trading-strategies`, and `trading-backtesting` may depend on core but do not reference other engines' implementations. `trading-app` is the Spring composition root. Use Maven Enforcer for the dependency graph and version convergence, and ArchUnit for compiled type references.

The foundation compatibility checks ran on Java 25.0.1 with Maven Wrapper 3.3.4, Maven 3.9.11, Spring Boot 4.2.0, and TA4J 0.30.1. The build uses JUnit 6 through the Spring Boot BOM and pins ArchUnit to 1.5.1. At the foundation stage, TA4J was test-scoped in `trading-analysis`; the compatibility test checked the decimal moving average of two known prices. D5 added a production analysis adapter, so `trading-analysis` now declares TA4J as a production-scoped dependency. TA4J remains outside `trading-core`.

A single Maven module would still allow package checks but would not verify the POC's build-time dependency boundaries. Separate deployables are unnecessary for the one-JVM runtime.
