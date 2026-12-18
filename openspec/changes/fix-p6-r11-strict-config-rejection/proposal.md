# Proposal

## Why

P6-R11 (strict configuration acceptance) currently fails: unknown-field rejection is implemented only for `trading.backtesting`. The remaining supported namespaces — root `trading`, `trading.market-data`, `trading.strategies`, and `trading.strategies.jadecap` — silently accept typos (for example `timeframess`, `enabled-profile-idss`, `unknown-root-field`, `unknown-jadecap-property`) and the packaged run proceeds as if the configuration were valid, opening a market-data source and completing a replay. The archived P6 change explicitly deferred this production correction to its own approved change; this change is that correction.

## What Changes

- Reject unknown keys in the four remaining configuration namespaces before their typed binding, mirroring the established `BacktestingProperties` strict contract.
- Wire every namespace check into the existing `TradingApplication` initializer so rejection happens before context refresh and before any market-data source opens.
- Keep `trading.backtesting` behavior unchanged; add no new properties, defaults, or validation rules.
- Extend the in-process startup-order test and the CLI rejection tests so all five namespaces are covered by a valid control and a single-unknown-field negative.

## Capabilities

No spec delta. Strict cross-namespace configuration acceptance is already required by P6-R11 in `poc-evaluation`, and the runtime namespaces are covered by the existing P1-R01 and P4-R01 requirements; this change corrects the implementation to satisfy them.

## Impact

- **Code areas:** `trading-app` composition (`TradingApplication`, `TradingProperties`, `MarketDataProperties`, `StrategyProperties`, `JadeCapInstallation`) and `trading-app` tests.
- **Existing APIs:** none changed; reuses the `MarketDataInputException.forProperty` diagnostic contract.
- **Compatibility:** valid configurations are unaffected — every currently passing probe, control, and test keeps passing. Configurations containing typos in the four newly strict namespaces now fail startup with a field-identifying diagnostic instead of running.
- **Evaluation:** after this change lands, the P6-R11 probe inventory is re-run against a fresh clean revision. Coverage exceptions, the full P6 evidence refresh, and the maintainer GO decision are handled in the P6 closeout, not here.