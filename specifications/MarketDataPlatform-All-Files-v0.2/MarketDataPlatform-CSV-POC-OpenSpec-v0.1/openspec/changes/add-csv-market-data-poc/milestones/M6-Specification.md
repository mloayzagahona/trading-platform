# M6 — Rollover: EARS technical specification

Status: Proposed. Depends on earlier milestones (except independent synthetic fixture setup). No implementation.

## Scope
Freeze causal roll selection and reset/warmup; delivery cutoff signoff.

## Requirements and acceptance

### MD-017 Causal roll selection
When a rollover is evaluated, the system SHALL select among approved eligible outright contracts using only previously completed session volumes and dated expiry cutoffs, persist effective session boundary and reason, and never splice a candle across contracts.

- MD-017-P: GIVEN a successor leads previous-session volume and is eligible; WHEN next session starts; THEN mapping may switch according to the frozen rule
- MD-017-N: GIVEN successor volume known only after today closes; WHEN replaying today; THEN mapping cannot depend on that volume

### MD-018 Reset at roll boundary
When a root mapping changes, the replay adapter SHALL emit a rollover event before new-contract bars, reset contract-specific state, and warm up from eligible new-contract history without transferring price levels.

- MD-018-P: GIVEN a roll gap; WHEN replay switches; THEN no FVG or swing is formed from the old and new contracts together
- MD-018-N: GIVEN insufficient warmup or delivery cutoff unknown; WHEN switching; THEN suppress signals and mark root unavailable

## Exit gate
All listed acceptance scenarios pass; store logs and hashes without provider payloads or secrets. Do not mark complete until evidence is reviewed. See master §9 for unresolved dependencies.
