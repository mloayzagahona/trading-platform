# trading-market-data

## Concise description

Pure-Java market-data library for strict CSV/YAML ingestion, exchange calendars, session-aware aggregation, provenance, governance, canonical M1 datasets, D3 resumable acquisition, and D4 bucket mapping, reference reduction, causal roll selection, lineage verification, and TP-M1 coverage classification.

## What it does and how

`trading-market-data` turns local market inputs into deterministic snapshot bars and canonical datasets while keeping transport and Spring out of the module. It depends only on `trading-core` and Jackson 3.

- **CSV and YAML ingestion:** `CsvBarReader`/`CsvBarRow`/`CsvBarSource` parse the strict one-minute CSV schema, rejecting malformed headers, non-exact decimals, off-tick or invalid OHLC bars, duplicate/out-of-order timestamps, and session mismatches with one structured `MarketDataInputException`. `CalendarLoader`/`YamlExchangeCalendar` load dated sessions and intervals; `InstrumentMetadataLoader` validates tick size, point value/multiplier, expiry, and contract identity.
- **Aggregation:** `SessionBarAggregator`, `BucketGrid`, and `BucketSpec` build higher-timeframe bars from validated M1 inputs using the calendar session grid. Buckets restart at scheduled reopens, truncated buckets close at breaks, warm-up-cropped buckets are withheld, and forming end-of-file buckets are never finalized.
- **Governance and provenance:** `OriginRevocationGate` and `InputOriginVerifier` authorize exact scopes before protected work by enforcing dataset origin authenticity and revocation state; per the maintainer ruling of 2026-12-24, possession of a valid vendor API key is the authority and the entitlement-evidence coverage ceremony is retired. `ProvenanceManifestWriter` records SHA-256 identities of CSV, metadata, calendar, configuration, and calendar version atomically.
- **Canonical M1 datasets:** `CanonicalM1` writes and verifies the fixed 21-column `root,venue,contract_id,ticker,timeframe,bar_start,bar_end,session_date,open,high,low,close,volume,dollar_volume,trade_count,source_bar_count,expected_trading_minutes,observed_minutes,verified_no_trade_minutes,quality,source` monthly UTC partitions plus frozen metadata, quality evidence, and `manifest.json`. `MinuteCoverage` classifies expected, observed, verified no-trade, documented-halt, scheduled-closure, and unknown minutes, rolls the counters up per trading session, and blocks strict completion on unknown eligible minutes.
- **D3 resumable collection:** `AcquisitionPlanner` authorizes and freezes the common two-month-plus window, dated contracts, per-product schedules, and attempt budget. `AcquisitionRunner` coordinates collect/resume/refresh and hands the verified artifact to D2's `DatasetStager`. `RangeFetchLoop` validates pages, archives exact bytes and provenance through `RawPageArchive`, advances hash-protected `AcquisitionCheckpoint` state, handles bounded requery with separate archive lineage, adopts durable pages when budget is exhausted, and enforces conflicts before checkpoint advance. `RefreshWindow`/`RefreshCollection`/`RevisionEvidence` implement overlap refetch, reuse, and approval-gated corrections. `NoTradeEvidenceFile` adds caller-supplied affirmative no-trade intervals; `CoverageEvidenceFile` adds operator-supplied documented-halt and no-trade corroboration that the runner merges with cross-file conflict rejection; `CoverageMapReport` writes the `quality/<planId>/<datasetId>/coverage-map.json` report after canonicalization succeeds; `MinutePages` and `ScheduleRules` perform page and schedule validation.
- **D4 mapping, reduction, roll, and lineage:** `CalendarBucketMapper` (with `CalendarIndex`, `CalendarContractIndex`, `BucketGrids`, `NaturalBucketBuilder`, and `BucketMembershipMapper`) derives dated M1 plus seven aggregate frame definitions and memberships in `America/New_York`, withholding forming buckets. `ReferenceCandleReducer` independently reduces M1 into exact SQL-parity buckets using `ReferenceSupport`, `ReferenceBucketReducer`, and `ReferenceBarAggregator`. `CausalRollSelector` evaluates only completed prior-session evidence through `RollCalendarIndex`, `RollCandidateRules`, `RollDecisionFactory`, and `RollRootSelector`, while `RollEligibilityProjector` derives strict eligibility without mutating aggregate rows. `D4LineageVerifier` verifies direct and refresh D3 lineage through `LineageFiles`, `LineageCheckpoints`, `DirectLineageVerifier`, `RefreshLineageVerifier`, `StoredPageVerifier`, and `RefreshPageVerifier`.

Filesystem writes use temporary `.part` siblings, forced data, atomic moves, restrictive POSIX permissions, and symlink rejection where the acquisition path requires them. No module class opens a network connection or database.

## Activity chart

```mermaid
flowchart TD
    subgraph Ingestion["Offline ingestion"]
        CSV["CSV bars"] --> Read["CsvBarReader<br/>strict validation"]
        YAML["Instruments + calendar YAML"] --> Load["YAML loaders"]
        Read --> Bars["Validated M1 bars"]
        Load --> Calendar["YamlExchangeCalendar"]
        Bars --> Agg["SessionBarAggregator<br/>session-aware buckets"]
        Calendar --> Agg
        Agg --> Snap["Snapshots / bars for replay"]
        Bars --> Manifest["ProvenanceManifestWriter"]
    end

    subgraph Acquisition["D3 resumable acquisition"]
        Gate["OriginRevocationGate<br/>ACQUIRE scope"] --> Plan["AcquisitionPlanner<br/>window + schedules + budget"]
        Plan --> Loop["RangeFetchLoop<br/>paged fetch + requery"]
        Loop --> Archive["RawPageArchive<br/>SHA-256 bytes + provenance"]
        Archive --> Checkpoint["AcquisitionCheckpoint<br/>atomic progress"]
        Loop --> Pages["MinutePages<br/>validation + exact decimals"]
        Pages --> Refresh["RefreshCollection<br/>overlap reuse + revision"]
        Refresh --> Evidence["RevisionEvidence<br/>approval gate"]
        Pages --> Canon["CanonicalM1<br/>21-column partitions"]
        Canon --> Coverage["MinuteCoverage<br/>strict classification"]
        Coverage --> Stage["DatasetStager<br/>handoff to D2"]
    end

    subgraph D4["D4 snapshot preparation"]
        Stage --> Map["CalendarBucketMapper<br/>M1 + 7 frame definitions"]
        Map --> Reduce["ReferenceCandleReducer<br/>independent Java reduction"]
        Reduce --> Roll["CausalRollSelector + RollEligibilityProjector<br/>causal rolls + strict eligibility"]
        Archive --> Lineage["D4LineageVerifier<br/>direct + refresh evidence"]
    end
```
