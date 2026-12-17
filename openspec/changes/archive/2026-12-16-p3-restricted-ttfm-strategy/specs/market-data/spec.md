# Spec Delta

## MODIFIED Requirements

### Requirement: P1-R08 Run provenance manifest

When a replay succeeds, the platform SHALL publish a minimal manifest with SHA-256 identities for the CSV, instrument metadata, calendar, and effective validated configuration, plus the calendar version; when strategies or providers are composed, the manifest SHALL also record enabled profile IDs, strategy and provider API versions, and resolved capability bindings.

#### Scenario: Publish the manifest on success

- **GIVEN** a replay configured from a CSV, instrument metadata, and calendar that all pass validation
- **WHEN** the replay completes successfully
- **THEN** the manifest records the SHA-256 identity of each input, the SHA-256 identity of the effective validated configuration, and the calendar version

#### Scenario: Manifest records strategy and provider identities

- **GIVEN** a successful replay with enabled strategy profiles and registered analysis providers
- **WHEN** the run manifest is published
- **THEN** it records the enabled profile IDs, strategy and provider API versions, and the resolved capability bindings in addition to the input and configuration SHA-256 identities
