# TP-M1 Rights-Ceremony Removal — Implementation Plan

- **Date:** 2026-12-24
- **Branch:** `tp-m1-rights-ceremony-removal`
- **Wave shape:** ONE commit (PUB spec §11). Subagents execute tasks sequentially and leave the tree uncommitted; the orchestrator lands the single commit (see *Landing*).
- **Grounding:** Maintainer ruling 2026-12-24, recorded verbatim in `docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-ruling.md` and folded into the three platform specs as row S10.

## Goal

Remove the self-imposed rights-permission ceremony from the TP-M1 platform, per the maintainer ruling: *"if I have an API key, we are allowed to use it, this says everything... This is bullshit we have added and we need to remove it."*

After this wave:

1. Publishing requires only a **non-blank declared `rightsReference` label** (request invariant + SQL `NOT NULL` + downstream blank checks survive as label hygiene). No resolver, no manifest, no lookup, no validity-window or scope-match validation.
2. `PublicationEvidence.Rights` becomes a deterministic in-code fact: `(reference, source, account)` — constructed locally by the publisher from the evidence and the STORE scope.
3. The content digest and evidence JSON lose `rights_valid_from`/`rights_valid_until`; the evidence era bumps **v2 → v3** at both prefix sites.
4. Schema: **V009** drops the `rights_valid_from`/`rights_valid_until` columns from `market_data.dataset_snapshot_evidence` and retires their `now()`-window raises via `CREATE OR REPLACE` of the V006 publish/readback/validation functions. V006 itself (checksum-pinned) is NOT modified.
5. The entitlement-evidence model (`EntitlementGate`, `EntitlementEvidence`, `EntitlementLookup`) is retired. Origin-authenticity and revocation enforcement survive via a new **`OriginRevocationGate`** (implements `DataAccessGate` + `LicensedAccessGate`).
6. `SnapshotMetadata.rightsValidFrom`/`rightsValidUntil` are KEPT as capture-side provenance (nullable); the codec null-tolerates rows decoded after V009.

## Architecture

Single-module-boundary-preserving refactor following the module ADRs:

- `trading-core`: domain records only (`PublicationEvidence.Rights` shrinks 5→3 components). JDK-only.
- `trading-market-data`: governance package loses the entitlement stack, gains `OriginRevocationGate`. Still no Spring.
- `trading-app`: composition/host/publication seams simplify — resolver injection deleted, publisher constructs Rights locally, strict configuration rejects `trading.tp-m1.rights-manifest` (known-keys list becomes empty), Flyway-style migration `db/marketdata/V009__*.sql` retires the schema columns.
- `scripts/market-data/tp_m1_g2_run.py`: G2 harness stops parsing/gating on a rights manifest; `--rights-reference` stays as the declared label.

Task dependency order (sequential): **T1** (additive gate) → **T2** (entitlement retirement) → **T3** (schema + decode tolerance) → **T4** (publication-seam ceremony removal, compile-atomic) → **T5** (harness + docs + evidence + landing prep). T3 must precede T4: once V009 replaces `publish_snapshot`, the stale Java payload keys become harmless extras; the reverse order would break publication while the columns are still `NOT NULL`.

## Tech Stack

Java 25, Maven wrapper (`./mvnw`), JUnit 5, PostgreSQL (TimescaleDB compose), SQL migrations in `trading-app/src/main/resources/db/marketdata/`, Google Java Format via Spotless, Error Prone, JaCoCo aggregate gate. Python 3 for the G2 harness script.

## Source specifications

- `specifications/Platform/TradingPlatform-M1-Publication-UML-EARS-Specification-v0.1.md` (row S10; §11 wave shape)
- `specifications/Platform/TradingPlatform-M1-Licensed-Certified-Generation-UML-EARS-Specification-v0.1.md` (S10 retires Part 1 REQ-M1LCG-001..007 and resolver machinery; Part 2 licensed-run requirements and G2 survive)
- `specifications/Platform/TradingPlatform-M1-Databento-Gap-Fill-UML-EARS-Specification-v0.1.md` (S10)
- Ruling record: `docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-ruling.md`
- Code guidelines: `docs/code-guidelines.md` (~150-line classes, SOLID, DI, surgical changes, goal-driven TDD)

## For agentic workers

Every task below is self-contained: exact paths, exact signatures, exact edit rules. You have NOT seen this codebase — do not infer APIs that are not written here; open the referenced files first. Line numbers were verified on 2026-12-24 and WILL drift between tasks; locate every site by symbol/pattern, never blindly by line number. Work the checkboxes in order. Do not commit anything — the orchestrator lands one commit. Do not "improve" anything outside the listed edits. When an inventory site no longer matches (already edited by an earlier task), verify it is gone for the right reason before moving on.

## Execution Method (spec-audit-plan Step 6)

Subagent-driven sequential dispatch per the ratified operator directive (2026-12-23): one fresh-context subagent per task, strictly sequential — each task's compile-atomicity and the shared single-reactor tree forbid parallel builds. Every brief carries the task's full text, the Global Constraints verbatim, the pin convention (a FAIL on a pin is a divergence finding — stop and report, never weaken), and the no-commit rule: subagents NEVER run `git commit`/`git add`/`git stash`; the single-commit landing directive overrides any per-task commit impulse, and the pre-existing working-tree doc/spec edits belong to the wave — never revert or stage them. Verification commands always use the `env -u TRADING_MODE` prefix. Every subagent reports back (files touched, PASS/FAIL counts, deviations, divergence findings) before the next dispatch. Progress is tracked in this plan's SDD ledger workspace; the Landing section and the final whole-branch review stay with the orchestrator.

## Global Constraints (non-negotiable)

1. **Verification env:** EVERY Maven command is prefixed `env -u TRADING_MODE` (a stray `TRADING_MODE=paper` breaks trading-app tests). Targeted form: `env -u TRADING_MODE ./mvnw -B -pl <module> -am -Dtest=<Test> -Dsurefire.failIfNoSpecifiedTests=false test`. Full gate: `env -u TRADING_MODE ./mvnw -B -T 1C verify` (~11–12 min), preceded by `./mvnw spotless:apply`.
2. **One commit total.** Subagents never run `git commit`/`git add`. The orchestrator stages wave paths explicitly at the end.
3. Migrations live in `trading-app/src/main/resources/db/marketdata/` (NOT `db/migration/`). Never modify V001–V008 (checksum-pinned history); append V009 only.
4. Classes stay ≤150 lines; dependency injection only; no `new ConcreteService()` inside classes (host boundary is the exception).
5. Surgical changes only: no refactors, renames, or cleanups beyond the enumerated edits. Historical docs (the 2026-12-23 resolver-wave plan/evidence, the runbook's RETIRED banner sections) are records — leave them untouched.
6. Do NOT edit capture-side `MarketDataMetadata.Rights` (trading-market-data ingestion type; e.g. `CanonicalCsvSnapshotRepositoryTest:136`) — out of wave scope.
7. Do NOT remove `SnapshotMetadata.rightsValidFrom`/`rightsValidUntil` record components (kept as capture-side provenance per S10); they are already nullable-legal (compact ctor only requires profileId/datasetId).
8. Blank-`rightsReference` label hygiene SURVIVES everywhere: `TpM1Acquisition.Request` compact ctor (`"rightsReference must not be blank"`), `CsvSnapshotManifest` Java `characters()` check, SQL `COALESCE(btrim(...),'')=''` / `NOT NULL`, and the `missingRightsReferenceDeclinesPublication` wiring test.
9. Conventional Commits for the landing commit (see *Landing*).

## Review Focus

Reviewers should scrutinize, in order of risk:

1. **`OriginRevocationGate` faithfulness** — `requireOrigin` validation (null/blank/XOR checks → `INVALID_REQUEST`), revocation propagation (`datasetId != null && revocations != NONE` → `requireActive`), and `verifiedOrigin` try/catch → `UNVERIFIED_ORIGIN` must match the retired `EntitlementGate` semantics exactly, minus evidence coverage. No `UNCOVERED_SCOPE` path may remain reachable from platform code.
2. **Era consistency** — both prefix sites read `d4-snapshot-evidence/v3\n`; no residual `v2` literal or stale golden digest anywhere in code/test resources.
3. **V009 correctness** — replaced function bodies identical to V006 except the enumerated deletions; signatures unchanged; `ALTER TABLE market_data.dataset_snapshot_evidence DROP COLUMN` covers both columns; chain applies cleanly from an empty database.
4. **Null-tolerance boundaries** — `nullableInstant` tolerates ABSENT/JSON-null only; a present-but-corrupt value must still raise (mirrors the `documented_halt_minutes` backward-compat precedent without loosening corruption detection).
5. **Retired-vs-survived invariants** — window/scope-match/resolver validation gone; blank-label hygiene, origin+revocation gates, lineage verification, readiness, and calendar identity intact.
6. **Test deletions justified** — every deleted test case proved retired behavior (windows, UNCOVERED_SCOPE, manifest resolution); nothing else was silenced. Cases whose intent survives were rewritten, not dropped.
7. **Harness label flow** — `tp_m1_g2_run.py` still enforces a non-blank `--rights-reference` while dropping manifest parsing/gating.

---

## Task 1 — Create `OriginRevocationGate` (additive)

Additive only: nothing references it yet; the tree stays fully green.

**Files:**

- Create: `trading-market-data/src/main/java/com/melg/trading/marketdata/governance/OriginRevocationGate.java`
- Test: `trading-market-data/src/test/java/com/melg/trading/marketdata/governance/OriginRevocationGateTest.java`

**Interfaces:**

- Consumes: `com.melg.trading.core.marketdata.DataAccessGate`, `LicensedAccessGate` (`com.melg.trading.marketdata.governance.LicensedAccessGate`), `InputOriginVerifier` (+ nested `Origin{SYNTHETIC, LICENSED, UNKNOWN}`), `RevocationGate` (has `NONE`, `requireActive(DatasetId)`, default `requireReadable`), `AccessScope`, `DataAccessDeniedException.Reason`, `DatasetId` — all already in the repo, unchanged.
- Produces:

```java
public final class OriginRevocationGate implements DataAccessGate, LicensedAccessGate {
  public OriginRevocationGate(InputOriginVerifier origins, RevocationGate revocations) // both requireNonNull("origins"/"revocations")
  public void require(AccessScope scope, Instant now)        // @Override
  public void requireLicensed(AccessScope scope, Instant now) // @Override
}
```

**Behavior spec (port the private `requireOrigin` logic VERBATIM from `EntitlementGate.java`, then change only the two public methods):**

- Private `Origin requireOrigin(AccessScope scope, Instant now)`: reject with `Reason.INVALID_REQUEST` when `scope == null || now == null || scope.operation() == null || !hasValue(scope.source()) || !hasValue(scope.inputReference()) || (scope.datasetId() != null && scope.datasetId().isBlank()) || (scope.datasetId() == null) == (scope.plannedRange() == null)`. Then, when `scope.datasetId() != null && revocations != RevocationGate.NONE`, call `revocations.requireActive(new DatasetId(scope.datasetId()))` (denials propagate as-is). Return `verifiedOrigin(scope)`: `origins.verify(scope)` inside try/catch `RuntimeException` → throw `UNVERIFIED_ORIGIN`. Private static `hasValue` helper as in `EntitlementGate`.
- `require`: `origin == SYNTHETIC` → return; `origin != LICENSED` → `throw new DataAccessDeniedException(Reason.UNVERIFIED_ORIGIN)`; `LICENSED` → return. **No evidence/coverage call exists anymore — `UNCOVERED_SCOPE` is unreachable from this class.**
- `requireLicensed`: `origin != LICENSED` → `UNVERIFIED_ORIGIN`; else return.
- Class javadoc: one short paragraph stating the maintainer ruling basis — possession of a valid vendor API key is the authority; this gate enforces origin authenticity and dataset revocation only; entitlement-evidence coverage was retired 2026-12-24. Keep ≤150 lines.

**Steps:**

- [ ] Write `OriginRevocationGateTest` FIRST (compile-fail counts as the red step). Cover, using stub lambdas for `InputOriginVerifier`/`RevocationGate` (mirror the stub style in the sibling `EntitlementGateTest` you are about to replace — read it for fixtures/scopes):
  1. malformed scopes → `INVALID_REQUEST`: null scope; null `now`; null operation; blank source; blank inputReference; blank-when-present datasetId; XOR violation (both datasetId and plannedRange null, or both present).
  2. revoked dataset: real `RevocationGate` stub throwing `DataAccessDeniedException` propagates when `datasetId != null`; skipped when gate is `RevocationGate.NONE`; never called when `datasetId == null`.
  3. verifier throwing `RuntimeException` → `UNVERIFIED_ORIGIN`; verifier returning `UNKNOWN` → `UNVERIFIED_ORIGIN` from both `require` and `requireLicensed`.
  4. `SYNTHETIC`: `require` passes; `requireLicensed` denies `UNVERIFIED_ORIGIN`.
  5. `LICENSED`: BOTH `require` and `requireLicensed` pass with NO collaborator beyond origins+revocations (regression pin: no evidence lookup exists, `UNCOVERED_SCOPE` impossible).
- [ ] Run red: `env -u TRADING_MODE ./mvnw -B -pl trading-market-data -am -Dtest=OriginRevocationGateTest -Dsurefire.failIfNoSpecifiedTests=false test` → compilation failure (class missing).
- [ ] Implement `OriginRevocationGate.java` per the spec above.
- [ ] Run green: same command as above.
- [ ] Format: `./mvnw -B -pl trading-market-data spotless:apply`.

---

## Task 2 — Retire the entitlement stack; rewire host/composition/acquisition

Compile-atomic task: the three governance types are deleted in the same pass as every construction site. Tree must be fully green at the end (`env -u TRADING_MODE ./mvnw -B -T 1C verify`).

**Files:**

- Delete: `trading-market-data/src/main/java/com/melg/trading/marketdata/governance/EntitlementGate.java`, `.../EntitlementEvidence.java`, `.../EntitlementLookup.java`, and `trading-market-data/src/test/java/com/melg/trading/marketdata/governance/EntitlementGateTest.java`
- Modify (production): `trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1AcquisitionHost.java`, `.../TpM1AcquisitionComposition.java`, `.../TpM1Acquisition.java`, `trading-market-data/README.md`
- Modify (tests, mechanical gate-site swaps): see inventory below
- Modify (tests, evidence-injection rewrites): see inventory below

**Interfaces:**

- Consumes: Task 1's `OriginRevocationGate(InputOriginVerifier, RevocationGate)`.
- Produces: `TpM1AcquisitionComposition` canonical record loses its `EntitlementLookup entitlementLookup` component (10→9 components; the strict and production convenience ctors lose the matching parameter). `TpM1Acquisition` keeps ONLY its canonical ctor:

```java
public TpM1Acquisition(MassiveHistoricalProvider provider, LicensedAccessGate entitlement,
    Function<MarketDataMetadata, DatasetStager> stagers, Path acquisitionRoot, Clock clock,
    TpM1AcquisitionPolicy policy)
```

(The legacy 5-arg ctor taking `EntitlementGate` and casting `(LicensedAccessGate)` is DELETED — its only caller is `MassiveAcquisitionStubTest`, rewritten below.)

### Production rewiring

1. **`TpM1AcquisitionHost.java`**
   - Import swap: `...governance.EntitlementGate` → `...governance.OriginRevocationGate`.
   - Non-POC gate construction (currently `new EntitlementGate(scope -> composition.originVerifier().verify(scope) == Origin.LICENSED ? Origin.LICENSED : Origin.UNKNOWN, composition.entitlementLookup(), composition.revocationGate())`) → `new OriginRevocationGate(<same origin lambda>, composition.revocationGate())`. The `licensedGate`/`storeGate` declarations (`LicensedAccessGate` / `DataAccessGate`) and the POC no-op branch are unchanged.
   - `complete(TpM1AcquisitionComposition)`: DELETE the `composition.entitlementLookup() != null` clause from the non-POC completeness check (keep `originVerifier() != null && revocationGate() != null`).
   - The `new TpM1Acquisition(provider, licensedGate, ..., composition.clock(), policy)` call already targets the canonical 6-arg ctor — unchanged.
2. **`TpM1AcquisitionComposition.java`** — remove the `EntitlementLookup entitlementLookup` record component and its parameter from all three ctors; drop the now-unused import.
3. **`TpM1Acquisition.java`** — delete the legacy 5-arg `EntitlementGate` ctor and the `EntitlementGate` import. Field `entitlement` is already typed `LicensedAccessGate`; `readiness = new RealDataReadiness(entitlement)` and the `collectAuthorized` flow (`entitlement.requireLicensed(download/datasetDownload, now)`) are unchanged — `OriginRevocationGate` satisfies the interface.
4. **`trading-market-data/README.md`** — line ~13 prose mentioning `EntitlementGate` → `OriginRevocationGate` (origin + revocation enforcement); mermaid node line ~36 `Gate["EntitlementGate<br/>ACQUIRE scope"]` → `Gate["OriginRevocationGate<br/>ACQUIRE scope"]`.

### Mechanical gate-site migration pattern

Old trivial pattern → new:

```java
// OLD
new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, now) -> Optional.empty())
new EntitlementGate(scope -> Origin.UNKNOWN, ...)   // denial-proving variant
// NEW
new OriginRevocationGate(scope -> Origin.SYNTHETIC, RevocationGate.NONE)
new OriginRevocationGate(scope -> Origin.UNKNOWN, RevocationGate.NONE)
```

Drop imports left unused by the swap (`EntitlementGate`, `EntitlementEvidence`, `Optional`, `Set`, `PlannedRange`, `Operation` as applicable per file). Sites (locate by symbol `new EntitlementGate(`; line numbers 2026-12-24):

- `trading-app` tests: `SnapshotProfileTestSupport:36`, `CsvFixtureSnapshot:295`, `CsvPointerReconcilerTest:627`, `TpM1PublicationFaultInjectionTest:372` (3-arg WITH a real revocations gate → `new OriginRevocationGate(origins, <that gate>)`) `/:480`, `TimescaleSnapshotPublicationTest:187`, `TpM1CoverageTamperTest:261`, `TimescaleAggregatePreparationTest:178`, `ColdBenchmarkPipelineTest:82`/`:123`, `TimescaleSnapshotRepositoryTest:228`, `D5SyntheticSnapshots:514`, `TimescaleRollPreparationTest:193`/`:455`, `TimescaleM1StagerTest:280`, `TpM1PublicationIntegrationTest:1121`
- `trading-market-data` test: `AcquisitionRunnerTest:75`

### Evidence-injection rewrites (semantic decisions pinned here)

Rule: keep the DENY behavior the test proves, minus the entitlement-coverage dimension. `UNCOVERED_SCOPE`-only proofs are DELETED (the reason no longer exists); origin/revocation proofs are REWRITTEN onto `OriginRevocationGate`.

| Site | Current proof | Disposition |
|---|---|---|
| `ResearchReplayRunnerTest:263` (trading-app) | LICENSED origin + matching evidence | Rewrite: `OriginRevocationGate` with LICENSED verifier; replay proceeds |
| `DatasetPurgeCommandTest:282`/`:319` | LICENSED + approval evidence gates purge | Rewrite: revocation-based denial (revoked datasetId → deny) + origin-based denial |
| `TimescaleM1StagerAccessTest:47`/`:78`/`:118` | evidence covering/not-covering scope | Delete coverage-dependent cases; keep/rewrite origin & revocation denials |
| `TimescaleM1StagerIntegrationTest:114` | injected evidence lookup | Rewrite as table above dictates |
| `TimescaleM1StagerTest:539` | evidence-dependent denial | Same rule |
| `MassiveAcquisitionStubTest:220`(+ctor `:234`) | `EntitlementGate` with full `EntitlementEvidence` (ACQUIRE+STORE ops, dataset, PlannedRange, window) fed to the LEGACY `TpM1Acquisition` ctor | Rewrite stub to `new OriginRevocationGate(scope -> origin, RevocationGate.NONE)`; switch ctor call to canonical 6-arg passing `TpM1AcquisitionPolicy.STRICT` (the legacy ctor's implicit default) |
| `RevocationAccessTest:267` | gate wired through evidence path | Rewrite: revocation-only enforcement assertions survive |
| `TimescaleSnapshotRepositoryTest:1079`(UNKNOWN)/`:1100` | unknown-origin denial | Mechanical rewrite to UNKNOWN origin verifier |
| `TimescaleAggregatePreparationTest:734`(originsFactory+lookupFactory)/`:799` | factory-injected evidence | Drop the lookup factory dimension; keep origin factories |

### Composition ctor ripple (drop the `entitlementLookup` argument)

~14 sites calling a `TpM1AcquisitionComposition` ctor (locate by symbol; 2026-12-24 lines): `TpM1StagingResumeIntegrationTest:353`, `TpM1AcquisitionCompositionTest:142`/`:200`/`:1043`/`:1191`/`:1245`, `TpM1AcquisitionHostTimescaleM1StagerIntegrationTest:166`, `TpM1CoverageMapIntegrationTest:354`, `TpM1StagingParityIntegrationTest:352`, `TpM1CoverageGateIntegrationTest:808`, `TpM1AggregatePrepareStatsBlindnessTest:150`, `TpM1PublicationIntegrationTest:1353`, `TpM1AcquisitionHostAggregateWiringTest:258`, `TpM1AggregateParityIntegrationTest:1052`, `TpM1FrameVisibilityTest:271`, `TpM1PublicationWiringTest:354`. Also update `TpM1AcquisitionCompositionTest`'s own expectations of the component list (strict-mode rejection tests may enumerate components — adjust assertions to the 9-component record).

**Steps:**

- [ ] Read `EntitlementGate.java` (last chance to copy `requireOrigin` nuances) and confirm `OriginRevocationGate` from Task 1 exists and is green.
- [ ] Delete the four entitlement-stack files.
- [ ] Apply production rewiring (items 1–4 above).
- [ ] Sweep: `grep -rn "EntitlementGate\|EntitlementEvidence\|EntitlementLookup\|entitlementLookup" --include=*.java --include=*.md` over `trading-*` modules; migrate every hit per the tables above (mechanical swaps first, then evidence rewrites, then composition ripple). Historical `docs/` hits stay.
- [ ] Confirm zero remaining references: repeat the grep; expect only `docs/` (historical records) and this plan.
- [ ] Red-check mid-way is expected (tree won't compile until the sweep completes) — finish the sweep, then: `env -u TRADING_MODE ./mvnw -B -T 1C verify` GREEN.
- [ ] `./mvnw spotless:apply`; re-run verify if formatting changed code.

---

## Task 3 — V009 schema retirement + null-tolerant decode

TDD frame: flip the window assertions FIRST (they go red against the current schema), then land SQL + codec + verifier together.

**Files:**

- Create: `trading-app/src/main/resources/db/marketdata/V009__retire_snapshot_rights_windows.sql`
- Modify: `trading-app/src/main/java/com/melg/trading/app/marketdata/SnapshotJsonFields.java`, `.../SnapshotMetadataCodec.java`, `.../CsvTargetBindingVerifier.java`
- Test: `trading-app/src/test/java/com/melg/trading/app/marketdata/SnapshotMetadataCodecTest.java`, `.../TimescaleSnapshotRepositoryTest.java`, `.../TpM1PublicationIntegrationTest.java`

**SQL spec (`V009__retire_snapshot_rights_windows.sql`):**

Table is `market_data.dataset_snapshot_evidence` (created in V006 lines 5–12; window columns at V006 :11–12). Four statements, each copied from V006's corresponding definition with ONLY the enumerated deletions (diff your output against V006 text before saving):

1. `CREATE OR REPLACE FUNCTION market_data.publish_snapshot(text, uuid, uuid, jsonb)` — V006 :73 onward. Delete the rights-window validation block at V006 :180–184 (`IF p_evidence->>'rights_valid_from' IS NULL OR p_evidence->>'rights_valid_until' IS NULL OR now() < ... OR now() >= ... THEN` raise); delete `rights_valid_from, rights_valid_until` from the INSERT column list (:299) and their two value expressions (:312–313). All other MD003 raises and logic byte-identical.
2. `CREATE OR REPLACE FUNCTION market_data.snapshot_assert_published(...)` — V006 :362 onward. Delete ONLY the `OR v_evidence.rights_valid_from IS NULL` / `OR v_evidence.rights_valid_until IS NULL` conditions (:387–388); keep the MD004 `snapshot_corrupt` raise and everything else.
3. `CREATE OR REPLACE FUNCTION market_data.snapshot_metadata(...)` — V006 :492 onward. Delete ONLY the `'rights_valid_from', e.rights_valid_from,` / `'rights_valid_until', e.rights_valid_until,` jsonb-object entries (:522–523). Remaining 36 components byte-identical.
4. `ALTER TABLE market_data.dataset_snapshot_evidence DROP COLUMN rights_valid_from, DROP COLUMN rights_valid_until;`

Guard: before writing, grep `rights_valid` across ALL of `db/marketdata/*.sql` (V001–V008) — if V007/V008 views/functions also reference the columns, extend V009 with matching `CREATE OR REPLACE`s; report any hit not covered here. Do not touch GRANT/REVOKE blocks (:354–358, :791–799) unless they name the dropped columns.

**Java spec:**

- `SnapshotJsonFields`: add `static Instant nullableInstant(...)` mirroring the existing `nullableLong`/`nullableText` conventions and the `documented_halt_minutes` backward-compat precedent: absent key or JSON null → `null`; present → parse exactly like `instant()` (present-but-corrupt still throws). Match the file's existing parameter style (`ObjectNode root, String name` or whatever `instant` uses — read first).
- `SnapshotMetadataCodec` (:109–110): `instant(root, "rights_valid_from")` / `instant(root, "rights_valid_until")` → `nullableInstant(...)`. Nothing else in the codec changes; the 38-component `new SnapshotMetadata(...)` call keeps its shape (components stay, values may be null).
- `CsvTargetBindingVerifier.requireSameSemantics` (:23–26): remove the two window comparisons `|| !Objects.equals(dbMetadata.rightsValidFrom(), csvMetadata.rightsValidFrom()) || !Objects.equals(dbMetadata.rightsValidUntil(), csvMetadata.rightsValidUntil())` from the rights-binding condition; KEEP `sourceIdentity`/`rightsReference`/`rightsSource`/`rightsAccount` equality, calendars, and digests. (Required: post-V009 DB metadata decodes null windows while CSV-side metadata still carries capture-side windows — comparing them would false-conflict.)
- `ResearchRunTrace.RightsScope` needs NO change (record with no `requireNonNull` on components; nulls flow through `ResearchTraceAssembly` untouched). Verify research-replay tests stay green; IF any golden trace fixture pins non-null window fields, update the fixture and note it in the evidence doc.

**Test changes:**

- `TimescaleSnapshotRepositoryTest` :685–686 `assertNotNull(metadata.rightsValidFrom()/Until())` → `assertNull(...)`; :699–700 `assertEquals(Instant.parse("2026-12-01...")/("2027-12-31..."), ...)` → `assertNull(...)`. Comment: post-V009 rows carry no rights windows.
- `TpM1PublicationIntegrationTest` :750–751 window `assertEquals` → `assertNull(...)`.
- `SnapshotMetadataCodecTest`: fixture JSON (:22–23) KEEPS the window keys (decodes to non-null — forward-compat pin); the corrupt-instant case (:82–83 `"rights_valid_from": "not-an-instant"`) SURVIVES (present-but-corrupt must still throw under `nullableInstant`); ADD one case: payload WITHOUT the two keys decodes with `rightsValidFrom()/rightsValidUntil() == null` (backward-compat pin, mirrors documentedHalt precedent).

**Steps:**

- [ ] Flip the six assertions in `TimescaleSnapshotRepositoryTest` + `TpM1PublicationIntegrationTest` and add the codec no-keys case FIRST.
- [ ] Run red: `env -u TRADING_MODE ./mvnw -B -pl trading-app -am -Dtest='TimescaleSnapshotRepositoryTest,TpM1PublicationIntegrationTest,SnapshotMetadataCodecTest' -Dsurefire.failIfNoSpecifiedTests=false test` → failures on the flipped/no-keys assertions.
- [ ] Write `V009__retire_snapshot_rights_windows.sql` per spec (guard-grep first; diff against V006).
- [ ] Implement `nullableInstant` + codec switch + `CsvTargetBindingVerifier` comparison removal.
- [ ] Run green: same targeted command; then the publication/repository integration slices; then local-DB migration smoke if a database is available (`compose.timescaledb.yaml` workflow per `docs/plans/2026-12-21-tp-m1-local-db-runbook.md`) — otherwise rely on the integration-test migration chain and say so in the evidence doc.
- [ ] `./mvnw spotless:apply`.

---

## Task 4 — Publication-seam ceremony removal (compile-atomic)

The largest task. Record shrink + era bump + seam simplification + resolver deletion + all consumer migrations land together; tree must reach full `verify` green.

**Files:**

- Delete (main): `trading-app/src/main/java/com/melg/trading/app/marketdata/RightsManifestLoader.java`, `.../ManifestRightsResolver.java`
- Delete (test): `trading-app/src/test/java/com/melg/trading/app/marketdata/RightsManifestLoaderTest.java`, `.../ManifestRightsResolverTest.java`, `trading-app/src/test/java/com/melg/trading/app/TpM1AcquisitionConfigurationTest.java`
- Modify (core): `trading-core/src/main/java/com/melg/trading/core/marketdata/PublicationEvidence.java`
- Modify (publication, trading-app): `PublicationRequestValidator.java`, `TimescaleSnapshotPublisher.java`, `PublicationContentDigest.java`, `PublicationPayloads.java`, `SnapshotComposition.java`, `SnapshotProfileConfiguration.java`, `TpM1PublicationEvidence.java`, `TpM1AcquisitionConfiguration.java`
- Modify (tests): `PublicationDigestEraTest.java`, `TpM1SyntheticFixtures.java`, `TpM1PublicationIntegrationTest.java`, `TpM1PublicationWiringTest.java`, `TpM1AcquisitionHostAggregateWiringTest.java`, plus every `new PublicationEvidence.Rights(` and `new TimescaleSnapshotPublisher(` site in the inventory below
- Repurpose: `P6StrictConfigurationTest.java`

**Core record:**

```java
// BEFORE: record Rights(String reference, String source, String account, Instant validFrom, Instant validUntil)
// AFTER:
public record Rights(String reference, String source, String account) {
  public Rights { Objects.requireNonNull(reference); Objects.requireNonNull(source); Objects.requireNonNull(account); }
}
```

(match the file's existing requireNonNull style/messages; outer `PublicationEvidence` 10-component record unchanged; drop the `Instant` import if it becomes unused.)

**Digest + payloads (era v3):**

- `PublicationContentDigest`: `EVIDENCE_PREFIX = "d4-snapshot-evidence/v3\n"`; delete `field(sb, "rightsValidFrom", ...)` and `field(sb, "rightsValidUntil", ...)`; KEEP `rightsReference`/`rightsSource`/`rightsAccount` fields and everything else byte-for-byte.
- `PublicationPayloads`: `EVIDENCE_PREFIX = "d4-snapshot-evidence/v3\n"`; delete the two `payload.put("rights_valid_from"/"rights_valid_until", ...)` lines; keep `rights_reference`/`rights_source`/`rights_account`.
- `PublicationDigestEraTest`: rename `eraPrefixIsV2AtBothSites` → `eraPrefixIsV3AtBothSites`, pin `"d4-snapshot-evidence/v3\n"` at both sites; `rights()` helper → 3 args (drop both `Instant.parse(...)` bounds; drop the `java.time.Instant` import if unused); update the class javadoc "v2 era" → "v3 era". Both other tests (halt-coverage, determinism) unchanged.

**Validator + publisher:**

- `PublicationRequestValidator`: signature drops the `Function<String, Optional<PublicationEvidence.Rights>> rightsLookup` parameter (current 9 → 8 remain: profileId, staged, evidence, access, readiness, trustedPlans, lineageVerifier, clock); DELETE the entire rights block from `PublicationEvidence.Rights rights;` through the `"rights evidence invalid"` throw; `record Validated(AccessScope scope) {}`; return `new Validated(scope)`; drop unused imports (`Optional`; keep `Function` — still used by `trustedPlans`). Everything else (profile blank check, missing-input check, `access.requireDataset(STORE, ...)` catch → `DATA_ACCESS_DENIED`, readiness, trusted plans, lineage verify + mismatch) is unchanged.
- `TimescaleSnapshotPublisher`: remove the `rightsLookup` field and constructor parameter — public ctor 7→6 args, package-private test ctor 10→9 args. In `publish()`, after validation construct the fact locally:

```java
PublicationEvidence.Rights rights =
    new PublicationEvidence.Rights(
        evidence.rightsReference(), validated.scope().source(), validated.scope().account());
```

(`validated` is now `Validated(scope)`; adapt the existing destructuring.) Calendar checks, `contentDigest(...)`, `evidenceJson(...)`, `publicationSql.publish(...)`, commit/inspect error handling, and the three `Runnable` hooks all unchanged.

**Composition + configuration:**

- `SnapshotComposition`: drop the `rightsLookup` record component (7→6: datasetScopes, profileScopes, gate, trustedPlans, acquisitionRoot, clock); `failClosed()` loses its `reference -> Optional.empty()` supplier (keep the denying gate lambda); drop unused imports. Construction sites: `SnapshotProfileTestSupport.java:32` and `failClosed()` itself. Consumer: `SnapshotProfileConfiguration`.
- `SnapshotProfileConfiguration` snapshotPublisher bean (:79–85): remove `resolved.rightsLookup()` from the publisher construction; no other bean changes.
- `TpM1PublicationEvidence`: ctor `(DataSource, DatabaseReadiness, RevocationGate, Path, Clock, Function rightsResolver)` → drop the last parameter (6→5); delete the field, its `requireNonNull`, and the javadoc paragraph about resolver injection; `applyStaged` publisher construction drops the resolver argument; `assemble()` still builds the 10-component `PublicationEvidence` with `request.rightsReference()`; `policyFor`, `publicationFailed`, constants untouched.
- `TpM1AcquisitionConfiguration`: DELETE the `RIGHTS_MANIFEST_PROPERTY` constant, the static `rightsResolver(Environment)` method, and their imports (`ManifestRightsResolver`, `RightsManifestLoader`, `PublicationEvidence`, `Optional`, `Function` — keep any still used elsewhere in the file, e.g. `Environment`); `TP_M1_KNOWN_KEYS` → `List.of()` (empty); writer branch drops the trailing `rightsResolver(environment)` argument from `new TpM1PublicationEvidence(...)`.
- `P6StrictConfigurationTest`: repurpose `acceptsTpM1RightsManifestProperty` → rename `tpM1RightsManifestPropertyRejected`: start the context with `--trading.tp-m1.rights-manifest=<path>` and assert startup FAILS citing the unknown tp-m1 property (with `TP_M1_KNOWN_KEYS` empty, the strict validator flags it). The sibling typo test (`rights-manfest`) is unaffected.

**Resolver-consumer test cleanup:**

- `TpM1SyntheticFixtures`: DELETE the `syntheticRightsResolver(TpM1Acquisition.Request)` method (:101–122 incl. its javadoc) and imports left unused (`Optional`, `Function`, `Duration`, `PublicationEvidence` — check each).
- `TpM1PublicationIntegrationTest`: retire the manifest-backed publication cases around :626/:700 (ManifestRightsResolver usages :646/:727); publisher helper param (:1327) drops the resolver argument; `effectiveRightsResolver` fallback (:1403–1418) simplifies away; DELETE `expiredRightsLookup()` (:980), `notYetValidRightsLookup()` (:1004), `throwingRightsLookup()` (:1028), `rightsLookup()` helpers (:1263/:1281); `incompleteEvidenceCases()` 12→11 (retire the "unknown rights" case); KEEP `missingRightsReferenceDeclinesPublication` (:300) and `syntheticGenerationPublishesToPinnedPublishedState` behavior (BR-M1LCG-03) — synthetic publication now succeeds without any resolver.
- `TpM1PublicationWiringTest` :409–415: `new TpM1PublicationEvidence(...)` drops the resolver arg; drop the `syntheticRightsResolver(request)` usage; composition construction (:354) already lost `entitlementLookup` in Task 2.
- `TpM1AcquisitionHostAggregateWiringTest` :258/:309–315: same drops (resolver argument + `syntheticRightsResolver` usage).

**Rights construction-site migration (5→3 args; delete the two `Instant` bounds):**

`ColdBenchmarkPipelineTest:252`, `CsvPointerReconcilerTest:456`, `TimescaleSnapshotPublicationTest:315`/`:471`, `TimescaleSnapshotRepositoryTest:276`, `TpM1CoverageTamperTest:382`, `TpM1PublicationIntegrationTest:983`/`:1007`/`:1043`, `D5SyntheticSnapshots:505`, `CsvFixtureSnapshot:230`, `TpM1PublicationFaultInjectionTest:601`, `PublicationDigestEraTest` (above). NOT these: `CanonicalCsvSnapshotRepositoryTest:136` (capture-side `MarketDataMetadata.Rights`), historical `docs/`. Sweep rule: `grep -rn "new PublicationEvidence.Rights(" trading-*` until every hit has 3 args or lives in a deleted file.

**Publisher construction-site migration (drop the rightsLookup argument):**

`SnapshotProfileConfiguration:79` (production), `CsvFixtureSnapshot:249`, `TpM1PublicationFaultInjectionTest:627`, `TimescaleSnapshotPublicationTest:346`, `TpM1CoverageTamperTest:393`, `ColdBenchmarkPipelineTest:254`, `TimescaleSnapshotRepositoryTest:415`, `TpM1PublicationIntegrationTest:1056`/`:1270`, `D5SyntheticSnapshots:242`. Plus `SnapshotProfileTestSupport:32` for the composition change.

**Steps:**

- [ ] Shrink `PublicationEvidence.Rights` + bump both eras + fix `PublicationDigestEraTest` (red: digest-era test fails on v2 pins until updated — update pins in the same pass since the change is semantic, then the test pins v3).
- [ ] Validator + publisher + composition + configuration + `TpM1PublicationEvidence` production edits.
- [ ] Delete the five files (2 main, 3 test); repurpose the P6 test.
- [ ] Migrate all Rights construction sites and publisher construction sites per the inventories; clean resolver consumers per the test-cleanup list.
- [ ] Sweep greps: `ManifestRightsResolver|RightsManifestLoader|rightsResolver|rightsLookup|syntheticRightsResolver|validFrom\(\)|validUntil\(\)` over `trading-*` src — zero hits outside historical docs and legitimately-retained `MarketDataMetadata`/capture-side code; `d4-snapshot-evidence/v2` — zero hits in code.
- [ ] `./mvnw spotless:apply` then `env -u TRADING_MODE ./mvnw -B -T 1C verify` GREEN (formatting-only re-runs if spotless touched code).

---

## Task 5 — G2 harness, docs, evidence, landing prep

**Files:**

- Modify: `scripts/market-data/tp_m1_g2_run.py` (untracked — part of the wave)
- Modify: `progress.md` (append a one-line implementation-closeout pointer after the ruling paragraph)
- Create: `docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-evidence.md`

**Harness spec (`tp_m1_g2_run.py`):**

REMOVE: `DEFAULT_RIGHTS_MANIFEST` (:115), the manifest-section comment (:208), `parse_rights_manifest` (:217 incl. the owner-only mode check :226), `gate_rights_window` (:283 incl. the validity-window check :296), the `--rights-manifest` argparse option (:787), the manifest gating flow (:842–854: drop the manifest-path handling and the window gate; KEEP the required-flags loop enforcing `--rights-reference`; adjust the `gates_passed` bookkeeping entry :854), summary line (:732), check text (:760), record dict (:895), and the summary text mentioning "rights resolver" (:911). Update the docstring (:21–22) and the usage example (:61) accordingly.
KEEP: `--rights-reference` (:788) as the declared label with presence enforcement — label hygiene per S10.
Verify: `python3 scripts/market-data/tp_m1_g2_run.py --help` shows no `--rights-manifest` and still shows `--rights-reference`; run any built-in self-check/dry-run the script offers.

**Docs check:** the pre-existing working-tree edits (`docs/databento-rights.md` reworded rights-reference section, runbook RETIRED banner, `progress.md` ruling paragraph + annotated Part 1 closeout + G2 row) are already correct — do not re-edit unless `verify` reveals drift. Historical resolver-wave docs stay untouched.

**Evidence doc** (`docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-evidence.md`) records: ruling-item → implementation map (six Goal items above); deleted classes/tests list; V009 applied (state whether via integration-test chain, local DB smoke, or both); targeted + full `verify` results (date, command, outcome); harness cleaned; known deviations (if any inventory site had drifted).

**Steps:**

- [ ] Harness edits + `--help` verification.
- [ ] `progress.md` closeout line.
- [ ] Write the evidence doc with real command outputs (never placeholder claims).
- [ ] Final gate: `./mvnw spotless:apply` (no-op check) → `env -u TRADING_MODE ./mvnw -B -T 1C verify` GREEN. Offline-replay smoke NOT required: CLI startup and replay behavior are unchanged by this wave (digest era affects publication evidence only) — note this reasoning in the evidence doc.

---

## Landing (orchestrator only — after Tasks 1–5)

1. Confirm working tree contains ONLY wave changes: `git status --short`. Expected: the deleted/modified/created files above, the three modified spec files, `docs/databento-rights.md`, `docs/plans/2026-12-21-tp-m1-local-db-runbook.md`, `progress.md`, untracked `docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-ruling.md`, this plan, the new evidence doc, and `scripts/market-data/tp_m1_g2_run.py`. **`index.html` is NOT part of this wave — leave it untracked and flag it to the maintainer at landing.** Never `git add -A` blindly; stage explicit paths.
2. Single commit, Conventional Commits with breaking-change marker (schema drop + digest era change are externally visible):

```
feat(tp-m1)!: retire platform rights ceremony per maintainer ruling

Removes the self-imposed rights-permission ceremony: EntitlementGate/
EntitlementEvidence/EntitlementLookup replaced by OriginRevocationGate
(origin authenticity + revocation only); rights-manifest resolver stack
deleted; publishing treats rightsReference as a declared label and
constructs Rights(reference, source, account) deterministically.

BREAKING CHANGE: V009 drops rights_valid_from/rights_valid_until from
market_data.dataset_snapshot_evidence; content-digest and evidence-JSON
era bumps v2 -> v3 at both prefix sites; trading.tp-m1.rights-manifest
is now rejected as an unknown strict property.
```

3. Report the commit hash, verify outcome, and the `index.html` flag to the maintainer. Push ONLY when asked.

## Out of scope — do not touch

- Capture-side `MarketDataMetadata.Rights` and CSV ingestion (`CanonicalCsvSnapshotRepository*` family).
- V001–V008 migrations (checksum-pinned).
- Historical planning/evidence docs (2026-12-23 resolver wave, older runbooks beyond their existing banners).
- Broker connectivity, paper trading, live orders (POC is BACKTEST-only).
- The G2 evaluation logic itself (Part 2 REQ-M1LCG-010/011 survive; only manifest ceremony leaves the harness).
