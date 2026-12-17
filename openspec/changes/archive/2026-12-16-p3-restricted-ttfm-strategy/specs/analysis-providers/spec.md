# Spec Delta

## MODIFIED Requirements

### Requirement: P2-R11 Observable ordered results

When analysis completes for a snapshot, the platform SHALL notify each registered result listener with that snapshot and an immutable list of its results in deterministic provider/capability order, delivering an empty list when the resolved analysis plan is empty. With no result listener registered, replay behavior SHALL remain unchanged.

#### Scenario: Observe completed results

- **GIVEN** a registered result listener and a snapshot processed by the analysis consumer
- **WHEN** all providers complete successfully for that snapshot
- **THEN** the listener receives the snapshot and the complete ordered results exactly once
- **AND** it receives no partial results if a provider fails

#### Scenario: Empty analysis plan delivers an empty result batch

- **GIVEN** a registered result listener and a replay with no analysis providers registered
- **WHEN** a snapshot is processed
- **THEN** the listener receives the snapshot and an immutable empty result batch exactly once after analysis

#### Scenario: Zero-dependency strategy observes every watermark

- **GIVEN** an enabled strategy with no analysis dependencies and an empty analysis plan
- **WHEN** each snapshot watermark is processed
- **THEN** the strategy receives the snapshot plus an empty immutable result batch once per watermark after analysis
- **AND** ordinary snapshot listeners retain their unchanged pre-analysis delivery

#### Scenario: Strategy delivery relative to analysis

- **GIVEN** an enabled strategy with declared analysis capabilities
- **WHEN** a watermark is processed
- **THEN** the strategy receives the snapshot and its result batch only after all analysis providers complete for that watermark
