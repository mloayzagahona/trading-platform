# Massive Futures REST API — Connectivity & Aggregates Reference

**Status:** Verified 2026-12-20 against the official docs (`massive.com/docs/rest/quickstart.md`, `massive.com/docs/rest/futures/aggregates.md`, `massive.com/docs/llms.txt` index) and live read-only probes (HTTP 200, real MNQZ6 1-min bars). Probes consumed a handful of requests; nothing was persisted.

- **Base URL:** `https://api.massive.com`. **Auth:** `apiKey=<key>` query param OR `Authorization: Bearer <key>` header — prefer Bearer because the M1 spec (§4.1) forbids secrets in URLs/logs. The project key lives in the `MASSIVE_API_KEY` environment variable (verified working 2026-12-20); never commit, echo, or record it.
- **Endpoint** `GET /futures/v1/aggs/{ticker}`: `resolution=<n><sec|min|hour|session|week|month|quarter|year>` (minute max multiplier 59min; unsupported → 400); `window_start` with `.gte/.gt/.lte/.lt` suffixes accepts `YYYY-MM-DD` or epoch nanoseconds; `sort=field.direction` dotted notation; `limit` 1–50000 (default 1000).
- **Pagination:** JSON responses carry `next_url` (cursor param is base64 of the query); Arrow binary responses use a `Link: rel="next"` header instead. Follow until absent.
- **Python SDK:** PyPI package `massive` (v2.15.0 tested 2026-12-20). `RESTClient(api_key)` → `client.list_futures_aggregates(ticker=..., resolution=..., sort=..., limit=..., window_start_gte/gt/lt/lte=...)` yields `FuturesAgg` objects mirroring the REST schema (`settlement_price=None` intraday). **The iterator auto-follows `next_url` and does NOT stop at `limit`** — add a `break` or window bounds or it pages the entire contract history.
- **Response:** `{request_id, status, results[], next_url?}`; each result has `ticker`, `window_start` (epoch **nanoseconds**), `session_end_date`, `open/high/low/close`, `volume` (contracts), `transactions` (trade count), `dollar_volume`. `settlement_price` only on session/week/month/quarter/year candles — never intraday.
- **Gotcha 1 — `dollar_volume` is not dollars:** it is the raw sum of price×size in quoted price units (no contract multiplier applied). VWAP = `sum(dollar_volume)/sum(volume)` works regardless; multiply by the contract multiplier (e.g. USD 2/point for MNQ) for notional.
- **Gotcha 2 — date-form bounds snap to session starts:** a futures session opens the evening before its `session_end_date` (probe: first bar for `gte=2026-11-01` was the 23:00 UTC = 18:00 EST session-open minute settling 2026-11-02). A single UTC calendar-day window therefore straddles two vendor sessions. Use epoch-nanosecond bounds for deterministic windows; this explains M1 spec §2.1's "partial boundary groups".
- **Plans/recency:** Futures Basic = 8-hour-delayed history, 2 years deep; higher plans real-time/all history; records back to 2017-04-03. Rate limits are not documented on these pages — follow the project's SRC-03/04 pacing (4 attempts/minute) and M1 spec §4.2 error rules (429 `Retry-After` + backoff, transient 5xx/timeouts bounded, 401/403 blocked, invalid schema quarantined).
- **Contract discovery:** `GET /futures/v1/contracts` (`product_code`, `ticker`, historical date) — docs at `massive.com/docs/rest/futures/contracts.md`. Needed for historical lookups (e.g. MNQZ6 expired 2026-12-18).

## Verified query example (M1 spec §4.2 pattern)

```python
import os
from massive import RESTClient

client = RESTClient(os.environ["MASSIVE_API_KEY"])  # never hardcode keys

bars = []
for b in client.list_futures_aggregates(
    ticker="MNQZ6",
    resolution="1min",
    window_start_gte="1793577600000000000",  # 2026-11-02T00:00:00Z, epoch ns
    window_start_lt="1793664000000000000",   # 2026-11-03T00:00:00Z, epoch ns
    sort="window_start.asc",
    limit=50000,
):
    bars.append(b)
```

Observed 2026-12-20: 1,380 bars (= one full CME trading day: 1,440 minutes minus the 60-minute maintenance halt at 21:00–22:00 UTC), strictly ascending, exactly one non-60s step (the maintenance gap), `session_end_date` values `2026-11-02` and `2026-11-03` — confirming that canonical `session_date` must be derived independently (M1 spec §4.4), not taken from vendor labels.