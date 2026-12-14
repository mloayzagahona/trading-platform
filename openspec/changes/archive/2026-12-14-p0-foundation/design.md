# Design

## Context

This is the first executable slice of the [POC master specification](../../../../specifications/TradingPlatform-POC-Specification-v0.1.md). The repository has an OpenSpec root but no Maven or Java code. See the [proposal](proposal.md) for scope and the [foundation spec](specs/poc-foundation/spec.md) for acceptance scenarios.

## Goals / Non-Goals

**Goals:** Run one real replay step through the CLI using a deterministic in-memory source, verify the production dependency direction, and prove the toolchain works on Java 25.

**Non-Goals:** Design a general event bus, freeze the full domain or plugin SPI, or model exchange sessions and trading execution in P0.

## Decisions

### Six-module Maven reactor and composition root

`trading-core` contains only the minimal JDK-only bar, source and event contracts needed for this slice. `trading-backtesting` drives the replay and depends on those contracts. `trading-app` composes the runner, source binding and operator output using Spring Boot in CLI mode. Create `trading-market-data`, `trading-analysis` and `trading-strategies` as separate modules so the build already reflects the intended boundaries; only `trading-analysis` needs a library compatibility check in P0. A single module with package boundaries would be quicker to scaffold, but would leave the POC's compile-time isolation unverified.

Use a pinned Maven wrapper, Java 25 toolchain and compiler release, pinned Spring Boot 4.x and TA4J versions, and pinned build plugins. Select exact versions by building and running a Spring context on Java 25 and running a known-answer TA4J calculation from `trading-analysis`. Use Enforcer for version convergence and dependency restrictions, and ArchUnit for prohibited code-level references. Keep Spring composition in `trading-app` and TA4J types inside `trading-analysis`.

### One real replay step through the normal bootstrap

```text
BACKTEST CLI --> validate mode --> bind source --> replay coordinator
                                                      |
                                               publish BarClosed
                                                      |
                                              complete successfully
```

Exercise the application's normal Spring CLI bootstrap, with a test-only source binding and observer. Validate mode before reading or opening the source. In the positive path, the coordinator reads the one closed bar, takes its declared close as logical time, emits the bar-close event through its actual event path, and completes on source exhaustion. The test asserts that path and outcome; a mocked coordinator would only verify wiring. Using an in-memory source also avoids making P0 depend on P1's CSV and calendar contracts.

Use `MNQ-SYNTHETIC`, interval `2026-01-15T14:30:00Z` to `2026-01-15T14:31:00Z`, availability at close, and decimal OHLC `20000.00 / 20000.50 / 19999.75 / 20000.25` with volume `4`. The fixture is synthetic and already finalized. A run's comparable observations are the bar-close event with its logical timestamp, the completion outcome, and the order count. Compare fresh application runs without wall-clock or process metadata. Later milestones extend that check to canonical artifacts as defined by POC-R18.

### New York presentation over UTC instants

Use `Instant` for fixture timestamps, event timestamps and logical comparisons. Convert to `ZoneId.of("America/New_York")` at the operator output boundary and include the resolved offset. A fixed `EST` offset would be wrong in summer; using the host default would make output depend on the machine. The POC uses New York civil time for operator-facing times and for trading rules explicitly defined in New York time. P1's versioned exchange calendar must still identify the timezone of its authoritative schedule and convert session boundaries explicitly.

### Verification entry point

Use the same reactor verification command locally and in CI, `./mvnw -B verify`. Provide a clean dependency-resolution build and a smoke run with network access unavailable after the build dependencies are present. Runtime offline verification is separate from initial Maven dependency resolution. Record the build/module boundary and replay/time decisions in foundation ADRs when implementing P0.

## Risks / Trade-offs

- **A synthetic fixture proves only the runtime path.** Keep the P0 claim to bootstrap, event publication and completion; add known-answer ingestion and session fixtures in P1.
- **A test can bypass startup or publish its own event.** Substitute only the source and observation boundary; run the real mode gate and coordinator.
- **Local times repeat at the fall-back transition.** Assert the effective offset and compare UTC instants for ordering.
- **Dependency convergence alone does not prove runtime compatibility.** Run the Spring and TA4J smoke checks under the pinned Java 25 build in CI.

## Migration Plan

Initial scaffold; there are no deployed applications or stored records to migrate.
