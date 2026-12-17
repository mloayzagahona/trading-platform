# M0 Project Foundation — EARS technical specification v0.1

Status: proposed; no implementation. Source: TTFM 2027 v0.7 §§3, 7, 10, 12 and prior M0 delta. All additional engineering gates are proposed for approval.

## ADDED Requirements

### Requirement: M00-R01 Technology baseline
The reactor SHALL compile with Java 25 release, Spring Boot 4.x, Maven multi-module architecture and production packages rooted at com.melg.trading.

#### Scenario: M00-R01 Positive
- **GIVEN** A clean checkout with approved JDK 25
- **WHEN** the wrapper runs clean verify
- **THEN** all reactor modules compile and verify

#### Scenario: M00-R01 Negative
- **GIVEN** JDK 21 or 26
- **WHEN** the wrapper runs validate
- **THEN** Enforcer fails before compilation

### Requirement: M00-R02 Dependency boundaries
The domain and trading-rule modules SHALL remain independent of Spring, persistence and broker APIs.

#### Scenario: M00-R02 Positive
- **GIVEN** The approved module graph
- **WHEN** architecture checks run
- **THEN** all permitted dependencies pass

#### Scenario: M00-R02 Negative
- **GIVEN** A Spring import in domain
- **WHEN** architecture checks run
- **THEN** verification fails

### Requirement: M00-R03 Backtest-only startup
WHILE M0 is the active foundation, the application SHALL permit only BACKTEST mode and SHALL NOT register live or paper order adapters.

#### Scenario: M00-R03 Positive
- **GIVEN** No mode override
- **WHEN** the application starts
- **THEN** BACKTEST is selected and no broker adapter exists

#### Scenario: M00-R03 Negative
- **GIVEN** TRADING_MODE=LIVE or PAPER
- **WHEN** startup is attempted
- **THEN** startup fails with a sanitized diagnostic

### Requirement: M00-R04 Coverage gate
WHERE critical trading-rule classes exist, the reactor SHALL enforce at least 90% branch coverage per designated class.

#### Scenario: M00-R04 Positive
- **GIVEN** A designated class with 9 of 10 branches covered
- **WHEN** verify runs
- **THEN** the class passes the branch gate

#### Scenario: M00-R04 Negative
- **GIVEN** A designated class with 8 of 10 branches covered
- **WHEN** verify runs
- **THEN** the build fails

### Requirement: M00-R05 Wrapper pin
The repository SHALL commit Maven Wrapper scripts, configuration and an exact distribution version with SHA-256 verification.

#### Scenario: M00-R05 Positive
- **GIVEN** Approved wrapper and distribution checksum
- **WHEN** a clean machine invokes the wrapper
- **THEN** the pinned Maven version runs

#### Scenario: M00-R05 Negative
- **GIVEN** A modified distribution archive
- **WHEN** the wrapper downloads it
- **THEN** checksum verification rejects it

### Requirement: M00-R06 Version lock
The parent POM SHALL centrally pin approved dependency and plugin versions, import the Spring Boot BOM and manage TA4J explicitly.

#### Scenario: M00-R06 Positive
- **GIVEN** An approved dependency manifest
- **WHEN** effective POM is generated
- **THEN** all direct dependencies and build plugins resolve to exact versions

#### Scenario: M00-R06 Negative
- **GIVEN** A SNAPSHOT or version range in a production dependency
- **WHEN** policy checks run
- **THEN** verification fails

### Requirement: M00-R07 Dependency compatibility
WHEN a dependency baseline is proposed, the maintainer SHALL record exact versions, Java 25 compatibility evidence and a successful clean reactor verification before approving it.

#### Scenario: M00-R07 Positive
- **GIVEN** Candidate versions for Boot, TA4J and test tools
- **WHEN** compatibility checks complete successfully
- **THEN** the version manifest is approved

#### Scenario: M00-R07 Negative
- **GIVEN** TA4J or a bytecode tool fails on Java 25
- **WHEN** approval is requested
- **THEN** approval is blocked

### Requirement: M00-R08 Dependency convergence
WHEN Maven validates the reactor, Enforcer SHALL reject unapproved dependency convergence conflicts and unsupported Maven or Java versions.

#### Scenario: M00-R08 Positive
- **GIVEN** A convergent dependency tree
- **WHEN** validate runs
- **THEN** the reactor passes

#### Scenario: M00-R08 Negative
- **GIVEN** Two incompatible transitive versions
- **WHEN** validate runs
- **THEN** the reactor fails with dependency paths

### Requirement: M00-R09 Module inventory
The parent reactor SHALL declare domain, market-data, components, strategies, risk, execution, backtesting, observability, persistence and app modules with trading- prefixes.

#### Scenario: M00-R09 Positive
- **GIVEN** All ten module POMs exist
- **WHEN** reactor projects are listed
- **THEN** all ten appear exactly once

#### Scenario: M00-R09 Negative
- **GIVEN** A required module is absent
- **WHEN** inventory verification runs
- **THEN** verification fails

### Requirement: M00-R10 Acyclic architecture
The reactor SHALL enforce the direct dependency allowlist in design.md and SHALL reject module cycles.

#### Scenario: M00-R10 Positive
- **GIVEN** Only allowlisted direct dependencies
- **WHEN** architecture verification runs
- **THEN** the graph passes

#### Scenario: M00-R10 Negative
- **GIVEN** Strategies depends on app or a cycle is introduced
- **WHEN** verification runs
- **THEN** the build fails

### Requirement: M00-R11 Composition root
The trading-app module SHALL be the sole Spring Boot executable and composition root.

#### Scenario: M00-R11 Positive
- **GIVEN** A valid reactor
- **WHEN** package runs
- **THEN** only trading-app produces a Boot executable

#### Scenario: M00-R11 Negative
- **GIVEN** A component module applies Boot repackage
- **WHEN** policy check runs
- **THEN** verification fails

### Requirement: M00-R12 Decimal precision
The foundation SHALL prohibit binary floating-point types and conversions in designated price, quantity, money and risk calculation APIs; exact ticks or BigDecimal SHALL be used.

#### Scenario: M00-R12 Positive
- **GIVEN** A BigDecimal price API using decimal strings
- **WHEN** precision checks run
- **THEN** the API passes

#### Scenario: M00-R12 Negative
- **GIVEN** A double price parameter or new BigDecimal(double)
- **WHEN** precision checks run
- **THEN** verification fails

### Requirement: M00-R13 Time and determinism
The foundation SHALL require injected Clock or explicit event time for strategy decisions and SHALL prohibit ambient wall-clock or random identifiers in deterministic rule packages.

#### Scenario: M00-R13 Positive
- **GIVEN** A rule receives explicit Instant
- **WHEN** static checks run
- **THEN** the rule passes

#### Scenario: M00-R13 Negative
- **GIVEN** A rule invokes Instant.now() or UUID.randomUUID()
- **WHEN** static checks run
- **THEN** verification fails

### Requirement: M00-R14 TA4J isolation
The reactor SHALL confine TA4J imports to approved adapter packages in market-data and components; domain and strategy contracts SHALL expose project-owned types.

#### Scenario: M00-R14 Positive
- **GIVEN** A TA4J adapter in an approved package
- **WHEN** architecture checks run
- **THEN** the adapter passes

#### Scenario: M00-R14 Negative
- **GIVEN** A domain public method returns a TA4J Bar
- **WHEN** architecture checks run
- **THEN** verification fails

### Requirement: M00-R15 Unit testing
The build SHALL execute JUnit Jupiter unit tests with Mockito available for boundary collaborators and SHALL fail on test failures.

#### Scenario: M00-R15 Positive
- **GIVEN** A passing Jupiter smoke test
- **WHEN** verify runs
- **THEN** Surefire reports execution

#### Scenario: M00-R15 Negative
- **GIVEN** A deliberately failing test
- **WHEN** verify runs
- **THEN** the reactor fails

### Requirement: M00-R16 Integration testing
WHERE integration tests are present, the build SHALL run them using Failsafe integration-test and verify phases.

#### Scenario: M00-R16 Positive
- **GIVEN** A passing *IT test
- **WHEN** clean verify runs
- **THEN** Failsafe reports execution

#### Scenario: M00-R16 Negative
- **GIVEN** A failing *IT test
- **WHEN** clean verify runs
- **THEN** verify fails

### Requirement: M00-R17 Nonvacuous tests
The foundation SHALL include executable bootstrap and architecture tests and SHALL demonstrate that architecture rules reject a forbidden fixture.

#### Scenario: M00-R17 Positive
- **GIVEN** Bootstrap and architecture fixtures exist
- **WHEN** verify runs
- **THEN** nonzero tests and negative control are recorded

#### Scenario: M00-R17 Negative
- **GIVEN** All architecture rules match zero classes without an explicit approved empty-module exception
- **WHEN** verify runs
- **THEN** verification fails

### Requirement: M00-R18 Coverage reporting
The reactor SHALL generate JaCoCo XML and HTML reports for tested production modules and an aggregate report, with explicit exclusions and no blanket rule-package exclusion.

#### Scenario: M00-R18 Positive
- **GIVEN** Tested modules and report aggregator configuration
- **WHEN** verify runs
- **THEN** reports contain executed classes

#### Scenario: M00-R18 Negative
- **GIVEN** A critical package is excluded or report is absent
- **WHEN** coverage policy runs
- **THEN** verification fails

### Requirement: M00-R19 Code quality
The reactor SHALL enforce a pinned formatter and static-analysis policy at verify, including prohibited precision and time APIs.

#### Scenario: M00-R19 Positive
- **GIVEN** Formatted code meeting policy
- **WHEN** verify runs
- **THEN** quality gates pass

#### Scenario: M00-R19 Negative
- **GIVEN** A formatting violation or prohibited API
- **WHEN** verify runs
- **THEN** the build fails

### Requirement: M00-R20 Configuration validation
WHEN application configuration is bound, the application SHALL reject unsupported modes and malformed required foundation properties before readiness.

#### Scenario: M00-R20 Positive
- **GIVEN** Valid BACKTEST configuration
- **WHEN** context starts
- **THEN** validated settings are available

#### Scenario: M00-R20 Negative
- **GIVEN** Unknown mode or malformed property
- **WHEN** context starts
- **THEN** startup fails

### Requirement: M00-R21 Offline default
WHILE running the default M0 configuration, the application SHALL start without broker credentials, database connections or external market-data calls.

#### Scenario: M00-R21 Positive
- **GIVEN** No credentials or network services
- **WHEN** application starts
- **THEN** local health is available

#### Scenario: M00-R21 Negative
- **GIVEN** A required database or broker connection is introduced
- **WHEN** offline smoke test runs
- **THEN** verification fails

### Requirement: M00-R22 Secret hygiene
The repository SHALL exclude secrets and local credentials; logs and CI artifacts SHALL NOT expose secret values.

#### Scenario: M00-R22 Positive
- **GIVEN** Example config contains placeholders
- **WHEN** secret scan runs
- **THEN** scan passes

#### Scenario: M00-R22 Negative
- **GIVEN** A synthetic secret fixture or credential file
- **WHEN** scan runs
- **THEN** policy rejects it

### Requirement: M00-R23 Observability foundation
The app SHALL expose local health and Micrometer registry wiring without trading metrics or external exporters enabled by default.

#### Scenario: M00-R23 Positive
- **GIVEN** Default app starts
- **WHEN** health and registry are inspected
- **THEN** health is UP and registry exists

#### Scenario: M00-R23 Negative
- **GIVEN** An external exporter or public sensitive actuator endpoint is enabled by default
- **WHEN** configuration test runs
- **THEN** verification fails

### Requirement: M00-R24 CI verification
WHEN a pull request or protected-branch push occurs, CI SHALL run the pinned wrapper on JDK 25 with clean verify and publish test and coverage reports even on failure where available.

#### Scenario: M00-R24 Positive
- **GIVEN** A valid change
- **WHEN** CI executes
- **THEN** verification succeeds and reports are retained

#### Scenario: M00-R24 Negative
- **GIVEN** A failing test or architecture rule
- **WHEN** CI executes
- **THEN** required check fails

### Requirement: M00-R25 CI least privilege
The CI workflow SHALL use read-only repository permissions by default, pinned action revisions and no broker credentials or deployment steps.

#### Scenario: M00-R25 Positive
- **GIVEN** Approved workflow
- **WHEN** workflow policy checks run
- **THEN** permissions and action pins pass

#### Scenario: M00-R25 Negative
- **GIVEN** A write-all permission or live deployment step
- **WHEN** policy checks run
- **THEN** verification fails

### Requirement: M00-R26 Reproducible build
WHEN two clean builds use the same source, approved toolchain and dependency inputs, the build SHALL produce equivalent dependency manifests and reproducible packaged artifacts for modules configured for reproducibility.

#### Scenario: M00-R26 Positive
- **GIVEN** Two identical clean inputs
- **WHEN** builds complete
- **THEN** artifact hashes and manifests match

#### Scenario: M00-R26 Negative
- **GIVEN** An unpinned generated timestamp changes a package
- **WHEN** comparison runs
- **THEN** reproducibility gate fails

### Requirement: M00-R27 Source preservation
The M0 change SHALL preserve original trading specifications byte-for-byte and SHALL NOT alter trading semantics.

#### Scenario: M00-R27 Positive
- **GIVEN** Source documents have baseline hashes
- **WHEN** M0 diff is reviewed
- **THEN** hashes remain unchanged

#### Scenario: M00-R27 Negative
- **GIVEN** A source specification is edited
- **WHEN** review runs
- **THEN** approval is blocked

### Requirement: M00-R28 Traceability
WHEN an M0 requirement is implemented, the change SHALL record its requirement ID, implementation path, verification evidence and task status.

#### Scenario: M00-R28 Positive
- **GIVEN** A completed task with test evidence
- **WHEN** traceability review runs
- **THEN** the requirement is linked

#### Scenario: M00-R28 Negative
- **GIVEN** A completed task lacks evidence
- **WHEN** review runs
- **THEN** archive approval is blocked

### Requirement: M00-R29 OpenSpec validation
WHEN M0 is proposed for archive, the change SHALL pass strict OpenSpec validation and all approved tasks SHALL be complete.

#### Scenario: M00-R29 Positive
- **GIVEN** Valid delta and verified tasks
- **WHEN** strict validation and review run
- **THEN** archive is eligible

#### Scenario: M00-R29 Negative
- **GIVEN** A missing scenario or unchecked required task
- **WHEN** archive review runs
- **THEN** archive is blocked

### Requirement: M00-R30 Scope guard
WHILE M0 is in progress, the implementation SHALL NOT introduce trading signals, market-data ingestion, execution simulation, persistence schemas or broker integration.

#### Scenario: M00-R30 Positive
- **GIVEN** Only foundation scaffolding and tests
- **WHEN** scope review runs
- **THEN** change is accepted

#### Scenario: M00-R30 Negative
- **GIVEN** A C2 detector or IBKR client is added
- **WHEN** scope review runs
- **THEN** approval is blocked

### Requirement: M00-R31 Failure diagnostics
WHEN a build or startup gate fails, the foundation SHALL report the failed gate and actionable reason without exposing credentials.

#### Scenario: M00-R31 Positive
- **GIVEN** Unsupported JDK
- **WHEN** validate runs
- **THEN** diagnostic identifies required Java 25

#### Scenario: M00-R31 Negative
- **GIVEN** Invalid configuration containing a synthetic secret
- **WHEN** startup fails
- **THEN** diagnostic does not echo the secret

### Requirement: M00-R32 Documentation and onboarding
The repository SHALL document prerequisites, exact approved versions, wrapper commands, module boundaries, OpenSpec workflow and backtest-only constraints.

#### Scenario: M00-R32 Positive
- **GIVEN** A fresh checkout with documented prerequisites
- **WHEN** onboarding steps are followed
- **THEN** clean verify succeeds

#### Scenario: M00-R32 Negative
- **GIVEN** A required prerequisite or version is missing
- **WHEN** onboarding review runs
- **THEN** approval is blocked
