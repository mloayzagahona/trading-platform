# M3 — Structure Primitives

Status: proposed, not implemented. Dependencies: M2. Source: TTFM 2027 v0.7 §4. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M03-R01
When the third eligible candle closes, the FVG detector SHALL identify bullish H1<L3 or bearish L1>H3 and freeze the corresponding zone.

#### Scenario: M03-R01 acceptance
- **WHEN** H1=100 and L3=102
- **THEN** bullish zone [100,102] is available at third close or later arrival

### Requirement: M03-R02
When two right-hand bars have closed, the pivot detector SHALL confirm a strict 2/2 swing against both neighbors on each side.

#### Scenario: M03-R02 acceptance
- **WHEN** a candidate high has only one right bar
- **THEN** no confirmed pivot exists

### Requirement: M03-R03
The equilibrium calculator SHALL compute exact full-range midpoint and FRACTAL_V06 special C2 close-to-extreme midpoint.

#### Scenario: M03-R03 acceptance
- **WHEN** a long C2 closing against swing has low 90 and close 100
- **THEN** special EQ equals 95

### Requirement: M03-R04
If price only wicks beyond EQ, the evaluator SHALL log the breach without invalidating bias.

#### Scenario: M03-R04 acceptance
- **WHEN** a long hourly low is below EQ but close is above
- **THEN** bias remains eligible
