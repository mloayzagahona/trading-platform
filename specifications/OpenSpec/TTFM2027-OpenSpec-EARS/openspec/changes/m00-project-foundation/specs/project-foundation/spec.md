# M0 — Project Foundation

Status: proposed, not implemented. Dependencies: none. Source: TTFM 2027 v0.7 §7, §12. Requirements are engineering acceptance contracts; research defaults are not verified trading edge.

## ADDED Requirements

### Requirement: M00-R01
The build SHALL use Java 25, Spring Boot 4.x, Maven reactor and com.melg.trading packages.

#### Scenario: M00-R01 acceptance
- **WHEN** the reactor is built with Java 25
- **THEN** all modules compile with pinned dependencies

### Requirement: M00-R02
The domain and rule modules SHALL remain independent of Spring, persistence and broker APIs.

#### Scenario: M00-R02 acceptance
- **WHEN** architecture tests inspect dependencies
- **THEN** forbidden dependencies fail the build

### Requirement: M00-R03
While the application is in its initial configuration, it SHALL disable live execution.

#### Scenario: M00-R03 acceptance
- **WHEN** the default application starts
- **THEN** no live order adapter is enabled

### Requirement: M00-R04
The build SHALL execute unit tests and enforce 90% branch coverage for designated critical rule classes once present.

#### Scenario: M00-R04 acceptance
- **WHEN** a critical class falls below the threshold
- **THEN** verification fails
