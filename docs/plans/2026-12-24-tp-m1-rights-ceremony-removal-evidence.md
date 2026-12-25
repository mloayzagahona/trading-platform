# TP-M1 Rights-Ceremony Removal — Implementation Evidence

Date: 2026-12-24 · Branch: `tp-m1-rights-ceremony-removal` · Baseline HEAD: `320045d` (unmoved; wave lands as one commit after operator approval)
Ruling record: [docs/plans/2026-12-24-tp-m1-rights-ceremony-removal-ruling.md](2026-12-24-tp-m1-rights-ceremony-removal-ruling.md) · Pipeline: spec-audit-plan · Execution ledger: `.superpowers/sdd/2026-12-24-tp-m1-rights-ceremony-removal-implementation/progress.md`

Status: implementation complete and verified (full gate GREEN twice: post-fix and post-edit). Landing commit pending operator approval. **G2 stays PENDING** — SPEC-M1-LCG-001 Part 2 (licensed run + G2 flip) is the sole surviving scope and has not been executed.

## 1. Ruling item → implementation map

| # | Ruling item (settled scope) | Implementation | Where proven |
|---|---|---|---|
| 1 | Manifest/resolver wiring retired | `ManifestRightsResolver`, `RightsManifestLoader` deleted (with their tests and `TpM1AcquisitionConfigurationTest`); `trading.tp-m1.rights-manifest` property consumption removed from `TpM1AcquisitionConfiguration`; nested strict-key validation rejects the now-unknown property | §2 git inventory; module verifies (§4) |
| 2 | Entitlement model retired | `EntitlementGate`/`EntitlementEvidence`/`EntitlementLookup` deleted (+`EntitlementGateTest`); replacement `OriginRevocationGate` keeps origin-authenticity and revocation enforcement (+`OriginRevocationGateTest`); gate sites migrated in `TpM1AcquisitionHost` (guard :134–135, `complete()` clause :214); `TpM1AcquisitionComposition` 10→9 components; banned-symbol grep across all Java modules = 0 hits | Ledger task-2 entry; §4 verifies |
| 3 | Rights-window fields out of digest/evidence/DB schema | Evidence era bumped v2→v3 at **both** prefix sites: `PublicationContentDigest.java:20` and `PublicationPayloads.java:14` (`"d4-snapshot-evidence/v3\n"`); `SnapshotJsonFields.nullableInstant` (:161) enables null-tolerant decode; `CsvTargetBindingVerifier` window comparisons removed; `V009__retire_snapshot_rights_windows.sql` drops `rights_valid_from`/`rights_valid_until` | Era constants grepped live; V009 header/DROP verified (ledger task-3) |
| 4 | Rights reduced to three components `(reference, source, account)` | `SnapshotMetadataCodec` switched (:110–111); codec/repository/integration assertions flipped (4+2 sites); psql on local DB confirms windows gone, `rights_reference`+`source`+`account` retained | Ledger task-3 local-DB smoke |
| 5 | Declared `rightsReference` survives as label hygiene | Non-blank declared reference still required and pinned (`TpM1PublicationWiringTest:295` `missingRightsReferenceDeclinesPublication`); harness `--rights-reference` kept as a required execute flag, recorded verbatim with no manifest parsing (Task 5 cleanup, §5) | Test pin; script `--help` output (§4.3) |
| 6 | Specs amended to match | SPEC-M1-LCG-001 Part 1 (REQ-M1LCG-001..007) retired in full, Part 2 sole surviving scope; SPEC-M1-PUB-001 amended to `(reference, source, account)` evidence components; supporting docs updated (local-db runbook, gap-fill spec, databento-rights) | `git status` M on `specifications/Platform/*LCG*`, `*PUB*`, `*Gap-Fill*`, `docs/plans/2026-12-21-tp-m1-local-db-runbook.md`, `docs/databento-rights.md` |

## 2. Retired and added surface (git inventory at wave close)

Deleted (9 Java files, unstaged `D`):

- `trading-app/.../app/marketdata/ManifestRightsResolver.java`
- `trading-app/.../app/marketdata/RightsManifestLoader.java`
- `trading-app/.../app/TpM1AcquisitionConfigurationTest.java`
- `trading-app/.../app/marketdata/ManifestRightsResolverTest.java`
- `trading-app/.../app/marketdata/RightsManifestLoaderTest.java`
- `trading-market-data/.../marketdata/governance/EntitlementEvidence.java`
- `trading-market-data/.../marketdata/governance/EntitlementGate.java`
- `trading-market-data/.../marketdata/governance/EntitlementLookup.java`
- `trading-market-data/.../marketdata/governance/EntitlementGateTest.java`

Added (untracked, part of the wave):

- `trading-market-data/.../marketdata/governance/OriginRevocationGate.java` (+ `OriginRevocationGateTest.java`)
- `trading-app/src/main/resources/db/marketdata/V009__retire_snapshot_rights_windows.sql`
- Plan, ruling record, this evidence doc, `scripts/market-data/tp_m1_g2_run.py` (cleaned in Task 5, §5)

Test-count reconciliation: 1092 (task-2 full gate, pre-retirement-completion) → **1057** (task-4 full gate). Delta fully attributed to the deleted resolver/entitlement suites and shrunk assertion surfaces, matching the plan's retire-list; a ±2 method-level bookkeeping slack is flagged for Step-7 scrutiny (ledger CONCLUSION).

## 3. V009 application path

**(a) Automated chain (authoritative).** Fresh Testcontainers databases apply migrations in order V006 (create) → V007 (wrap/decorate) → V009 (fixed internals), so the security-decorator topology is always correct there. Flyway reports "now at version v009" across six Testcontainers DBs (ledger task-3). Fixed V009 content: sha256 `1d14b4f4a704486838abf89a5a101e77fb2a9b63d264068e1b9a10ec7ff1c19f`; regeneration through the audited `gen_v009.py` exact-match/difflib path proved byte-identical (`REGEN_IDENTICAL`).

**(b) Local dev database (repaired).** The dev DB had lagged at V007 since Dec 21; readiness applied V008+V009 on 2026-12-24 (ledger task-3). Its first V009 application was the defective one (§6.2): it clobbered V007's public guard wrappers. After the fixed V009 landed, history-row deletion + re-migration alone did **not** self-heal (the fixed V009 never touches public names, and the poisoned bodies sit under a success=v009 row). Manual restoration re-applied V007's exact wrapper definitions via `V009-devdb-wrapper-restore.sql` (sha256 `0b6743ecae0209a53f63930374a9545ef1bd5c2547c502076404bf4e715e5a43`; V007:604–620 verbatim plus V007:170–180 forced `CREATE OR REPLACE` on the occupied assert function — documented deviation). Probes then returned `t|t|t|t|t`; readiness re-run exited 0 for reader+writer under `env -u TRADING_MODE` (log `task4-diag-devdb-repair.log`, 2026-12-24 ~20:18 ET).

## 4. Verification record

All Maven commands prefixed `env -u TRADING_MODE` (ambient leak quirk); `-pl` runs use `-am`; `clean` mandatory (JDT target pollution). Logs live in the SDD ledger directory.

### 4.1 Targeted revocation suite (post-fix)

2026-12-24 ~20:20 ET — module-targeted Surefire run of `com.melg.trading.app.marketdata.DatabaseRevocationAccessTest` (`-pl trading-app -am` fast-loop pattern per AGENTS.md):

```
Tests run: 9, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 22.98 s
BUILD SUCCESS
TARGETED_EXIT=0
```

Log: `task4-fix-targeted.log`.

### 4.2 Full gate (post-fix)

2026-12-24, BUILD SUCCESS 20:30:42 ET, wall clock 10:35 min — `env -u TRADING_MODE ./mvnw -B -T 1C clean verify`:

```
BUILD SUCCESS
VERIFY_EXIT=0
```

1057 tests, 0 failures / 0 errors / 0 skipped across six modules: trading-core 62, trading-strategies 34, trading-analysis 44, trading-backtesting 88, trading-market-data 356, trading-app 473. Spotless: 0 violations. Log: `task4-fix-fullgate.log`.

### 4.3 Harness-script verification (Task 5 cleanup)

2026-12-24, after the eight surgical edits to `scripts/market-data/tp_m1_g2_run.py` (§5):

- `python3 -m py_compile scripts/market-data/tp_m1_g2_run.py` → COMPILE_OK.
- `python3 scripts/market-data/tp_m1_g2_run.py --help` → HELP_EXIT=0; `--rights-reference RIGHTS_REFERENCE` listed ("operator-supplied rights reference label for this run (required with --execute; recorded verbatim as a declared label)"); no `--rights-manifest` option anywhere in usage or option list.
- Residual-token scan: zero code references to `rights_manifest`, `MANIFEST_KEYS`, `DEFAULT_RIGHTS_MANIFEST`, `gate_rights_window`, `parse_rights_manifest`, `_parse_utc`, `_unquote`, `V001-V008`; the only "manifest" mentions are the intentional retirement documentation in the docstring and the bookkeeping string.
- Script shrank 1018 → 923 lines; `import stat` retained (still used by the env-file owner-only check), `datetime`/`timezone` retained (record timestamps, interrupt handler).
- `./mvnw -B spotless:apply` → exit 0, no-op (zero Java files rewritten; wave edits since the green gate were Python/doc-only).

### 4.4 Post-edit final gate (after ALL Task-5 artifacts)

Ran after every Task-5 artifact existed (script cleanup, ledger entry, this document except these two result slots). Log timestamps span UTC midnight: started 2026-12-25T02:06:21Z (21:06:21 ET, Dec 24), ended 02:16:47Z (21:16:47 ET). Command: `env -u TRADING_MODE ./mvnw -B -T 1C clean verify`:

```
BUILD SUCCESS            (21:16:47 ET)
Total time:  10:24 min (Wall Clock)
VERIFY_EXIT=0
```

1057 tests, 0 failures / 0 errors / 0 skipped across six modules — same distribution as §4.2 (trading-core 62, trading-strategies 34, trading-analysis 44, trading-backtesting 88, trading-market-data 356, trading-app 473). `DatabaseRevocationAccessTest` clean in-gate (9/9, 18.77 s). Spotless, architecture checks, and the JaCoCo gate all passed (zero violations). Log: `task5-final-gate.log`. Zero Java delta exists between this gate and §4.2 — the intervening changes were Python and documentation only.

Offline-replay smoke (README "offline synthetic replay"): explicitly not part of the Task-5 acceptance criteria per the implementation plan. Supporting fact: the Task-5 delta contains no Java changes (harness script + docs only), and the Java surface was already proven by §4.2; the full §4.4 gate re-confirms it after doc edits.

## 5. G2 harness-script cleanup (Task 5)

`scripts/market-data/tp_m1_g2_run.py` (untracked wave artifact) had the rights-manifest ceremony removed:

Removed: `DEFAULT_RIGHTS_MANIFEST`, `MANIFEST_KEYS`, the section comment `# --- Rights manifest ...---`, `_unquote`, `parse_rights_manifest` (including its owner-only mode check), `_parse_utc`, `gate_rights_window` (validity-window gating), the `--rights-manifest` argparse option, the manifest path-resolution line in the main flow, and the window-gate call with its `gates_passed` bookkeeping entry.

Reworded: docstring governance bullet (manifest gate → declared-label semantics with the 2026-12-24 ruling cited); manual-follow-ups text ("rights_account equality with the manifest" → agreement with the declared `--rights-reference` label; "Flyway V001-V008" → V001-V009); the preflight harness-contract print (dropped the `f"...({manifest})"` interpolation — a latent NameError once `manifest` was deleted — and the stale "ten-argument" arity claim; replaced with the verified truth: canonical nine-component `TpM1AcquisitionComposition`, gap-fill needs `POC_UNLICENSED` and is rejected under STRICT by the host boundary (`'Gap-fill requires POC policy'`, verified at `TpM1AcquisitionHost.java:109`), the eight-argument strict form hardcodes STRICT).

Kept: `--rights-reference` with presence enforcement in the required-flags loop; the report line `- Rights reference: ...`; the record-dict `"rights_reference"` entry; the execute-phase flow (verified free of manifest references).

**Out-of-wave finding (flagged, not fixed):** the gitignored reference draft `data/licensed/runs/harness/LicensedG2Run.java` still references deleted classes — `RightsManifestLoader.load` (:174), `ManifestRightsResolver` (:190), the `--rights-manifest` option plumbing (:64, :109, :276). It cannot compile against the post-wave tree. It must be rewritten (wiring `OriginRevocationGate` and the canonical composition per the script's updated contract print) before any licensed G2 attempt. Left untouched: it lives outside the repository tree and outside the approved Task-5 edit scope.

## 6. Known deviations

**6.1 D1 — unplanned `ResearchReplayParity` edit site.** `ResearchReplayParity.java` (NOT in the plan's file list) carried the identical cross-side window comparison; post-V009 it false-conflicted (`MD_PARITY_MISMATCH` "identity rights" in 2/5 parity tests). The two window conjuncts were dropped per the decision rule's spirit, keeping reference/source/account. Blast radius verified: sole consumer `ResearchReplayParityTest`; no negative test pins a windows-only mismatch. Cost if wrong: research-replay parity would silently tolerate real window drift — but windows no longer exist post-V009, so nothing remains to tolerate. Maintainer-accepted during Task 3; flagged for Step-7 review.

**6.2 V009 decorator clobber — detected, root-caused, fixed.** The first harvested gate run came back RED (log `task4-verify.log`, orphaned background build) with two deterministic failures in `DatabaseRevocationAccessTest` (MD006 expected, MD003 received on guarded `publish_snapshot(NULL evidence)`; `pinned.find` threw nothing post-suspension), reproduced ×2 including an isolated clean re-run (`task4-diag-revocation.log`, DIAG_EXIT=1). Root cause: the original V009 `CREATE OR REPLACE`d the three PUBLIC names, clobbering V007's guard wrappers and breaking the assert chain (revocation bypass on publish/readback/bars/metadata paths). Fix (operator-authorized inline): retarget V009 to the internal objects — `publish_snapshot_unguarded(text,uuid,uuid,jsonb)` and `snapshot_assert_integrity(uuid)` — keeping V007's wrappers and GRANT/REVOKE posture intact; `snapshot_metadata` remained a direct replacement with its intentional `PERFORM market_data.snapshot_assert_published` hook resolving to the repaired chain. Regeneration proven byte-identical. Dev-DB repair as described in §3(b), including the forced `CREATE OR REPLACE` on the occupied assert-function name (documented deviation in `V009-devdb-wrapper-restore.sql`). Package-level probe clean (`task4-diag-package.log`, PACKAGE_EXIT=0).

**6.3 Plan pointer correction.** The plan's Task-2 note located `missingRightsReferenceDeclinesPublication` in `TpM1PublicationIntegrationTest` (":300"); it actually lives in `TpM1PublicationWiringTest:295` (HEAD :300). The survival pin is intact; recorded so the Step-7 review is not misled by the plan text.

## 7. Scope boundaries honored

- Capture-side `MarketDataMetadata.Rights` and the CSV ingestion family: intentionally retained (outside the ruling's settled scope per the plan).
- Migrations V001–V008: pristine; V009 is the directory's only new file (git-verified in ledger task-3).
- Historical planning docs: untouched.
- `index.html`: not part of the wave; deliberately left untracked and flagged at landing.

## Artifact index

| Artifact | Path | sha256 / result |
|---|---|---|
| Fixed V009 migration | `trading-app/src/main/resources/db/marketdata/V009__retire_snapshot_rights_windows.sql` | `1d14b4f4a704486838abf89a5a101e77fb2a9b63d264068e1b9a10ec7ff1c19f` |
| Dev-DB wrapper restore | `.superpowers/sdd/.../V009-devdb-wrapper-restore.sql` | `0b6743ecae0209a53f63930374a9545ef1bd5c2547c502076404bf4e715e5a43` |
| Pre-fix V009 backup | `.superpowers/sdd/.../V009.prefix-backup.sql` | `91c36b2a…` (539 lines, pre-fix) |
| Red orphan gate | `.superpowers/sdd/.../task4-verify.log` | VERIFY_EXIT=1 (superseded by §4.2) |
| Revocation repro | `.superpowers/sdd/.../task4-diag-revocation.log` | DIAG_EXIT=1 |
| Package probe | `.superpowers/sdd/.../task4-diag-package.log` | PACKAGE_EXIT=0 |
| Dev-DB repair | `.superpowers/sdd/.../task4-diag-devdb-repair.log` | READINESS_RERUN_EXIT=0 |
| Targeted suite | `.superpowers/sdd/.../task4-fix-targeted.log` | 9/9, TARGETED_EXIT=0 |
| Full gate (post-fix) | `.superpowers/sdd/.../task4-fix-fullgate.log` | VERIFY_EXIT=0, 1057 tests 0F/0E/0S |
| Full gate (post-edit) | `.superpowers/sdd/.../task5-final-gate.log` | VERIFY_EXIT=0; BUILD SUCCESS 21:16:47 ET; wall 10:24; 1057 tests 0F/0E/0S |

## Next steps

1. Landing: single `feat(tp-m1)!:` commit with the BREAKING CHANGE footer drafted in the implementation plan (:357+), explicit-path staging (`git add -A` never), `index.html` excluded and flagged, report hash recorded. Awaiting operator approval.
2. Step-7 independent code review (dispatch override: fresh-context subagents; reviewers never commit).
3. Push only when explicitly asked.
