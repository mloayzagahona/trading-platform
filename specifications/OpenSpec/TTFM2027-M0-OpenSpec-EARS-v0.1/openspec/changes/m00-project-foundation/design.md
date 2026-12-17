# M0 Technical Design v0.1
## Context and goals
M0 is an empty but verifiable modular monolith. No signals, orders, historical feed, schema or broker implementation. Master strategy v0.7 is normative for trading semantics; this design governs engineering only.
## Decisions and module graph
Direct internal compile dependencies (all other edges forbidden; test dependencies obey same rule except approved architecture test fixtures):

| Module (trading- prefix) | Allowed direct dependencies |
|---|---|
| domain | None |
| market-data | domain |
| components | domain, market-data |
| risk | domain |
| strategies | domain, components, risk, market-data |
| execution | domain |
| backtesting | domain, strategies, execution, market-data |
| observability | domain |
| persistence | domain |
| app | domain, market-data, components, risk, strategies, execution, backtesting, observability, persistence |

```mermaid
flowchart TD
 market_data --> domain
 components --> domain
 components --> market_data
 risk --> domain
 strategies --> domain
 strategies --> components
 strategies --> risk
 strategies --> market_data
 execution --> domain
 backtesting --> domain
 backtesting --> strategies
 backtesting --> execution
 backtesting --> market_data
 observability --> domain
 persistence --> domain
 app --> domain
 app --> market_data
 app --> components
 app --> risk
 app --> strategies
 app --> execution
 app --> backtesting
 app --> observability
 app --> persistence
```
Parent POM packaging pom; child modules jar; app alone applies Boot repackage. Aggregate coverage may use a separate report-only profile/module if approved; it is not a runtime module. No Spring annotations in domain, components, strategies or risk. Persistence and execution expose adapters behind project-owned ports in domain when later needed. No placeholder business APIs solely to satisfy future milestones.
## Build and dependency management
Use Maven Wrapper with exact distribution and checksum; enforce Java [25,26), Maven exact approved version, compiler release 25, UTF-8. Boot BOM manages compatible libraries; explicitly pin TA4J and plugins. Record effective POM, dependency tree, licenses and compatibility evidence. No dynamic versions or snapshots. Dependency convergence exceptions require a dated ADR and owner. Use JUnit Jupiter 5 explicitly: verify compatibility with Boot 4 managed test dependencies; do not silently upgrade to JUnit 6. Mockito, JaCoCo and ArchUnit must support Java 25 bytecode. No exact versions asserted until checked. Use Surefire for *Test, Failsafe for *IT; fail on test errors. Empty scaffold modules may have zero tests only with explicit inventory; app and architecture tests must execute.
## Quality and precision
JaCoCo per-class branch gate 0.90 for designated critical rule classes once introduced; M0 has no trading-rule classes, so demonstrate gate with isolated fixtures and report NOT_APPLICABLE for trading coverage. Aggregate XML/HTML; report-only module if needed. Pin formatter and static analysis tools after compatibility check. ArchUnit checks packages and dependencies; supplement with source/bytecode rules for double/float price APIs, BigDecimal(double), ambient time and random IDs. Exact ticks or BigDecimal; use decimal strings, compareTo, explicit rounding at boundaries. TA4J adapter may use library Num internally only after later precision review; no double conversion in trading price paths. M0 does not implement these calculations.
## Runtime and configuration
Only app has Spring Boot startup, validated configuration and local Actuator health. Proposed property trading.mode=BACKTEST; reject PAPER/LIVE and unknown values; no broker adapters exist. No database auto-configuration requiring a connection, no external exporter, no market-data fetch. Bind management to loopback by default and expose health only. No credentials in examples. Future M14 owns audit persistence and metrics; M16 owns paper adapter.
## CI and security
Proposed GitHub Actions (confirm provider before implementation). PR and protected branch push; JDK 25; wrapper clean verify; read-only permissions; pin actions to reviewed commit SHA; no deployment, secrets or broker access. Publish Surefire/Failsafe/JaCoCo reports with bounded retention (proposed 14 days). Required status check configured by repository administrator; do not claim branch protection from workflow alone. Dependency/secret scans and formatter checks; record approved exceptions. Reproducible archives via fixed output timestamp derived from source revision, stable inputs and pinned plugins; compare two clean builds. No claim of offline dependency resolution; offline runtime smoke test is distinct.
## Verification and rollout
Red/green/refactor for each gate; use isolated temporary fixtures for negative build tests so normal reactor remains green. Capture command, exit code, tool versions and report paths. Run strict OpenSpec validation before archive. Human approval required before implementation and archive. Rollback is reverting M0 commit; no data migrations. M1 blocked until M0 verified and archived.
## Open decisions (blocking)
Exact Boot 4.x patch, TA4J, Maven, JUnit 5, Mockito, JaCoCo, ArchUnit, Enforcer, formatter and static-analysis versions; CI provider/action SHAs; repository group/artifact/version convention; approved source document hashes. Resolve in ADRs before implementation. No external version compatibility was verified in this draft.
