# M5 — Protected Swing

Status: proposed, not implemented. Dependencies: M4. Source: TTFM 2027 v0.7 §4, §5.3; Protected Swing v0.1 dependency. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M05-R01
When a qualifying opposing-series break confirms a structural leg, the component SHALL freeze its directional extreme as the protected swing.

#### Scenario: M05-R01 acceptance
- **WHEN** a bullish leg confirms after a qualifying context
- **THEN** the leg low is recorded with CISD lineage

### Requirement: M05-R02
The component SHALL distinguish protected swings from future-confirmed pivots.

#### Scenario: M05-R02 acceptance
- **WHEN** right-hand pivot bars are absent
- **THEN** a valid CISD-confirmed swing does not require them

### Requirement: M05-R03
If the swing is invalidated under the approved dependency contract, the component SHALL mark it unusable for new entries.

#### Scenario: M05-R03 acceptance
- **WHEN** an invalidation event is received
- **THEN** the swing is excluded from candidate selection
