# Tasks

## 1. Build and module boundaries

- [x] 1.1 Scaffold the `com.melg.trading` six-module Maven reactor; pin the wrapper, Java 25 toolchain and compiler release, and build plugins. Verify all modules appear in a clean reactor build on Java 25.
- [x] 1.2 Pin compatible Spring Boot 4.x and TA4J versions; verify a non-web Spring context starts on Java 25 and a known-answer TA4J calculation passes in `trading-analysis`.
- [x] 1.3 Enforce Maven dependency boundaries and convergence and add ArchUnit checks for prohibited code references. Verify the reactor accepts the intended dependency graph and rejects forbidden references. Record the verified toolchain and module boundaries in the foundation ADR.

## 2. Backtest CLI and synthetic replay

- [x] 2.1 Validate `BACKTEST` mode in the CLI before source access. Cover `LIVE`, `PAPER`, and unknown modes with startup tests that assert a diagnostic, nonzero exit, and no source access or orders (P0-R01).
- [x] 2.2 Add the minimal closed-bar, source, and event contracts in `trading-core` and wire the one-step replay coordinator through `trading-app`. Verify a CLI integration test consumes the specified in-memory fixture and observes one bar-close event at the expected UTC instant before successful completion with zero orders (P0-R02).
- [x] 2.3 Run the fixture in two fresh application runs and compare the ordered logical observations exactly. Verify the same result with the runtime denied network access and all sidecars absent (P0-R02, P0-R03). Document the smoke-test invocation and check that it runs as written.

## 3. Operator time

- [x] 3.1 Render CLI replay timestamps in `America/New_York` with an explicit offset while retaining UTC event instants. Verify winter, summer, and both instances of the fall-back hour under a UTC host default; check that UTC timestamps and ordering are preserved (P0-R04). Record the logical-time and presentation boundary in the foundation ADR.

## 4. Integrated exit gate

- [x] 4.1 Run `./mvnw -B verify` from a clean checkout in CI on Java 25 and include the network-disabled runtime smoke check after resolving build dependencies. Verify the build, module checks, and all P0 scenarios pass; record results against the traceability table below.

The [P0 verification workflow](../../../../.github/workflows/p0-verify.yml) passed on a local `act` runner from a clean checkout with Temurin 25.0.5.1. The reactor passed all 12 tests, and the synthetic replay passed again in the network-disabled step.

| P0 requirement | Parent trace | Clean-checkout verification |
| --- | --- | --- |
| P0-R01 Backtest-only startup | POC-R01 | `TradingApplicationTest` passed: unsupported modes exit nonzero before source access. |
| P0-R02 Offline one-bar replay | POC-R20 for the P0 runtime slice | `SyntheticReplayTest` passed with network access disabled: exactly one close, successful completion, and zero orders. |
| P0-R03 Repeatable replay | Early verification for POC-R18; canonical output hashes remain a later gate | `SyntheticReplayTest` also compared the two independent JVM runs successfully. |
| P0-R04 New York time presentation | POC §3.1 for UTC event semantics; New York presentation is a P0 decision | `NewYorkReplayTimeTest` passed under a UTC host default for winter, summer, and the repeated fall-back hour. |
