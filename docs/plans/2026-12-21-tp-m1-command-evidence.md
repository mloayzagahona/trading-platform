# TP-M1 Command and Verification Evidence

| Attribute | Value |
|---|---|
| Date | 2026-12-21 |
| Milestone / item | TP-M1.0 / G1 readiness / review item 9 |
| Branch | `feature/tp-m1-plan` |
| Code revision | `29e9e50` (`fix(market-data): resolve acquisition bounds from calendar sessions`) |
| Verification baseline | `0315b6d66030ba4e02890b3a9bfcc6c0d692e4c2` (clean tree; docs-only commit after `29e9e50`) |
| Environment | Java `25.0.5.1` Temurin, Maven `3.9.11`, Docker Compose TimescaleDB `2.23.1-pg17`, PostgreSQL `17.6` |
| Evidence directory | [docs/plans/evidence/tp-m1-2026-12-21/](evidence/tp-m1-2026-12-21/) |
| Manifest | [manifest.sha256](evidence/tp-m1-2026-12-21/manifest.sha256) |
| Status | **VERIFIED** — all commands exit `0`; secret scans clean |

## 1. Commands and results

| Check | Command | Exit | Result | Artifact |
|---|---|---|---|---|
| Full verification | `./mvnw -B verify` | `0` | `BUILD SUCCESS`; 765 tests across 6 modules (`trading-app`: 305), 0 failures/errors/skipped; Spotless, Error Prone, architecture checks, and aggregate JaCoCo gate green | [verify-summary.txt](evidence/tp-m1-2026-12-21/verify-summary.txt) |
| Network-disabled offline smoke | `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am '-Dtest=SyntheticReplayTest,DatabaseProfileStartupTest#offlineReplayDoesNotCreateOrConnectToDatabase' -Dsurefire.failIfNoSpecifiedTests=false test` | `0` | `BUILD SUCCESS`; 3 tests, 0 failures/errors/skipped | [offline-smoke.txt](evidence/tp-m1-2026-12-21/offline-smoke.txt) |
| Local DB readiness + startup test | `python3 scripts/market-data/local_db_readiness.py --env-file /tmp/opencode/tp-m1-db.env --run-tests` | `0` | Compose healthy; Flyway 12.11.0 `executed=0 applied=001,002,003,004,005,006,007 validated=true`; reader/writer `DatabaseReady profile=timescaledb`; `DatabaseProfileStartupTest` 14/14 passed | [db-readiness.txt](evidence/tp-m1-2026-12-21/db-readiness.txt) |
| Local calendar verification | `python3 scripts/market-data/verify_tp_m1_calendar.py` | `0` | `TP-M1 calendar OK sha256=d4dba0e… sessions=85` | [calendar-local.txt](evidence/tp-m1-2026-12-21/calendar-local.txt) |
| Live Massive calendar verification | `python3 scripts/market-data/verify_tp_m1_calendar.py --env-file /tmp/opencode/massive.env --fetch-massive` | `0` | `TP-M1 calendar OK sha256=d4dba0e… sessions=85 massive=verified` | [calendar-live.txt](evidence/tp-m1-2026-12-21/calendar-live.txt) |
| Live Massive MNQ metadata verification | `python3 scripts/market-data/verify_tp_m1_metadata.py --env-file /tmp/opencode/massive.env` | `0` | `TP-M1 MNQ metadata OK as_of=2026-11-20 product=MNQ type=single unit_of_measure_qty=2.0 currency=USD ticker=MNQZ6 tick=0.25 last_trade=2026-12-18 venue=XCME` | [metadata-live.txt](evidence/tp-m1-2026-12-21/metadata-live.txt) |

## 2. Sanitization and secret handling

- DB and provider secrets remain only in owner-only environment files outside the
  repository (`/tmp/opencode/tp-m1-db.env` and `/tmp/opencode/massive.env`, mode
  `0600`). No secret value, bearer token, credential-bearing `next_url`, or raw
  provider payload appears in the committed artifacts.
- Raw Maven logs remain outside the repository (`/tmp/opencode/tp-m1-evidence-*.log`)
  and are not committed. Each artifact records the raw log SHA-256 and byte size
  so the exact captured run is identifiable without committing a 40 MB log.
- A programmatic scan of every committed evidence file against the actual values
  from both owner-only env files returned
  `secret_values_present_in_output=false` for each artifact.

## 3. Reproducibility notes

- The full verification, offline smoke, calendar checks, metadata check, and DB
  readiness run were executed against clean baseline `0315b6d` with code
  unchanged from `29e9e50`.
- The local DB check expects the existing migrated volume and the owner-only env
  file; the calendar live check and metadata check require `MASSIVE_API_KEY` in
  the owner-only env file and network access. The offline smoke check uses an
  isolated network namespace and requires no network.
- Evidence file hashes:

```text
ec641bf8614dd70f2b04255b5a20ea3ef6399cab3c5494f9bd300dd5bf73995e  calendar-live.txt
0a169f02c37ccd4c64456a92319b97e7d1cf830a147fb21f95c6ac861e9f1231  calendar-local.txt
8636322c020fde9c2441df48900183a9d62a2abbbd39680d8f0c0f56ee5bbed3  db-readiness.txt
ad1ee5ca9a01346e0beeee1f33016fef5efc30b557cab49dca4e40e91d6fb209  metadata-live.txt
133b5eb95396878cf045c6fd43eb25636f389f7e7f7974bc2f825f99d200c0ee  offline-smoke.txt
de9eedbcb9b3527234bef450c554d561910eaea54ddefed79bc6c2611fcc3590  verify-summary.txt
```
