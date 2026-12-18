# Proposal: CSV market data POC

## Why
The existing trading POC needs reproducible local historical data without running a database. Establish licensed acquisition and session-aware aggregation as a separable C01 capability.

## What Changes
- Add opt-in Massive Basic historical collection of NQ, ES, YM, GC (two months minimum, ten-minute proposed target).
- Add immutable-while-licensed raw archive, versioned CSV snapshots and seven derived timeframes.
- Add quality, contract roll mapping, deterministic replay and retention gates. No modifications to existing strategy specs or Java implementation in this package.

## Capabilities
### New Capabilities
- `acquisition`: Historical acquisition
- `storage`: CSV persistence
- `quality`: Data quality and performance
- `aggregation`: Session-aware aggregation
- `rollover`: Futures roll management
- `replay`: Deterministic replay and storage abstraction
- `governance`: Licensing and operational controls
### Modified Capabilities
None. These are proposed new capability deltas; reconcile names with existing repository before merging.

## Impact
Local filesystem only; future implementation touches C01 and TA4J adapter, no C04 strategy changes. Free-data usage is conditional on provider authorization. Scope excludes live trading and any paid fallback.
