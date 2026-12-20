# D5 seven-finding repair design

## Intent

Close the seven findings shared by at least two reviews of D5 (C1, C2, C3, C4, C5, C6, C9) without changing the BACKTEST-only research contract. Preserve DB authority, offline replay, and the existing user-edited D5 plan.

## Scope

- Reject an authorized current CSV pointer when its verified generation belongs to a different profile. Do not change explicit dataset opens.
- Sanitize unexpected exceptions from both CSV authorization callbacks at the repository boundary.
- Coordinate reconciliation across reconciler instances sharing a CSV root and profile inside the local JVM. Hold coordination across DB evidence verification and pointer replacement; no new DB transaction or cross-process guarantee.
- Split the seven oversized production classes along real ownership seams while preserving their public behavior.
- Add provider-call, exclusive-expiry, and real JDBC traversal/closure acceptance probes, plus independent parity identity and pointer-digest mutations.
- Mark the December 19 D5 spec and plan superseded by their December 20 counterparts; update ADR 0001 to describe production TA4J use.

## Approaches

For overlapping pointer writers, documenting a single reconciler instance is cheapest but does not protect two independently constructed instances. A filesystem lock would coordinate processes, but adds a deployment guarantee outside the local single-JVM POC. The approved approach is a process-wide lock by normalized CSV root and profile, held across the stale-evidence check and replacement. A latch-controlled two-instance test proves the order.

For class size, extracting one-use wrappers merely to reach 150 lines would increase indirection. Move cohesive validation, decoding, or comparison responsibilities only where the split leaves clearer owners. Run existing tests before and after each split.

## Verification

Write regression tests for the observable failures first. Run focused tests for each affected module, then `./mvnw spotless:apply` and `./mvnw -B verify` with Java 25. For replay or startup changes, run the network-disabled synthetic replay smoke. No code change outside these seven findings and no overwrite of the pre-existing plan edit.
