# Proposal

## Why

The POC needs a verified Java build, module boundaries, and an executable replay path before adding data ingestion or strategy rules. A single known-answer bar is enough to verify those boundaries through the application entry point.

## What Changes

- Establish the six-module Java 25 Maven build, Spring Boot CLI, analysis-local TA4J dependency, CI verification, and foundation ADRs.
- Accept `BACKTEST` mode only. As the P0 exit gate, replay one closed synthetic `1m` bar through the CLI and coordinator offline, publish one bar-close event, and complete with zero orders. Verify that a repeat run produces the same logical observations.
- Use US Eastern civil time (`America/New_York`) for operator-facing times, including EST and EDT, while keeping event time and replay ordering on UTC instants.
- Defer CSV ingestion, contract and exchange-calendar validation, and bar aggregation to P1. Analysis providers, strategy evaluation, order simulation, and canonical result artifacts remain later milestones.

## Capabilities

### New Capabilities

- `poc-foundation`: Backtest-only bootstrap, deterministic replay of a closed synthetic bar, and New York time presentation for replay timestamps.

### Modified Capabilities

## Impact

- Introduces `trading-core`, `trading-market-data`, `trading-analysis`, `trading-strategies`, `trading-backtesting`, and `trading-app` under one Maven reactor.
- Adds build and architecture checks and an integration fixture that runs without external services or historical market data.
- Refines the P0 exit gate in the [POC master specification](../../../../specifications/TradingPlatform-POC-Specification-v0.1.md#103-implementation-milestones).
