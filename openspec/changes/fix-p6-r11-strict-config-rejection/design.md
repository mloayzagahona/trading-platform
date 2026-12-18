# Design

## Context

See [proposal.md](proposal.md) for motivation. P6-R11 requires packaged-CLI unknown-field rejection before replay across every supported trading configuration namespace, each with a valid control and a single-unknown-field negative. Today only `trading.backtesting` rejects unknown keys; the other four namespaces accept typos silently.

Observed implementation:

- `TradingApplication.application()` binds every namespace in a single `application.addInitializers` callback that runs before context refresh: `TradingProperties` via `bindOrCreate`, `BacktestingProperties` via `bindBacktesting` (which already does a raw-map unknown-key check), `StrategyProperties` and `MarketDataProperties` via plain `binder.bind` (both ignore unknown fields by default), and JadeCap installation only when the profile is enabled.
- `BacktestingProperties` establishes the strict pattern: a `KNOWN_KEYS` list, `rejectUnknownKeys(Map<String, ?> raw)` with kebab-case normalization, and `MarketDataInputException.forProperty(prefix + "." + key, "unknown backtesting property")` for diagnostics.
- The P6 probe harness (`scripts/p6/run_configuration_probes.py`) defines five namespaces with `unknownField` substrings `unknown-root-field`, `timeframess`, `unknown-backtesting-property`, `enabled-profile-idss`, and `unknown-jadecap-property`. A negative passes when the process exits nonzero, the combined stdout+stderr contains the field name plus one of `unknown` / `failed to bind` / `unsupported` / `invalid` / `property`, no snapshot or `ReplayCompleted` appears, and zero result entries or completed run directories are produced.
- Empirical Binder verification (Spring Boot 4.2.0 / Spring Framework 7.1.0, jshell): binding a parent prefix to `Map<String, Object>` renders child namespaces as nested map keys (root `trading` yields `mode`, `market-data`, `backtesting`, `strategies`), leaf namespaces bind flat, and an absent prefix reports `isBound() == false`. Indexed list syntax (`enabled-profile-ids[0]=X`) is normalized by the Binder to the canonical key `enabled-profile-ids`, so raw-map checks do not false-reject it.

## Goals / Non-Goals

**Goals:**

- Every supported namespace rejects a single unknown field before replay starts, with a diagnostic identifying the field.
- All currently valid configurations, probes, and tests keep passing unchanged.
- Rejection evidence is reproducible both in-process (startup order) and via the packaged CLI (probe harness).

**Non-Goals:**

- Changing `trading.backtesting` behavior or its diagnostic wording.
- Adding properties, defaults, or new validation rules to any namespace.
- P6 coverage exceptions, evidence refresh, or the GO decision (P6 closeout work).

## Decisions

### 1. One generic raw-map check driven by per-namespace `KNOWN_KEYS`

Add a package-private `KNOWN_KEYS` constant to each owning type and one generic private helper in `TradingApplication`:

```java
private static void rejectUnknownKeys(
    Binder binder, String prefix, List<String> knownKeys)
```

The helper binds the prefix to `Map<String, Object>`, skips absent namespaces (`isBound() == false`), normalizes raw keys with the existing kebab-case rule, and throws `MarketDataInputException.forProperty(prefix + "." + rawKey, "unknown " + namespace + " property")` for any key outside `KNOWN_KEYS`. The namespace label is derived as the prefix segment after the last `.`.

Alternative: replicate `BacktestingProperties.rejectUnknownKeys` on each of the four types. Rejected because it duplicates the same loop four times with no behavioral difference; the `KNOWN_KEYS` inventory stays next to each record where the contract is discoverable, while one helper owns the binding and diagnostic shape. `BacktestingProperties` itself is left untouched to keep the diff minimal.

### 2. Known-key inventory

| Namespace | `KNOWN_KEYS` |
| --- | --- |
| `trading` | `mode`, `market-data`, `backtesting`, `strategies` |
| `trading.market-data` | `start`, `end`, `csv-path`, `instrument-metadata-path`, `calendar-path`, `contract-id`, `timeframes`, `calendar-revision`, `results-directory` |
| `trading.strategies` | `enabled-profile-ids`, `jadecap` |
| `trading.strategies.jadecap` | `location-lookback` |

The root inventory must include the four child prefixes because the raw map of `trading` renders nested namespaces as keys (verified empirically). `jadecap` is a key of the `trading.strategies` raw map, not a field of `StrategyProperties`; its own namespace is checked separately.

### 3. Check placement: each namespace checked immediately before its typed binding

Wire the calls into the existing initializer in binding order: root check before `bindOrCreate(TradingProperties)`, then the existing `bindBacktesting` (unchanged), then the strategies check before `StrategyProperties` binding, the market-data check before `MarketDataProperties` binding, and the jadecap check before `JadeCapInstallation.enabled`/`install`. Every typed binding already ignores unknown fields, so the raw check must precede it; running before refresh preserves the existing guarantee that no market-data source opens for an invalid configuration.

### 4. Jadecap rejection is unconditional

Check `trading.strategies.jadecap` even when the JadeCap profile is not enabled. Rationale: jadecap is a supported configuration namespace per the P6-R11 inventory, and silently ignoring a typo there is exactly the defect class P6-R11 targets; the probe base arguments always enable JadeCap, so both placements pass the probes, but unconditional rejection is simpler and more predictable. A valid-but-unused `location-lookback` remains silently ignored (no behavior change); only unknown keys fail.

### 5. Diagnostic shape matches the probe matcher

`MarketDataInputException.forProperty` renders `property=<full dotted path> <reason>`, e.g. `property=trading.market-data.timeframess unknown market-data property`. The full path contains the probe's `unknownField` substring (`timeframess`), and the reason contains `unknown`, satisfying `error_context_matches` for all five namespaces. Raw keys are reported as given (camelCase inputs keep their spelling), matching `BacktestingProperties` behavior.

### 6. Absent namespaces stay optional

Root, market-data, strategies, and jadecap namespaces may be entirely absent (P0 in-memory fixture path, optional market-data binding). The helper skips unbound prefixes, so P0 and partial configurations are unaffected; only namespaces actually present in the environment are validated.

## Risks / Trade-offs

- **False rejection of valid configurations** — mitigated by the empirical Binder verification (nested namespaces, indexed lists, absent prefixes) and by the valid controls: the existing P0/P4/P5 test suites plus the packaged valid probe must all keep passing.
- **Diagnostic drift from the probe matcher** — mitigated by mirroring the backtesting diagnostic verbatim and re-running the probe harness against the packaged CLI as a task in this change.
- **Kept duplication** — `kebabCase` gains a third copy in `TradingApplication`; consistent with the existing per-record duplication and avoided to keep the change additive.

## Testing

- `P6StrictConfigurationTest` (in-process, counting `BarSource`): keep the valid control and the backtesting negative; add root, market-data, strategies, and jadecap negatives built from `P4FixtureReplayTest.p4Args`, each asserting a thrown failure whose message contains the unknown field, zero source opens, and an empty results directory.
- `TradingApplicationTest` (CLI): add one rejection test per new namespace using the existing `assertStartupFailsWith`/`assertResultsEmpty` helpers, proving nonzero exit, a field-identifying diagnostic, and no artifacts.
- Regression: full `./mvnw -B verify` (formatting, Error Prone, tests, architecture checks, coverage gate) plus `python3 -m unittest discover -s scripts/p6`.
- Packaged verification: re-run `scripts/p6/run_configuration_probes.py` on the new clean revision; all five namespaces must report PASS.