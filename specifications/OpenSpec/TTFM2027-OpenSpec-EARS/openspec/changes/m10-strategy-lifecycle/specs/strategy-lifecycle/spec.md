# M10 — Strategy Lifecycle

Status: proposed, not implemented. Dependencies: M9. Source: TTFM 2027 v0.7 §6. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M10-R01
When a valid daily bias becomes available, the engine SHALL transition through BIAS_CONFIRMED, WICK_MONITORING, WICK_CONFIRMED, PROFILE_MONITORING, CONTINUATION_CONFIRMED and ENTRY_ARMED only on corresponding guards.

#### Scenario: M10-R01 acceptance
- **WHEN** wick evidence is absent
- **THEN** the engine remains in WICK_MONITORING

### Requirement: M10-R02
When the first fill arrives, the engine SHALL enter IN_TRADE and count one attempt per logical order.

#### Scenario: M10-R02 acceptance
- **WHEN** a second partial fill arrives
- **THEN** attempt count remains one

### Requirement: M10-R03
If cancellation is pending and a fill arrives, the engine SHALL protect filled quantity and cancel the remainder.

#### Scenario: M10-R03 acceptance
- **WHEN** a partial fill races cancellation
- **THEN** state becomes IN_TRADE

### Requirement: M10-R04
If EQ invalidates or the entry deadline arrives before fill, the engine SHALL stand down or cancel outstanding entry.

#### Scenario: M10-R04 acceptance
- **WHEN** entry cutoff arrives while in trade
- **THEN** the position remains managed

### Requirement: M10-R05
The engine SHALL prevent reset and new entries while broker or replay execution is unresolved.

#### Scenario: M10-R05 acceptance
- **WHEN** an exit acknowledgement is missing
- **THEN** new bias cannot arm an order
