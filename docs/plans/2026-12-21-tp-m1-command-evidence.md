# TP-M1 Command and Verification Evidence

| Attribute | Value |
|---|---|
| Date | 2026-12-21 |
| Milestone / item | TP-M1.0 / G1 readiness / review item 9; plan-conformance remediation |
| Branch | `feature/tp-m1-plan` |
| Code revision | `dd256a5` (`docs(tp-m1): point G1 smoke line to final command evidence`) |
| Verification baseline | `dd256a59105630d6e2f23b27513d141cf1121d5e` (clean tree) |
| Environment | Java `25.0.5.1` Temurin, Maven `3.9.11`, Docker Compose TimescaleDB `2.23.1-pg17`, PostgreSQL `17.6` |
| Evidence directory | [docs/plans/evidence/tp-m1-2026-12-21/](evidence/tp-m1-2026-12-21/) |
| Manifest | [manifest.sha256](evidence/tp-m1-2026-12-21/manifest.sha256) |
| Status | **VERIFIED** — all commands exit `0`; secret scans clean |

## 1. Commands and results

The full verification and the network-disabled offline smoke were re-run against the final
plan-conformance revision `dd256a5` and are the authoritative build/smoke evidence for this
branch. The local DB readiness, calendar, and MNQ metadata checks are the original G1 readiness
records captured at revision `29e9e50`; they were not re-run for this pass and remain valid
evidence for U1–U3, but they predate the task 1.7 composition and the remediation commits.

| Check | Command | Exit | Result | Artifact |
|---|---|---|---|---|
| Full verification (`dd256a5`) | `./mvnw -B -T 1C clean verify` | `0` | `BUILD SUCCESS`; 895 tests across 6 modules (`trading-app`: 404), 0 failures/errors/skipped; Spotless, Error Prone, architecture checks, and aggregate JaCoCo gate green | [verify-summary.txt](evidence/tp-m1-2026-12-21/verify-summary.txt) |
| Network-disabled offline smoke (`dd256a5`) | `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am '-Dtest=SyntheticReplayTest' -Dsurefire.failIfNoSpecifiedTests=false test` | `0` | `BUILD SUCCESS`; 1 test, 0 failures/errors/skipped; no database or provider connection opened | [offline-smoke.txt](evidence/tp-m1-2026-12-21/offline-smoke.txt) |
| Local DB readiness + startup test (`29e9e50`, historical) | `python3 scripts/market-data/local_db_readiness.py --env-file /tmp/opencode/tp-m1-db.env --run-tests` | `0` | Compose healthy; Flyway 12.11.0 `executed=0 applied=001,002,003,004,005,006,007 validated=true`; reader/writer `DatabaseReady profile=timescaledb`; `DatabaseProfileStartupTest` 14/14 passed | [db-readiness.txt](evidence/tp-m1-2026-12-21/db-readiness.txt) |
| Local calendar verification (`29e9e50`, historical) | `python3 scripts/market-data/verify_tp_m1_calendar.py` | `0` | `TP-M1 calendar OK sha256=d4dba0e… sessions=85` | [calendar-local.txt](evidence/tp-m1-2026-12-21/calendar-local.txt) |
| Live Massive calendar verification (`29e9e50`, historical) | `python3 scripts/market-data/verify_tp_m1_calendar.py --env-file /tmp/opencode/massive.env --fetch-massive` | `0` | `TP-M1 calendar OK sha256=d4dba0e… sessions=85 massive=verified` | [calendar-live.txt](evidence/tp-m1-2026-12-21/calendar-live.txt) |
| Live Massive MNQ metadata verification (`29e9e50`, historical) | `python3 scripts/market-data/verify_tp_m1_metadata.py --env-file /tmp/opencode/massive.env` | `0` | `TP-M1 MNQ metadata OK as_of=2026-11-20 product=MNQ type=single unit_of_measure_qty=2.0 currency=USD ticker=MNQZ6 tick=0.25 last_trade=2026-12-18 venue=XCME` | [metadata-live.txt](evidence/tp-m1-2026-12-21/metadata-live.txt) |

## 2. Sanitization and secret handling

- The `dd256a5` full verification and offline smoke use only synthetic fixtures and a local
  network namespace; they read no provider credentials and open no database or provider
  connection. No secret value, bearer token, credential-bearing `next_url`, or raw provider
  payload appears in the committed artifacts.
- The historical live probes at `29e9e50` read `MASSIVE_API_KEY` from an owner-only environment
  file outside the repository; that file is no longer present, and the key was never committed or
  echoed. The current run supplies no credentials.
- Raw Maven logs remain outside the repository (`/tmp/opencode/tp-m1-final-verify-3.log`,
  `/tmp/opencode/tp-m1-final-smoke.log`) and are not committed. Each artifact records the raw log
  SHA-256 and byte size so the exact captured run is identifiable without committing a ~50 MB log.
- A programmatic scan of every committed evidence file and both raw logs against the
  `MASSIVE_API_KEY` value returned `secret_values_present_in_output=false`.

## 3. Reproducibility notes

- The full verification and offline smoke were executed against clean baseline `dd256a5`. The
  full verification ran `./mvnw -B -T 1C clean verify` (exit `0`, `BUILD SUCCESS`, 895 tests,
  0 skipped); the offline smoke ran the `SyntheticReplayTest` selection in an isolated network
  namespace (exit `0`, 1 test).
- The local DB check expects the existing migrated volume and the owner-only env file; the
  calendar live check and metadata check require `MASSIVE_API_KEY` and network access. Those three
  checks are historical `29e9e50` records and were not re-run. The offline smoke check uses an
  isolated network namespace and requires no network.
- Evidence file hashes:

```text
ec641bf8614dd70f2b04255b5a20ea3ef6399cab3c5494f9bd300dd5bf73995e  calendar-live.txt
0a169f02c37ccd4c64456a92319b97e7d1cf830a147fb21f95c6ac861e9f1231  calendar-local.txt
8636322c020fde9c2441df48900183a9d62a2abbbd39680d8f0c0f56ee5bbed3  db-readiness.txt
ad1ee5ca9a01346e0beeee1f33016fef5efc30b557cab49dca4e40e91d6fb209  metadata-live.txt
b750832f621d2a625c319c54090c32d043490bb62486f6179a20c17e7c180252  offline-smoke.txt
13caafeb4b1f39f63f6cc61a129dc7ca3e4d5686b50fda9596ba51071ed3b5e9  verify-summary.txt
```
