# Spec Delta

## ADDED Requirements

### Requirement: P4-R18a Strategy target modification and rejection feedback

After a valid actual fill the TTFM profile SHALL emit its recomputed whole-position 2R target through the strategy output's additive `TargetModification` request; the simulator validates and applies it without the strategy accessing orders. An armed strategy SHALL accept one idempotent `REJECTED` report carrying the arbitration or risk reason, consume the setup, and not resubmit unchanged evidence. The exact-match strategy API version advances to `2` with in-repo providers updated. When P4 configuration is bound, the installed TTFM profile SHALL use the configured contract ID, tick size, and backtest quantity from validated instrument facts and `trading.backtesting` rather than legacy defaults.

#### Scenario: Actual-fill target recomputation emits a modification request

- **GIVEN** a stop at 21498 and objective at 21504.75 with an injected full fill at 21500.25
- **WHEN** the fill report is processed
- **THEN** room passes at equality, the 2R target is 21504.75 rather than the planned-entry target, and the strategy emits a `TargetModification` carrying 21504.75 for the simulator

#### Scenario: Actual-fill room failure keeps the exit request path

- **GIVEN** a stop at 21498 and objective at 21504 with an injected full fill at 21500.25
- **WHEN** the fill report is processed
- **THEN** one attempt is counted, room 3.75 below required 4.50 requests exit, protection is retained in EXIT_PENDING, and no valid target modification is emitted

#### Scenario: Arbitration or risk rejection clears armed state idempotently

- **GIVEN** an armed setup whose intention loses arbitration or is rejected by risk validation at watermark W
- **WHEN** the queued `REJECTED` report is delivered in the strategy input at the next watermark, including duplicate delivery of that report
- **THEN** the strategy records the stated reason, consumes the setup without consuming the fill allowance, does not resubmit unchanged evidence, and transitions state at most once

#### Scenario: Configured contract tick and quantity flow into emitted intents

- **GIVEN** a P4 run configured with a non-default contract ID, tick size, and quantity
- **WHEN** the TTFM profile arms and emits an intention
- **THEN** the intention carries the configured contract ID, tick-aligned prices for the configured tick, and the configured quantity, and risk validation accepts them

#### Scenario: Exact strategy API version requires 2

- **GIVEN** providers declaring strategy API version `"1"` and `"2"`
- **WHEN** the strategy run plan is validated
- **THEN** version `"1"` is rejected as incompatible and version `"2"` is accepted, with in-repo TTFM and synthetic providers declaring `"2"`
