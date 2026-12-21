# TP-M1 Calendar Provenance and Source Evidence

| Attribute | Value |
|---|---|
| Date | 2026-12-21 |
| Milestone / item | TP-M1.0 task 4 / U2 / D04 |
| Branch | `feature/tp-m1-plan` |
| Status | **VERIFIED** — pinned calendar matches live contracted-provider schedule |
| Pinned artifact | `data/licensed/calendar.yaml` (gitignored; never committed) |

## 1. Pinned calendar identity

- **File:** `data/licensed/calendar.yaml` (gitignored under `data/licensed/`).
- **SHA-256:** `d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860`.
- **Calendar id:** `CME`.
- **Version:** `CME-MNQ-2026-12-21`.
- **Exchange time zone:** `America/New_York`.
- **Coverage:** 85 trading sessions from `2026-09-01` through `2026-12-31`; `closedDates` contains `2026-12-25`.

## 2. Provider source and sanitized probe summary

- **Provider source:** Massive `GET https://api.massive.com/futures/v1/schedules`.
- **Query parameters:** `product_code=MNQ`, `session_end_date.gte=2026-09-01`, `session_end_date.lte=2026-12-31`, `limit=1000`, `sort=session_end_date.asc`.
- **Authentication:** `MASSIVE_API_KEY` read in-process from the environment or `--env-file`; sent only in the `Authorization` header. No key appears in this record.
- **Probe time:** `2026-12-21T17:09:38Z` (`2026-12-21 12:09 EST`).
- **HTTP/status:** HTTP `200`, response `status: OK`; no `next_url` was present.
- **Row and event summary:** 518 raw rows; 259 distinct `(session_end_date, event, timestamp)` events across 85 session dates (`2026-09-01` through `2026-12-31`); event values `pre_open`, `open`, and `close`.
- **Interval reconciliation:** duplicates collapsed, `open` mapped to the next `pre_open`/`close`; **0 UTC interval differences** across all 85 sessions versus the pinned calendar.
- **Reconstruction:** reconstructed YAML matched the pinned file and SHA-256 exactly.

Only sanitized summary evidence is recorded. Raw provider payloads, credentials, and raw `next_url` values are not stored or printed. No licensed price data was persisted by this check.

## 3. Reproducible verification

Local hash, schema, and interval validation:

```sh
python3 scripts/market-data/verify_tp_m1_calendar.py
```

Observed output:

```text
TP-M1 calendar OK sha256=d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860 sessions=85
```

Live provider reconciliation plus exact reconstruction check:

```sh
python3 scripts/market-data/verify_tp_m1_calendar.py \
  --env-file /tmp/opencode/massive.env --fetch-massive
```

Observed output:

```text
TP-M1 calendar OK sha256=d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860 sessions=85 massive=verified
```

`/tmp/opencode/massive.env` is an owner-only local file outside the repository. Any environment or owner-only env file that provides `MASSIVE_API_KEY` works with `--fetch-massive`; the key must not be committed or echoed. The script fails closed on hash, schema, provider status, pagination, and reconstruction mismatches.

## 4. Source authority and access notes

Massive is the contracted data provider and the live reference source for this calendar. **No direct CME account or direct CME pull is required.** Direct CME web pages return Akamai HTTP 403 from this environment; that is an environment constraint recorded for provenance, not a pending action. Databento is optional and deferred per D-R7. CME notes holiday hours are subject to change; the pinned version and SHA-256 above are authoritative for this milestone and must be reconfirmed before any later extension.
