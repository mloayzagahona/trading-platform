# M13 — Smt Context

Status: proposed, not implemented. Dependencies: M8,M11. Source: TTFM 2027 v0.7 §3–4; SMT v0.1 dependency. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M13-R01
When correlated market bars are available, the synchronizer SHALL align by canonical interval and contract/session metadata rather than series index.

#### Scenario: M13-R01 acceptance
- **WHEN** a reference interval is missing
- **THEN** the result is unknown, not forward-filled

### Requirement: M13-R02
When qualifying structural divergence is detected under the SMT dependency contract, the component SHALL attach causal evidence to the parent setup.

#### Scenario: M13-R02 acceptance
- **WHEN** reference evidence arrives after decision
- **THEN** it cannot alter the historical decision

### Requirement: M13-R03
While SMT mode is CONTEXT_ONLY, the engine SHALL not require SMT for entry or override bias.

#### Scenario: M13-R03 acceptance
- **WHEN** a valid baseline setup lacks SMT
- **THEN** baseline eligibility is unchanged
