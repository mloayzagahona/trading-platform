# Tasks

## 1. Strict rejection implementation

- [x] 1.1 Add package-private `KNOWN_KEYS` constants: `TradingProperties` (`mode`, `market-data`, `backtesting`, `strategies`), `MarketDataProperties` (its nine kebab-case fields), `StrategyProperties` (`enabled-profile-ids`, `jadecap`), `JadeCapInstallation` (`location-lookback`).
- [x] 1.2 Add the generic `rejectUnknownKeys(Binder, String prefix, List<String> knownKeys)` helper to `TradingApplication` (bind raw map, skip absent namespaces, kebab-case normalize, throw `MarketDataInputException.forProperty` with `unknown <namespace> property` reason).
- [x] 1.3 Wire checks into the initializer: root before `bindOrCreate`, strategies before `StrategyProperties` binding, market-data before `MarketDataProperties` binding, jadecap before `JadeCapInstallation.enabled`/`install`. Leave `bindBacktesting` untouched.

## 2. Tests

- [x] 2.1 Extend `P6StrictConfigurationTest` with root, market-data, strategies, and jadecap negatives (built from `P4FixtureReplayTest.p4Args`): assert thrown failure mentions the unknown field, counting source never opens, results directory stays empty; keep the valid control passing.
- [x] 2.2 Add CLI rejection tests to `TradingApplicationTest` for the four new namespaces using `assertStartupFailsWith`/`assertResultsEmpty`.
- [x] 2.3 Confirm P0 no-args, P4 replay, and P5 JadeCap tests remain green (covered by the full suite in 3.2).

## 3. Verification and revision

- [x] 3.1 Run `python3 -m unittest discover -s scripts/p6 -p 'test_*.py'` (18 tests OK).
- [x] 3.2 Run `./mvnw spotless:apply` then `./mvnw -B verify` (Java 25) — BUILD SUCCESS, all gates green.
- [ ] 3.3 Commit the correction on a clean revision and record the resulting 40-char SHA.
- [ ] 3.4 Re-run `scripts/p6/run_configuration_probes.py` against the packaged CLI on the new revision; all five namespaces (valid control + negative) must report PASS.

## Out of scope (P6 closeout, after this change lands)

- Coverage exceptions file for `ExecutionSimulator`, `TradingLedger`, `BacktestRun` citing the new revision.
- Full P6 evidence refresh (coverage, packaged pairs, RSS) and maintainer GO decision recording.