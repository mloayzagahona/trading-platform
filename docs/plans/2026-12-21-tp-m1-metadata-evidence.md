# TP-M1 MNQ Metadata and Profile Baseline Evidence

| Attribute | Value |
|---|---|
| Date | 2026-12-21 |
| Milestone / item | TP-M1.0 / metadata policy D03 / review item 7 |
| Branch | `feature/tp-m1-plan` |
| Status | **VERIFIED** — MNQ contract unit confirmed by Massive product metadata and CME contract specifications; effective-config hash deferred to TP-M1.3 |
| Verification script | `scripts/market-data/verify_tp_m1_metadata.py` |
| Contract / product | `MNQZ6` / `MNQ` (`XCME`) |

## 1. MNQ multiplier and contract metadata

The contracts endpoint returns tick size, venue, and dates but no multiplier or
currency field. The live Massive product endpoint supplies the contract unit and
currency metadata for the approved product.

Sanitized live probe on 2026-12-21:

```text
$ python3 scripts/market-data/verify_tp_m1_metadata.py --env-file /tmp/opencode/massive.env
TP-M1 MNQ metadata OK as_of=2026-11-20 product=MNQ type=single unit=U.S. dollars and cents per index point unit_of_measure=IPNT unit_of_measure_qty=2.0 currency=USD ticker=MNQZ6 tick=0.25 last_trade=2026-12-18 venue=XCME
```

Queries used by the script:

- `GET /futures/v1/products?product_code=MNQ&date=2026-11-20` → HTTP 200,
  `status=OK`, one `type=single` row (the response also contains a combination
  row, which is filtered out).
- `GET /futures/v1/contracts?ticker=MNQZ6&date=2026-11-20` → HTTP 200,
  `status=OK`, one row.

Approved field values:

| Field | Value |
|---|---|
| Product name | `Micro E-mini Nasdaq-100 Index Futures` |
| Product type | `single` |
| Trade / settlement currency | `USD` / `USD` |
| Price quotation | `U.S. dollars and cents per index point` |
| Unit of measure | `IPNT` |
| Unit of measure quantity | `2.0` (USD 2 per index point) |
| Clearing symbol / venue | `MNQ` / `CME` |
| Trading venue | `XCME` |
| Contract ticker | `MNQZ6` |
| Trade / settlement tick size | `0.25` / `0.25` |
| First trade date | `2025-09-19` |
| Last trade / settlement date | `2026-12-18` / `2026-12-18` |
| Active as of `2026-11-20` | `true` |

Official CME sources corroborate the vendor metadata:

- CME Micro E-mini Nasdaq-100 Index Futures Contract Specs — Contract Unit
  `$2 x Nasdaq-100 Index`; Price Quotation `U.S. dollars and cents per index
  point`; Minimum Price Fluctuation `0.25 index points = $0.50`:
  <https://www.cmegroup.com/markets/equities/nasdaq/micro-e-mini-nasdaq-100.contractSpecs.html>
- CME Rulebook Chapter 361, *Micro E-mini Nasdaq-100 Index Futures* — each
  contract valued at `$2.00 times the Nasdaq-100 Index`; unit of trading
  `$2.00 times the Index`; price increment `0.25 Index points = $0.50`:
  <https://www.cmegroup.com/content/dam/cmegroup/rulebook/CME/IV/350/361.pdf>
- CME Initial Listing of Micro E-mini Index Futures Contracts, Submission
  No. 19-140 — MNQ trading unit `$2 x Nasdaq-100 Index`:
  <https://www.cmegroup.com/content/dam/cmegroup/market-regulation/rule-filings/2019/4/19-140_2.pdf>

Direct HTTP downloads from `cmegroup.com` return Akamai HTTP 403 in this
environment, the same environment constraint recorded for the calendar. The
official CME page content above was retrieved through the search index and is
cited only as corroboration; the live Massive product record is the contracted
provider verification. No raw provider payload or credential is stored in this
document.

## 2. Profile baseline and effective-config deferral

The restricted profile is `TTFM_2027_POC_FIXED_H4_M15` (`SPEC_VERSION` 0.7).
Its effective configuration is the installed native defaults plus
`forInstrument` injection of `contractId` and `tickSize` from instrument facts
and `quantity` from `trading.backtesting.quantity`. No production overlay
channel exists today.

The authoritative `effective-config.yaml` and its immutable registry hash are
produced by **TP-M1.3** (M1 specification §6.2 and plan TP-M1.3 task 3.2) after
the TP-M1.2 dataset ID/hash and warmup range, TP-M1.4 coverage/exclusions, and
reviewed decisions are settled. Producing an early standalone hash at TP-M1.0
would omit those inputs and risk drifting from the TP-M1.3 registry artifact, so
it is intentionally deferred rather than produced provisionally.

For TP-M1.2 certification, the connector or manifest verification should pin the
`type=single` `/futures/v1/products` record alongside the `/futures/v1/contracts`
record, currency, and price quotation, and fail closed when they disagree with
the approved metadata policy.
