# M16 — Ibkr Paper

Status: proposed, not implemented. Dependencies: M15. Source: TTFM 2027 v0.7 §5.4–6, §12; proposed paper adapter. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M16-R01
While paper mode is enabled, the adapter SHALL connect only to explicitly approved paper account configuration.

#### Scenario: M16-R01 acceptance
- **WHEN** a live account is configured
- **THEN** startup rejects execution

### Requirement: M16-R02
When an entry fills, the adapter SHALL reconcile actual quantity and protective orders with broker events.

#### Scenario: M16-R02 acceptance
- **WHEN** a partial fill arrives
- **THEN** protection matches filled quantity

### Requirement: M16-R03
If connectivity is lost or an order outcome is uncertain, the adapter SHALL block new orders until reconciliation.

#### Scenario: M16-R03 acceptance
- **WHEN** the process restarts with an unresolved order
- **THEN** broker positions and orders are reconciled before resuming

### Requirement: M16-R04
The paper release gate SHALL require approved operational and validation evidence; live trading SHALL remain disabled.

#### Scenario: M16-R04 acceptance
- **WHEN** paper tests pass
- **THEN** no live permission is granted
