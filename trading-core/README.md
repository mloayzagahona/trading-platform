# trading-core

## Concise description

JDK-only domain contracts for the trading platform: immutable records, value objects, enums, and the ports that every other module implements or consumes.

## What it does and how

`trading-core` is the dependency-inversion center of the platform. It contains no Spring, Jackson, HTTP, database, or test-framework dependency in production code; the Maven Enforcer and ArchUnit rules keep it that way. Every contract enforces invariants in its record or enum constructor and uses UTC `Instant` values for event ordering and exact `BigDecimal` values for prices.

The contracts are grouped by responsibility:

- **Core market data:** `CandleBar`, `Timeframe`, `BarAggregation`, `BarSource`, `MarketSnapshot`, `MarketSnapshotListener`, `ExchangeCalendar`, `ReplayRange`, and `BarClosed` define the deterministic snapshot stream shared by replay, aggregation, analysis, and backtesting.
- **Analysis:** `AnalysisApi`, provider descriptors/factories, capability IDs, `AnalysisBatch`, `AnalysisResult`, `EvidenceResult`, `Readiness`, and listener ports define causal result production keyed by watermark and availability time.
- **Strategy:** `StrategyApi`, provider/profile descriptors, `StrategyInput`, `StrategyOutcome`, `StrategyDecision`, `TradeIntent`, `ExecutionReport`, protective/target requests, exposure views, arbitration contracts, and `TradingSessionCalendar` define what a strategy may observe and emit.
- **Backtesting:** request/configuration/result contracts, `BacktestEvaluationPort`, instrument facts, input identities, run provenance, risk decisions, orders, fills, trades, ledger snapshots, equity points, journal events, and metrics define the simulated execution vocabulary.
- **Market data and acquisition:** `AccessScope`, `DataAccessGate`, `DataAccessDeniedException`, `AcquisitionPlan`, `AcquisitionException`, `MarketDataMetadata`, `RawPage`, `MinuteBar`, `CoverageAssessment`, `DatasetId`, `DatasetStager`, `StagedDataset`, `StagingResult`, and the split `MarketDataMetadataProvider`/`MarketDataPageProvider` ports define the boundary for D1/D2/D3 readiness, staging, resumable collection, and TP-M1 coverage classification.
- **D4 snapshot publication and reads:** `CalendarDefinition`, `MarketFrame`, `BucketMapping`, `RollPolicy`, `RollDecision`, `StrictEligibility`, `PublicationEvidence`, `SnapshotPublisher`, `SnapshotRepository`, `SnapshotHandle`, `SnapshotMetadata`, `SnapshotBar`, and `SnapshotException` define dated bucket definitions, causal roll eligibility, evidence-bound publication, and published-only pinned reads.

Ports are deliberately consumer-specific: for example, the planner depends on metadata discovery, the page loop depends on minute fetching, and the composite `HistoricalMarketDataProvider` remains the single production adapter contract. The module supplies the vocabulary; the other modules supply behavior, persistence, and transport.

## Activity chart

```mermaid
flowchart TD
    A["Core value objects<br/>UTC instants, exact decimals"] --> B["Domain records<br/>immutable + invariant checks"]
    B --> C["Ports and SPIs<br/>market data, analysis, strategy, backtesting"]
    C --> D["Adapters in other modules<br/>implement and compose ports"]
    D --> E["Snapshot pipeline<br/>market data → analysis → strategy → backtesting"]
    E --> F["Reports, manifests, staged datasets"]
    G["Maven Enforcer + ArchUnit<br/>JDK-only and package boundaries"] -.-> D
```
