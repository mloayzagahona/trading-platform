# MNQ/MES Two-Day Licensed Replay Evaluation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Evaluate both enabled POC strategy profiles together on licensed one-minute `MNQ` and `MES` data for the full CME sessions `2026-12-15` and `2026-12-16`, after an explicit acceptance gate for warm-up trading, with reproducible isolated `BACKTEST` runs and local-only observational evidence.

**Architecture:** A blocking gate records written acceptance that warm-up bars are eligible for trading; then a verified packaged JAR and a throwaway local validator inspect the strict licensed CSV/YAML inputs and derive the exact warm-up start from the supplied calendar. Each contract runs twice in fresh network-disabled JVMs over the same validated full-range window with both profiles enabled; artifacts and hashes must match before a local summary is written. No runtime/spec code changes and no network or broker access are part of this plan.

**Tech Stack:** Java 25, Maven wrapper, Spring Boot packaged `trading-app` JAR, Linux `unshare` user/network namespaces, Python 3 standard library, `jq`/shell, licensed local CSV/YAML inputs.

**Spec:** [POC Specification v0.1](../../../specifications/TradingPlatform-POC-Specification-v0.1.md), [P4 Replay/Risk/Simulator/Reporting EARS](../../../specifications/TradingPlatform-POC-P4-Replay-Risk-Simulator-Reporting-EARS-Specification.md), [P5 JadeCap Combined Evaluation EARS](../../../specifications/TradingPlatform-POC-P5-JadeCap-Combined-Evaluation-EARS-Specification.md), [Replay and New York Time ADR](../../../architecture/adr/0002-replay-and-new-york-time.md), and [P6 provenance conventions](../../../docs/p6-evaluation.md).

## Global Constraints

- Local `BACKTEST`-only POC: no broker connectivity, paper/live trading, external services, data downloads, or network access. Do not modify runtime, strategy, or specification code for this evaluation; runtime/spec changes require separate approval.
- Process only user-supplied licensed files under `data/licensed/`. Never fetch external market data. Never commit, copy into tracked paths, or print licensed values/artifacts outside local gitignored locations. Use `umask 077` for all created files/directories.
- Required licensed layout: shared `data/licensed/instruments.yaml`, shared `data/licensed/calendar.yaml`, and per-contract `data/licensed/MNQ/bars.csv` and `data/licensed/MES/bars.csv`. CSV has no contract column; the user-attested path-to-contract mapping must identify the exact contract in `instruments.yaml` (for example `MNQZ6` and `MESZ6`), never generic `MNQ`/`MES`, and must not be guessed.
- Universe and scope: Micro E-mini Nasdaq-100 (`MNQ`) and Micro E-mini S&P 500 (`MES`), target sessions `2026-12-15` and `2026-12-16`, each `18:00` ET prior day through `17:00` ET. Target run window is `2026-12-14T18:00:00-05:00` (`2026-12-14T23:00:00Z`) through `2026-12-16T17:00:00-05:00` (`2026-12-16T22:00:00Z`).
- Warm-up requirement: provide at least 20 completed daily sessions before target start. Planning candidate start is `2026-11-12T18:00:00-05:00` (`2026-11-12T23:00:00Z`); the exact start must be derived and validated from supplied `calendar.yaml`, including holidays, early closes, breaks, and explicit offsets.
- Blocking warm-up limitation: the packaged runtime has no evaluation-start boundary or warm-up-only mode. Starting early enough for warm-up replays and can trade all warm-up bars, affecting `backtest-results.json`, positions, equity, and all nine artifacts. No licensed input may be read or processed, and no JVM run may start, without written acceptance of this limitation; otherwise stop and pursue separately approved runtime/spec work.
- Combined profiles per contract: `--trading.strategies.enabled-profile-ids=TTFM_2027_POC_FIXED_H4_M15,JADECAP_POC_H1_M5`, JadeCap `--trading.strategies.jadecap.location-lookback=12`, and `--trading.market-data.timeframes=1m,5m,15m,1h,4h,1d`.
- Fixed backtesting values: `--trading.mode=BACKTEST`, `--trading.backtesting.initial-capital=10000.00`, `--trading.backtesting.quantity=1`, `--trading.backtesting.max-positions-per-instrument=1`, `--trading.backtesting.max-pending-entries-per-instrument=1`, `--trading.backtesting.fee-per-contract-per-side=0.40`, `--trading.backtesting.slippage-ticks-per-market-or-stop-fill=1`, `--trading.backtesting.spread-ticks=1`, `--trading.backtesting.price-reference=TRADE_PRICE_PROXY`, `--trading.backtesting.ambiguous-exit-policy=STOP_FIRST`, `--trading.backtesting.limit-fill-policy=STRICT_TRADE_THROUGH`, `--trading.backtesting.end-of-data-policy=MARK_OPEN_AND_FLAG`, `--trading.backtesting.conflict-policy=REJECT_OPPOSING`. Do not set `max-risk-per-trade` or add unknown keys.
- Determinism and isolation: verify a clean tracked tree, record `HEAD`, JAR SHA-256, Java/Maven versions; execute each contract twice in fresh JVMs with separate results parents and `env -i HOME="$HOME" PATH="$PATH" TZ=UTC LANG=C.UTF-8 LC_ALL=C.UTF-8` inside `unshare --user --map-current-user --net --`; fail closed if isolation is unavailable. Never reuse a results directory from a previous run.
- Evidence integrity: every run must exit `0`, publish exactly the nine P4 artifacts (`run-manifest.json`, `signals.csv`, `rejected-signals.csv`, `orders.csv`, `fills.csv`, `trades.csv`, `equity-curve.csv`, `events.jsonl`, `backtest-results.json`) in one `run-0001`, and match its paired run in `canonicalHash` and byte-identical nine artifacts. Report full-range packaged metrics; target-only metrics are unavailable without a separately approved boundary, and post-hoc filtering is not a target-only backtest. Licensed results are observational only, not historical/production validation or trading authorization.

## Review Focus

- **Warm-up contamination / unauthorized start:** an implementer treats warm-up as non-trading or runs without explicit acceptance; the gate must block before reading `data/licensed/` and every summary must label full-range warm-up effects.
- **Calendar edge cases:** missing/extra bars around Thanksgiving `2026-11-26`, early close `2026-11-27`, session holidays, maintenance breaks, DST offsets, or a wrong session close; preflight must validate exact calendar minutes against the supplied YAML and reject mismatches before running.
- **Contract/metadata mismatch:** generic `MNQ`/`MES` IDs, wrong contract month, crossed CSV paths, duplicate contract IDs, off-tick prices, or conflicting `pointValue`/`multiplier`; preflight must require an attested mapping to exact metadata entries and enforce strict loader validation.
- **CSV/range integrity:** non-UTC or non-minute-aligned timestamps, wrong header, quotes/extra columns, duplicates/out-of-order rows, invalid OHLC, negative/fractional volume, missing scheduled minutes, or rows on closed/non-trading minutes; preflight must reject all before execution.
- **Provenance/determinism drift:** dirty tracked tree, changed JAR, ambient `TRADING_*`/`SPRING_*`/Java/locale env, network fallback, reused run directories, or hidden/present open exposure; each must be checked or recorded explicitly before evidence is accepted.

## Local File Layout

- Read-only licensed inputs: `data/licensed/instruments.yaml`, `data/licensed/calendar.yaml`, `data/licensed/MNQ/bars.csv`, `data/licensed/MES/bars.csv`. Never write or commit under `data/licensed/`.
- Local gitignored evidence root: `target/licensed-evaluation/`.
  - Gate/provenance: `target/licensed-evaluation/acceptance.md`, `target/licensed-evaluation/provenance.txt`, `target/licensed-evaluation/preflight/jar.sha256`, `target/licensed-evaluation/preflight/verify.log`.
  - Preflight: `target/licensed-evaluation/preflight/input-mapping.txt`, `target/licensed-evaluation/preflight/LicensedPreflight.java` (throwaway, never committed), `target/licensed-evaluation/preflight/preflight.json`, `target/licensed-evaluation/preflight/input-sha256.txt`, and extracted JAR classes under `target/licensed-evaluation/preflight/app-extracted/`.
  - Runs: `target/licensed-evaluation/runs/{MNQ,MES}/run-{a,b}/` containing logs and `run-0001/` artifacts.
  - Final local record: `target/licensed-evaluation/evaluation-summary.md`, `target/licensed-evaluation/artifact-validation.json`.

No tracked source or documentation files are modified during execution; only this plan document is a tracked deliverable when the user chooses to commit it.

---

### Task 1: Blocking Warm-Up Acceptance Gate

**Files:**
- Create: `target/licensed-evaluation/acceptance.md` (local, gitignored)
- Read: repository status only; do not read `data/licensed/` yet.

**Interfaces:**
- Produces: `acceptance.md` with `status: ACCEPTED` plus approver, timestamp, revision, and explicit acknowledgement text, or `status: BLOCKED` and termination of the evaluation.

- [ ] **Step 1: Obtain written human acceptance before any licensed-data access**

Present these exact limitations to the human and request written acceptance:

- The packaged runtime has no evaluation-start boundary or warm-up-only mode.
- Bars from `--trading.market-data.start` are eligible for strategy evaluation and trading; warm-up signals, orders, fills, trades, fees, and equity changes are not suppressed and affect all nine artifacts and full-range metrics.
- `backtest-results.json` reports the full run range, not target-session-only results; target-only metrics require a separately approved runtime/spec change, and post-hoc filtering is not a target-only backtest.
- Licensed inputs and derived artifacts remain local, gitignored, access-restricted, and are never committed or fetched externally.
- This is an observational licensed-data POC run only: no paper/live trading, broker connectivity, external services, or historical/production validation claim is authorized.

Do not run any command that reads or opens files under `data/licensed/` until acceptance is recorded.

- [ ] **Step 2: Record the gate decision**

Run:

```bash
umask 077
mkdir -p target/licensed-evaluation
```

If acceptance is absent or declined, create `target/licensed-evaluation/acceptance.md` containing `status: BLOCKED` and the reason, then stop. If accepted, copy the human's written approval into the file with this exact structure (replace placeholders; keep `status: ACCEPTED` only after approval):

```markdown
# Licensed evaluation acceptance
status: ACCEPTED
approved-by: <human name/handle>
approved-at: <ISO-8601 timestamp>
revision: <output of git rev-parse HEAD>
approval-text: <verbatim written approval or reference>
acknowledgements:
  - Warm-up bars are replayed as live strategy input and warm-up trades affect all results.
  - Full-range packaged metrics are authoritative; no target-only backtest boundary exists.
  - Licensed inputs and derived outputs remain local, gitignored, and uncommitted.
  - This is an observational POC evaluation only, not paper/live or historical validation authorization.
```

- [ ] **Step 3: Verify the gate is blocking correctly**

Run:

```bash
test "$(sed -n 's/^status: //p' target/licensed-evaluation/acceptance.md)" = "ACCEPTED"
test -n "$(sed -n 's/^approved-by: //p' target/licensed-evaluation/acceptance.md | tr -d '[:space:]')"
test -n "$(sed -n 's/^approved-at: //p' target/licensed-evaluation/acceptance.md | tr -d '[:space:]')"
test "$(git rev-parse HEAD)" = "$(sed -n 's/^revision: //p' target/licensed-evaluation/acceptance.md)"
```

Expected: all four checks exit `0`. If any fails, stop; do not proceed to Task 2 or read licensed inputs.

### Task 2: Provenance and Verified Packaged Build

**Files:**
- Read: `pom.xml`, Maven modules, repository git state.
- Create: `target/licensed-evaluation/provenance.txt`, `target/licensed-evaluation/preflight/verify.log`, `target/licensed-evaluation/preflight/jar.sha256`.

**Interfaces:**
- Consumes: `acceptance.md` with `status: ACCEPTED` and current `HEAD`.
- Produces: recorded source revision/status/tool versions and exactly one packaged JAR with recorded SHA-256; Task 3 extracts that JAR, Tasks 4-5 execute it.

- [ ] **Step 1: Re-check acceptance and clean tracked state**

Run:

```bash
set -euo pipefail
test "$(sed -n 's/^status: //p' target/licensed-evaluation/acceptance.md)" = "ACCEPTED"
git diff --quiet
git diff --cached --quiet
umask 077
mkdir -p target/licensed-evaluation/preflight
{
  git rev-parse HEAD
  git status --short
  java -version 2>&1
  ./mvnw -v
} | tee target/licensed-evaluation/provenance.txt
```

Expected: no tracked working-tree or index diff. If unrelated untracked user files exist (for example a pre-existing untracked directory under `specifications/`), preserve them untouched and note them in the captured status; never delete them. Verify the licensed and evidence paths are gitignored:

```bash
git check-ignore -v data/licensed/MNQ/bars.csv data/licensed/MES/bars.csv target/licensed-evaluation
```

Expected: each path is matched by an ignore rule under `.gitignore`.

- [ ] **Step 2: Verify formatting, compilation, architecture checks, and tests**

Run:

```bash
./mvnw spotless:apply
git diff --exit-code
set -o pipefail
./mvnw -B verify 2>&1 | tee target/licensed-evaluation/preflight/verify.log
```

Expected: `spotless:apply` leaves no tracked diff; `./mvnw -B verify` exits `0` and logs `BUILD SUCCESS` with tests, Error Prone, architecture checks, and coverage gate passing. If verification fails or formatting changes tracked files, stop; do not run licensed data.

- [ ] **Step 3: Capture the single executable identity**

Run:

```bash
set -euo pipefail
count="$(find trading-app/target -maxdepth 1 -type f -name 'trading-app-*.jar' | wc -l)"
test "$count" -eq 1
jar_path="$(find trading-app/target -maxdepth 1 -type f -name 'trading-app-*.jar' -print -quit)"
sha256sum "$jar_path" | tee target/licensed-evaluation/preflight/jar.sha256
```

Expected: exactly one JAR path and one lowercase 64-hex SHA-256 line in `jar.sha256`. Record the JAR path from that line for later tasks; do not rebuild between paired runs.

### Task 3: Strict Licensed-Input Preflight and Run-Window Derivation

**Files:**
- Read: `data/licensed/instruments.yaml`, `data/licensed/calendar.yaml`, `data/licensed/MNQ/bars.csv`, `data/licensed/MES/bars.csv` (all read-only).
- Create: `target/licensed-evaluation/preflight/input-mapping.txt` (human-confirmed mapping), `target/licensed-evaluation/preflight/LicensedPreflight.java` (throwaway helper), `target/licensed-evaluation/preflight/input-sha256.txt`, `target/licensed-evaluation/preflight/preflight.json`, and extracted classes under `target/licensed-evaluation/preflight/app-extracted/`.

**Interfaces:**
- Consumes: `jar.sha256`, `acceptance.md`.
- Produces: `preflight.json` schema `licensed-preflight-v1` with exact UTC fields: `runStartUtc`, `runEndUtc` (`2026-12-16T22:00:00Z`), `targetStartUtc` (`2026-12-14T23:00:00Z`), `calendarId`, `calendarRevision`, `warmupCompletedSessions` (integer `>= 20`), `targetSessions` (`["2026-12-15","2026-12-16"]`), and `contracts` keyed `MNQ`/`MES`, each containing `path`, `contractId`, `root`, `exchange`, `currency`, `tickSize`, `pointValue`, `multiplier`, `priceValue`, `sha256`, `rowCount`, `firstBarEndUtc`, `lastBarEndUtc`. Tasks 4-5 consume these exact keys.

- [ ] **Step 1: Verify required licensed inputs and record their immutable digests**

Run:

```bash
set -euo pipefail
test -r data/licensed/instruments.yaml
test -r data/licensed/calendar.yaml
test -r data/licensed/MNQ/bars.csv
test -r data/licensed/MES/bars.csv
umask 077
sha256sum data/licensed/instruments.yaml data/licensed/calendar.yaml \
  data/licensed/MNQ/bars.csv data/licensed/MES/bars.csv \
  | tee target/licensed-evaluation/preflight/input-sha256.txt
```

Expected: four readable files and four SHA-256 entries. Do not modify or normalize the licensed files.

- [ ] **Step 2: Record the user-attested path-to-contract mapping**

Create `target/licensed-evaluation/preflight/input-mapping.txt` with exactly two lines and replace the right-hand IDs with the actual contract IDs declared in `instruments.yaml` after human confirmation (examples only: `MNQZ6`, `MESZ6`):

```text
data/licensed/MNQ/bars.csv=<exact MNQ contractId from instruments.yaml>
data/licensed/MES/bars.csv=<exact MES contractId from instruments.yaml>
```

Reject generic IDs `MNQ` or `MES`, missing IDs, or any path other than the two required CSV paths.

- [ ] **Step 3: Extract the packaged classes for a read-only preflight helper**

Run:

```bash
set -euo pipefail
jar_rel="$(awk '{print $2}' target/licensed-evaluation/preflight/jar.sha256)"
rm -rf target/licensed-evaluation/preflight/app-extracted
mkdir -p target/licensed-evaluation/preflight/app-extracted
(cd target/licensed-evaluation/preflight/app-extracted && jar xf "../../../../$jar_rel")
test -d target/licensed-evaluation/preflight/app-extracted/BOOT-INF/classes
```

Expected: extracted `BOOT-INF/classes` and `BOOT-INF/lib/*.jar` from the recorded JAR. The helper must run against these packaged classes, not a separately built classpath.

- [ ] **Step 4: Implement the throwaway `LicensedPreflight` helper**

Create `target/licensed-evaluation/preflight/LicensedPreflight.java` with CLI:

```text
--metadata <path> --calendar <path> --mapping <path>
--warmup-candidate 2026-11-12T18:00:00-05:00
--target-start 2026-12-14T18:00:00-05:00
--target-end 2026-12-16T17:00:00-05:00
--output <path>
```

The helper must call the runtime's own strict loaders and validators: `InstrumentMetadataLoader.load(Path)`, `CalendarLoader.load(Path)`, `YamlExchangeCalendar.sessions()`, `YamlExchangeCalendar.isTradingMinute(Instant)`, `YamlExchangeCalendar.exchangeTimeZone()`, and `CsvBarReader.readAll(Path, BigDecimal)`. It must reject with nonzero exit and a diagnostic on any violation:

- Metadata/calendar loaders reject unreadable files, missing/blank/duplicate fields, unknown YAML keys, invalid tick/price values, duplicate trading days, closed/scheduled contradictions, or invalid intervals. Require `exchangeTimeZone == America/New_York`; require nonblank `calendar.id` and `calendar.version`.
- Mapping has exactly the two required paths, distinct exact contract IDs present in metadata, IDs not equal to `MNQ`/`MES`, each CSV path mapped to metadata whose `root` equals `MNQ` or `MES` respectively, and `contractId` starts with that root. Validate each metadata entry has nonblank root/exchange/currency, positive `tickSize`, positive `pointValue` or `multiplier`, and if both are present require equality; record `priceValue = multiplier != null ? multiplier : pointValue`.
- Calendar contains sessions `2026-12-15` and `2026-12-16`; `2026-12-15` earliest open `2026-12-14T23:00:00Z` and latest close `2026-12-15T22:00:00Z`; `2026-12-16` earliest open `2026-12-15T23:00:00Z` and latest close `2026-12-16T22:00:00Z`. (All warm-up/target dates are EST `-05:00`; explicit offsets in YAML are authoritative.)
- Calendar has at least 20 completed sessions whose latest interval close is `<= 2026-12-14T23:00:00Z` and whose first open is `>=` chosen start. Derive `runStartUtc` as the earlier of the candidate `2026-11-12T23:00:00Z` and the first open of the earliest of the last 20 such completed sessions, require it equals an explicit session interval open, and require the count from `runStartUtc` through target start is `>= 20`.
- Read each CSV with its metadata `tickSize` via `CsvBarReader.readAll`; require nonempty rows. Verify each CSV's bar-minute (`barEndUtc.minusSeconds(60)`) sequence equals **every scheduled trading minute** in the closed interval from its first minute through its last minute, with no gaps, extra/non-trading minutes, or duplicates; require first minute `<= runStart` minute and last bar end `>= runEndUtc`. This enforces fixed header `timestamp,open,high,low,close,volume`, UTC offset-bearing minute-aligned bar-end timestamps, tick-aligned OHLC, valid OHLC, nonnegative integer volume, strict chronology, and complete coverage across sessions/breaks/early closes/holidays.
- Write `preflight.json` with the exact schema/keys listed in **Interfaces**, UTC timestamps using `Z`, and `targetSessions` as the two dates. Do not write anything under `data/licensed/`.

- [ ] **Step 5: Run the preflight helper and assert its contract**

Run from the repository root:

```bash
set -euo pipefail
app_cp="target/licensed-evaluation/preflight/app-extracted/BOOT-INF/classes:target/licensed-evaluation/preflight/app-extracted/BOOT-INF/lib/*"
java -cp "$app_cp" target/licensed-evaluation/preflight/LicensedPreflight.java \
  --metadata data/licensed/instruments.yaml \
  --calendar data/licensed/calendar.yaml \
  --mapping target/licensed-evaluation/preflight/input-mapping.txt \
  --warmup-candidate 2026-11-12T18:00:00-05:00 \
  --target-start 2026-12-14T18:00:00-05:00 \
  --target-end 2026-12-16T17:00:00-05:00 \
  --output target/licensed-evaluation/preflight/preflight.json
```

Expected: exit `0` and creation of `preflight.json`. Then verify:

```bash
python3 - <<'PY'
import json, re
p = json.load(open("target/licensed-evaluation/preflight/preflight.json", encoding="utf-8"))
assert p["schemaVersion"] == "licensed-preflight-v1"
assert p["targetStartUtc"] == "2026-12-14T23:00:00Z"
assert p["runEndUtc"] == "2026-12-16T22:00:00Z"
assert p["warmupCompletedSessions"] >= 20
assert p["targetSessions"] == ["2026-12-15", "2026-12-16"]
assert set(p["contracts"]) == {"MNQ", "MES"}
for key, expected_root in (("MNQ", "MNQ"), ("MES", "MES")):
    c = p["contracts"][key]
    assert c["path"] == f"data/licensed/{key}/bars.csv"
    assert c["root"] == expected_root
    assert c["contractId"] not in ("MNQ", "MES")
    assert c["rowCount"] > 0
    assert re.fullmatch(r"[0-9a-f]{64}", c["sha256"])
    assert c["firstBarEndUtc"] <= p["runStartUtc"]
    assert c["lastBarEndUtc"] >= p["runEndUtc"]
assert p["runStartUtc"] <= "2026-11-12T23:00:00Z"
print("PREFLIGHT_OK", p["runStartUtc"], p["calendarRevision"])
PY
```

Expected output contains `PREFLIGHT_OK`; if any assertion fails, stop. Also re-verify input immutability:

```bash
sha256sum -c target/licensed-evaluation/preflight/input-sha256.txt
```

Expected: all four entries report `OK`.

### Task 4: Execute MNQ Paired Isolated Replays

**Files:**
- Read: `preflight.json`, `jar.sha256`, `data/licensed/instruments.yaml`, `data/licensed/calendar.yaml`, `data/licensed/MNQ/bars.csv`.
- Create: `target/licensed-evaluation/runs/MNQ/run-a/` and `run-b/`, each with `stdout.log`, `stderr.log`, `exit-code`, and one `run-0001/` containing the nine artifacts.

**Interfaces:**
- Consumes: `runStartUtc`, `runEndUtc`, `calendarRevision`, and `contracts.MNQ.contractId` from `preflight.json`; single JAR path/hash from Task 2.
- Produces: two completed MNQ runs with identical `canonicalHash` and byte-identical nine artifacts for Task 6.

- [ ] **Step 1: Prepare clean result parents and verify isolation fails closed**

Run from the repository root:

```bash
set -euo pipefail
umask 077
rm -rf target/licensed-evaluation/runs/MNQ/run-a target/licensed-evaluation/runs/MNQ/run-b
mkdir -p target/licensed-evaluation/runs/MNQ/run-a target/licensed-evaluation/runs/MNQ/run-b
unshare --user --map-current-user --net -- true
```

Expected: `unshare` exits `0`; if it fails, stop with no JVM execution and do not substitute online execution.

- [ ] **Step 2: Run run-a in a fresh pinned JVM**

Resolve values with Python so the exact preflight values are used:

```bash
set -euo pipefail
root="$PWD"
pre="target/licensed-evaluation/preflight/preflight.json"
jar_rel="$(awk '{print $2}' target/licensed-evaluation/preflight/jar.sha256)"
run_start="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["runStartUtc"])' "$pre")"
run_end="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["runEndUtc"])' "$pre")"
cal_rev="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["calendarRevision"])' "$pre")"
contract="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["contracts"]["MNQ"]["contractId"])' "$pre")"
results="$root/target/licensed-evaluation/runs/MNQ/run-a"
set +e
env -i HOME="$HOME" PATH="$PATH" TZ=UTC LANG=C.UTF-8 LC_ALL=C.UTF-8 \
  unshare --user --map-current-user --net -- \
  java -jar "$root/$jar_rel" \
  --trading.mode=BACKTEST \
  --trading.market-data.start="$run_start" \
  --trading.market-data.end="$run_end" \
  --trading.market-data.csv-path="$root/data/licensed/MNQ/bars.csv" \
  --trading.market-data.instrument-metadata-path="$root/data/licensed/instruments.yaml" \
  --trading.market-data.calendar-path="$root/data/licensed/calendar.yaml" \
  --trading.market-data.contract-id="$contract" \
  --trading.market-data.timeframes=1m,5m,15m,1h,4h,1d \
  --trading.market-data.calendar-revision="$cal_rev" \
  --trading.market-data.results-directory="$results" \
  --trading.strategies.enabled-profile-ids=TTFM_2027_POC_FIXED_H4_M15,JADECAP_POC_H1_M5 \
  --trading.strategies.jadecap.location-lookback=12 \
  --trading.backtesting.initial-capital=10000.00 \
  --trading.backtesting.quantity=1 \
  --trading.backtesting.max-positions-per-instrument=1 \
  --trading.backtesting.max-pending-entries-per-instrument=1 \
  --trading.backtesting.fee-per-contract-per-side=0.40 \
  --trading.backtesting.slippage-ticks-per-market-or-stop-fill=1 \
  --trading.backtesting.spread-ticks=1 \
  --trading.backtesting.price-reference=TRADE_PRICE_PROXY \
  --trading.backtesting.ambiguous-exit-policy=STOP_FIRST \
  --trading.backtesting.limit-fill-policy=STRICT_TRADE_THROUGH \
  --trading.backtesting.end-of-data-policy=MARK_OPEN_AND_FLAG \
  --trading.backtesting.conflict-policy=REJECT_OPPOSING \
  > "$results/stdout.log" 2> "$results/stderr.log"
status=$?
printf '%s\n' "$status" > "$results/exit-code"
set -e
test "$status" -eq 0
grep -q 'ReplayCompleted orders=' "$results/stdout.log"
test "$(find "$results" -maxdepth 1 -mindepth 1 -type d -name 'run-*' | wc -l)" -eq 1
test "$(find "$results" -maxdepth 1 -mindepth 1 -type d -name 'run-*' -printf '%f\n')" = "run-0001"
```

Expected: exit `0`, stdout contains `ReplayCompleted orders=<n>` and `RunDirectory=<abs>/run-0001`, and `run-0001` exists. Assert the artifact inventory with the exact set:

```bash
python3 - <<'PY'
from pathlib import Path
expected = set("run-manifest.json signals.csv rejected-signals.csv orders.csv fills.csv trades.csv equity-curve.csv events.jsonl backtest-results.json".split())
d = Path("target/licensed-evaluation/runs/MNQ/run-a/run-0001")
assert {p.name for p in d.iterdir() if p.is_file()} == expected
assert not (d.parent / "manifest.json").exists()
print("MNQ_RUN_A_INVENTORY_OK")
PY
```

If the run fails, stop; inspect its `run-manifest.json`/logs locally and do not proceed to run-b.

- [ ] **Step 3: Run run-b in a fresh JVM with a separate results parent**

Repeat Step 2 exactly with the only path changes `runs/MNQ/run-b` and `run-b` in the assertion. Use the same `jar.sha256`, `preflight.json` values, input paths, and pinned environment; do not rebuild or reuse `run-a`. Expected: exit `0`, stdout `ReplayCompleted orders=<n>` and `RunDirectory=<abs>/run-0001`, and exactly the nine artifacts under `run-b/run-0001`.

- [ ] **Step 4: Compare paired MNQ determinism**

Run:

```bash
python3 - <<'PY'
import json
from pathlib import Path
a = Path("target/licensed-evaluation/runs/MNQ/run-a/run-0001")
b = Path("target/licensed-evaluation/runs/MNQ/run-b/run-0001")
expected = {"run-manifest.json","signals.csv","rejected-signals.csv","orders.csv","fills.csv","trades.csv","equity-curve.csv","events.jsonl","backtest-results.json"}
assert {p.name for p in a.iterdir() if p.is_file()} == expected
assert {p.name for p in b.iterdir() if p.is_file()} == expected
for name in sorted(expected):
    assert (a / name).read_bytes() == (b / name).read_bytes(), name
ra = json.loads((a / "backtest-results.json").read_text())
rb = json.loads((b / "backtest-results.json").read_text())
assert ra["canonicalHash"] == rb["canonicalHash"]
print("MNQ_PAIR_IDENTICAL", ra["canonicalHash"])
PY
```

Expected: `MNQ_PAIR_IDENTICAL <hash>`. If any byte or hash differs, stop and mark the MNQ evidence invalid; do not write a summary.

### Task 5: Execute MES Paired Isolated Replays

**Files:**
- Read: `preflight.json`, `jar.sha256`, `data/licensed/instruments.yaml`, `data/licensed/calendar.yaml`, `data/licensed/MES/bars.csv`.
- Create: `target/licensed-evaluation/runs/MES/run-a/` and `run-b/` with the same layout as Task 4.

**Interfaces:**
- Consumes: `runStartUtc`, `runEndUtc`, `calendarRevision`, and `contracts.MES.contractId` from `preflight.json`; same JAR from Task 2.
- Produces: two completed MES runs with identical `canonicalHash` and byte-identical nine artifacts for Task 6.

- [ ] **Step 1: Prepare clean MES result parents and run pair**

Execute Task 4 Steps 1-4 with `MNQ` replaced by `MES`, `runs/MNQ` replaced by `runs/MES`, CSV path `data/licensed/MES/bars.csv`, and `contracts.MES.contractId` from `preflight.json`. Keep all flags, profiles, lookback, values, pinned environment, `unshare` prefix, fresh-JVM pairing, and exact nine-artifact assertions unchanged. Expected: `unshare` verified, both runs exit `0`, inventory checks print `MES_RUN_A_INVENTORY_OK`/equivalent and `MES_PAIR_IDENTICAL <hash>`, and all nine artifacts are byte-identical between `run-a/run-0001` and `run-b/run-0001`.

### Task 6: Validate Evidence and Write Observational Summary

**Files:**
- Read: `preflight.json`, `input-sha256.txt`, both contract pairs under `target/licensed-evaluation/runs/`.
- Create: `target/licensed-evaluation/artifact-validation.json`, `target/licensed-evaluation/evaluation-summary.md` (local, gitignored).

**Interfaces:**
- Consumes: all preflight fields and both paired artifact sets.
- Produces: validated evidence record and local summary containing full-range metrics, provenance, limitations, and explicit open-position/ambiguity/missing-metric disclosures. Any failure produces `disposition: INVALID` and no positive result claim.

- [ ] **Step 1: Validate schema, counts, provenance, and input immutability**

Run a local Python validation (save or execute inline; do not make it a tracked file) that asserts for every contract `MNQ` and `MES` and every run `a` and `b`:

- `exit-code` is `0`; `stdout.log` contains `ReplayCompleted orders=`; exactly one `run-0001/` exists and its file set is the exact nine artifacts; no legacy `manifest.json`.
- `run-manifest.json` has `status == "COMPLETED"`, `contractId`, `root`, `tickSize`, `pointValue`, `currency` matching `preflight.json`; `calendarVersion` matching `calendarRevision`; `csvSha256`, `instrumentMetadataSha256`, `calendarSha256` matching preflight/input digests; `enabledProfileIds` contains exactly `TTFM_2027_POC_FIXED_H4_M15` and `JADECAP_POC_H1_M5`; fixed policy/config fields match Global Constraints (`initialCapital 10000.00`, `quantity 1`, fee `0.40`, slippage `1`, spread `1`, price reference `TRADE_PRICE_PROXY`, ambiguous `STOP_FIRST`, limit `STRICT_TRADE_THROUGH`, end-of-data `MARK_OPEN_AND_FLAG`, conflict `REJECT_OPPOSING`), and provider/strategy API version lists are present.
- `backtest-results.json` has `canonicalHash` matching `[0-9a-f]{64}`, has all `BacktestMetrics` fields (`closedTradeCount`, `grossPnl`, `netPnl`, `winRate`, `winRateNullReason`, `profitFactor`, `profitFactorNullReason`, `netExpectancyR`, `netExpectancyNullReason`, `maxDrawdown`, `maxDrawdownPercent`, `fees`, `spreadCost`, `slippageCost`, `finalCash`, `finalEquity`, `openPosition`, `signalCount`, `rejectedSignalCount`, `orderCount`, `fillCount`, `tradeCount`, `units`), and all CSV/JSONL files parse (`csv.reader`/`json.loads`). Assert row counts match result counts: `trades.csv` rows == `closedTradeCount`; each signal/order/fill CSV row count equals its corresponding result count. Do not require nonzero trades; zero trades/null metrics with explicit null reasons are valid observations.
- `run-a` and `run-b` artifacts are byte-identical and their `canonicalHash` equals; search all nine artifact bytes for `STOP_FIRST_AMBIGUOUS` and `AMBIGUITY_RESOLVED` and record counts if present; if `openPosition` is non-null, record all fields (including entry/mark timestamps, prices, risk, target/stop) as an explicit open exposure.
- Run `sha256sum -c target/licensed-evaluation/preflight/input-sha256.txt` and require four `OK` lines; verify the preflight inputs were not altered.

Write `target/licensed-evaluation/artifact-validation.json` with `disposition: VALID` only if every assertion passes; otherwise write `disposition: INVALID` with the failing check and stop without writing the summary as accepted evidence.

- [ ] **Step 2: Write the local observational summary**

Create `target/licensed-evaluation/evaluation-summary.md` with:

```markdown
# Licensed MNQ/MES Observational Evaluation Summary
Disposition: <VALID-OBSERVATIONAL | INVALID>
Source revision: <HEAD>
JAR SHA-256: <jar sha256>
Java/Maven: <captured versions>
Licensed inputs: <four SHA-256 digests from input-sha256.txt>
Calendar: <id/version>, exchangeTimeZone America/New_York
Window: full-range runStartUtc <...> through runEndUtc 2026-12-16T22:00:00Z
Target sessions: 2026-12-15, 2026-12-16
Profiles: TTFM_2027_POC_FIXED_H4_M15,JADECAP_POC_H1_M5; JadeCap lookback 12
Cost/risk config: <explicit fixed values from Global Constraints>
```
For each of `MNQ` and `MES`, include a table of `run-a`/`run-b` canonical hash equality and paired artifact byte equality, then the full-range `backtest-results.json` metrics: signal/rejected/order/fill/trade counts, closedTradeCount, grossPnl, netPnl, winRate (+ null reason), profitFactor (+ null reason), netExpectancyR (+ null reason), maxDrawdown, maxDrawdownPercent, fees, spreadCost, slippageCost, finalCash, finalEquity, and entire openPosition JSON or `null`. Include exact artifact file paths and counts for ambiguity markers. Include a **Limitations** section stating verbatim:

- Full-range packaged results include all warm-up bars and any trades/exposure from the warm-up period; no evaluation-start boundary exists.
- No target-session-only backtest or permission to derive target-only performance was produced; post-hoc timestamp filtering of artifacts is not target-only evaluation.
- Licensed-data results are observational for this POC only; they are not historical validation, profitability proof, or authorization for paper/live trading, broker connectivity, or external services.
- Licensed inputs and all derived artifacts/summary are local, gitignored, and must not be committed.

- [ ] **Step 3: Verify the summary contains no missing disclosures**

Run:

```bash
python3 - <<'PY'
from pathlib import Path
text = Path("target/licensed-evaluation/evaluation-summary.md").read_text()
for required in [
    "MNQ", "MES", "TTFM_2027_POC_FIXED_H4_M15", "JADECAP_POC_H1_M5",
    "2026-12-15", "2026-12-16", "Limitations",
    "no evaluation-start boundary", "not target-only", "observational",
    "must not be committed", "runStartUtc", "canonicalHash",
]:
    assert required in text, required
v = Path("target/licensed-evaluation/artifact-validation.json").read_text()
assert '"disposition": "VALID"' in v
print("SUMMARY_DISCLOSURES_OK")
PY
```

Expected: `SUMMARY_DISCLOSURES_OK`; otherwise fix the local summary or mark invalid.

### Task 7: Final Local Evidence Review and Stop

**Files:**
- Read: `target/licensed-evaluation/` outputs, repository status.
- No tracked files created or modified by evaluation execution.

**Interfaces:**
- Consumes: validated summary, both paired runs, preflight, acceptance gate.
- Produces: final local disposition only; no commit, no runtime/spec change, no licensed data publication.

- [ ] **Step 1: Check tracked-tree and permission boundaries**

Run:

```bash
git diff --exit-code
git diff --cached --exit-code
test -z "$(git ls-files data/licensed target/licensed-evaluation)"
test -z "$(find target/licensed-evaluation -perm /077 -print)"
```

Expected: no tracked diffs; `git ls-files` prints nothing for licensed/evidence paths; no group/other permission bits on local evidence. Recheck `git status --short` and confirm only pre-existing unrelated untracked user files (if any) remain; do not delete them.

- [ ] **Step 2: Record final disposition and stop**

If Tasks 1-6 all passed and `artifact-validation.json` is `VALID`, report the local summary path, paired canonical hashes, full-range metrics, open exposure/ambiguity disclosures, and limitations. Otherwise report `INVALID`/blocked and do not claim an evaluation result. Do not commit licensed data, derived artifacts, or logs; stop without modifying runtime/specification code.

## Self-Review

- **Spec coverage:** Warm-up acceptance gate (Task 1), provenance/build (Task 2), strict CSV/metadata/calendar validation and 20-session derivation (Task 3), both contracts with both profiles and fixed POC config (Tasks 4-5), nine-artifact determinism and full-range observational reporting with limitations (Task 6), and local-only boundaries (Task 7) are all covered.
- **Step scan:** Each step has one action, exact file path or command, and a checkable result; no `TBD`, placeholder commands, or unowned validation remain.
- **Type consistency:** Preflight JSON keys (`runStartUtc`, `runEndUtc`, `calendarRevision`, `contracts.<root>.contractId`) and artifact names are identical across Tasks 3-6; Java loader/reader methods match existing runtime classes.
- **Review Focus:** Each Review Focus line is pinned to an explicit Task 1 gate, Task 2 provenance check, Task 3 loader/CSV/calendar check, Task 4/5 isolation/determinism check, or Task 6 disclosure/validation check.
- **Proportion:** The plan specifies decisions, exact commands/allowed values, and verification assertions rather than reproducing implementation bodies; the throwaway preflight helper is limited to validating inputs and writing one JSON record.
