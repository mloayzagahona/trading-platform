# MELG Trading Platform — UML Diagrams

This directory contains Mermaid UML diagrams organized by module and diagram type.
All diagrams are written in [Mermaid](https://mermaid.js.org/) markdown syntax and can be rendered by any Mermaid-compatible viewer (GitHub, GitLab, VS Code, Typora, etc.).

## Navigation

### Global Diagrams (Cross-module)
Located in `global/`:

| Diagram | File |
|---------|------|
| Component Diagram | [global/component-diagram.md](global/component-diagram.md) |
| Architecture Diagram | [global/architecture-diagram.md](global/architecture-diagram.md) |
| Deployment Diagram | [global/deployment-diagram.md](global/deployment-diagram.md) |
| Sequence Diagram | [global/sequence-diagram.md](global/sequence-diagram.md) |
| State Diagram | [global/state-diagram.md](global/state-diagram.md) |
| Activity Diagram | [global/activity-diagram.md](global/activity-diagram.md) |
| Use Case Diagram | [global/use-case-diagram.md](global/use-case-diagram.md) |

### Per-Module Diagrams

#### trading-core (JDK-only domain contracts)
Located in `trading-core/`:

| Diagram | File |
|---------|------|
| Components (records, interfaces, enums) | [trading-core/component-diagram.md](trading-core/component-diagram.md) |
| Architecture (domain SPI view) | [trading-core/architecture-diagram.md](trading-core/architecture-diagram.md) |
| Deployment (published JAR) | [trading-core/deployment-diagram.md](trading-core/deployment-diagram.md) |
| Sequence (StrategyApi contract) | [trading-core/sequence-diagram.md](trading-core/sequence-diagram.md) |
| State (OrderStatus, RiskStatus, ArbitrationStatus) | [trading-core/state-diagram.md](trading-core/state-diagram.md) |
| Activity (evaluation protocol) | [trading-core/activity-diagram.md](trading-core/activity-diagram.md) |
| Use Case | [trading-core/use-case-diagram.md](trading-core/use-case-diagram.md) |

#### trading-market-data (CSV ingestion, aggregation, calendar)
Located in `trading-market-data/`:

| Diagram | File |
|---------|------|
| Components (validators, aggregators, calendar) | [trading-market-data/component-diagram.md](trading-market-data/component-diagram.md) |
| Architecture (ingestion pipeline) | [trading-market-data/architecture-diagram.md](trading-market-data/architecture-diagram.md) |
| Deployment | [trading-market-data/deployment-diagram.md](trading-market-data/deployment-diagram.md) |
| Sequence (CSV -> Bar -> Snapshot) | [trading-market-data/sequence-diagram.md](trading-market-data/sequence-diagram.md) |
| State (validation pipeline) | [trading-market-data/state-diagram.md](trading-market-data/state-diagram.md) |
| Activity (data pipeline) | [trading-market-data/activity-diagram.md](trading-market-data/activity-diagram.md) |
| Use Case | [trading-market-data/use-case-diagram.md](trading-market-data/use-case-diagram.md) |

#### trading-analysis (pattern detection, causal providers)
Located in `trading-analysis/`:

| Diagram | File |
|---------|------|
| Components (SPI + TTFM + JadeCap providers) | [trading-analysis/component-diagram.md](trading-analysis/component-diagram.md) |
| Architecture | [trading-analysis/architecture-diagram.md](trading-analysis/architecture-diagram.md) |
| Deployment | [trading-analysis/deployment-diagram.md](trading-analysis/deployment-diagram.md) |
| Sequence (provider evaluation DAG) | [trading-analysis/sequence-diagram.md](trading-analysis/sequence-diagram.md) |
| State (JadeCap outside-bar detection) | [trading-analysis/state-diagram.md](trading-analysis/state-diagram.md) |
| Activity | [trading-analysis/activity-diagram.md](trading-analysis/activity-diagram.md) |
| Use Case | [trading-analysis/use-case-diagram.md](trading-analysis/use-case-diagram.md) |

#### trading-strategies (TTFM + JadeCap profiles)
Located in `trading-strategies/`:

| Diagram | File |
|---------|------|
| Components | [trading-strategies/component-diagram.md](trading-strategies/component-diagram.md) |
| Architecture (TTFM vs JadeCap) | [trading-strategies/architecture-diagram.md](trading-strategies/architecture-diagram.md) |
| Deployment | [trading-strategies/deployment-diagram.md](trading-strategies/deployment-diagram.md) |
| Sequence (JadeCap trade lifecycle) | [trading-strategies/sequence-diagram.md](trading-strategies/sequence-diagram.md) |
| State (JadeCap trade states) | [trading-strategies/state-diagram.md](trading-strategies/state-diagram.md) |
| Activity (JadeCap evaluation) | [trading-strategies/activity-diagram.md](trading-strategies/activity-diagram.md) |
| Use Case | [trading-strategies/use-case-diagram.md](trading-strategies/use-case-diagram.md) |

#### trading-backtesting (simulator, ledger, reports)
Located in `trading-backtesting/`:

| Diagram | File |
|---------|------|
| Components | [trading-backtesting/component-diagram.md](trading-backtesting/component-diagram.md) |
| Architecture | [trading-backtesting/architecture-diagram.md](trading-backtesting/architecture-diagram.md) |
| Deployment | [trading-backtesting/deployment-diagram.md](trading-backtesting/deployment-diagram.md) |
| Sequence (execution loop) | [trading-backtesting/sequence-diagram.md](trading-backtesting/sequence-diagram.md) |
| State (WorkingOrder, SignalState) | [trading-backtesting/state-diagram.md](trading-backtesting/state-diagram.md) |
| Activity (per-snapshot evaluation) | [trading-backtesting/activity-diagram.md](trading-backtesting/activity-diagram.md) |
| Use Case | [trading-backtesting/use-case-diagram.md](trading-backtesting/use-case-diagram.md) |

#### trading-app (Spring Boot composition)
Located in `trading-app/`:

| Diagram | File |
|---------|------|
| Components (beans, config, wiring) | [trading-app/component-diagram.md](trading-app/component-diagram.md) |
| Architecture | [trading-app/architecture-diagram.md](trading-app/architecture-diagram.md) |
| Deployment (fat JAR, container, network isolation) | [trading-app/deployment-diagram.md](trading-app/deployment-diagram.md) |
| Sequence (startup -> replay) | [trading-app/sequence-diagram.md](trading-app/sequence-diagram.md) |
| State (application lifecycle) | [trading-app/state-diagram.md](trading-app/state-diagram.md) |
| Activity (CLI startup to report) | [trading-app/activity-diagram.md](trading-app/activity-diagram.md) |
| Use Case | [trading-app/use-case-diagram.md](trading-app/use-case-diagram.md) |

## Statistics

- **Total diagrams:** 49 (7 global + 7 per module × 6 modules)
- **Diagram types covered:** Component, Architecture, Deployment, Sequence, State, Activity, Use Case
- **Format:** Mermaid (GitHub-native)

## Dependency Notes

- `trading-core` diagrams show JDK-only contracts (no Spring, no external deps)
- `trading-app` diagrams show the single Spring composition root
- `global/component-diagram.md` is the recommended starting point for new contributors
- `global/sequence-diagram.md` shows the end-to-end backtest replay flow

## Maintaining Diagrams

When changing module dependencies or adding new providers:
1. Update the affected module's component and architecture diagrams
2. Update `global/component-diagram.md` to show new module relationships
3. Update `global/sequence-diagram.md` if the backtest flow changes
