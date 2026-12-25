# TP-M1 rights-ceremony removal — maintainer ruling record

Status: **RULING RECORDED 2026-12-24.** This record is the sole grounding for the rights-ceremony removal wave; per the maintainer's instruction the ruling itself suffices and no additional terms-of-service research was directed.

## The ruling

Date: 2026-12-24. Ruler: maintainer (LivingLaVidaJava).

Verbatim instruction:

> "how tell you add this? if I have an API key, we are allowed to use it, this says everything, you are allow to use. CAn we stored? yes we can. Where did you read we cannot do it? This is bullshit we have added and we need to remove it"

Ruling: the rights/permission ceremony built into the TP-M1 platform is self-imposed and must be removed. If the operator holds a valid provider API key, usage is allowed; the platform adds no self-imposed rights-resolution machinery on top of it, and storage is permitted.

## Settled scope decisions (confirmed by the maintainer, 2026-12-24)

1. **Full removal wave** — retire the committed platform requirements: blank-reference enforcement semantics beyond label hygiene, resolver/manifest wiring, and entitlement preconditions.
2. **Strip window fields** — remove `rightsValidFrom`/`rightsValidUntil` from the content digest and the evidence JSON; bump the evidence era `v2` → `v3` at both prefix sites (`PublicationContentDigest.EVIDENCE_PREFIX`, `PublicationPayloads.EVIDENCE_PREFIX`); `V009` drops the `rights_valid_from`/`rights_valid_until` columns and retires the `now()`-raising validation via `CREATE OR REPLACE` of the V006 publish/readback/validation functions (V006 itself, checksum-pinned, is not modified).
3. **Retire the entitlement model in the same wave** — delete `EntitlementGate`, `EntitlementEvidence`, `EntitlementLookup`; origin-authenticity and revocation enforcement survive via a replacement `OriginRevocationGate` (implements `DataAccessGate` + `LicensedAccessGate`, composed from the injected `InputOriginVerifier` and `RevocationGate` only).
4. **Declared `rightsReference` label survives as label hygiene** — publication still requires a non-blank declared label (the SQL `NOT NULL` column constraint and downstream blank checks — Java `characters()` in `CsvSnapshotManifest`, SQL `COALESCE(btrim(...),'')=''` — depend on it); rights values become deterministic in-code facts (`source = "massive"`, account from the request/scope). No manifest, no resolver, no lookup/window/scope-match validation.
5. **`SnapshotMetadata.rightsValidFrom/Until` are kept** — capture-side provenance is not part of the removal.

## Survival list

- Certification machinery; G2 flip criteria; the `LicensedAccessGate` interface.
- `OriginRevocationGate` (new) replaces the deleted entitlement stack for origin/revocation enforcement.
- `REQ-M1LCG-010`/`REQ-M1LCG-011` (licensed run + G2 evaluation) — the sole surviving scope of SPEC-M1-LCG-001 Part 2.
- `BR-M1LCG-03` survives reframed: the synthetic pins must stay green through the removal wave.
- `SnapshotMetadata` rights windows (capture-side).

## Spec impact

- **SPEC-M1-LCG-001**: Part 1 (the authoritative rights resolver obligation, REQ-M1LCG-001..007) RETIRED in full; Part 2 (licensed run + G2 evaluation) is the sole surviving scope. Source row S10 added; amended sections preserve original text per spec discipline.
- **SPEC-M1-PUB-001**: B3 rewritten as RATIFIED (rights-ceremony removal); evidence components reduced to `(reference, source, account)`; era `v3`; rights-window evidence keys removed.
- **SPEC-M1-GAP-001**: unaffected — its lineage disclosure labels (`POC_UNLICENSED*`) and rights record are not the enforcement ceremony; one-line cross-reference note added at its S10 source row.

## Execution

Executed via the spec-audit-plan pipeline (draft → audit vs disk → fix → gate → plan → execute → review) on branch `tp-m1-rights-ceremony-removal`. Living READMEs and operator docs sync with the code landing; historical evidence/plan records (`docs/plans/2026-12-22-*`, `2026-12-23-*-rights-resolver-*`, `docs/superpowers/**`) are immutable records of the pre-removal state and are not rewritten.
