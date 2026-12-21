# Databento Historical API — Connectivity & GLBX.MDP3 Reference

**Status:** Verified 2026-12-20 via live read-only queries with the official Python SDK (`databento`, run through `uv run --with databento`): a 100-record `mbo` pull and `ohlcv-1m` pulls for the ES/NQ/YM/GC/CL roots. Nothing was persisted. Related: `docs/massive-rest-api.md` (primary provider).

- **Dataset:** `GLBX.MDP3` = CME Globex Market Data Platform 3.0 feed; one dataset covers CME, CBOT, NYMEX, and COMEX futures (ES/NQ/YM index futures, GC gold, CL crude, plus micros like MES/MNQ/MGC).
- **Connect:** `import databento as db; client = db.Historical("<api-key>")`. The package is not installed in the system Python (3.15.3) — run via `uv run --with databento`. API keys are provided per session by the operator; never commit, echo, or log them, and rotate any key that has appeared in plaintext.
- **Fetch:** `client.timeseries.get_range(dataset=..., schema=..., symbols=[...], stype_in=..., start=..., end=..., limit=...)` → iterator of records (`data.replay(print)` streams them). `limit` caps total records across all symbols combined.
- **Verified entitlements:** `mbo` (MboMsg: full order book) and `ohlcv-1m` (OhlcvMsg: `ts_event` UTC nanoseconds, int64 prices at scale 1e-9 — use the `pretty_*` fields; plus `volume` and `instrument_id`). Raw schemas (`mbp-1`, `trades`) and standardized schemas (`definition`, `status`) exist on the dataset but their entitlement is unconfirmed.
- **Symbols:** standardized-schema root symbols (`ES.FUT`, …) require `stype_in='parent'`. Unresolved symbols produce a `BentoWarning` ("did not resolve") and an empty result instead of an error — check warnings when a query returns nothing.
- **Gotcha 1 — parent fan-out:** `stype_in='parent'` returns every contract month under the root plus spread instruments (they show up as negative or tiny prices). For a clean single-product series, resolve `instrument_id` → symbol via the `definition` schema (which also requires a `start` argument — omitting it raises `TypeError`) and filter to actual futures contract months. Databento does not auto-roll candles into a continuous front-month series.
- **Gotcha 2 — range-start snapshot:** the first records of a range carry `flags=SNAPSHOT | BAD_TS_RECV` with `ts_recv` normalized to the range start; that is expected behavior, not corruption.
- **Time handling:** `ts_event` is UTC nanoseconds — consistent with the platform's replay/time ADR (preserve UTC instants; render operator-facing timestamps in `America/New_York`).
- **M1 spec positioning:** Databento is an optional independent validation provider (TP-M1-R28): fetch into a *separate* snapshot, reconcile contract/session/schema semantics, and report differences without merging. No real-data persistence before written rights approval (gate G1); successful API calls are not license evidence.

## Verified query example (ohlcv-1m, five products)

```python
import databento as db

client = db.Historical("<api-key>")  # provided per session; never store or commit

data = client.timeseries.get_range(
    dataset="GLBX.MDP3",
    schema="ohlcv-1m",
    symbols=["ES.FUT", "NQ.FUT", "YM.FUT", "GC.FUT", "CL.FUT"],
    stype_in="parent",
    start="2023-01-09T14:30",
    end="2023-01-09T15:30",
    limit=1000,
)
for rec in data:
    print(rec.ts_event, rec.instrument_id, rec.volume)
```

Observed 2026-12-20 (one-hour window; counts only — no market-data values persisted): all five roots resolved and returned candles, with front-month prices plausible for January 2023. Per-root counts were ES 108, NQ 111, YM 74, GC 331, CL 1,000 (limit reached) — multiple contract months interleave under a single root query, so filter by contract month before storing.