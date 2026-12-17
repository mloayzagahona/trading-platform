# M15 — Historical Validation

Status: proposed, not implemented. Dependencies: M12,M13,M14. Source: TTFM 2027 v0.7 §10–11. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M15-R01
The validation runner SHALL compare MNQ and MGC separately using chronological out-of-sample and walk-forward partitions.

#### Scenario: M15-R01 acceptance
- **WHEN** a parameter is tuned
- **THEN** holdout data is not used for tuning

### Requirement: M15-R02
The runner SHALL compare baseline and approved research variants with matched data, cost cases and explicit configuration hashes.

#### Scenario: M15-R02 acceptance
- **WHEN** SMT is enabled in an experiment
- **THEN** the baseline is retained for comparison

### Requirement: M15-R03
The report SHALL quantify sample size, dependence-aware uncertainty, net expectancy, drawdown and sensitivity to costs.

#### Scenario: M15-R03 acceptance
- **WHEN** the sample is insufficient
- **THEN** the result is marked inconclusive

### Requirement: M15-R04
If acceptance gates are not approved or met, the release gate SHALL prohibit progression to paper trading.

#### Scenario: M15-R04 acceptance
- **WHEN** net performance is unvalidated
- **THEN** M16 remains blocked
