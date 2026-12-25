# Databento rights record — TP-M1.2 POC gap-fill snapshot

Status: **OD-2 RATIFIED 2026-12-24.** The Databento terms and approvals for the TP-M1.2 POC
gap-fill snapshot are approved and recorded here. This is the Databento counterpart to the G1
Massive rights record (`MASSIVE-TOS-2026-11-24`/`2026-11-03`, account-scoped written vendor
authorization per `progress.md` and the
[G1 readiness evidence](plans/2026-12-21-tp-m1-g1-readiness-evidence.md)). **It does not extend
G1** (which covers Massive only) **and it does not confer G2 eligibility by itself** (OD-4 was ratified 2026-12-24 — the filled dataset may feed the TP-M1.5 baseline run; the G2 flip still requires the executed gated licensed run). Authority for this POC scope: [SPEC-M1-GAP-001](../specifications/Platform/TradingPlatform-M1-Databento-Gap-Fill-UML-EARS-Specification-v0.1.md).

## Rights basis

- **Verified entitlement (2026-12-20).** The operator account was verified as entitled for
  Databento dataset `GLBX.MDP3` (CME Globex — one dataset covers CME/CBOT/NYMEX/COMEX futures).
  Both the `mbo` and `ohlcv-1m` schemas returned real data with no entitlement errors. The
  gap-fill snapshot was captured under `ohlcv-1m`. Connectivity and query details:
  [docs/databento-rest-api.md](databento-rest-api.md).
- **Maintainer approval (OD-2).** The maintainer ratified OD-2 on 2026-12-24, approving a written
  Databento rights record for the POC snapshot rather than restricting usage (SPEC-M1-GAP-001 §11).
- **Operator direction.** Per the operator's direction of 2026-12-24, any terms or approvals
  related to licensing or acquisition for this POC are assumed approved.

## Scope

This record covers **only** the TP-M1.2 POC gap-fill snapshot: the 180 MNQZ6 one-minute bars left
unresolved by the task 2.2 licensed acquisition (2026-11-11: 120 minutes; 2026-11-12: 60 minutes),
captured from `GLBX.MDP3` / `ohlcv-1m`, symbol `MNQZ6`, confirmed instrument id `42005282`. The
snapshot's recorded role is `independent_comparison_snapshot_not_fill_or_repair`; the gap-fill
repurposing is the POC override labeled per SPEC-M1-GAP-001. Counts and metadata only — no prices
are recorded here.

## Usage restrictions

The filled dataset is a **separate POC artifact**, subject to SPEC-M1-GAP-001's business rules:

- **No G2, certification, attestation, or Massive-licensing claims** (BR-M1GAP-07). The dataset is
  labeled `POC_UNLICENSED` (BR-M1GAP-03) and is never cited as satisfying `TP-M1-R28` comparison,
  certification, attestation, or G2 eligibility (§7.3, AC-M1GAP-013).
- **Dual provenance.** Each filled bar carries source `databento`; dataset-level lineage records
  hashes, counts, covered ranges, and the verbatim snapshot role.
- **Stop at staged.** No publication, no pointer change, no G2 claim.
- **OD-4 RATIFIED 2026-12-24.** The maintainer ruled the filled mixed-source dataset may feed the
  TP-M1.5 November baseline run. This record still approves Databento terms for the POC snapshot
  only: G2 eligibility additionally requires the executed operator-gated licensed run with every
  G2 criterion holding — the rights record alone confers nothing.

## Storage and retention

- The snapshot and run artifacts live under gitignored paths (`.superpowers/sdd/...`, `data/...`)
  and are throwaway harness/test artifacts, not licensed production data.
- Purge follows [docs/market-data-retention.md](market-data-retention.md).
- The Databento API key is supplied only via an owner-only `--env-file` (mode 0600) or the
  `DATABENTO_API_KEY` environment variable, is sent as HTTP Basic auth, and is never printed,
  logged, or committed.

## Rights reference

Operator convention for citing this record as a declared rights reference:
`DATABENTO-POC-GLBX-2026-12-24` (verified entitlement 2026-12-20; OD-2 ratification 2026-12-24).
The format is an operator convention, not a validated schema. Note: the 2026-12-24 maintainer
ruling ([ruling record](plans/2026-12-24-tp-m1-rights-ceremony-removal-ruling.md)) retires the
rights manifest and resolver; the former validator equality check against a resolved
`Rights.reference` is gone — publication now carries the non-blank declared reference as label
hygiene only, with source/account as deterministic in-code facts.