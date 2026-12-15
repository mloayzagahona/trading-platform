# Proposal

## Why

The packaged `BACKTEST` CLI currently has no production market-data source: it exits `1` with `No market-data source configured for BACKTEST` when no in-memory smoke fixture is present. P1 delivers the first real replay path — validated, read-only local market data for one contract — so the platform can deterministically replay synthetic fixtures offline in a container with networking disabled and produce a provenance record for every successful run.

## What Changes

- Add a CSV-backed `BarSource` in `trading-market-data` that validates schema, one-minute UTC bar-end timestamps, chronological ordering, OHLC relationships, tick alignment, and nonnegative integer volume; malformed, duplicate, or out-of-order rows fail the run.
- Add versioned instrument-metadata and exchange-calendar YAML handling with a calendar contract in `trading-core`: dated sessions, explicit offset-bearing trading intervals, explicit closed dates, and authoritative exchange timezone. No recurring-rule generator in P1.
- Add intraday bar aggregation (`5m`, `15m`, `1h`, `4h`) aligned to calendar session boundaries, restarting at scheduled reopens, plus complete `1d` bars covering the full trading session including its overnight portion.
- Add explicit minute-aligned UTC `start`/`end` replay range: replay bars closing after `start` and at or before `end` (`[start, end)` interval, `(start, end]` close labels). Earlier validated rows may warm up a bucket; if unavailable, the cropped first aggregate is withheld while base bars continue publishing. Missing scheduled in-range rows fail the run.
- Add schedule-truncation handling: a bucket cut short by a scheduled break is published at the break with a `TRUNCATED` flag and excluded from pattern inputs. A forming bucket at end-of-file is withheld, not finalized.
- **BREAKING (POC-internal)**: change the publication unit from per-bar `BarClosed` events to `MarketSnapshot` — one immutable snapshot per watermark, delivered synchronously, containing every bar (base and aggregates) closing at that instant. `BarClosed` becomes a snapshot entry, not a separate event.
- Add a minimal success manifest with SHA-256 identities for the CSV, instrument metadata, calendar, and effective validated configuration, plus the calendar version. Failed runs publish no result artifacts and emit one structured diagnostic.
- Extend `trading-app` to bind and validate `MarketDataProperties` (`trading.market-data`) before opening the source, compose the CSV-backed source — the only `BarSource` bean in `main/` — and wire snapshot listeners; retain the in-memory P0 smoke fixture test-scoped, preserving the `No market-data source configured for BACKTEST` startup failure when no source is configured.

Out of scope: strategy evaluation, orders, fills, live feeds, licensed data, and automatic checkpoint resume.

## Capabilities

### New Capabilities

- `market-data`: Deterministic replay of validated, read-only one-minute market data for one contract — CSV ingestion and validation, versioned instrument metadata and exchange calendar, replay-range selection, bar aggregation with session alignment and truncation flags, atomic same-watermark snapshot publication, and a minimal provenance manifest.

### Modified Capabilities

- `poc-foundation`: P0-R02 changes from "publishes exactly one bar-close event" to "publishes exactly one immutable `MarketSnapshot` entry at the fixture's declared UTC close"; P0-R03 changes its repeatable observations from a bar-close event to ordered logical snapshots. The offline guarantee, unsupported-mode rejection, New York presentation, and zero-order outcome are unchanged.

## Impact

- `trading-core`: new JDK-only contracts — `MarketSnapshot`, `MarketSnapshotListener`, `ExchangeCalendar`, `Timeframe`, run-range value types; `CandleBar` extended with timeframe and source sequence; `BarClosed` retained as the per-bar entry record.
- `trading-market-data`: new module content — CSV reading/validation, YAML metadata and calendar loading, aggregation, manifest provenance, capability packages (`marketdata.csv`, `marketdata.calendar`, per ADR 0003).
- `trading-backtesting`: `ReplayCoordinator` publishes snapshots through `MarketSnapshotListener` in replay order instead of per-bar events.
- `trading-app`: configuration binding and validation for `trading.market-data`, CSV source composition, snapshot listener wiring, console output for snapshot completion.
- Tests and fixtures: synthetic fixtures under `data/` (committed); licensed inputs excluded under `data/licensed/`. New validation, aggregation, calendar, truncation, DST, range-edge, and repeatability tests; existing P0 regression tests updated for snapshot publication, including the `SyntheticBarFixture` factory (its canonical `CandleBar` constructor call and its `BarClosed` event listener both change).
- CI: `.github/workflows/p0-verify.yml` offline smoke checks extend to the packaged CSV replay path (read-only mount, networking disabled, exit `0`, manifest published, zero orders).
