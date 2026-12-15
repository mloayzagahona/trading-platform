# Tasks

## 1. Core contracts (trading-core, JDK-only)

- [x] 1.1 Add the `Timeframe` enum (`1m`, `5m`, `15m`, `1h`, `4h`, `1d`) and extend `CandleBar` with `timeframe` and `sourceSequence`, preserving existing invariants; verify with core record tests and `./mvnw -pl trading-core verify`
- [x] 1.2 Add `MarketSnapshot` (watermark plus immutable closed-bar entries) and the JDK-only `MarketSnapshotListener` seam; verify immutability and entry-ordering tests pass
- [x] 1.3 Add the `ExchangeCalendar` contract and replay-range value types (minute-aligned UTC bounds, session minute enumeration); verify contract unit tests and ArchUnit keep `trading-core` JDK-only

## 2. Instrument metadata and exchange calendar (trading-market-data)

- [x] 2.1 Add Jackson dataformat-YAML scoped to `trading-market-data` and implement versioned instrument-metadata YAML loading and validation (contract id, root, exchange, tick size, point value/multiplier, currency, expiry/rollover); verify validation tests cover missing and invalid entries
- [x] 2.2 Implement calendar YAML loading with declared exchange timezone, dated sessions, explicit offset-bearing trading intervals, and explicit closed dates; verify parsing tests cover versioned revisions and rejection of missing session rules
- [x] 2.3 Implement calendar evaluation: scheduled-minute enumeration, closures, scheduled breaks, DST transitions, and early-close detection; verify tests for holiday and break intervals raising no gap errors, DST preserving expected UTC minutes, and fall-back repeated local times staying distinct

## 3. CSV ingestion and row validation (trading-market-data)

- [x] 3.1 Implement the strict one-minute CSV row reader with schema, `BAR_END_UTC` timestamp, chronological sequence, OHLC relationship, tick alignment, and nonnegative integer volume validation; verify known-good rows parse and each invalid case (malformed, duplicate, out-of-order, off-tick, negative volume) fails with file, row, and reason
- [x] 3.2 Wire validation failures to the single structured diagnostic and confirm a failed run publishes no manifest or partial artifacts; verify with failure-path tests

## 4. Configuration binding and replay range (trading-app, trading-market-data)

- [x] 4.1 Bind and validate `MarketDataProperties` under `trading.market-data` (inputs, exact contract id, calendar revision, configured timeframes, minute-aligned `start`/`end`) in a startup initializer before the source opens; verify unsupported-mode rejection and invalid-configuration startup tests pass with no source opened
- [x] 4.2 Implement the CSV-backed `BarSource` with range selection replaying bars closing after `start` and at or before `end`, accepting earlier validated warm-up rows; verify range-edge tests including a bar closing exactly at `start` excluded and missing scheduled in-range minutes failing the run

## 5. Bar aggregation (trading-market-data)

- [x] 5.1 Implement session-grid intraday aggregation (`5m`, `15m`, `1h`, `4h`) restarting at scheduled reopens, publishing schedule-truncated buckets at the break with a `TRUNCATED` flag and excluding them from pattern inputs; verify known-answer OHLCV tests and the `10:00`-bucket cut by a `10:02` break yielding the next full close at `10:17`
- [x] 5.2 Implement `1d` bars spanning the full session including its overnight portion, complete when every scheduled minute is present including early-close days; verify with early-close and overnight-session fixtures
- [x] 5.3 Withhold the cropped first aggregate when warm-up rows are unavailable while base bars continue publishing, and withhold forming buckets at end-of-file; verify both behaviors with dedicated tests
- [x] 5.4 Verify restart invariance: bucket boundaries are calendar-derived, so a process restart produces identical boundaries; verify with a restart-simulation test

## 6. Snapshot publication and app wiring (trading-backtesting, trading-app)

- [x] 6.1 Change `ReplayCoordinator` to publish exactly one immutable `MarketSnapshot` per watermark synchronously through `MarketSnapshotListener`, no earlier than the latest included bar availability; verify snapshot-ordering and availability tests pass
- [x] 6.2 Wire snapshot listeners in `trading-app` and update console output; update `SyntheticBarFixture` (canonical `CandleBar` constructor call for the new record components, and snapshot-listener assertions replacing the `BarClosed` event listener) while keeping it test-scoped; retain the `No market-data source configured for BACKTEST` failure; verify packaged CLI startup checks still pass
- [x] 6.3 Update P0 regression tests (P0-R02/P0-R03 scenarios) to assert one-entry snapshot publication, repeatability, unsupported-mode rejection, and New York timestamp presentation; verify all updated tests pass

## 7. Provenance manifest (trading-app, trading-market-data)

- [x] 7.1 Implement the success-only manifest with SHA-256 identities for the CSV, instrument metadata, calendar, and effective validated configuration, plus the calendar version, written atomically to a configured writable results directory; verify manifest-content tests and that failed runs leave no manifest or partial artifacts

## 8. Fixtures and offline acceptance gate

- [x] 8.1 Commit synthetic fixtures under `data/` (valid session, holiday closures, DST transition, truncated session, overnight trading) and add `data/licensed/` to `.gitignore`; verify fixtures load and `git status` shows no licensed inputs tracked
- [x] 8.2 Extend `.github/workflows/p0-verify.yml` with a packaged-CLI check that replays the synthetic fixture from a read-only mount with networking disabled, asserting exit `0`, the expected snapshots, the manifest, and zero orders; verify the workflow step runs green in CI
- [x] 8.3 Run the full exit gate: `./mvnw spotless:apply`, then `./mvnw -B verify`, then the offline synthetic-replay and packaged-CLI smoke checks from README; verify formatting, Error Prone, tests, architecture checks, and the JaCoCo gate all pass

## Workflow follow-up

- [x] Update `progress.md` P1 status and the standalone P1 EARS specification status after implementation and verification.
- [x] Sync the `market-data` delta and `poc-foundation` modifications into the main specs, then archive the change after review requirements are satisfied.
