# ADR 0003: POC arbitration, SPI, and module topology

**Status:** Accepted for the POC

The [POC specification](../../specifications/TradingPlatform-POC-Specification-v0.1.md) delivers a subset of the [target architecture](../../specifications/TradingPlatform-Architecture-Specification-v0.2.md). Keep POC contracts tied to the first callers and tests that need them while retaining the target ownership of each responsibility.

## C11 arbitration

`trading-strategies` owns same-watermark intent arbitration (POC-R10). After every enabled strategy has evaluated the same snapshot, `trading-backtesting` invokes arbitration through a JDK-only interface in `trading-core`. Arbitration may read exposure but does not mutate it: reject opposing intents for one contract and choose at most one same-direction intent by configured priority, then stable ID. `trading-backtesting` owns replay order, validates eligibility against current risk capacity, reserves exposure, and owns simulated orders (POC-R11 and POC-R12).

## SPI

Keep `BarSource` as the P1 seam for a per-run, ordered stream of closed bars. Bind instrument, range, and input configuration when composing the source. Treat `MarketDataProvider.load(...)` in the POC example as illustrative; there is no need for a second replay input interface. Define the JDK-only analysis factory interfaces in P2 alongside their first callers and fixtures; define the strategy factory interfaces in P3 alongside their first caller, TTFM profile provider, and fixtures. P2 registers no strategy providers; the strategy SPI milestone claim here is superseded by [P2-R08](../../openspec/changes/archive/2026-12-16-p2-analysis-providers/specs/analysis-providers/spec.md#requirement-p2-r08-in-process-extensibility) and the P3 specification. Provider factories create fresh per-run instances, which receive logical time and read-only views through their contracts.

## Module topology

Keep the six Maven modules from [ADR 0001](0001-java-build-and-module-boundaries.md). Organize packages by capability, such as `marketdata.csv`, `marketdata.calendar`, and `backtesting.replay`, introducing each package with its first implementation. `trading-app` composes the engines; engines share contracts through `trading-core` and do not import each other's implementations. The target's separate plugin API and runtime, portfolio, and execution modules are deferred extractions.
