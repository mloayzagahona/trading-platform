# M0 Project Foundation v0.1
## Why
Establish a deterministic, reusable engineering baseline before implementing trading rules. Preserve TTFM 2027 v0.7 and all component specifications.
## What Changes
- Java 25, Spring Boot 4.x, Maven reactor and package namespace.
- Build, dependency, architecture, testing, coverage, CI and safety gates.
- Backtest-only application shell; no trading algorithms or external connections.
- Explicit approval and traceability for every requirement.
## Capabilities
### New Capabilities
- `project-foundation`: build, module boundaries, quality gates and safe bootstrap.
### Modified Capabilities
None.
## Impact
Future modules M1–M16 depend on this foundation. No existing trading document or implementation is modified by this package. Exact dependency versions and CI provider approval are blocking design decisions. No production deployment.
