# ADR 0004: Market-data publication and the same-watermark snapshot

**Status:** Accepted for the POC

## Same-watermark snapshot

P1 delivers a complete same-watermark snapshot whenever several timeframes close at
the same instant, so no consumer observes partial timeframe visibility. `MarketSnapshot`
(the watermark instant plus the closed bars for that instant) is the sole publication
event, emitted once per watermark and carrying every bar (base and aggregates) that
closes together. `BarClosed` is retained as the per-bar record inside the snapshot; a
single-timeframe close is a snapshot containing one bar.

## Aggregate alignment

Aggregate bars align to calendar session boundaries. The `1d` bar spans the full session
including its overnight session as one trading day. Missing candles are never
manufactured, and incomplete-pattern bars are excluded per `incomplete-pattern-bars`.

## Consequences

`trading-backtesting` changes its publication unit from `BarClosed` to `MarketSnapshot`.
It delivers snapshots through a JDK-only `MarketSnapshotListener` contract in
`trading-core`, with listeners wired by `trading-app`. Delivery stays synchronous
with replay: an asynchronous bus would require extra coordination to preserve phase
order, and direct engine calls would cross module boundaries. The listener contract
does not imply that strategy evaluation can run ahead of analysis at a watermark.
Replay preserves availability (`availableAt`): a snapshot cannot be delivered before
all of its bars are available.