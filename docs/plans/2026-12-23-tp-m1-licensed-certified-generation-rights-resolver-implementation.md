# TP-M1 Licensed Certified Generation — Authoritative Rights Resolver Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task (Senior Developer role per spec-audit-plan Step 6). Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the self-consistent POC rights lambda in the TP-M1 publication seam with an authoritative rights resolver that returns real validity windows from an operator-maintained rights manifest. This closes the only code gap EP-M1PUB-01 names on the way to the G2 certified generation. Part 2 (the licensed run and G2 flip) is gated and not executed here; G2 stays PENDING.

**Architecture:** The change adds a thin `ManifestRightsResolver` (trading-app), backed by a YAML rights manifest that mirrors the pinned-calendar loader provenance pattern (U2), and injects it into `TpM1PublicationEvidence` as a `Function<String, Optional<PublicationEvidence.Rights>>` seam. Production composition (`TpM1AcquisitionConfiguration` writer branch) supplies it; synthetic/test paths inject a stub. `PublicationRequestValidator` remains the single window/scope enforcement point and is NOT modified.

**Tech Stack:** Java 25, Maven wrapper, Jackson 3 YAML (`tools.jackson.dataformat.yaml.YAMLMapper`, as `CalendarLoader`/`InstrumentMetadataLoader` use), JUnit 5, TimescaleDB (testcontainers), Spring (composition only).

**Spec:** `specifications/Platform/TradingPlatform-M1-Licensed-Certified-Generation-UML-EARS-Specification-v0.1.md` (SPEC-M1-LCG-001 v0.1, codebase-audited). The plan argues from the spec; requirement IDs below are the spec's.

**Evidence:** [2026-12-23 rights resolver evidence](2026-12-23-tp-m1-licensed-certified-generation-rights-resolver-evidence.md) (verification, review, landing, and gated residual scope).

## Global Constraints

- **Exactly one commit for the change.** Before committing, the Maven tests must pass and the code must be formatted first (`./mvnw spotless:apply`). Tasks below are TDD cycles with NO per-task commits; the single landing commit is Task 6. (Operator directive, verbatim: "only 1 commit, but mvn tests have passed, code formatted first".)
- **Non-negotiables (operator, verbatim):** think before coding, simplicity first, surgical changes, TDD first (goal oriented execution).
- Run Maven from the repo root with `env -u TRADING_MODE` (a stray harness env var breaks trading-app Spring tests).
- Google Java Format via `./mvnw spotless:apply`.
- Module boundaries (ADR-0001/ADR-0003): trading-core stays JDK-only and gains NO new contract; the resolver is a functional seam (`Function`), not an ADR-0003 SPI; all new code lives in `trading-app`.
- Fail closed at every ambiguous rights state; `PublicationRequestValidator` is the single enforcement point and is NOT modified or duplicated.
- The synthetic path is preserved: `TpM1PublicationIntegrationTest.syntheticGenerationPublishesToPinnedPublishedState` and the other 2.7 pins stay green.
- No licensed network run; no git push (feature branch only; ff-merge to main when asked).
- Conventional Commits message (AGENTS.md): `feat(tp-m1): <imperative description>`.

## Review Focus

The five failure modes most likely to affect implementation, each with the input that triggers it and the task that owns it:

1. **Unknown / unresolvable rights reference** must fail closed ("rights evidence missing") and publish nothing — never fall back to a permissive window. → Task 2 (resolver) + Task 3 (seam) + Task 5 (integration negative case).
2. **Expired or not-yet-valid window** must fail closed ("rights evidence invalid") via the existing validator window check. → Task 5 (reuse `expiredRightsLookup` and add the not-yet-valid case).
3. **Resolver failure (throws)** must fail closed ("rights evidence unavailable"). → Task 3 + Task 5.
4. **Manifest misconfiguration** (unreadable / malformed; digest mismatch when `loadPinned` is used) must surface loudly when configured, and the unconfigured writer path must fail closed — never silently permissive. → Task 1 (loader) + Task 4 (composition).
5. **Synthetic preservation** — replacing the lambda must not break `syntheticGenerationPublishesToPinnedPublishedState` (asserts `rightsSource()=="massive"`, `rightsAccount()==synthetic`). → Task 4 (test wiring) + Task 5 (green run).

## File Structure

**Create:**
- `trading-app/src/main/java/com/melg/trading/app/marketdata/RightsManifestLoader.java` — loads + validates the YAML rights manifest into a reference-keyed map. Mirrors `CalendarLoader` (strict YAMLMapper, fail-loud on unreadable/malformed).
- `trading-app/src/main/java/com/melg/trading/app/marketdata/ManifestRightsResolver.java` — the authoritative resolver: `resolve(reference)` → the manifest entry's `Rights` (real windows), or `Optional.empty()` when unknown.
- `trading-app/src/test/java/com/melg/trading/app/marketdata/RightsManifestLoaderTest.java`
- `trading-app/src/test/java/com/melg/trading/app/marketdata/ManifestRightsResolverTest.java`
- `trading-app/src/test/java/com/melg/trading/app/TpM1AcquisitionConfigurationTest.java` — composition path tests (unset/blank fail closed, valid manifest resolves, missing/malformed manifest fails loudly with sanitized cause).

**Modify:**
- `trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1PublicationEvidence.java` — add the injected resolver constructor parameter; use it in `applyStaged`; delete the self-consistent lambda + the `RIGHTS_VALID_UNTIL`/`SOURCE` constants.
- `trading-app/src/main/java/com/melg/trading/app/TpM1AcquisitionConfiguration.java` — writer branch builds the authoritative resolver from the manifest path (read from `Environment`) and passes it to `TpM1PublicationEvidence`.
- `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1SyntheticFixtures.java` — adds the `syntheticRightsResolver(request)` helper the synthetic paths inject (a real-window stub preserving the pre-resolver assertions).
- `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationIntegrationTest.java` — `collect()` gains a seven-arg overload; every `new TpM1PublicationEvidence(...)` site passes a stub resolver, and the resolver fail-closed cases (`unknownRightsReferenceFailsClosedWithoutPublication`, `resolverFailureFailsClosedWithoutPublication`) live here.
- `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationWiringTest.java` — stub resolver at the :409 construction site.
- `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionHostAggregateWiringTest.java` — stub resolver at the :309 construction site.
- `trading-app/src/test/java/com/melg/trading/app/P6StrictConfigurationTest.java` — pins strict-config acceptance of `trading.tp-m1.rights-manifest` and rejection of unknown nested `trading.tp-m1.*` fields.
- `trading-app/src/main/java/com/melg/trading/app/TradingApplication.java` — validates nested `trading.tp-m1` keys before refresh.
- `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionCompositionTest.java` — pins writer-context manifest loading and loud failure on a malformed manifest.
- `trading-app/pom.xml` — direct Jackson databind/YAML dependencies for the manifest loader (matching `trading-market-data`).
- `docs/plans/2026-12-21-tp-m1-local-db-runbook.md` — operator section for the TP-M1 writer rights manifest.

**Not modified:** `PublicationRequestValidator`, `TimescaleSnapshotPublisher`, `PublicationEvidence` (trading-core), `SnapshotComposition`, `SnapshotProfileConfiguration` (D4 path, out of scope), the Databento gap-fill, TP-M1.5.

## Design decision (OD-M1LCG-02) — authoritative rights source

**Chosen:** an operator-maintained YAML rights manifest under gitignored `data/licensed/` (confirmed gitignored, `.gitignore:2`), loaded by `RightsManifestLoader` mirroring `CalendarLoader`/`InstrumentMetadataLoader` (Jackson 3 `YAMLMapper` + `FAIL_ON_UNKNOWN_PROPERTIES`). `RightsManifestLoader.loadPinned` exists for SHA-256 provenance (REQ-M1LCG-007, Proposed — not binding and not wired in composition). The resolver is a thin reference→Rights lookup.

**Why:** it mirrors the established calendar U2 provenance pattern (operator-maintained, gitignored; digest pinning remains Proposed and not wired), keeps the publish path free of network calls, and is isolated enough that the B3/EP-03 removal task (the licensing/acquisition concept removal direction) can replace it without rework.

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

**Composition behavior (pinned):** the writer branch reads the manifest path from `Environment` (property key `trading.tp-m1.rights-manifest`). Path set → load (loud failure on unreadable or malformed manifest — a misconfiguration must surface; digest pinning is not wired here, per REQ-M1LCG-007 Proposed); the manifest is loaded once when the writer host bean is constructed, so edits require a process restart. Path unset → a fail-closed resolver (`reference -> Optional.empty()`) so the app still starts but publication fails closed; the licensed run cannot proceed without a manifest. (Prefer fail-closed over hard startup failure to avoid breaking non-licensed writer startup; the full suite in Task 5 confirms no startup regression.)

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
- `loadsValidManifestIntoReferenceKeyedRights` — a two-entry manifest loads to a map of size 2; each value is a `Rights` with the manifest's source/account/validFrom/validUntil; keys are the references.
- `rejectsMissingFile` — a missing/unreadable path throws (fail-loud, mirroring `CalendarLoader.load`).
- `rejectsEmptyRightsListAndEmptyDocument` — an empty `rights` list or an empty document throws rather than loading as an empty map.
- `rejectsMissingRequiredFields` — an entry missing reference, source, account, validFrom, or validUntil throws.
- `rejectsMalformedYamlSyntax` — invalid YAML syntax throws.
- `rejectsUnknownProperties` and `rejectsUnknownPropertyInsideEntry` — unknown properties at root or entry level throw (`FAIL_ON_UNKNOWN_PROPERTIES`).
- `rejectsInvertedAndZeroWidthWindow` — `validUntil` not after `validFrom` throws.
- `loadPinnedRejectsDigestMismatch` — `loadPinned` with a wrong digest throws "digest mismatch"; `loadPinnedAcceptsMatchingDigest` covers the correct SHA-256.
- `loadPinnedRejectsInvalidDigestFormat` — `loadPinned` rejects a null or non-64-hex digest.
- `loadPinnedRejectsMissingFile` and `loadPinnedRejectsMalformedContentWithMatchingDigest` — `loadPinned` wraps a missing file or malformed manifest content in the sanitized loader exception.
- `sanitizesSentinelsFromDiagnostics` — failure diagnostics omit manifest content (sentinel text) and account values.

- [ ] **Step 2: Run test to verify it fails**

Run: `env -u TRADING_MODE ./mvnw -B -pl trading-app -am -Dtest=RightsManifestLoaderTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL (class does not compile / methods absent).

- [ ] **Step 3: Implement `RightsManifestLoader`**

Mirror `CalendarLoader` (`trading-market-data/src/main/java/com/melg/trading/marketdata/calendar/CalendarLoader.java`): static `YAMLMapper` with `FAIL_ON_UNKNOWN_PROPERTIES`; `load(Path)` reads bytes + parses; reject unreadable files and malformed documents (missing `rights` list, entry missing reference/source/account/validFrom/validUntil, unparseable instants, inverted or zero-width windows — `validUntil` must be after `validFrom`); build `Map<String, PublicationEvidence.Rights>` keyed by reference. `loadPinned(Path, String)` verifies SHA-256 (hex) before parsing, mirroring `CalendarLoader.loadPinned`; validate and normalize the expected SHA-256 hex digest (reject non-64-hex or null; trim and compare lowercase), and wrap unreadable files in the sanitized loader exception. Throw a clear sanitized exception on every failure, with no manifest content or account value in the message.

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
- Modify test: `trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationIntegrationTest.java` (resolver fail-closed cases — see the Step 1 ruling)

**Interfaces:**
- Consumes: `Function<String, Optional<PublicationEvidence.Rights>>` (Task 2 `ManifestRightsResolver::resolve` in production; stubs in tests).
- Produces: `TpM1PublicationEvidence(DataSource source, DatabaseReadiness readiness, RevocationGate revocations, Path acquisitionRoot, Clock clock, Function<String, Optional<PublicationEvidence.Rights>> rightsResolver)` — the resolver is a required (requireNonNull) sixth parameter. `applyStaged` passes `rightsResolver` to `TimescaleSnapshotPublisher` in place of the inline lambda.

- [ ] **Step 1: Write the failing tests**

**Execution ruling:** a standalone `TpM1PublicationEvidenceResolverTest` is impractical — `applyStaged` needs a real TimescaleDB container and a STAGED dataset, that is, the full harness `TpM1PublicationIntegrationTest` already owns. The resolver-injection cases therefore live there, driven through a seven-arg `collect()` overload that accepts a custom resolver:
- happy-path case — already covered by `syntheticGenerationPublishesToPinnedPublishedState` (the synthetic stub resolver feeds the published rights reference/source/account).
- `unknownRightsReferenceFailsClosedWithoutPublication` — a resolver returning `Optional.empty()` → outcome category `PUBLICATION_INVALID`, no publication, staging + parity retained.
- `resolverFailureFailsClosedWithoutPublication` — a resolver that throws → `PUBLICATION_INVALID`, sanitized reason, no publication, no leak of the resolver failure.

(The window-mismatch cases are the validator's; Task 5 adds publisher-level expired, not-yet-valid, and throwing-resolver cases and a manifest-backed expired host case.)

- [ ] **Step 2: Run test to verify it fails**

Run: `env -u TRADING_MODE ./mvnw -B -pl trading-app -am -Dtest=TpM1PublicationIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL (the seven-arg `collect()` / six-arg `TpM1PublicationEvidence` constructor absent).

- [ ] **Step 3: Modify `TpM1PublicationEvidence`**

Add the `rightsResolver` constructor parameter (requireNonNull, store as a field).
- In `applyStaged`, replace the inline `rightsLookup` lambda with the `rightsResolver` field when constructing `TimescaleSnapshotPublisher`.
- Delete the now-unused `RIGHTS_VALID_UNTIL` and `SOURCE` constants (verify by grep that nothing else references them).
- Update the class javadoc: the POC sentinel note becomes "the rights resolver is injected; the production composition supplies the authoritative manifest-backed resolver (SPEC-M1-LCG-001)."
- Do NOT touch `PublicationRequestValidator` (single enforcement point, reused unchanged).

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

In `TpM1AcquisitionConfiguration.tpM1AcquisitionHost` writer branch (`hostComposition != null && writerAccess != null`): follow the Design decision's composition behavior (property key `trading.tp-m1.rights-manifest`). `RightsManifestLoader.load(Path.of(path))` → `new ManifestRightsResolver(map)` → pass `resolver::resolve` to `new TpM1PublicationEvidence(...)`; when the path is absent, pass a fail-closed resolver (`reference -> Optional.empty()`). Keep the change surgical (one resolver expression + the constant key); no new bean, no composition-record change.

- [ ] **Step 2: Update synthetic/test construction sites to pass a stub resolver**

In each `new TpM1PublicationEvidence(...)` test site, add a stub resolver reproducing the previous self-consistent behavior the assertions depend on:
- Stub shape: `reference -> Optional.of(new PublicationEvidence.Rights(reference, "massive", TpM1SyntheticFixtures.ACCOUNT, <validFrom ≤ now>, <validUntil > now>))`.
- Use a long window that outlives the database `now()` used by V006, for example `NOW.minusSeconds(86_400)` → `NOW.plus(Duration.ofDays(36_500))` (not a near-future fixed expiry), NOT the `9999-12-31` sentinel.
- This keeps `syntheticGenerationPublishesToPinnedPublishedState` (asserts `rightsSource()=="massive"`, `rightsAccount()==TpM1SyntheticFixtures.ACCOUNT`) and the wiring tests green.
- Where a test only exercises a pre-publication failure (parity/coverage → `PUBLICATION_INVALID` before rights), the stub still must be supplied (the constructor is now six-arg); its return value is not reached.

- [ ] **Step 3: Run the targeted wave suite**

Run: `env -u TRADING_MODE ./mvnw -B -pl trading-app -am -Dtest='TpM1PublicationIntegrationTest,TpM1PublicationWiringTest,TpM1AcquisitionHostAggregateWiringTest,RightsManifestLoaderTest,ManifestRightsResolverTest' -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: PASS (synthetic preservation + resolver fail-closed cases + loader).

---

### Task 5: Fail-closed cases + full verification

**Files:** (verification only; no new files unless a case is missing)

- [ ] **Step 1: Confirm the fail-closed cases**

Confirm via the existing + new tests:
- unknown reference → no publication (host `unknownRightsReferenceFailsClosedWithoutPublication`; publisher-level `incompleteEvidenceRejectsBeforeTransaction`).
- expired and not-yet-valid windows → `rights evidence invalid` (publisher-level `expiredRightsLookup` and `notYetValidRightsLookup`; host manifest-backed `manifestBackedExpiredRightsFailsClosedWithoutPublication`).
- throwing resolver → `rights evidence unavailable` (publisher-level `throwingRightsLookup`; host `resolverFailureFailsClosedWithoutPublication`).

Note exact validator reasons are pinned at publisher level, while the TP-M1 host seam surfaces `PUBLICATION_INVALID` with the sanitized reason. If any case is uncovered, add it to the owning test in the same style.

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
git add trading-app/pom.xml \
      trading-app/src/main/java/com/melg/trading/app/TradingApplication.java \
      trading-app/src/main/java/com/melg/trading/app/TradingProperties.java \
      trading-app/src/main/java/com/melg/trading/app/marketdata/RightsManifestLoader.java \
      trading-app/src/main/java/com/melg/trading/app/marketdata/ManifestRightsResolver.java \
      trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1PublicationEvidence.java \
      trading-app/src/main/java/com/melg/trading/app/TpM1AcquisitionConfiguration.java \
      trading-app/src/test/java/com/melg/trading/app/TpM1AcquisitionConfigurationTest.java \
      trading-app/src/test/java/com/melg/trading/app/P6StrictConfigurationTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/RightsManifestLoaderTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/ManifestRightsResolverTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1SyntheticFixtures.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationIntegrationTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1PublicationWiringTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionHostAggregateWiringTest.java \
      trading-app/src/test/java/com/melg/trading/app/marketdata/TpM1AcquisitionCompositionTest.java \
      docs/plans/2026-12-21-tp-m1-local-db-runbook.md \
      docs/plans/2026-12-23-tp-m1-licensed-certified-generation-rights-resolver-implementation.md \
      specifications/Platform/TradingPlatform-M1-Licensed-Certified-Generation-UML-EARS-Specification-v0.1.md
git commit -m "feat(tp-m1): resolve TP-M1 publication rights through an authoritative resolver"
```

The body records: the spec (SPEC-M1-LCG-001) + plan paths; the OD-M1LCG-02 mechanism choice + rejected alternatives; that G2 stays PENDING (the licensed run is the gated Part 2 below); the reviewer verdict (if any). NO push. ff-merge to main only when asked.

---

## Coverage map (spec → task)

| Spec requirement | Task(s) | Note |
| --- | --- | --- |
| REQ-M1LCG-001 (authoritative resolver, real windows) | 1, 2, 3, 4 | Loader + resolver + seam injection + composition; `manifestBackedValidRightsPublishesToPinnedPublishedState` + writer-context tests |
| REQ-M1LCG-002 (missing → fail closed) | 2, 5 | `unknownReferenceResolvesEmpty`; `unknownRightsReferenceFailsClosedWithoutPublication` |
| REQ-M1LCG-003 (window/scope mismatch → fail closed) | 3, 5 | Validator reused; `expiredRightsLookup` and `notYetValidRightsLookup` re-confirmed; `manifestBackedExpiredRightsFailsClosedWithoutPublication` |
| REQ-M1LCG-004 (resolver failure → fail closed) | 3, 5 | `resolverFailureFailsClosedWithoutPublication`; publisher-level `throwingRightsLookup` |
| REQ-M1LCG-005 (synthetic preserved via seam) | 4, 5 | Stub resolver wiring; `syntheticGenerationPublishesToPinnedPublishedState` green |
| REQ-M1LCG-006 (single enforcement point, no duplication) | 3 | Validator untouched; resolver does no window arithmetic |
| REQ-M1LCG-007 (Proposed manifest provenance) | 1 | `loadPinned` SHA-256 mirror; Proposed, not binding; not wired in composition |
| REQ-M1LCG-010 / 011 (licensed run + G2 evidence) | — | **Gated Part 2 — NOT implemented here** (below) |
| BR-M1LCG-01..06, INV-M1LCG-01..02 | 1–5 | Enforced by the loader/resolver/seam + validator reuse |

## Gated Part 2 — Licensed run + G2 flip (RECORDED, NOT EXECUTED)

Mirroring the 2.7 evidence doc's "gated licensed follow-up — recorded, NOT executed": the licensed certified generation requires, in addition to this resolver:

1. **OD-M1LCG-01 ratified** (coverage route — owner: maintainer). The Nov 11–12 minutes are missing from the licensed Massive acquisition; a Massive-only full-window run still ends `MD_COVERAGE_UNRESOLVED`. The data-complete route runs through the Databento gap-fill, which per `BR-M1GAP-07`/`REQ-M1GAP-017` made no G2-eligibility claim until gap-fill OD-4 is ratified (**update 2026-12-24:** OD-1 and OD-4 both ratified 2026-12-24). **This plan assumed no route; the maintainer ratified 2026-12-23 — route (a): certified generation = gap-fill-merged mixed-source dataset; the `BR-M1LCG-04` precondition completed 2026-12-24 (gap-fill OD-1 and OD-4 ratified), so G2 now awaits only the executed operator-gated licensed run.**
2. **Full-window licensed acquisition** with warmup readiness extending to `2026-09-28` (task 2.3), under the authorized production host boundary.
3. **Per-run authorization** under the 2.2 pattern (env-file API key, one attempt, sanitized evidence) — no standing authorization.
4. The operator-maintained rights manifest (`data/licensed/`, gitignored) populated with the run's real rights reference + window.

Until then **G2 stays PENDING**. This resolver is the code prerequisite; it does not by itself flip G2 or authorize a run.

## Self-review

- **Spec coverage:** REQ-M1LCG-001..007 + BR/INV mapped to Tasks 1–5; REQ-010/011 explicitly deferred to gated Part 2 (not implementable now — operator-gated; OD-M1LCG-01 since ratified 2026-12-23 route (a), but the Part 2 run is still not executed). No orphan requirements.
- **Step scan:** each step is one action (write test / run / implement / verify); signatures + test names pinned; no step carries a transcript body.
- **Type consistency:** `RightsManifestLoader.load`/`loadPinned` → `Map<String, PublicationEvidence.Rights>`; `ManifestRightsResolver.resolve` → `Optional<PublicationEvidence.Rights>`; `TpM1PublicationEvidence` sixth param `Function<String, Optional<PublicationEvidence.Rights>>`; consistent across Tasks 1–4.
- **Review Focus:** all five failure modes pinned to a task + test (Review Focus list ↔ Tasks 1/3/4/5).
- **Proportion:** plan is proportional to the spec (one focused code gap); code bodies are signatures + assertions, not transcripts.