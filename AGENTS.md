# MELG Trading Platform

The current deliverable is a local, `BACKTEST`-only POC. Use synthetic fixtures for automated checks. Broker connectivity, paper trading, and live orders are outside the POC.

**Code changes (non-negotiable):** Read and follow the [coding guidelines](docs/code-guidelines.md) before planning or editing code, and apply them when verifying the change.

**Commit messages (non-negotiable):** Every commit must use a Conventional Commits message: `<type>(<scope>): <description>` (scope optional), using a standard type such as `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, or `revert`, with a concise imperative description. Breaking changes use `!` before the colon and a `BREAKING CHANGE:` footer.

## Read the codebase with CodeGraph

If `.codegraph/` exists at the repository root, use CodeGraph before any other tool for locating or reading code. Start with the `codegraph_codegraph_explore` MCP tool (discover it by name if needed). If it is unavailable, run `codegraph explore "<symbol, file, or question>"`. Use grep, glob, direct file reads, or shell searches only after CodeGraph leaves a gap.

If `.codegraph/` is absent, use the usual tools. Indexing is opt-in.

## Find the right specification

- **Milestone planning:** Follow the [spec-first milestone workflow](progress.md#milestone-workflow).
- **Behavior changes:** Check `openspec/specs/` and the relevant change in `openspec/changes/`. Read its requirements, design, and tasks before implementing; mark tasks complete after verification.
- **Milestone scope and acceptance:** Read the [POC specification](specifications/TradingPlatform-POC-Specification-v0.1.md). Consult the [target architecture](specifications/TradingPlatform-Architecture-Specification-v0.2.md) for integration decisions beyond the POC.
- **Module dependencies:** Follow the [module boundaries ADR](architecture/adr/0001-java-build-and-module-boundaries.md). Keep core JDK-only, Spring in the application composition module, and TA4J in analysis. For arbitration, SPI design, or package placement, follow the [POC architecture mapping ADR](architecture/adr/0003-poc-arbitration-spi-and-module-topology.md).
- **Replay and timestamps:** Follow the [replay and time ADR](architecture/adr/0002-replay-and-new-york-time.md). Preserve deterministic event order using UTC instants. Render operator-facing timestamps in `America/New_York` with the effective UTC offset.

## Verify Java changes

Use Java 25 and the Maven wrapper from the repository root. During iterative development, run targeted test classes first (for example `./mvnw -B -pl trading-app -am -Dtest=SomeTest -Dsurefire.failIfNoSpecifiedTests=false test`) so dev cycles stay fast. The default `./mvnw -B verify` (about 2–4 minutes with `-T 1C`) runs unit tests only: tests tagged `db` — the 27 Docker/Testcontainers-backed classes, which need Docker — are excluded via surefire `excludedGroups`. Run them as the slow gate with `-Pdb-tests` (full DB suite ≈ 75–80 minutes, dominated by `TimescaleReplayIntegrationTest` ≈ 68 minutes); prefer targeted `-Dtest=` runs for individual DB tests. Reserve the full default `verify` for integration checkpoints and before declaring work complete. Apply Google Java Format with `./mvnw spotless:apply`, then run `./mvnw -B verify` for formatting, compilation with Error Prone, tests, architecture checks, and the aggregate JaCoCo coverage gate. For changes to CLI startup or replay, also run the [network-disabled smoke test](README.md#offline-synthetic-replay).
