# M12 — Cost Performance

Status: proposed, not implemented. Dependencies: M11. Source: TTFM 2027 v0.7 §11. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M12-R01
The cost service SHALL compute initial dollar risk from actual fill, structural stop, tick size, tick value and quantity.

#### Scenario: M12-R01 acceptance
- **WHEN** MNQ risk is 40 ticks for one contract
- **THEN** initial risk is $20

### Requirement: M12-R02
When BASE cost is selected, the service SHALL apply assumed round-trip $1.30 MNQ and $1.80 MGC without double counting embedded slippage.

#### Scenario: M12-R02 acceptance
- **WHEN** MNQ initial risk is $20
- **THEN** base cost equals 0.065R

### Requirement: M12-R03
The analytics service SHALL calculate realized net R, expectancy, drawdown and stop-distance bands from recorded executions.

#### Scenario: M12-R03 acceptance
- **WHEN** a time exit realizes fractional R
- **THEN** actual realized R is used rather than binary outcome

### Requirement: M12-R04
The report SHALL identify cost case and assumptions and separate gross from net results.

#### Scenario: M12-R04 acceptance
- **WHEN** a stress cost run completes
- **THEN** its results are labelled independently
