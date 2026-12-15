# P1 market data: design decisions

This records the decisions accepted during the P1 design review. It is an input to the future OpenSpec change, not an implementation status report. See [ADR 0003](../architecture/adr/0003-poc-arbitration-spi-and-module-topology.md) for module boundaries, [ADR 0004](../architecture/adr/0004-market-data-publication.md) for publication rationale, and the [glossary](../GLOSSARY.md) for domain terms.

| Question | Accepted decision |
| --- | --- |
| Q1. Contract placement | Put shared JDK-only records and interfaces in `trading-core`. Keep CSV/YAML adapters, validation, and aggregation implementations in `trading-market-data`. |
| Q2. CLI integration | Compose a CSV-backed `BarSource` in `trading-app` in P1, so the packaged CLI can replay configured local inputs. Retain the in-memory P0 smoke fixture. |
| Q3. Calendar contract | Define a versioned `ExchangeCalendar` contract in core, backed by YAML in market data. Use it to distinguish expected bars from closures and record the calendar revision in run provenance. |
| Q4. Atomic publication | Deliver one complete snapshot when base and aggregate bars close at the same watermark. Do not expose a subset to consumers. |
| Q5. Snapshot shape | `MarketSnapshot` contains the watermark and an immutable collection of closed-bar entries. A single close uses the same envelope. Q12 settles the entry type. |
| Q6. Bucket alignment | Align aggregates to calendar session boundaries. The daily bar covers the trading day, including its overnight portion. Flag truncated buckets and exclude incomplete bars from pattern inputs; never synthesize missing candles. |
| Q7. Validation failures | Exit nonzero and emit one structured diagnostic with file, row where applicable, and reason. A failed run publishes no partial result artifacts. |
| Q8. Fixture policy | Commit synthetic fixtures; exclude licensed data under `data/licensed/`. |
| Q9. P1 provenance | Emit a minimal success manifest with SHA-256 identities for the CSV, instrument metadata, calendar, and effective validated configuration, plus the calendar version. Defer the full trading report suite. |
| Q10. Configuration binding | Use one `MarketDataProperties` record under `trading.market-data`, with a core `Timeframe` enum for configured timeframes. Bind and validate required inputs during startup before replay opens the source. |
| Q11. Fixture layout | Keep the example CSV, instrument metadata, and calendar in `data/`, with synthetic scenarios for holiday closures, DST transitions, truncated sessions, and overnight trading. |
| Q12. Event model | `MarketSnapshot` is the sole publication event. `BarClosed` is the per-bar entry, not a separately published event. |
| Q13. Delivery seam | Define `MarketSnapshotListener` in `trading-core` and wire listeners in `trading-app`. Deliver synchronously within replay, preserving analysis-before-strategy ordering and bar availability. |
| Q14. Calendar YAML | Require a calendar ID and version, explicit regular and overnight session timing, holidays, and DST handling. Record both version and file SHA-256; never guess missing session rules. |
| Q15. Instrument YAML | Require versioned entries keyed by configured contract ID, with root, exchange, tick size, point value or multiplier, and currency, plus expiry and rollover information where applicable. |
| Q16. Scheduled breaks | Close any shortened intraday bucket at the scheduled break, publish it with a shortened flag, and exclude it from pattern inputs. Restart the intraday grid at reopen. Expect no base bars during the break; a missing required bar during active trading still fails validation. The daily bar spans the full trading session and is not incomplete solely because of a scheduled break. |
