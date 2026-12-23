# trading-app

## Concise description

Spring Boot CLI and composition root that validates configuration, wires replay/backtesting/strategies/analysis, and provides role-scoped TimescaleDB readiness, D4 snapshot publication/read adapters, and market-data adapters.

## What it does and how

`TradingApplication` is a non-web Spring Boot entry point. Before the context refreshes, an initializer binds and validates `trading.*` properties, rejects unknown keys, and checks mode/profile combinations before any market-data source is opened. `TRADING_MODE` defaults to `BACKTEST`; the `offline` profile runs the deterministic replay path, while the explicit `timescaledb` profile runs readiness only and rejects CSV/backtesting settings.

`ReplayConfiguration` composes the runtime. In offline mode it requires a `BarSource`, uses the configured `BarAggregation`, wires the console snapshot listener (rendering New York time with effective UTC offset), runs `BacktestingEngine` when backtesting settings are present, or `ReplayCoordinator` for the legacy snapshot replay, and writes the provenance manifest when market-data inputs are configured. `ReplaySnapshotConfiguration`, `MarketDataProperties`, `BacktestingProperties`, `StrategyProperties`, and `InputDigest` validate and normalize inputs. `StrategyConfiguration`, `InstalledProviders`, `StrategyDelivery`, and `JadeCapInstallation` build the analysis registry, strategy plan, TTFM profile, and optional JadeCap profile; `TradingSessionCalendar`/`YamlTradingSessionCalendar` adapt calendar data.

The `timescaledb` path is owned by `DatabaseProfileConfiguration`, `DatabaseDataSourceFactory`, and `DatabaseReadiness`: it validates the local endpoint, binds the selected operational role from `MARKET_DATA_DB_PASSWORD`, checks packaged migrations V001 through V008, controlled-interface function security, and role-specific narrowed grants, and reports `DatabaseReady profile=timescaledb` without starting replay or ingestion. `SnapshotProfileConfiguration` conditionally composes D4 adapters for the selected role: the reader receives `TimescaleSnapshotRepository`, while the writer receives `TimescaleAggregatePreparation`, `TimescaleRollPreparation`, and `TimescaleSnapshotPublisher`. Trusted dataset/profile scopes, acquisition plans, rights lookup, lineage root, and clock enter through `SnapshotComposition`; absent host inputs fail closed.

The `marketdata` package contains the adapters. D4 preparation and publication are split by responsibility: `TimescaleAggregatePreparation` (with `AggregateFrozenPayloads`, `AggregateMappingDigests`, `AggregateStagingEvidence`, and `AggregateParity`), `TimescaleRollPreparation` (with `RollPayloads`, `RollEvidenceDecoders`, and `RollDigests`, consuming `CausalRollSelector`/`RollEligibilityProjector` from `trading-market-data`), `TimescaleSnapshotPublisher` (with `PublicationRequestValidator`, `PublicationPayloads`, `PublicationContentDigest`, and `PublicationInspection`), and `TimescaleSnapshotRepository`/`TimescaleSnapshotHandle` (with `SnapshotMetadataCodec`, `ControlledSnapshotSql`, `SnapshotBarMapper`, and `SnapshotBarSpliterator`). These enforce `STORE`/`REPLAY` authorization, exact SQL/Java parity, atomic evidence-bound publication and pointer switching, safe recovery, and pinned published-only range reads. The package also contains `MassiveHistoricalProvider` (Spring `RestClient`, fixed production origin, continuation validation, retry/backoff, bounded response size, no credential leakage), `PacedRequests`/`PacingHistory` (file-locked shared budget, monotonic spacing, rolling window, conservative restart cooldown, restrictive permissions and symlink rejection), and `TimescaleM1Stager` (D2 `DatasetStager` with artifact verification, COPY, independent readback digest, frozen metadata/attestation, reconcile/quarantine, and no reader visibility or publication pointer). The TP-M1 historical path composes `TpM1AcquisitionHost` from the same adapters: `TpM1AggregateGeneration` drives aggregate preparation behind a fail-closed `TpM1AggregateParitySeam`, and `TpM1WarmupPreflight` evaluates TTFM lookback readiness before collection starts.

## Activity chart

```mermaid
flowchart TD
    Args["CLI args + environment"] --> App["TradingApplication<br/>pre-refresh validation"]
    App --> Mode{"Selected profile?"}
    Mode -- "offline / default" --> ReplayCfg["ReplayConfiguration"]
    Mode -- "timescaledb" --> DbCfg["DatabaseProfileConfiguration"]
    ReplayCfg --> Inputs["MarketDataProperties<br/>CSV + YAML loaders"]
    Inputs --> Sources["BarSource + aggregation"]
    Sources --> Replay["ReplayCoordinator"]
    ReplayCfg --> StrategyCfg["StrategyConfiguration / JadeCapInstallation"]
    StrategyCfg --> Analysis["AnalysisConsumer"]
    Analysis --> Strategies["StrategyEngine"]
    Strategies --> Engine["BacktestingEngine<br/>when backtesting configured"]
    ReplayCfg --> Manifest["ProvenanceManifestWriter"]
    DbCfg --> Ready["DatabaseReadiness<br/>V001–V008 + role grants"]
    Adapters["MassiveHistoricalProvider<br/>PacedRequests + PacingHistory"] --> Acquire["AcquisitionRunner<br/>D3"]
    Acquire --> Stager["TimescaleM1Stager<br/>D2 staging"]
    Stager --> Ready
    DbCfg --> SnapshotCfg["SnapshotProfileConfiguration<br/>role-selected D4 beans"]
    SnapshotCfg --> Writer["TimescaleAggregatePreparation + TimescaleRollPreparation<br/>TimescaleSnapshotPublisher"]
    SnapshotCfg --> Reader["TimescaleSnapshotRepository<br/>pinned published-only handles"]
    Writer --> Ready
    Reader --> Ready
```
