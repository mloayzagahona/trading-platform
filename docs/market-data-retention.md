# Market-data retention drills

Run the synthetic termination and readiness drill from the repository root with Java 25:

```sh
./mvnw -B -pl trading-app -am -Dtest=DatasetPurgeCommandTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

The drill suspends dataset access before it inventories or removes copies. The host inventory must account for database rows, aggregates, archives, caches, derived results, and recovery copies. Assign opaque location IDs. Do not put filesystem paths, URLs, or data values in the inventory IDs or evidence.

A shared copy with an authorized remaining reference stays in place and records a binding exception. A failed removal records only a failure category. An empty inventory, a binding exception, or a failed removal does not demonstrate a complete purge. Keep real-data access blocked until the rights gate and purge evidence both pass for the exact dataset.

Physical deletion from WAL, backups, and restore paths requires separate operator and provider approval. Deleting SQL rows does not prove physical deletion. The synthetic drill is a repository test, not a public command or an approval to use licensed data.

The database denies new snapshot reads when a revocation takes effect. The database scheduler drains sessions for revocations with a future effective time. Data already returned to a client cannot be recalled.

If the database cannot disconnect existing reader sessions, new logins stay disabled and purge does not start. Drain those sessions before retrying termination or restoring unaffected access.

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

The drill exercises discovery, paced collection, staging, aggregation, roll preparation, and confirmed publication with a synthetic provider. The timing tests check the limit with a controlled clock. A run at exactly 600 seconds fails. Acceptance also requires compliant pacing, no prior cached data, strict coverage for all eight frames across NQ, ES, YM, and GC for a common span of at least two calendar months, and a confirmed database generation.

A synthetic pass does not count as a licensed benchmark. A licensed run requires separate written authorization, verified retention controls, and an independently measured result under 600 seconds. No licensed run is part of this POC.
