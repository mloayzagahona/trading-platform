# Proposal

## Why

P0–P5 provide the synthetic backtesting implementation, but their archived evidence does not establish a current, reproducible POC exit decision. P6 consolidates affirmative acceptance evidence, independent packaged replay, accounting sensitivity, and architecture findings against one evaluated revision.

Authority: [P6 standalone EARS specification](../../../../specifications/TradingPlatform-POC-P6-Evaluation-Reproducibility-Architecture-Review-EARS-Specification.md).

## What Changes

- Add an evaluation evidence contract covering all 20 parent requirements and P6-R01–R11, with explicit `PASS`, `FAIL`, and `NOT VERIFIED` verdicts.
- Add synthetic evaluation fixtures, assertions, and commands for three independent offline replay pairs, four-way strategy composition, cost and ambiguity sensitivity, traceability, and failure publication.
- Record executable/input/configuration identities, full-suite coverage, peak RSS, and architecture/native-rule findings for the evaluated revision.
- Inventory strict-configuration checks across all supported namespaces and track the known rejection defect as a blocker until a separately approved correction is verified.
- Publish a compact evidence record and retrievable build artifacts supporting a synthetic-only `GO` or `NO-GO` recommendation.

P6 preserves production behavior, frozen P3/P4 inputs, accepted traces, policies, and serializers. Production defect fixes, historical research, broker connectivity, paper trading, and live orders are outside this change.

## Capabilities

### New Capabilities

- `poc-evaluation`: Reproducible synthetic POC evaluation, acceptance evidence, architecture assessment, and exit-decision rules.

### Modified Capabilities

None. Existing runtime contracts remain authoritative; this capability governs how their acceptance is demonstrated. The strict-configuration production correction requires its own approved change.

## Impact

- Evaluation additions primarily affect `trading-app` and `trading-backtesting` tests, synthetic fixture generation, evaluation commands, and documentation.
- Reuse existing market-data digest checks, P3 regression/SPI evidence, P4 accounting tests, and P5 real-provider composition fixtures.
- Reference existing Java 25 Maven verification, aggregate JaCoCo XML, architecture checks, runtime SBOM, and Linux network-disabled replay facilities.
- No new runtime dependency, public API, report schema, or production behavior change is proposed.
- Final `GO` depends on verified strict-configuration correction and any required maintainer coverage exceptions; the evaluation may complete with an evidenced `NO-GO`.
