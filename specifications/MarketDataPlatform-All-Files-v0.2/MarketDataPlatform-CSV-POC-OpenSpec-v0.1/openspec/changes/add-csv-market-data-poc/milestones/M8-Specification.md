# M8 — Performance and acceptance: EARS technical specification

Status: Proposed. Depends on earlier milestones (except independent synthetic fixture setup). No implementation.

## Scope
Run synthetic and authorized cold benchmark including aggregation; verify all requirements and license gate.

## Requirements and acceptance

### MD-023 Measured acquisition target
When running the authorized cold two-month benchmark for four roots, the system SHALL measure elapsed wall time from discovery through verified canonical and aggregate publication; success requires under 600 seconds and no unresolved gaps.

- MD-023-P: GIVEN complete permitted data and run duration 540 seconds; WHEN benchmark completes; THEN report PASS with request count and row coverage
- MD-023-N: GIVEN 600 seconds or incomplete coverage; WHEN deadline is reached; THEN report target missed and checkpoint; never truncate or bypass limits

## Exit gate
All listed acceptance scenarios pass; store logs and hashes without provider payloads or secrets. Do not mark complete until evidence is reviewed. See master §9 for unresolved dependencies.
