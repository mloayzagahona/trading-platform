# P6 POC evaluation and reproduction

P6 evaluates the committed local, offline `BACKTEST` runtime with synthetic fixtures only. It does not authorize broker connectivity, paper trading, or live trading. Follow the milestone workflow in [`progress.md`](../progress.md) and keep runtime behavior unchanged during this evaluation.

## Prerequisites

- Java 25 and the Maven wrapper from the repository root.
- Linux with `unshare` (util-linux) and user namespaces enabled for network isolation. The packaged runner requires `unshare --user --map-current-user --net --` and fails closed when it is unavailable; there is no Docker fallback.
- Maven dependencies already resolved.

## Frozen fixture identity

Run these checks from the repository root before and after preparation. They must leave the frozen P3/P4 fixture bytes unchanged:

```sh
(cd data/synthetic/p3-ttfm && sha256sum -c digests.sha256)
(cd data/synthetic/p4-replay && sha256sum -c digests.sha256)
```

## Export the bullish JadeCap fixture

The export command materializes the existing bullish `P5ReplayFixture` fill case, including instrument metadata, calendar copies, and `digests.sha256`. The test verifies two exports have identical bytes and that the exported fixture reproduces the existing JadeCap known-answer intent, fill, and exit.

```sh
rm -rf target/p6-evaluation/fixtures/jadecap-bullish
./mvnw -B -pl trading-app -am \
  -Dtest=P6FixtureExportTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dp6.fixture.output="$PWD/target/p6-evaluation/fixtures/jadecap-bullish" test
(cd target/p6-evaluation/fixtures/jadecap-bullish && sha256sum -c digests.sha256)
```

The exported input files are `bars.csv`, `calendar.yaml`, and `instruments.yaml`; `digests.sha256` records their SHA-256 identities.

## Build and identity capture

Build and verify the evaluated revision, retaining full-suite verification output and `trading-app/target/site/jacoco-aggregate/jacoco.xml` before any focused run overwrites module coverage data:

```sh
./mvnw spotless:apply
./mvnw -B verify
mkdir -p target/p6-evaluation
cp trading-app/target/site/jacoco-aggregate/jacoco.xml target/p6-evaluation/jacoco-full.xml
```

Capture the source and executable identities in the companion evidence record. The runtime manifest records semantic configuration, input identities, API versions, bindings, and policies, but not the Git revision, executable digest, or provider implementation descriptor versions.

```sh
git rev-parse HEAD
git status --porcelain
test "$(find trading-app/target -maxdepth 1 -type f -name 'trading-app-*.jar' | wc -l)" -eq 1
sha256sum trading-app/target/trading-app-*.jar
java -version
./mvnw -v
sha256sum data/synthetic/p4-replay/bars.csv \
  data/synthetic/p4-replay/instruments.yaml \
  data/synthetic/p4-replay/calendar.yaml
```

The runner locates exactly one `trading-app/target/trading-app-*.jar` and records its resolved path and SHA-256 in `preparation.json`; hash those matches rather than hardcoding a versioned JAR filename. Record the effective semantic configuration SHA-256 from each `run-manifest.json` separately from these fixture-file SHA-256 values. The manifest's `softwareVersion` is a Maven package version and is not a substitute for the commit or executable identity.

## Environment pinning and provenance

Packaged replay, configuration-probe, and RSS commands run every packaged JVM with a pinned minimal child environment: inherited `HOME` and `PATH`, plus `TZ=UTC`, `LANG=C.UTF-8`, and `LC_ALL=C.UTF-8`. They strip ambient variables that can alter configuration, JVM startup, locale, or time zone, including `TRADING_*`, `SPRING_*`, `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS`, `JDK_JAVA_OPTIONS`, `CLASSPATH`, and locale variables. This prevents ambient settings such as `TRADING_MODE=paper` from changing results or rejecting startup while recorded arguments stay identical. Each `preparation.json`, replay `evidence.json`, probe report, and RSS report records the effective pinned variables and the names of stripped ambient variables; preparation also records relevant build-caller variable names without values. Record the ambient environment used for each evidence run in the companion evidence record.

## Accounting sensitivity calculations

`P6CostSensitivityTest` holds the frozen P4 fixture, replay horizon, profile, initial capital (`10000.00`), quantity (`1`), instrument (`pointValue 2.00`, tick `0.25`), and execution policies fixed while changing only fees, spread ticks, and slippage ticks. The test's expected ledger is calculated from those constants and the observed fill rows with explicit `BigDecimal` arithmetic; it does not call production ledger calculation code to derive the expectation. Slippage is embedded in the executable fill prices and is therefore not subtracted a second time from net P&L.

| Case | Fees/side; spread; slippage ticks | Entry → exit | Fees / spread / slippage | Realized gross / net | Planned risk | Ending equity |
| --- | --- | --- | --- | --- | --- | --- |
| Zero | `0.00; 0; 0` | `21500.00` → none | `0.00 / 0.00 / 0.00` | no close; unrealized `-2.00` | `4.00` | `9998.00` |
| Baseline | `0.40; 1; 1` | `21500.25` → `21498.75` | `0.80 / 0.50 / 1.00` | `-3.00 / -4.30` | `6.30` | `9995.70` |
| Stressed | `0.80; 2; 2` | `21500.50` → `21498.50` | `1.60 / 1.00 / 2.00` | `-4.00 / -6.60` | `8.60` | `9993.40` |

At zero cost the stop entry fills at `21500.00`; the `21504.00` objective gives exactly `4.00` reward against `2 × 2.00` required risk, so TTFM rearms the target instead of requesting the baseline management exit. The final mark `21499.00` leaves the position open with `-2.00` unrealized gross P&L. Baseline and stressed entries move adversely by one and two ticks respectively; the actual entry fill price leaves insufficient objective room, causing the management exit at the next open under the same fixed policies.

`trades.csv` contains only closed trades; open-position runs (including the zero-cost case) publish the header with no placeholder rows. Open exposure is reported separately in `backtest-results.json`.

`P6AmbiguitySensitivityTest` uses one matched long position with active stop `19990.00` and strict target `20010.00`. Both cases have identical entry, entry-bar, and exit-bar open/high/close/volume values; only the exit-bar low changes from `19989.00` to `19990.25`.

| Exit-bar low | Exit | Net P&L | Ambiguity |
| --- | --- | --- | --- |
| `19989.00` (stop and target reachable) | Stop exit `19989.75` (`STOP_FIRST`) | `-22.30` | `STOP_FIRST_AMBIGUOUS` marker and `AMBIGUITY_RESOLVED` event |
| `19990.25` (target only strictly reached) | Target limit `20010.00` | `18.20` | No marker or event |

The `40.50` equity difference (`10018.20 - 9977.70`) is reconciled by the test from hand-calculated gross and cost terms. An OHLC bar cannot establish whether the stop or target traded first when both are reachable; the ambiguous case records the configured worst-case `STOP_FIRST` disposition rather than inferring intrabar order.

## Packaged replay, strict configuration, coverage, and RSS

The external packaged replay runner separates preparation from network-disabled execution. From a clean checkout, after dependency resolution and the build/identity capture above, run:

```sh
python3 scripts/p6/run_packaged_replays.py prepare \
  --artifacts-dir target/p6-evaluation/prepared --skip-build

python3 scripts/p6/run_packaged_replays.py replay \
  --prepared-dir target/p6-evaluation/prepared \
  --output-dir target/p6-evaluation/replay
```

`prepare` builds the packaged JAR when `--skip-build` is omitted, exports the bullish JadeCap fixture and `digests.sha256` under the artifacts directory, writes the actual installed descriptor inventory, and records the JAR SHA-256, Java/Maven versions, and preparation commands in `preparation.json`. `replay` requires a clean git revision by default, verifies both fixture digest files, checks the `unshare --user --map-current-user --net --` isolation command before starting Java, and executes the TTFM-only, combined same-direction, and bullish JadeCap-only cases twice each in fresh JVMs.

Each pair uses copied input bytes at different JVM-visible absolute paths, separate output roots, and distinct allocated run directories (`run-0001` in pair A and `run-0002` in pair B because pair B pre-occupies `run-0001`). The runner captures stdout/stderr, exits, exact arguments, manifest/configuration/input digests, descriptor/API versions, bindings, policies, and the nine-artifact inventory in `evidence.json` plus `evidence.json.sha256`. All six successful runs are required; any mismatch, missing artifact, altered copied file, or failed exit stops the command with a nonzero status. If network isolation cannot be established, the runner exits with `refusing online replay` before executing Java; there is no online or Docker fallback. Output paths are validated against protected roots; replacing an existing non-empty output directory requires `--force`. Preparation, probes, and RSS require a clean revision by default, while `--allow-dirty` records an explicit development trial only and must not be used for final evidence.

Expected canonical hashes for the evaluated revision are:

| Case | Canonical SHA-256 |
| --- | --- |
| `ttfm-only` | `2e0b44f92b2185d2779db177677b98f9ea80617b2d6544b69f5558d3e63dab92` |
| `combined-same-direction` | `bf44d6fdbe10046dd35e50492b920dfa6a9ee32c3030c1663aba57d1f9560776` |
| `jadecap-bullish` | `042eab59fa767e0ddaf613937f066b111257f9ed2d280a1f8612fd2e4332bd70` |

`python3 -m unittest discover -s scripts/p6 -p 'test_*.py' -v` runs the P6 script tests, including artifact-copy comparison, isolation fail-closed behavior, environment pinning, coverage-gate parsing, probe classification, RSS parsing, digest validation, descriptor validation, and provenance mutation checks. The same test discovery command runs in CI. Use `--allow-dirty` only for a development trial; final evidence requires a clean identified source revision and must be refreshed after any runtime correction and rebuild. Expected canonical hashes are maintained in `scripts/p6/expected-hashes.json` and consumed by the runner.

### Full-suite branch coverage disposition

After `verify` has preserved the full-suite XML as above, extract the four critical classes:

```sh
python3 scripts/p6/coverage.py \
  --xml target/p6-evaluation/jacoco-full.xml \
  --output target/p6-evaluation/coverage.json
```

The command reports covered/missed branch counts and the per-class ratio for `ExecutionSimulator`, `RiskManager`, `TradingLedger`, and `BacktestRun` against the 90% target. Missing classes or branch counters block `GO`; any measured shortfall is `EXCEPTION_REQUIRED` and blocks `GO` unless a versioned maintainer exception file is supplied with `--exceptions` and `--revision`. The schema is `p6-coverage-exceptions-v1` with `revision`, `approvedBy`, and class-keyed `exceptions` entries, each containing `reference` and `untestedBehaviors`; unknown classes, duplicate XML classes, zero-branch counters, and revision mismatches are rejected. The script never creates or grants an exception itself. The evaluated dispositions, branch ratios, and exception requests are recorded in the [implementation evidence](../openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/implementation-evidence.md) and [architecture review](../openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/architecture-review.md). P6-R08 makes this a binding 90% branch gate for each of these four classes, including `TradingLedger` and `BacktestRun`; the architecture review records that scope decision. Parent §4.6 lists eight legacy outputs and omits `fills.csv`; P4-R10 and the shipped serializer define the nine-artifact suite checked by P6-R02.

### Packaged P4 peak-RSS baseline

```sh
python3 scripts/p6/measure_rss.py \
  --prepared-dir target/p6-evaluation/prepared \
  --output-dir target/p6-evaluation/rss
```

`/usr/bin/time -v` wraps the packaged replay JVM directly inside the verified network namespace. The report records fixture rows/bytes, elapsed runtime, the exact command, Java identity, JAR digest, and peak resident memory. Retain `time.txt`, logs, `results/run-0001` artifacts, and `rss-measurement.json` in the revision/executable evidence bundle. The observed baseline and its single-fixture memory limitations are recorded in the [implementation evidence](../openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/implementation-evidence.md).

### Strict-configuration probes

After preparation, run the packaged namespace probes:

```sh
python3 scripts/p6/run_configuration_probes.py \
  --prepared-dir target/p6-evaluation/prepared \
  --output-dir target/p6-evaluation/config-probes
```

The probe report covers `trading`, `trading.market-data`, `trading.backtesting`, `trading.strategies`, and `trading.strategies.jadecap`, with a valid control and one unknown-field negative per namespace. The command passes only on a runtime carrying the separately approved strict-configuration correction (`fix-p6-r11-strict-config-rejection`, commit `1ee02fe6159515b48fa2d7878497a0488abd8519`), which has landed and is verified 5/5 on the final evaluated revision; the observed dispositions are recorded in the [implementation evidence](../openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/implementation-evidence.md).

## Final evidence record

The evaluated revision's compact record is [`implementation-evidence.md`](../openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/implementation-evidence.md) and the detailed findings are in [`architecture-review.md`](../openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/architecture-review.md). The full bundle is committed at `openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/evidence-bundle.tar.gz` with SHA-256 `020cb690d4ae6695b14cc5f795d6efade3e850adcd5512a4546389634b16e2e6` and itemized by [`evidence-bundle-manifest.json`](../openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/evidence-bundle-manifest.json) (relative paths, sizes, and SHA-256 digests). A developer-local copy of the original capture is keyed by evaluated revision and executable digest at:

```text
~/.local/share/melg-trading-platform/p6-evidence/7ffbc74a1ce652e2445621a94977fb3e5b7ea124/a9aefbb82d4666df9cd5e3c4d06ee7b28ba9b3adb86fa42480c0f6fd271903e7/
```

The bundle contains verification logs/XML/SBOM, the coverage-gate logs and the maintainer-approved [`coverage-exceptions.json`](../openspec/changes/archive/2026-12-18-p6-evaluation-reproducibility-architecture-review/coverage-exceptions.json), preparation and descriptor inventory, six packaged replay runs, strict-configuration probe results, RSS measurement, and offline smoke/sensitivity logs. The compact record holds the reviewed revision, executable identity, verdict, and dispositions. Final verdict: **GO** at revision `7ffbc74a1ce652e2445621a94977fb3e5b7ea124` (exit decision only). Synthetic architectural proof only; no paper/live trading or historical validation is authorized.
