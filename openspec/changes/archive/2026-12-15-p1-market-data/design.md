# Design

## Context

P0 delivered the six-module Maven reactor, architecture checks, and an in-memory one-bar smoke fixture: `BarSource.open()` returns a `Stream<CandleBar>`, `ReplayCoordinator` wraps each bar in a `BarClosed` event, and `TradingApplication` prints bar closes. There is no production source, so the packaged CLI exits `1` with `No market-data source configured for BACKTEST`. See proposal.md for motivation. Constraints: `trading-core` is JDK-only (ADR 0001); `trading-app` is the Spring composition root; engines share contracts through core only (ADR 0003); publication moves to same-watermark snapshots (ADR 0004); UTC instants order replay and `America/New_York` renders for operators (ADR 0002).

## Goals / Non-Goals

**Goals:**

- Deterministic, offline replay of validated read-only one-minute CSV data for one contract, with explicit validation failures and provenance.
- A publication seam (`MarketSnapshot` via `MarketSnapshotListener`) that later milestones consume unchanged.
- Calendar-driven aggregation whose boundaries survive process restarts and encode breaks, holidays, early closes, and overnight sessions.

**Non-Goals:**

- Strategy evaluation, orders, fills, trading reports, live feeds, checkpoint resume, and licensed-data handling beyond fixture exclusion.
- A recurring-rule calendar generator, partial-range completion, or manufacturing missing candles.

## Decisions

1. **Snapshot as the sole publication event.** `MarketSnapshot` (watermark plus immutable entries of closed bars, base and aggregates) is delivered synchronously through a JDK-only `MarketSnapshotListener` in `trading-core`; `ReplayCoordinator.replay` takes the listener and emits one snapshot per watermark in replay order. `BarClosed` becomes the per-bar entry record inside a snapshot. *Alternative rejected:* keeping per-bar events and adding aggregate events — consumers could observe partial timeframe visibility and the coordinator would need cross-bar buffering logic that the watermark envelope already provides (ADR 0004).

2. **Extend `CandleBar`, do not wrap it.** Add `timeframe` and `sourceSequence` to the existing `CandleBar` record so every bar — base or aggregate — carries its identity and ordering. *Alternative rejected:* a separate aggregate record — two bar types would force consumers to branch on type for arithmetic that is identical (first open, highest high, lowest low, last close, summed volume).

3. **CSV-backed `BarSource` lives in `trading-market-data` and is composed in `trading-app`.** The source owns row reading and all validation (schema, bar-end UTC timestamps, chronological order, OHLC relationships, tick alignment, nonnegative integer volume) and fails the run on the first malformed, duplicate, or out-of-order row. `trading-app` binds and validates `MarketDataProperties` (`trading.market-data`) in a startup initializer before the source opens, preserving the P0 guarantee that invalid settings cannot initialize a source. *Alternative rejected:* validating inside the coordinator — validation is a property of the input adapter, and ADR 0003 binds configuration when composing the source.

4. **Explicit minute-aligned UTC range with `[start, end)` interval semantics.** The run requires explicit minute-aligned `start` and `end`; replay covers bars closing after `start` and at or before `end` (`(start, end]` close labels). Earlier validated rows outside the range may warm up a bucket; when those rows are unavailable, the cropped first aggregate is withheld while base bars keep publishing. *Alternative rejected:* inferring the range from CSV content — the first or last present row cannot prove the scheduled range is complete, which is exactly the completeness question P1-R03 must answer.

5. **Dated, offset-bearing calendar intervals; no generator.** The calendar YAML declares its authoritative exchange timezone, dated sessions, explicit trading intervals that carry their UTC offsets, and explicit closed dates. DST transitions and early closes are data, not rules. *Alternative rejected:* a recurring-rule generator — implicit rules made DST and holiday behavior hard to audit and hard to test; explicit intervals make every scheduled minute enumerable and every closure explicit.

6. **Calendar-derived aggregation state.** Intraday bucket boundaries are derived solely from the calendar session grid, restarting at scheduled reopens; a process restart therefore cannot shift boundaries because no boundary state is persisted. A bucket cut short by a scheduled break is published at the break with a `TRUNCATED` flag and excluded from pattern inputs. A forming bucket at end-of-file is withheld, not finalized. The `1d` bar spans the full session including its overnight portion and is complete when every scheduled minute is present, even on an early close. *Alternative rejected:* wall-clock or observed-bar-driven bucketing — it would make boundaries depend on arrival timing and break restart invariance.

7. **Hand-rolled strict CSV row parsing; Jackson YAML for metadata and calendar.** The one-minute CSV has a fixed, comma-separated schema without embedded commas or quoting, so a strict parser that rejects anything unexpected is simpler and safer than a general CSV library. YAML parsing uses Jackson's dataformat-YAML, scoped to `trading-market-data` only. *Alternatives rejected:* commons-csv (flexibility P1 does not need), SnakeYAML (a second YAML stack beside the Jackson already in the app).

8. **Success-only provenance manifest with atomic write.** On success, the run writes one manifest recording SHA-256 identities of the CSV, instrument metadata, calendar, and effective validated configuration, plus the calendar version, using write-to-temp-then-move so a failed run leaves neither a manifest nor partial artifacts. The manifest targets a configured writable results directory; the fixture mount stays read-only. *Alternative rejected:* provenance in logs only — POC-C01 requires durable, checkable input identities.

9. **Synthetic fixtures committed under `data/`; licensed inputs excluded.** `data/licensed/` is git-ignored. CI gains a packaged-CLI check that replays the synthetic fixture from a read-only mount with networking disabled, asserts exit `0`, the expected snapshots, the manifest, and zero orders, alongside the retained P0 in-memory smoke checks.

## Risks / Trade-offs

- [New third-party YAML dependency in `trading-market-data`] → Scope it to that module, pin via the BOM, and enforce the boundary with Enforcer and ArchUnit so `trading-core` stays JDK-only.
- [Withholding the cropped first aggregate may surprise consumers expecting a full first bucket] → Record the behavior in the glossary and decisions doc, and cover it with an explicit test (withhold-without-warm-up-rows vs. complete-with-warm-up-rows).
- [Calendar correctness across DST and early closes] → Explicit offset-bearing intervals plus dedicated DST, holiday, break, and early-close fixtures; the acceptance scenarios enumerate them.
- [Manifest write on a read-only fixture mount] → Separate writable results directory; failure to write the manifest fails the run rather than degrading provenance.
- [`TRUNCATED` flag is set in P1 but pattern-input exclusion lands in P2] → P1 preserves the flag on snapshot entries; P2 pattern-input consumers must exclude flagged bars. The main spec defines this milestone boundary.

## Migration Plan

POC-internal change with no external API. `ReplayCoordinator`'s callback changes from `Consumer<BarClosed>` to the `MarketSnapshotListener` seam; `trading-app` swaps its `BarClosed` print listener for snapshot handling; P0 tests are updated to the one-entry-snapshot observation. The in-memory smoke fixture and unsupported-mode rejection are retained unchanged. Rollback is a revert of the change; no data migration is required.
