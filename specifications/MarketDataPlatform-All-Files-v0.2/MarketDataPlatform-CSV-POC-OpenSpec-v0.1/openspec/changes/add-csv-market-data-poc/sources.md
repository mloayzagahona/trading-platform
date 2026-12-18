# Source evidence — checked 2026-12-18

- **[S1] [Massive Futures plan](https://massive.com/pricing?product=futures)** — Basic advertised free, 2-year history, minute data, four exchanges, individual use; no flat files listed.
- **[S2] [Aggregate API](https://massive.com/docs/rest/futures/aggregates?assetClass=futures&license=personal&name=futures_basic)** — 1min, half-open timestamp filters, 50,000 rows/page, 8-hour historical recency; transactions, dollar_volume; no bar when no trades.
- **[S3] [Contracts API](https://massive.com/docs/rest/futures/contracts)** — Point-in-time discovery, up to 1000 rows/page; trade dates, tick size, outright type.
- **[S4] [Schedules API](https://massive.com/docs/rest/futures/schedules)** — UTC event timestamps, session dates, range modifiers, up to 1000 rows/page; actual schedule history starts 2025-03-17.
- **[S5] [Rate limits](https://massive.com/knowledge-base/article/what-is-the-request-limit-for-massives-restful-apis)** — Free 5/min per asset class; keys share entitlement; no separately published hourly cap in this source.
- **[S6] [Futures intraday example](https://massive.com/knowledge-base/article/how-do-i-get-intraday-bars-for-a-futures-contract)** — Outright lookup then bar request; historical type filter anomalies; nearest expiry not necessarily liquid.
- **[S7] [Individuals terms (2026-11-24)](https://massive.com/legal/individuals-terms-of-service)** — Personal use only; authorization, account responsibility, no credential sharing.
- **[S8] [Market Data terms (2026-11-03), §§1, 4.3, 5, 8, 9](https://massive.com/legal/market-data-terms-of-service)** — Conditional local storage; CME source terms; no unauthorized redistribution or AI training; immediate CME purge on license end.
- **[S9] [CME Subscriber Addendum (June 2026)](https://www.cmegroup.com/market-data/files/ILA-Subscriber-Addendum-june-2026.pdf)** — Source-specific permission, non-display, redistribution and retention constraints; confirm actual subscriber agreement.
- **[S10] [OpenSpec schema](https://github.com/Fission-AI/OpenSpec/blob/main/schemas/spec-driven/schema.yaml)** — Proposal/design/tasks + capability delta specs with SHALL and scenarios.
- **[S11] [OpenSpec CLI](https://github.com/Fission-AI/OpenSpec/blob/main/docs-lab/reference/cli.md)** — Strict change validation command.

Account rights and authenticated API results not verified. Obtain written confirmation before real-data processing.
