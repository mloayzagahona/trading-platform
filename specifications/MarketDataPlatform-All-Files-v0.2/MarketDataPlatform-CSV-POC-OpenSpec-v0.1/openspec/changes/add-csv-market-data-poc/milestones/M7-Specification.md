# M7 — Replay and migration boundary: EARS technical specification

Status: Proposed. Depends on earlier milestones (except independent synthetic fixture setup). No implementation.

## Scope
Group event times and TA4J parity; document future DB contract tests.

## Requirements and acceptance

### MD-020 Deterministic event order
When replay advances, the coordinator SHALL emit only eligible closed bars with availableAt not later than logical clock, group simultaneous product closes and use stable tie-breaking and versioned input/config hashes.

- MD-020-P: GIVEN NQ and ES close at the same instant; WHEN evaluating SMT context; THEN both are visible in one snapshot before strategy evaluation
- MD-020-N: GIVEN future H4 high or unavailable ES minute; WHEN evaluating at an earlier time; THEN no future or stale substituted value is exposed

### MD-021 TA4J numeric parity
When adapting bars to TA4J, the adapter SHALL preserve exact decimal price and volume values, actual period boundaries, contract isolation and chronological indexing, with no wall-clock dependency.

- MD-021-P: GIVEN known DecimalNum input values; WHEN adapting and running twice; THEN indicator results and event digests match under frozen numeric policy
- MD-021-N: GIVEN mismatched contract or an ineligible partial bar; WHEN adapting; THEN reject rather than append to the existing series

### MD-024 Future database parity
When a future TimescaleDB adapter replaces CSV, the same snapshot contract, keys, precision, session alignment, ordering and replay digest SHALL be preserved; migration is outside this POC.

- MD-024-P: GIVEN identical synthetic data exported and reimported; WHEN comparing repository contract fixtures; THEN logical content hashes and event ordering match
- MD-024-N: GIVEN a database adapter changes H4 boundaries or rounds prices; WHEN comparing; THEN reject the migration

## Exit gate
All listed acceptance scenarios pass; store logs and hashes without provider payloads or secrets. Do not mark complete until evidence is reviewed. See master §9 for unresolved dependencies.
