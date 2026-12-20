# D5 — Pinned CSV and TimescaleDB replay: curated specification input

**Status:** Draft input for maintainer review (2026-12-19). **Scope:** D5 of the v0.2 market-data POC; local `BACKTEST` only; synthetic fixtures.

## Sources and baseline

| Source | Evidence used |
|---|---|
| S1 | [D5 draft implementation plan](../plans/2026-12-18-timescaledb-d5-pinned-replay.md), tasks D5.1–D5.3, constraints, and review focus. |
| S2 | [v0.2 design catalog](./2026-12-18-timescaledb-market-data-poc-design.md), UC-07.1–07.3, D5 row, aggregation/roll/replay, and rights/acceptance sections. |
| S3 | [v0.2 addendum](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-TimescaleDB-POC-Change-Specification-v0.2.md), §1, §4, §5, §7 MD-027–MD-033. |
| S4 | [CSV POC baseline](../../../specifications/MarketDataPlatform-All-Files-v0.2/MarketDataPlatform-CSV-POC-Specification-v0.1.md), §4–§6, MD-016–MD-024, MD-030–MD-031, and replay/TA4J contracts. |
| S5 | [D4 specification](./2026-12-19-timescaledb-market-data-d4-snapshot-publication-UML-EARS-Specification.md), REQ-MDP-012/013/018–020/023/024/029 and D5 handoff notes. |
| S6 | [D1 specification](../../../specifications/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md) and [v0.2 D1 copy](../../../specifications/market/TradingPlatform-MarketData-D1-Local-Readiness-UML-EARS-Specification.md), `REPLAY` authorization and sanitized diagnostics. |
| S7 | [ADR 0001](../../../architecture/adr/0001-java-build-and-module-boundaries.md), [ADR 0002](../../../architecture/adr/0002-replay-and-new-york-time.md), and [ADR 0003](../../../architecture/adr/0003-poc-arbitration-spi-and-module-topology.md). |

## Proposed decisions for review

1. **Explicit store, no fallback.** Replay and snapshot open choose CSV or TimescaleDB explicitly. Failure to open or validate the selected store fails explicitly; there is no automatic fallback to the other store or a stale generation. Default offline/P1 CSV replay behavior remains unchanged.
2. **Common snapshot contract.** Both stores implement `SnapshotRepository`/`SnapshotHandle` from D4 and expose the same immutable `SnapshotBar`/`SnapshotMetadata` values for all eight frames (`M1`, `M5`, `M15`, `M30`, `H1`, `H4`, `D1`, `W1`). DB and explicit CSV generation metadata/evidence remain the authoritative inputs; strategy code sees no paths, provider payloads, or SQL types.
3. **CSV snapshot generation verification.** An explicit v0.2 CSV snapshot generation has a self-identifying manifest/pointer plus verified canonical M1 partitions and frozen metadata/calendar/roll-policy/rights identity. `openCurrent(profileId)` resolves the explicit CSV manifest pointer once; `open(DatasetId)` opens an explicit generation. Manifest/schema/metadata/calendar/policy and relevant partition hashes are verified before a handle is returned, and missing/corrupt/partial generations fail before a partial stream can appear valid. CSV metadata/bars are derived with the same D4 Java calendar-mapping, reference-reduction, causal-roll, and strict-eligibility semantics as the DB adapter.
4. **Replay event contract.** `PinnedSnapshotReplay.replay(SnapshotHandle, ReplayRange, ResearchReplaySink)` merges ordered roll and bar streams. At an equal watermark, `onRoll(RollDecision)` is delivered before `onSnapshot(MarketSnapshot)`. Bars closing together are grouped in deterministic order: product lexicographic, contract ID, timeframe duration ascending (`D1`/`W1` last), then start instant. Availability is the delivery barrier; `ClosedTa4jSeries.append(SnapshotBar, Instant asOf)` accepts only strict-eligible bars available by `asOf` for its initialized contract/frame.
5. **Roll reset, warmup, and strict suppression.** A roll resets contract-specific replay/TA4J state and transfers no price levels. Successor warmup uses only eligible, causally available history. Insufficient warmup, unavailable roll decisions, partial/unknown/invalid buckets, and roll-partial `W1` buckets suppress strict signals and are never fabricated, substituted, or cross-spliced. D4's derived roll-aware strict eligibility is enforced at the replay/TA4J boundary.
6. **TA4J parity.** The adapter preserves exact decimal price/volume values, actual period boundaries, contract/frame isolation, chronological indexing, and no wall-clock dependency. Silently rounded data, cross-contract appends, future/ineligible bars, and mismatched frame/period boundaries are rejected. The CSV baseline's proposed `DecimalNum(34, HALF_EVEN)` policy is recorded as a proposed technical parameter, not a confirmed business rule.
7. **Parity trace.** The same authorized synthetic input, frozen calendar/policy/rights, and range replayed through CSV and DB must produce equivalent canonical logical trace: dataset logical digest, ordered roll/snapshot events, exact candle values/coverage/eligibility, and TA4J results. Store-dependent IDs and wall-clock metadata are excluded. Later append-only inputs may not change earlier finalized events; H4 alignment, numeric-scale, ordering, coverage, roll-eligibility, or future-visibility differences fail parity.
8. **Derivative CSV pointer reconciliation.** D4's DB publication remains sole authority. Any derivative CSV pointer/export reconciliation is post-commit, bound to the committed DB generation/evidence, idempotent, and atomic; a reconciliation failure leaves DB state and pointer intact, does not roll back publication, and never makes CSV an automatic substitute. This is the D5 contract required by D4 REQ-MDP-023.
9. **Module and interface placement (proposed).** Core replay contract (`ResearchReplaySink`) in `trading-core`; explicit CSV snapshot repository in `trading-market-data:marketdata/dataset/`; `PinnedSnapshotReplay` in `trading-backtesting`; `ClosedTa4jSeries` in `trading-analysis`; explicit research composition in `trading-app`. Extend shared `Timeframe` identity for `M30`/`W1` without enabling those timeframes in the existing P1 CSV configuration path.
10. **Working outputs.** Curated input lives at `docs/superpowers/specs/2026-12-19-timescaledb-market-data-d5-pinned-replay-curated-draft.md`; generated specification at `docs/superpowers/specs/2026-12-19-timescaledb-market-data-d5-pinned-replay-UML-EARS-Specification.md`; reconciled implementation plan at `docs/superpowers/plans/2026-12-19-timescaledb-market-data-d5-pinned-replay.md`.

## Grounded plan adjustments to carry into the specification and reconciled plan

- Add explicit post-commit derivative CSV pointer reconciliation task/contract (S5 REQ-MDP-023); the December 18 draft plan omitted it.
- Specify strict eligibility enforcement and TA4J rejection rules from D4 REQ-MDP-029/AC-MDP-015 at the replay boundary.
- Specify pinned manifest/partition verification and no partial stream for the CSV adapter (S1 Review Focus D5.1).
- Specify roll-before-snapshot ordering, simultaneous-close grouping, availability barriers, warmup suppression, and no future/stale/cross-contract values (S2 UC-07.2, S4 MD-018/MD-020/MD-021).
- Specify canonical logical-trace parity including H4 alignment, numeric scale, coverage, eligibility, event order, and append-stability (S2 UC-07.3, S3 MD-031, S4 MD-024).
- Keep `REPLAY` authorization before protected CSV/DB reads and pointer reconciliation, with safe diagnostics and no path/SQL leakage (S6, S5 REQ-MDP-019/025).

## Open review items (proposed details, not known business policy)

- Exact CSV snapshot generation manifest/pointer file layout and the explicit entry point for derivative CSV export/pointer reconciliation.
- Proposed `Timeframe` labels for `M30`/`W1` (`30m`/`1w` by convention) and the guard keeping them out of the P1 CSV configuration path.
- Whether `DecimalNum(34, HALF_EVEN)` is adopted unchanged or replaced by an exact-value policy that rejects unrepresentable values.
- Whether the reconciliation adapter is invoked by an explicit internal call after DB publication or by a separate post-commit command; either way it cannot alter DB outcome or act as fallback.
