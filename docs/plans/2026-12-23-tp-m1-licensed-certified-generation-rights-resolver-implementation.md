# TP-M1 Licensed Certified Generation — Authoritative Rights Resolver Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task (Senior Developer role per spec-audit-plan Step 6). Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the self-consistent POC rights lambda in the TP-M1 publication seam with an authoritative rights resolver that returns real validity windows from an operator-maintained pinned manifest, reusing the existing validator enforcement and preserving the synthetic path — the only code gap EP-M1PUB-01 names on the way to the G2 certified generation.

**Architecture:** A thin `ManifestRightsResolver` (trading-app) backed by a YAML rights manifest mirroring the pinned-calendar (U2) pattern, injected into `TpM1PublicationEvidence` as a `Function<String, Optional<PublicationEvidence.Rights>>` seam. Production composition (`TpM1AcquisitionConfiguration` writer branch) supplies it; synthetic/test paths inject a stub. `PublicationRequestValidator` remains the single window/scope enforcement point and is NOT modified.

**Tech Stack:** Java 25, Maven wrapper, Jackson 3 YAML (`tools.jackson.dataformat.yaml.YAMLMapper`, as `CalendarLoader`/`InstrumentMetadataLoader` use), JUnit 5, TimescaleDB (testcontainers), Spring (composition only).

**Spec:** `specifications/Platform/TradingPlatform-M1-Licensed-Certified-Generation-UML-EARS-Specification-v0.1.md` (SPEC-M1-LCG-001 v0.1, codebase-audited). The plan argues from the spec; requirement IDs below are the spec's.

## Global Constraints

- **Exactly one commit for the change.** Before committing, the Maven tests must pass and the code must be formatted first (`./mvnw spotless:apply`). Tasks below are TDD cycles with NO per-task commits; the single landing commit is Task 6. (Operator directive, verbatim: "only 1 commit, but mvn tests have passed, code formatted first".)
- **Non-negotiables (operator, verbatim):** think before coding, simplicity first, surgical changes, TDD first (goal oriented execution).
- Java 25 + Maven wrapper from the repo root. Run Maven with `env -u TRADING_MODE` (a stray harness env var breaks trading-app Spring tests).
- Google Java Format via `./mvnw spotless:apply`.
- Module boundaries (ADR-0001/ADR-0003): trading-core stays JDK-only and gains NO new contract; the resolver is a functional seam (`Function`), not an ADR-0003 SPI; all new code lives in `trading-app`.
- Fail closed at every ambiguous rights state; `PublicationRequestValidator` is the single enforcement point and is NOT modified or duplicated.
- The synthetic path is preserved: `TpM1PublicationIntegrationTest.syntheticGenerationPublishesToPinnedPublishedState` and the other 2.7 pins stay green.
- No licensed network run; no git push (feature branch only; ff-merge to main when asked).
- Conventional Commits message (AGENTS.md): `feat(tp-m1): <imperative description>`.

## Review Focus

The five input classes / failure modes the spec implies that are most likely to bite, each pinned to the task that owns it:

1. **Unknown / unresolvable rights reference** must fail closed ("rights evidence missing") and publish nothing — never fall back to a permissive window. → Task 2 (resolver) + Task 3 (seam) + Task 5 (integration negative leg).
2. **Expired or not-yet-valid window** must fail closed ("rights evidence invalid") via the existing validator window check. → Task 5 (reuse the `expiredRightsLookup` leg).
3. **Resolver failure (throws)** must fail closed ("rights evidence unavailable"). → Task 3 + Task 5.
4. **Manifest misconfiguration** (unreadable / malformed / digest mismatch) must surface loudly when configured, and the unconfigured writer path must fail closed — never silently permissive. → Task 1 (loader) + Task 4 (composition).
5. **Synthetic preservation** — replacing the lambda must not break `syntheticGenerationPublishesToPinnedPublishedState` (asserts `rightsSource()=="massive"`, `rightsAccount()==synthetic`). → Task 4 (test wiring) + Task 5 (green run).

## File Structure

**Create:**
- `trading-app/src/main/java/com/melg/trading/app/marketdata/RightsManifestLoader.java` — loads + validates the YAML rights manifest into a reference-keyed map. Mirrors `CalendarLoader` (strict YAMLMapper, fail-loud on unreadable/malformed).
- `trading-app/src/main/java/com/melg/trading/app/marketdata/ManifestRightsResolver.java` — the authoritative resolver: `resolve(reference)` → the manifest entry's `Rights` (real windows), or `Optional.empty()` when unknown.
- `trading-app/src/test/java/com/melg/trading/app/marketdata/RightsManifestLoaderTest.java`
- `trading-app/src/test/java/com/melg/trading/app/marketdata/ManifestRightsResolverTest.java`

**Modify:**
- `trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1PublicationEvidence.java` — add the injected resolver constructor parameter; use it in `applyStaged`; delete the self-consistent lambda + the `RIGHTS_VALID_UNTIL`/`SOURCE` constants.
- `trading-app/src/main/java/com/melg/trading/app/TpM1AcquisitionConfiguration.java` — writer branch builds the authoritative resolver from the manifest path (read from `Environment`) and passes it to `TpM1PublicationEvidence`.
- `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1SyntheticFixtures.java` — adds the `syntheticRightsResolver(request)` helper the synthetic paths inject (a real-window stub preserving the pre-resolver assertions).
- `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationIntegrationTest.java` — `collect()` gains a seven-arg overload; every `new TpM1PublicationEvidence(...)` site passes a stub resolver, and the resolver fail-closed legs (`unknownRightsReferenceFailsClosedWithoutPublication`, `resolverFailureFailsClosedWithoutPublication`) live here.
- `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationWiringTest.java` — stub resolver at the :409 construction site.
- `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionHostAggregateWiringTest.java` — stub resolver at the :309 construction site.

**Not modified:** `PublicationRequestValidator`, `TimescaleSnapshotPublisher`, `PublicationEvidence` (trading-core), `SnapshotComposition`, `SnapshotProfileConfiguration` (D4 path, out of scope), the Databento gap-fill, TP-M1.5.

## Design decision (OD-M1LCG-02) — authoritative rights source

**Chosen:** a pinned operator-maintained YAML rights manifest under gitignored `data/licensed/` (confirmed gitignored, `.gitignore:2`), loaded by `RightsManifestLoader` mirroring `CalendarLoader`/`InstrumentMetadataLoader` (Jackson 3 `YAMLMapper` + `FAIL_ON_UNKNOWN_PROPERTIES`, SHA-256 pinning via a `loadPinned` mirror). The resolver is a thin reference→Rights lookup.

**Why:** it mirrors the established calendar U2 provenance pattern (operator-maintained, gitignored, pinned), keeps the publish path free of network calls, and is isolated enough that the B3/EP-03 removal task can replace it without rework.

**Rejected alternatives:** (a) vendor entitlement query — adds a network dependency + failure mode inside the atomic publish transaction; (b) DB-backed rights table — heavier (migration + table) for a POC; (c) host-only injection with no platform resolver — leaves no testable default and pushes the mechanism outside the repo.

**Manifest format (pinned in the plan; the loader validates strictly):**

```yaml
rights:
  - reference: "MASSIVE-TOS-2026-11-24/2026-11-03"
    source: "massive"
    account: "<operator rights account>"
    validFrom: "2026-11-03T00:00:00Z"
    validUntil: "2027-11-24T00:00:00Z"
```

**Composition behavior (pinned):** the writer branch reads the manifest path from `Environment` (property key `trading.tp-m1.rights-manifest`). Path set → load (loud failure on unreadable/malformed/digest mismatch — a misconfiguration must surface). Path unset → a fail-closed resolver (`reference -> Optional.empty()`) so the app still starts but publication fails closed; the licensed run cannot proceed without a manifest. (Prefer fail-closed over hard startup failure to avoid breaking non-licensed writer startup; the full suite in Task 5 confirms no startup regression.)

---

### Task 1: Rights manifest loader

**Files:**
- Create: `trading-app/src/main/java/com/melg/trading/app/marketdata/RightsManifestLoader.java`
- Test: `trading-app/src/test/java/com/melg/trading/app/marketdata/RightsManifestLoaderTest.java`

**Interfaces:**
- Consumes: `PublicationEvidence.Rights` (trading-core, five components, all non-null); Jackson 3 `YAMLMapper` (as `CalendarLoader` uses).
- Produces: `static Map<String, PublicationEvidence.Rights> RightsManifestLoader.load(Path file)` and `static Map<String, PublicationEvidence.Rights> RightsManifestLoader.loadPinned(Path file, String expectedSha256Hex)` — keyed by `reference`; throws on unreadable/malformed/digest-mismatch.

- [ ] **Step 1: Write the failing tests**

`RightsManifestLoaderTest` (JUnit 5, temp-dir manifest files):
- `validManifestLoadsIntoReferenceKeyedRights` — a two-entry manifest loads to a map of size 2; each value is a `Rights` with the manifest's source/account/validFrom/validUntil; keys are the references.
- `unreadableManifestThrows` — a missing/unreadable path throws (fail-loud, mirroring `CalendarLoader.load`).
- `malformedManifestThrows` — unknown property / missing required field / bad instant → throws (`FAIL_ON_UNKNOWN_PROPERTIES` + required-field validation).
- `pinnedDigestMismatchRejects` — `loadPinned` with a wrong digest throws "digest mismatch"; with the correct SHA-256 it loads.

- [ ] **Step 2: Run test to verify it fails**

Run: `env -u TRADING_MODE ./mvnw -B -pl trading-app -am -Dtest=RightsManifestLoaderTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL (class does not compile / methods absent).

- [ ] **Step 3: Implement `RightsManifestLoader`**

Mirror `CalendarLoader` (`trading-market-data/src/main/java/com/melg/trading/marketdata/calendar/CalendarLoader.java`): static `YAMLMapper` with `FAIL_ON_UNKNOWN_PROPERTIES`; `load(Path)` reads bytes + parses; reject unreadable files and malformed documents (missing `rights` list, entry missing reference/source/account/validFrom/validUntil, unparseable instants); build `Map<String, PublicationEvidence.Rights>` keyed by reference. `loadPinned(Path, String)` verifies SHA-256 (hex) before parsing, mirroring `CalendarLoader.loadPinned`. Throw a clear sanitized exception on every failure (no manifest content, no account value, in the message).

- [ ] **Step 4: Run test to verify it passes**

Run: the Task 1 Step 2 command. Expected: PASS.

(No commit — the single landing commit is Task 6.)

---

### Task 2: Authoritative resolver

**Files:**
- Create: `trading-app/src/main/java/com/melg/trading/app/marketdata/ManifestRightsResolver.java`
- Test: `trading-app/src/test/java/com/melg/trading/app/marketdata/ManifestRightsResolverTest.java`

**Interfaces:**
- Consumes: `Map<String, PublicationEvidence.Rights>` from Task 1.
- Produces: `ManifestRightsResolver(Map<String, PublicationEvidence.Rights> manifest)` (requireNonNull, defensive copy); `Optional<PublicationEvidence.Rights> resolve(String reference)` — `Optional.ofNullable(manifest.get(reference))`. Usable as `Function<String, Optional<PublicationEvidence.Rights>>` via `resolver::resolve`.

- [ ] **Step 1: Write the failing tests**

`ManifestRightsResolverTest`:
- `knownReferenceResolvesToRealWindow` — a manifest entry resolves to the exact `Rights`; assert `validUntil` is NOT a far-future sentinel and the window equals the manifest's.
- `unknownReferenceResolvesEmpty` — an absent reference → `Optional.empty()` (fail-closed input to the validator).
- `nullReferenceResolvesEmpty` — a null reference → `Optional.empty()` (defensive; the validator treats null/empty alike).

- [ ] **Step 2: Run test to verify it fails**

Run: `env -u TRADING_MODE ./mvnw -B -pl trading-app -am -Dtest=ManifestRightsResolverTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL.

- [ ] **Step 3: Implement `ManifestRightsResolver`**

Thin immutable lookup over the injected map. No window arithmetic (the validator owns the `[validFrom, validUntil)` check against the clock); no sentinel; no request access.

- [ ] **Step 4: Run test to verify it passes**

Run: the Task 2 Step 2 command. Expected: PASS.

---

### Task 3: Inject the resolver into the publication seam

**Files:**
- Modify: `trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1PublicationEvidence.java`
- Modify test: `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationIntegrationTest.java` (resolver fail-closed legs — see the Step 1 ruling)

**Interfaces:**
- Consumes: `Function<String, Optional<PublicationEvidence.Rights>>` (Task 2 `ManifestRightsResolver::resolve` in production; stubs in tests).
- Produces: `TpM1PublicationEvidence(DataSource source, DatabaseReadiness readiness, RevocationGate revocations, Path acquisitionRoot, Clock clock, Function<String, Optional<PublicationEvidence.Rights>> rightsResolver)` — the resolver is a required (requireNonNull) sixth parameter. `applyStaged` passes `rightsResolver` to `TimescaleSnapshotPublisher` in place of the inline lambda.

- [ ] **Step 1: Write the failing tests**

**Execution ruling:** a standalone `TpM1PublicationEvidenceResolverTest` is impractical — `applyStaged` needs a real TimescaleDB container and a STAGED dataset, i.e. the full harness `TpM1PublicationIntegrationTest` already owns. The resolver-injection legs therefore live there, driven through a seven-arg `collect()` overload that accepts a custom resolver:
- happy-path leg — already covered by `syntheticGenerationPublishesToPinnedPublishedState` (the synthetic stub resolver feeds the published rights reference/source/account).
- `unknownRightsReferenceFailsClosedWithoutPublication` — a resolver returning `Optional.empty()` → outcome category `PUBLICATION_INVALID`, no publication, staging + parity retained.
- `resolverFailureFailsClosedWithoutPublication` — a resolver that throws → `PUBLICATION_INVALID`, sanitized reason, no publication, no leak of the resolver failure.

(The window-mismatch leg is the validator's, already covered by `expiredRightsLookup`; Task 5 re-confirms it. Keep these legs to resolver-injection behavior.)

- [ ] **Step 2: Run test to verify it fails**

Run: `env -u TRADING_MODE ./mvnw -B -pl trading-app -am -Dtest=TpM1PublicationIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL (the seven-arg `collect()` / six-arg `TpM1PublicationEvidence` constructor absent).

- [ ] **Step 3: Modify `TpM1PublicationEvidence`**

Add the `rightsResolver` constructor parameter (requireNonNull, store as a field). In `applyStaged`, replace the inline `rightsLookup` lambda with the `rightsResolver` field when constructing `TimescaleSnapshotPublisher`. Delete the now-unused `RIGHTS_VALID_UNTIL` and `SOURCE` constants (verify by grep that nothing else references them). Update the class javadoc: the POC sentinel note becomes "the rights resolver is injected; the production composition supplies the authoritative manifest-backed resolver (SPEC-M1-LCG-001)." Do NOT touch `PublicationRequestValidator` (single enforcement point, reused unchanged).

- [ ] **Step 4: Run test to verify it passes**

Run: the Task 3 Step 2 command. Expected: PASS.

---

### Task 4: Production composition + synthetic test wiring

**Files:**
- Modify: `trading-app/src/main/java/com/melg/trading/app/TpM1AcquisitionConfiguration.java`
- Modify: `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationIntegrationTest.java`
- Modify: `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationWiringTest.java`
- Modify: `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionHostAggregateWiringTest.java`

**Interfaces:**
- Consumes: Task 1 `RightsManifestLoader`, Task 2 `ManifestRightsResolver`, Task 3 six-arg `TpM1PublicationEvidence`.
- Produces: writer-branch resolver wiring; a test stub resolver keeping the synthetic assertions green.

- [ ] **Step 1: Wire production composition**

In `TpM1AcquisitionConfiguration.tpM1AcquisitionHost` writer branch (`hostComposition != null && writerAccess != null`): read the manifest path from `environment.getProperty("trading.tp-m1.rights-manifest")`. Path present → `RightsManifestLoader.load(Path.of(path))` → `new ManifestRightsResolver(map)` → pass `resolver::resolve` to `new TpM1PublicationEvidence(...)`. Path absent → pass a fail-closed resolver (`reference -> Optional.empty()`). Keep the change surgical (one resolver expression + the constant key); no new bean, no composition-record change.

- [ ] **Step 2: Update synthetic/test construction sites to pass a stub resolver**

In each `new TpM1PublicationEvidence(...)` test site, add a stub resolver reproducing the previous self-consistent behavior the assertions depend on: `reference -> Optional.of(new PublicationEvidence.Rights(reference, "massive", TpM1SyntheticFixtures.ACCOUNT, <validFrom ≤ now>, <validUntil > now>))`. Use a realistic window (e.g. `NOW.minusSeconds(86_400)` → `NOW.plusSeconds(31_536_000)`), NOT the `9999-12-31` sentinel. This keeps `syntheticGenerationPublishesToPinnedPublishedState` (asserts `rightsSource()=="massive"`, `rightsAccount()==TpM1SyntheticFixtures.ACCOUNT`) and the wiring tests green. Where a test only exercises a pre-publication failure (parity/coverage → `PUBLICATION_INVALID` before rights), the stub still must be supplied (the constructor is now six-arg); its return value is not reached.

- [ ] **Step 3: Run the targeted wave suite**

Run: `env -u TRADING_MODE ./mvnw -B -pl trading-app -am -Dtest='TpM1PublicationIntegrationTest,TpM1PublicationWiringTest,TpM1AcquisitionHostAggregateWiringTest,RightsManifestLoaderTest,ManifestRightsResolverTest' -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: PASS (synthetic preservation + resolver fail-closed legs + loader).

---

### Task 5: Fail-closed legs + full verification

**Files:** (verification only; no new files unless a leg is missing)

- [ ] **Step 1: Confirm the fail-closed legs**

Confirm via the existing + new tests: unknown reference → no publication (Task 3); expired window → `MD_SNAPSHOT_INVALID` "rights evidence invalid" (the `expiredRightsLookup` leg in `TpM1PublicationIntegrationTest`, re-run); resolver throw → fail closed (Task 3). If any leg is uncovered, add it to the owning test in the same style.

- [ ] **Step 2: Format**

Run: `./mvnw spotless:apply` then `./mvnw spotless:check`. Expected: exit 0; re-verify any line citations after formatting.

- [ ] **Step 3: Full verify (landing gate)**

Run: `env -u TRADING_MODE ./mvnw -B -T 1C clean verify`
Expected: BUILD SUCCESS, 0 failures/errors/skips across all six modules (~11–12 min). This is the reserved full-checkpoint verify; it also confirms no writer-startup regression from the composition change.

---

### Task 6: Single landing commit

- [ ] **Step 1: Commit (the one and only commit)**

After Task 5 gates are green:

```bash
git checkout -b tp-m1-licensed-certified-generation-rights-resolver
git add trading-app/src/main/java/com/melg/trading/app/marketdata/RightsManifestLoader.java \
      trading-app/src/main/java/com/melg/trading/app/marketdata/ManifestRightsResolver.java \
      trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1PublicationEvidence.java \
      trading-app/src/main/java/com/melg/trading/app/TpM1AcquisitionConfiguration.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/RightsManifestLoaderTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/ManifestRightsResolverTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1SyntheticFixtures.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationIntegrationTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationWiringTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionHostAggregateWiringTest.java \
      docs/plans/2026-12-23-tp-m1-licensed-certified-generation-rights-resolver-implementation.md \
      specifications/Platform/TradingPlatform-M1-Licensed-Certified-Generation-UML-EARS-Specification-v0.1.md
git commit -m "feat(tp-m1): resolve TP-M1 publication rights through an authoritative resolver"
```

The body records: the spec (SPEC-M1-LCG-001) + plan paths; the OD-M1LCG-02 mechanism choice + rejected alternatives; that G2 stays PENDING (the licensed run is the gated Part 2 below); the reviewer verdict (if any). NO push. ff-merge to main only when asked.

---

## Coverage map (spec → task)

| Spec requirement | Task(s) | Note |
| --- | --- | --- |
| REQ-M1LCG-001 (authoritative resolver, real windows) | 1, 2, 3, 4 | Loader + resolver + seam injection + composition |
| REQ-M1LCG-002 (missing → fail closed) | 2, 5 | `unknownReferenceResolvesEmpty`; `unknownRightsReferenceFailsClosedWithoutPublication` |
| REQ-M1LCG-003 (window/scope mismatch → fail closed) | 3, 5 | Validator reused; `expiredRightsLookup` leg re-confirmed |
| REQ-M1LCG-004 (resolver failure → fail closed) | 3, 5 | `resolverFailureFailsClosedWithoutPublication` |
| REQ-M1LCG-005 (synthetic preserved via seam) | 4, 5 | Stub resolver wiring; `syntheticGenerationPublishesToPinnedPublishedState` green |
| REQ-M1LCG-006 (single enforcement point, no duplication) | 3 | Validator untouched; resolver does no window arithmetic |
| REQ-M1LCG-007 (Proposed manifest provenance) | 1 | `loadPinned` SHA-256 mirror; Proposed, not binding |
| REQ-M1LCG-010 / 011 (licensed run + G2 evidence) | — | **Gated Part 2 — NOT implemented here** (below) |
| BR-M1LCG-01..06, INV-M1LCG-01..02 | 1–5 | Enforced by the loader/resolver/seam + validator reuse |

## Gated Part 2 — Licensed run + G2 flip (RECORDED, NOT EXECUTED)

Mirroring the 2.7 evidence doc's "gated licensed follow-up — recorded, NOT executed": the licensed certified generation requires, in addition to this resolver:

1. **OD-M1LCG-01 ratified** (coverage route — owner: maintainer). The Nov 11–12 minutes are missing from the licensed Massive acquisition; a Massive-only full-window run still ends `MD_COVERAGE_UNRESOLVED`. The data-complete route runs through the Databento gap-fill, which per `BR-M1GAP-07`/`REQ-M1GAP-017` makes no G2-eligibility claim until gap-fill OD-1/OD-4 are ratified. **This plan assumes no route.**
2. **Full-window licensed acquisition** with warmup readiness extending to `2026-09-28` (task 2.3), under the authorized production host boundary.
3. **Per-run authorization** under the 2.2 pattern (env-file API key, one attempt, sanitized evidence) — no standing authorization.
4. The operator-maintained rights manifest (`data/licensed/`, gitignored) populated with the run's real rights reference + window.

Until then **G2 stays PENDING**. This resolver is the code prerequisite; it does not by itself flip G2 or authorize a run.

## Self-review

- **Spec coverage:** REQ-M1LCG-001..007 + BR/INV mapped to Tasks 1–5; REQ-010/011 explicitly deferred to gated Part 2 (not implementable now — operator-gated + OD-M1LCG-01 open). No orphan requirements.
- **Step scan:** each step is one action (write test / run / implement / verify); signatures + test names pinned; no step carries a transcript body.
- **Type consistency:** `RightsManifestLoader.load`/`loadPinned` → `Map<String, PublicationEvidence.Rights>`; `ManifestRightsResolver.resolve` → `Optional<PublicationEvidence.Rights>`; `TpM1PublicationEvidence` sixth param `Function<String, Optional<PublicationEvidence.Rights>>`; consistent across Tasks 1–4.
- **Review Focus:** all five failure modes pinned to a task + test (Review Focus list ↔ Tasks 1/3/4/5).
- **Proportion:** plan is proportional to the spec (one focused code gap); code bodies are signatures + assertions, not transcripts.