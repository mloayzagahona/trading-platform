# Market-data retention drills

Run the synthetic termination and readiness drill from the repository root with Java 25:

```sh
./mvnw -B -pl trading-app -am -Dtest=DatasetPurgeCommandTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

The drill suspends dataset access before it inventories or removes copies. The host inventory must account for database rows, aggregates, archives, caches, derived results, and recovery copies. Assign opaque location IDs. Do not put filesystem paths, URLs, or data values in the inventory IDs or evidence.

A shared copy with an authorized remaining reference stays in place and records a binding exception. A failed removal records only a failure category. An empty inventory, a binding exception, or a failed removal does not demonstrate a complete purge. Complete evidence must cover every tracked kind (database rows, aggregates, archives, caches, derived results, and recovery copies) with every location removed; missing a kind blocks readiness. Keep real-data access blocked until the rights gate and purge evidence both pass for the exact dataset.

Physical deletion from WAL, backups, and restore paths requires separate operator and provider approval. Deleting SQL rows does not prove physical deletion. The synthetic drill is a repository test, not a public command or an approval to use licensed data. Revocation tombstones are keyed by dataset ID without a generation foreign key, so deleting database generation rows during purge cannot erase the denial record or revive affected access.

The database denies new snapshot reads when a revocation takes effect. Immediate revocation records the revocation and drains reader sessions in one SQL statement; a rolled-back transaction persists no revocation. Future-dated revocation records the row and schedules a TimescaleDB drain job, so the job still drains sessions when the effective time arrives if the caller process exits. The internal drain helper is not granted to operational roles. Retrying revocation is safe.

`market_data_reader` is one shared role. Suspension drains every active session of that role, including sessions reading unaffected datasets. Unaffected reads return on reconnect while the affected dataset stays denied; this global blast radius is the deliberate fail-safe policy for this POC. If existing reader sessions cannot be disconnected, new logins are disabled for the whole role and the blocked state prevents restore until every blocked dataset is cleared and no reader sessions remain. Purge does not start while blocked. Drain sessions and restore access only after the affected path is blocked.

`restore_reader_access` only re-enables shared-role login after sessions are drained; it does not clear revocation tombstones or in-process `RevocationCoordinator` denials. Revocation is permanent for the dataset in this POC: restarting the process or restoring shared-role login does not revive affected access, and there is no in-memory clear or resume operation.

Snapshot-read functions require `READ COMMITTED` or `READ UNCOMMITTED` isolation. `REPEATABLE READ` and `SERIALIZABLE` transactions are denied with SQLSTATE `MD007` (category `MD_SNAPSHOT_UNAVAILABLE`, message "snapshot reads require read committed isolation") because a stale transaction snapshot could miss a committed revocation. Use `READ COMMITTED` for snapshot reads. Data already returned to a client cannot be recalled.

On an existing local database volume, ask the database administrator to apply these role grants before running the readiness check. Do not rerun the empty-volume bootstrap script.

```sql
ALTER ROLE market_data_migrator CREATEROLE;
GRANT market_data_reader TO market_data_migrator WITH ADMIN TRUE, INHERIT FALSE, SET FALSE;
GRANT pg_signal_backend TO market_data_migrator;
```

## Cold acceptance drill

Run the cold acceptance tests with the local TimescaleDB container:

```sh
./mvnw -B -pl trading-app -am '-Dtest=ColdBenchmarkRunnerTest,ColdBenchmarkPipelineTest' \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

The drill exercises discovery, paced collection, staging, aggregation, roll preparation, and confirmed publication with a synthetic provider. The timing tests check the limit with a controlled clock. A run at exactly 600 seconds fails. Acceptance also requires compliant pacing, no prior cached data, strict coverage for all eight frames across NQ, ES, YM, and GC for a common span of at least two calendar months, and a confirmed database generation. Coverage completeness is scoped to the frozen provider calendar: every scheduled open bucket inside the common span must be strict, while calendar-declared closures are not gaps; provider schedule omissions remain provider provenance. The synthetic fixture declares its open sessions and closures explicitly across the two-month span. The runner recomputes pacing from attempt start timestamps and uses host-supplied cache and authoritative commit verifiers before accepting a result. Elapsed acceptance uses the monotonic time source; the injected wall clock supplies only the absolute execution deadline and decision timestamps.

A synthetic pass does not count as a licensed benchmark. A licensed run requires separate written authorization, verified retention controls, and an independently measured result under 600 seconds. No licensed run is part of this POC.
