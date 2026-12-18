# Market Data Platform CSV POC — OpenSpec package v0.1
Proposed spec only. No source code, provider datasets, credentials or executed tests.

## Contents
- docs/MarketDataPlatform-CSV-POC-Specification-v0.1.md — 13-section master.
- openspec/changes/add-csv-market-data-poc/ — proposal, design, tasks, 7 capability deltas, 9 milestone EARS specs, 7 ADRs, RTM and acceptance catalog.
- openspec/config.yaml and CLAUDE.md — standalone guidance, merge rather than overwrite existing versions.

## Integration
Extract into a temporary directory. Review capability names against existing openspec/specs; copy only the new change folder and master document into your existing repository. Merge config/CLAUDE guidance manually. Existing baseline specs are not included or changed. From repository root with OpenSpec installed, run:
```sh
openspec validate add-csv-market-data-poc --strict
```
Resolve conflicts before implementation; do not archive unapplied changes. Real API calls are gated by account-specific permission. All tasks unchecked.

## Validation status
Packaging checks verify all 26 unique requirements, 52 scenarios, one RTM row and a milestone assignment per requirement, matching standalone and packaged master, and ZIP integrity. OpenSpec CLI execution is not claimed unless noted in validation report.
