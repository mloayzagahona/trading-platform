# TP-M1 Licensed Certified Generation — Authoritative Rights Resolver Evidence

> Spec: [SPEC-M1-LCG-001 v0.1](../../specifications/Platform/TradingPlatform-M1-Licensed-Certified-Generation-UML-EARS-Specification-v0.1.md)
> Plan: [2026-12-23 rights resolver implementation plan](2026-12-23-tp-m1-licensed-certified-generation-rights-resolver-implementation.md)
> Branch: `tp-m1-licensed-certified-generation-rights-resolver`, cut from `main@9710014`
> Scope: Part 1 authoritative rights resolver with real validity windows. Part 2 (licensed run +
> G2 flip) is gated and not executed. **G2 stays PENDING.** No licensed data touched.

## Implementation summary

- `RightsManifestLoader` loads the operator-maintained YAML rights manifest with strict Jackson
  deserialization, fixed sanitized failure reasons, required-field checks, instant validation,
  inverted/zero-width window rejection, and `loadPinned` SHA-256 validation/normalization.
  `loadPinned` remains available for provenance but is not wired in composition (REQ-M1LCG-007
  Proposed, not binding).
- `ManifestRightsResolver` is the thin immutable reference-to-`Rights` lookup; unknown or null
  references resolve empty so the existing validator fails closed.
- `TpM1PublicationEvidence` takes the rights resolver as a required sixth constructor parameter
  and injects it into the per-publish-call `TimescaleSnapshotPublisher`; the previous
  self-consistent lambda and its `SOURCE`/`RIGHTS_VALID_UNTIL` sentinel are removed.
- `TpM1AcquisitionConfiguration` reads `trading.tp-m1.rights-manifest` for the writer branch. A
  configured manifest is loaded once at writer-host construction (restart required after edits);
  an unreadable or malformed manifest fails startup loudly with a sanitized reason; an unset or
  blank property supplies a fail-closed resolver.
- `TradingApplication` accepts the `tp-m1` namespace and strictly rejects unknown nested
  `trading.tp-m1.*` keys before context refresh.
- `trading-app/pom.xml` declares direct Jackson databind/YAML dependencies; the operator runbook
  documents the property, manifest schema, permissions, fail-closed behavior, and restart rule.

## Requirements and verification

| Requirement | Status | Evidence |
| --- | --- | --- |
| REQ-M1LCG-001 authoritative resolver, real windows | Implemented | `RightsManifestLoaderTest`, `ManifestRightsResolverTest`, `TpM1AcquisitionConfigurationTest`, writer-context tests in `TpM1AcquisitionCompositionTest`, `manifestBackedValidRightsPublishesToPinnedPublishedState` |
| REQ-M1LCG-002 missing rights fail closed | Implemented | `unknownReferenceResolvesEmpty`, `unknownRightsReferenceFailsClosedWithoutPublication`, publisher-level `unresolved-rights` case |
| REQ-M1LCG-003 window/scope mismatch fail closed | Implemented | `expiredRightsLookup`, `notYetValidRightsLookup`, `manifestBackedExpiredRightsFailsClosedWithoutPublication`, publisher-level reason assertions |
| REQ-M1LCG-004 resolver failure fail closed | Implemented | `resolverFailureFailsClosedWithoutPublication`, publisher-level `throwingRightsLookup` (`rights evidence unavailable`) |
| REQ-M1LCG-005 synthetic path preserved | Implemented | `syntheticGenerationPublishesToPinnedPublishedState` and the 2.7 pins remain green; `TpM1SyntheticFixtures.syntheticRightsResolver` uses a 100-year window |
| REQ-M1LCG-006 single enforcement point | Implemented | `PublicationRequestValidator` unchanged; resolver performs no window arithmetic; loader rejects only structurally invalid windows |
| REQ-M1LCG-007 manifest provenance pinning | Proposed, not binding | `loadPinned` implemented/tested; composition intentionally uses unpinned `load` (documented in plan/spec/runbook) |
| REQ-M1LCG-010 / 011 licensed run and G2 evidence | Gated, not executed | Part 2 prerequisites recorded in the spec/plan; G2 remains PENDING; OD-M1LCG-01 ratified 2026-12-23 route (a); gap-fill OD-1/OD-4 ratified 2026-12-24 — G2 awaits the executed operator-gated licensed run |

## Review and remediation

- `bmad-review` ran all five lenses (adversarial, edge-case-hunter, verification-gap, structure,
  prose) under the System Architect role. Findings were validated against disk and grouped by
  urgency: 1 Critical, 10 High, 10 Medium, 8 Low, 31 editorial. Confirmed issues were fixed in
  `37add2a`; non-adopted findings and rationale are recorded in the local review report under
  `.audit/`.
- Key fixes: accepted `trading.tp-m1` with nested strict-key validation; removed raw manifest
  value/Jackson leakage; rejected inverted/zero-width windows; widened synthetic/test rights
  windows away from the 2027 expiry; corrected stale spec anchors and dual-clock wording; added
  resolver invocation counters, manifest-backed expired/valid paths, not-yet-valid and
  throwing-resolver publisher cases, production composition/writer-context tests, and expanded
  loader tests; hardened `loadPinned`; added direct Jackson dependencies and runbook guidance.
- An independent correctness reviewer raised 5 follow-up findings; all were fixed and a focused
  re-review returned `No findings`.

## Verification and landing

- Targeted suite: 87 tests, 0 failures, 0 errors, 0 skipped.
- Full gate: `env -u TRADING_MODE ./mvnw -B -T 1C clean verify` -> **BUILD SUCCESS**, exit 0,
  1102 tests across the six modules (core 62, strategies 34, analysis 44, backtesting 88,
  market-data 359, trading-app 515), 0 failures, 0 errors, 0 skipped; Spotless clean across 188
  Java files; wall time 10:48.
- Branch commits: `175fa9b` `feat(tp-m1): resolve TP-M1 publication rights through an
  authoritative resolver`; `37add2a` `fix(tp-m1): harden rights manifest configuration and
  fail-closed coverage`; this closeout record rides the branch before the fast-forward merge to
  `main`. The branch is deleted after merge. No push performed.

## Residual gated work

**Recorded 2026-12-23 (maintainer decisions):**

- **OD-M1LCG-01 (coverage route) RATIFIED** — route (a): the certified generation is a
  gap-fill-merged mixed-source dataset. Per `BR-M1LCG-04`/`REQ-M1GAP-017`, this makes **no**
  G2-eligibility claim until gap-fill OD-4 is ratified (gap-fill OD-1 ratified 2026-12-24); **G2 stays PENDING**.
- **Per-run authorization constraint** — the licensed run requires its own per-run operator
  authorization under the 2.2 pattern (env-file API key, one attempt, sanitized evidence); **no
  standing authorization is granted**. Each licensed run is authorized separately.
- **Rights manifest** — `data/licensed/rights-manifest.yaml` (gitignored) is created with the
  pinned schema and a placeholder `account`; the real operator rights account and validity window
  must be populated before the licensed run.

**Still gated / not executed:**

- Full-window licensed acquisition with warmup readiness to `2026-09-28` is not run.
- Gap-fill landing (OD-5) was ratified 2026-12-24 (the maintainer landed the capability
  themselves, `c076620`); mixed-source Massive+Databento eligibility (OD-4) remains a separate
  open authorization before TP-M1.5.
- **G2 stays PENDING** until all Part 2 prerequisites complete and the licensed certified
  generation exists.
