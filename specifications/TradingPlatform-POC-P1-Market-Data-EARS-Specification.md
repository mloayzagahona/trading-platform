# MELG Trading Platform — P1 Market Data EARS Specification

**Status:** Implemented and verified (2026-12-15)  
**Parent:** [Trading Platform POC Specification v0.1](TradingPlatform-POC-Specification-v0.1.md)

## 1. Purpose and scope

Run the packaged `BACKTEST` CLI against local, read-only market data for one contract. Validate the one-minute input against supplied instrument metadata and an exchange calendar, publish deterministic closed-bar snapshots, and record input provenance. The first acceptance run uses a synthetic fixture in a container with networking disabled.

P1 covers domain records, CSV ingestion, session calendars, and bar aggregation. Strategy evaluation, orders, fills, trading reports, live feeds, and automatic checkpoint resume are out of scope. Keep the P0 in-memory smoke fixture.

## 2. Inputs and contracts

| Input or contract | Role |
| --- | --- |
| `trading.market-data` | Bind and validate `MarketDataProperties`, including the run range, CSV path, metadata and calendar paths, exact contract ID, and configured timeframes. |
| One-minute CSV | Read `timestamp,open,high,low,close,volume` in `BAR_END_UTC` convention. Each timestamp labels the end of its one-minute bar. |
| Instrument metadata YAML | Versioned contract entries with root, exchange, tick size, point value or multiplier, and currency. Include expiry or rollover information where applicable. |
| Exchange calendar YAML | Calendar ID, version, authoritative timezone, regular and overnight session timing, breaks, holidays, and early closes. Resolve expected trading minutes with explicit DST handling. |
| `BarSource` and `CandleBar` | Supply ordered, validated `1m` bars. Each bar carries its contract, timeframe, UTC start and end, UTC availability, source sequence, decimal OHLC, and integer volume. |
| `MarketSnapshot` and `MarketSnapshotListener` | Publish one immutable snapshot per watermark. It contains the `BarClosed` entries for all bars closing together. |

Keep shared JDK-only contracts in `trading-core`. Place CSV and YAML handling, calendar evaluation, and aggregation in `trading-market-data`, using capability packages. `trading-app` binds configuration and wires the source and listeners. `trading-backtesting` delivers snapshots synchronously in replay order. Exchange time determines scheduled minutes; New York time with the applicable UTC offset is for operator display.

## 3. EARS requirements

| ID | Requirement | Parent trace |
| --- | --- | --- |
| P1-R01 | If the CLI is launched in a mode other than `BACKTEST`, it shall fail before opening a market-data source. When CSV replay is configured, the CLI shall validate the required inputs, contract, calendar revision, and requested timeframes before opening the source. | POC-R01, R02 |
| P1-R02 | When reading a CSV row, the source shall validate its schema, one-minute UTC bar-end timestamp, chronological sequence, OHLC relationships, tick alignment, and nonnegative integer volume before replay consumes it. A malformed, duplicate, or out-of-order row shall fail the run. | POC-R02 |
| P1-R03 | If an expected minute within the run range is absent, replay shall fail. The versioned calendar shall distinguish active trading from scheduled closures. The source shall never manufacture candles. | POC-R03 |
| P1-R04 | When a configured `5m`, `15m`, `1h`, `4h`, or `1d` bucket closes, aggregation shall use the first open, highest high, lowest low, last close, and summed volume of its constituent bars. Intraday buckets shall restart at scheduled exchange reopens and retain their boundaries across process restarts. A daily bucket shall span the full scheduled trading session, including its overnight portion. | POC-R04 |
| P1-R05 | P1 replay publishes scheduled-break-truncated bars with a `TRUNCATED` flag and preserves it in snapshots; P2 pattern-input consumers exclude flagged bars. Publish a cropped aggregate only when all scheduled constituent bars are available; otherwise continue publishing base bars. Do not finalize forming buckets at end-of-file. Daily bars require every scheduled minute in that trading session, including early-close days. | POC-R03, R04 |
| P1-R06 | When bars close at the same watermark, replay shall synchronously deliver exactly one immutable `MarketSnapshot` containing all eligible closes, no earlier than the latest included bar availability. `BarClosed` shall appear only as a snapshot entry. Identical inputs, effective configuration, and executable shall produce the same ordered logical snapshots. | POC-R04, R18; ADR 0004 |
| P1-R07 | If a required input cannot be read or fails validation, the CLI shall exit nonzero with exactly one structured diagnostic. File diagnostics identify the file, row where applicable, and reason; configuration diagnostics identify the fully qualified property and reason. A missing scheduled minute identifies the replay CSV and missing minute (there is no source row). A failed run shall publish neither a success manifest nor partial result artifacts. | POC-C01 failure policy |
| P1-R08 | When a replay succeeds, it shall publish a minimal manifest with SHA-256 identities for the CSV, instrument metadata, calendar, and effective validated configuration, plus the calendar version. | POC-C01 provenance; early scope for POC-R17 |
| P1-R09 | When the packaged CLI replays the valid synthetic fixture from a read-only mount with networking disabled, it shall complete successfully with the expected snapshots, a provenance manifest, and zero orders. | POC-R20; P1 exit gate |

## 4. Acceptance scenarios

| Scenario | Expected result |
| --- | --- |
| Offline container replay | A read-only synthetic fixture replays with networking disabled. The CLI exits `0`, publishes the expected trace and manifest, and creates zero orders. Commit synthetic fixtures under `data/`; exclude licensed inputs under `data/licensed/` from Git. |
| Simultaneous close | For a session starting at `14:30Z`, the `14:34Z` snapshot contains only the `1m` close. The `14:35Z` snapshot contains the `1m` close and the finalized `5m` bar with exact known-answer OHLCV. There is no early or separate aggregate publication. |
| Availability and repeatability | No snapshot is delivered before all its bars are available. Identical inputs produce identical ordered logical snapshots; appending later rows does not alter a finalized snapshot in the original range. |
| Scheduled break and restart | A `5m` bucket starting at `10:00` that is cut short by a `10:02` break is marked `TRUNCATED`. A scheduled `10:12` reopen yields the next full `5m` close at `10:17`. A process restart produces the same calendar-based boundaries. A full bucket ending exactly at a break stays complete. |
| Calendar cases | Overnight bars belong to the correct trading session. Holidays and scheduled breaks do not raise gap errors. DST preserves the expected UTC minutes without confusing repeated local times. A daily bar covering all scheduled minutes of an early-close session is complete. |
| Range edges and failures | Test a mid-bucket start with and without usable earlier rows, a CSV ending mid-bucket, missing scheduled minutes at either edge and within the range, duplicates, malformed or off-tick prices, and a late invalid row. Invalid runs emit the expected diagnostic and leave no result artifacts. |
| P0 regression | The in-memory fixture still replays offline with one close in a one-entry snapshot and zero orders. Repeatability, unsupported-mode rejection, and New York timestamp presentation remain covered. |

## 5. Design details to finalize

- Define the instrument and calendar YAML schemas, including the representation of overnight trading and DST transitions.
- Specify exact start/end inclusivity for the requested replay range and how earlier rows are selected for warm-up. The first or last row present in the CSV does not prove that the scheduled range is complete.

## 6. References

- [P1 design decisions](../docs/p1-market-data-decisions.md) and [domain glossary](../GLOSSARY.md)
- [ADR 0003: POC arbitration, SPI, and module topology](../architecture/adr/0003-poc-arbitration-spi-and-module-topology.md)
- [ADR 0004: Market-data publication](../architecture/adr/0004-market-data-publication.md)
- [P0 Foundation specification](../openspec/specs/poc-foundation/spec.md), especially P0-R02 and P0-R03 for the one-entry snapshot transition
