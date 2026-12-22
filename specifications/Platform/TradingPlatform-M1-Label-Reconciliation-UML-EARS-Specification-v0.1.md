# TP-M1.2 task 2.2 vendor-label reconciliation and data-quality evidence: UML + EARS

## 0. Document metadata

`SPEC-M1-LBL-001` v0.1 **DRAFT**. Task 2.2 preserves vendor `session_end_date`, reconciles it against the pinned calendar, and records the result in `data-quality.json`. The scope includes synthetic verification and an authorized licensed Massive acquisition for reconciliation evidence. Approval of the five decisions below does not approve this draft or certify a snapshot.

| Attribute | Value |
|---|---|
| Specification ID | `SPEC-M1-LBL-001` |
| Version | 0.1 |
| Date | 2026-12-22 |
| Status | DRAFT |
| Milestone / task | TP-M1.2 task 2.2, label reconciliation against the pinned calendar |
| Execution mode | Local `BACKTEST`. Synthetic verification first, then opt-in licensed acquisition after the existing rights and readiness checks pass. |
| Parent specification | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md) |
| Related specification | [SPEC-M1-CAL-001 calendar identity](TradingPlatform-M1-Canonical-M1-Calendar-Identity-UML-EARS-Specification-v0.1.md) |
| Plan | [2026-12-21 TP-M1 execution plan](../../docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md) task 2.2 row (line 110) |

| Source | Authority and evidence |
|---|---|
| S1 | [TP-M1 execution plan](../../docs/plans/2026-12-21-tp-m1-historical-backtesting-plan.md) task 2.2 row (line 110): "preserve vendor `session_end_date` provenance during Massive parsing; reconcile vendor labels and approved calendar sessions; emit `data-quality.json` with discrepancy records and block unresolved ambiguity; cover Thanksgiving 2,295-candle group, Nov 11–12 short groups, Nov 1 DST, and Nov 27 ~13:15-ET close anomaly synthetically and on licensed data — deliverable: `data-quality.json` reconciliation — verify: T08–T10". |
| S2 | [M1 Historical Backtesting Specification v0.1](TradingPlatform-M1-HistoricalBacktesting-Specification-v0.1.md): §4.3 canonical field table (`session_end_date` row, line 164: "Preserve as vendor provenance; derive canonical session_date independently"); §4.4 calendar and aggregation (line 177: "Preserve vendor labels and record any mapping discrepancy with evidence; do not assume all anomalies are errors or holidays"); TP-M1-R07 (line 394), TP-M1-R08 (line 395), tests T08–T10 (lines 476–478), artifact table (line 539). |
| S3 | [TP-M1.2 certify-and-publish plan](../../docs/plans/2026-12-22-tp-m1-certify-and-publish-plan.md) §4 row 2.2 (line 81) and §5 review focus (lines 90–95). |
| S4 | [TP-M1.0 preflight evidence](../../docs/plans/2026-12-21-tp-m1-preflight-evidence.md) §4.2–§4.4 (lines 118–140): Thanksgiving 2,295-candle group, Nov 11–12 short groups, Nov 1 DST, Nov 27 ~13:15-ET close; D04 "pinned calendar supersedes vendor session labels". |
| S5 | [Calendar provenance evidence](../../docs/plans/2026-12-21-tp-m1-calendar-provenance-evidence.md): pinned `data/licensed/calendar.yaml` (`version: CME-MNQ-2026-12-21`, SHA-256 `d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860`; 85 sessions Sep–Dec 2026; verified against live Massive `/futures/v1/schedules`). |
| S6 | Massive Futures Aggregate Bars documentation (`GET /futures/v1/aggs/{ticker}`): `results[].session_end_date` is the trading date the session settles on, "in YYYY-MM-DD format"; a session opens the evening before; `window_start` is the candle start timestamp. |
| S7 | Codebase evidence: [MinutePages](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/MinutePages.java) parses and preserves vendor labels. [RangeFetchLoop](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/RangeFetchLoop.java) carries labels through collection, archive adoption, and replay. [LabelReconciliation](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/LabelReconciliation.java) and [DataQualityReport](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/DataQualityReport.java) exist in the working tree as standalone components. [AcquisitionRunner](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionRunner.java) still goes from fetch to canonicalization without calling them. |
| S8 | [Task 2.1 calendar identity specification](TradingPlatform-M1-Canonical-M1-Calendar-Identity-UML-EARS-Specification-v0.1.md). |
| S9 | User-supplied observations from the read-only licensed diagnostic, 2026-12-22. The query for MNQZ6 minute bars used the UTC window `[2026-11-01T00:00:00Z, 2026-12-01T00:00:00Z)` and returned 28,395 bars. Every bar mapped uniquely to the pinned calendar and every vendor label matched its calendar trading day. See §8.3 for the four reference cases. The count applies to the diagnostic query, not the trading-date acquisition window in OD-5. |
| S10 | User authorization for licensed Massive acquisition after synthetic checks and the existing rights and readiness checks pass. The user confirmed OD-1 through OD-5 and supplied the local credential source. |
| S11 | Existing boundaries: [CalendarSession](../../trading-market-data/src/main/java/com/melg/trading/marketdata/calendar/CalendarSession.java) rejects same-day overlaps; [TradingDateBounds](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/TradingDateBounds.java) rejects overlaps across selected dates; [ScheduleRules](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/ScheduleRules.java) freezes intervals clipped to the acquisition range. [TpM1Acquisition](../../trading-app/src/main/java/com/melg/trading/app/marketdata/TpM1Acquisition.java) checks entitlement and readiness before provider access and rechecks them during collection. [AcquisitionFiles](../../trading-market-data/src/main/java/com/melg/trading/marketdata/acquisition/AcquisitionFiles.java) replaces evidence atomically and then syncs the directory. |

**Source status.** Confirmed requirements come from the milestone sources or the user's decisions. Derived requirements trace to a confirmed obligation in §10. S9 is observed evidence, not an acceptance result or a fixed count for future requests.

**Open decisions and assumptions.**

- **OD-1 Vendor-label provenance (confirmed).** Keep the label separately from each canonical minute bar, keyed by contract and bar start. Massive rows require a valid label. Legacy fixture rows without a label remain unlabeled.
- **OD-2 Report location (confirmed).** Write atomically to `<acquisitionRoot>/quality/<planId>/<datasetId>/data-quality.json`. Use owner-only file permissions and reject symbolic links. The report sits outside the canonical M1 artifact directory.
- **OD-3 Blocking boundary (confirmed).** Unresolved calendar mapping returns `QUALITY_BLOCKED` with `MD_LABEL_UNRESOLVED`. Conflicting labels for the same bar prevent acquisition from continuing; the existing input-error distinction is `MD_RESPONSE_INVALID` before reconciliation. Once calendar mapping is unique, a label mismatch, multi-day span, or observed shortfall is evidence for the report.
- **OD-4 Observed shortfall (confirmed).** Report the Nov 11 and Nov 12 shortfalls as `OBSERVED_BARS_BELOW_SCHEDULED`. Coverage classification stays with task 2.6, and the existing `MD_COVERAGE_UNRESOLVED` gate still applies.
- **OD-5 Licensed acquisition (confirmed).** After synthetic end-to-end checks pass, the operator may run the authorized Massive acquisition for the Oct 30 trading day and the November 2026 trading days with the pinned calendar. The run requires independently verified entitlement, storage, and purge evidence for the actual account, date range, dataset, and host. The operator supplies `MASSIVE_API_KEY` through the process environment from `/tmp/opencode/massive.env` (mode `0600`). Licensed output stays under the approved, gitignored `data/licensed/` area. Only sanitized counts and boundaries enter committed evidence.
- **Assumption.** Reconciliation uses the frozen `AcquisitionPlan.sessionsFor(candidate)` list (one `OpenSession` per pinned-calendar interval, including two entries for trading day 2026-11-27; S7 `ScheduleRules.openSessions`), which is the plan-time projection of the pinned calendar; no additional calendar parsing is introduced at reconciliation time.
- **Existing calendar validation.** The calendar rejects intervals that overlap within a trading day, and the selected range rejects overlaps across trading days before acquisition. Reconciliation counts distinct trading days defensively if a supplied frozen plan still contains competing mappings. Split or adjacent intervals on one trading day are valid (S11).

## 1. Use case definitions

| ID | Primary actor and trigger | Platform responsibility and supporting dependencies |
|---|---|---|
| UC-M1LBL-001 | The acquisition path receives Massive aggregate pages for a frozen plan and parses minute rows. | Require and capture each row's `session_end_date` as vendor provenance, carry it with the parsed bar, and reject malformed/missing labels in Massive-shaped rows with `MD_RESPONSE_INVALID`. Dependencies: `MinutePages`, `RangeFetchLoop`, `AcquisitionFiles`. |
| UC-M1LBL-002 | The acquisition runner reconciles the collected bars and labels against the approved calendar before canonicalization. | Map every observed bar's UTC start to the unique approved calendar session trading day; preserve both vendor label and canonical trading day; collect session evidence, discrepancy records, and unresolved mappings; block on unresolved ambiguity with `MD_LABEL_UNRESOLVED`. Dependencies: `AcquisitionPlan.OpenSession`, `AcquisitionRunner`. |
| UC-M1LBL-003 | The reconciliation result must be recorded as durable evidence for the dataset. | Atomically write `quality/<planId>/<datasetId>/data-quality.json` with schema, identity, calendar identity, status, session evidence, discrepancy records, and unresolved records; write it for both RECONCILED and BLOCKED outcomes before canonicalization or staging. Dependencies: `AcquisitionFiles.write`. |
| UC-M1LBL-004 | The authorized verifier requests licensed acquisition after synthetic verification. | Apply the existing rights and readiness checks, then use the pinned calendar to reconcile licensed Massive rows and emit `data-quality.json`. The verifier compares the report with the four reference cases and retains sanitized evidence. |

**Exclusions.** Task 2.2 applies to direct collection, including checkpoint resume and archive replay for that collection. It does not add reconciliation or report obligations to refresh or refresh-recovery paths. The canonical M1 format and digests, calendar pinning, and existing coverage classification stay as they are. Aggregate derivation, publication, certification, and G2 are separate tasks.

## 2. Flow of events

### 2.1 Basic flows

| Step | Actor and platform interaction | Requirements |
|---|---|---|
| BF-M1LBL-01 | The platform reads each Massive minute row and preserves its valid `session_end_date` as vendor provenance. | REQ-M1LBL-001 |
| BF-M1LBL-02 | UC-M1LBL-001: `RangeFetchLoop` records each bar's vendor label under `contractId@barStart` as pages are accepted/merged, including archive replay/adoption. | REQ-M1LBL-002 |
| BF-M1LBL-03 | After fetching, the platform reconciles the bars and labels against the frozen plan. Each interval that contains the UTC bar start contributes its trading day. The platform assigns a trading day only if the matching intervals identify exactly one. | REQ-M1LBL-003 |
| BF-M1LBL-04 | The platform summarizes each mapped session. A matching label produces no label mismatch. Other discrepancies are recorded independently. | REQ-M1LBL-004, REQ-M1LBL-005, REQ-M1LBL-015, REQ-M1LBL-016 |
| BF-M1LBL-05 | After collection rechecks access, the platform writes `data-quality.json` with status `RECONCILED` before entering the existing canonicalization and coverage checks. Staging remains subject to those checks. | REQ-M1LBL-008, REQ-M1LBL-009, REQ-M1LBL-010 |

### 2.2 Alternative flows

| Branch | Guard and outcome |
|---|---|
| AF-M1LBL-001 | The vendor label differs from the canonical trading day (e.g. vendor labels a bar with the UTC date or another date). Both values are preserved; a `VENDOR_LABEL_MISMATCH` discrepancy is recorded per `(canonicalTradingDay, vendorLabel)` group with bar count and bounds; the calendar trading day maps the bar (D04) and the run continues. REQ-M1LBL-004. |
| AF-M1LBL-002 | A vendor label group spans more than one UTC date. The report records `VENDOR_LABEL_SPANS_MULTIPLE_UTC_DATES`. Session evidence always includes all scheduled intervals, including split sessions and early closes. REQ-M1LBL-005, REQ-M1LBL-015. |
| AF-M1LBL-003 | A vendor label groups uniquely mapped bars from more than one canonical trading day. The report records `VENDOR_LABEL_MULTIPLE_CALENDAR_SESSIONS` without changing any bar's mapping. REQ-M1LBL-016. |
| AF-M1LBL-004 | Observed bars for a calendar session are fewer than its scheduled minutes (e.g. Nov 11 1,260 of 1,380; Nov 12 1,320 of 1,380). An `OBSERVED_BARS_BELOW_SCHEDULED` discrepancy records `expectedScheduledMinutes`, `observedBars`, `missingMinutes`; no mapping is fabricated and the run continues to the unchanged coverage gate. REQ-M1LBL-006, REQ-M1LBL-010. |
| AF-M1LBL-005 | A legacy fixture page carries no vendor label. The report counts the bar as unlabeled. Absence alone is neither a mismatch nor a blocker for a legacy row. REQ-M1LBL-017. |
| AF-M1LBL-006 | An identical bar and label arrive twice. Existing deduplication keeps one bar and its label. REQ-M1LBL-002. |

### 2.3 Unwanted behavior and exception flows

| Branch | Guard and outcome |
|---|---|
| EX-M1LBL-001 | A Massive `results[]` row lacks `session_end_date`, carries a non-string, or carries an invalid date. The platform rejects the page with `MD_RESPONSE_INVALID` before accepting any bar from it. This also applies when the platform reparses a stored Massive page; only the legacy `rows` shape is exempt. REQ-M1LBL-018. |
| EX-M1LBL-002 | A bar's UTC start falls in no approved calendar session. The report records `NO_CALENDAR_SESSION` with the bar start, contract, and vendor label when present. The platform writes the report as `BLOCKED` and returns `QUALITY_BLOCKED` with `MD_LABEL_UNRESOLVED` before canonicalization or staging. REQ-M1LBL-007, REQ-M1LBL-008. |
| EX-M1LBL-003 | A bar's UTC start falls in intervals for competing approved trading days. The report records `MULTIPLE_CALENDAR_SESSIONS`. The platform writes the report as `BLOCKED` and returns the same outcome as EX-M1LBL-002. REQ-M1LBL-007, REQ-M1LBL-008. |
| EX-M1LBL-004 | A canonical artifact from an earlier run exists. The platform still writes the report at its separate path. Existing artifact reuse and verification rules apply. REQ-M1LBL-008, REQ-M1LBL-009. |
| EX-M1LBL-005 | Duplicate occurrences of an otherwise identical bar carry different vendor labels. The input fails with `MD_RESPONSE_INVALID` before reconciliation or staging. If the bar payload itself conflicts, the existing canonical minute conflict path takes precedence. REQ-M1LBL-009, REQ-M1LBL-012. |
| EX-M1LBL-006 | The report write or durability confirmation fails. The attempt does not reach canonicalization or staging. The final report path can contain a prior complete report, or a new complete report if the replacement succeeded before directory sync failed. Neither is evidence that the failed attempt succeeded. REQ-M1LBL-013. |
| EX-M1LBL-007 | Licensed rights or readiness checks fail. The platform rejects the acquisition attempt before requesting licensed data. REQ-M1LBL-014. |

### 2.4 UML interaction views

**SEQ-M1LBL-001. Parse and carry vendor labels**

```mermaid
sequenceDiagram
    participant Provider as Massive
    participant Platform as Trading Platform
    actor Operator

    Provider->>Platform: Minute rows with session_end_date
    alt Missing or invalid label, or conflicting labels for the same bar
        Platform-->>Operator: MD_RESPONSE_INVALID
    else Valid labels
        Platform->>Platform: Preserve label by contract and bar start
    end
```

**SEQ-M1LBL-002. Reconcile against the pinned calendar and emit evidence**

```mermaid
sequenceDiagram
    actor Operator
    participant Platform as Trading Platform
    participant Calendar as Frozen calendar
    participant Report as data-quality.json

    Operator->>Platform: Start acquisition
    loop each observed bar
        Platform->>Calendar: Resolve UTC bar start
        alt Unresolved mapping
            Platform->>Platform: Record unresolved reason
        else Unique mapping
            Platform->>Platform: Record session and compare vendor label
        end
    end
    Platform->>Report: Write complete report atomically
    alt Report write fails
        Platform-->>Operator: Acquisition fails before staging
    else Report is BLOCKED
        Platform-->>Operator: QUALITY_BLOCKED with MD_LABEL_UNRESOLVED
    else Report is RECONCILED
        Platform->>Platform: Apply existing coverage gate before staging
    end
```

**SEQ-M1LBL-003. Licensed diagnostic run (verification view)**

```mermaid
sequenceDiagram
    actor T as Authorized verifier
    participant H as Trading Platform
    participant M as Massive
    participant Q as data-quality.json

    T->>H: Request licensed acquisition with pinned calendar after synthetic verification
    H->>H: Check rights and readiness
    alt Check fails
        H-->>T: Deny without requesting licensed data
    else Checks pass
        H->>M: Request approved MNQZ6 minute bars
        M-->>H: Minute bars with vendor labels
        H->>Q: Write reconciliation report
        H->>H: Apply existing coverage gate
        H-->>T: Return acquisition outcome
        T->>Q: Verify counts and boundaries
    end
```

## 3. Special requirements

- **Calendar authority (D04).** The pinned calendar mapping (plan-dated `OpenSession` intervals) is authoritative for canonical trading days; vendor labels are preserved provenance and never override the calendar, nor are anomalies assumed to be errors or holidays (S2, S4).
- **No fabrication.** Missing labels, missing minutes, or absent sessions are never filled with synthetic bars, labels, or prices; missing minutes are reported as counts only.
- **Secret and price hygiene.** Diagnostics, logs, and committed evidence never contain `MASSIVE_API_KEY`, raw URLs, or licensed prices; the licensed run reads the key from the process environment in-process and writes licensed artifacts only under the gitignored `data/licensed/` tree.
- **Atomic evidence.** The final report path never exposes partially written JSON. The existing writer creates its temporary file with owner-only permissions and rejects symbolic links. An interrupted attempt can leave a temporary file, which is not a report. An error after replacement does not roll back a complete report.
- **Determinism.** Session evidence is sorted by contract and trading day. Discrepancies are sorted by type, contract, then affected trading day or vendor label. Unresolved records are sorted by bar start, then contract. JSON object keys are sorted. Identical plan, dataset identity, bars, and labels produce byte-identical reports.
- **Compatibility.** `MinuteBar`, the canonical M1 21-column layout and manifest/digests, `SCHEMA_VERSION`, `CalendarLoader`, D3 archive/checkpoint behavior, D4 publication, and D5 replay boundaries are unchanged; no new CLI or configuration property is added.
- **Verification.** Run synthetic acceptance checks before licensed acquisition. No timing or throughput target is added.

## 4. Preconditions

- **True preconditions:** the frozen `AcquisitionPlan` carries dated `OpenSession` intervals derived from the pinned calendar (`SingleContractPlanner.freeze` + `ScheduleRules.openSessions`, S7) and at least one contract candidate; bars are produced by the existing acquisition fetch path; `MASSIVE_API_KEY` (licensed run only) is in the process environment and the pinned calendar file/digest are approved (U1/U2 recorded 2026-12-21).
- **Runtime validation obligations:** Massive row label validity is validated at parse time; bar-to-session mapping uniqueness is validated at reconciliation time and must not be assumed from caller claims; the calendar identity (version/digest) is taken from the frozen plan, not re-derived.

## 5. Postconditions

- **Success (RECONCILED):** `quality/<planId>/<datasetId>/data-quality.json` exists atomically with status `RECONCILED`, every observed bar mapped to a unique calendar trading day, and all discrepancies recorded; existing canonicalization/coverage/staging behavior is unchanged.
- **Blocked (BLOCKED):** `data-quality.json` exists with status `BLOCKED` and unresolved entries; the run returns `QUALITY_BLOCKED`/`MD_LABEL_UNRESOLVED`; no canonical artifact is written and no stager is invoked.
- **Failure:** If parsing or label conflict rejects input, reconciliation does not start and a fresh report is not required. If writing the report fails, the host returns its existing sanitized I/O failure instead of a reconciliation outcome. The final report path holds only complete JSON, and the attempt makes no canonical artifact change.
- **Minimum guarantee:** no credential, raw URL, or licensed price value appears in logs, diagnostics, committed evidence, or `data-quality.json` (which contains counts, dates, timestamps, identity digests, and reason codes only).
- **Licensed evidence:** If the licensed acquisition reproduces the reported short groups and the missing minutes remain unresolved, the expected result is a `RECONCILED` report followed by `QUALITY_BLOCKED` from the coverage gate. The read-only diagnostic did not exercise that gate. Task 2.2 neither publishes a generation nor closes G2.

## 6. Extension points

| ID | Extension point |
|---|---|
| EP-M1LBL-001 | Task 2.6 coverage classification will consume the same `OBSERVED_BARS_BELOW_SCHEDULED` evidence to classify unknown/scheduled/no-trade/documented-halt minutes; no reconciliation contract change is required. |
| EP-M1LBL-002 | Task 2.5 aggregation uses the pinned-calendar trading day and interval bounds recorded in the session evidence; vendor labels remain provenance only. |
| EP-M1LBL-003 | A future dataset-manifest writer can reference `data-quality.json` by dataset/plan ID and digest; this specification does not create `dataset-manifest.json`. |
| EP-M1LBL-004 | Additional vendor label discrepancy types extend the discrepancy `type` vocabulary without changing the artifact envelope; each new type needs its own requirement/acceptance row. |

## 7. Business rules and invariants

| Rule / invariant | Statement | Requirements |
|---|---|---|
| BR-M1LBL-001 | Vendor provenance is the Massive `results[].session_end_date` value per bar; canonical trading day is the `AcquisitionPlan.OpenSession.tradingDate` of the unique session interval containing the bar's UTC start. Both are preserved side by side; the calendar is authoritative (D04). | REQ-M1LBL-001, REQ-M1LBL-003, REQ-M1LBL-004 |
| BR-M1LBL-002 | A vendor-label mismatch with a unique calendar mapping is reportable. Zero matches or competing trading days block reconciliation. Conflicting vendor labels for one bar are invalid input and prevent reconciliation from starting. | REQ-M1LBL-004, REQ-M1LBL-007, REQ-M1LBL-012 |
| BR-M1LBL-003 | The artifact envelope is stable: `schemaVersion` 1 with `planId`, `datasetId`, `source`, `account`, `rightsReference`, `contracts` (sorted array of `{root, contractId, ticker}` from the plan candidates), `calendarVersion`, `calendarDigest`, `status`, `summary`, `sessions`, `discrepancies`, `unresolved`; timestamps are UTC ISO-8601 instants; dates are ISO local dates; session/discrepancy/unresolved entries carry `contractId`. | REQ-M1LBL-008 |
| BR-M1LBL-004 | Evidence content is logical and price-free: no OHLCV values, raw payloads, or credentials; only counts, dates, instants, identifiers, and reason codes. | REQ-M1LBL-008 |
| BR-M1LBL-005 | The existing canonicalization coverage gate is unchanged and remains the only authority on unknown-minute coverage for canonicalization (`MD_COVERAGE_UNRESOLVED`). Label reconciliation neither supplies no-trade evidence nor changes coverage classification. | REQ-M1LBL-010 |
| INV-M1LBL-001 | Every observed bar appears in exactly one canonical session aggregate or one unresolved record; no bar is silently dropped. | REQ-M1LBL-003, REQ-M1LBL-007 |
| INV-M1LBL-002 | `status` is `BLOCKED` if and only if `unresolved` is non-empty; `summary.unresolvedBars` equals the sum of unresolved bar counts. | REQ-M1LBL-007, REQ-M1LBL-008 |
| INV-M1LBL-003 | For identical plan, dataset identity, bars, and labels, `data-quality.json` bytes are deterministic. | REQ-M1LBL-008 |
| INV-M1LBL-004 | No canonical M1 artifact bytes, manifest fields, or digests change because of this task; the licensed diagnostic does not publish or flip G2. | REQ-M1LBL-009, REQ-M1LBL-011 |

## 8. Domain and interface contracts

### 8.1 Logical terms

- **Vendor label:** `session_end_date` of a Massive futures aggregate row, a `LocalDate` in `YYYY-MM-DD`; null only when a legacy (`rows`-shaped) page has no such field.
- **Calendar session / canonical trading day:** a `tradingDay` and its declared intervals from the frozen plan; `AcquisitionPlan.sessionsFor(candidate)` returns one `OpenSession(tradingDate, range)` per interval (2026-11-27 has two entries with the same tradingDate).
- **Session evidence:** one entry per contract and calendar trading day with at least one uniquely mapped bar. Membership uses UTC instants in `[open, close)`. Scheduled minutes sum that day's frozen intervals after clipping to the acquisition range. Observed bounds refer to bar starts. A day with no mapped bars has no session entry or shortfall record in this report. The existing coverage gate still checks eligible minutes with no observations.
- **Discrepancy record:** typed evidence with `type`, affected dates/labels, counts and bounds, and a `resolution`/`disposition`; types: `VENDOR_LABEL_MISMATCH`, `VENDOR_LABEL_SPANS_MULTIPLE_UTC_DATES`, `VENDOR_LABEL_MULTIPLE_CALENDAR_SESSIONS`, `OBSERVED_BARS_BELOW_SCHEDULED`.
- **Unresolved record:** blocking mapping failure with `reason` (`NO_CALENDAR_SESSION`, `MULTIPLE_CALENDAR_SESSIONS`), `contractId`, `barStart`, and vendor label when present.

### 8.2 `data-quality.json` contract

| Contract | Inputs and observable outcomes |
|---|---|
| Location and write | `<acquisitionRoot>/quality/<planId>/<datasetId>/data-quality.json`, written with `AcquisitionFiles.write` (atomic replace, 0600, symlink-rejecting) after reconciliation and before canonicalization/staging, for both RECONCILED and BLOCKED outcomes. |
| Envelope | `schemaVersion` (int 1), `planId`, `datasetId`, `source`, `account`, `rightsReference`, `contracts` (array of `{root, contractId, ticker}` sorted by contractId), `calendarVersion`, `calendarDigest`, `status` (`RECONCILED`\|`BLOCKED`), `summary` (`bars`, `sessions`, `matchedBars`, `mismatchedBars`, `unlabeledBars`, `unresolvedBars`, `discrepancies`), `sessions` (array sorted by contractId then tradingDay), `discrepancies` (array, deterministic order), `unresolved` (array sorted by barStart, then contractId). |
| Session entry | `contractId`, `tradingDay`, `calendarIntervals` (`[{open, close}]` UTC ISO instants, plan order), `expectedScheduledMinutes`, `observedBars`, `unlabeledBars`, `vendorLabels` (sorted distinct), `utcDates` (sorted distinct `YYYY-MM-DD`), `firstBarStart`, `lastBarStart`. |
| Discrepancy entry | `type`, `contractId`, affected keys (`calendarTradingDay` and/or `vendorLabel`/`calendarTradingDays`), counts (`bars`, `expectedScheduledMinutes`, `observedBars`, `missingMinutes` as applicable), bounds (`firstBarStart`, `lastBarStart`, `utcDates` as applicable), and `disposition` (`CALENDAR_AUTHORITATIVE` for label discrepancies; `DEFERRED_TO_COVERAGE_CLASSIFICATION` for observed shortfall). |
| Unresolved entry | `reason`, `contractId`, `barStart`, and `vendorSessionEndDate` when present. Omit the vendor field for an unlabeled bar. |
| Error surface | Invalid labels and label-only duplicate conflicts yield `FAILED` with `MD_RESPONSE_INVALID` at the acquisition boundary. An unresolved mapping yields `QUALITY_BLOCKED` with `MD_LABEL_UNRESOLVED` after writing the `BLOCKED` report. Unknown coverage after a `RECONCILED` report yields `QUALITY_BLOCKED` with `MD_COVERAGE_UNRESOLVED`. |

### 8.3 Licensed diagnostic reference observations

| Case | Reported observation | Acceptance meaning |
|---|---|---|
| Thanksgiving group | Trading day `2026-11-27` has 2,295 bars across two intervals: `2026-11-25T23:00:00Z` to `2026-11-26T18:00:00Z`, and `2026-11-26T23:00:00Z` to `2026-11-27T18:15:00Z`. Bar starts span Nov 25, 26, and 27 UTC. | Preserve one trading day and both intervals. Record a multi-UTC-date discrepancy without a label mismatch. |
| Nov 11–12 short groups | Nov 11 has 1,260 of 1,380 scheduled minutes observed; Nov 12 has 1,320 of 1,380. | Report shortfalls of 120 and 60 minutes, respectively. A shortfall alone does not establish a halt, closure, or no-trade interval. |
| Nov 1 DST switch | Trading day `2026-11-02` opens at `2026-11-01T23:00:00Z`, or 18:00 at offset `-05:00`. The Oct 30 trading day's open uses `-04:00`. | Use the effective offset. Keep the Nov 1 UTC opening assigned to the Nov 2 trading day. |
| Nov 27 early close | The second interval closes at `2026-11-27T18:15:00Z`, or 13:15 at offset `-05:00`. | Exclude the close instant from the session. The early close is a calendar boundary, not a label mismatch. |

### 8.4 EARS requirements

| ID | Provenance | Obligation |
|---|---|---|
| REQ-M1LBL-001 | Confirmed S1, S2 §4.3, S6 | WHEN the Trading Platform accepts a Massive minute row, it shall preserve the row's `session_end_date` as the bar's vendor label. |
| REQ-M1LBL-002 | Derived from S1 and S2 §4.3; provenance must survive recovery | WHEN the Trading Platform deduplicates or recovers a collected bar, it shall retain its vendor label with the same contract and UTC bar start. |
| REQ-M1LBL-003 | Confirmed S1, S2 §4.4, S4 D04 | WHEN an observed bar's UTC start has a unique mapping to an approved calendar trading day for its contract, the Trading Platform shall assign that trading day to the bar using half-open intervals `[open, close)`. |
| REQ-M1LBL-004 | Confirmed S1, S2 TP-M1-R08 | WHEN a bar's vendor label differs from its canonical trading day, the Trading Platform shall record a nonblocking `VENDOR_LABEL_MISMATCH` discrepancy per contract, canonical trading day, and vendor label, with bar count, first and last bar start, and disposition `CALENDAR_AUTHORITATIVE`. |
| REQ-M1LBL-005 | Confirmed S1, S2 §4.4, S4 §4.2 | WHEN a vendor label for a contract groups mapped bars whose starts span multiple UTC dates, the Trading Platform shall record a `VENDOR_LABEL_SPANS_MULTIPLE_UTC_DATES` discrepancy with the dates, bar count, and bounds, with disposition `CALENDAR_AUTHORITATIVE`. |
| REQ-M1LBL-006 | Confirmed S1 and OD-4, S2 §4.4 | WHEN a reported session has fewer mapped bars than the scheduled minutes in its frozen intervals, the Trading Platform shall record `OBSERVED_BARS_BELOW_SCHEDULED` with `expectedScheduledMinutes`, `observedBars`, the difference as `missingMinutes`, and disposition `DEFERRED_TO_COVERAGE_CLASSIFICATION`. |
| REQ-M1LBL-007 | Confirmed S1, S2 TP-M1-R07 and TP-M1-R08 | IF an observed bar has no approved calendar match or maps to competing trading days, THEN the Trading Platform shall return `QUALITY_BLOCKED` with `MD_LABEL_UNRESOLVED` before canonicalization or staging. The report contract records the affected bar and reason. |
| REQ-M1LBL-008 | Confirmed S1 task 2.2 deliverable, S2 §9 artifact table | WHEN reconciliation completes for either outcome, the Trading Platform shall atomically write `data-quality.json` under `<acquisitionRoot>/quality/<planId>/<datasetId>/` with the envelope, session evidence, discrepancy records, and unresolved records of §8.2 deterministically ordered and free of credentials, raw payloads, and price values. |
| REQ-M1LBL-009 | Derived S7 canonical/coverage/staging anchors, S8 precedent | The Trading Platform shall leave `MinuteBar`, the canonical M1 21-column layout, manifest fields, `metadataDigest`/`logicalDigest`, `SCHEMA_VERSION`, the pinned calendar, D3 archive/checkpoint behavior, and D4/D5 contracts unchanged, and shall add no new CLI or configuration property. |
| REQ-M1LBL-010 | Confirmed S3 §5, S7 `AcquisitionRunner.canonicalize` | IF the existing coverage check finds unknown eligible minutes, THEN the Trading Platform shall return `QUALITY_BLOCKED` with `MD_COVERAGE_UNRESOLVED`, even if the label report is `RECONCILED`. |
| REQ-M1LBL-011 | Confirmed S1, OD-5, S10 | WHEN an authorized operator requests the licensed reconciliation acquisition and rights and readiness checks pass, the Trading Platform shall apply the same reconciliation and report contract to licensed Massive MNQZ6 bars as it applies to synthetic inputs. |
| REQ-M1LBL-012 | Confirmed OD-3, S2 TP-M1-R07 | IF two otherwise identical occurrences of the same bar carry different non-null vendor labels, THEN the Trading Platform shall reject collection with `FAILED` and `MD_RESPONSE_INVALID` before reconciliation. |
| REQ-M1LBL-013 | Derived from OD-2 and S11 atomic evidence | IF writing or confirming report durability fails, THEN the Trading Platform shall fail the attempt before canonicalization or staging. |
| REQ-M1LBL-014 | Confirmed S2 TP-M1-R05, OD-5, S10 | IF an operator requests licensed acquisition and the existing rights or readiness checks fail, THEN the Trading Platform shall deny the attempt before contacting the licensed provider. |
| REQ-M1LBL-015 | Derived from S1 and S2 §4.4; the report must explain split sessions and close times | WHEN the Trading Platform reports a mapped session, it shall include the declared calendar intervals and the observed bounds defined in §8.2. |
| REQ-M1LBL-016 | Derived from S2 TP-M1-R08; a vendor grouping can disagree with the calendar without ambiguity in any single bar | WHEN one vendor label for a contract groups mapped bars from multiple canonical trading days, the Trading Platform shall record `VENDOR_LABEL_MULTIPLE_CALENDAR_SESSIONS` with the distinct days and disposition `CALENDAR_AUTHORITATIVE`. |
| REQ-M1LBL-017 | Confirmed OD-1 | WHEN the Trading Platform receives an unlabeled legacy fixture bar, it shall count the bar as unlabeled without inventing a vendor label or treating the absence as a mismatch. |
| REQ-M1LBL-018 | Confirmed OD-1 and S6 | IF a Massive row has a missing, non-string, or invalid `YYYY-MM-DD` `session_end_date`, THEN the Trading Platform shall reject its page with `MD_RESPONSE_INVALID` before accepting any bar from that page. |

## 9. Acceptance scenarios

| ID | Requirements | Given / When / Then |
|---|---|---|
| AC-M1LBL-001 | REQ-M1LBL-001, REQ-M1LBL-002, REQ-M1LBL-012, REQ-M1LBL-018 | **Given** a valid Massive page, **when** the platform collects it, deduplicates it, or recovers it from the archive, **then** each bar retains its original vendor label. **Given** an invalid label in a fresh or archived Massive page, or conflicting labels for otherwise identical bars, **when** collection encounters it, **then** collection returns `FAILED` with `MD_RESPONSE_INVALID` before reconciliation. A malformed page contributes no bars. |
| AC-M1LBL-002 | REQ-M1LBL-003, REQ-M1LBL-004 | **Given** a synthetic calendar session and bars whose vendor label differs from the calendar trading day, **when** reconciled, **then** both are preserved, a `VENDOR_LABEL_MISMATCH` record carries the trading day, vendor label, count and bounds, status is `RECONCILED`, and canonical synthesis uses the calendar day. (T10 synthetic core.) |
| AC-M1LBL-003 | REQ-M1LBL-003, REQ-M1LBL-005, REQ-M1LBL-006, REQ-M1LBL-015 | **Given** synthetic bars reproducing §8.3, **when** reconciled, **then** the report shows the exact bounds and counts, the multi-UTC-date discrepancy, and both shortfalls, with no unresolved entries. |
| AC-M1LBL-004 | REQ-M1LBL-007, REQ-M1LBL-008 | **Given** an otherwise valid observed bar outside all eligible intervals, **when** direct collection completes input validation and reconciles, **then** it writes a `BLOCKED` report with `NO_CALENDAR_SESSION` and returns `QUALITY_BLOCKED` with `MD_LABEL_UNRESOLVED` before canonicalization or staging. Verify competing trading days with a defensive synthetic frozen-plan fixture, separately from the public calendar validation that rejects overlapping dates. |
| AC-M1LBL-005 | REQ-M1LBL-008, REQ-M1LBL-009, REQ-M1LBL-010 | **Given** a synthetic dataset with complete coverage, **when** collected, **then** it writes the §8.2 report as `RECONCILED` and continues through the existing canonicalization and staging path. **Given** uniquely mapped bars with unresolved eligible minutes, **when** collected, **then** the report is `RECONCILED` and the acquisition returns `QUALITY_BLOCKED` with `MD_COVERAGE_UNRESOLVED`. |
| AC-M1LBL-006 | REQ-M1LBL-008, REQ-M1LBL-010, REQ-M1LBL-011 | **Given** synthetic verification has passed and a licensed acquisition is authorized and ready, **when** the verifier runs the OD-5 scope, **then** the verifier checks the generated report against §8.3, records any differences, and records the acquisition outcome separately. If the source reproduces S9 in the corresponding sessions, verify zero label mismatches and zero unresolved mappings for those sessions. If the shortfalls remain unclassified, verify `RECONCILED` in the report and `QUALITY_BLOCKED` with `MD_COVERAGE_UNRESOLVED` in the acquisition outcome. Retain only counts and boundaries in committed evidence. |
| AC-M1LBL-007 | REQ-M1LBL-008, REQ-M1LBL-009, REQ-M1LBL-013 | **Given** identical acquisition inputs, **when** reconciliation is retried, **then** it produces identical report bytes and does not change the canonical artifact contract. **Given** a report write fails, **when** acquisition attempts it, **then** no partial report becomes visible and the attempt does not reach staging. |
| AC-M1LBL-008 | REQ-M1LBL-014 | **Given** a licensed request without valid rights or readiness evidence, **when** the operator starts acquisition, **then** the platform denies it before making a licensed provider request. |
| AC-M1LBL-009 | REQ-M1LBL-016, REQ-M1LBL-017 | **Given** uniquely mapped bars sharing a vendor label across two trading days and a separate unlabeled legacy bar, **when** reconciled, **then** the report lists the two trading days in the discrepancy and counts the legacy bar as unlabeled. Neither condition creates an unresolved record. |
| AC-M1LBL-010 | REQ-M1LBL-003, REQ-M1LBL-007, REQ-M1LBL-015 | **Given** a synthetic interval followed by a gap, **when** reconciliation checks bar starts at the open and exactly at the close, **then** the open maps to that session and the close produces `NO_CALENDAR_SESSION`. Check this separately from the anomaly cases that expect zero unresolved entries. |

## 10. Traceability & verification matrix

| Requirement ID | Source / provenance | Use case / flow | Diagram | Acceptance IDs | Verification method |
|---|---|---|---|---|---|
| REQ-M1LBL-001 | Confirmed S1, S2 §4.3, S6 | UC-M1LBL-001 / BF-M1LBL-01 | SEQ-M1LBL-001 | AC-M1LBL-001 | Synthetic vendor provenance check |
| REQ-M1LBL-002 | Derived S7 `RangeFetchLoop` | UC-M1LBL-001 / BF-M1LBL-02, AF-M1LBL-006 | SEQ-M1LBL-001 | AC-M1LBL-001 | `RangeFetchLoop`/acquisition merge tests with duplicate and conflicting labels |
| REQ-M1LBL-003 | Confirmed S1, S2 §4.4, S4 D04 | UC-M1LBL-002 / BF-M1LBL-03 | SEQ-M1LBL-002 | AC-M1LBL-002, AC-M1LBL-003, AC-M1LBL-010 | Synthetic mapping and interval-edge checks |
| REQ-M1LBL-004 | Confirmed S1, S2 TP-M1-R08 | UC-M1LBL-002 / AF-M1LBL-001 | SEQ-M1LBL-002 | AC-M1LBL-002 | Synthetic mismatch group assertions |
| REQ-M1LBL-005 | Confirmed S1, S2 §4.4, S4 §4.2 | UC-M1LBL-002 / AF-M1LBL-002 | SEQ-M1LBL-002 | AC-M1LBL-003 | Synthetic Thanksgiving multi-date group |
| REQ-M1LBL-006 | Confirmed S1, S2 §4.4 | UC-M1LBL-002 / AF-M1LBL-004 | SEQ-M1LBL-002 | AC-M1LBL-003 | `LabelReconciliationTest` Nov 11–12 shortfall assertions |
| REQ-M1LBL-007 | Confirmed S1, S2 TP-M1-R07/R08 | UC-M1LBL-002 / EX-M1LBL-002, EX-M1LBL-003 | SEQ-M1LBL-002 | AC-M1LBL-004, AC-M1LBL-010 | Synthetic unresolved mapping and no-stage integration checks |
| REQ-M1LBL-008 | Confirmed S1 deliverable, S2 §9 | UC-M1LBL-003 / BF-M1LBL-05, EX-M1LBL-002, EX-M1LBL-003 | SEQ-M1LBL-002 | AC-M1LBL-004, AC-M1LBL-005, AC-M1LBL-006, AC-M1LBL-007 | Report contract, retry, and atomic-write checks |
| REQ-M1LBL-009 | Derived S7/S8 anchors | Global / EX-M1LBL-004 | N/A: boundary constraint | AC-M1LBL-005, AC-M1LBL-007 | Existing `CanonicalM1Test`, `TimescaleM1StagerTest`, `TpM1AcquisitionHostTimescaleM1StagerIntegrationTest`, full verify |
| REQ-M1LBL-010 | Confirmed S3 §5, S7 `AcquisitionRunner.canonicalize` | UC-M1LBL-002 / AF-M1LBL-004 | SEQ-M1LBL-002, SEQ-M1LBL-003 | AC-M1LBL-005, AC-M1LBL-006 | Existing coverage-block regression and licensed outcome inspection |
| REQ-M1LBL-011 | Confirmed S1, OD-5, S10 | UC-M1LBL-004 / licensed verification | SEQ-M1LBL-003 | AC-M1LBL-006 | Authorized end-to-end licensed acquisition and sanitized evidence inspection |
| REQ-M1LBL-012 | Confirmed OD-3, S2 TP-M1-R07 | UC-M1LBL-001 / EX-M1LBL-005 | SEQ-M1LBL-001 | AC-M1LBL-001 | Synthetic duplicate-label conflict test |
| REQ-M1LBL-013 | Derived from OD-2 atomic evidence | UC-M1LBL-003 / EX-M1LBL-006 | SEQ-M1LBL-002 | AC-M1LBL-007 | Synthetic report write failure test |
| REQ-M1LBL-014 | Confirmed S2 TP-M1-R05, OD-5, S10 | UC-M1LBL-004 / EX-M1LBL-007 | SEQ-M1LBL-003 | AC-M1LBL-008 | Authorization and readiness integration checks |
| REQ-M1LBL-015 | Derived from S1, S2 §4.4 to make calendar decisions auditable | UC-M1LBL-002 / BF-M1LBL-04, AF-M1LBL-002 | SEQ-M1LBL-002 | AC-M1LBL-003, AC-M1LBL-010 | Synthetic split-session, DST, and early-close assertions |
| REQ-M1LBL-016 | Derived from S2 TP-M1-R08 to show vendor group disagreement | UC-M1LBL-002 / AF-M1LBL-003 | SEQ-M1LBL-002 | AC-M1LBL-009 | Synthetic multi-trading-day vendor group |
| REQ-M1LBL-017 | Confirmed OD-1 | UC-M1LBL-001 / AF-M1LBL-005 | N/A: legacy fixture variant | AC-M1LBL-009 | Synthetic legacy fixture |
| REQ-M1LBL-018 | Confirmed OD-1, S6 | UC-M1LBL-001 / EX-M1LBL-001 | SEQ-M1LBL-001 | AC-M1LBL-001 | Synthetic malformed-page contract checks |

## 11. Quality gate

| Check | Status | Basis |
|---|---|---|
| Source and scope reconciliation | PASS | Confirmed decisions and the user-reported read-only observations are identified separately from licensed end-to-end acceptance. |
| Structure, stable IDs, and traceability | PASS | Each requirement has a source, flow, acceptance scenario, and verification method in §10. |
| Calendar interval validation | PASS | `CalendarSession` rejects same-day overlaps; `TradingDateBounds` rejects cross-day overlaps within the selected dates. The calendar loader suite passed. |
| Mermaid rendering | NOT VERIFIED | Diagrams were authored and reviewed as text; no Mermaid renderer was run. |
| Partial implementation checks | PASS | 70 targeted synthetic tests passed across calendar loading, page parsing, fetch label carry, reconciliation and report components, and existing runner behavior. Another 35 synthetic host, stub-provider, and TimescaleDB tests passed. No tests were skipped in either run. |
| End-to-end implementation acceptance | PASS | The runner invokes the reconciliation components and produces the specified blocking outcome (2026-12-22): synthetic full verify green (926 tests, 0 failures/errors/skips; coverage gate passed) plus network-disabled offline smoke; the authorized licensed run recorded a `RECONCILED` report with a `QUALITY_BLOCKED`/`MD_COVERAGE_UNRESOLVED` acquisition outcome — see §12. S9 remains read-only reference evidence. |
| Maintainer approval | NOT VERIFIED | OD-1 through OD-5 are confirmed. The specification remains a draft. |

## 12. Verification record

Recorded 2026-12-22 on branch `tp-m1.2-task-2.2-label-reconciliation`. This record covers task 2.2 acceptance only; it makes no snapshot certification, publication, or G2 claim.

**Synthetic verification.** `./mvnw spotless:apply`, `./mvnw -B -T 1C clean verify`, and the network-disabled smoke test all passed on 2026-12-22: BUILD SUCCESS with 926 tests, 0 failures, 0 errors, and 0 skips; the aggregate JaCoCo coverage gate passed. The offline smoke `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test` ran `SyntheticReplayTest` green with networking disabled.

**Licensed run (authorized one-time diagnostic, 2026-12-22).** Production host `TpM1AcquisitionHost.collect` against Massive MNQZ6 for the pinned 21-trading-day window 2026-10-30 through 2026-11-30: `data-quality.json` status `RECONCILED` — 29,715 bars, 21 sessions, 29,715 matched bars, 0 mismatched, 0 unlabeled, 0 unresolved, 22 discrepancies. Acquisition outcome `QUALITY_BLOCKED` / `MD_COVERAGE_UNRESOLVED` — the expected coverage gate from the persistent Nov 11 (1260 of 1380 scheduled) and Nov 12 (1320 of 1380 scheduled) shortfalls. All four §8.3 reference cases match: the Thanksgiving 2026-11-27 2,295-candle group over the two recorded intervals, the Nov 11 120-minute shortfall, the Nov 12 60-minute shortfall, and the Nov 1 DST open at `2026-11-01T23:00:00Z`. Sanitized evidence: [task 2.2 licensed reconciliation evidence](../../docs/plans/2026-12-22-tp-m1.2-task-2.2-evidence.md). Licensed artifacts remain gitignored and untracked.
