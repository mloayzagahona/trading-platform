# M14 — Audit Observability

Status: proposed, not implemented. Dependencies: M10,M12. Source: TTFM 2027 v0.7 §3, §7. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M14-R01
When a decision occurs, the audit store SHALL persist configuration hash, evidence lineage, timestamps, state transition and rejection reason.

#### Scenario: M14-R01 acceptance
- **WHEN** an objective gate rejects a candidate
- **THEN** the reason and evidence are queryable

### Requirement: M14-R02
The PostgreSQL adapter SHALL preserve idempotent event identity and immutable run configuration.

#### Scenario: M14-R02 acceptance
- **WHEN** the same event is retried
- **THEN** no duplicate logical event is stored

### Requirement: M14-R03
The Micrometer adapter SHALL expose bounded-cardinality counters and timers without setup IDs as tags.

#### Scenario: M14-R03 acceptance
- **WHEN** many distinct setups are processed
- **THEN** metric tag cardinality remains bounded

### Requirement: M14-R04
If audit persistence fails, the application SHALL surface failure and prevent an unaudited live order.

#### Scenario: M14-R04 acceptance
- **WHEN** the database is unavailable
- **THEN** the live execution gate remains closed
