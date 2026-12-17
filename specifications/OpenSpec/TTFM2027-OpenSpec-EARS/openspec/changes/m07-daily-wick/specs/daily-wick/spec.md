# M7 — Daily Wick

Status: proposed, not implemented. Dependencies: M6. Source: TTFM 2027 v0.7 §4, §5.2. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M07-R01
While a target session is active, the service SHALL track the causal running adverse extreme and wick fraction relative to the bias range.

#### Scenario: M07-R01 acceptance
- **WHEN** a new session low arrives for a long bias
- **THEN** the running low updates without using future lows

### Requirement: M07-R02
When hourly CISD or qualifying 4H C2 evidence becomes available by 11:00 ET, the EITHER policy SHALL permit confirmation if EQ and 0.25 wick-fraction filters pass.

#### Scenario: M07-R02 acceptance
- **WHEN** only qualifying hourly CISD is available at cutoff
- **THEN** confirmation is eligible

### Requirement: M07-R03
When BOTH is configured, the service SHALL require both evidence types for the same wick generation.

#### Scenario: M07-R03 acceptance
- **WHEN** the two events reference different generations
- **THEN** confirmation is withheld

### Requirement: M07-R04
If a confirmed extreme is strictly breached, the service SHALL invalidate its generation once and retry only below the two-invalidation limit and before cutoff.

#### Scenario: M07-R04 acceptance
- **WHEN** a second invalidation occurs
- **THEN** the baseline stands down
