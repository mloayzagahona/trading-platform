# M0 Tasks — all pending

## 0. Approval gates
- [ ] 0.1 Review source documents and record hashes (M00-R27).
- [ ] 0.2 Approve design, ADRs, exact dependency versions and CI provider (M00-R07, M00-R24, M00-R25).
- [ ] 0.3 Human approval before writing implementation.

## 1. Requirement implementation and TDD
- [ ] 1.1 M00-R01 — Technology baseline: write positive and negative verification first; implement minimum behavior; refactor; capture Build matrix / Enforcer evidence.
- [ ] 1.2 M00-R02 — Dependency boundaries: write positive and negative verification first; implement minimum behavior; refactor; capture ArchUnit and dependency graph evidence.
- [ ] 1.3 M00-R03 — Backtest-only startup: write positive and negative verification first; implement minimum behavior; refactor; capture Spring context tests evidence.
- [ ] 1.4 M00-R04 — Coverage gate: write positive and negative verification first; implement minimum behavior; refactor; capture JaCoCo fixture and report evidence.
- [ ] 1.5 M00-R05 — Wrapper pin: write positive and negative verification first; implement minimum behavior; refactor; capture Wrapper integrity smoke test evidence.
- [ ] 1.6 M00-R06 — Version lock: write positive and negative verification first; implement minimum behavior; refactor; capture Effective POM and dependency policy evidence.
- [ ] 1.7 M00-R07 — Dependency compatibility: write positive and negative verification first; implement minimum behavior; refactor; capture ADR and clean build evidence evidence.
- [ ] 1.8 M00-R08 — Dependency convergence: write positive and negative verification first; implement minimum behavior; refactor; capture Enforcer fixture evidence.
- [ ] 1.9 M00-R09 — Module inventory: write positive and negative verification first; implement minimum behavior; refactor; capture Reactor inventory check evidence.
- [ ] 1.10 M00-R10 — Acyclic architecture: write positive and negative verification first; implement minimum behavior; refactor; capture POM graph test and ArchUnit evidence.
- [ ] 1.11 M00-R11 — Composition root: write positive and negative verification first; implement minimum behavior; refactor; capture Effective POM and artifact inspection evidence.
- [ ] 1.12 M00-R12 — Decimal precision: write positive and negative verification first; implement minimum behavior; refactor; capture Static analysis fixture; future domain tests evidence.
- [ ] 1.13 M00-R13 — Time and determinism: write positive and negative verification first; implement minimum behavior; refactor; capture Static analysis fixture evidence.
- [ ] 1.14 M00-R14 — TA4J isolation: write positive and negative verification first; implement minimum behavior; refactor; capture ArchUnit fixture evidence.
- [ ] 1.15 M00-R15 — Unit testing: write positive and negative verification first; implement minimum behavior; refactor; capture Surefire reports evidence.
- [ ] 1.16 M00-R16 — Integration testing: write positive and negative verification first; implement minimum behavior; refactor; capture Failsafe reports evidence.
- [ ] 1.17 M00-R17 — Nonvacuous tests: write positive and negative verification first; implement minimum behavior; refactor; capture Test inventory and negative control evidence.
- [ ] 1.18 M00-R18 — Coverage reporting: write positive and negative verification first; implement minimum behavior; refactor; capture Report inspection evidence.
- [ ] 1.19 M00-R19 — Code quality: write positive and negative verification first; implement minimum behavior; refactor; capture Formatter and static analysis negative fixtures evidence.
- [ ] 1.20 M00-R20 — Configuration validation: write positive and negative verification first; implement minimum behavior; refactor; capture Configuration binding tests evidence.
- [ ] 1.21 M00-R21 — Offline default: write positive and negative verification first; implement minimum behavior; refactor; capture Network-isolated smoke test evidence.
- [ ] 1.22 M00-R22 — Secret hygiene: write positive and negative verification first; implement minimum behavior; refactor; capture Secret scanner negative control evidence.
- [ ] 1.23 M00-R23 — Observability foundation: write positive and negative verification first; implement minimum behavior; refactor; capture Actuator context tests evidence.
- [ ] 1.24 M00-R24 — CI verification: write positive and negative verification first; implement minimum behavior; refactor; capture CI run evidence evidence.
- [ ] 1.25 M00-R25 — CI least privilege: write positive and negative verification first; implement minimum behavior; refactor; capture Workflow lint and policy evidence.
- [ ] 1.26 M00-R26 — Reproducible build: write positive and negative verification first; implement minimum behavior; refactor; capture Two-build comparison evidence.
- [ ] 1.27 M00-R27 — Source preservation: write positive and negative verification first; implement minimum behavior; refactor; capture SHA-256 and git diff evidence.
- [ ] 1.28 M00-R28 — Traceability: write positive and negative verification first; implement minimum behavior; refactor; capture Traceability matrix review evidence.
- [ ] 1.29 M00-R29 — OpenSpec validation: write positive and negative verification first; implement minimum behavior; refactor; capture OpenSpec CLI and checklist evidence.
- [ ] 1.30 M00-R30 — Scope guard: write positive and negative verification first; implement minimum behavior; refactor; capture Diff review evidence.
- [ ] 1.31 M00-R31 — Failure diagnostics: write positive and negative verification first; implement minimum behavior; refactor; capture Negative build and startup tests evidence.
- [ ] 1.32 M00-R32 — Documentation and onboarding: write positive and negative verification first; implement minimum behavior; refactor; capture Fresh checkout walkthrough evidence.

## 2. Final gates
- [ ] 2.1 Run clean verify twice and compare reproducibility evidence.
- [ ] 2.2 Review matrix and source hashes; confirm no M1+ code.
- [ ] 2.3 Run `openspec validate m00-project-foundation --strict`.
- [ ] 2.4 Obtain human approval; archive through OpenSpec only after all gates pass.
